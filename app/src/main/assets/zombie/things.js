'use strict';

/**
 * What the run itself puts on the road: safe houses with their gate and its planks, wrecks with somebody
 * on the roof, crates under parachutes, the helicopter, flares. Each stands at the metre Java gives it.
 *
 * Every mesh here is built across the road: u to the right of the way you run, v up, w back down the
 * road, from a point on its crown.
 */

var things = { haven: null, wreck: null, crate: null, chute: null, chopper: null, pad: null, planks: null, bits: null, havenLamps: [], padLamps: [] };
var TK = null;

function thingsInit() {
  if (!TK) { TK = new Kit(9000, 20000); }
  things.haven = buildHaven();
  things.wreck = buildWreck();
  things.crate = [0, 1, 2].map(buildCrate);
  things.chute = buildChute();
  things.chopper = buildChopper();
  things.pad = buildPad();
  things.planks = dynMesh(16 * 24, 16 * 36);
  things.planks.shown = '';
}

function dynMesh(nv, ni) {
  var m = { vb: gl.createBuffer(), ib: gl.createBuffer(), n: 0, at: 0, first: 0, kit: new Kit(nv + 16, ni + 24) };
  gl.bindBuffer(gl.ARRAY_BUFFER, m.vb);
  gl.bufferData(gl.ARRAY_BUFFER, (nv + 16) * 28, gl.DYNAMIC_DRAW);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, m.ib);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, (ni + 24) * 2, gl.DYNAMIC_DRAW);
  return m;
}

function dynSend(m) {
  var k = m.kit;
  gl.bindBuffer(gl.ARRAY_BUFFER, m.vb);
  gl.bufferSubData(gl.ARRAY_BUFFER, 0, k.u8.subarray(0, k.nv * 28));
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, m.ib);
  gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, 0, k.idx.subarray(0, k.ni));
  m.n = k.ni;
}

var GATE = 4.15;                     // half the opening

