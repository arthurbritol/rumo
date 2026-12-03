// Bonecos por perto: presença "só visível" (registro sem rolê), lista de bonecos, filtro pela
// posição desviada, corte em 60, parado e leitor do tipo oposto.
import { test } from "node:test";
import assert from "node:assert/strict";
import { Presence } from "../src/presence.js";
import { applyOffset, distanceM, fuzzOffset } from "../src/geo.js";

const SECRET = "segredo-de-teste";
const ROLE = { ritmo: "moderado", distancia: "50a150", parada: "cafe", raioKm: 5 };
const BASE = { lat: -20.3, lon: -40.3 };
const T0 = Date.parse("2026-12-03T12:00:00Z");
const DIA = "2026-12-03";
const norte = (km) => ({ lat: BASE.lat + km / 111.32, lon: BASE.lon });
const pos = (p, extra = {}) => ({ lat: p.lat, lon: p.lon, rumo: 90, vel: 40, ...extra });

function criar() {
  const relogio = { t: T0 };
  const p = new Presence({ now: () => relogio.t, secret: SECRET, minUpdateMs: 0 });
  return { p, relogio };
}
async function aproximada(uid, real) {
  return applyOffset(real.lat, real.lon, await fuzzOffset(uid, DIA, SECRET));
}
// Rodada 1: quem está só visível só aparece depois de se afastar 30 m da primeira posição.
// `chegar` faz cada conexão andar 40 m (em 5 s) até a posição real dada.
function chegar(p, relogio, pares) {
  for (const [id, real] of pares) p.update(id, pos({ lat: real.lat - 40 / 111320, lon: real.lon }));
  relogio.t += 5_000;
  for (const [id, real, extra] of pares) p.update(id, pos(real, extra));
}

test("visivel cria registro sem rolê (rolê = null), com sessão de 16 hex", () => {
  const { p } = criar();
  const s = p.visivel("a", "uid-a", "moto");
  assert.match(s, /^[0-9a-f]{16}$/);
  assert.equal(p.pessoas.get("a").rolê, null);
  assert.equal(p.export("a").rolê, null);
  // repetir não troca a sessão
  assert.equal(p.visivel("a", "uid-a", "moto"), s);
});

test("quem procura e está visível é o mesmo registro e a mesma sessão; parar volta a só visível", () => {
  const { p } = criar();
  const s = p.visivel("a", "uid-a", "moto");
  assert.equal(p.join("a", "uid-a", ROLE, "moto"), s);
  assert.deepEqual(p.pessoas.get("a").rolê, ROLE);
  assert.equal(p.parar("a"), true);
  assert.equal(p.pessoas.get("a").rolê, null);
  assert.equal(p.pessoas.get("a").sessao, s);
  // quem só procurou (cliente antigo) sai de vez ao parar
  p.join("b", "uid-b", ROLE);
  assert.equal(p.parar("b"), false);
  assert.equal(p.pessoas.has("b"), false);
});

test("lista de bonecos: veiculo, procurando e sem uid; visível-só sem campos de rolê", async () => {
  const { p, relogio } = criar();
  p.visivel("eu", "uid-secreto-eu", "carro");
  p.visivel("v", "uid-secreto-visivel", "moto");
  p.visivel("r", "uid-secreto-roleiro", "moto");
  p.join("r", "uid-secreto-roleiro", ROLE, "moto");
  chegar(p, relogio, [["eu", BASE], ["v", norte(1)], ["r", norte(2)]]);
  const lista = await p.neighborsFor("eu");
  assert.equal(lista.length, 2);
  const json = JSON.stringify(lista);
  assert.ok(!json.includes("uid-secreto"));
  assert.ok(!json.toLowerCase().includes("uid"));
  const vis = lista.find((x) => !x.procurando);
  const rol = lista.find((x) => x.procurando);
  assert.deepEqual(Object.keys(vis).sort(), ["combina", "lat", "lon", "procurando", "rumo", "sessao", "veiculo"]);
  assert.equal(vis.veiculo, "moto");
  assert.equal(vis.combina, false);
  assert.equal(rol.procurando, true);
  assert.equal(rol.combina, false); // quem pergunta não procura: sem anel
  assert.equal(rol.ritmo, "moderado");
  // quem procura aparece uma vez só
  assert.equal(lista.filter((x) => x.sessao === p.pessoas.get("r").sessao).length, 1);
});

