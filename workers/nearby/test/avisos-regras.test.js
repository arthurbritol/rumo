// Regras puras dos avisos da comunidade: validade por tipo, votos, desmentido, visão sem uid e validação.
import test from "node:test";
import assert from "node:assert/strict";
import {
  TIPOS, VALIDADE_MS, LIMITE_NAO, RAIO_DUPLICATA_M, RAIO_VOTO_M, MAX_POR_CELULA, MAX_GUARDADOS,
  ativo, mesmoSentido, registrarVoto, desmentido, visao, novoAviso, validarCriacao, validarVoto, ID_AVISO_RE,
} from "../src/avisos-regras.js";

const H = 3_600_000;
const T0 = 1_700_000_000_000;
const base = (tipo = "blitz", extra = {}) => novoAviso({ id: "-21:-41:0123456789abcdef", tipo, lat: -20.3, lon: -40.3, uid: "autor", agora: T0, ...extra });

test("constantes do spec", () => {
  assert.deepEqual(TIPOS, ["blitz", "acidente", "buraco", "obstaculo", "alagamento"]);
  assert.deepEqual(VALIDADE_MS, { blitz: 3 * H, acidente: 3 * H, obstaculo: 6 * H, alagamento: 12 * H, buraco: 14 * 24 * H });
  assert.equal(LIMITE_NAO, 6);
  assert.equal(RAIO_DUPLICATA_M, 150);
  assert.equal(RAIO_VOTO_M, 2000);
  assert.equal(MAX_POR_CELULA, 300);
  assert.equal(MAX_GUARDADOS, 1000);
});

test("ativo expira por tipo no limite exato", () => {
  for (const [tipo, ms] of Object.entries(VALIDADE_MS)) {
    const a = base(tipo);
    assert.equal(ativo(a, T0), true, tipo);
    assert.equal(ativo(a, T0 + ms - 1), true, tipo);
    assert.equal(ativo(a, T0 + ms), false, tipo);
  }
});

test("um sim renova a validade inteira; um não não renova", () => {
  let a = base("blitz");
  a = registrarVoto(a, "outro", "nao", T0 + 2 * H);
  assert.equal(ativo(a, T0 + 3 * H), false);
  a = registrarVoto(a, "mais", "sim", T0 + 2 * H);
  assert.equal(a.confirmadoEm, T0 + 2 * H);
  assert.equal(ativo(a, T0 + 5 * H - 1), true);
  assert.equal(ativo(a, T0 + 5 * H), false);
  assert.equal(a.criadoEm, T0);
});

test("autor entra como sim; registrarVoto é puro e conta cada pessoa uma vez", () => {
  const a = base();
  assert.deepEqual(a.votos, { autor: "sim" });
  const b = registrarVoto(a, "x", "sim", T0 + 1);
  assert.deepEqual(a.votos, { autor: "sim" }, "original intacto");
  const c = registrarVoto(b, "x", "sim", T0 + 2);
  assert.deepEqual(visao(c, "x").sim, 2);
  // troca sim -> não e não -> sim
  const d = registrarVoto(c, "x", "nao", T0 + 3);
  assert.equal(visao(d, "x").sim, 1);
  assert.equal(visao(d, "x").nao, 1);
  const e = registrarVoto(d, "x", "sim", T0 + 4);
  assert.equal(visao(e, "x").nao, 0);
  assert.equal(visao(e, "x").sim, 2);
  // o autor pode trocar
  const f = registrarVoto(e, "autor", "nao", T0 + 5);
  assert.equal(visao(f, "autor").meuVoto, "nao");
  assert.equal(visao(f, "autor").sim, 1);
});

test("5 não mantém; 6 não desmente (e deixa de estar ativo)", () => {
  let a = base("buraco");
  for (let i = 0; i < 5; i++) a = registrarVoto(a, `n${i}`, "nao", T0 + i);
  assert.equal(desmentido(a), false);
  assert.equal(ativo(a, T0 + 10), true);
  a = registrarVoto(a, "n4", "nao", T0 + 11); // mesma pessoa de novo não conta
  assert.equal(desmentido(a), false);
  a = registrarVoto(a, "n5", "nao", T0 + 12);
  assert.equal(desmentido(a), true);
  assert.equal(ativo(a, T0 + 13), false);
  // quem trocou para sim sai da conta
  a = registrarVoto(a, "n0", "sim", T0 + 14);
  assert.equal(desmentido(a), false);
});

