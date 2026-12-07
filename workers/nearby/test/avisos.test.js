// Testes do DO `Avisos`, da cota `/cota-aviso` da Conta e das rotas /avisos do roteador.
// Tudo em memória: storage falso, Contas reais (storage falso) e tokens RS256 de teste.
import test from "node:test";
import assert from "node:assert/strict";
import { handle } from "../src/index.js";
import { Avisos } from "../src/avisos.js";
import { Conta, INDICE_UID } from "../src/conta.js";
import { VALIDADE_MS, MAX_GUARDADOS } from "../src/avisos-regras.js";

const PROJECT = "rumo-test";
const enc = new TextEncoder();
const b64url = (b) => Buffer.from(b).toString("base64url");
const b64urlJson = (o) => b64url(enc.encode(JSON.stringify(o)));
const par = await crypto.subtle.generateKey(
  { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
  true,
  ["sign", "verify"],
);
const getKeys = async () => ({ k1: par.publicKey });
async function token({ uid = "uid-ana", projeto = PROJECT } = {}) {
  const agora = Math.floor(Date.now() / 1000);
  const corpo = `${b64urlJson({ alg: "RS256", kid: "k1" })}.${b64urlJson({
    iss: `https://securetoken.google.com/${projeto}`, aud: projeto, sub: uid, iat: agora - 10, exp: agora + 3600,
  })}`;
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", par.privateKey, enc.encode(corpo));
  return `${corpo}.${b64url(new Uint8Array(sig))}`;
}

function storageFalso() {
  const dados = new Map();
  let alarme = null;
  return {
    dados,
    async get(k) { return structuredClone(dados.get(k)); },
    async put(k, v) { dados.set(k, structuredClone(v)); },
    async delete(k) {
      if (!Array.isArray(k)) return dados.delete(k);
      assert.ok(k.length <= 128, "delete de no máximo 128 chaves");
      return k.filter((x) => dados.delete(x)).length;
    },
    async list({ prefix = "" } = {}) {
      const m = new Map();
      for (const [k, v] of [...dados.entries()].sort()) if (k.startsWith(prefix)) m.set(k, structuredClone(v));
      return m;
    },
    async getAlarm() { return alarme; },
    async setAlarm(t) { alarme = t; },
    async deleteAlarm() { alarme = null; },
  };
}

// Mundo: relógio comum, Contas reais por uid e um Avisos real por nome (o roteador escolhe o nome).
function mundo() {
  const relogio = { t: 1_800_000_000_000 };
  const contas = new Map();
  const avisos = new Map();
  const reg = { nomes: [], pedidos: [] };
  let contaFora = false;
  const CONTA = {
    idFromName: (n) => n,
    get(n) {
      if (!contas.has(n)) {
        const c = new Conta({ storage: storageFalso() }, {});
        c.now = () => relogio.t;
        contas.set(n, c);
      }
      const c = contas.get(n);
      return { fetch: async (url, init) => { if (contaFora) throw new Error("fora"); return c.fetch(new Request(url, init)); } };
    },
  };
  const env = { FIREBASE_PROJECT_ID: PROJECT, NEARBY_SECRET: "s", CONTA };
  env.AVISOS = {
    idFromName(n) { reg.nomes.push(n); return n; },
    get(n) {
      if (!avisos.has(n)) {
        const a = new Avisos({ storage: storageFalso() }, env);
        a.now = () => relogio.t;
        avisos.set(n, a);
      }
      const a = avisos.get(n);
      return { fetch: async (req) => { reg.pedidos.push(req.clone()); return a.fetch(req); } };
    },
  };
  const w = {
    env, relogio, reg, contas, avisos,
    contaFora: (v) => { contaFora = v; },
    async chamar(metodo, caminho, { uid = "uid-ana", corpo, headers = {}, semToken = false, bruto } = {}) {
      const h = { ...headers };
      if (!semToken) h.Authorization = `Bearer ${await token({ uid })}`;
      const init = { method: metodo, headers: h };
      if (metodo === "GET") { /* sem corpo */ } else if (bruto !== undefined) init.body = bruto;
      else if (corpo !== undefined) { init.body = JSON.stringify(corpo); h["content-type"] = "application/json"; }
      const r = await handle(new Request(`https://nearby.example${caminho}`, init), env, { getKeys });
      const txt = await r.text();
      let json = null;
      try { json = txt ? JSON.parse(txt) : null; } catch { /* texto */ }
      return { status: r.status, json, txt, etag: r.headers.get("etag"), headers: r.headers };
    },
    criar(uid, tipo, lat, lon) { return w.chamar("POST", "/avisos", { uid, corpo: { tipo, lat, lon } }); },
    listar(uid, cell = "-21:-41", headers = {}) { return w.chamar("GET", `/avisos?cell=${cell}`, { uid, headers }); },
    votar(uid, id, voto, lat, lon) { return w.chamar("POST", `/avisos/${id}/voto`, { uid, corpo: { voto, lat, lon } }); },
  };
  return w;
}

