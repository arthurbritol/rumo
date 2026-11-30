import test from 'node:test';
import assert from 'node:assert/strict';
import { criarWorker } from '../src/index.js';
import { ESPELHOS } from '../src/consultas.js';

const OK = JSON.stringify({ elements: [{ type: 'node', id: 1, lat: -21.25, lon: -54.95 }] });
const CHAVE = 'perigos/1250/687';
const DIA = 24 * 3600 * 1000;

function armazemFalso() {
  const m = new Map();
  return {
    m,
    leituras: 0,
    gravacoes: 0,
    async ler(k) {
      this.leituras++;
      return m.get(k) ?? null;
    },
    async gravar(k, v) {
      this.gravacoes++;
      m.set(k, v);
    },
  };
}

function montar(respostas, { t = { v: 1_000_000_000_000 }, armazem = armazemFalso(), opcoes = {} } = {}) {
  const chamadas = [];
  const fetchFn = async (url, init) => {
    chamadas.push({ url: String(url), init });
    const origem = ESPELHOS.findIndex((e) => String(url).startsWith(e));
    const x = respostas[origem];
    if (typeof x === 'function') return x(init);
    if (x instanceof Error) throw x;
    return new Response(x.body, { status: x.status ?? 200 });
  };
  const worker = criarWorker({ fetchFn, armazem, agora: () => t.v, ...opcoes });
  const urls = chamadas;
  return { worker, chamadas: urls, armazem, t };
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

test('índices não inteiros, negativos, gigantes ou fora do Brasil: 404 sem chamar o Overpass', async () => {
  const { worker, chamadas } = montar([{ body: OK }]);
  for (const p of ['/v1/perigos/12.5/687', '/v1/perigos/-1/687', '/v1/perigos/1e3/687', '/v1/perigos/99999999999/687',
    '/v1/perigos/1823/1388', '/v1/lugares/0/0', '/v1/perigos/%31250/687']) {
    assert.equal((await worker.fetch(req(p))).status, 404, p);
  }
  assert.equal(chamadas.length, 0);
});

test('sucesso do primeiro espelho: 200 fresco, corpo inalterado, grava uma cópia', async () => {
  const { worker, chamadas, armazem, t } = montar([{ body: OK }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'fresco');
  assert.match(res.headers.get('content-type'), /application\/json/);
  assert.equal(res.headers.get('access-control-allow-origin'), '*');
  assert.equal(res.headers.get('cache-control'), 'public, max-age=86400');
  assert.equal(await res.text(), OK);
  assert.equal(chamadas.length, 1);
  assert.ok(chamadas[0].url.startsWith(ESPELHOS[0]));
  assert.ok(chamadas[0].url.includes(encodeURIComponent('[out:json][timeout:25];')));
  assert.equal(chamadas[0].init.headers['user-agent'], 'rumo-overpass-proxy');
  assert.equal(armazem.gravacoes, 1);
  assert.deepEqual(armazem.m.get(CHAVE), { guardadoEm: t.v, corpo: OK });
});

test('lugares: fresca por 7 dias', async () => {
  const { worker, armazem } = montar([{ body: OK }]);
  const res = await worker.fetch(req('/v1/lugares/1250/687'));
  assert.equal(res.headers.get('cache-control'), 'public, max-age=604800');
  assert.ok(armazem.m.has('lugares/1250/687'));
});

test('segunda chamada sai do armazém, sem chamar o Overpass, com max-age restante', async () => {
  const { worker, chamadas, t } = montar([{ body: OK }]);
  await worker.fetch(req('/v1/perigos/1250/687'));
  t.v += 6 * 3600 * 1000; // 6 h depois
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'cache');
  assert.equal(res.headers.get('cache-control'), `public, max-age=${18 * 3600}`);
  assert.equal(await res.text(), OK);
  assert.equal(chamadas.length, 1);
});

test('índice com zeros à esquerda usa a mesma chave', async () => {
  const { worker, chamadas, armazem } = montar([{ body: OK }]);
  await worker.fetch(req('/v1/perigos/01250/687'));
  assert.deepEqual([...armazem.m.keys()], [CHAVE]);
  const res = await worker.fetch(req('/v1/perigos/1250/0687'));
  assert.equal(res.headers.get('x-rumo-origem'), 'cache');
  assert.equal(chamadas.length, 1);
});

test('cópia vencida (fresca passou) consulta de novo e regrava; só uma entrada por quadrado', async () => {
  const { worker, chamadas, armazem, t } = montar([{ body: OK }]);
  await worker.fetch(req('/v1/perigos/1250/687'));
  t.v += 2 * DIA;
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.headers.get('x-rumo-origem'), 'fresco');
  assert.equal(chamadas.length, 2);
  assert.equal(armazem.m.size, 1);
  assert.equal(armazem.m.get(CHAVE).guardadoEm, t.v);
});

