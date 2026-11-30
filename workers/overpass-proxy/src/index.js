// Servidor intermediário do Overpass do Rumo (Cloudflare Worker).
//
// O app pede  GET /v1/{perigos|lugares}/{ix}/{iy}  (quadrado de 0,1°) e este servidor pergunta ao Overpass com uma
// consulta FIXA (idêntica à do app), tentando os espelhos em ordem. Cada resposta boa fica no cache da Cloudflare
// (fresca: 24 h perigos / 7 dias lugares) e também numa cópia antiga de 30 dias, entregue se todos os espelhos falharem.
// Ordem: fresca -> espelhos -> antiga -> 502 sem cache. Não há consulta livre: só tipo e índices do quadrado entram.

import { ESPELHOS, consulta, tileNoBrasil } from './consultas.js';

const ROTA = /^\/v1\/(perigos|lugares)\/(\d{1,5})\/(\d{1,5})$/;
const TTL_FRESCA = { perigos: 24 * 3600, lugares: 7 * 24 * 3600 };
const TTL_ANTIGA = 30 * 24 * 3600;
const TEMPO_ESPELHO_MS = 8_000;
const TEMPO_TOTAL_MS = 22_000;
const PAUSA_ESPELHO_MS = 10 * 60_000;

function texto(status, corpo, extra = {}) {
  return new Response(corpo, { status, headers: { 'content-type': 'text/plain; charset=utf-8', ...extra } });
}

function json(corpo, origem, cacheControl) {
  return new Response(corpo, {
    status: 200,
    headers: {
      'content-type': 'application/json',
      'cache-control': cacheControl,
      'access-control-allow-origin': '*',
      'x-rumo-origem': origem,
    },
  });
}

/** Resposta boa do Overpass: JSON objeto, sem `remark` e com `elements` lista. */
function respostaValida(corpo) {
  try {
    const raiz = JSON.parse(corpo);
    return raiz !== null && typeof raiz === 'object' && !Array.isArray(raiz) && !('remark' in raiz) && Array.isArray(raiz.elements);
  } catch {
    return false;
  }
}

export function criarWorker({ fetchFn, cache, agora }) {
  // Espelho -> instante até o qual fica de lado (memória do isolado; some quando ele é reciclado).
  const pausados = new Map();

  async function perguntar(espelho, query, tempoMs) {
    const ctl = new AbortController();
    const timer = setTimeout(() => ctl.abort(), tempoMs);
    try {
      const res = await fetchFn(`${espelho}?data=${encodeURIComponent(query)}`, { signal: ctl.signal });
      if (!res.ok) return null; // 429/502/504 e afins
      const corpo = await res.text();
      return respostaValida(corpo) ? corpo : null;
    } catch {
      return null; // tempo esgotado ou rede
    } finally {
      clearTimeout(timer);
    }
  }

  async function buscar(query) {
    const inicio = agora();
    let candidatos = ESPELHOS.filter((e) => (pausados.get(e) ?? 0) <= inicio);
    if (candidatos.length === 0) candidatos = ESPELHOS; // todos de lado: tenta mesmo assim
    for (const espelho of candidatos) {
      const restante = TEMPO_TOTAL_MS - (agora() - inicio);
      if (restante <= 0) break;
      const corpo = await perguntar(espelho, query, Math.min(TEMPO_ESPELHO_MS, restante));
      if (corpo !== null) {
        pausados.delete(espelho);
        return corpo;
      }
      pausados.set(espelho, agora() + PAUSA_ESPELHO_MS);
    }
    return null;
  }

  return {
    async fetch(request) {
      if (request.method !== 'GET' && request.method !== 'HEAD') return texto(405, 'method not allowed');
      const url = new URL(request.url);
      const m = ROTA.exec(url.pathname);
      if (!m) return texto(404, 'not found');
      const tipo = m[1];
      const ix = Number(m[2]);
      const iy = Number(m[3]);
      if (!tileNoBrasil(ix, iy)) return texto(404, 'tile outside coverage');

      const c = cache();
      const chaveFresca = `https://cache.rumo/v1/${tipo}/${ix}/${iy}`;
      const chaveAntiga = `${chaveFresca}/antigo`;
      const ttl = TTL_FRESCA[tipo];

      const guardada = await c.match(chaveFresca);
      if (guardada) return json(await guardada.text(), 'cache', `public, max-age=${ttl}`);

      const corpo = await buscar(consulta(tipo, ix, iy));
      if (corpo !== null) {
        await c.put(chaveFresca, json(corpo, 'fresco', `public, max-age=${ttl}`));
        await c.put(chaveAntiga, json(corpo, 'fresco', `public, max-age=${TTL_ANTIGA}`));
        return json(corpo, 'fresco', `public, max-age=${ttl}`);
      }

      const antiga = await c.match(chaveAntiga);
      if (antiga) return json(await antiga.text(), 'antigo', 'no-store');
      return texto(502, 'upstream error', { 'cache-control': 'no-store' });
    },
  };
}

export default criarWorker({ fetchFn: (...a) => fetch(...a), cache: () => caches.default, agora: Date.now });
