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

async function conectar(stub, uid, { veic = "m", ro = false } = {}) {
  const headers = { Upgrade: "websocket", "x-rumo-uid": uid, "x-rumo-cell": CELL, "x-rumo-veic": veic };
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
// Pessoa visível (app novo) numa posição.
async function boneco(stub, uid, dLat = 0, opts = {}) {
  const c = await conectar(stub, uid, opts);
  c.enviar({ t: "visivel", v: true });
  c.enviar(posMsg(BASE.lat + dLat, BASE.lon));
  return c;
}
const presencas = (stub) => runInDurableObject(stub, (inst) => inst.presence.pessoas.size);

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
    await runInDurableObject(q.moto, (inst) => {
      const t = Date.now();
      inst.now = () => t + 15_000;
    });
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
});