// Como o runtime: o alarme some quando dispara, e o handler pode reagendar.
async function disparar(avs) {
  await avs.ctx.storage.deleteAlarm();
  await avs.alarm();
}

const P = { lat: -20.3, lon: -40.3 };
const M_LAT = 6371000 * Math.PI / 180; // metros por grau de latitude (haversine)
const norte = (m) => P.lat + m / M_LAT;

// --- Conta /cota-aviso ---

test("Conta /cota-aviso: 1 por 60 s e 10 por hora, com espera em segundos", async () => {
  const c = new Conta({ storage: storageFalso() }, {});
  const rel = { t: 5_000_000 };
  c.now = () => rel.t;
  const cota = async (uid = "u1") => (await c.fetch(new Request(`https://conta/cota-aviso?uid=${uid}`, { method: "POST" }))).json();
  assert.deepEqual(await cota(), { ok: true });
  rel.t += 20_000;
  assert.deepEqual(await cota(), { ok: false, espera: 40 });
  rel.t += 39_999;
  assert.deepEqual(await cota(), { ok: false, espera: 1 });
  rel.t += 1;
  assert.deepEqual(await cota(), { ok: true }); // 60 s depois do primeiro
  for (let i = 0; i < 8; i++) { rel.t += 60_000; assert.deepEqual(await cota(), { ok: true }, `n${i}`); }
  // 10 em ~9 min; a 11ª espera até o primeiro sair da hora
  rel.t += 60_000;
  const r = await cota();
  assert.equal(r.ok, false);
  assert.equal(r.espera, Math.ceil((5_000_000 + 3_600_000 - rel.t) / 1000));
  rel.t = 5_000_000 + 3_600_000;
  assert.deepEqual(await cota(), { ok: true });
  // parâmetro e método
  assert.equal((await c.fetch(new Request("https://conta/cota-aviso?uid=", { method: "POST" }))).status, 400);
  assert.equal((await c.fetch(new Request("https://conta/cota-aviso?uid=u1", { method: "GET" }))).status, 405);
});

test("Conta /cota-voto: 20 por minuto, com espera em segundos", async () => {
  const c = new Conta({ storage: storageFalso() }, {});
  const rel = { t: 7_000_000 };
  c.now = () => rel.t;
  const cota = async () => (await c.fetch(new Request("https://conta/cota-voto?uid=u1", { method: "POST" }))).json();
  for (let i = 0; i < 20; i++) { assert.deepEqual(await cota(), { ok: true }, `v${i}`); rel.t += 1000; }
  // 20 entre t e t+19 s; agora t+20 s: espera até o primeiro sair do minuto (40 s)
  assert.deepEqual(await cota(), { ok: false, espera: 40 });
  rel.t = 7_000_000 + 60_000;
  assert.deepEqual(await cota(), { ok: true });
  assert.equal((await c.fetch(new Request("https://conta/cota-voto?uid=", { method: "POST" }))).status, 400);
  assert.equal((await c.fetch(new Request("https://conta/cota-voto?uid=u1", { method: "GET" }))).status, 405);
});

// --- criação, listagem, ETag ---

test("criar e listar: 201, id do quadrado, autor conta como sim, nenhum uid na resposta", async () => {
  const w = mundo();
  const r = await w.criar("uid-ana", "blitz", P.lat, P.lon);
  assert.equal(r.status, 201);
  assert.match(r.json.aviso.id, /^-21:-41:[0-9a-f]{16}$/);
  assert.equal(r.json.aviso.sim, 1);
  assert.equal(r.json.aviso.meuVoto, "sim");
  assert.ok(!r.txt.includes("uid-ana"));
  assert.deepEqual(w.reg.nomes, ["-21:-41"]);

  const l = await w.listar("uid-bia");
  assert.equal(l.status, 200);
  assert.equal(l.json.avisos.length, 1);
  assert.equal(l.json.avisos[0].meuVoto, null);
  assert.equal(l.json.avisos[0].tipo, "blitz");
  assert.ok(!l.txt.includes("uid-ana"));
  assert.ok(!l.txt.includes("votos"));
  assert.ok(l.etag);
});

test("ETag: If-None-Match igual dá 304 sem corpo; muda depois de um voto", async () => {
  const w = mundo();
  const { json } = await w.criar("uid-ana", "acidente", P.lat, P.lon);
  const l1 = await w.listar("uid-bia");
  const l2 = await w.listar("uid-bia", "-21:-41", { "If-None-Match": l1.etag });
  assert.equal(l2.status, 304);
  assert.equal(l2.txt, "");
  await w.votar("uid-caio", json.aviso.id, "sim", P.lat, P.lon);
  const l3 = await w.listar("uid-bia", "-21:-41", { "If-None-Match": l1.etag });
  assert.equal(l3.status, 200);
  assert.notEqual(l3.etag, l1.etag);
  assert.equal(l3.json.avisos[0].sim, 2);
});

