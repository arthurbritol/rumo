import test from 'node:test';
import assert from 'node:assert/strict';
import { bbox, consulta, tileNoBrasil, ESPELHOS, BRAZIL } from '../src/consultas.js';

test('bbox: sul,oeste,norte,leste com 4 casas e ponto decimal', () => {
  assert.equal(bbox(1250, 687), '-21.3000,-55.0000,-21.2000,-54.9000');
  assert.equal(bbox(1800, 900), '0.0000,0.0000,0.1000,0.1000');
});

test('consulta perigos: igual a PerigoOverpass.consulta do app', () => {
  const b = '-21.3000,-55.0000,-21.2000,-54.9000';
  const esperado =
    '[out:json][timeout:25];(' +
    `nwr["highway"="speed_camera"](${b});` +
    `node["enforcement"~"maxspeed|speed_camera|traffic_signals|red_light"](${b});` +
    `nwr["traffic_calming"~"^(bump|hump|table|cushion|speed_table|rumble_strip)$"](${b});` +
    `node["railway"="level_crossing"](${b});` +
    ');out center tags;';
  assert.equal(consulta('perigos', 1250, 687), esperado);
});

test('consulta lugares: igual a LugarOverpass.consulta do app', () => {
  const b = '-21.3000,-55.0000,-21.2000,-54.9000';
  const esperado =
    '[out:json][timeout:25];(' +
    `nwr["name"]["amenity"~"^(restaurant|cafe|fast_food|bar|pub|ice_cream|food_court|biergarten)$"](${b});` +
    `nwr["name"]["tourism"~"^(viewpoint|picnic_site|attraction|artwork|museum|gallery|zoo|aquarium|theme_park)$"](${b});` +
    `nwr["name"]["leisure"~"^(park|garden|nature_reserve|beach_resort)$"](${b});` +
    `nwr["name"]["natural"~"^(waterfall|peak)$"](${b});` +
    `nwr["name"]["historic"~"^(castle|monument|ruins|fort|archaeological_site|church|building)$"](${b});` +
    ');out center tags;';
  assert.equal(consulta('lugares', 1250, 687), esperado);
});

test('consulta: tipo desconhecido lança erro', () => {
  assert.throws(() => consulta('livre', 1, 1));
});

test('tileNoBrasil: São Paulo dentro, Europa e fora da grade fora', () => {
  // SP: lat -23.55, lon -46.63 -> iy = 664, ix = 1333
  assert.equal(tileNoBrasil(1333, 664), true);
  // Paris: lat 48.85, lon 2.35 -> iy 1388, ix 1823
  assert.equal(tileNoBrasil(1823, 1388), false);
  assert.equal(tileNoBrasil(-1, 664), false);
  assert.equal(tileNoBrasil(1333.5, 664), false);
  assert.equal(tileNoBrasil(1e12, 664), false);
});

test('constantes: espelhos na ordem e retângulo do Brasil', () => {
  assert.deepEqual(ESPELHOS, [
    'https://overpass-api.de/api/interpreter',
    'https://maps.mail.ru/osm/tools/overpass/api/interpreter',
    'https://overpass.kumi.systems/api/interpreter',
  ]);
  assert.deepEqual(BRAZIL, { south: -34.0, north: 6.0, west: -74.5, east: -33.5 });
});
