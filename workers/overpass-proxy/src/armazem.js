// Armazém de um quadrado (Durable Object com armazenamento SQLite). Guarda UMA cópia por quadrado: o corpo cru do
// Overpass (string) e o instante da gravação, em valores separados (sem JSON.stringify/parse do corpo: poupa CPU em
// quadrados densos). O Worker decide se está fresca ou antiga a partir de guardadoEm.
// (A Cache API da Cloudflare não guarda nada em *.workers.dev, por isso o armazém é um Durable Object.)
//
// GET  -> 200 com o corpo cru e o cabeçalho x-guardado-em (ms), ou 404 se não há cópia.
// PUT  -> grava o corpo cru da requisição com o cabeçalho x-guardado-em; 204.

const CAB = 'x-guardado-em';

export class ArmazemTile {
  constructor(ctx) {
    this.ctx = ctx;
  }

  async fetch(request) {
    if (request.method === 'GET') {
      const v = await this.ctx.storage.get(['t', 'c']);
      const t = v.get('t');
      const c = v.get('c');
      if (typeof t !== 'number' || typeof c !== 'string') return new Response('nao encontrado', { status: 404 });
      return new Response(c, { status: 200, headers: { 'content-type': 'application/json', [CAB]: String(t) } });
    }
    if (request.method === 'PUT') {
      const cab = request.headers.get(CAB);
      const t = Number(cab);
      if (!cab || !Number.isFinite(t)) return new Response('corpo invalido', { status: 400 });
      await this.ctx.storage.put({ t, c: await request.text() });
      return new Response(null, { status: 204 });
    }
    return new Response('method not allowed', { status: 405 });
  }
}

/** Armazém do Worker apoiado no binding ARMAZEM (um Durable Object por quadrado). */
export function armazemDoBinding(env) {
  const stub = (chave) => env.ARMAZEM.get(env.ARMAZEM.idFromName(chave));
  return {
    async ler(chave) {
      const res = await stub(chave).fetch('https://armazem/', { method: 'GET' });
      if (res.status === 404) return null;
      if (!res.ok) throw new Error(`armazem ${res.status}`);
      const cab = res.headers.get(CAB);
      const guardadoEm = Number(cab);
      if (!cab || !Number.isFinite(guardadoEm)) throw new Error('armazem sem data');
      return { guardadoEm, corpo: await res.text() };
    },
    async gravar(chave, valor) {
      const res = await stub(chave).fetch('https://armazem/', { method: 'PUT', headers: { [CAB]: String(valor.guardadoEm) }, body: valor.corpo });
      if (!res.ok) throw new Error(`armazem ${res.status}`);
    },
  };
}