test("duplicata: mesmo tipo a 150 m vira voto sim; a 151 m ou outro tipo cria outro", async () => {
  const w = mundo();
  const a = await w.criar("uid-ana", "buraco", P.lat, P.lon);
  w.relogio.t += 1000;
  const d = await w.criar("uid-bia", "buraco", norte(149.9), P.lon);
  assert.equal(d.status, 200);
  assert.equal(d.json.existente, true);
  assert.equal(d.json.aviso.id, a.json.aviso.id);
  assert.equal(d.json.aviso.sim, 2);
  assert.equal(d.json.aviso.meuVoto, "sim");
  assert.equal(d.json.aviso.confirmadoEm, w.relogio.t);
  const n = await w.criar("uid-caio", "buraco", norte(151), P.lon);
  assert.equal(n.status, 201);
  assert.notEqual(n.json.aviso.id, a.json.aviso.id);
  const o = await w.criar("uid-davi", "blitz", P.lat, P.lon);
  assert.equal(o.status, 201);
  assert.equal((await w.listar("uid-ana")).json.avisos.length, 3);
});

test("duplicata não gasta cota: quem acabou de avisar pode confirmar outro aviso igual", async () => {
  const w = mundo();
  await w.criar("uid-ana", "blitz", P.lat, P.lon);
  const outro = await w.criar("uid-bia", "obstaculo", -20.5, -40.5);
  assert.equal(outro.status, 201);
  const conf = await w.criar("uid-ana", "obstaculo", -20.5, -40.5);
  assert.equal(conf.status, 200);
  assert.equal(conf.json.existente, true);
});

// --- votos ---

test("voto: longe (>2 km) dá 422; perto vale; mesma pessoa conta uma vez e pode trocar", async () => {
  const w = mundo();
  const { json } = await w.criar("uid-ana", "blitz", P.lat, P.lon);
  const id = json.aviso.id;
  const longe = await w.votar("uid-bia", id, "nao", norte(2001), P.lon);
  assert.equal(longe.status, 422);
  assert.equal(longe.json.erro, "longe");
  const v1 = await w.votar("uid-bia", id, "nao", norte(1999), P.lon);
  assert.equal(v1.status, 200);
  assert.deepEqual([v1.json.aviso.sim, v1.json.aviso.nao, v1.json.aviso.meuVoto], [1, 1, "nao"]);
  const v2 = await w.votar("uid-bia", id, "nao", P.lat, P.lon);
  assert.equal(v2.json.aviso.nao, 1);
  const v3 = await w.votar("uid-bia", id, "sim", P.lat, P.lon);
  assert.deepEqual([v3.json.aviso.sim, v3.json.aviso.nao], [2, 0]);
  assert.ok(!v3.txt.includes("uid-"));
});

test("5 não mantém; o 6º não remove; depois disso o voto dá 404 inexistente", async () => {
  const w = mundo();
  const { json } = await w.criar("uid-ana", "obstaculo", P.lat, P.lon);
  const id = json.aviso.id;
  for (let i = 0; i < 5; i++) {
    const r = await w.votar(`uid-n${i}`, id, "nao", P.lat, P.lon);
    assert.equal(r.status, 200);
    assert.equal(r.json.aviso.nao, i + 1);
  }
  assert.equal((await w.listar("uid-ana")).json.avisos.length, 1);
  const r6 = await w.votar("uid-n5", id, "nao", P.lat, P.lon);
  assert.equal(r6.status, 200);
  assert.deepEqual(r6.json, { removido: true });
  assert.equal((await w.listar("uid-ana")).json.avisos.length, 0);
  const depois = await w.votar("uid-n6", id, "sim", P.lat, P.lon);
  assert.equal(depois.status, 404);
  assert.equal(depois.json.erro, "inexistente");
  assert.equal([...w.avisos.get("-21:-41").ctx.storage.dados.keys()].filter((k) => k.startsWith("a:")).length, 0);
});

test("expirado some do GET antes do alarme; voto nele é 404; o alarme apaga e se reagenda", async () => {
  const w = mundo();
  const b = await w.criar("uid-ana", "blitz", P.lat, P.lon);
  await w.criar("uid-bia", "buraco", -20.6, -40.6);
  const avs = w.avisos.get("-21:-41");
  const alarme = await avs.ctx.storage.getAlarm();
  assert.equal(alarme, w.relogio.t + 10 * 60_000);
  w.relogio.t += VALIDADE_MS.blitz;
  const l = await w.listar("uid-ana");
  assert.deepEqual(l.json.avisos.map((a) => a.tipo), ["buraco"]);
  assert.equal((await w.votar("uid-caio", b.json.aviso.id, "sim", P.lat, P.lon)).status, 404);
  assert.equal(avs.ctx.storage.dados.size >= 2, true, "ainda guardado antes do alarme");
  await disparar(avs);
  const chaves = [...avs.ctx.storage.dados.keys()].filter((k) => k.startsWith("a:"));
  assert.equal(chaves.length, 1);
  assert.equal(await avs.ctx.storage.getAlarm(), w.relogio.t + 10 * 60_000);
  w.relogio.t += VALIDADE_MS.buraco;
  await disparar(avs);
  assert.equal([...avs.ctx.storage.dados.keys()].filter((k) => k.startsWith("a:")).length, 0);
  assert.equal(await avs.ctx.storage.getAlarm(), null, "nada para varrer: sem alarme");
});

