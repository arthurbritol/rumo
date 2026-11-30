import test from 'node:test';
import assert from 'node:assert/strict';
import { ArmazemTile, armazemDoBinding } from '../src/armazem.js';

function criar() {
  const mapa = new Map();
  const ctx = { storage: { async get(k) { return mapa.get(k); }, async put(k, v) { mapa.set(k, v); } } };
  return new ArmazemTile(ctx);
}

test('ArmazemTile: GET sem cópia é 404; PUT grava e GET devolve', async () => {
  const a = criar();
  assert.equal((await a.fetch(new Request('https://armazem/', { method: 'GET' }))).status, 404);
  const put = await a.fetch(new Request('https://armazem/', { method: 'PUT', body: JSON.stringify({ guardadoEm: 5, corpo: '{"elements":[]}' }) }));
  assert.equal(put.status, 204);
  const res = await a.fetch(new Request('https://armazem/', { method: 'GET' }));
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { guardadoEm: 5, corpo: '{"elements":[]}' });
});

test('ArmazemTile: PUT inválido é 400 e outros métodos 405', async () => {
  const a = criar();
  assert.equal((await a.fetch(new Request('https://armazem/', { method: 'PUT', body: '{"corpo":1}' }))).status, 400);
  assert.equal((await a.fetch(new Request('https://armazem/', { method: 'DELETE' }))).status, 405);
});

test('armazemDoBinding: um objeto por chave, ler/gravar pelo stub', async () => {
  const objetos = new Map();
  const env = {
    ARMAZEM: {
      idFromName: (n) => n,
      get: (id) => {
        if (!objetos.has(id)) objetos.set(id, criar());
        const o = objetos.get(id);
        return { fetch: (u, init) => o.fetch(new Request(u, init)) };
      },
    },
  };
  const arm = armazemDoBinding(env);
  assert.equal(await arm.ler('perigos/1/1'), null);
  await arm.gravar('perigos/1/1', { guardadoEm: 9, corpo: 'x' });
  assert.deepEqual(await arm.ler('perigos/1/1'), { guardadoEm: 9, corpo: 'x' });
  assert.equal(await arm.ler('perigos/1/2'), null);
});