test("visao não contém uid nem votos", () => {
  let a = base();
  a = registrarVoto(a, "uid-segredo", "nao", T0 + 1);
  const v = visao(a, "uid-segredo");
  assert.deepEqual(Object.keys(v).sort(), ["confirmadoEm", "criadoEm", "id", "lat", "lon", "meuVoto", "nao", "rumo", "sim", "tipo"]);
  const txt = JSON.stringify(v);
  assert.ok(!txt.includes("uid-segredo"));
  assert.ok(!txt.includes("autor"));
  assert.ok(!txt.includes("votos"));
  assert.equal(v.meuVoto, "nao");
  assert.equal(visao(a, "ninguem").meuVoto, null);
});

test("validarCriacao: tipo e posição inválidos viram erro sem lançar", () => {
  assert.deepEqual(validarCriacao({ tipo: "blitz", lat: -20.3, lon: -40.3 }), { ok: true, tipo: "blitz", lat: -20.3, lon: -40.3, rumo: null });
  for (const tipo of ["", "Blitz", "radar", 3, null, undefined, "__proto__", "toString"]) {
    assert.deepEqual(validarCriacao({ tipo, lat: -20.3, lon: -40.3 }), { ok: false, erro: "tipo_invalido" }, String(tipo));
  }
  for (const [lat, lon] of [[NaN, -40], [-20, NaN], ["-20.3", -40.3], [-20.3, "-40.3"], [null, -40], [Infinity, -40],
    [40.7, -74], [-20, 10], [-60, -40], [undefined, undefined], [-20, -80]]) {
    assert.deepEqual(validarCriacao({ tipo: "buraco", lat, lon }), { ok: false, erro: "posicao_invalida" }, `${lat},${lon}`);
  }
  for (const corpo of [null, "x", 5, [], undefined]) {
    assert.deepEqual(validarCriacao(corpo), { ok: false, erro: "mensagem_invalida" });
  }
});

test("validarVoto: voto e posição", () => {
  assert.deepEqual(validarVoto({ voto: "sim", lat: -20.3, lon: -40.3 }), { ok: true, voto: "sim", lat: -20.3, lon: -40.3 });
  assert.deepEqual(validarVoto({ voto: "nao", lat: -20.3, lon: -40.3 }).ok, true);
  for (const voto of ["talvez", "", null, 1, "SIM"]) {
    assert.deepEqual(validarVoto({ voto, lat: -20.3, lon: -40.3 }), { ok: false, erro: "mensagem_invalida" });
  }
  assert.deepEqual(validarVoto({ voto: "sim", lat: "x", lon: -40 }), { ok: false, erro: "posicao_invalida" });
  assert.deepEqual(validarVoto([]), { ok: false, erro: "mensagem_invalida" });
});

test("formato do id do aviso", () => {
  for (const id of ["-21:-41:0123456789abcdef", "0:-50:ffffffffffffffff", "5:-60:0000000000000000"]) assert.ok(ID_AVISO_RE.test(id), id);
  for (const id of ["-21:-41:0123456789ABCDEF", "-021:-41:0123456789abcdef", "-21:-41:0123", "-21:-41", "x:y:0123456789abcdef", "-0:-41:0123456789abcdef"]) {
    assert.ok(!ID_AVISO_RE.test(id), id);
  }
});