test("visível-só é ignorado na busca por par: combina sempre false nos dois sentidos", async () => {
  const { p, relogio } = criar();
  p.join("r", "uid-r", ROLE);
  p.visivel("r", "uid-r", "moto");
  p.join("r2", "uid-r2", ROLE);
  p.visivel("r2", "uid-r2", "moto");
  p.visivel("v", "uid-v", "moto");
  chegar(p, relogio, [["r", BASE], ["r2", norte(1)], ["v", norte(2)]]);
  const deR = await p.neighborsFor("r");
  assert.equal(deR.find((x) => x.procurando).combina, true);
  assert.equal(deR.find((x) => !x.procurando).combina, false);
  const deV = await p.neighborsFor("v");
  assert.ok(deV.length === 2 && deV.every((x) => x.combina === false));
});

test("expiração ignora visível-só: expire() só devolve quem procura", async () => {
  const { p, relogio } = criar();
  p.visivel("v", "uid-v", "moto");
  p.join("r", "uid-r", ROLE);
  p.update("v", pos(BASE));
  p.update("r", pos(norte(1)));
  relogio.t += 121_000;
  assert.deepEqual(p.expire(), ["r"]);
  assert.equal(p.pessoas.has("v"), true);
});

test("visível-só sem sinal há mais de 120 s não aparece na lista dos outros", async () => {
  const { p, relogio } = criar();
  p.visivel("eu", "uid-eu", "moto");
  p.visivel("v", "uid-v", "moto");
  chegar(p, relogio, [["eu", BASE], ["v", norte(1)]]);
  assert.equal((await p.neighborsFor("eu")).length, 1);
  relogio.t += 121_000;
  p.update("eu", pos(BASE));
  assert.deepEqual(await p.neighborsFor("eu"), []);
});

test("cliente antigo (só procurar) não vê visível-só; vê quem procura como antes", async () => {
  const { p, relogio } = criar();
  p.join("antigo", "uid-antigo", ROLE);
  p.visivel("v", "uid-v", "moto");
  p.join("r", "uid-r", ROLE);
  chegar(p, relogio, [["antigo", BASE], ["v", norte(1)], ["r", norte(2)]]);
  const lista = await p.neighborsFor("antigo");
  assert.equal(lista.length, 1);
  assert.equal(lista[0].procurando, true);
  assert.equal(lista[0].combina, true);
});

test("raio de 5 km pela posição DESVIADA: 4,95 km real mas além de 5 km desviado não entra", async () => {
  const real = norte(4.95);
  let fora = null;
  let dentro = null;
  for (let i = 0; i < 400 && !(fora && dentro); i++) {
    const uid = `uid-${i}`;
    const d = distanceM(BASE, await aproximada(uid, real));
    if (d > 5010 && !fora) fora = uid;
    if (d < 4990 && !dentro) dentro = uid;
  }
  assert.ok(fora && dentro);
  for (const [uid, esperado] of [[fora, 0], [dentro, 1]]) {
    const { p, relogio } = criar();
    p.visivel("eu", "uid-eu", "moto");
    p.visivel("alvo", uid, "moto");
    chegar(p, relogio, [["eu", BASE], ["alvo", real]]);
    assert.equal((await p.neighborsFor("eu")).length, esperado, uid);
  }
  // E o contrário: 5,05 km real mas dentro de 5 km desviado entra.
  const longe = norte(5.05);
  let entra = null;
  for (let i = 0; i < 400 && !entra; i++) {
    const uid = `uid-${i}`;
    if (distanceM(BASE, await aproximada(uid, longe)) < 4995) entra = uid;
  }
  assert.ok(entra);
  const { p, relogio } = criar();
  p.visivel("eu", "uid-eu", "moto");
  p.visivel("alvo", entra, "moto");
  chegar(p, relogio, [["eu", BASE], ["alvo", longe]]);
  assert.equal((await p.neighborsFor("eu")).length, 1);
});

test("quem procura com raio maior vê procurando até o raio dele, mas visível-só só até 5 km", async () => {
  const { p, relogio } = criar();
  p.visivel("eu", "uid-eu", "moto");
  p.join("eu", "uid-eu", { ...ROLE, raioKm: 15 });
  p.join("r10", "uid-r10", ROLE);
  p.visivel("v10", "uid-v10", "moto");
  chegar(p, relogio, [["eu", BASE], ["r10", norte(10)], ["v10", norte(10.2)]]);
  const lista = await p.neighborsFor("eu");
  assert.equal(lista.length, 1);
  assert.equal(lista[0].procurando, true);
});

