// Consultas fixas do Overpass usadas pelo app (sem consulta livre) e geometria dos quadrados de 0,1°.
// As duas consultas são IDÊNTICAS às de PerigoOverpass.consulta e LugarOverpass.consulta do app (módulo navigation).

/** Espelhos do Overpass, na ordem de tentativa. */
export const ESPELHOS = [
  'https://overpass-api.de/api/interpreter',
  'https://maps.mail.ru/osm/tools/overpass/api/interpreter',
  'https://overpass.kumi.systems/api/interpreter',
];

// Retângulo que cobre o Brasil (com folga nas fronteiras).
export const BRAZIL = { south: -34.0, north: 6.0, west: -74.5, east: -33.5 };

const ESCALA = 10.0;
// Maior índice possível da grade de 0,1°.
const MAX_IX = 3600;
const MAX_IY = 1800;

function indiceValido(n, max) {
  return Number.isInteger(n) && n >= 0 && n < max;
}

function limites(ix, iy) {
  return {
    sul: iy / ESCALA - 90.0,
    norte: (iy + 1) / ESCALA - 90.0,
    oeste: ix / ESCALA - 180.0,
    leste: (ix + 1) / ESCALA - 180.0,
  };
}

/** "sul,oeste,norte,leste" com 4 casas e ponto decimal (igual a String.format(Locale.ROOT, "%.4f,...")). */
export function bbox(ix, iy) {
  const b = limites(ix, iy);
  return [b.sul, b.oeste, b.norte, b.leste].map((v) => v.toFixed(4)).join(',');
}

/** O quadrado (ix, iy) cruza o retângulo do Brasil? Índices fora da grade ou não inteiros: não. */
export function tileNoBrasil(ix, iy) {
  if (!indiceValido(ix, MAX_IX) || !indiceValido(iy, MAX_IY)) return false;
  const b = limites(ix, iy);
  return b.leste > BRAZIL.west && b.oeste < BRAZIL.east && b.norte > BRAZIL.south && b.sul < BRAZIL.north;
}

/** Consulta OverpassQL de um quadrado. `tipo`: 'perigos' ou 'lugares'; qualquer outro lança erro. */
export function consulta(tipo, ix, iy) {
  const b = bbox(ix, iy);
  if (tipo === 'perigos') {
    return '[out:json][timeout:25];(' +
      `nwr["highway"="speed_camera"](${b});` +
      `node["enforcement"~"maxspeed|speed_camera|traffic_signals|red_light"](${b});` +
      `nwr["traffic_calming"~"^(bump|hump|table|cushion|speed_table|rumble_strip)$"](${b});` +
      `node["railway"="level_crossing"](${b});` +
      ');out center tags;';
  }
  if (tipo === 'lugares') {
    return '[out:json][timeout:25];(' +
      `nwr["name"]["amenity"~"^(restaurant|cafe|fast_food|bar|pub|ice_cream|food_court|biergarten)$"](${b});` +
      `nwr["name"]["tourism"~"^(viewpoint|picnic_site|attraction|artwork|museum|gallery|zoo|aquarium|theme_park)$"](${b});` +
      `nwr["name"]["leisure"~"^(park|garden|nature_reserve|beach_resort)$"](${b});` +
      `nwr["name"]["natural"~"^(waterfall|peak)$"](${b});` +
      `nwr["name"]["historic"~"^(castle|monument|ruins|fort|archaeological_site|church|building)$"](${b});` +
      ');out center tags;';
  }
  throw new Error(`tipo de consulta desconhecido: ${tipo}`);
}