test("GET devolve no máximo 300, maior confirmadoEm primeiro", async () => {
  const w = mundo();
  const ids = [];
  for (let i = 0; i < 301; i++) {
    w.relogio.t += 1000;
    const r = await w.criar(`uid-${i}`, "buraco", -20.01 - i * 0.002, -40.3);
    assert.equal(r.status, 201, `aviso ${i}`);
    ids.push(r.json.aviso.id);
  }
  const l = await w.listar("uid-x");
  assert.equal(l.json.avisos.length, 300);
  assert.equal(l.json.avisos[0].id, ids[300]);
  assert.ok(!l.json.avisos.some((a) => a.id === ids[0]), "o mais antigo fica de fora");
  // um sim no mais antigo (um segundo depois) o traz de volta ao topo
  w.relogio.t += 1000;
  await w.votar("uid-y", ids[0], "sim", -20.01, -40.3);
  assert.equal((await w.listar("uid-x")).json.avisos[0].id, ids[0]);
});

test("mesmo uid repetindo sim não renova, não escreve e não gasta cota", async () => {
  const w = mundo();
  const { json } = await w.criar("uid-ana", "blitz", P.lat, P.lon);
  const id = json.aviso.id;
  const t0 = w.relogio.t;
  w.relogio.t += 1000;
  const v1 = await w.votar("uid-bia", id, "sim", P.lat, P.lon);
  assert.equal(v1.json.aviso.confirmadoEm, t0 + 1000);
  const avs = w.avisos.get("-21:-41");
  let escritas = 0;
  const put = avs.ctx.storage.put.bind(avs.ctx.storage);
  avs.ctx.storage.put = async (k, v) => { escritas++; return put(k, v); };
  for (let i = 0; i < 30; i++) { // 30 > cota de 20 por minuto: não gastou cota
    w.relogio.t += 60_000;
    const r = await w.votar("uid-bia", id, "sim", P.lat, P.lon);
    assert.equal(r.status, 200, `rep ${i}`);
    assert.equal(r.json.aviso.confirmadoEm, t0 + 1000);
    assert.equal(r.json.aviso.sim, 2);
  }
  assert.equal(escritas, 0);
  // o autor repetindo também não renova
  assert.equal((await w.votar("uid-ana", id, "sim", P.lat, P.lon)).json.aviso.confirmadoEm, t0 + 1000);
  w.relogio.t = t0 + 1000 + VALIDADE_MS.blitz;
  assert.equal((await w.listar("uid-ana")).json.avisos.length, 0, "expira apesar das repetições");
});

test("autor repetindo a criação no mesmo ponto não renova nem gasta cota", async () => {
  const w = mundo();
  const a = await w.criar("uid-ana", "acidente", P.lat, P.lon);
  const t0 = w.relogio.t;
  for (let i = 0; i < 25; i++) {
    w.relogio.t += 5 * 60_000; // 25 x 5 min > 2 h
    if (w.relogio.t >= t0 + VALIDADE_MS.acidente) break;
    const r = await w.criar("uid-ana", "acidente", P.lat, P.lon);
    assert.equal(r.status, 200, `rep ${i}`);
    assert.equal(r.json.existente, true);
    assert.equal(r.json.aviso.id, a.json.aviso.id);
    assert.equal(r.json.aviso.confirmadoEm, t0);
  }
  w.relogio.t = t0 + VALIDADE_MS.acidente;
  assert.equal((await w.listar("uid-ana")).json.avisos.length, 0);
});

test("cota de votos: 20 por minuto; o 21º voto que muda algo dá 429; duplicata nova também conta", async () => {
  const w = mundo();
  const { json } = await w.criar("uid-ana", "buraco", P.lat, P.lon);
  const id = json.aviso.id;
  for (let i = 0; i < 20; i++) {
    const r = await w.votar("uid-bia", id, i % 2 ? "sim" : "nao", P.lat, P.lon);
    assert.equal(r.status, 200, `v${i}`);
  }
  const r = await w.votar("uid-bia", id, "nao", P.lat, P.lon);
  assert.equal(r.status, 429);
  assert.equal(r.json.erro, "espera");
  assert.ok(r.json.espera >= 1 && r.json.espera <= 60);
  // o último voto gravado foi "sim" (i=19): repetir "sim" é idempotente e passa mesmo sem cota
  assert.equal((await w.votar("uid-bia", id, "sim", P.lat, P.lon)).status, 200);
  // outro aviso (de outra pessoa): virar duplicata para uid-bia também gasta a cota de votos
  await w.criar("uid-caio", "blitz", -20.5, -40.5);
  const d = await w.criar("uid-bia", "blitz", -20.5, -40.5);
  assert.equal(d.status, 429);
  w.relogio.t += 60_000;
  assert.equal((await w.criar("uid-bia", "blitz", -20.5, -40.5)).json.existente, true);
});

// --- cota, suspensão, falhas ---

