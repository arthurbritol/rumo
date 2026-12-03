// Testes do roteador do Worker: tokens RS256 assinados por uma chave de teste e uma Celula falsa.
import test from "node:test";
import assert from "node:assert/strict";
import { handle } from "../src/index.js";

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

async function token({ uid = "uid-verdadeiro", exp, projeto = PROJECT } = {}) {
  const agora = Math.floor(Date.now() / 1000);
  const corpo = `${b64urlJson({ alg: "RS256", kid: "k1" })}.${b64urlJson({
    iss: `https://securetoken.google.com/${projeto}`,
    aud: projeto,
    sub: uid,
    iat: agora - 10,
    exp: exp ?? agora + 3600,
  })}`;
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", par.privateKey, enc.encode(corpo));
  return `${corpo}.${b64url(new Uint8Array(sig))}`;
}

// Celula falsa: grava o nome pedido e o Request recebido.
function novoAmbiente(extra = {}) {
  const reg = { nomes: [], pedidos: [] };
  const env = {
    FIREBASE_PROJECT_ID: PROJECT,
    NEARBY_SECRET: "segredo",
    CELULA: {
      idFromName(nome) {
        reg.nomes.push(nome);
        return `id:${nome}`;
      },
      get() {
        return {
          async fetch(req) {
            reg.pedidos.push(req);
            return new Response("repassado", { status: 200 });
          },
        };
      },
    },
    ...extra,
  };
  return { env, reg };
}

const pedido = (url, headers = {}) =>
  new Request(`https://nearby.example${url}`, { headers: { Upgrade: "websocket", ...headers } });
const chamar = (req, env) => handle(req, env, { getKeys });

test("/health responde 200 ok", async () => {
  const { env } = novoAmbiente();
  const r = await chamar(new Request("https://nearby.example/health"), env);
  assert.equal(r.status, 200);
  assert.equal(await r.text(), "ok");
});

test("caminho desconhecido: 404", async () => {
  const { env } = novoAmbiente();
  assert.equal((await chamar(new Request("https://nearby.example/x"), env)).status, 404);
});

test("sem token: 401", async () => {
  const { env, reg } = novoAmbiente();
  const r = await chamar(pedido("/ws?cell=-21:-41"), env);
  assert.equal(r.status, 401);
  assert.equal(reg.pedidos.length, 0);
});

test("token inválido: 401", async () => {
  const { env, reg } = novoAmbiente();
  assert.equal((await chamar(pedido("/ws?cell=-21:-41&t=lixo"), env)).status, 401);
  const outroProjeto = await token({ projeto: "outro" });
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&t=${outroProjeto}`), env)).status, 401);
  assert.equal(reg.pedidos.length, 0);
});

test("cell mal formada ou fora do Brasil: 404", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  for (const cell of ["abc", "1.5:2", "-21", "-21:-41:3", "", "40:-3", "-21:10", "-60:-41", "20:-50"]) {
    const r = await chamar(pedido(`/ws?cell=${encodeURIComponent(cell)}&t=${t}`), env);
    assert.equal(r.status, 404, `cell ${cell}`);
  }
  assert.equal((await chamar(pedido(`/ws?t=${t}`), env)).status, 404);
  assert.equal(reg.pedidos.length, 0);
});

test("quadrados do Brasil são aceitos", async () => {
  const { env } = novoAmbiente();
  const t = await token();
  for (const cell of ["-21:-41", "-34:-54", "5:-60", "-34:-74", "-1:-34"]) {
    const r = await chamar(pedido(`/ws?cell=${cell}&t=${t}`), env);
    assert.equal(r.status, 200, `cell ${cell}`);
  }
});

test("sem Upgrade: 426", async () => {
  const { env } = novoAmbiente();
  const t = await token();
  const r = await chamar(new Request(`https://nearby.example/ws?cell=-21:-41&t=${t}`), env);
  assert.equal(r.status, 426);
});

test("ambiente sem FIREBASE_PROJECT_ID ou NEARBY_SECRET: 500 server not configured", async () => {
  const t = await token();
  for (const faltando of ["FIREBASE_PROJECT_ID", "NEARBY_SECRET"]) {
    const { env, reg } = novoAmbiente({ [faltando]: undefined });
    const r = await chamar(pedido(`/ws?cell=-21:-41&t=${t}`), env);
    assert.equal(r.status, 500);
    assert.equal(await r.text(), "server not configured");
    assert.equal(reg.pedidos.length, 0);
  }
});