function buildHaven() {
  var k = TK;
  k.clear();
  var lamps = [];
  var fake = { s0: 0, lamps: lamps };
  kitLamps = [];
  var warm = [1.0, 0.72, 0.36];
  [[-GATE - 0.5, 3.9, 0.9], [GATE + 0.5, 3.9, 0.9], [-GATE - 0.5, 3.9, -0.9], [GATE + 0.5, 3.9, -0.9]].forEach(function (p, i) {
    kitLamps.push([p[0], p[1], p[2], warm[0] * 0.8, warm[1] * 0.8, warm[2] * 0.8, 11]);
    if (i < 2) { lamps.push({ x: p[0], y: p[1] + 0.1, z: p[2] * 0.6, r: 1, g: 0.75, b: 0.4, size: 1.8, road: 1 }); }
  });
  kitLamps.push([9.5, 2.9, -5.4, 1.0, 0.6, 0.26, 9]);
  lamps.push({ x: 10.4, y: 2.9, z: -5.0, r: 1, g: 0.62, b: 0.28, size: 0.8, road: 0 });
  var S = WALL.stone;
  for (var sd = -1; sd < 2; sd += 2) {
    var x = sd * (GATE + 0.5);
    k.tint(1.05, 1.02, 1);
    k.box(x, 0, 0, 1.0, 3.7, 1.0, cut(S, 0, 0, 0.25, 0.92), 0.6);
    k.tint(0.8, 0.8, 0.8);
    k.box(x, 3.7, 0, 1.25, 0.16, 1.25, cut(WALL.concrete, 0, 0, 0.4, 0.1));
    k.tint(1, 1, 1);
    k.box(x, 3.86, 0, 0.42, 0.40, 0.42, WALL.lamp);
    k.box(x, 4.26, 0, 0.56, 0.10, 0.56, WALL.iron);
    k.box(x - sd * 0.53, 0.0, 0.0, 0.10, 3.0, 0.7, WALL.hazard, 0.7);
    // sheets of tin from the pillar out past the houses, both faces, on posts
    for (var i = 0; i < 4; i++) {
      var a = sd * (GATE + 1.0 + i * 2.4), b = sd * (GATE + 1.0 + (i + 1) * 2.4);
      var l = Math.min(a, b), h = Math.max(a, b);
      var tall = 2.7 + (i % 2) * 0.25;
      k.tint(0.9 + 0.1 * (i % 3), 0.95, 1);
      k.face(l, h, 0, tall, 0.04, cut(WALL.tin, 0.1 * i, 0, 0.1 * i + 0.6, 0.7), 0.6);
      k.quad(h, 0, -0.04, l, 0, -0.04, l, tall, -0.04, h, tall, -0.04, cut(WALL.tin, 0, 0, 0.6, 0.7), 0.6);
      k.tint(1, 1, 1);
      k.box(b, 0, -0.12, 0.14, tall + 0.35, 0.14, WALL.plank);
    }
    // sandbags at the foot
    for (i = 0; i < 9; i++) {
      var row = i < 5 ? 0 : i < 8 ? 1 : 2;
      var u = x + sd * (0.7 + (i < 5 ? i : i < 8 ? i - 4.5 : 1.5) * 0.62);
      k.tint(1.0, 0.86, 0.62);
      k.pipe([u - 0.32, 0.14 + row * 0.24, 0.75 - row * 0.08], [u + 0.32, 0.14 + row * 0.24, 0.75 - row * 0.08], 0.16, 0.15, 6, WALL.white, 0.8, true);
    }
  }
  // the beam over the road
  k.tint(0.9, 0.85, 0.8);
  k.box(0, 4.5, 0, 2 * GATE + 2.2, 0.34, 0.34, WALL.plank);
  k.tint(1, 1, 1);
  k.box(-GATE - 0.5, 4.3, 0, 0.2, 0.5, 0.2, WALL.plank); k.box(GATE + 0.5, 4.3, 0, 0.2, 0.5, 0.2, WALL.plank);
  k.box(-1.6, 4.0, 0, 0.06, 0.5, 0.06, WALL.iron); k.box(1.6, 4.0, 0, 0.06, 0.5, 0.06, WALL.iron);
  // the house itself, inside on the right, every window lit
  var r = seeded(41);
  k.go(7.6, 0, -4.6, -Math.PI / 2);
  // u runs back along the road from here: its front faces the road
  k.shift(-4.6, 0, 0);
  house(fake, k, 9.2, r, { mat: 'stone', win: ['winE', 'winA', 'winE'], door: 'doorA', floors: 2, roof: 'tile', lit: 1, deep: 7 });
  k.go(-7.4, 0, -5, Math.PI / 2 + 0.2);
  car(k, seeded(4), [1.2, 1.15, 1.05]);
  k.go(-6.4, 0, -10, 0.3);
  for (i = 0; i < 4; i++) { k.tint(1, 0.95, 0.85); k.box((i % 2) * 1.1, Math.floor(i / 2) * 0.8, 0, 1.0, 0.8, 0.9, WALL.plank, 0.7); }
  k.go(0, 0, 0, 0);
  k.tint(1, 1, 1);
  // a drum with a fire in it
  barrel(k, -5.6, -2.6, 0.2);
  things.havenLamps = lamps.map(function (L) { return L; });
  var m = k.mesh();
  // and its cut-outs: the signs, both ways
  k.clear();
  k.card('note2', 0, 3.42, 0.06, 1.75, 0);
  k.card('note2', 0, 3.42, -0.06, 1.75, Math.PI);
  k.go(-9.6, 0, -9, 0); k.card('bareB', 0, 0, 0, 0.8, 0.3);
  m.cards = k.mesh();
  return m;
}

function buildWreck() {
  var k = TK;
  k.clear();
  kitLamps = [[0, 1.2, 2.4, 0.9, 0.35, 0.05, 3.5]];
  // nose into the kerb, one wheel off the ground
  k.go(0, 0, 0, -Math.PI / 2 + 0.42);
  car(k, seeded(1), [0.95, 0.72, 0.28]);
  k.go(0, 0, 0, 0);
  k.tint(1, 1, 1);
  k.pipe([1.5, 0.34, 2.0], [1.5, 0.34, 2.24], 0.34, 0.34, 10, WALL.iron, 1, true);
  k.tint(1.2, 0.5, 0.1);
  for (var i = 0; i < 2; i++) { k.pipe([-1.5 + i * 0.5, 0, 2.6 + i * 0.7], [-1.5 + i * 0.5, 0.6, 2.6 + i * 0.7], 0.19, 0.03, 8, WALL.white); }
  k.tint(1, 1, 1);
  return k.mesh();
}