test("corte em 60, os mais próximos pela posição desviada, em ordem crescente", async () => {
  const { p, relogio } = criar();
  p.visivel("eu", "uid-eu", "moto");
  const pares = [["eu", BASE]];
  for (let i = 0; i < 70; i++) {
    p.visivel(`c${i}`, `uid-c${i}`, i % 2 ? "moto" : "carro");
    pares.push([`c${i}`, norte(0.06 * (i + 1))]); // 60 m a 4,2 km
  }
  chegar(p, relogio, pares);
  const lista = await p.neighborsFor("eu");
  assert.equal(lista.length, 60);
  const dist = lista.map((x) => distanceM(BASE, x));
  for (let i = 1; i < dist.length; i++) assert.ok(dist[i - 1] <= dist[i], `ordem em ${i}`);
  // os 10 deixados de fora são os mais longe pela posição desviada
  const todos = [];
  for (let i = 0; i < 70; i++) todos.push(distanceM(BASE, await aproximada(`uid-c${i}`, norte(0.06 * (i + 1)))));
  todos.sort((x, y) => x - y);
  assert.ok(Math.abs(dist.at(-1) - todos[59]) < 1e-6);
});

test("rumo vai arredondado a 10°", async () => {
  const { p, relogio } = criar();
  p.visivel("eu", "uid-eu", "moto");
  const casos = [[94, 90], [356, 0], [5, 10], [null, null]];
  const pares = [["eu", BASE]];
  for (const [i, [rumo]] of casos.entries()) {
    p.visivel(`x${i}`, `uid-x${i}`, "moto");
    pares.push([`x${i}`, norte(0.5 * (i + 1)), { rumo }]);
  }
  chegar(p, relogio, pares);
  const lista = await p.neighborsFor("eu");
  const porSessao = new Map(lista.map((x) => [x.sessao, x.rumo]));
  for (const [i, [, esperado]] of casos.entries()) {
    assert.equal(porSessao.get(p.pessoas.get(`x${i}`).sessao), esperado);
  }
});

test("recém-chegado parado não aparece até se afastar 30 m; quem procura aparece na hora", async () => {
  const { p, relogio } = criar();
  p.visivel("eu", "uid-eu", "moto");
  p.visivel("v", "uid-v", "moto");
  p.join("r", "uid-r", ROLE);
  p.visivel("r", "uid-r", "moto");
  p.update("eu", pos(BASE));
  p.update("v", pos(norte(1)));
  p.update("r", pos(norte(2)));
  let lista = await p.neighborsFor("eu");
  assert.deepEqual(lista.map((x) => x.sessao), [p.pessoas.get("r").sessao]);
  relogio.t += 10_000;
  p.update("v", pos(norte(1.02))); // 20 m: ainda não
  assert.equal((await p.neighborsFor("eu")).length, 1);
  relogio.t += 10_000;
  p.update("v", pos(norte(1.035))); // 35 m da primeira: aparece
  lista = await p.neighborsFor("eu");
  assert.equal(lista.length, 2);
});

test("parado 5 min (< 30 m) some dos outros; quem procura ou está em encontro (isento) não some", async () => {
  const { p, relogio } = criar();
  p.visivel("eu", "uid-eu", "moto");
  p.visivel("v", "uid-v", "moto");
  p.join("r", "uid-r", ROLE);
  p.visivel("r", "uid-r", "moto");
  p.visivel("e", "uid-e", "moto");
  // chegam andando e depois ficam 5 min tremendo menos de 20 m
  chegar(p, relogio, [["eu", BASE], ["v", norte(2)], ["r", norte(2.2)], ["e", norte(2.4)]]);
  assert.equal((await p.neighborsFor("eu")).length, 3);
  for (let k = 1; k <= 11; k++) {
    relogio.t += 30_000;
    const tremor = (k % 3) * 0.008;
    p.update("eu", pos(norte(0.5 * k)));
    p.update("v", pos(norte(2 + tremor)));
    p.update("r", pos(norte(2.2 + tremor)));
    p.update("e", pos(norte(2.4 + tremor)));
  }
  const lista = await p.neighborsFor("eu", null, { isento: (id) => id === "e" });
  const sessoes = new Set(lista.map((x) => x.sessao));
  assert.equal(sessoes.has(p.pessoas.get("v").sessao), false);
  assert.equal(sessoes.has(p.pessoas.get("r").sessao), true);
  assert.equal(sessoes.has(p.pessoas.get("e").sessao), true);
  // voltou a andar: reaparece
  relogio.t += 15_000;
  p.update("v", pos(norte(2.1)));
  const depois = await p.neighborsFor("eu", null, {});
  assert.ok(depois.some((x) => x.sessao === p.pessoas.get("v").sessao));
});

