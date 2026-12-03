// Integração dos "bonecos por perto" na Celula (Durable Object de verdade) com a Conta real:
// presença só visível, leitor do tipo oposto (ro), invisível na hora, limites e kill switch.
// Rodar com: npm run test:int
import { describe, it, expect } from "vitest";
import { env, runInDurableObject, runDurableObjectAlarm } from "cloudflare:test";

const ROLE = { t: "procurar", ritmo: "moderado", distancia: "50a150", parada: "cafe", raioKm: 5 };
const BASE = { lat: -20.3, lon: -40.3 };
const CELL = "-21:-41";
const posMsg = (lat, lon, extra = {}) => ({ t: "posicao", lat, lon, rumo: 94, vel: 40, distKm: null, etaMin: null, ...extra });

let contador = 0;
const unico = (p) => `${p}-${++contador}-${Math.random().toString(36).slice(2, 8)}`;
// Um par de Celulas do mesmo quadrado: a de moto (nome puro) e a de carro ("c|nome"), como o Worker faz.
function quadrado() {
  const nome = unico("bon");
  return {
    moto: env.CELULA.get(env.CELULA.idFromName(nome)),
    carro: env.CELULA.get(env.CELULA.idFromName(`c|${nome}`)),
  };
}

async function conectar(stub, uid, { veic = "m", ro = false, cell = CELL } = {}) {
  const headers = { Upgrade: "websocket", "x-rumo-uid": uid, "x-rumo-cell": cell, "x-rumo-veic": veic };
  if (ro) headers["x-rumo-ro"] = "1";
  const resp = await stub.fetch("https://celula/ws", { headers });
  expect(resp.status).toBe(101);
  const ws = resp.webSocket;
  ws.accept();
  const c = { ws, uid, recebidas: [], fechou: false };
  ws.addEventListener("message", (e) => { c.recebidas.push(JSON.parse(e.data)); });
  ws.addEventListener("close", () => { c.fechou = true; });
  c.enviar = (m) => ws.send(JSON.stringify(m));
  return c;
}
const dormir = (ms) => new Promise((r) => setTimeout(r, ms));
async function esperar(pred, ms = 4000) {
  const fim = Date.now() + ms;
  while (Date.now() < fim) {
    if (pred()) return true;
    await dormir(25);
  }
  return pred();
}
const listas = (c) => c.recebidas.filter((m) => m.t === "vizinhos");
const lista = (c) => listas(c).at(-1)?.lista;
const erro = (c, codigo) => c.recebidas.some((m) => m.t === "erro" && m.codigo === codigo);
const ok = (c, ref) => c.recebidas.some((m) => m.t === "ok" && m.ref === ref);
const semUid = (...cs) => {
  for (const c of cs) {
    const todo = JSON.stringify(c.recebidas);
    expect(todo).not.toContain("uid-");
    expect(todo.toLowerCase()).not.toContain('"uid"');
  }
};
const presencas = (stub) => runInDurableObject(stub, (inst) => inst.presence.pessoas.size);
// Adianta o relógio da Celula (o piso de 10 s entre posições vale de verdade aqui).
const avancar = (stub, ms) => runInDurableObject(stub, (inst) => {
  const antes = inst.now;
  inst.now = () => antes() + ms;
});
// Espera a Celula registrar a posição de `uid` na presença.
async function esperarPosicao(stub, uid) {
  for (let i = 0; i < 80; i++) {
    const tem = await runInDurableObject(stub, (inst) => [...inst.presence.pessoas.values()].some((p) => p.uid === uid && p.pos));
    if (tem) return;
    await dormir(25);
  }
  throw new Error(`sem posição de ${uid}`);
}
// Pessoa visível (app novo). Rodada 1: só aparece depois de se afastar 30 m da primeira posição,
// então chega andando 44 m (em 11 s do relógio da Celula) até a posição final.
async function boneco(stub, uid, dLat = 0, opts = {}) {
  const c = await conectar(stub, uid, opts);
  c.enviar({ t: "visivel", v: true });
  c.enviar(posMsg(BASE.lat + dLat - 0.0004, BASE.lon));
  await esperarPosicao(stub, uid);
  await avancar(stub, 11_000);
  c.enviar(posMsg(BASE.lat + dLat, BASE.lon));
  return c;
}