test("token válido: repassa à Celula do quadrado com uid e exp do token", async () => {
  const { env, reg } = novoAmbiente();
  const exp = Math.floor(Date.now() / 1000) + 1800;
  const t = await token({ uid: "uid-abc", exp });
  const r = await chamar(pedido(`/ws?cell=-21:-41&t=${t}`), env);
  assert.equal(r.status, 200);
  assert.deepEqual(reg.nomes, ["-21:-41"]);
  const enviado = reg.pedidos[0];
  assert.equal(enviado.headers.get("x-rumo-uid"), "uid-abc");
  assert.equal(enviado.headers.get("x-rumo-exp"), String(exp));
  assert.equal(enviado.headers.get("Upgrade"), "websocket");
});

test("o token não é repassado à Celula (nem na URL)", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  await chamar(pedido(`/ws?cell=-21:-41&t=${t}`), env);
  const url = new URL(reg.pedidos[0].url);
  assert.equal(url.searchParams.has("t"), false);
  assert.equal(reg.pedidos[0].url.includes(t), false);
});

test("SEGURANÇA: cabeçalho x-rumo-uid forjado com token válido é substituído pelo uid do token", async () => {
  const { env, reg } = novoAmbiente();
  const exp = Math.floor(Date.now() / 1000) + 1800;
  const t = await token({ uid: "uid-do-token", exp });
  const r = await chamar(
    pedido(`/ws?cell=-21:-41&t=${t}`, { "x-rumo-uid": "uid-da-vitima", "X-Rumo-Exp": "9999999999", "X-RUMO-UID": "outro" }),
    env,
  );
  assert.equal(r.status, 200);
  const h = reg.pedidos[0].headers;
  assert.equal(h.get("x-rumo-uid"), "uid-do-token");
  assert.equal(h.get("x-rumo-exp"), String(exp));
});

test("SEGURANÇA: cabeçalho x-rumo-uid forjado sem token válido: 401 e nada chega à Celula", async () => {
  const { env, reg } = novoAmbiente();
  assert.equal((await chamar(pedido("/ws?cell=-21:-41", { "x-rumo-uid": "uid-da-vitima" }), env)).status, 401);
  assert.equal((await chamar(pedido("/ws?cell=-21:-41&t=lixo", { "x-rumo-uid": "uid-da-vitima" }), env)).status, 401);
  assert.equal(reg.pedidos.length, 0);
});

test("quadrado fora da forma canônica é recusado: um único DO por quadrado", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  for (const cell of ["-021:-41", "-0:-41", "+21:-41", "-21:-041", "-21:-41 ", "00:-41"]) {
    const r = await chamar(pedido(`/ws?cell=${encodeURIComponent(cell)}&t=${t}`), env);
    assert.equal(r.status, 404, `cell ${JSON.stringify(cell)}`);
  }
  assert.equal(reg.pedidos.length, 0);
  assert.equal((await chamar(pedido(`/ws?cell=0:-41&t=${t}`), env)).status, 200);
  assert.deepEqual(reg.nomes, ["0:-41"]);
});

test("enc válido vira cabeçalho confiável e sai da URL; cell canônico vai em x-rumo-cell", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  const r = await chamar(pedido(`/ws?cell=-21:-41&enc=0123456789abcdef&t=${t}`), env);
  assert.equal(r.status, 200);
  const h = reg.pedidos[0].headers;
  assert.equal(h.get("x-rumo-enc"), "0123456789abcdef");
  assert.equal(h.get("x-rumo-cell"), "-21:-41");
  assert.equal(new URL(reg.pedidos[0].url).searchParams.has("enc"), false);
});

test("enc com formato inválido: 400 e nada chega à Celula", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  for (const enc of ["", "xyz", "0123456789ABCDEF", "0123456789abcde", "0123456789abcdef00", "../../x"]) {
    const r = await chamar(pedido(`/ws?cell=-21:-41&enc=${encodeURIComponent(enc)}&t=${t}`), env);
    assert.equal(r.status, 400, `enc ${JSON.stringify(enc)}`);
  }
  assert.equal(reg.pedidos.length, 0);
});

