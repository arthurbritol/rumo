import test from 'node:test';
import assert from 'node:assert/strict';
import { criarWorker } from '../src/index.js';
import { ESPELHOS } from '../src/consultas.js';

const OK = JSON.stringify({ elements: [{ type: 'node', id: 1, lat: -21.25, lon: -54.95 }] });
const FRESCA = 'https://cache.rumo/v1/perigos/1250/687';
const ANTIGA = FRESCA + '/antigo';

function cacheFalso() {
  const m = new Map();
  return {
    m,
    async match(u) {
      const v = m.get(String(u));
      return v ? new Response(v.body, { headers: v.headers }) : undefined;
    },
    async put(u, r) {
      m.set(String(u), { body: await r.text(), headers: Object.fromEntries(r.headers) });
    },
  };
}

function montar(respostas, { t = { v: 1_000_000 } } = {}) {
  const chamadas = [];
  const cache = cacheFalso();
  const fetchFn = async (url) => {
    chamadas.push(String(url));
    const origem = ESPELHOS.findIndex((e) => String(url).startsWith(e));
    const x = respostas[origem];
    if (x instanceof Error) throw x;
    return new Response(x.body, { status: x.status ?? 200 });
  };
  const worker = criarWorker({ fetchFn, cache: () => cache, agora: () => t.v });
  return { worker, chamadas, cache, t };
}

const req = (p, init) => new Request(`https://rumo-overpass.example.workers.dev${p}`, init);

test('caminho, método e tipo inválidos: 404/405 sem chamar o Overpass', async () => {
  const { worker, chamadas } = montar([{ body: OK }]);
  assert.equal((await worker.fetch(req('/'))).status, 404);
  assert.equal((await worker.fetch(req('/v1/livre/1250/687'))).status, 404);
  assert.equal((await worker.fetch(req('/v1/perigos/1250'))).status, 404);
  assert.equal((await worker.fetch(req('/v1/perigos/1250/687/x'))).status, 404);
  assert.equal((await worker.fetch(req('/v1/perigos/1250/687', { method: 'POST' }))).status, 405);
  assert.equal(chamadas.length, 0);
});

test('índices não inteiros, negativos, gigantes ou fora do Brasil: sem chamar o Overpass', async () => {
  const { worker, chamadas } = montar([{ body: OK }]);
  for (const p of ['/v1/perigos/12.5/687', '/v1/perigos/-1/687', '/v1/perigos/1e3/687', '/v1/perigos/99999999999/687',
    '/v1/perigos/1823/1388', '/v1/lugares/0/0', '/v1/perigos/%31250/687']) {
    const s = (await worker.fetch(req(p))).status;
    assert.ok(s === 400 || s === 404, `${p} -> ${s}`);
  }
  assert.equal(chamadas.length, 0);
});

test('sucesso do primeiro espelho: 200 fresco, corpo inalterado, grava fresca e antiga', async () => {
  const { worker, chamadas, cache } = montar([{ body: OK }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'fresco');
  assert.match(res.headers.get('content-type'), /application\/json/);
  assert.equal(res.headers.get('access-control-allow-origin'), '*');
  assert.equal(res.headers.get('cache-control'), 'public, max-age=86400');
  assert.equal(await res.text(), OK);
  assert.equal(chamadas.length, 1);
  assert.ok(chamadas[0].startsWith(ESPELHOS[0]));
  assert.ok(chamadas[0].includes(encodeURIComponent('[out:json][timeout:25];')));
  assert.equal(cache.m.get(FRESCA).headers['cache-control'], 'public, max-age=86400');
  assert.equal(cache.m.get(ANTIGA).headers['cache-control'], 'public, max-age=2592000');
  assert.equal(cache.m.get(FRESCA).body, OK);
});

test('lugares: fresca guardada por 7 dias', async () => {
  const { worker, cache } = montar([{ body: OK }]);
  const res = await worker.fetch(req('/v1/lugares/1250/687'));
  assert.equal(res.headers.get('cache-control'), 'public, max-age=604800');
  assert.ok(cache.m.has('https://cache.rumo/v1/lugares/1250/687'));
});

test('segunda chamada igual sai do cache, sem chamar o Overpass', async () => {
  const { worker, chamadas } = montar([{ body: OK }]);
  await worker.fetch(req('/v1/perigos/1250/687'));
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'cache');
  assert.equal(await res.text(), OK);
  assert.equal(chamadas.length, 1);
});

test('primeiro espelho 502 e segundo ok: 200 do segundo', async () => {
  const { worker, chamadas } = montar([{ status: 502, body: 'bad' }, { body: OK }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'fresco');
  assert.equal(chamadas.length, 2);
  assert.ok(chamadas[1].startsWith(ESPELHOS[1]));
});

test('remark no corpo conta como falha e não é gravado', async () => {
  const remark = JSON.stringify({ elements: [], remark: 'runtime error: Query timed out' });
  const { worker, chamadas, cache } = montar([{ body: remark }, { body: OK }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(await res.text(), OK);
  assert.equal(chamadas.length, 2);
  assert.equal(cache.m.get(FRESCA).body, OK);
});

test('JSON quebrado ou sem elements nunca é entregue nem gravado', async () => {
  const { worker, cache } = montar([{ body: '<html>' }, { body: '{"version":0.6}' }, { body: '{"elements":"x"}' }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 502);
  assert.equal(cache.m.size, 0);
});

test('todos falham com antiga guardada: 200 antigo', async () => {
  const { worker, cache } = montar([{ status: 502, body: '' }, new Error('timeout'), { status: 429, body: '' }]);
  cache.m.set(ANTIGA, { body: OK, headers: { 'content-type': 'application/json' } });
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'antigo');
  assert.equal(await res.text(), OK);
});

test('todos falham sem cópia: 502 no-store', async () => {
  const { worker } = montar([{ status: 504, body: '' }, { status: 502, body: '' }, new Error('x')]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 502);
  assert.equal(res.headers.get('cache-control'), 'no-store');
});

test('espelho que falhou fica de lado na chamada seguinte e volta após 10 min', async () => {
  const t = { v: 1_000_000 };
  const { worker, chamadas } = montar([{ status: 502, body: '' }, { body: OK }], { t });
  await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(chamadas.length, 2); // 0 falhou, 1 ok
  chamadas.length = 0;
  t.v += 60_000;
  await worker.fetch(req('/v1/perigos/1251/687')); // outro quadrado, sem cache
  assert.equal(chamadas.length, 1);
  assert.ok(chamadas[0].startsWith(ESPELHOS[1]));
  chamadas.length = 0;
  t.v += 10 * 60_000;
  await worker.fetch(req('/v1/perigos/1252/687'));
  assert.ok(chamadas[0].startsWith(ESPELHOS[0]));
});

test('HEAD funciona', async () => {
  const { worker } = montar([{ body: OK }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687', { method: 'HEAD' }));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'fresco');
});
