// Integração de bloqueios e denúncias na Celula (Durable Object de verdade) com a Conta real.
// Rodar com: npm run test:int
import { describe, it, expect } from "vitest";
import { env, runInDurableObject, runDurableObjectAlarm } from "cloudflare:test";

const ROLE = { t: "procurar", ritmo: "moderado", distancia: "50a150", parada: "cafe", raioKm: 5 };
const BASE = { lat: -20.3, lon: -40.3 };
const CELL = "-21:-41";
const posMsg = (lat, lon) => ({ t: "posicao", lat, lon, rumo: 90, vel: 40, distKm: null, etaMin: null });

let contador = 0;
const unico = (p) => `${p}-${++contador}-${Math.random().toString(36).slice(2, 8)}`;
const novaCelula = () => env.CELULA.get(env.CELULA.idFromName(unico("blk")));

async function conectar(stub, uid, extra = {}) {
  const resp = await stub.fetch("https://celula/ws", {
    headers: { Upgrade: "websocket", "x-rumo-uid": uid, "x-rumo-cell": CELL, ...extra },
  });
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
const tipo = (c, t) => c.recebidas.filter((m) => m.t === t);
const ultimo = (c, t) => tipo(c, t).at(-1);
const lista = (c) => ultimo(c, "vizinhos")?.lista;
const erro = (c, codigo) => c.recebidas.some((m) => m.t === "erro" && m.codigo === codigo);
const ok = (c, ref) => c.recebidas.some((m) => m.t === "ok" && m.ref === ref);

// Conecta uma pessoa procurando, em posição própria (todas a poucos metros uma da outra).
async function pessoa(stub, uid, dLat = 0) {
  const c = await conectar(stub, uid);
  c.enviar(ROLE);
  c.enviar(posMsg(BASE.lat + dLat, BASE.lon));
  return c;
}
// Zera o limite de ritmo (1 bloquear/denunciar a cada 2 s) para não esperar nos testes.
const livre = (stub) => runInDurableObject(stub, (inst) => { inst.ritmoSeg.clear(); });

// Descobre a sessão de cada vizinho de `c` (lista com uma pessoa só).
const unicaSessao = (c) => lista(c)[0].sessao;

describe("bloqueio na Celula", { timeout: 20000 }, () => {
  it("A bloqueia B: somem um do outro, C continua vendo os dois, e vale numa nova conexão", async () => {
    const stub = novaCelula();
    const uA = unico("uid-ana"), uB = unico("uid-bruno"), uC = unico("uid-carla");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, uB, 0.001);
    const c = await pessoa(stub, uC, 0.002);
    expect(await esperar(() => lista(a)?.length === 2 && lista(b)?.length === 2 && lista(c)?.length === 2)).toBe(true);

    // A escolhe B pela sessão que enxerga (a de menor lat é a mais perto de A: B).
    const bSess = lista(a).find((v) => Math.abs(v.lat - (BASE.lat + 0.001)) < 0.0045).sessao;
    // Desvio de até 100 m pode confundir B e C (111 m de distância): pega por exclusão testando.
    const alvo = lista(a).map((v) => v.sessao);
    expect(alvo).toContain(bSess);

    // Bloqueia cada candidato até acertar B: B é o que, depois do bloqueio, deixa de ver A.
    a.enviar({ t: "bloquear", sessao: bSess });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    await esperar(() => lista(a)?.length === 1 && lista(c)?.length === 2);
    expect(lista(a).length).toBe(1);
    // O bloqueado é quem sumiu de A; some A dele também.
    const quemFicou = lista(a)[0].sessao;
    expect(quemFicou).not.toBe(bSess);
    const bloqueado = [b, c].find((x) => lista(x).length === 1);
    expect(bloqueado).toBeDefined();
    const livre = bloqueado === b ? c : b;
    expect(lista(livre).length).toBe(2);

    // Nova conexão de cada um (nova sessão): o bloqueio continua valendo.
    const uidBloqueado = bloqueado === b ? uB : uC;
    a.ws.close(1000, "x");
    bloqueado.ws.close(1000, "x");
    await dormir(300);
    const a2 = await pessoa(stub, uA);
    const b2 = await pessoa(stub, uidBloqueado, bloqueado === b ? 0.001 : 0.002);
    await dormir(2500);
    expect(lista(a2).length).toBe(1);
    expect(lista(b2).length).toBe(1);
    for (const x of [a, b, c, a2, b2]) {
      const todo = JSON.stringify(x.recebidas);
      expect(todo).not.toContain("uid-");
      expect(todo.toLowerCase()).not.toContain('"uid"');
    }
  });

  it("proposta de A não aparece para B (e a de B não aparece para A); C vê as duas; B recebe inexistente ao entrar", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b"), uC = unico("uid-c");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, uB, 0.001);
    const c = await pessoa(stub, uC, 0.002);
    expect(await esperar(() => lista(a)?.length === 2 && lista(b)?.length === 2)).toBe(true);
    // B propõe; A e C veem a proposta. Depois B bloqueia uma das sessões vizinhas e vê-se quem sumiu.
    b.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    expect(await esperar(() => ultimo(b, "encontro"))).toBeTruthy();
    expect(await esperar(() => ultimo(a, "propostas")?.lista.length === 1 && ultimo(c, "propostas")?.lista.length === 1)).toBe(true);
    const idEnc = ultimo(b, "encontro").id;

    // B bloqueia a sessão de quem for A (e não C): bloqueia uma e vê quem sumiu.
    const candidatos = lista(b).map((v) => v.sessao);
    b.enviar({ t: "bloquear", sessao: candidatos[0] });
    expect(await esperar(() => ok(b, "bloqueio"))).toBe(true);
    await esperar(() => lista(b)?.length === 1);
    const bloqueadoPorB = [a, c].find((x) => ultimo(x, "propostas")?.lista.length === 0) ??
      (await esperar(() => [a, c].some((x) => ultimo(x, "propostas")?.lista.length === 0)) &&
        [a, c].find((x) => ultimo(x, "propostas")?.lista.length === 0));
    expect(bloqueadoPorB).toBeDefined();
    const livre = bloqueadoPorB === a ? c : a;
    expect(ultimo(livre, "propostas").lista.length).toBe(1);

    // O bloqueado tenta entrar por uma conexão extra: inexistente, sem revelar o motivo.
    const uidBloqueado = bloqueadoPorB === a ? uA : uC;
    const extra = await conectar(stub, uidBloqueado, { "x-rumo-enc": idEnc });
    extra.enviar({ t: "entrar", id: idEnc });
    expect(await esperar(() => erro(extra, "inexistente"))).toBe(true);
    expect(extra.recebidas.some((m) => m.codigo === "cheio")).toBe(false);
    expect(ultimo(extra, "encontro")).toBeUndefined();
    // Quem não é bloqueado entra normalmente.
    const uidLivre = livre === a ? uA : uC;
    const extra2 = await conectar(stub, uidLivre, { "x-rumo-enc": idEnc });
    extra2.enviar({ t: "entrar", id: idEnc });
    expect(await esperar(() => ultimo(extra2, "encontro"))).toBeTruthy();
  });

  it("bloqueio simétrico: a proposta do bloqueador some para o bloqueado e a do bloqueado some para o bloqueador", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, uB, 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    a.enviar({ t: "bloquear", sessao: unicaSessao(a) });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    expect(await esperar(() => lista(a).length === 0 && lista(b).length === 0)).toBe(true);

    a.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    expect(await esperar(() => ultimo(a, "encontro"))).toBeTruthy();
    const idA = ultimo(a, "encontro").id;
    await dormir(2300);
    expect(ultimo(b, "propostas")?.lista ?? []).toEqual([]);
    const bExtra = await conectar(stub, uB, { "x-rumo-enc": idA });
    bExtra.enviar({ t: "entrar", id: idA });
    expect(await esperar(() => erro(bExtra, "inexistente"))).toBe(true);

    // E o inverso: proposta de B (bloqueado) não aparece para A (bloqueador).
    const b2 = await pessoa(stub, unico("uid-b2"), 0.0015);
    b2.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    expect(await esperar(() => ultimo(b2, "encontro"))).toBeTruthy();
    // b2 é outra pessoa (não bloqueada): A a vê. Já a proposta de B:
    b.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    expect(await esperar(() => ultimo(b, "encontro"))).toBeTruthy();
    expect(await esperar(() => ultimo(a, "propostas")?.lista.length === 1)).toBe(true); // só a de b2
    expect(ultimo(a, "propostas").lista[0].id).toBe(ultimo(b2, "encontro").id);
  });

  it("bloquear a si mesmo é recusado; sessão desconhecida: inexistente; mensagem inválida: mensagem_invalida", async () => {
    const stub = novaCelula();
    const a = await pessoa(stub, unico("uid-a"));
    const b = await pessoa(stub, unico("uid-b"), 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    // A sessão de B vista por A, e a própria sessão de A vista por B: a própria é recusada.
    const aSessVistaPorB = unicaSessao(b);
    a.enviar({ t: "bloquear", sessao: "ffffffffffffffff" });
    expect(await esperar(() => erro(a, "inexistente"))).toBe(true);
    a.enviar({ t: "bloquear", sessao: "uid-a" });
    expect(await esperar(() => erro(a, "mensagem_invalida"))).toBe(true);
    await livre(stub);
    // B manda a própria sessão (a que A enxerga dele): recusado como sessao_propria.
    const bSess = unicaSessao(a);
    b.enviar({ t: "bloquear", sessao: bSess });
    expect(await esperar(() => erro(b, "sessao_propria"))).toBe(true);
    await livre(stub);
    b.enviar({ t: "denunciar", sessao: bSess, motivo: "outro" });
    expect(await esperar(() => b.recebidas.filter((m) => m.codigo === "sessao_propria").length === 2)).toBe(true);
    expect(aSessVistaPorB).not.toBe(bSess);
    // Nada mudou: ainda se veem.
    await dormir(200);
    expect(lista(a).length).toBe(1);
    expect(lista(b).length).toBe(1);
  });

  it("bloqueio atualiza na hora as conexões ativas de B (não espera 2 s) e a de A", async () => {
    const stub = novaCelula();
    const a = await pessoa(stub, unico("uid-a"));
    const b = await pessoa(stub, unico("uid-b"), 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    const antes = Date.now();
    a.enviar({ t: "bloquear", sessao: unicaSessao(a) });
    expect(await esperar(() => lista(b)?.length === 0 && lista(a)?.length === 0, 1500)).toBe(true);
    expect(Date.now() - antes).toBeLessThan(1500);
  });

  it("dentro de um encontro: quem é bloqueado sai dele", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b");
    const a = await pessoa(stub, uA);
    a.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    expect(await esperar(() => ultimo(a, "encontro"))).toBeTruthy();
    const id = ultimo(a, "encontro").id;
    const b = await conectar(stub, uB, { "x-rumo-enc": id });
    b.enviar({ t: "entrar", id });
    expect(await esperar(() => ultimo(b, "encontro") && ultimo(a, "encontro")?.participantes.length === 2)).toBe(true);
    const sessB = ultimo(b, "encontro").eu;
    a.enviar({ t: "bloquear", sessao: sessB });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    // Quem é removido recebe o fim neutro "cancelado" (nunca "saiu"), sem revelar o bloqueio.
    expect(await esperar(() => tipo(b, "fim").some((m) => m.motivo === "cancelado"))).toBe(true);
    expect(tipo(b, "fim").some((m) => m.motivo === "saiu")).toBe(false);
    expect(await esperar(() => ultimo(a, "encontro")?.participantes.length === 1)).toBe(true);
  });

  it("limite de bloqueios da Conta: o 501º devolve erro limite", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, unico("uid-b"), 0.001);
    expect(await esperar(() => lista(a)?.length === 1)).toBe(true);
    const conta = env.CONTA.get(env.CONTA.idFromName(uA));
    for (let i = 0; i < 500; i++) await conta.fetch(`https://conta/bloquear?uid=cheio-${i}`, { method: "POST" });
    a.enviar({ t: "bloquear", sessao: unicaSessao(a) });
    expect(await esperar(() => erro(a, "limite"))).toBe(true);
    expect(lista(b).length).toBe(1);
  });
});

