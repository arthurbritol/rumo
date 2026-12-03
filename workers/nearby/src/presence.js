// Presença do "Rolê por perto" e dos "bonecos por perto", sem nada de Cloudflare.
// Privacidade: o uid e a posição real ficam só aqui dentro; quem consulta recebe apenas o id
// aleatório da sessão e uma posição aproximada (desvio de 50 a 100 m, estável por uid e dia).
//
// Uma pessoa = um registro por conexão: { uid, sessao, rolê, vis, veiculo, pos, posEm, visto, hist }.
//   rolê: preferências de quem procura rolê, ou null para quem está "só visível" (boneco). Quem tem
//         rolê null nunca entra na busca por par (combina), na proposta nem na expiração do alarme.
//   vis:  a conexão mandou `visivel:true` (app novo). Sem isso (cliente antigo, só `procurar`) a
//         lista que ela recebe é a de antes: só quem procura, no raio do rolê.
//   hist: posições reais recentes [lat, lon, t] para a regra de "parado" (só memória/anexo).

import { applyOffset, distanceM, fuzzOffset, ocultarParado, PARADO_MS } from "./geo.js";
import { combina } from "./match.js";

const VEL_MAX_KMH = 250;
const SALTO_MAX_M = 50_000;
const SALTO_JANELA_MS = 60_000;
const SEM_SINAL_MS = 120_000;
const PISO_UPDATE_MS = 10_000; // intervalo mínimo entre posições aceitas por conexão
export const RAIO_BONECOS_KM = 5;
export const MAX_BONECOS = 60;
const HIST_PASSO_MS = 20_000; // amostras do histórico de "parado" a cada 20 s, no mínimo
const VEICULOS = new Set(["moto", "carro"]);

