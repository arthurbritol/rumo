// Seleção das Celulas avisadas na hora quando alguém bloqueia (sem I/O).
import test from "node:test";
import assert from "node:assert/strict";
import { celulasDoBloqueio } from "../src/celula.js";

const ordenar = (xs) => [...xs].sort();

test("sem posição: só a Celula do tipo oposto no mesmo quadrado (como antes)", () => {
  assert.deepEqual(celulasDoBloqueio("-21:-41", "moto", null), ["c|-21:-41"]);
  assert.deepEqual(celulasDoBloqueio("-21:-41", "carro", null), ["-21:-41"]);
  assert.deepEqual(celulasDoBloqueio(null, "moto", { lat: -20.3, lon: -40.3 }), []);
});

test("posição no meio do quadrado: o raio de 5 km não toca vizinhos, só o tipo oposto", () => {
  assert.deepEqual(celulasDoBloqueio("-21:-41", "moto", { lat: -20.5, lon: -40.5 }), ["c|-21:-41"]);
});

test("perto da divisa norte: avisa o tipo oposto daqui e os dois tipos do vizinho, nunca a si mesma", () => {
  // -20.01 está a ~1,1 km da divisa com -20:-41
  const moto = celulasDoBloqueio("-21:-41", "moto", { lat: -20.01, lon: -40.5 });
  assert.deepEqual(ordenar(moto), ordenar(["c|-21:-41", "-20:-41", "c|-20:-41"]));
  const carro = celulasDoBloqueio("-21:-41", "carro", { lat: -20.01, lon: -40.5 });
  assert.deepEqual(ordenar(carro), ordenar(["-21:-41", "-20:-41", "c|-20:-41"]));
});

test("perto de um canto: quatro quadrados, sete Celulas além desta; nunca repete", () => {
  const r = celulasDoBloqueio("-21:-41", "moto", { lat: -20.01, lon: -40.01 });
  assert.deepEqual(ordenar(r), ordenar(["c|-21:-41", "-20:-41", "c|-20:-41", "-21:-40", "c|-21:-40", "-20:-40", "c|-20:-40"]));
  assert.equal(new Set(r).size, r.length);
  assert.ok(!r.includes("-21:-41"), "não avisa a si mesma");
});

test("a 6 km da divisa: o vizinho fica de fora", () => {
  assert.deepEqual(celulasDoBloqueio("-21:-41", "moto", { lat: -20.055, lon: -40.5 }), ["c|-21:-41"]);
});

test("posição inválida: só o tipo oposto", () => {
  assert.deepEqual(celulasDoBloqueio("-21:-41", "moto", { lat: NaN, lon: -40.5 }), ["c|-21:-41"]);
});
