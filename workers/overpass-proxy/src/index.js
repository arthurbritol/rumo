// Servidor intermediário do Overpass do Rumo (Cloudflare Worker).
//
// O app pede  GET /v1/{perigos|lugares}/{ix}/{iy}  (quadrado de 0,1°) e este servidor pergunta ao Overpass com uma
// consulta FIXA (idêntica à do app), tentando os espelhos em ordem. Cada resposta boa fica guardada no armazém do
// quadrado (Durable Object): fresca por 24 h (perigos) / 7 dias (lugares) e, depois, usada como cópia antiga até 30 dias
// se todos os espelhos falharem. Ordem: fresca -> espelhos -> antiga -> 502 sem cache.
// Não há consulta livre: só tipo e índices do quadrado entram.

import { ESPELHOS, consulta, tileNoBrasil } from './consultas.js';
import { armazemDoBinding } from './armazem.js';

export { ArmazemTile } from './armazem.js';

const ROTA = /^\/v1\/(perigos|lugares)\/(\d{1,5})\/(\d{1,5})$/;
const TTL_FRESCA_S = { perigos: 24 * 3600, lugares: 7 * 24 * 3600 };
const TTL_ANTIGA_MS = 30 * 24 * 3600 * 1000;
const PAUSA_ESPELHO_MS = 10 * 60_000;
// Limite de um valor no Durable Object é ~2 MB; acima disso nem tenta gravar (a resposta sai normal).
const MAX_GRAVAR = 1_900_000;

function texto(status, corpo, extra = {}) {
  return new Response(corpo, { status, headers: { 'content-type': 'text/plain; charset=utf-8', ...extra } });
}

function json(corpo, origem, cacheControl, metodo) {
  return new Response(metodo === 'HEAD' ? null : corpo, {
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

/**
 * `armazem`: { ler(chave) -> {guardadoEm, corpo}|null, gravar(chave, {guardadoEm, corpo}) } ou função (env) -> armazem.
 * `tempoEspelhoMs` / `tempoTotalMs`: tempos por espelho e total (padrão 14 s e 22 s).
 */
export function criarWorker({ fetchFn, armazem, agora, tempoEspelhoMs = 14_000, tempoTotalMs = 22_000 }) {
  // Espelho -> instante até o qual fica de lado (memória do isolado; some quando ele é reciclado).
  const pausados = new Map();

  async function perguntar(espelho, query, tempoMs) {
    const ctl = new AbortController();
    const timer = setTimeout(() => ctl.abort(), tempoMs);
    try {
      const res = await fetchFn(`${espelho}?data=${encodeURIComponent(query)}`, {
        signal: ctl.signal,
        headers: { 'user-agent': 'rumo-overpass-proxy' },
      });
      if (!res.ok) {
        try { await res.body?.cancel(); } catch { /* ignora */ }
        return null; // 429/502/504 e afins
      }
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
      const restante = tempoTotalMs - (agora() - inicio);
      if (restante <= 0) break;
      const corpo = await perguntar(espelho, query, Math.min(tempoEspelhoMs, restante));
      if (corpo !== null) {
        pausados.delete(espelho);
        return corpo;
      }
      pausados.set(espelho, agora() + PAUSA_ESPELHO_MS);
    }
    return null;
  }

  return {
    async fetch(request, env, ctx) {
      if (request.method !== 'GET' && request.method !== 'HEAD') return texto(405, 'method not allowed');
      const metodo = request.method;
      const url = new URL(request.url);
      const m = ROTA.exec(url.pathname);
      if (!m) return texto(404, 'not found');
      const tipo = m[1];
      const ix = Number(m[2]);
      const iy = Number(m[3]);
      if (!tileNoBrasil(ix, iy)) return texto(404, 'tile outside coverage');

      const arm = typeof armazem === 'function' ? armazem(env) : armazem;
      const chave = `${tipo}/${ix}/${iy}`;
      const ttlMs = TTL_FRESCA_S[tipo] * 1000;

      // Leitura: falha do armazém = sem cópia.
      let copia = null;
      try {
        const v = await arm.ler(chave);
        if (v && typeof v.guardadoEm === 'number' && typeof v.corpo === 'string' && agora() - v.guardadoEm < TTL_ANTIGA_MS) copia = v;
      } catch { /* conta como ausente */ }

      if (copia) {
        const idade = agora() - copia.guardadoEm;
        if (idade < ttlMs) {
          const restanteS = Math.max(0, Math.floor((ttlMs - idade) / 1000));
          return json(copia.corpo, 'cache', `public, max-age=${restanteS}`, metodo);
        }
      }

      const corpo = await buscar(consulta(tipo, ix, iy));
      if (corpo !== null) {
        if (corpo.length <= MAX_GRAVAR) {
          // Fora do caminho da resposta; falha de gravação nunca aparece.
          const gravacao = (async () => {
            try {
              await arm.gravar(chave, { guardadoEm: agora(), corpo });
            } catch { /* falha ao gravar não derruba a resposta */ }
          })();
          if (ctx && typeof ctx.waitUntil === 'function') ctx.waitUntil(gravacao);
          else await gravacao;
        }
        return json(corpo, 'fresco', `public, max-age=${TTL_FRESCA_S[tipo]}`, metodo);
      }

      if (copia) return json(copia.corpo, 'antigo', 'no-store', metodo);
      return new Response(JSON.stringify({ erro: 'upstream error' }), {
        status: 502,
        headers: { 'content-type': 'application/json', 'cache-control': 'no-store' },
      });
    },
  };
}

export default criarWorker({ fetchFn: (...a) => fetch(...a), armazem: armazemDoBinding, agora: Date.now });