describe("denúncia na Celula", { timeout: 20000 }, () => {
  const conta = (uid) => env.CONTA.get(env.CONTA.idFromName(uid));
  const denuncias = async (uid) => (await (await conta(uid).fetch("https://conta/denuncias")).json()).denuncias;

  it("grava na Conta do denunciado uid do denunciante e posição desviada; ninguém recebe uid", async () => {
    const stub = novaCelula();
    const uA = unico("uid-ana"), uB = unico("uid-bruno");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, uB, 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    a.enviar({ t: "denunciar", sessao: unicaSessao(a), motivo: "comportamento" });
    expect(await esperar(() => ok(a, "denuncia"))).toBe(true);
    const lst = await denuncias(uB);
    expect(lst.length).toBe(1);
    expect(lst[0]).toMatchObject({ por: uA, motivo: "comportamento" });
    expect(Number.isFinite(lst[0].lat) && Number.isFinite(lst[0].lon)).toBe(true);
    // Posição desviada (50 a 100 m da real desde os bonecos por perto, antes 200 a 400 m; com a
    // margem do desvio de arredondamento).
    const dM = Math.hypot((lst[0].lat - (BASE.lat + 0.001)) * 111320, (lst[0].lon - BASE.lon) * 111320 * Math.cos((BASE.lat * Math.PI) / 180));
    expect(dM).toBeGreaterThan(45);
    expect(dM).toBeLessThan(105);
    for (const x of [a, b]) {
      const todo = JSON.stringify(x.recebidas);
      expect(todo).not.toContain("uid-");
      expect(todo.toLowerCase()).not.toContain('"uid"');
    }
    expect(JSON.stringify(a.recebidas.filter((m) => m.t === "ok"))).toBe(JSON.stringify([{ t: "ok", ref: "denuncia" }]));
  });

  it("motivo inválido é recusado e nada é gravado; denúncia repetida em 24 h conta uma vez", async () => {
    const stub = novaCelula();
    const uB = unico("uid-b");
    const a = await pessoa(stub, unico("uid-a"));
    const b = await pessoa(stub, uB, 0.001);
    expect(await esperar(() => lista(a)?.length === 1)).toBe(true);
    const s = unicaSessao(a);
    a.enviar({ t: "denunciar", sessao: s, motivo: "spam" });
    expect(await esperar(() => erro(a, "mensagem_invalida"))).toBe(true);
    expect(await denuncias(uB)).toEqual([]);
    await livre(stub);
    a.enviar({ t: "denunciar", sessao: s, motivo: "falso" });
    expect(await esperar(() => ok(a, "denuncia"))).toBe(true);
    await livre(stub);
    a.enviar({ t: "denunciar", sessao: s, motivo: "outro" });
    expect(await esperar(() => a.recebidas.filter((m) => m.t === "ok").length === 2)).toBe(true);
    expect((await denuncias(uB)).length).toBe(1);
    expect(b.fechou).toBe(false);
  });

  it("limite por denunciante: 5 por hora; a sexta recebe espera", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a");
    const a = await conectar(stub, uA);
    a.enviar(ROLE);
    a.enviar(posMsg(BASE.lat, BASE.lon));
    // 6 alvos diferentes, a poucos metros.
    const alvos = [];
    for (let i = 0; i < 6; i++) alvos.push(await pessoa(stub, unico(`uid-alvo${i}`), 0.0005 * (i + 1)));
    expect(await esperar(() => lista(a)?.length === 6)).toBe(true);
    const sessoes = lista(a).map((v) => v.sessao);
    for (const s of sessoes) {
      await livre(stub);
      a.enviar({ t: "denunciar", sessao: s, motivo: "incomodo" });
      await dormir(150);
    }
    const feito = await esperar(() => a.recebidas.filter((m) => m.t === "ok").length === 5 && erro(a, "espera"));
    if (!feito) console.log(JSON.stringify(a.recebidas.filter((m) => m.t !== "vizinhos" && m.t !== "propostas")));
    expect(feito).toBe(true);
    const e = a.recebidas.find((m) => m.codigo === "espera");
    expect(e.restanteMs).toBeGreaterThan(0);
  });
});