describe("bonecos por perto na Celula", { timeout: 30000 }, () => {
  it("moto e carro se veem pelo leitor do tipo oposto (ro), sem anel e sem uid; o leitor não é presença", async () => {
    const q = quadrado();
    const uM = unico("uid-moto"), uC = unico("uid-carro");
    const m = await boneco(q.moto, uM, 0, { veic: "m" });
    const c = await boneco(q.carro, uC, 0.01, { veic: "c" });
    // Cada um lê o quadrado do tipo oposto.
    const mLe = await conectar(q.carro, uM, { veic: "c", ro: true });
    const cLe = await conectar(q.moto, uC, { veic: "m", ro: true });
    mLe.enviar(posMsg(BASE.lat, BASE.lon));
    cLe.enviar(posMsg(BASE.lat + 0.01, BASE.lon));

    expect(await esperar(() => lista(mLe)?.length === 1 && lista(cLe)?.length === 1)).toBe(true);
    const vistoPelaMoto = lista(mLe)[0];
    expect(vistoPelaMoto).toMatchObject({ veiculo: "carro", procurando: false, combina: false, rumo: 90 });
    expect(Object.keys(vistoPelaMoto).sort()).toEqual(["combina", "lat", "lon", "procurando", "rumo", "sessao", "veiculo"]);
    expect(vistoPelaMoto.lat).not.toBe(BASE.lat + 0.01); // posição desviada, nunca a real
    expect(lista(cLe)[0]).toMatchObject({ veiculo: "moto", procurando: false, combina: false });
    // Nas próprias Celulas, ninguém do mesmo tipo: lista vazia.
    expect(lista(m) ?? []).toEqual([]);
    // O leitor não conta como presença: cada Celula só tem quem publica.
    expect(await presencas(q.moto)).toBe(1);
    expect(await presencas(q.carro)).toBe(1);
    semUid(m, c, mLe, cLe);
  });

  it("invisível some da lista dos outros na hora (sem esperar 2 s) e não reaparece com posicao; continua vendo", async () => {
    const q = quadrado();
    const a = await boneco(q.moto, unico("uid-ana"));
    const b = await boneco(q.moto, unico("uid-bia"), 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    // Todos acabaram de receber lista: o próximo envio normal só sairia em 2 s.
    await runInDurableObject(q.moto, (inst) => {
      const agora = inst.now();
      for (const k of inst.ultimoEnvio.keys()) inst.ultimoEnvio.set(k, agora);
    });
    const antes = listas(a).length;
    const t0 = Date.now();
    b.enviar({ t: "visivel", v: false });
    expect(await esperar(() => listas(a).length > antes && lista(a).length === 0, 1500)).toBe(true);
    expect(Date.now() - t0).toBeLessThan(1500);
    expect(await presencas(q.moto)).toBe(1);

    // Posição depois de invisível não publica (vira só a posição de quem olha).
    await avancar(q.moto, 15_000);
    b.enviar(posMsg(BASE.lat + 0.0012, BASE.lon));
    await dormir(2500);
    expect(lista(a)).toEqual([]);
    expect(erro(b, "nao_procurando")).toBe(false);
    expect(await presencas(q.moto)).toBe(1);
    // B continua vendo A.
    expect(await esperar(() => lista(b)?.length === 1)).toBe(true);
    semUid(a, b);
  });

  it("procurar exige estar visível quando a pessoa ficou invisível; procurando aparece uma vez com procurando:true", async () => {
    const q = quadrado();
    const r = await boneco(q.moto, unico("uid-rui"));
    r.enviar(ROLE);
    const v = await boneco(q.moto, unico("uid-vera"), 0.002);
    expect(await esperar(() => lista(v)?.length === 1 && lista(v)[0].procurando === true)).toBe(true);
    expect(lista(v)[0]).toMatchObject({ procurando: true, combina: false, ritmo: "moderado", veiculo: "moto" });
    expect(lista(r)?.length).toBe(1);
    expect(lista(r)[0]).toMatchObject({ procurando: false, combina: false });
    // parar: continua visível como boneco
    r.enviar({ t: "parar" });
    expect(await esperar(() => lista(v)?.length === 1 && lista(v)[0].procurando === false)).toBe(true);
    // invisível: procurar é recusado
    v.enviar({ t: "visivel", v: false });
    v.enviar(ROLE);
    expect(await esperar(() => erro(v, "invisivel"))).toBe(true);
    semUid(r, v);
  });

  it("ficar invisível cancela a proposta aberta da pessoa", async () => {
    const q = quadrado();
    const a = await boneco(q.moto, unico("uid-ana"));
    a.enviar(ROLE);
    await dormir(200);
    a.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    // (ficar invisível nunca espera o intervalo de 2 s do `visivel`)
    expect(await esperar(() => a.recebidas.some((m) => m.t === "encontro"))).toBe(true);
    a.enviar({ t: "visivel", v: false });
    expect(await esperar(() => a.recebidas.some((m) => m.t === "fim" && m.motivo === "cancelado"))).toBe(true);
    expect(await runInDurableObject(q.moto, (inst) => inst.enc.encontros.size)).toBe(0);
  });

  it("bloquear e denunciar aceitam a sessão de quem está só visível; o bloqueio some dos dois mapas", async () => {
    const q = quadrado();
    const uA = unico("uid-ana"), uB = unico("uid-bia"), uC = unico("uid-caio");
    const a = await boneco(q.moto, uA);
    const b = await boneco(q.moto, uB, 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    a.enviar({ t: "bloquear", sessao: lista(a)[0].sessao });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    expect(await esperar(() => lista(a)?.length === 0 && lista(b)?.length === 0)).toBe(true);

    // Denúncia de um visível-só, por um leitor do tipo oposto (mesma tabela de presença).
    const cLe = await conectar(q.moto, uC, { veic: "m", ro: true });
    cLe.enviar(posMsg(BASE.lat, BASE.lon));
    expect(await esperar(() => lista(cLe)?.length === 2)).toBe(true);
    cLe.enviar({ t: "denunciar", sessao: lista(cLe)[0].sessao, motivo: "incomodo" });
    expect(await esperar(() => ok(cLe, "denuncia"))).toBe(true);
    semUid(a, b, cLe);
  });

  it("BONECOS_LIGADO desligada: visivel responde indisponivel e o leitor não recebe ninguém", async () => {
    const q = quadrado();
    await runInDurableObject(q.moto, (inst) => { inst.env = { ...inst.env, BONECOS_LIGADO: "0" }; });
    const a = await conectar(q.moto, unico("uid-ana"));
    a.enviar({ t: "visivel", v: true });
    expect(await esperar(() => erro(a, "indisponivel"))).toBe(true);
    expect(await presencas(q.moto)).toBe(0);
    const le = await conectar(q.moto, unico("uid-le"), { ro: true });
    le.enviar(posMsg(BASE.lat, BASE.lon));
    expect(await esperar(() => erro(le, "indisponivel"))).toBe(true);
  });

  it("o 501º visível do quadrado recebe cheio e não aparece", async () => {
    const q = quadrado();
    await runInDurableObject(q.moto, (inst) => {
      const agora = inst.now();
      for (let i = 0; i < 500; i++) {
        inst.presence.pessoas.set(`falso-${i}`, {
          uid: `falso-${i}`, sessao: `f${i}`, rolê: null, vis: true, veiculo: "moto",
          pos: { lat: -21.5, lon: -41.5, rumo: null }, posEm: agora, visto: agora, hist: [],
        });
      }
    });
    const a = await conectar(q.moto, unico("uid-ana"));
    a.enviar({ t: "visivel", v: true });
    expect(await esperar(() => erro(a, "cheio"))).toBe(true);
    expect(await presencas(q.moto)).toBe(500);
  });

  it("pessoa suspensa: visivel responde suspenso", async () => {
    const q = quadrado();
    const uS = unico("uid-sus");
    await env.CONTA.get(env.CONTA.idFromName(uS)).fetch("https://conta/suspensao?acao=por", { method: "POST" });
    const s = await conectar(q.moto, uS);
    s.enviar({ t: "visivel", v: true });
    expect(await esperar(() => erro(s, "suspenso"))).toBe(true);
    expect(await presencas(q.moto)).toBe(0);
  });

  it("leitor (ro) não publica, não procura e não é fechado pela expiração da presença", async () => {
    const q = quadrado();
    const a = await boneco(q.moto, unico("uid-ana"));
    const le = await conectar(q.moto, unico("uid-le"), { ro: true });
    le.enviar({ t: "visivel", v: true });
    le.enviar(ROLE);
    le.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    expect(await esperar(() => le.recebidas.filter((m) => m.codigo === "somente_leitura").length === 3)).toBe(true);
    le.enviar(posMsg(BASE.lat + 0.001, BASE.lon));
    expect(await esperar(() => lista(le)?.length === 1)).toBe(true);
    expect(await presencas(q.moto)).toBe(1);
    await dormir(300);
    expect(lista(a) ?? []).toEqual([]); // A não vê o leitor
    await runInDurableObject(q.moto, (inst) => {
      const t = Date.now();
      inst.now = () => t + 121_000;
    });
    expect(await runDurableObjectAlarm(q.moto)).toBe(true);
    await dormir(200);
    expect(le.fechou).toBe(false);
    semUid(a, le);
  });

  it("cliente antigo (v=m sem ro, sem visivel) continua igual: vê só quem procura, no raio do rolê", async () => {
    const q = quadrado();
    const antigo = await conectar(q.moto, unico("uid-antigo"));
    antigo.enviar(ROLE);
    antigo.enviar(posMsg(BASE.lat, BASE.lon));
    const r = await conectar(q.moto, unico("uid-rui"));
    r.enviar(ROLE);
    r.enviar(posMsg(BASE.lat + 0.001, BASE.lon));
    await boneco(q.moto, unico("uid-vera"), 0.002); // só visível: o antigo não vê
    expect(await esperar(() => lista(antigo)?.length === 1)).toBe(true);
    await dormir(2300);
    expect(lista(antigo).length).toBe(1);
    expect(lista(antigo)[0]).toMatchObject({ procurando: true, combina: true, ritmo: "moderado", distancia: "50a150", parada: "cafe" });
    // parar do antigo: sai e recebe lista vazia, como antes
    antigo.enviar({ t: "parar" });
    expect(await esperar(() => lista(antigo)?.length === 0)).toBe(true);
    semUid(antigo, r);
  });

  // --- Rodada 1 ---

  it("recém-chegado parado não aparece até se afastar 30 m da primeira posição", async () => {
    const q = quadrado();
    const a = await boneco(q.moto, unico("uid-ana"));
    const uB = unico("uid-bia");
    const b = await conectar(q.moto, uB);
    b.enviar({ t: "visivel", v: true });
    b.enviar(posMsg(BASE.lat + 0.001, BASE.lon));
    await esperarPosicao(q.moto, uB);
    await dormir(2300);
    expect(lista(a) ?? []).toEqual([]);
    await avancar(q.moto, 11_000);
    b.enviar(posMsg(BASE.lat + 0.0014, BASE.lon)); // 44 m da primeira
    expect(await esperar(() => lista(a)?.length === 1)).toBe(true);
    semUid(a, b);
  });

  it("bloqueio feito pelo leitor vale na hora também na Celula do outro tipo (moto <-> carro)", async () => {
    // Nomes de produção: moto = quadrado puro, carro = "c|quadrado" (a Celula acha a outra por eles).
    const cell = `-${3 + (contador % 5)}:-${50 + (contador % 7)}`;
    const moto = env.CELULA.get(env.CELULA.idFromName(cell));
    const carro = env.CELULA.get(env.CELULA.idFromName(`c|${cell}`));
    const uM = unico("uid-moto"), uC = unico("uid-carro");
    const m = await boneco(moto, uM, 0, { veic: "m", cell });
    const c = await boneco(carro, uC, 0.001, { veic: "c", cell });
    const mLe = await conectar(carro, uM, { veic: "c", ro: true, cell });
    const cLe = await conectar(moto, uC, { veic: "m", ro: true, cell });
    mLe.enviar(posMsg(BASE.lat, BASE.lon));
    cLe.enviar(posMsg(BASE.lat + 0.001, BASE.lon));
    expect(await esperar(() => lista(mLe)?.length === 1 && lista(cLe)?.length === 1)).toBe(true);
    mLe.enviar({ t: "bloquear", sessao: lista(mLe)[0].sessao });
    expect(await esperar(() => ok(mLe, "bloqueio"))).toBe(true);
    // Some dos dois mapas sem esperar a releitura de 5 min da Conta.
    expect(await esperar(() => lista(mLe)?.length === 0 && lista(cLe)?.length === 0, 2000)).toBe(true);
    semUid(m, c, mLe, cLe);
  });

  it("visivel repetido não empurra lista; mais de 1 por 2 s dá espera sem mudar; ficar invisível nunca espera", async () => {
    const q = quadrado();
    const a = await boneco(q.moto, unico("uid-ana"));
    const b = await boneco(q.moto, unico("uid-bia"), 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    await dormir(2300);
    const antes = listas(b).length;
    a.enviar({ t: "visivel", v: true }); // nada muda
    await dormir(2500);
    expect(listas(b).length).toBe(antes);
    expect(a.recebidas.some((m) => m.t === "erro")).toBe(false);
    // visível -> invisível logo depois de outro `visivel`: nunca espera
    a.enviar({ t: "visivel", v: false });
    expect(await esperar(() => lista(b)?.length === 0, 1500)).toBe(true);
    // invisível -> visível em menos de 2 s: espera, e continua invisível
    a.enviar({ t: "visivel", v: true });
    expect(await esperar(() => erro(a, "espera"))).toBe(true);
    expect(await presencas(q.moto)).toBe(1);
  });

  it("repetir visivel:false nunca dá espera (no-op), mesmo sem nunca ter ficado visível", async () => {
    const q = quadrado();
    const a = await conectar(q.moto, unico("uid-ana"));
    a.enviar({ t: "visivel", v: false });
    a.enviar({ t: "visivel", v: false });
    a.enviar({ t: "visivel", v: false });
    await dormir(400);
    expect(a.recebidas.some((m) => m.t === "erro")).toBe(false);
    expect(await runInDurableObject(q.moto, (inst) => inst.ctx.getWebSockets()[0].deserializeAttachment().invisivel)).toBe(true);
  });

  it("ficar invisível cancela a proposta do dono mesmo se ele já saiu da presença", async () => {
    const q = quadrado();
    const a = await boneco(q.moto, unico("uid-ana"));
    a.enviar(ROLE);
    await dormir(200);
    a.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    expect(await esperar(() => a.recebidas.some((m) => m.t === "encontro"))).toBe(true);
    await runInDurableObject(q.moto, (inst) => { for (const id of [...inst.presence.pessoas.keys()]) inst.presence.leave(id); });
    a.enviar({ t: "visivel", v: false });
    expect(await esperar(() => a.recebidas.some((m) => m.t === "fim" && m.motivo === "cancelado"))).toBe(true);
    expect(await runInDurableObject(q.moto, (inst) => inst.enc.encontros.size)).toBe(0);
    expect(await runInDurableObject(q.moto, (inst) => inst.ctx.getWebSockets()[0].deserializeAttachment().encId)).toBe(null);
  });

  it("bonecos desligados: invisível que pede visivel:true recebe indisponivel e volta a poder procurar rolê", async () => {
    const q = quadrado();
    const a = await conectar(q.moto, unico("uid-ana"));
    a.enviar({ t: "visivel", v: false });
    await dormir(200);
    await runInDurableObject(q.moto, (inst) => { inst.env = { ...inst.env, BONECOS_LIGADO: "0" }; });
    await avancar(q.moto, 2_100); // passa o intervalo de 2 s do `visivel`
    a.enviar({ t: "visivel", v: true });
    expect(await esperar(() => erro(a, "indisponivel"))).toBe(true);
    a.enviar(ROLE);
    await dormir(300);
    expect(erro(a, "invisivel")).toBe(false);
    expect(await presencas(q.moto)).toBe(1);
  });

  it("cada rodada de envio monta os alvos uma vez só para todos que olham", async () => {
    const q = quadrado();
    const cs = [];
    for (let i = 0; i < 3; i++) cs.push(await boneco(q.moto, unico(`uid-p${i}`), 0.001 * i));
    expect(await esperar(() => cs.every((c) => lista(c)?.length === 2))).toBe(true);
    await dormir(2300);
    const antes = cs.map((c) => listas(c).length);
    await runInDurableObject(q.moto, (inst) => {
      inst.contaAlvos = 0;
      const original = inst.presence.alvos.bind(inst.presence);
      inst.presence.alvos = (...x) => {
        inst.contaAlvos++;
        return original(...x);
      };
      inst.mudou(true);
    });
    expect(await esperar(() => cs.every((c, i) => listas(c).length > antes[i]))).toBe(true);
    expect(await runInDurableObject(q.moto, (inst) => inst.contaAlvos)).toBe(1);
  });

  it("amigo_confirmado nunca é entregue pelo leitor ro", async () => {
    const q = quadrado();
    const u = unico("uid-le");
    await conectar(q.moto, u, { ro: true });
    const caminhos = await runInDurableObject(q.moto, async (inst) => {
      const lista = [];
      const original = inst.chamarConta.bind(inst);
      inst.chamarConta = (uid, caminho, ...resto) => {
        lista.push(caminho);
        return original(uid, caminho, ...resto);
      };
      await inst.entregarAmigosAgora(u);
      return lista;
    });
    expect(caminhos.some((c) => c.startsWith("/amigos-confirmados"))).toBe(false);
  });

  it("voltar depois de mais de 120 s sem sinal respeita o limite de 500", async () => {
    const q = quadrado();
    const a = await boneco(q.moto, unico("uid-ana"));
    await dormir(200);
    await runInDurableObject(q.moto, (inst) => {
      const agora = inst.now();
      for (const p of inst.presence.pessoas.values()) p.visto = agora - 121_000;
      for (let i = 0; i < 500; i++) {
        inst.presence.pessoas.set(`falso-${i}`, {
          uid: `falso-${i}`, sessao: `f${i}`, rolê: null, vis: true, veiculo: "moto",
          pos: { lat: -21.5, lon: -41.5, rumo: null }, posEm: agora, visto: agora, hist: [],
        });
      }
    });
    await avancar(q.moto, 11_000);
    a.enviar(posMsg(BASE.lat + 0.0001, BASE.lon));
    expect(await esperar(() => erro(a, "cheio"))).toBe(true);
    expect(await presencas(q.moto)).toBe(500);
  });

  it("bonecos desligados: posicao de quem está só visível responde indisponivel; quem procura segue", async () => {
    const q = quadrado();
    const a = await boneco(q.moto, unico("uid-ana"));
    const r = await boneco(q.moto, unico("uid-rui"), 0.001);
    r.enviar(ROLE);
    await dormir(200);
    await runInDurableObject(q.moto, (inst) => { inst.env = { ...inst.env, BONECOS_LIGADO: "0" }; });
    await avancar(q.moto, 11_000);
    a.enviar(posMsg(BASE.lat + 0.0001, BASE.lon));
    r.enviar(posMsg(BASE.lat + 0.0011, BASE.lon));
    expect(await esperar(() => erro(a, "indisponivel"))).toBe(true);
    await dormir(300);
    expect(erro(r, "indisponivel")).toBe(false);
  });

  it("pior caso do anexo do socket (uid de 128, lim, ultima, leitura, encontro, histórico cheio) fica abaixo de 2 KB", async () => {
    const q = quadrado();
    const uid = "u".repeat(128);
    const c = await conectar(q.moto, uid);
    c.enviar({ t: "visivel", v: true });
    c.enviar({ ...ROLE, raioKm: 12.345678901234 });
    await dormir(200);
    const r = await runInDurableObject(q.moto, (inst) => {
      const ws = inst.ctx.getWebSockets()[0];
      const a = ws.deserializeAttachment();
      let t = inst.now();
      for (let k = 0; k < 40; k++) {
        t += 10_000;
        inst.now = () => t;
        inst.presence.update(a.connId, { lat: -20.123456789012345 - k * 1.234567e-4, lon: -40.98765432109876, rumo: 123.45678901234, vel: 40.1234567 });
      }
      Object.assign(a, {
        exp: 1999999999,
        cell: "-21:-41",
        enc: "0123456789abcdef",
        encSessao: "0123456789abcdef",
        encId: "fedcba9876543210",
        lim: { propostaAte: t + 4999.123456, entrarAte: t + 1999.123456, recusaAte: t + 299999.123456, recusaCodigo: "ja_tem_proposta" },
        visto: t,
        ultima: { lat: -20.123456789012345, lon: -40.98765432109876, t },
        leitura: { lat: -20.123456789012345, lon: -40.98765432109876 },
      });
      inst.guardar(ws, a); // serializeAttachment recusa acima de 2 KB
      return JSON.stringify(ws.deserializeAttachment()).length;
    });
    console.log(`anexo no pior caso: ${r} bytes (JSON)`);
    expect(r).toBeLessThan(2048);
  });
});