test("429 espera pela cota da Conta: 60 s e 10 por hora", async () => {
  const w = mundo();
  assert.equal((await w.criar("uid-ana", "blitz", P.lat, P.lon)).status, 201);
  w.relogio.t += 30_000;
  const r = await w.criar("uid-ana", "acidente", -20.5, -40.5);
  assert.equal(r.status, 429);
  assert.deepEqual(r.json, { erro: "espera", espera: 30 });
  assert.equal(r.headers.get("retry-after"), "30");
  for (let i = 1; i < 10; i++) {
    w.relogio.t += 60_000;
    assert.equal((await w.criar("uid-ana", "acidente", -20.1 - i * 0.01, -40.5)).status, 201, `n${i}`);
  }
  w.relogio.t += 60_000;
  const h = await w.criar("uid-ana", "acidente", -20.9, -40.9);
  assert.equal(h.status, 429);
  assert.ok(h.json.espera > 60);
  // a cota é global: em outro quadrado também
  assert.equal((await w.criar("uid-ana", "acidente", -22.5, -43.2)).status, 429);
});

test("conta suspensa: 403 em criar e votar; GET segue livre", async () => {
  const w = mundo();
  const { json } = await w.criar("uid-ana", "blitz", P.lat, P.lon);
  await w.env.CONTA.get("uid-mau").fetch("https://conta/suspensao?acao=por", { method: "POST" });
  const c = await w.criar("uid-mau", "buraco", -20.5, -40.5);
  assert.equal(c.status, 403);
  assert.equal(c.json.erro, "suspenso");
  const v = await w.votar("uid-mau", json.aviso.id, "nao", P.lat, P.lon);
  assert.equal(v.status, 403);
  assert.equal((await w.listar("uid-mau")).status, 200);
  assert.equal((await w.listar("uid-ana")).json.avisos[0].nao, 0);
});

test("Conta fora do ar: criar e votar falham fechados com 503; GET segue", async () => {
  const w = mundo();
  const { json } = await w.criar("uid-ana", "blitz", P.lat, P.lon);
  w.contaFora(true);
  assert.equal((await w.criar("uid-bia", "buraco", -20.5, -40.5)).status, 503);
  assert.equal((await w.votar("uid-bia", json.aviso.id, "nao", P.lat, P.lon)).status, 503);
  assert.equal((await w.listar("uid-bia")).status, 200);
});

// --- roteador ---

test("token ausente, inválido ou de uid reservado: 401 sem chegar ao DO", async () => {
  const w = mundo();
  for (const [m, c] of [["GET", "/avisos?cell=-21:-41"], ["POST", "/avisos"], ["POST", "/avisos/-21:-41:0123456789abcdef/voto"]]) {
    assert.equal((await w.chamar(m, c, { semToken: true, corpo: { tipo: "blitz", lat: P.lat, lon: P.lon } })).status, 401, c);
    assert.equal((await w.chamar(m, c, { semToken: true, headers: { Authorization: "Bearer lixo" }, corpo: {} })).status, 401, c);
    assert.equal((await w.chamar(m, c, { uid: INDICE_UID, corpo: { tipo: "blitz", lat: P.lat, lon: P.lon } })).status, 401, c);
  }
  const outro = await token({ projeto: "outro" });
  assert.equal((await w.chamar("GET", "/avisos?cell=-21:-41", { semToken: true, headers: { Authorization: `Bearer ${outro}` } })).status, 401);
  assert.equal(w.reg.pedidos.length, 0);
});

test("JSON malformado, corpo não-objeto e corpo > 2 KB: 400 mensagem_invalida", async () => {
  const w = mundo();
  for (const bruto of ["{", "", "null", "[1]", "\"x\"", JSON.stringify({ tipo: "blitz", lat: P.lat, lon: P.lon, x: "a".repeat(2100) })]) {
    const r = await w.chamar("POST", "/avisos", { bruto });
    assert.equal(r.status, 400, bruto.slice(0, 20));
    assert.equal(r.json.erro, "mensagem_invalida");
    const v = await w.chamar("POST", "/avisos/-21:-41:0123456789abcdef/voto", { bruto });
    assert.equal(v.status, 400);
  }
  // corpo grande em fluxo, sem content-length
  const grande = new ReadableStream({
    start(c) { for (let i = 0; i < 100; i++) c.enqueue(enc.encode("a".repeat(1000))); c.close(); },
  });
  const r = await handle(new Request("https://nearby.example/avisos", {
    method: "POST", body: grande, duplex: "half", headers: { Authorization: `Bearer ${await token()}` },
  }), w.env, { getKeys });
  assert.equal(r.status, 400);
  assert.equal(w.reg.pedidos.length, 0);
});

test("tipo e posição inválidos: 400 sem criar nada", async () => {
  const w = mundo();
  assert.equal((await w.criar("uid-ana", "radar", P.lat, P.lon)).json.erro, "tipo_invalido");
  for (const [lat, lon] of [[NaN, -40], ["-20.3", -40.3], [40.7, -74.0], [null, null]]) {
    const r = await w.chamar("POST", "/avisos", { corpo: { tipo: "blitz", lat, lon } });
    assert.equal(r.status, 400);
    assert.equal(r.json.erro, "posicao_invalida");
  }
  const v = await w.votar("uid-ana", "-21:-41:0123456789abcdef", "talvez", P.lat, P.lon);
  assert.equal(v.json.erro, "mensagem_invalida");
  assert.equal(w.reg.pedidos.length, 0);
});

