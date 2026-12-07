// Regras puras dos avisos da comunidade (blitz, acidente, buraco, obstáculo, via alagada).
// Sem I/O e sem relógio próprio: quem chama passa `agora`. Usadas pelo DO `Avisos` e pelo roteador.
//
// Aviso guardado: {id, tipo, lat, lon, rumo, criadoEm, confirmadoEm, votos: {uid: "sim"|"nao"}}.
// `rumo` (graus, 0 a 359.99, ou null) entrou depois: aviso guardado antes não tem o campo e vale null.
// `votos` (com os uids) nunca sai do servidor: o que vai ao app é sempre `visao()`.

const H = 3_600_000;

export const TIPOS = ["blitz", "acidente", "buraco", "obstaculo", "alagamento"];

// Validade sem nenhum "sim" novo, contada do último "sim" (ou da criação).
export const VALIDADE_MS = {
  blitz: 3 * H,
  acidente: 3 * H,
  obstaculo: 6 * H,
  alagamento: 12 * H,
  buraco: 14 * 24 * H,
};

export const LIMITE_NAO = 6; // pessoas diferentes em "não" que derrubam o aviso (mais de 5)
export const RAIO_DUPLICATA_M = 150; // mesmo tipo ativo até aqui vira voto "sim" em vez de aviso novo
export const RAIO_VOTO_M = 2000; // só vota quem está até aqui do aviso
export const MAX_POR_CELULA = 300; // máximo devolvido pelo GET (maior confirmadoEm primeiro)
export const MAX_GUARDADOS = 1000; // teto guardado por quadrado: ao criar com ele cheio, saem os mais antigos

// Mesmo retângulo do Brasil do roteador (index.js) e do Worker de trânsito.
const BRASIL = { south: -34.0, north: 6.0, west: -74.5, east: -33.5 };

// Id do aviso: quadrado canônico (o mesmo CELL_RE do index.js) + 16 hex aleatórios.
export const ID_AVISO_RE = /^(0|-?[1-9]\d{0,2}):(0|-?[1-9]\d{0,3}):[0-9a-f]{16}$/;

const ehTipo = (t) => typeof t === "string" && TIPOS.includes(t);

export function posicaoValida(lat, lon) {
  return typeof lat === "number" && typeof lon === "number" && Number.isFinite(lat) && Number.isFinite(lon) &&
    lat >= BRASIL.south && lat <= BRASIL.north && lon >= BRASIL.west && lon <= BRASIL.east;
}

const ehObjeto = (o) => o !== null && typeof o === "object" && !Array.isArray(o);

// Rumo opcional em graus: número finito em [0, 360); qualquer outra coisa é "sem rumo" (null).
export function rumoValido(r) {
  return typeof r === "number" && Number.isFinite(r) && r >= 0 && r < 360 ? r : null;
}

// Rumo que sai do servidor: inteiro arredondado a 10° (0..350) ou null.
const arredRumo = (r) => {
  const v = rumoValido(r);
  return v === null ? null : (Math.round(v / 10) * 10) % 360;
};

// Dois avisos são do mesmo sentido (podem ser duplicata) se algum não tem rumo ou se o ângulo
// entre os rumos é menor que 90°. Pista oposta não confirma o aviso do outro sentido.
export function mesmoSentido(r1, r2) {
  const a = rumoValido(r1);
  const b = rumoValido(r2);
  if (a === null || b === null) return true;
  const d = Math.abs(a - b) % 360;
  return Math.min(d, 360 - d) < 90;
}

// Corpo do POST /avisos. Nunca lança. `rumo` nunca é motivo de erro.
export function validarCriacao(corpo) {
  if (!ehObjeto(corpo)) return { ok: false, erro: "mensagem_invalida" };
  if (!ehTipo(corpo.tipo)) return { ok: false, erro: "tipo_invalido" };
  if (!posicaoValida(corpo.lat, corpo.lon)) return { ok: false, erro: "posicao_invalida" };
  return { ok: true, tipo: corpo.tipo, lat: corpo.lat, lon: corpo.lon, rumo: rumoValido(corpo.rumo) };
}

// Corpo do POST /avisos/<id>/voto. Nunca lança.
export function validarVoto(corpo) {
  if (!ehObjeto(corpo)) return { ok: false, erro: "mensagem_invalida" };
  if (corpo.voto !== "sim" && corpo.voto !== "nao") return { ok: false, erro: "mensagem_invalida" };
  if (!posicaoValida(corpo.lat, corpo.lon)) return { ok: false, erro: "posicao_invalida" };
  return { ok: true, voto: corpo.voto, lat: corpo.lat, lon: corpo.lon };
}

// Aviso novo: o autor já conta como um "sim".
export function novoAviso({ id, tipo, lat, lon, uid, agora, rumo = null }) {
  return { id, tipo, lat, lon, rumo: rumoValido(rumo), criadoEm: agora, confirmadoEm: agora, votos: { [uid]: "sim" } };
}

function contar(aviso) {
  let sim = 0;
  let nao = 0;
  for (const v of Object.values(aviso.votos ?? {})) {
    if (v === "sim") sim++;
    else if (v === "nao") nao++;
  }
  return { sim, nao };
}

export function desmentido(aviso) {
  return contar(aviso).nao >= LIMITE_NAO;
}

export function ativo(aviso, agora) {
  const validade = VALIDADE_MS[aviso?.tipo];
  if (!validade) return false;
  return agora < aviso.confirmadoEm + validade && !desmentido(aviso);
}

// Voto atual da pessoa no aviso ("sim", "nao" ou null).
export function votoDe(aviso, uid) {
  const v = Object.prototype.hasOwnProperty.call(aviso.votos ?? {}, uid) ? aviso.votos[uid] : null;
  return v === "sim" || v === "nao" ? v : null;
}

// Devolve uma cópia com o voto da pessoa (um por pessoa; trocar vale). Só um "sim" NOVO da pessoa
// (primeiro voto dela ou troca de "não" para "sim") renova `confirmadoEm`. Repetir o mesmo voto é
// idempotente: devolve o próprio `aviso` (mesma referência), para ninguém manter um aviso vivo sozinho.
export function registrarVoto(aviso, uid, voto, agora) {
  if (votoDe(aviso, uid) === voto) return aviso;
  const votos = { ...aviso.votos, [uid]: voto };
  return { ...aviso, votos, confirmadoEm: voto === "sim" ? agora : aviso.confirmadoEm };
}

// O que o app vê: contagens, o voto de quem pergunta e o rumo (arredondado); nenhum uid.
export function visao(aviso, uid) {
  const { sim, nao } = contar(aviso);
  const meu = votoDe(aviso, uid);
  return {
    id: aviso.id,
    tipo: aviso.tipo,
    lat: aviso.lat,
    lon: aviso.lon,
    rumo: arredRumo(aviso.rumo),
    criadoEm: aviso.criadoEm,
    confirmadoEm: aviso.confirmadoEm,
    sim,
    nao,
    meuVoto: meu === "sim" || meu === "nao" ? meu : null,
  };
}
