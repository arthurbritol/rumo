// Durable Object "Avisos": um por quadrado de 1° x 1° (nome = id canônico do quadrado, ex.: "-21:-41").
// Guarda os avisos da comunidade do quadrado, um registro por aviso no storage do DO (SQLite),
// na chave "a:<id>". Só o Worker alcança (binding AVISOS), sempre com os cabeçalhos internos:
//   x-rumo-uid  uid do Firebase conferido pelo Worker (nunca sai daqui: as respostas usam `visao`)
//   x-rumo-cell quadrado deste DO
//
//   GET  /lista   [If-None-Match] -> 200 {avisos:[visao...]} + ETag | 304
//   POST /criar   {tipo,lat,lon,rumo?} -> 201 {aviso} | 200 {aviso, existente:true} (duplicata virou voto "sim";
//                                   duplicata = mesmo tipo a 150 m e mesmo sentido; o rumo de quem
//                                   confirmou não troca o do original)
//                                   400 tipo_invalido|posicao_invalida|mensagem_invalida, 403 suspenso, 429 espera
//   POST /voto    {id,voto,lat,lon} -> 200 {aviso} | 200 {removido:true} (6º "não"), 404 inexistente, 422 longe, 403,
//                                   429 espera (cota de votos da Conta: 20 por minuto). Repetir o mesmo voto é
//                                   idempotente: não renova, não gasta cota e não escreve.
//   Conta fora do ar ao escrever: 503 indisponivel (falha fechada; a leitura não depende da Conta).
//
// Alarme a cada 10 min apaga expirados e desmentidos; sem avisos guardados, não reagenda.
// Teto de MAX_GUARDADOS (1000) por quadrado: criar com ele cheio apaga antes os vencidos/desmentidos
// e, se ainda faltar espaço, os ativos de confirmadoEm mais antigo (o cliente não vê erro nenhum).
// Aviso expirado nunca sai no /lista nem aceita voto, mesmo antes da varredura.

import {
  ativo, desmentido, mesmoSentido, registrarVoto, visao, votoDe, novoAviso, validarCriacao, validarVoto,
  ID_AVISO_RE, MAX_GUARDADOS, MAX_POR_CELULA, RAIO_DUPLICATA_M, RAIO_VOTO_M,
} from "./avisos-regras.js";
import { cellId, distanceM } from "./geo.js";

const PREFIXO = "a:";
export const VARREDURA_MS = 10 * 60_000;
const PRAZO_CONTA_MS = 3000;
const LOTE_DELETE = 128; // limite de chaves por delete() do storage

const json = (corpo, status = 200, extra = {}) =>
  new Response(JSON.stringify(corpo), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store", ...extra },
  });

const espera = (s) => json({ erro: "espera", espera: s }, 429, { "retry-after": String(s) });