test("quadrado fora do Brasil ou malformado: 404; caminho e método errados", async () => {
  const w = mundo();
  for (const cell of ["40:-74", "-21:10", "abc", "-021:-41", "-0:-41", ""]) {
    assert.equal((await w.listar("uid-ana", cell)).status, 404, cell);
  }
  assert.equal((await w.chamar("GET", "/avisos")).status, 404);
  for (const id of ["40:-74:0123456789abcdef", "-21:-41:xyz", "-21:-41", "-021:-41:0123456789abcdef"]) {
    assert.equal((await w.votar("uid-ana", id, "sim", P.lat, P.lon)).status, 404, id);
  }
  assert.equal((await w.chamar("DELETE", "/avisos")).status, 405);
  assert.equal((await w.chamar("GET", "/avisos/-21:-41:0123456789abcdef/voto")).status, 405);
  assert.equal((await w.chamar("POST", "/avisos/x/y")).status, 404);
  assert.equal(w.reg.pedidos.length, 0);
});

test("x-rumo-* do cliente é apagado; o DO recebe o uid do token", async () => {
  const w = mundo();
  const r = await w.chamar("POST", "/avisos", {
    uid: "uid-ana", corpo: { tipo: "blitz", lat: P.lat, lon: P.lon },
    headers: { "x-rumo-uid": "uid-forjado", "X-Rumo-Cell": "0:0", "x-rumo-qualquer": "1" },
  });
  assert.equal(r.status, 201);
  const h = w.reg.pedidos[0].headers;
  assert.equal(h.get("x-rumo-uid"), "uid-ana");
  assert.equal(h.get("x-rumo-cell"), "-21:-41");
  assert.equal(h.get("x-rumo-qualquer"), null);
  assert.equal(h.get("authorization"), null, "o token não vai ao DO");
  const l = await w.listar("uid-forjado");
  assert.equal(l.json.avisos[0].meuVoto, null);
});

test("voto vai ao DO do quadrado do id, mesmo com quem vota no quadrado vizinho", async () => {
  const w = mundo();
  const { json } = await w.criar("uid-ana", "alagamento", -20.002, -40.3); // perto da divisa com -20:-41
  const id = json.aviso.id;
  assert.ok(id.startsWith("-21:-41:"));
  w.reg.nomes.length = 0;
  const v = await w.votar("uid-bia", id, "sim", -19.995, -40.3); // quem vota está no quadrado -20:-41
  assert.equal(v.status, 200);
  assert.deepEqual(w.reg.nomes, ["-21:-41"]);
  // id com ":" codificado também vale
  assert.equal((await w.votar("uid-caio", id.replaceAll(":", "%3A"), "sim", -19.995, -40.3)).status, 200);
  // id de um quadrado sem esse aviso: 404 inexistente
  assert.equal((await w.votar("uid-bia", "-20:-41:0123456789abcdef", "sim", -19.995, -40.3)).json.erro, "inexistente");
});

test("DO recusa id de outro quadrado e pedido sem uid", async () => {
  const w = mundo();
  const a = new Avisos({ storage: storageFalso() }, w.env);
  const r1 = await a.fetch(new Request("https://avisos/lista", { headers: { "x-rumo-cell": "-21:-41" } }));
  assert.equal(r1.status, 401);
  const r2 = await a.fetch(new Request("https://avisos/voto", {
    method: "POST", headers: { "x-rumo-uid": "u", "x-rumo-cell": "-21:-41" },
    body: JSON.stringify({ id: "-20:-41:0123456789abcdef", voto: "sim", lat: P.lat, lon: P.lon }),
  }));
  assert.equal(r2.status, 404);
  const r3 = await a.fetch(new Request("https://avisos/criar", {
    method: "POST", headers: { "x-rumo-uid": "u", "x-rumo-cell": "-21:-41" },
    body: JSON.stringify({ tipo: "blitz", lat: -19.5, lon: P.lon }),
  }));
  assert.equal(r3.status, 400);
});

// --- teto de armazenamento por quadrado ---

// Semeia `n` avisos direto no storage do DO do quadrado -21:-41 (longe de P, sem duplicata).
function semear(w, n, gerar) {
  const avs = w.avisos.get("-21:-41");
  for (let i = 0; i < n; i++) {
    const a = gerar(i);
    avs.ctx.storage.dados.set(`a:${a.id}`, a);
  }
  return avs;
}
const idSemente = (i) => `-21:-41:${i.toString(16).padStart(16, "0")}`;
const guardados = (avs) => [...avs.ctx.storage.dados.keys()].filter((k) => k.startsWith("a:"));