test('primeiro espelho 502 e segundo ok: 200 do segundo; corpo do erro é cancelado', async () => {
  let cancelado = false;
  const falho = () => {
    const corpo = new ReadableStream({ cancel() { cancelado = true; } });
    return new Response(corpo, { status: 502 });
  };
  const { worker, chamadas } = montar([falho, { body: OK }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'fresco');
  assert.equal(chamadas.length, 2);
  assert.ok(chamadas[1].url.startsWith(ESPELHOS[1]));
  assert.equal(cancelado, true);
});

test('remark no corpo conta como falha e não é gravado', async () => {
  const remark = JSON.stringify({ elements: [], remark: 'runtime error: Query timed out' });
  const { worker, chamadas, armazem } = montar([{ body: remark }, { body: OK }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(await res.text(), OK);
  assert.equal(chamadas.length, 2);
  assert.equal(armazem.m.get(CHAVE).corpo, OK);
});

test('JSON quebrado ou sem elements nunca é entregue nem gravado', async () => {
  const { worker, armazem } = montar([{ body: '<html>' }, { body: '{"version":0.6}' }, { body: '{"elements":"x"}' }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 502);
  assert.equal(armazem.m.size, 0);
});

test('todos falham com cópia antiga (vencida, < 30 dias): 200 antigo', async () => {
  const { worker, armazem, t } = montar([{ status: 502, body: '' }, new Error('timeout'), { status: 429, body: '' }]);
  armazem.m.set(CHAVE, { guardadoEm: t.v - 10 * DIA, corpo: OK });
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'antigo');
  assert.equal(await res.text(), OK);
});

test('cópia com mais de 30 dias é descartada: 502 se todos falham', async () => {
  const { worker, armazem, t } = montar([{ status: 502, body: '' }, { status: 502, body: '' }, { status: 502, body: '' }]);
  armazem.m.set(CHAVE, { guardadoEm: t.v - 31 * DIA, corpo: OK });
  assert.equal((await worker.fetch(req('/v1/perigos/1250/687'))).status, 502);
});

test('todos falham sem cópia: 502 no-store', async () => {
  const { worker } = montar([{ status: 504, body: '' }, { status: 502, body: '' }, new Error('x')]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 502);
  assert.equal(res.headers.get('cache-control'), 'no-store');
  assert.equal(res.headers.get('content-type'), 'application/json');
  assert.deepEqual(await res.json(), { erro: 'upstream error' });
});

test('gravação vai para ctx.waitUntil quando existe; sem ctx, é aguardada', async () => {
  const a = montar([{ body: OK }]);
  const pend = [];
  const res = await a.worker.fetch(req('/v1/perigos/1250/687'), {}, { waitUntil: (p) => pend.push(p) });
  assert.equal(res.status, 200);
  assert.equal(pend.length, 1);
  await Promise.all(pend);
  assert.equal(a.armazem.gravacoes, 1);
  const b = montar([{ body: OK }]);
  await b.worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(b.armazem.gravacoes, 1);
});

test('falha na gravação via waitUntil não vira rejeição', async () => {
  const armazem = { async ler() { return null; }, async gravar() { throw new Error('x'); } };
  const { worker } = montar([{ body: OK }], { armazem });
  const pend = [];
  const res = await worker.fetch(req('/v1/perigos/1250/687'), {}, { waitUntil: (p) => pend.push(p) });
  assert.equal(res.status, 200);
  await Promise.all(pend); // não rejeita
});

test('corpo maior que 1.900.000 caracteres: servido 200 mas não gravado', async () => {
  const grande = JSON.stringify({ elements: [], pad: 'x'.repeat(1_900_000) });
  const { worker, armazem } = montar([{ body: grande }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal((await res.text()).length, grande.length);
  assert.equal(armazem.gravacoes, 0);
});

test('armazém que falha ao ler vale como ausente; ao gravar, a resposta continua 200', async () => {
  const armazem = {
    async ler() { throw new Error('do fora'); },
    async gravar() { throw new Error('do fora'); },
  };
  const { worker } = montar([{ body: OK }], { armazem });
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'fresco');
  assert.equal(await res.text(), OK);
});

test('armazém quebrado e todos os espelhos fora: 502 (não 500)', async () => {
  const armazem = { async ler() { throw new Error('x'); }, async gravar() { throw new Error('x'); } };
  const { worker } = montar([{ status: 502, body: '' }, { status: 502, body: '' }, { status: 502, body: '' }], { armazem });
  assert.equal((await worker.fetch(req('/v1/perigos/1250/687'))).status, 502);
});

test('espelho que falhou fica de lado na chamada seguinte e volta após 10 min', async () => {
  const t = { v: 1_000_000_000_000 };
  const { worker, chamadas } = montar([{ status: 502, body: '' }, { body: OK }], { t });
  await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(chamadas.length, 2); // 0 falhou, 1 ok
  chamadas.length = 0;
  t.v += 60_000;
  await worker.fetch(req('/v1/perigos/1251/687')); // outro quadrado, sem cópia
  assert.equal(chamadas.length, 1);
  assert.ok(chamadas[0].url.startsWith(ESPELHOS[1]));
  chamadas.length = 0;
  t.v += 10 * 60_000;
  await worker.fetch(req('/v1/perigos/1252/687'));
  assert.ok(chamadas[0].url.startsWith(ESPELHOS[0]));
});

test('HEAD funciona e não devolve corpo', async () => {
  const { worker } = montar([{ body: OK }]);
  const res = await worker.fetch(req('/v1/perigos/1250/687', { method: 'HEAD' }));
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('x-rumo-origem'), 'fresco');
  assert.equal(await res.text(), '');
});

test('espelho lento é cortado pelo AbortController e o seguinte é tentado', async () => {
  const lento = (init) => new Promise((_, rejeita) => {
    init.signal.addEventListener('abort', () => rejeita(new Error('abortado')));
  });
  const { worker, chamadas } = montar([lento, { body: OK }], { opcoes: { tempoEspelhoMs: 20 } });
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 200);
  assert.equal(chamadas.length, 2);
});

test('teto total: o laço para quando o tempo acaba', async () => {
  const t = { v: 1_000_000_000_000 };
  const gasta = () => { t.v += 10_000; return new Response('', { status: 502 }); };
  const { worker, chamadas } = montar([gasta, gasta, gasta], { t, opcoes: { tempoTotalMs: 15_000 } });
  const res = await worker.fetch(req('/v1/perigos/1250/687'));
  assert.equal(res.status, 502);
  assert.equal(chamadas.length, 2); // o terceiro não é tentado
});