function buildCrate(loot) {
  var k = TK;
  k.clear();
  kitLamps = [];
  var c = [[1.15, 0.45, 0.25], [0.95, 0.80, 0.55], [1.2, 1.15, 1.1]][loot];
  k.tint(c[0], c[1], c[2]);
  k.box(0, 0, 0, 1.25, 1.05, 1.25, WALL.plank, 0.75);
  k.tint(0.35, 0.36, 0.40);
  for (var a = -1; a < 2; a += 2) {
    for (var b = -1; b < 2; b += 2) { k.box(a * 0.60, 0, b * 0.60, 0.14, 1.08, 0.14, WALL.white); }
    k.box(0, 0.50, a * 0.63, 1.28, 0.12, 0.05, WALL.white); k.box(a * 0.63, 0.50, 0, 0.05, 0.12, 1.28, WALL.white);
  }
  if (loot === 2) {
    k.tint(1.3, 0.12, 0.10);
    for (a = 0; a < 4; a++) { k.go(0, 0, 0, a * Math.PI / 2); k.face(-0.10, 0.10, 0.22, 0.86, 0.67, WALL.white); k.face(-0.32, 0.32, 0.44, 0.64, 0.68, WALL.white); }
    k.go(0, 0, 0, 0);
  } else if (loot === 0) {
    for (a = 0; a < 3; a++) { k.tint(1.3, 0.16, 0.10); k.pipe([-0.3 + a * 0.3, 1.05, 0], [-0.3 + a * 0.3 + 0.05, 1.55, 0.04], 0.07, 0.07, 6, WALL.white, 1, true); }
  } else {
    k.tint(1, 0.95, 0.85);
    for (a = 0; a < 3; a++) { k.box(0.05 * a, 1.05 + a * 0.07, 0.1 * a - 0.1, 1.7, 0.07, 0.24, WALL.plank); }
  }
  k.tint(1, 1, 1);
  return k.mesh();
}

function buildChute() {
  var k = TK;
  k.clear();
  kitLamps = [];
  var N = 12, R = 2.6;
  for (var i = 0; i < N; i++) {
    var a = i / N * 6.2832, b = (i + 1) / N * 6.2832;
    var on = i % 2 === 0;
    k.tint(on ? 1.5 : 1.35, on ? 0.62 : 1.3, on ? 0.18 : 1.2);
    var prev = null;
    for (var j = 0; j <= 3; j++) {
      var e = j / 3 * Math.PI / 2;
      var r = R * Math.cos(e) * (j === 0 ? 0.94 : 1), y = 3.6 + 1.7 * Math.sin(e);
      var p = [Math.cos(a) * r, y - (j === 0 ? 0.25 : 0), Math.sin(a) * r, Math.cos(b) * r, y - (j === 0 ? 0.25 : 0), Math.sin(b) * r];
      if (prev) {
        k.quad(prev[3], prev[4], prev[5], prev[0], prev[1], prev[2], p[0], p[1], p[2], p[3], p[4], p[5], WALL.white);
        k.quad(prev[0], prev[1], prev[2], prev[3], prev[4], prev[5], p[3], p[4], p[5], p[0], p[1], p[2], WALL.white, 0.5, 0.5);
      }
      prev = p;
    }
    if (on) { k.tint(1, 1, 1); k.pipe([Math.cos(a) * R * 0.94, 3.35, Math.sin(a) * R * 0.94], [Math.cos(a) * 0.5, 1.05, Math.sin(a) * 0.5], 0.018, 0.018, 3, WALL.white); }
  }
  k.tint(1, 1, 1);
  return k.mesh();
}