describe("bloqueio: privacidade, encontros e propagação", { timeout: 25000 }, () => {
  const conta = (uid) => env.CONTA.get(env.CONTA.idFromName(uid));
  const bloqueios = async (uid) => (await conta(uid).fetch("https://conta/bloqueios")).json();

  it("quem foi bloqueado não descobre quem bloqueou (inexistente, igual a desconhecida); quem bloqueou ainda denuncia", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, uB, 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    const sessB = unicaSessao(a);
    const sessA = unicaSessao(b); // a sessão de A como B a enxergava
    a.enviar({ t: "bloquear", sessao: sessB });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    await livre(stub);

    // B tenta bloquear/denunciar A: mesmo erro de uma sessão desconhecida.
    b.enviar({ t: "bloquear", sessao: sessA });
    expect(await esperar(() => erro(b, "inexistente"))).toBe(true);
    await livre(stub);
    b.enviar({ t: "denunciar", sessao: sessA, motivo: "outro" });
    expect(await esperar(() => b.recebidas.filter((m) => m.codigo === "inexistente").length === 2)).toBe(true);
    expect(b.recebidas.filter((m) => m.t === "erro").map((m) => Object.keys(m).sort().join())).toEqual(["codigo,t", "codigo,t"]);
    expect((await conta(uA).fetch("https://conta/denuncias").then((r) => r.json())).denuncias).toEqual([]);
    // A, que bloqueou, ainda pode denunciar B.
    a.enviar({ t: "denunciar", sessao: sessB, motivo: "comportamento" });
    expect(await esperar(() => ok(a, "denuncia"))).toBe(true);
  });

  it("participante bloqueado impede entrar; a proposta some da lista de quem é bloqueado por um participante", async () => {
    const stub = novaCelula();
    const uC = unico("uid-c"), uA = unico("uid-a"), uB = unico("uid-b");
    const c = await pessoa(stub, uC);
    c.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 4 });
    expect(await esperar(() => ultimo(c, "encontro"))).toBeTruthy();
    const id = ultimo(c, "encontro").id;
    const a = await conectar(stub, uA, { "x-rumo-enc": id });
    a.enviar({ t: "entrar", id });
    expect(await esperar(() => ultimo(a, "encontro"))).toBeTruthy();
    const b = await pessoa(stub, uB, 0.001);
    expect(await esperar(() => ultimo(b, "propostas")?.lista.length === 1)).toBe(true);
    // A (participante) bloqueou B por outra Celula: só as Contas sabem; a releitura do alarme aplica.
    await conta(uA).fetch(`https://conta/bloquear?uid=${uB}`, { method: "POST" });
    await conta(uB).fetch(`https://conta/bloquear?uid=${uA}&sentido=bloqueadoPor`, { method: "POST" });
    await runInDurableObject(stub, async (inst) => {
      for (const b2 of inst.bloq.values()) b2.em = 0;
    });
    await runDurableObjectAlarm(stub);
    expect(await esperar(() => ultimo(b, "propostas")?.lista.length === 0)).toBe(true);
    const bx = await conectar(stub, uB, { "x-rumo-enc": id });
    bx.enviar({ t: "entrar", id });
    expect(await esperar(() => erro(bx, "inexistente"))).toBe(true);
  });

  it("propagação entre Celulas: a outra Celula passa a valer na releitura do alarme (5 min)", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, uB, 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    // O bloqueio foi feito noutra Celula (só chegou às Contas).
    await conta(uA).fetch(`https://conta/bloquear?uid=${uB}`, { method: "POST" });
    await conta(uB).fetch(`https://conta/bloquear?uid=${uA}&sentido=bloqueadoPor`, { method: "POST" });
    // Antes de vencer os 5 min, o alarme não relê.
    await runDurableObjectAlarm(stub);
    await dormir(300);
    expect(lista(a).length).toBe(1);
    await runInDurableObject(stub, async (inst) => {
      for (const b2 of inst.bloq.values()) b2.em = 0;
    });
    await runDurableObjectAlarm(stub);
    expect(await esperar(() => lista(a).length === 0 && lista(b).length === 0)).toBe(true);
  });

  it("falha na segunda gravação: o bloqueio vale, A recebe ok e o alarme repara o lado do bloqueado", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, uB, 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    await runInDurableObject(stub, (inst) => {
      const orig = inst.chamarConta.bind(inst);
      inst.origChamar = orig;
      inst.chamarConta = (uid, caminho, ...r) => {
        if (caminho.includes("sentido=bloqueadoPor")) return Promise.reject(new Error("falhou"));
        return orig(uid, caminho, ...r);
      };
    });
    a.enviar({ t: "bloquear", sessao: unicaSessao(a) });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    expect(await esperar(() => lista(a).length === 0 && lista(b).length === 0)).toBe(true);
    expect((await bloqueios(uB)).bloqueadoPor).toEqual([]);
    await runInDurableObject(stub, (inst) => { inst.chamarConta = inst.origChamar; });
    await runDurableObjectAlarm(stub);
    expect((await bloqueios(uB)).bloqueadoPor).toEqual([uA]);
    expect((await bloqueios(uA)).bloqueados).toEqual([uB]);
  });

  it("quadrado vizinho: o bloqueio vale na hora nas Celulas (dos dois tipos) que o raio de 5 km toca, sem alarme", async () => {
    // A bloqueia em -30:-51 a ~1,1 km da divisa com -29:-51; os dois também estão conectados lá.
    const AQUI = "-30:-51", VIZ = "-29:-51";
    const aqui = env.CELULA.get(env.CELULA.idFromName(AQUI));
    const viz = env.CELULA.get(env.CELULA.idFromName(VIZ));
    const vizCarro = env.CELULA.get(env.CELULA.idFromName(`c|${VIZ}`));
    const uA = unico("uid-a"), uB = unico("uid-b");
    const em = async (stub, uid, cell, lat, extra = {}) => {
      const c = await conectar(stub, uid, { "x-rumo-cell": cell, ...extra });
      c.enviar(ROLE);
      c.enviar(posMsg(lat, -50.5));
      return c;
    };
    const a = await em(aqui, uA, AQUI, -29.01);
    const b = await em(aqui, uB, AQUI, -29.011);
    const a2 = await em(viz, uA, VIZ, -28.99);
    const b2 = await em(viz, uB, VIZ, -28.991);
    // B também lê o quadrado vizinho do tipo carro (leitor do tipo oposto).
    const bLe = await conectar(vizCarro, uB, { "x-rumo-cell": VIZ, "x-rumo-veic": "c", "x-rumo-ro": "1" });
    bLe.enviar(posMsg(-28.991, -50.5));
    expect(await esperar(() => lista(a)?.length === 1 && lista(a2)?.length === 1 && lista(b2)?.length === 1)).toBe(true);

    a.enviar({ t: "bloquear", sessao: unicaSessao(a) });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    // Sem alarme nem releitura: o vizinho já aplicou nos dois sentidos.
    expect(await esperar(() => lista(a2)?.length === 0 && lista(b2)?.length === 0)).toBe(true);
    const vistoNoCarro = await runInDurableObject(vizCarro, (inst) =>
      [...inst.bloq.values()].some((x) => x.uid === uB && x.bloqueadoPor.has(uA)));
    expect(vistoNoCarro).toBe(true);
    for (const x of [a, b, a2, b2, bLe]) {
      expect(JSON.stringify(x.recebidas)).not.toContain("uid-");
    }
  });
});