test("SEGURANÇA: x-rumo-enc, x-rumo-cell e outros x-rumo-* do cliente são apagados", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  await chamar(
    pedido(`/ws?cell=-21:-41&t=${t}`, { "x-rumo-enc": "0123456789abcdef", "X-Rumo-Cell": "0:0", "x-rumo-qualquer": "1" }),
    env,
  );
  const h = reg.pedidos[0].headers;
  assert.equal(h.get("x-rumo-enc"), null);
  assert.equal(h.get("x-rumo-cell"), "-21:-41");
  assert.equal(h.get("x-rumo-qualquer"), null);
});

test("veículo: sem v ou v=m vai para a Celula de moto (nome antigo); v=c para a de carro", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&t=${t}`), env)).status, 200);
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&v=m&t=${t}`), env)).status, 200);
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&v=c&t=${t}`), env)).status, 200);
  assert.deepEqual(reg.nomes, ["-21:-41", "-21:-41", "c|-21:-41"]);
});

test("veículo inválido: 400 e v não é repassado à Celula", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&v=x&t=${t}`), env)).status, 400);
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&v=c%7Cm&t=${t}`), env)).status, 400);
  await chamar(pedido(`/ws?cell=-21:-41&v=c&t=${t}`), env);
  assert.equal(new URL(reg.pedidos[0].url).searchParams.has("v"), false);
  assert.equal(reg.pedidos[0].headers.get("x-rumo-cell"), "-21:-41");
});

// --- Bonecos por perto: leitor do tipo oposto (ro=1) ---

test("ro=1 com v explícito: repassa à Celula do tipo pedido com x-rumo-ro e x-rumo-veic; ro sai da URL", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&v=c&ro=1&t=${t}`), env)).status, 200);
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&v=m&ro=1&t=${t}`), env)).status, 200);
  assert.deepEqual(reg.nomes, ["c|-21:-41", "-21:-41"]);
  const [carro, moto] = reg.pedidos;
  assert.equal(carro.headers.get("x-rumo-ro"), "1");
  assert.equal(carro.headers.get("x-rumo-veic"), "c");
  assert.equal(moto.headers.get("x-rumo-ro"), "1");
  assert.equal(moto.headers.get("x-rumo-veic"), "m");
  for (const p of reg.pedidos) {
    const u = new URL(p.url);
    assert.equal(u.searchParams.has("ro"), false);
    assert.equal(u.searchParams.has("v"), false);
  }
});

test("ro=1 sem v explícito, ro com valor inválido ou ro junto com enc: 400 e nada chega à Celula", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&ro=1&t=${t}`), env)).status, 400);
  for (const ro of ["0", "true", "", "2", "1 "]) {
    assert.equal((await chamar(pedido(`/ws?cell=-21:-41&v=c&ro=${encodeURIComponent(ro)}&t=${t}`), env)).status, 400, `ro ${JSON.stringify(ro)}`);
  }
  assert.equal((await chamar(pedido(`/ws?cell=-21:-41&v=c&ro=1&enc=0123456789abcdef&t=${t}`), env)).status, 400);
  assert.equal(reg.pedidos.length, 0);
});

test("sem ro (cliente antigo): sem x-rumo-ro; x-rumo-veic diz o tipo da Celula; x-rumo-ro forjado é apagado", async () => {
  const { env, reg } = novoAmbiente();
  const t = await token();
  await chamar(pedido(`/ws?cell=-21:-41&t=${t}`, { "x-rumo-ro": "1", "x-rumo-veic": "c" }), env);
  await chamar(pedido(`/ws?cell=-21:-41&v=c&t=${t}`), env);
  assert.deepEqual(reg.nomes, ["-21:-41", "c|-21:-41"]);
  assert.equal(reg.pedidos[0].headers.get("x-rumo-ro"), null);
  assert.equal(reg.pedidos[0].headers.get("x-rumo-veic"), "m");
  assert.equal(reg.pedidos[1].headers.get("x-rumo-ro"), null);
  assert.equal(reg.pedidos[1].headers.get("x-rumo-veic"), "c");
});