/** A round-nosed rescue helicopter: a hull of rings, a boom, skids. Nose towards -w. */
function buildChopper() {
  var k = TK;
  k.clear();
  kitLamps = [];
  var rings = [[-3.1, 0.12, 1.25, 0.12], [-2.8, 0.62, 1.32, 0.55], [-2.1, 1.02, 1.55, 0.95], [-0.9, 1.18, 1.72, 1.18], [0.6, 1.14, 1.80, 1.16], [1.7, 0.80, 2.0, 0.86], [2.5, 0.36, 2.15, 0.42], [6.2, 0.15, 2.45, 0.20]];
  var N = 12;
  for (var i = 0; i < rings.length - 1; i++) {
    var a = rings[i], b = rings[i + 1];
    for (var j = 0; j < N; j++) {
      var t0 = j / N * 6.2832, t1 = (j + 1) / N * 6.2832;
      var mid = Math.sin((t0 + t1) / 2);
      var side = Math.abs(Math.cos((t0 + t1) / 2));
      var glass = (i <= 2 && mid > -0.15 && (i < 2 || mid < 0.82)) || (i === 3 && side > 0.8 && mid > -0.1);
      if (glass) { k.tint(1.8, 1.9, 2.0); } else if (mid < -0.55) { k.tint(0.4, 0.42, 0.45); } else if (i > 4 || i === 3 && mid > 0.3) { k.tint(1.35, 0.42, 0.10); } else { k.tint(1.35, 0.95 - 0.5 * (i % 2 ? 0 : 1), 0.12); }
      k.quad(Math.cos(t0) * a[1], a[2] + Math.sin(t0) * a[3], a[0], Math.cos(t1) * a[1], a[2] + Math.sin(t1) * a[3], a[0], Math.cos(t1) * b[1], b[2] + Math.sin(t1) * b[3], b[0], Math.cos(t0) * b[1], b[2] + Math.sin(t0) * b[3], b[0], glass ? WALL.glass : cut(WALL.paint, 0, 0.1, 0.5, 0.5));
      k.quad(Math.cos(t0) * b[1], b[2] + Math.sin(t0) * b[3], b[0], Math.cos(t1) * b[1], b[2] + Math.sin(t1) * b[3], b[0], Math.cos(t1) * a[1], a[2] + Math.sin(t1) * a[3], a[0], Math.cos(t0) * a[1], a[2] + Math.sin(t0) * a[3], a[0], glass ? WALL.glass : cut(WALL.paint, 0, 0.1, 0.5, 0.5));
    }
  }
  // an open door on each side with the light on inside
  k.tint(1, 1, 1);
  k.end(-0.5, 0.9, 1.05, 2.35, 1.19, 1, WALL.lamp); k.end(-0.5, 0.9, 1.05, 2.35, -1.19, -1, WALL.lamp);
  k.tint(1.35, 0.42, 0.10);
  k.box(0, 2.6, 6.0, 0.10, 1.35, 0.8, WALL.white); k.box(0, 2.5, 5.3, 2.0, 0.07, 0.5, WALL.white);
  k.tint(0.6, 0.62, 0.66);
  k.box(0, 2.9, 0, 0.7, 0.35, 1.6, WALL.white); k.pipe([0, 3.2, 0], [0, 3.75, 0], 0.10, 0.08, 6, WALL.white);
  for (var sd = -1; sd < 2; sd += 2) {
    k.pipe([sd * 1.05, 0.08, -2.0], [sd * 1.05, 0.08, 1.7], 0.07, 0.07, 5, WALL.white);
    k.pipe([sd * 1.05, 0.1, -1.1], [sd * 0.7, 0.9, -0.9], 0.05, 0.05, 4, WALL.white); k.pipe([sd * 1.05, 0.1, 0.9], [sd * 0.7, 0.9, 0.8], 0.05, 0.05, 4, WALL.white);
  }
  k.tint(1, 1, 1);
  return k.mesh();
}