test("leitor do tipo oposto: listaPara sem registro na presença, sem anel e sem a própria pessoa", async () => {
  const { p, relogio } = criar();
  p.join("r", "uid-r", ROLE, "carro"); // o veículo é o da Celula, fixo desde a entrada
  p.visivel("v", "uid-v", "carro");
  p.visivel("eu-aqui", "uid-leitor", "carro"); // a mesma pessoa publicando aqui não vira boneco para ela
  chegar(p, relogio, [["r", norte(1)], ["v", norte(2)], ["eu-aqui", norte(0.1)]]);
  const lista = await p.listaPara({ uid: "uid-leitor", pos: BASE });
  assert.equal(lista.length, 2);
  assert.ok(lista.every((x) => x.combina === false && x.veiculo === "carro"));
  assert.equal(p.pessoas.size, 3); // o leitor não entrou na presença
  assert.deepEqual(await p.listaPara({ uid: "uid-leitor", pos: null }), []);
});

test("bloqueio (oculta) vale para bonecos e para o leitor", async () => {
  const { p, relogio } = criar();
  p.visivel("eu", "uid-eu", "moto");
  p.visivel("v", "uid-bloqueado", "moto");
  chegar(p, relogio, [["eu", BASE], ["v", norte(1)]]);
  const oculta = (uid) => uid === "uid-bloqueado";
  assert.deepEqual(await p.neighborsFor("eu", oculta), []);
  const doLeitor = await p.listaPara({ uid: "x", pos: BASE }, { oculta });
  assert.deepEqual(doLeitor.map((x) => x.sessao), [p.pessoas.get("eu").sessao]);
});

test("desligado (BONECOS_LIGADO): visível-só não aparece; quem procura continua", async () => {
  const { p, relogio } = criar();
  p.join("eu", "uid-eu", ROLE);
  p.visivel("eu", "uid-eu", "moto");
  p.visivel("v", "uid-v", "moto");
  p.join("r", "uid-r", ROLE);
  chegar(p, relogio, [["eu", BASE], ["v", norte(1)], ["r", norte(2)]]);
  assert.equal((await p.neighborsFor("eu")).length, 2);
  const lista = await p.neighborsFor("eu", null, { ligado: false });
  assert.equal(lista.length, 1);
  assert.equal(lista[0].procurando, true);
});

test("contarAtivos conta os registros com sinal (para o limite de 500 por quadrado)", () => {
  const { p, relogio } = criar();
  p.visivel("a", "uid-a", "moto");
  p.join("b", "uid-b", ROLE);
  assert.equal(p.contarAtivos(), 2);
  relogio.t += 121_000;
  p.visivel("c", "uid-c", "moto");
  assert.equal(p.contarAtivos(), 1);
});

test("alvos montados uma vez servem a vários espectadores com o mesmo resultado de listaPara", async () => {
  const { p, relogio } = criar();
  p.visivel("a", "uid-a", "moto");
  p.join("b", "uid-b", ROLE);
  p.visivel("b", "uid-b", "moto");
  p.visivel("c", "uid-c", "moto");
  chegar(p, relogio, [["a", BASE], ["b", norte(1)], ["c", norte(2)]]);
  let desvios = 0;
  const original = p.desvio.bind(p);
  p.desvio = (...args) => { desvios++; return original(...args); };
  const alvos = await p.alvos({});
  assert.equal(desvios, 3); // um por alvo, não por par
  for (const id of ["a", "b", "c"]) {
    const eu = p.pessoas.get(id);
    const viewer = { connId: id, uid: eu.uid, pos: eu.pos, rolê: eu.rolê, completo: eu.vis };
    assert.deepEqual(p.listaDe(viewer, alvos), await p.neighborsFor(id));
  }
  assert.equal(JSON.stringify(alvos.map((x) => x.item ?? null)).includes("uid"), false);
});

test("histórico do parado fica pequeno (anexo do WebSocket tem 2 KB)", () => {
  const { p, relogio } = criar();
  p.join("a", "uid-com-28-caracteres-123456", ROLE);
  p.visivel("a", "uid-com-28-caracteres-123456", "moto");
  for (let k = 0; k < 300; k++) {
    relogio.t += 10_000;
    p.update("a", pos(norte(0.001 * (k % 7)), { rumo: 123.456789 }));
  }
  const tamanho = new TextEncoder().encode(JSON.stringify(p.export("a"))).length;
  assert.ok(tamanho < 1000, `export com ${tamanho} bytes`);
});