function hex(bytes) {
  return [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function etagDe(texto) {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(texto));
  return `"${hex(new Uint8Array(d)).slice(0, 32)}"`;
}

function etagConfere(cabecalho, etag) {
  if (!cabecalho) return false;
  return cabecalho.split(",").map((s) => s.trim().replace(/^W\//, "")).includes(etag);
}

export class Avisos {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;
    this.now = () => Date.now(); // trocável nos testes
  }

  async fetch(request) {
    const url = new URL(request.url);
    const uid = request.headers.get("x-rumo-uid");
    const cell = request.headers.get("x-rumo-cell");
    if (!uid || !cell) return json({ erro: "nao_autorizado" }, 401);
    try {
      if (url.pathname === "/lista" && request.method === "GET") return await this.lista(request, uid);
      if (url.pathname === "/criar" && request.method === "POST") return await this.criar(await this.corpo(request), uid, cell);
      if (url.pathname === "/voto" && request.method === "POST") return await this.votar(await this.corpo(request), uid, cell);
      return json({ erro: "nao_encontrado" }, 404);
    } catch (e) {
      console.error("falha nos avisos", e?.message);
      return json({ erro: "falha" }, 500);
    }
  }

  async corpo(request) {
    try {
      return JSON.parse(await request.text());
    } catch {
      return undefined; // as validações devolvem mensagem_invalida
    }
  }

  async todos() {
    return [...(await this.ctx.storage.list({ prefix: PREFIXO })).values()];
  }

  async lista(request, uid) {
    const agora = this.now();
    const ativos = (await this.todos())
      .filter((a) => ativo(a, agora))
      .sort((a, b) => b.confirmadoEm - a.confirmadoEm || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
      .slice(0, MAX_POR_CELULA);
    const texto = JSON.stringify({ avisos: ativos.map((a) => visao(a, uid)) });
    const etag = await etagDe(texto);
    const headers = { "cache-control": "private, no-cache", etag };
    if (etagConfere(request.headers.get("if-none-match"), etag)) return new Response(null, { status: 304, headers });
    return new Response(texto, { status: 200, headers: { ...headers, "content-type": "application/json" } });
  }

  // Aviso ativo do mesmo tipo e do mesmo sentido (mesmoSentido) mais perto do ponto, até
  // RAIO_DUPLICATA_M; ou null. `lista` = avisos guardados já lidos.
  duplicata(lista, v, agora) {
    let melhor = null;
    let dMelhor = Infinity;
    for (const a of lista) {
      if (a.tipo !== v.tipo || !ativo(a, agora) || !mesmoSentido(a.rumo, v.rumo)) continue;
      const d = distanceM(a, v);
      if (d <= RAIO_DUPLICATA_M && d < dMelhor) { melhor = a; dMelhor = d; }
    }
    return melhor;
  }

  // Grava o "sim" da pessoa na duplicata (sem nova consulta de cota: quem chama já cuidou disso).
  async confirmarDuplicata(a, uid) {
    const novo = registrarVoto(a, uid, "sim", this.now());
    if (novo !== a) await this.ctx.storage.put(PREFIXO + novo.id, novo);
    return json({ aviso: visao(novo, uid), existente: true });
  }

  // Duplicata achada antes de qualquer cota: "sim" repetido é idempotente (nem cota nem escrita);
  // senão gasta a cota de votos e regrava em cima do estado lido DEPOIS da chamada à Conta.
  async votarNaDuplicata(dup, uid) {
    if (votoDe(dup, uid) === "sim") return json({ aviso: visao(dup, uid), existente: true });
    const cota = await this.cota(uid, "/cota-voto");
    if (cota === null) return json({ erro: "indisponivel" }, 503);
    if (!cota.ok) return espera(cota.espera);
    const atual = await this.ctx.storage.get(PREFIXO + dup.id);
    if (!atual || !ativo(atual, this.now())) return json({ erro: "inexistente" }, 404);
    return this.confirmarDuplicata(atual, uid);
  }

  async criar(corpo, uid, cell) {
    const v = validarCriacao(corpo);
    if (!v.ok) return json({ erro: v.erro }, 400);
    if (cellId(v.lat, v.lon) !== cell) return json({ erro: "posicao_invalida" }, 400);

    const susp = await this.suspenso(uid);
    if (susp === null) return json({ erro: "indisponivel" }, 503);
    if (susp) return json({ erro: "suspenso" }, 403);

    // Duplicata vira voto "sim": não gasta a cota de avisos, só a de votos (e nem essa se o "sim" já existia).
    const dup = this.duplicata(await this.todos(), v, this.now());
    if (dup) return this.votarNaDuplicata(dup, uid);

    const cota = await this.cota(uid, "/cota-aviso");
    if (cota === null) return json({ erro: "indisponivel" }, 503);
    if (!cota.ok) return espera(cota.espera);

    // A chamada à Conta abriu espaço para outro pedido: confere a duplicata de novo antes de gravar.
    // Se só agora apareceu, vira o "sim" com a cota de avisos já gasta (não devolve nem gasta a de votos).
    const agora = this.now();
    const lista = await this.todos(); // reaproveitada no teto do quadrado
    const dup2 = this.duplicata(lista, v, agora);
    if (dup2) return this.confirmarDuplicata(dup2, uid);

    const id = `${cell}:${hex(crypto.getRandomValues(new Uint8Array(8)))}`;
    const aviso = novoAviso({ id, tipo: v.tipo, lat: v.lat, lon: v.lon, rumo: v.rumo, uid, agora });
    await this.abrirEspaco(lista, agora);
    await this.ctx.storage.put(PREFIXO + id, aviso);
    if ((await this.ctx.storage.getAlarm()) === null) await this.ctx.storage.setAlarm(agora + VARREDURA_MS);
    return json({ aviso: visao(aviso, uid) }, 201);
  }

  async votar(corpo, uid, cell) {
    const id = corpo !== null && typeof corpo === "object" ? corpo.id : undefined;
    if (typeof id !== "string" || !ID_AVISO_RE.test(id) || !id.startsWith(`${cell}:`)) {
      return json({ erro: "inexistente" }, 404);
    }
    const v = validarVoto(corpo);
    if (!v.ok) return json({ erro: v.erro }, 400);

    const susp = await this.suspenso(uid);
    if (susp === null) return json({ erro: "indisponivel" }, 503);
    if (susp) return json({ erro: "suspenso" }, 403);

    const lido = await this.ctx.storage.get(PREFIXO + id);
    if (!lido || !ativo(lido, this.now())) return json({ erro: "inexistente" }, 404);
    if (distanceM(lido, v) > RAIO_VOTO_M) return json({ erro: "longe" }, 422);
    // Mesmo voto de novo: idempotente, sem cota e sem escrita.
    if (votoDe(lido, uid) === v.voto) return json({ aviso: visao(lido, uid) });

    const cota = await this.cota(uid, "/cota-voto");
    if (cota === null) return json({ erro: "indisponivel" }, 503);
    if (!cota.ok) return espera(cota.espera);

    // Relê depois da chamada à Conta (outro pedido pode ter mudado ou apagado o aviso).
    const agora = this.now();
    const a = await this.ctx.storage.get(PREFIXO + id);
    if (!a || !ativo(a, agora)) return json({ erro: "inexistente" }, 404);
    const novo = registrarVoto(a, uid, v.voto, agora);
    if (novo === a) return json({ aviso: visao(a, uid) });
    if (desmentido(novo)) {
      await this.ctx.storage.delete(PREFIXO + id);
      return json({ removido: true });
    }
    await this.ctx.storage.put(PREFIXO + id, novo);
    return json({ aviso: visao(novo, uid) });
  }

  // Quadrado cheio (MAX_GUARDADOS): apaga os mortos (vencidos/desmentidos) e, se ainda faltar, os ativos
  // de confirmadoEm mais antigo, até sobrar lugar para um aviso novo.
  // `todos` = a lista lida em criar() para a segunda conferência de duplicata (sem listar de novo).
  async abrirEspaco(todos, agora) {
    if (todos.length < MAX_GUARDADOS) return;
    const mortos = [];
    const vivos = [];
    for (const a of todos) (ativo(a, agora) ? vivos : mortos).push(a);
    vivos.sort((a, b) => a.confirmadoEm - b.confirmadoEm || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));
    const excesso = Math.max(0, vivos.length - (MAX_GUARDADOS - 1));
    const sai = [...mortos, ...vivos.slice(0, excesso)].map((a) => PREFIXO + a.id);
    for (let i = 0; i < sai.length; i += LOTE_DELETE) await this.ctx.storage.delete(sai.slice(i, i + LOTE_DELETE));
  }

  async alarm() {
    const agora = this.now();
    const todos = await this.todos();
    const mortos = todos.filter((a) => !ativo(a, agora)).map((a) => PREFIXO + a.id);
    for (let i = 0; i < mortos.length; i += LOTE_DELETE) await this.ctx.storage.delete(mortos.slice(i, i + LOTE_DELETE));
    if (todos.length > mortos.length) await this.ctx.storage.setAlarm(agora + VARREDURA_MS);
  }

  // true/false; null = sem resposta clara da Conta (falha fechada).
  async suspenso(uid) {
    try {
      const { status, corpo } = await this.chamarConta(uid, "/suspensao", "GET");
      if (status !== 200 || corpo.ok !== true) return null;
      return corpo.suspenso === true;
    } catch (e) {
      console.error("falha ao consultar suspensão", e?.message);
      return null;
    }
  }

  // {ok:true} | {ok:false, espera} | null (sem resposta clara).
  async cota(uid, rota) {
    try {
      const { corpo } = await this.chamarConta(uid, `${rota}?uid=${encodeURIComponent(uid)}`, "POST");
      if (corpo.ok === true) return { ok: true };
      if (corpo.ok === false && Number.isFinite(corpo.espera)) return { ok: false, espera: Math.max(1, Math.ceil(corpo.espera)) };
      return null;
    } catch (e) {
      console.error("falha ao consultar a cota", e?.message);
      return null;
    }
  }

  async chamarConta(uid, caminho, method) {
    const ns = this.env?.CONTA;
    if (!ns) throw new Error("binding CONTA ausente");
    const chamada = (async () => {
      const resp = await ns.get(ns.idFromName(uid)).fetch(`https://conta${caminho}`, { method });
      return { status: resp.status, corpo: await resp.json() };
    })();
    chamada.catch(() => {});
    let timer;
    const limite = new Promise((_, rej) => { timer = setTimeout(() => rej(new Error("prazo")), PRAZO_CONTA_MS); });
    try {
      return await Promise.race([chamada, limite]);
    } finally {
      clearTimeout(timer);
    }
  }
}