test("mesmo uid repetindo sim não renova; troca de não para sim renova", () => {
  const a = base("blitz");
  const b = registrarVoto(a, "autor", "sim", T0 + 2 * H);
  assert.equal(b, a, "idempotente: mesma referência");
  assert.equal(b.confirmadoEm, T0);
  assert.equal(ativo(b, T0 + 3 * H), false);
  const c = registrarVoto(a, "x", "sim", T0 + H);
  assert.equal(c.confirmadoEm, T0 + H);
  const d = registrarVoto(c, "x", "sim", T0 + 2 * H);
  assert.equal(d, c);
  assert.equal(d.confirmadoEm, T0 + H);
  const e = registrarVoto(d, "x", "nao", T0 + 2 * H);
  assert.equal(e.confirmadoEm, T0 + H, "não não renova");
  assert.equal(registrarVoto(e, "x", "nao", T0 + 2 * H), e, "não repetido também é idempotente");
  const f = registrarVoto(e, "x", "sim", T0 + 2.5 * H);
  assert.equal(f.confirmadoEm, T0 + 2.5 * H, "troca de não para sim renova");
});

test("rumo opcional: número finito em [0, 360) é guardado; fora disso ou ausente vira null, nunca erro", () => {
  const ok = (rumo) => validarCriacao({ tipo: "blitz", lat: -20.3, lon: -40.3, rumo });
  for (const r of [0, 87.4, 359.99, 180]) assert.deepEqual(ok(r), { ok: true, tipo: "blitz", lat: -20.3, lon: -40.3, rumo: r }, String(r));
  for (const r of [-1, 360, 400, NaN, Infinity, -Infinity, "90", null, undefined, true, [90], { r: 90 }]) {
    assert.deepEqual(ok(r), { ok: true, tipo: "blitz", lat: -20.3, lon: -40.3, rumo: null }, String(r));
  }
  // o erro de tipo/posição continua tendo prioridade; rumo nunca vira erro
  assert.deepEqual(validarCriacao({ tipo: "radar", lat: -20.3, lon: -40.3, rumo: 90 }), { ok: false, erro: "tipo_invalido" });
});

test("rumo: novoAviso guarda; visao devolve inteiro arredondado a 10 graus ou null (aviso antigo sem o campo)", () => {
  const com = (rumo) => visao(novoAviso({ id: "-21:-41:0123456789abcdef", tipo: "blitz", lat: -20.3, lon: -40.3, uid: "a", agora: T0, rumo }), "a").rumo;
  assert.equal(com(87.4), 90);
  assert.equal(com(84.9), 80);
  assert.equal(com(0), 0);
  assert.equal(com(354.9), 350);
  assert.equal(com(355), 0, "355 arredonda para 360, que é 0");
  assert.equal(com(359.99), 0);
  assert.equal(com(null), null);
  assert.equal(com(undefined), null);
  assert.equal(novoAviso({ id: "x", tipo: "blitz", lat: 0, lon: 0, uid: "a", agora: T0 }).rumo, null);
  // aviso guardado antes do campo existir
  const antigo = { id: "-21:-41:0123456789abcdef", tipo: "buraco", lat: -20.3, lon: -40.3, criadoEm: T0, confirmadoEm: T0, votos: { a: "sim" } };
  assert.equal(visao(antigo, "a").rumo, null);
  // valor estranho guardado não vaza
  assert.equal(visao({ ...antigo, rumo: "x" }, "a").rumo, null);
  // o voto preserva o rumo
  const r = registrarVoto(novoAviso({ id: "x", tipo: "blitz", lat: 0, lon: 0, uid: "a", agora: T0, rumo: 270 }), "b", "sim", T0 + 1);
  assert.equal(visao(r, "b").rumo, 270);
});

test("mesmoSentido: sem rumo em qualquer lado combina; ângulo entre os rumos menor que 90 graus combina", () => {
  assert.equal(mesmoSentido(null, 90), true);
  assert.equal(mesmoSentido(90, null), true);
  assert.equal(mesmoSentido(undefined, undefined), true);
  assert.equal(mesmoSentido(10, 80), true);
  assert.equal(mesmoSentido(350, 20), true, "atravessa o 0");
  assert.equal(mesmoSentido(0, 89.9), true);
  assert.equal(mesmoSentido(0, 90), false);
  assert.equal(mesmoSentido(10, 190), false, "pista oposta");
  assert.equal(mesmoSentido(300, 30), false);
});
