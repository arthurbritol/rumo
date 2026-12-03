import test from 'node:test';
import assert from 'node:assert/strict';
import { cellId, cellsInRadius, distanceM, fuzzOffset, applyOffset, ocultarParado } from '../src/geo.js';

test('cellId usa o piso de latitude e longitude', () => {
  assert.equal(cellId(-20.31, -40.31), '-21:-41');
  assert.equal(cellId(0.5, 0.5), '0:0');
});

test('cellsInRadius a 20 km do centro de um quadrado devolve 1 id', () => {
  const ids = cellsInRadius(-20.5, -40.5, 20);
  assert.deepEqual(ids, ['-21:-41']);
});

test('cellsInRadius a 5 km da quina entre quatro quadrados devolve 4 ids distintos', () => {
  const ids = cellsInRadius(-21, -41, 5);
  assert.equal(ids.length, 4);
  assert.equal(new Set(ids).size, 4);
  for (const id of ['-22:-42', '-22:-41', '-21:-42', '-21:-41']) assert.ok(ids.includes(id), id);
});

test('distanceM entre dois pontos de Vitória a ~1 km fica entre 990 e 1010 m', () => {
  // Pontos a ~1 km: mesmo meridiano, 0,009° de latitude (~1.000 m).
  const a = { lat: -20.3155, lon: -40.3128 };
  const b = { lat: -20.3065, lon: -40.3128 };
  const d = distanceM(a, b);
  assert.ok(d > 990 && d < 1010, `distância ${d}`);
  assert.equal(distanceM(a, a), 0);
});

test('fuzzOffset é determinístico por uid, dia e segredo', async () => {
  const a = await fuzzOffset('uid1', '2026-11-11', 'segredo');
  const b = await fuzzOffset('uid1', '2026-11-11', 'segredo');
  assert.deepEqual(a, b);
  const c = await fuzzOffset('uid1', '2026-11-12', 'segredo');
  assert.notDeepEqual(a, c);
});

// Bonecos por perto: um único desvio de 50 a 100 m por pessoa e por dia (antes 200 a 400 m).
test('fuzzOffset tem módulo entre 50 e 100 m para 200 uids', async () => {
  let menor = Infinity;
  let maior = -Infinity;
  for (let i = 0; i < 200; i++) {
    const { eastM, northM } = await fuzzOffset(`uid-${i}`, '2026-11-11', 'segredo');
    const m = Math.sqrt(eastM ** 2 + northM ** 2);
    assert.ok(m >= 50 - 1e-6 && m <= 100 + 1e-6, `módulo ${m}`);
    menor = Math.min(menor, m);
    maior = Math.max(maior, m);
  }
  // Ocupa a faixa toda (não ficou preso num valor fixo).
  assert.ok(menor < 60 && maior > 90, `faixa ${menor}..${maior}`);
});

test('fuzzOffset é estável por (uid, dia) e muda entre dias para a maioria dos uids', async () => {
  let mudou = 0;
  for (let i = 0; i < 50; i++) {
    const a1 = await fuzzOffset(`u${i}`, '2026-12-03', 'segredo');
    const a2 = await fuzzOffset(`u${i}`, '2026-12-03', 'segredo');
    assert.deepEqual(a1, a2);
    const b = await fuzzOffset(`u${i}`, '2026-12-04', 'segredo');
    if (a1.eastM !== b.eastM || a1.northM !== b.northM) mudou++;
  }
  assert.equal(mudou, 50);
});

// Parado: deslocamento real menor que 30 m em 5 min esconde a pessoa.
const P0 = { lat: -20.3, lon: -40.3 };
const aNorte = (m) => ({ lat: P0.lat + m / 111320, lon: P0.lon });
const T0 = Date.parse('2026-12-03T12:00:00Z');

test('ocultarParado: 29 m em 5 min some; 31 m não', () => {
  assert.equal(ocultarParado([{ ...P0, t: T0 }, { ...aNorte(29), t: T0 + 300_000 }], T0 + 300_000), true);
  assert.equal(ocultarParado([{ ...P0, t: T0 }, { ...aNorte(31), t: T0 + 300_000 }], T0 + 300_000), false);
});

// Rodada 1 (decisão do revisor): falta de histórico conta como parado. Antes: "menos de 5 min de
// histórico nunca esconde" (quem abria o app em casa aparecia em casa por 5 min).
test('ocultarParado: sem histórico ou com menos de 5 min, só aparece depois de se afastar 30 m da 1ª amostra', () => {
  assert.equal(ocultarParado([], T0), true);
  assert.equal(ocultarParado(undefined, T0), true);
  assert.equal(ocultarParado([{ ...P0, t: T0 }], T0), true);
  assert.equal(ocultarParado([{ ...P0, t: T0 }, { ...P0, t: T0 + 200_000 }], T0 + 299_999), true);
  assert.equal(ocultarParado([{ ...P0, t: T0 }, { ...aNorte(29), t: T0 + 10_000 }], T0 + 10_000), true);
  assert.equal(ocultarParado([{ ...P0, t: T0 }, { ...aNorte(31), t: T0 + 10_000 }], T0 + 10_000), false);
  // afastou e voltou dentro dos 5 min: ainda há uma amostra a 30 m ou mais da primeira, aparece
  assert.equal(ocultarParado([{ ...P0, t: T0 }, { ...aNorte(40), t: T0 + 20_000 }, { ...P0, t: T0 + 40_000 }], T0 + 40_000), false);
  assert.equal(ocultarParado([{ ...P0, t: T0 }], T0 + 300_000), true);
});

test('ocultarParado: tremor do GPS abaixo de 30 m continua escondido; voltar a andar reaparece', () => {
  const h = [
    { ...P0, t: T0 },
    { ...aNorte(12), t: T0 + 60_000 },
    { ...aNorte(-10), t: T0 + 120_000 },
    { ...aNorte(20), t: T0 + 240_000 },
    { ...aNorte(5), t: T0 + 300_000 },
  ];
  assert.equal(ocultarParado(h, T0 + 300_000), true);
  assert.equal(ocultarParado([...h, { ...aNorte(40), t: T0 + 310_000 }], T0 + 310_000), false);
});

test('ocultarParado: só olha os últimos 5 min (a âncora é a última posição de 5 min atrás)', () => {
  // Andou muito antes, está parado há 5 min: some.
  const h = [
    { ...aNorte(-5000), t: T0 - 600_000 },
    { ...P0, t: T0 },
    { ...aNorte(10), t: T0 + 150_000 },
    { ...aNorte(3), t: T0 + 300_000 },
  ];
  assert.equal(ocultarParado(h, T0 + 300_000), true);
  // Ainda dentro dos 5 min desde que parou: não some.
  assert.equal(ocultarParado(h.slice(0, 3), T0 + 200_000), false);
});

test('applyOffset converte metros em graus', () => {
  const p = applyOffset(-20, -40, { eastM: 0, northM: 111320 });
  assert.ok(Math.abs(p.lat - -19) < 1e-9);
  assert.ok(Math.abs(p.lon - -40) < 1e-9);
  const q = applyOffset(0, -40, { eastM: 111320, northM: 0 });
  assert.ok(Math.abs(q.lon - -39) < 1e-9);
});
