// Armazém de um quadrado (Durable Object com armazenamento SQLite). Guarda UMA cópia por quadrado:
// { guardadoEm, corpo }. O Worker decide se está fresca ou antiga a partir de guardadoEm.
// (A Cache API da Cloudflare não guarda nada em *.workers.dev, por isso o armazém é um Durable Object.)
//
// GET  -> 200 com o JSON {guardadoEm, corpo}, ou 404 se não há cópia.
// PUT  -> grava o JSON {guardadoEm, corpo} do corpo da requisição; 204.

const CHAVE = 'copia';

export class ArmazemTile {
  constructor(ctx) {
    this.ctx = ctx;
  }

  async fetch(request) {
    if (request.method === 'GET') {
      const v = await this.ctx.storage.get(CHAVE);
      if (!v) return new Response('nao encontrado', { status: 404 });
      return new Response(JSON.stringify(v), { status: 200, headers: { 'content-type': 'application/json' } });
    }
    if (request.method === 'PUT') {
      const v = await request.json();
      if (!v || typeof v.guardadoEm !== 'number' || typeof v.corpo !== 'string') {
        return new Response('corpo invalido', { status: 400 });
      }
      await this.ctx.storage.put(CHAVE, { guardadoEm: v.guardadoEm, corpo: v.corpo });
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
      return await res.json();
    },
    async gravar(chave, valor) {
      const res = await stub(chave).fetch('https://armazem/', { method: 'PUT', body: JSON.stringify(valor) });
      if (!res.ok) throw new Error(`armazem ${res.status}`);
    },
  };
}