/** The place it stands on: a painted circle, floodlights, a wire fence with a way in. */
function buildPad() {
  var k = TK;
  k.clear();
  var lamps = [];
  kitLamps = [[4, 4, 5, 0.8, 0.85, 0.7, 14], [15, 4, 5, 0.8, 0.85, 0.7, 14], [4, 4, -6, 0.8, 0.85, 0.7, 14], [15, 4, -6, 0.8, 0.85, 0.7, 14]];
  k.go(9.6, 0.05, 0, 0);
  k.tint(0.75, 0.75, 0.78);
  k.lid(-5.4, 5.4, -5.4, 5.4, 0.0, WALL.concrete);
  k.tint(1.1, 1.05, 0.4);
  for (var i = 0; i < 20; i++) {
    var a = i / 20 * 6.2832, b = (i + 1) / 20 * 6.2832;
    k.quad(Math.cos(a) * 4.6, 0.02, Math.sin(a) * 4.6, Math.cos(a) * 4.2, 0.02, Math.sin(a) * 4.2, Math.cos(b) * 4.2, 0.02, Math.sin(b) * 4.2, Math.cos(b) * 4.6, 0.02, Math.sin(b) * 4.6, WALL.white);
  }
  k.tint(1.2, 1.2, 1.2);
  k.lid(-1.4, -0.9, -1.7, 1.7, 0.02, WALL.white); k.lid(0.9, 1.4, -1.7, 1.7, 0.02, WALL.white); k.lid(-0.9, 0.9, -0.25, 0.25, 0.02, WALL.white);
  k.tint(1, 1, 1);
  for (i = 0; i < 4; i++) {
    var x = i % 2 ? 5.6 : -5.6, z = i < 2 ? 5.6 : -5.6;
    k.pipe([x, 0, z], [x, 4.0, z], 0.07, 0.05, 5, WALL.iron);
    k.box(x, 4.0, z, 0.5, 0.35, 0.3, WALL.lamp);
    lamps.push({ x: 9.6 + x, y: 4.2, z: z, r: 0.95, g: 0.95, b: 0.8, size: 1.8, road: i % 2 ? 0 : 1 });
  }
  // what the last wall is nailed to
  k.go(0, 0, 0, 0);
  for (i = -1; i < 2; i += 2) { k.box(i * (GATE + 0.25), 0, 0, 0.34, 3.7, 0.42, WALL.plank, 0.6); k.box(i * (GATE + 1.0), 0, 0.1, 0.9, 0.5, 0.9, WALL.concrete, 0.6); }
  things.padLamps = lamps;
  var m = k.mesh();
  k.clear();
  k.go(0, 0, 0, 0);
  k.card('note3', 5.6, 2.0, 7, 1.2, 0); k.card('note3', 5.6, 2.0, 6.96, 1.2, Math.PI);
  k.go(9.6, 0, -8, 0); k.fence('link', -5.5, 5.5, 0, 0, 2);
  m.cards = k.mesh();
  return m;
}

/* ---------------- planks ---------------- */

var plankHit = -9;                   // when the last one went up, or the wall was last hit
var plankShake = 0;

/** The wall across the gate: `n` planks of fourteen, nailed any old how. `grow` 0..1 is the newest flying in. */
function planksBuild(n, shake) {
  var key = Math.round(n * 50) + (shake > 0.02 ? Stage.seconds * 1000 : 0);
  var m = things.planks;
  if (m.shown === key) { return; }
  m.shown = key;
  var k = m.kit;
  k.clear();
  kitLamps = [[-GATE, 3.6, 0.9, 0.8, 0.58, 0.29, 11], [GATE, 3.6, 0.9, 0.8, 0.58, 0.29, 11], [0, 3.6, -1.5, 0.5, 0.36, 0.18, 9]];
  var whole = Math.floor(n + 0.001);
  for (var i = 0; i < Math.min(14, Math.ceil(n - 0.001)); i++) {
    var part = i < whole ? 1 : n - whole;
    var tilt = (hash2(i, 3) - 0.5) * 0.10, y = 0.30 + i * 0.235, c = 0.75 + hash2(i, 4) * 0.45;
    var u = (hash2(i, 6) - 0.5) * 0.5, L = 2 * GATE + 0.9;
    var sx = shake * Math.sin(Stage.seconds * 60 + i * 2) * 0.05;
    var up = (1 - part) * 2.2;
    k.go(u + sx, y + up, 0.16 * (i % 2 ? 1 : -1) + sx, 0);
    k.tint(c, c * 0.94, c * 0.84);
    var h = 0.24, w = 0.05, a = L / 2;
    for (var sd = -1; sd < 2; sd += 2) {
      if (sd > 0) { k.quad(-a, -tilt * a - h / 2, w, a, tilt * a - h / 2, w, a, tilt * a + h / 2, w, -a, -tilt * a + h / 2, w, WALL.plank, 0.8, 1); } else { k.quad(a, tilt * a - h / 2, -w, -a, -tilt * a - h / 2, -w, -a, -tilt * a + h / 2, -w, a, tilt * a + h / 2, -w, WALL.plank, 0.8, 1); }
    }
    k.quad(-a, -tilt * a + h / 2, w, a, tilt * a + h / 2, w, a, tilt * a + h / 2, -w, -a, -tilt * a + h / 2, -w, WALL.plank);
  }
  dynSend(m);
}