describe("pares de encontros terminados (24 h)", { timeout: 25000 }, () => {
  const conta = (uid) => env.CONTA.get(env.CONTA.idFromName(uid));

  it("após o fim, A ainda bloqueia/denuncia B; C (de fora) não resolve a sessão; expira em 24 h", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b"), uC = unico("uid-c");
    const a = await pessoa(stub, uA);
    a.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 3 });
    expect(await esperar(() => ultimo(a, "encontro"))).toBeTruthy();
    const id = ultimo(a, "encontro").id;
    const b = await conectar(stub, uB, { "x-rumo-enc": id });
    b.enviar({ t: "entrar", id });
    expect(await esperar(() => ultimo(b, "encontro") && ultimo(a, "encontro")?.participantes.length === 2)).toBe(true);
    const sessB = ultimo(b, "encontro").eu;
    const sessA = ultimo(a, "encontro").eu;
    const c = await pessoa(stub, uC, 0.002);

    a.enviar({ t: "cancelar" });
    expect(await esperar(() => tipo(a, "fim").length === 1 && tipo(b, "fim").length === 1)).toBe(true);
    // A sessão de encontro deixou de existir, mas os dois ainda se resolvem na tela de fim.
    await livre(stub);
    a.enviar({ t: "denunciar", sessao: sessB, motivo: "falso" });
    expect(await esperar(() => ok(a, "denuncia"))).toBe(true);
    expect((await (await conta(uB).fetch("https://conta/denuncias")).json()).denuncias[0]).toMatchObject({ por: uA, motivo: "falso" });
    await livre(stub);
    b.enviar({ t: "bloquear", sessao: sessA });
    expect(await esperar(() => ok(b, "bloqueio"))).toBe(true);
    // C, de fora, não resolve nenhuma das duas.
    await livre(stub);
    c.enviar({ t: "bloquear", sessao: sessB });
    expect(await esperar(() => erro(c, "inexistente"))).toBe(true);
    await livre(stub);
    c.enviar({ t: "denunciar", sessao: sessA, motivo: "outro" });
    expect(await esperar(() => c.recebidas.filter((m) => m.codigo === "inexistente").length === 2)).toBe(true);
    expect(JSON.stringify([a.recebidas, b.recebidas, c.recebidas])).not.toContain("uid-");

    // Depois de 24 h o alarme apaga os pares.
    await runInDurableObject(stub, async (inst) => {
      const t0 = Date.now();
      inst.now = () => t0 + 25 * 3_600_000;
      inst.podarPares();
      expect(Object.keys(inst.pares).length).toBe(0);
    });
  });
});