test("teto de 1000 guardados: quadrado cheio apaga o de confirmadoEm mais antigo antes de criar", async () => {
  assert.equal(MAX_GUARDADOS, 1000);
  const w = mundo();
  await w.listar("uid-x"); // cria o DO
  const agora = w.relogio.t;
  const avs = semear(w, MAX_GUARDADOS, (i) => ({
    id: idSemente(i), tipo: "buraco", lat: -20.9 + i * 0.0005, lon: -40.9,
    criadoEm: agora - 100_000 + i, confirmadoEm: agora - 100_000 + i, votos: { [`s${i}`]: "sim" },
  }));
  const r = await w.criar("uid-ana", "blitz", P.lat, P.lon);
  assert.equal(r.status, 201, "sem erro novo para o cliente");
  const chaves = guardados(avs);
  assert.equal(chaves.length, MAX_GUARDADOS);
  assert.ok(!chaves.includes(`a:${idSemente(0)}`), "o mais antigo saiu");
  assert.ok(chaves.includes(`a:${idSemente(1)}`));
  assert.ok(chaves.includes(`a:${r.json.aviso.id}`));
  // o GET continua devolvendo no máximo 300, o novo primeiro
  const l = await w.listar("uid-x");
  assert.equal(l.json.avisos.length, 300);
  assert.equal(l.json.avisos[0].id, r.json.aviso.id);
});

test("teto: vencidos saem primeiro, mesmo mais novos que ativos; abaixo do teto nada é apagado", async () => {
  const w = mundo();
  await w.listar("uid-x");
  const agora = w.relogio.t;
  const avs = semear(w, MAX_GUARDADOS, (i) => i < 5
    ? { // blitz vencida (3 h) mas com confirmadoEm mais recente que os buracos
      id: idSemente(i), tipo: "blitz", lat: -20.9, lon: -40.9 + i * 0.01,
      criadoEm: agora - VALIDADE_MS.blitz, confirmadoEm: agora - VALIDADE_MS.blitz, votos: { v: "sim" },
    }
    : {
      id: idSemente(i), tipo: "buraco", lat: -20.8 + i * 0.0005, lon: -40.8,
      criadoEm: agora - 2 * VALIDADE_MS.blitz - i, confirmadoEm: agora - 2 * VALIDADE_MS.blitz - i, votos: { v: "sim" },
    });
  const r = await w.criar("uid-ana", "acidente", P.lat, P.lon);
  assert.equal(r.status, 201);
  const chaves = guardados(avs);
  assert.equal(chaves.length, MAX_GUARDADOS - 5 + 1, "só os 5 vencidos saíram");
  for (let i = 0; i < 5; i++) assert.ok(!chaves.includes(`a:${idSemente(i)}`), `vencido ${i}`);
  assert.ok(chaves.includes(`a:${idSemente(MAX_GUARDADOS - 1)}`), "o ativo mais antigo ficou");

  // abaixo do teto: criar não apaga nada (nem vencido; isso é do alarme)
  const w2 = mundo();
  await w2.listar("uid-x");
  const avs2 = semear(w2, 3, (i) => ({
    id: idSemente(i), tipo: "blitz", lat: -20.9, lon: -40.9 + i * 0.01,
    criadoEm: 0, confirmadoEm: 0, votos: { v: "sim" },
  }));
  assert.equal((await w2.criar("uid-ana", "acidente", P.lat, P.lon)).status, 201);
  assert.equal(guardados(avs2).length, 4);
});

// --- rumo opcional ---

const criarComRumo = (w, uid, tipo, lat, lon, rumo) => w.chamar("POST", "/avisos", { uid, corpo: { tipo, lat, lon, rumo } });
const CHAVES_VISAO = ["confirmadoEm", "criadoEm", "id", "lat", "lon", "meuVoto", "nao", "rumo", "sim", "tipo"];

test("rumo: criar devolve arredondado a 10 graus; GET e voto também; sem rumo ou inválido = null, nunca erro", async () => {
  const w = mundo();
  const a = await criarComRumo(w, "uid-ana", "blitz", P.lat, P.lon, 87.4);
  assert.equal(a.status, 201);
  assert.equal(a.json.aviso.rumo, 90);
  assert.deepEqual(Object.keys(a.json.aviso).sort(), CHAVES_VISAO);
  const sem = await w.criar("uid-bia", "buraco", -20.5, -40.5);
  assert.equal(sem.status, 201);
  assert.equal(sem.json.aviso.rumo, null);
  for (const [i, rumo] of ["90", -5, 360, null, 1e9].entries()) {
    const r = await criarComRumo(w, `uid-r${i}`, "obstaculo", -20.6 - i * 0.01, -40.6, rumo);
    assert.equal(r.status, 201, String(rumo));
    assert.equal(r.json.aviso.rumo, null, String(rumo));
  }
  const l = await w.listar("uid-caio");
  const porId = Object.fromEntries(l.json.avisos.map((x) => [x.id, x]));
  assert.equal(porId[a.json.aviso.id].rumo, 90);
  assert.equal(porId[sem.json.aviso.id].rumo, null);
  for (const x of l.json.avisos) assert.deepEqual(Object.keys(x).sort(), CHAVES_VISAO);
  assert.ok(!l.txt.includes("uid-"));
  const v = await w.votar("uid-caio", a.json.aviso.id, "sim", P.lat, P.lon);
  assert.equal(v.json.aviso.rumo, 90);
  assert.ok(!v.txt.includes("uid-"));
  // o roteador repassa ao DO só o rumo validado
  const pedido = w.reg.pedidos.find((p) => p.url.endsWith("/criar"));
  assert.deepEqual(Object.keys(JSON.parse(await pedido.text())).sort(), ["lat", "lon", "rumo", "tipo"]);
});