/* ---------------- sparks, smoke, splinters ---------------- */

var P_MAX = 170;
var parts = { x: new Float32Array(P_MAX), y: new Float32Array(P_MAX), z: new Float32Array(P_MAX), vx: new Float32Array(P_MAX), vy: new Float32Array(P_MAX), vz: new Float32Array(P_MAX), t: new Float32Array(P_MAX), life: new Float32Array(P_MAX), size: new Float32Array(P_MAX), kind: new Uint8Array(P_MAX), r: new Uint8Array(P_MAX), g: new Uint8Array(P_MAX), b: new Uint8Array(P_MAX), a: new Uint8Array(P_MAX), at: 0 };
parts.t.fill(9);
parts.life.fill(1);
var K_SPARK = 0, K_SMOKE = 1, K_WOOD = 2, K_SPLASH = 3;

function emit(kind, x, y, z, vx, vy, vz, life, size, r, g, b, a) {
  var i = parts.at;
  parts.at = (i + 1) % P_MAX;
  parts.x[i] = x; parts.y[i] = y; parts.z[i] = z; parts.vx[i] = vx; parts.vy[i] = vy; parts.vz[i] = vz;
  parts.t[i] = 0; parts.life[i] = life; parts.size[i] = size; parts.kind[i] = kind;
  parts.r[i] = r; parts.g[i] = g; parts.b[i] = b; parts.a[i] = a;
}

function partsStep(dt) {
  for (var i = 0; i < P_MAX; i++) {
    if (parts.t[i] >= parts.life[i]) { continue; }
    parts.t[i] += dt;
    var k = parts.kind[i];
    parts.vy[i] -= (k === K_SMOKE ? -0.35 : k === K_SPARK ? 5 : 9.8) * dt;
    var drag = Math.exp(-dt * (k === K_SMOKE ? 1.4 : 0.5));
    parts.vx[i] *= drag; parts.vz[i] *= drag;
    if (k === K_SMOKE) { parts.vy[i] *= drag; }
    parts.x[i] += parts.vx[i] * dt; parts.y[i] += parts.vy[i] * dt; parts.z[i] += parts.vz[i] * dt;
    var gy = roadY(-parts.z[i]) + 0.04;
    if (k !== K_SMOKE && parts.y[i] < gy) { parts.y[i] = gy; parts.vy[i] *= -0.3; parts.vx[i] *= 0.5; parts.vz[i] *= 0.5; }
  }
}

function partsDraw() {
  for (var i = 0; i < P_MAX; i++) {
    if (parts.t[i] >= parts.life[i]) { continue; }
    var q = parts.t[i] / parts.life[i], k = parts.kind[i];
    var s = parts.size[i], f = 1 - q;
    if (k === K_SMOKE) {
      s *= 0.6 + 1.8 * q;
      var a = parts.a[i] * f * Math.min(1, q * 6);
      Sky.face('puff', parts.x[i], parts.y[i], parts.z[i], s, s, parts.r[i] * a / 255, parts.g[i] * a / 255, parts.b[i] * a / 255, a);
    } else if (k === K_WOOD) {
      Sky.face('streak', parts.x[i], parts.y[i], parts.z[i], s * (0.5 + 0.5 * Math.sin(q * 30 + i)), s * 2.4, parts.r[i] * 0.7, parts.g[i] * 0.7, parts.b[i] * 0.7, 255 * Math.min(1, f * 4));
    } else {
      Sky.face(k === K_SPLASH ? 'soft' : 'spark', parts.x[i], parts.y[i], parts.z[i], s, s, parts.r[i] * f, parts.g[i] * f, parts.b[i] * f, 0);
    }
  }
}