describe("pares: oráculo, saídas e armazenamento", { timeout: 25000 }, () => {
  const conta = (uid) => env.CONTA.get(env.CONTA.idFromName(uid));

  // A propõe; B e D entram. Devolve conexões e as sessões de encontro de cada um.
  async function trio(stub, uA, uB, uD) {
    const a = await pessoa(stub, uA);
    a.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 4 });
    expect(await esperar(() => ultimo(a, "encontro"))).toBeTruthy();
    const id = ultimo(a, "encontro").id;
    const b = await conectar(stub, uB, { "x-rumo-enc": id });
    b.enviar({ t: "entrar", id });
    expect(await esperar(() => ultimo(b, "encontro"))).toBeTruthy();
    await livre(stub);
    const d = await conectar(stub, uD, { "x-rumo-enc": id });
    d.enviar({ t: "entrar", id });
    expect(await esperar(() => ultimo(d, "encontro") && ultimo(a, "encontro")?.participantes.length === 3)).toBe(true);
    return { a, b, d, sA: ultimo(a, "encontro").eu, sB: ultimo(b, "encontro").eu, sD: ultimo(d, "encontro").eu };
  }

  it("quem me bloqueou e foi meu par recebe o mesmo ok, sem gravar nada (nunca inexistente)", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b"), uD = unico("uid-d");
    const { a, b, sA, sB } = await trio(stub, uA, uB, uD);
    a.enviar({ t: "bloquear", sessao: sB });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    await livre(stub);
    b.enviar({ t: "bloquear", sessao: sA });
    expect(await esperar(() => ok(b, "bloqueio"))).toBe(true);
    await livre(stub);
    b.enviar({ t: "denunciar", sessao: sA, motivo: "outro" });
    expect(await esperar(() => ok(b, "denuncia"))).toBe(true);
    expect(erro(b, "inexistente")).toBe(false);
    expect((await (await conta(uA).fetch("https://conta/denuncias")).json()).denuncias).toEqual([]);
    expect((await (await conta(uB).fetch("https://conta/bloqueios")).json()).bloqueados).toEqual([]);
    // Sessão que nunca foi par: inexistente.
    await livre(stub);
    b.enviar({ t: "bloquear", sessao: "0000000000000001" });
    expect(await esperar(() => erro(b, "inexistente"))).toBe(true);
  });

  it("quem saiu continua par: B sai e ainda denuncia D; D sai e os outros ainda o denunciam", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b"), uD = unico("uid-d");
    const { a, b, d, sA, sB, sD } = await trio(stub, uA, uB, uD);
    b.enviar({ t: "sair" });
    expect(await esperar(() => tipo(b, "fim").some((m) => m.motivo === "saiu"))).toBe(true);
    await livre(stub);
    b.enviar({ t: "denunciar", sessao: sD, motivo: "incomodo" });
    expect(await esperar(() => ok(b, "denuncia"))).toBe(true);
    d.enviar({ t: "sair" });
    expect(await esperar(() => tipo(d, "fim").some((m) => m.motivo === "saiu"))).toBe(true);
    await livre(stub);
    a.enviar({ t: "denunciar", sessao: sD, motivo: "falso" });
    expect(await esperar(() => ok(a, "denuncia"))).toBe(true);
    const den = (await (await conta(uD).fetch("https://conta/denuncias")).json()).denuncias;
    expect(den.map((x) => x.por).sort()).toEqual([uA, uB].sort());
    expect(sA).toMatch(/^[0-9a-f]{16}$/);
    expect(sB).toMatch(/^[0-9a-f]{16}$/);
  });

  it("armazenamento: chave por pessoa, teto de 500 pessoas e 30 pares descartando os mais antigos, falha de put não aborta o alarme", async () => {
    const stub = novaCelula();
    await conectar(stub, unico("uid-x")); // garante uma conexão para o alarme
    await runInDurableObject(stub, async (inst) => {
      for (let i = 0; i < 40; i++) inst.registrarPar("u0", `s${i}`, `p${i}`);
      expect(inst.pares.u0.length).toBe(30);
      expect(inst.pares.u0[0].sessao).toBe("s10");
      for (let i = 1; i <= 520; i++) {
        inst.now = () => Date.now() + i * 1000; // cada pessoa mais nova que a anterior
        inst.registrarPar(`u${i}`, "sx", "py");
      }
      inst.now = () => Date.now();
      expect(Object.keys(inst.pares).length).toBe(500);
      expect(inst.pares.u0).toBeUndefined(); // a mais antiga foi descartada
      expect(inst.pares.u520).toBeDefined(); // a mais nova entrou
      // Falha de gravação: não lança, mantém sujo.
      const orig = inst.gravarPar.bind(inst);
      inst.gravarPar = () => Promise.reject(new Error("falhou"));
      await inst.salvarPares();
      expect(inst.paresSujos.size).toBeGreaterThan(0);
      inst.gravarPar = orig;
    });
    await runDurableObjectAlarm(stub); // com falha antes, o alarme segue e grava
    await runInDurableObject(stub, async (inst) => {
      expect(inst.paresSujos.size).toBe(0);
      expect((await inst.ctx.storage.get("par:u520"))[0]).toMatchObject({ sessao: "sx", uid: "py" });
      expect(await inst.ctx.storage.get("par:u0")).toBeUndefined();
    });
  });
});