test("rumo: duplicata (voto sim a 150 m) não sobrescreve o rumo do original", async () => {
  const w = mundo();
  const a = await criarComRumo(w, "uid-ana", "acidente", P.lat, P.lon, 10);
  const d = await criarComRumo(w, "uid-bia", "acidente", norte(100), P.lon, 60);
  assert.equal(d.status, 200);
  assert.equal(d.json.existente, true);
  assert.equal(d.json.aviso.id, a.json.aviso.id);
  assert.equal(d.json.aviso.rumo, 10);
  // original sem rumo continua sem rumo
  const b = await w.criar("uid-caio", "buraco", -20.5, -40.5);
  const d2 = await criarComRumo(w, "uid-davi", "buraco", -20.5, -40.5, 45);
  assert.equal(d2.json.aviso.id, b.json.aviso.id);
  assert.equal(d2.json.aviso.rumo, null);
  const l = await w.listar("uid-x");
  assert.deepEqual(l.json.avisos.map((x) => x.rumo).sort(), [10, null].sort());
});

test("rumo: aviso guardado antes do campo (sem rumo) sai com rumo null e aceita voto", async () => {
  const w = mundo();
  await w.listar("uid-x");
  const agora = w.relogio.t;
  const id = "-21:-41:00000000000000aa";
  w.avisos.get("-21:-41").ctx.storage.dados.set(`a:${id}`, {
    id, tipo: "buraco", lat: P.lat, lon: P.lon, criadoEm: agora, confirmadoEm: agora, votos: { "uid-velho": "sim" },
  });
  const l = await w.listar("uid-x");
  assert.equal(l.json.avisos[0].rumo, null);
  assert.deepEqual(Object.keys(l.json.avisos[0]).sort(), CHAVES_VISAO);
  const v = await w.votar("uid-bia", id, "nao", P.lat, P.lon);
  assert.equal(v.status, 200);
  assert.equal(v.json.aviso.rumo, null);
});

test("rumo: duplicata só no mesmo sentido; pista oposta a menos de 150 m cria aviso novo; sem rumo vira duplicata", async () => {
  const w = mundo();
  const a = await criarComRumo(w, "uid-ana", "blitz", P.lat, P.lon, 0);
  // mesmo sentido (ângulo < 90): duplicata
  const mesmo = await criarComRumo(w, "uid-bia", "blitz", norte(50), P.lon, 45);
  assert.equal(mesmo.status, 200);
  assert.equal(mesmo.json.aviso.id, a.json.aviso.id);
  // pista oposta: aviso novo, com o próprio rumo
  const oposto = await criarComRumo(w, "uid-caio", "blitz", norte(50), P.lon, 180);
  assert.equal(oposto.status, 201);
  assert.notEqual(oposto.json.aviso.id, a.json.aviso.id);
  assert.equal(oposto.json.aviso.rumo, 180);
  // ângulo de exatamente 90: não combina
  const reto = await criarComRumo(w, "uid-davi", "blitz", norte(50), P.lon, 90);
  assert.equal(reto.status, 201);
  // sem rumo de quem avisa: vira duplicata (do mais perto)
  const sem = await w.criar("uid-eva", "blitz", norte(50), P.lon);
  assert.equal(sem.status, 200);
  assert.equal(sem.json.existente, true);
  // aviso sem rumo aceita confirmação de qualquer sentido
  const b = await w.criar("uid-fabi", "buraco", -20.5, -40.5);
  const c = await criarComRumo(w, "uid-gil", "buraco", -20.5, -40.5, 270);
  assert.equal(c.json.aviso.id, b.json.aviso.id);
  assert.equal(c.json.aviso.rumo, null);
  // o oposto pega o duplicado do seu sentido
  const op2 = await criarComRumo(w, "uid-hugo", "blitz", norte(60), P.lon, 200);
  assert.equal(op2.status, 200);
  assert.equal(op2.json.aviso.id, oposto.json.aviso.id);
});

test("criar lista o storage no máximo duas vezes (antes e depois da cota)", async () => {
  const w = mundo();
  await w.listar("uid-x");
  const avs = w.avisos.get("-21:-41");
  let listas = 0;
  const list = avs.ctx.storage.list.bind(avs.ctx.storage);
  avs.ctx.storage.list = async (o) => { listas++; return list(o); };
  assert.equal((await w.criar("uid-ana", "blitz", P.lat, P.lon)).status, 201);
  assert.equal(listas, 2);
});
