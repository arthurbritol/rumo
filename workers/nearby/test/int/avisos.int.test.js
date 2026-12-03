// Integração dos avisos da comunidade: DO `Avisos` de verdade (storage SQLite, alarme) com a Conta real.
// Rodar com: npm run test:int
// O DO é chamado como o Worker chama (x-rumo-uid / x-rumo-cell); as rotas públicas sem token são
// conferidas pelo próprio Worker (a verificação do token com chaves de teste fica no avisos.test.js).
import { describe, it, expect } from "vitest";
import { env, runInDurableObject, runDurableObjectAlarm } from "cloudflare:test";
import { exports } from "cloudflare:workers";

let contador = 0;
const unico = (p) => `${p}-${++contador}-${Math.random().toString(36).slice(2, 8)}`;
const CELL = "-21:-41";
const P = { lat: -20.3, lon: -40.3 };
const M_LAT = 6371000 * Math.PI / 180;
const norte = (m) => P.lat + m / M_LAT;

// Cada teste num DO próprio (nome único), mas com o mesmo quadrado nos cabeçalhos.
const novo = () => env.AVISOS.get(env.AVISOS.idFromName(unico("avisos")));
const conta = (uid) => env.CONTA.get(env.CONTA.idFromName(uid));

async function chamar(stub, uid, caminho, corpo, headers = {}) {
  const init = { method: corpo ? "POST" : "GET", headers: { "x-rumo-uid": uid, "x-rumo-cell": CELL, ...headers } };
  if (corpo) init.body = JSON.stringify(corpo);
  const r = await stub.fetch(`https://avisos${caminho}`, init);
  const txt = await r.text();
  return { status: r.status, txt, json: txt ? JSON.parse(txt) : null, etag: r.headers.get("etag") };
}
const criar = (stub, uid, tipo, lat, lon) => chamar(stub, uid, "/criar", { tipo, lat, lon });
const listar = (stub, uid, headers) => chamar(stub, uid, "/lista", null, headers);
const votar = (stub, uid, id, voto, lat, lon) => chamar(stub, uid, "/voto", { id, voto, lat, lon });
// Relógio do DO e da Conta adiantados `ms` a partir de agora.
const adiantar = async (stub, ms) => runInDurableObject(stub, (inst) => { const t0 = Date.now(); inst.now = () => t0 + ms; });