// Id aleatório de 16 hex (64 bits) que os clientes usam para se referir a uma pessoa.
function novaSessao() {
  const bytes = crypto.getRandomValues(new Uint8Array(8));
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

const arredRumo = (r) => (r === null || r === undefined ? null : (Math.round(r / 10) * 10) % 360);
const arred5 = (x) => Math.round(x * 1e5) / 1e5; // ~1 m: basta para a regra de 30 m

export class Presence {
  // now: () => milissegundos (injetado para os testes); secret: segredo do desvio de posição.
  constructor({ now, secret, minUpdateMs = PISO_UPDATE_MS }) {
    if (typeof secret !== "string" || secret === "") throw new Error("NEARBY_SECRET ausente");
    this.now = now;
    this.secret = secret;
    this.minUpdateMs = minUpdateMs;
    // connId -> { uid, sessao, rolê, vis, veiculo, pos, posEm, visto, hist }
    this.pessoas = new Map();
    this.desvios = new Map(); // "uid|dia" -> promessa do desvio (cache: um HMAC por pessoa e dia)
    this.diaDesvios = null;
  }

  novo(connId, uid, rolê, vis, veiculo) {
    const sessao = novaSessao();
    this.pessoas.set(connId, {
      uid,
      sessao,
      rolê,
      vis,
      veiculo: VEICULOS.has(veiculo) ? veiculo : "moto",
      pos: null,
      posEm: 0,
      visto: this.now(),
      hist: [],
    });
    return sessao;
  }

  // Entra procurando rolê (ou troca o rolê, mantendo sessão e posição) e devolve o id de sessão.
  join(connId, uid, rolê, veiculo = "moto") {
    const atual = this.pessoas.get(connId);
    const r = { ritmo: rolê.ritmo, distancia: rolê.distancia, parada: rolê.parada, raioKm: rolê.raioKm };
    if (atual) {
      atual.rolê = r;
      atual.visto = this.now();
      return atual.sessao;
    }
    return this.novo(connId, uid, r, false, veiculo);
  }

  // Liga a publicação do boneco: cria o registro "só visível" (rolê null) ou marca o existente.
  visivel(connId, uid, veiculo = "moto") {
    const atual = this.pessoas.get(connId);
    if (atual) {
      atual.vis = true;
      return atual.sessao;
    }
    return this.novo(connId, uid, null, true, veiculo);
  }

  // Para de procurar rolê. Quem está visível continua como boneco (rolê null) e devolve true;
  // quem só procurava (cliente antigo) sai de vez e devolve false.
  parar(connId) {
    const p = this.pessoas.get(connId);
    if (!p) return false;
    if (p.vis) {
      p.rolê = null;
      return true;
    }
    this.pessoas.delete(connId);
    return false;
  }

  leave(connId) {
    this.pessoas.delete(connId);
  }

  // Registros com sinal (para o limite de visíveis por quadrado).
  contarAtivos() {
    const limite = this.now() - SEM_SINAL_MS;
    let n = 0;
    for (const p of this.pessoas.values()) if (p.visto >= limite) n++;
    return n;
  }

  // Grava a posição real e devolve true; devolve false (em silêncio) se veio antes do piso de
  // 10 s desde a última aceita. Rejeita velocidade acima de 250 km/h, salto de mais de 50 km em
  // menos de 60 s e velocidade implícita (distância / tempo) acima de 250 km/h, mesmo que a
  // `vel` declarada seja baixa. Não supõe magnitudes sãs: só compara com os limites.
  update(connId, { lat, lon, rumo, vel }) {
    const p = this.pessoas.get(connId);
    if (!p) throw new Error("conexão não está procurando");
    const agora = this.now();
    if (p.pos && agora - p.posEm < this.minUpdateMs) return false;
    if (vel !== null && vel !== undefined && vel > VEL_MAX_KMH) {
      throw new Error("posição implausível");
    }
    if (p.pos) {
      const dt = agora - p.posEm;
      const d = distanceM(p.pos, { lat, lon });
      if (dt < SALTO_JANELA_MS && d > SALTO_MAX_M) throw new Error("posição implausível");
      // km/h = (m / 1000) / (ms / 3 600 000); com dt = 0 qualquer deslocamento é implausível.
      if (d > 0 && (dt <= 0 || (d / 1000) / (dt / 3_600_000) > VEL_MAX_KMH)) {
        throw new Error("posição implausível");
      }
    }
    p.pos = { lat, lon, rumo: rumo ?? null };
    p.posEm = agora;
    p.visto = agora;
    this.registrarHist(p, lat, lon, agora);
    return true;
  }

  // Histórico curto para a regra de "parado": amostras a cada 20 s no mínimo (a última é provisória
  // e é trocada enquanto não fica 20 s depois da anterior) e só a partir da última amostra de 5 min
  // atrás. Cabe no anexo de 2 KB.
  registrarHist(p, lat, lon, agora) {
    const h = Array.isArray(p.hist) ? p.hist : [];
    const nova = [arred5(lat), arred5(lon), agora];
    if (h.length >= 2 && h[h.length - 1][2] - h[h.length - 2][2] < HIST_PASSO_MS) h[h.length - 1] = nova;
    else h.push(nova);
    const corte = agora - PARADO_MS;
    let ancora = 0;
    for (let i = 0; i < h.length; i++) if (h[i][2] <= corte) ancora = i;
    p.hist = h.slice(ancora);
  }

  parado(p, agora) {
    return ocultarParado((p.hist ?? []).map(([lat, lon, t]) => ({ lat, lon, t })), agora);
  }

  desvio(uid, dia) {
    if (this.diaDesvios !== dia) {
      this.desvios.clear();
      this.diaDesvios = dia;
    }
    const chave = `${uid}|${dia}`;
    let d = this.desvios.get(chave);
    if (!d) {
      d = fuzzOffset(uid, dia, this.secret);
      this.desvios.set(chave, d);
      d.catch(() => this.desvios.delete(chave));
    }
    return d;
  }

  // Auxiliar de teste: a Celula usa alvos() + listaDe() (alvos montados uma vez por rodada).
  // Lista de quem está por perto de uma conexão da presença (procurando ou visível).
  // `oculta(uid)` (opcional): true para quem não deve aparecer (bloqueios, nos dois sentidos).
  // opts.isento(connId): true para quem não some parado (está num encontro).
  // opts.ligado: false desliga os bonecos (BONECOS_LIGADO): só quem procura aparece, como antes.
  async neighborsFor(connId, oculta = null, opts = {}) {
    const eu = this.pessoas.get(connId);
    if (!eu) return [];
    return this.listaPara({ connId, uid: eu.uid, pos: eu.pos, rolê: eu.rolê, completo: eu.vis }, { ...opts, oculta });
  }

  // Auxiliar de teste (a Celula não chama): alvos() + listaDe() para um espectador só.
  async listaPara(viewer, opts = {}) {
    if (!viewer?.pos) return [];
    return this.listaDe(viewer, await this.alvos(opts), opts);
  }

  // Quem pode aparecer agora, já resolvido UMA vez por rodada de envio (a Celula reaproveita para
  // cada pessoa que olha): com sinal, com posição, não sumido por parado (visível-só fora de
  // encontro) e com a posição desviada calculada. Só memória: leva o uid, nunca é enviado.
  async alvos({ isento = null, ligado = true } = {}) {
    const agora = this.now();
    const limite = agora - SEM_SINAL_MS;
    const dia = new Date(agora).toISOString().slice(0, 10);
    const lista = [];
    for (const [id, o] of this.pessoas) {
      if (!o.pos || o.visto < limite) continue;
      const procurando = o.rolê !== null && o.rolê !== undefined;
      if (!procurando) {
        if (!ligado) continue;
        if (!(isento && isento(id)) && this.parado(o, agora)) continue;
      }
      lista.push({ id, o, procurando, aprox: null });
    }
    await Promise.all(
      lista.map(async (x) => {
        x.aprox = applyOffset(x.o.pos.lat, x.o.pos.lon, await this.desvio(x.o.uid, dia));
      }),
    );
    return lista;
  }

  // Lista para um "espectador" a partir dos alvos já resolvidos: a própria conexão da presença ou um
  // leitor (tipo oposto de veículo, ou quem ficou invisível), que não está na presença. O
  // pertencimento compara a posição REAL de quem pergunta com a posição APROXIMADA do alvo: senão,
  // mexer a própria posição e o raio revelaria a posição real do alvo por busca binária. Pelo mesmo
  // motivo o corte em 60 e a ordem usam a distância até a posição aproximada.
  //   viewer: { connId?, uid, pos, rolê? (null = não procura), completo? (default true) }
  listaDe(viewer, alvos, { oculta = null } = {}) {
    if (!viewer?.pos) return [];
    const completo = viewer.completo ?? true;
    const meuRolê = viewer.rolê ?? null;
    const escolhidos = [];
    for (const { id, o, procurando, aprox } of alvos) {
      if (id === viewer.connId || o.uid === viewer.uid) continue;
      if (!procurando && !completo) continue; // cliente antigo: só quem procura
      if (oculta && oculta(o.uid)) continue;
      // Quem procura vê quem procura até o raio do rolê; todo o resto vale 5 km.
      const raioM = (meuRolê && procurando ? meuRolê.raioKm : RAIO_BONECOS_KM) * 1000;
      const d = distanceM(viewer.pos, aprox);
      if (d > raioM) continue;
      escolhidos.push({ d, o, procurando, aprox });
    }
    escolhidos.sort((x, y) => x.d - y.d);
    return escolhidos.slice(0, MAX_BONECOS).map(({ o, procurando, aprox }) => {
      const item = {
        sessao: o.sessao,
        lat: aprox.lat,
        lon: aprox.lon,
        rumo: arredRumo(o.pos.rumo),
        veiculo: o.veiculo ?? "moto",
        procurando,
        combina: !!(meuRolê && procurando && combina(meuRolê, o.rolê)),
      };
      if (procurando) {
        item.ritmo = o.rolê.ritmo;
        item.distancia = o.rolê.distancia;
        item.parada = o.rolê.parada;
      }
      return item;
    });
  }

  // Remove quem procura rolê e está sem sinal há mais de 120 s e devolve as conexões removidas.
  // Quem está só visível não é removido (some das listas sozinho e volta com a próxima posição).
  expire() {
    const limite = this.now() - SEM_SINAL_MS;
    const removidas = [];
    for (const [id, p] of this.pessoas) {
      if (p.visto < limite && p.rolê !== null && p.rolê !== undefined) removidas.push(id);
    }
    for (const id of removidas) this.pessoas.delete(id);
    return removidas;
  }

  // Estado de uma conexão em forma serializável (para o anexo do WebSocket) ou null.
  export(connId) {
    const p = this.pessoas.get(connId);
    return p ? structuredClone(p) : null;
  }

  // Restaura uma conexão a partir de export() depois da hibernação.
  import(connId, dados) {
    const p = structuredClone(dados);
    if (p.rolê === undefined) p.rolê = null;
    if (!Array.isArray(p.hist)) p.hist = [];
    this.pessoas.set(connId, p);
  }
}