describe("segurança: cota do caminho falso e denLocal", { timeout: 25000 }, () => {
  const conta = (uid) => env.CONTA.get(env.CONTA.idFromName(uid));

  async function duasPessoas() {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b");
    const a = await pessoa(stub, uA);
    const b = await pessoa(stub, uB, 0.001);
    expect(await esperar(() => lista(a)?.length === 1 && lista(b)?.length === 1)).toBe(true);
    return { stub, uA, uB, a, b, sB: unicaSessao(a) };
  }
  const espiar = (stub, f) => runInDurableObject(stub, (inst) => {
    const orig = inst.chamarConta.bind(inst);
    inst.chamadas = [];
    inst.chamarConta = (uid, caminho, ...r) => {
      inst.chamadas.push(caminho);
      return f ? f(caminho, orig, uid, r) : orig(uid, caminho, ...r);
    };
  });

  it("duplicada+pendente responde ok sem gravar denLocal e sem gravar a denúncia", async () => {
    const { stub, a, sB, uB } = await duasPessoas();
    await espiar(stub, (caminho, orig, uid, r) =>
      caminho.startsWith("/cota-denuncia")
        ? Promise.resolve({ status: 200, corpo: { ok: true, duplicada: true, pendente: true } })
        : orig(uid, caminho, ...r));
    a.enviar({ t: "denunciar", sessao: sB, motivo: "outro" });
    expect(await esperar(() => ok(a, "denuncia"))).toBe(true);
    expect(await runInDurableObject(stub, (inst) => [inst.denLocal.size, inst.chamadas.some((c) => c.startsWith("/denunciar"))])).toEqual([0, false]);
    expect((await (await conta(uB).fetch("https://conta/denuncias")).json()).denuncias).toEqual([]);
  });

  it("confirmação que falha não grava denLocal (mas a denúncia foi gravada)", async () => {
    const { stub, a, sB, uB } = await duasPessoas();
    await espiar(stub, (caminho, orig, uid, r) =>
      caminho.includes("confirmar=1")
        ? Promise.resolve({ status: 500, corpo: { ok: false } })
        : orig(uid, caminho, ...r));
    a.enviar({ t: "denunciar", sessao: sB, motivo: "outro" });
    expect(await esperar(() => ok(a, "denuncia"))).toBe(true);
    expect(await runInDurableObject(stub, (inst) => inst.denLocal.size)).toBe(0);
    expect((await (await conta(uB).fetch("https://conta/denuncias")).json()).denuncias.length).toBe(1);
  });

  it("caminho falso (par que me bloqueou): mesma cota, mesmas idas em sequência, limite e espera iguais ao real", async () => {
    const stub = novaCelula();
    const uA = unico("uid-a"), uB = unico("uid-b");
    const a = await pessoa(stub, uA);
    a.enviar({ t: "proposta", lat: BASE.lat, lon: BASE.lon, vagas: 4 });
    expect(await esperar(() => ultimo(a, "encontro"))).toBeTruthy();
    const id = ultimo(a, "encontro").id;
    const b = await conectar(stub, uB, { "x-rumo-enc": id });
    b.enviar({ t: "entrar", id });
    expect(await esperar(() => ultimo(b, "encontro") && ultimo(a, "encontro")?.participantes.length === 2)).toBe(true);
    const sA = ultimo(a, "encontro").eu, sB = ultimo(b, "encontro").eu;
    a.enviar({ t: "bloquear", sessao: sB });
    expect(await esperar(() => ok(a, "bloqueio"))).toBe(true);
    await livre(stub);
    await espiar(stub);

    // Denúncia de B contra A (falsa): reserva, leitura no alvo, confirmação; cota consumida de verdade.
    b.enviar({ t: "denunciar", sessao: sA, motivo: "outro" });
    expect(await esperar(() => ok(b, "denuncia"))).toBe(true);
    const cham = await runInDurableObject(stub, (inst) => inst.chamadas.map((c) => c.split("?")[0] + (c.includes("confirmar") ? "+c" : "")));
    expect(cham).toEqual(["/cota-denuncia", "/bloqueios", "/cota-denuncia+c"]);
    expect((await (await conta(uB).fetch(`https://conta/cota-denuncia?alvo=${uA}`, { method: "POST" })).json())).toMatchObject({ duplicada: true, pendente: false });
    expect((await (await conta(uA).fetch("https://conta/denuncias")).json()).denuncias).toEqual([]);

    // Bloqueio falso: com o teto cheio devolve limite, como o caminho real.
    for (let i = 0; i < 500; i++) await conta(uB).fetch(`https://conta/bloquear?uid=cheio-${i}`, { method: "POST" });
    await livre(stub);
    b.enviar({ t: "bloquear", sessao: sA });
    expect(await esperar(() => erro(b, "limite"))).toBe(true);
    expect((await (await conta(uB).fetch("https://conta/bloqueios")).json()).bloqueados).not.toContain(uA);
  });

  it("bloqueio falso repetido não chama a Conta e o atalho persiste (storage 'falsos'); chave antiga 'pares' é apagada", async () => {
    const { stub } = await duasPessoas();
    await runInDurableObject(stub, async (inst) => {
      inst.guardarFalso("bloqueio:x>y");
      await new Promise((r) => setTimeout(r, 50));
      expect((await inst.ctx.storage.get("falsos"))["bloqueio:x>y"]).toBeGreaterThan(0);
      await inst.ctx.storage.put("pares", { velho: [] });
    });
    // Reinício: o construtor lê "falsos" e apaga a chave antiga.
    await runInDurableObject(stub, async (inst) => {
      const novo = new inst.constructor(inst.ctx, inst.env);
      await new Promise((r) => setTimeout(r, 200));
      expect(novo.falsos.has("bloqueio:x>y")).toBe(true);
      expect(await inst.ctx.storage.get("pares")).toBeUndefined();
    });
  });
});