describe("avisos da comunidade (DO de verdade)", { timeout: 20000 }, () => {
  it("cria, lista com ETag/304 e nunca devolve uid", async () => {
    const stub = novo();
    const ana = unico("uid-ana");
    const c = await criar(stub, ana, "blitz", P.lat, P.lon);
    expect(c.status).toBe(201);
    expect(c.json.aviso.id).toMatch(/^-21:-41:[0-9a-f]{16}$/);
    expect(c.txt).not.toContain(ana);
    const l = await listar(stub, unico("uid-bia"));
    expect(l.status).toBe(200);
    expect(l.json.avisos).toHaveLength(1);
    expect(l.txt).not.toContain(ana);
    const l2 = await listar(stub, unico("uid-bia"), { "if-none-match": l.etag });
    expect(l2.status).toBe(304);
    expect(l2.txt).toBe("");
  });

  it("duplicata a 150 m vira voto; a 151 m cria outro", async () => {
    const stub = novo();
    const a = await criar(stub, unico("uid"), "buraco", P.lat, P.lon);
    const d = await criar(stub, unico("uid"), "buraco", norte(149.9), P.lon);
    expect(d.status).toBe(200);
    expect(d.json).toMatchObject({ existente: true, aviso: { id: a.json.aviso.id, sim: 2 } });
    const n = await criar(stub, unico("uid"), "buraco", norte(151), P.lon);
    expect(n.status).toBe(201);
    expect(n.json.aviso.id).not.toBe(a.json.aviso.id);
  });

  it("voto longe 422; 6º não remove do storage", async () => {
    const stub = novo();
    const { json } = await criar(stub, unico("uid"), "obstaculo", P.lat, P.lon);
    const id = json.aviso.id;
    expect((await votar(stub, unico("uid"), id, "nao", norte(2001), P.lon)).status).toBe(422);
    for (let i = 0; i < 5; i++) expect((await votar(stub, unico("uid"), id, "nao", P.lat, P.lon)).json.aviso.nao).toBe(i + 1);
    const r = await votar(stub, unico("uid"), id, "nao", P.lat, P.lon);
    expect(r.json).toEqual({ removido: true });
    expect((await listar(stub, unico("uid"))).json.avisos).toHaveLength(0);
    const guardados = await runInDurableObject(stub, async (_inst, state) => (await state.storage.list({ prefix: "a:" })).size);
    expect(guardados).toBe(0);
  });

  it("expirado some do GET antes do alarme; o alarme apaga", async () => {
    const stub = novo();
    await criar(stub, unico("uid"), "blitz", P.lat, P.lon);
    await criar(stub, unico("uid"), "buraco", -20.6, -40.6);
    expect(await runInDurableObject(stub, (_i, state) => state.storage.getAlarm())).not.toBeNull();
    await adiantar(stub, 3 * 3_600_000);
    expect((await listar(stub, unico("uid"))).json.avisos.map((a) => a.tipo)).toEqual(["buraco"]);
    expect(await runInDurableObject(stub, async (_i, state) => (await state.storage.list({ prefix: "a:" })).size)).toBe(2);
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    expect(await runInDurableObject(stub, async (_i, state) => (await state.storage.list({ prefix: "a:" })).size)).toBe(1);
    expect(await runInDurableObject(stub, (_i, state) => state.storage.getAlarm())).not.toBeNull();
  });

  it("cota da Conta: 429 em 60 s e depois de 10 na hora", async () => {
    const stub = novo();
    const uid = unico("uid-cota");
    expect((await criar(stub, uid, "blitz", P.lat, P.lon)).status).toBe(201);
    const r = await criar(stub, uid, "acidente", -20.5, -40.5);
    expect(r.status).toBe(429);
    expect(r.json.erro).toBe("espera");
    expect(r.json.espera).toBeGreaterThan(0);
    expect(r.json.espera).toBeLessThanOrEqual(60);
    const t0 = Date.now();
    for (let i = 1; i < 10; i++) {
      await runInDurableObject(conta(uid), (inst) => { inst.now = () => t0 + i * 61_000; });
      expect((await criar(stub, uid, "acidente", -20.1 - i * 0.01, -40.5)).status).toBe(201);
    }
    await runInDurableObject(conta(uid), (inst) => { inst.now = () => t0 + 11 * 61_000; });
    const h = await criar(stub, uid, "acidente", -20.9, -40.9);
    expect(h.status).toBe(429);
    expect(h.json.espera).toBeGreaterThan(60);
  });

  it("sim repetido do mesmo uid (e do autor na criação) não renova nem gasta cota", async () => {
    const stub = novo();
    const ana = unico("uid-ana");
    const bia = unico("uid-bia");
    const { json } = await criar(stub, ana, "blitz", P.lat, P.lon);
    const id = json.aviso.id;
    const v = await votar(stub, bia, id, "sim", P.lat, P.lon);
    const conf = v.json.aviso.confirmadoEm;
    for (let i = 0; i < 25; i++) {
      const r = await votar(stub, bia, id, "sim", P.lat, P.lon);
      expect(r.status).toBe(200);
      expect(r.json.aviso.confirmadoEm).toBe(conf);
    }
    const autor = await criar(stub, ana, "blitz", P.lat, P.lon);
    expect(autor.status).toBe(200);
    expect(autor.json.existente).toBe(true);
    expect(autor.json.aviso.confirmadoEm).toBe(conf);
  });

  it("cota de votos da Conta: 21º voto que muda algo no minuto dá 429", async () => {
    const stub = novo();
    const { json } = await criar(stub, unico("uid"), "buraco", P.lat, P.lon);
    const bia = unico("uid-bia");
    for (let i = 0; i < 20; i++) {
      expect((await votar(stub, bia, json.aviso.id, i % 2 ? "sim" : "nao", P.lat, P.lon)).status).toBe(200);
    }
    const r = await votar(stub, bia, json.aviso.id, "nao", P.lat, P.lon);
    expect(r.status).toBe(429);
    expect(r.json.erro).toBe("espera");
    const t0 = Date.now();
    await runInDurableObject(conta(bia), (inst) => { inst.now = () => t0 + 61_000; });
    expect((await votar(stub, bia, json.aviso.id, "nao", P.lat, P.lon)).status).toBe(200);
  });

  it("conta suspensa: 403 nas escritas, GET livre", async () => {
    const stub = novo();
    const { json } = await criar(stub, unico("uid"), "alagamento", P.lat, P.lon);
    const mau = unico("uid-mau");
    await conta(mau).fetch("https://conta/suspensao?acao=por", { method: "POST" });
    expect((await criar(stub, mau, "buraco", -20.5, -40.5)).status).toBe(403);
    expect((await votar(stub, mau, json.aviso.id, "nao", P.lat, P.lon)).status).toBe(403);
    expect((await listar(stub, mau)).status).toBe(200);
  });

  it("limite de 300 no GET, maior confirmadoEm primeiro", async () => {
    const stub = novo();
    // Grava direto (sem cota) 301 avisos com confirmadoEm crescente.
    const t0 = Date.now();
    await runInDurableObject(stub, async (_i, state) => {
      for (let i = 0; i < 301; i++) {
        const id = `${CELL}:${i.toString(16).padStart(16, "0")}`;
        await state.storage.put(`a:${id}`, { id, tipo: "buraco", lat: -20.01 - i * 0.002, lon: -40.3, criadoEm: t0 + i, confirmadoEm: t0 + i, votos: { x: "sim" } });
      }
    });
    const l = await listar(stub, unico("uid"));
    expect(l.json.avisos).toHaveLength(300);
    expect(l.json.avisos[0].id).toBe(`${CELL}:${(300).toString(16).padStart(16, "0")}`);
    expect(l.json.avisos.some((a) => a.id === `${CELL}:${"0".repeat(16)}`)).toBe(false);
  });

  it("rotas públicas: sem token 401, token inválido 401", async () => {
    const r1 = await exports.default.fetch("https://nearby.example/avisos?cell=-21:-41");
    expect(r1.status).toBe(401);
    const r2 = await exports.default.fetch("https://nearby.example/avisos", { method: "POST", headers: { Authorization: "Bearer lixo" }, body: "{" });
    expect(r2.status).toBe(401);
    const r3 = await exports.default.fetch("https://nearby.example/avisos/-21:-41:0123456789abcdef/voto", { method: "POST", body: "{}" });
    expect(r3.status).toBe(401);
  });
});
