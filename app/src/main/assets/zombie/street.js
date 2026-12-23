'use strict';

/**
 * The street, sixty metres at a time. Which district a metre lies in comes from the run (district.js
 * numbers are Java's DISTRICTS); what stands there comes from dice thrown by the metre, so the same
 * place always looks the same. A piece is built in slices of a few milliseconds and drawn in three
 * calls: the ground, what is solid, and what is cut out.
 *
 * Kept free on purpose: the right-hand kerb (survivors wait there on wrecks), and a clearing round every
 * safe house and landing place, which things.js fills.
 */

var PIECE = 60;
var KERB = 3.7;                      // half the carriageway
var WALK = 6.0;                      // and to the far side of the pavement
var street = { from: 0, count: 0, pieces: {}, jobs: [], left: 1, n: -1 };

var KG = null, KW = null, KC = null;

/** What each district is built of. Shares are the chances of what stands on a plot. */
var PLACES = [
  { n: 'RIVERSIDE', left: 'river', right: ['cottage', 'cottage', 'terrace', 'trees', 'shop'], walk: 1, lamp: 1, wet: 1.0, tree: 'bareA' },
  { n: 'OLD TOWN', left: ['church', 'gable', 'graves', 'gable'], right: ['gable', 'shop', 'gable', 'graves', 'stone'], walk: 1, lamp: 1, wet: 0.9, tree: 'yewA' },
  { n: 'THE DOCKS', left: ['warehouse', 'boxes', 'warehouse', 'yard'], right: ['warehouse', 'boxes', 'yard'], walk: 0, lamp: 2, wet: 1.0, tree: 'bareC' },
  { n: 'MILL ROW', left: ['terrace', 'terrace', 'shop', 'terrace'], right: ['terrace', 'terrace', 'mill', 'terrace'], walk: 1, lamp: 1, wet: 0.95, tree: 'bareB' },
  { n: 'NORTHGATE', left: ['tower', 'park', 'tower', 'shop'], right: ['tower', 'yard', 'tower', 'gateway'], walk: 1, lamp: 2, wet: 0.8, tree: 'bareC' },
  { n: 'THE STACKS', left: ['works', 'tanks', 'works', 'boxes'], right: ['works', 'warehouse', 'tanks'], walk: 0, lamp: 2, wet: 1.0, tree: 'bareC' },
  { n: 'GREENWAY', left: ['trees', 'cabin', 'trees', 'park'], right: ['cabin', 'trees', 'trees', 'park'], walk: 0, lamp: 1, wet: 0.6, tree: 'bareA' },
  { n: 'HARBOUR END', left: ['hut', 'hut', 'cabin', 'boats'], right: 'sea', walk: 1, lamp: 1, wet: 1.0, tree: 'bareC' }
];

function districtAt(s) {
  var d = game.dc + Math.floor((s - game.ds) / DISTRICT_M);
  return ((d % 8) + 8) % 8;
}

/** Metres to the nearest clearing: a safe house, or the landing place at a district's end. */
function clearingAt(s) {
  var q = s - game.ds;
  var k = Math.floor(q / DISTRICT_M);
  var r = q - k * DISTRICT_M;
  var best = Math.min(r + 0 * k, DISTRICT_M - r);
  if (k * DISTRICT_M + game.ds < 1) { best = DISTRICT_M - r; }       // nothing at the very start
  for (var i = 1; i <= 4; i++) { best = Math.min(best, Math.abs(r - i * 500)); }
  return best;
}

/* ---------------- one piece ---------------- */

function Piece(i) {
  this.i = i;
  this.s0 = i * PIECE;
  this.lamps = [];                   // the lights along it: x, y, z in the world, r, g, b, size, flicker
  this.done = false;
  this.vb = null;
  this.ib = null;
  this.g = null; this.w = null; this.c = null;
}

/** Puts a kit on the road: s metres along, `lat` to the side, facing the road (side -1: from the right). */
function onRoad(k, p, s, lat, yaw, v) {
  var h = roadTurn(s);
  k.go(roadX(s) + lat * Math.cos(h), roadY(s) + (v || 0), -(s - p.s0) + lat * Math.sin(h), yaw);
}

function facing(s, side) {
  // side > 0: it stands on the right and looks left
  return side > 0 ? -Math.PI / 2 - roadTurn(s) : Math.PI / 2 - roadTurn(s);
}

var LAMP_COLS = [null, [1.0, 0.62, 0.26], [0.92, 0.78, 0.46]];

/** Where the street lamps are: every thirty metres, one side then the other. Some have had enough. */
function lampAt(j) {
  var s = j * 30 + 9;
  var side = j & 1 ? 1 : -1;
  var P = PLACES[districtAt(s)];
  if (side > 0 && P.right === 'sea' || clearingAt(s) < 13) { return null; }
  var r = hash2(j, 77);
  return { s: s, side: side, lat: side * (WALK - 0.55), h: P.lamp === 2 ? 6.6 : 5.0, kind: P.lamp, dead: r < 0.16, sick: r > 0.88, lean: (hash2(j, 78) - 0.5) * 0.10, seed: j };
}

function gatherLamps(p) {
  kitLamps = [];
  for (var j = Math.floor((p.s0 - 30) / 30); j <= Math.ceil((p.s0 + PIECE + 10) / 30); j++) {
    var L = lampAt(j);
    if (!L || L.dead) { continue; }
    var c = LAMP_COLS[L.kind];
    var hd = L.lat - L.side * (L.kind === 2 ? 1.5 : 0.35);
    var h = roadTurn(L.s);
    kitLamps.push([roadX(L.s) + hd * Math.cos(h), roadY(L.s) + L.h - 0.3, -(L.s - p.s0) + hd * Math.sin(h), c[0], c[1], c[2], L.kind === 2 ? 15 : 13]);
    if (L.s >= p.s0 && L.s < p.s0 + PIECE) {
      p.lamps.push({ x: roadX(L.s) + hd * Math.cos(h), y: roadY(L.s) + L.h - 0.32, z: -L.s + hd * Math.sin(h), r: c[0], g: c[1], b: c[2], size: 1.5, sick: L.sick, seed: L.seed, road: 1 });
    }
  }
}

/** Another light, from a window or over a door: it glows, and it lights what is built after it. */
function smallLight(p, k, u, v, w, r, g, b, reach, size) {
  var x = k.ox + k.ux * u + k.wx * w, y = k.oy + v, z = k.oz + k.uz * u + k.wz * w;
  if (reach) { kitLamps.push([x, y, z, r * 0.8, g * 0.8, b * 0.8, reach]); }
  if (size) { p.lamps.push({ x: x, y: y, z: z - p.s0, r: r, g: g, b: b, size: size, sick: false, seed: 0, road: 0 }); }
}

/* ---------------- the ground ---------------- */

var COLS = [
  // lat, height, asphalt, paving, grass, wet
  [-46, 0.1, 0, 0, 1, 0.3], [-24, 0.1, 0, 0, 1, 0.3], [-12, 0.1, 0, 0, 1, 0.3], [-8.2, 0.12, 0, 0, 1, 0.3], [-6.0, 0.13, 0, 1, 0, 0.7], [-3.74, 0.13, 0, 1, 0, 0.8],
  [-3.70, -0.02, 1, 0, 0, 1.25], [-2.4, 0.0, 1, 0, 0, 0.9], [-0.8, 0.04, 1, 0, 0, 0.95], [0.8, 0.04, 1, 0, 0, 0.95], [2.4, 0.0, 1, 0, 0, 0.9], [3.70, -0.02, 1, 0, 0, 1.25],
  [3.74, 0.13, 0, 1, 0, 0.8], [6.0, 0.13, 0, 1, 0, 0.7], [8.2, 0.12, 0, 0, 1, 0.3], [12, 0.1, 0, 0, 1, 0.3], [24, 0.1, 0, 0, 1, 0.3], [46, 0.1, 0, 0, 1, 0.3]
];

function buildGround(p) {
  var k = KG;
  k.clear();
  var n = 24;
  var i, j;
  for (j = 0; j <= n; j++) {
    var s = p.s0 + j / n * PIECE;
    var P = PLACES[districtAt(s)];
    var h = roadTurn(s), ch = Math.cos(h), sh = Math.sin(h);
    var x0 = roadX(s), y0 = roadY(s), z0 = -(s - p.s0);
    var yard = smoothstep(17, 12, clearingAt(s));
    for (i = 0; i < COLS.length; i++) {
      var C = COLS[i];
      var lat = C[0], y = C[1], a = C[2], b = C[3], g = C[4], wet = C[5];
      var out = Math.abs(lat);
      if (!P.walk && out > 3.72) {                        // no pavement: a broken verge
        if (out < 6.5) { b = 0.25; g = 0.75; y = 0.04 + 0.03 * vnoise(s * 0.4, lat); }
        if (P.lamp === 2 && out < 13) { a = 0.7; b = 0.3; g = 0; wet = 0.9; y = 0.0; }
      }
      if (yard > 0 && lat > 3 && lat < 25) {
        a = lerp(a, 0.75, yard); b = lerp(b, 0.25, yard); g *= 1 - yard; y = lerp(y, 0.02, yard); wet = lerp(wet, 0.8, yard);
      }
      var sea = lat < 0 ? P.left === 'river' : P.right === 'sea';
      if (sea && out === 6.0) { lat *= 6.95 / 6.0; } else if (sea && out === 8.2) { lat *= 7.15 / 8.2; }    // paved to the wall, and the drop inside it
      if (sea && out > 7.5) { a = b = g = 0; y = out > 9 ? -1.3 : -1.3; wet = 1; }
      wet *= P.wet;
      var q = k.vert(x0 + lat * ch, y0 + y, z0 + lat * sh, 0, 1, 0, clamp((lat + 64) / 128, 0, 1), j / n * PIECE / 64, 1);
      k.u8[q * 28 + 20] = a * 255; k.u8[q * 28 + 21] = b * 255; k.u8[q * 28 + 22] = g * 255; k.u8[q * 28 + 23] = clamp(wet, 0, 1) * 255;
      if (i && j) {
        var w = COLS.length;
        k.tri(q - 1 - w, q - w, q);
        k.tri(q - 1 - w, q, q - 1);
      }
    }
  }
}

/** What is painted on the road, and what has blown onto it. */
function buildRoadThings(p) {
  var k = KW;
  var r = seeded(p.i * 131 + 7 + districtAt(p.s0 + 30) * 1019);
  for (var s = p.s0 + 1; s < p.s0 + PIECE - 2; s += 7.5) {
    if (clearingAt(s) < 8 || r() < 0.12) { continue; }
    onRoad(k, p, s + 1.25, 0, facing(s, -1), 0.055);
    var g = 0.42 + 0.35 * r();
    k.tint(g, g, g * 0.94);
    k.lid(-1.25, 1.25, -0.06, 0.06, 0, WALL.white);
  }
  // kerb stones
  k.tint(0.62, 0.62, 0.62);
  if (PLACES[districtAt(p.s0 + 30)].walk) {
    for (var side = -1; side < 2; side += 2) {
      for (s = p.s0; s < p.s0 + PIECE - 0.1; s += 6) {
        onRoad(k, p, s + 3, side * KERB, facing(s + 3, side), -0.05);
        k.face(-3.05, 3.05, 0, 0.19, 0.03, cut(WALL.concrete, 0, 0.1, 1, 0.16), 0.55, 1);
        k.lid(-3.05, 3.05, -0.16, 0.03, 0.19, cut(WALL.concrete, 0, 0.1, 1, 0.16));
      }
    }
  }
  k.tint(1, 1, 1);
}

/* ---------------- street furniture ---------------- */

function lampPost(k, L) {
  var iron = WALL.iron;
  k.tint(1.1, 1.15, 1.2);
  if (L.kind === 2) {
    k.pipe([0, 0, 0], [L.lean * 3, L.h, 0], 0.11, 0.06, 6, iron, 0.6);
    k.pipe([L.lean * 3, L.h - 0.05, 0], [L.lean * 3, L.h + 0.22, 1.5], 0.05, 0.04, 5, iron);
    k.box(L.lean * 3, L.h + 0.06, 1.55, 0.30, 0.13, 0.62, iron);
    k.tint(1, 1, 1);
    if (!L.dead) { k.quad(-0.11, L.h + 0.05, 1.30, 0.11, L.h + 0.05, 1.30, 0.11, L.h + 0.05, 1.84, -0.11, L.h + 0.05, 1.84, WALL.lamp); }
  } else {
    var x = L.lean * L.h;
    k.pipe([0, 0, 0], [0, 0.7, 0], 0.15, 0.10, 7, iron, 0.6);
    k.pipe([0, 0.7, 0], [x, L.h - 0.75, 0], 0.065, 0.05, 6, iron);
    k.pipe([x, L.h - 1.05, -0.26], [x, L.h - 1.05, 0.26], 0.03, 0.03, 4, iron);
    // the lantern: four panes under a cap
    var y = L.h - 0.75;
    k.tint(1, 1, 1);
    var q = L.dead ? WALL.glass : WALL.lamp;
    k.quad(x - 0.12, y, 0.12, x + 0.12, y, 0.12, x + 0.20, y + 0.46, 0.20, x - 0.20, y + 0.46, 0.20, q);
    k.quad(x + 0.12, y, 0.12, x + 0.12, y, -0.12, x + 0.20, y + 0.46, -0.20, x + 0.20, y + 0.46, 0.20, q);
    k.quad(x + 0.12, y, -0.12, x - 0.12, y, -0.12, x - 0.20, y + 0.46, -0.20, x + 0.20, y + 0.46, -0.20, q);
    k.quad(x - 0.12, y, -0.12, x - 0.12, y, 0.12, x - 0.20, y + 0.46, 0.20, x - 0.20, y + 0.46, -0.20, q);
    k.tint(1.1, 1.15, 1.2);
    k.pipe([x, y + 0.46, 0], [x, y + 0.74, 0], 0.30, 0.04, 4, iron, 1, true);
    k.pipe([x, y - 0.04, 0], [x, y, 0], 0.13, 0.17, 4, iron);
  }
  k.tint(1, 1, 1);
}

/** A car left in a hurry. Its shape is a side view with a narrower roof. long 4.2 m along u, w its width. */
function car(k, r, col, roof) {
  var c = col || [[1.3, 0.24, 0.16], [0.30, 0.55, 1.15], [1.25, 1.22, 1.1], [0.35, 0.62, 0.40], [1.35, 0.85, 0.20], [0.38, 0.38, 0.42]][Math.floor(r() * 6)];
  var L = 2.1, W = 0.86, T = 0.70;
  // outline: along, up; the pairs marked glass are the windows
  var pr = [[-L, 0.24], [-L + 0.02, 0.80], [-L + 0.45, 0.98], [-0.98, 1.00], [-0.52, 1.44], [0.72, 1.46], [1.32, 1.02], [L - 0.04, 0.92], [L, 0.24]];
  var P = WALL.paint;
  function wAt(y) { return y > 1.02 ? T : W - Math.max(0, 0.6 - y) * 0.12; }
  // the corners are drawn in, seen from above, or it is a box as soon as you are beside it
  function slim(x) { var e = Math.abs(x) - (L - 0.46); return e > 0 ? 1 - 0.17 * e * e / 0.2116 - 0.05 * e / 0.46 : 1; }
  for (var i = 0; i < pr.length - 1; i++) {
    var a = pr[i], b = pr[i + 1];
    var glass = i === 3 || i === 5;
    var wa = wAt(a[1]), wb = wAt(b[1]);
    wa *= slim(a[0]); wb *= slim(b[0]);
    if (i === 3) { wa = W - 0.05; wb = T; } else if (i === 4) { wa = wb = T; } else if (i === 5) { wa = T; wb = W - 0.05; }
    if (glass) { k.tint(1.3, 1.3, 1.35); } else { k.tint(c[0], c[1], c[2]); }
    // seen from above or either end: across the car
    k.quad(a[0], a[1], -wa, a[0], a[1], wa, b[0], b[1], wb, b[0], b[1], -wb, glass ? WALL.glass : cut(P, i * 0.1, 0.1, i * 0.1 + 0.2, 0.9));
  }
  for (var sd = -1; sd < 2; sd += 2) {
    k.tint(c[0], c[1], c[2]);
    var z = sd * W;
    // the flank, in three bands, then the windows leaning in
    function flank(x0, x1, y0a, y0b, y1a, y1b, a0, b0, a1, b1, q, s0) {
      if (sd > 0) { k.quad(x0, y0a, a0, x1, y0b, b0, x1, y1b, b1, x0, y1a, a1, q, s0, 1); } else { k.quad(x1, y0b, b0, x0, y0a, a0, x0, y1a, a1, x1, y1b, b1, q, s0, 1); }
    }
    function band(x0, x1, y0a, y0b, y1a, y1b, z0, z1, q, s0) {
      if (sd > 0) { k.quad(x0, y0a, z0, x1, y0b, z0, x1, y1b, z1, x0, y1a, z1, q, s0, 1); } else { k.quad(x1, y0b, z0, x0, y0a, z0, x0, y1a, z1, x1, y1b, z1, q, s0, 1); }
    }
    var xs = [-L, -L + 0.18, -L + 0.46, L - 0.46, L - 0.18, L], top = [0.80, 0.89, 0.98, 0.975, 0.93, 0.80];
    for (var n = 0; n < 5; n++) {
      var x0 = xs[n], x1 = xs[n + 1], f0 = slim(x0), f1 = slim(x1), t0 = (x0 + L) / (2 * L), t1 = (x1 + L) / (2 * L);
      flank(x0, x1, 0.24, 0.24, 0.62, 0.62, z * 0.95 * f0, z * 0.95 * f1, z * f0, z * f1, cut(P, t0, 0.5, t1, 0.8), 0.35);
      flank(x0, x1, 0.62, 0.62, 0.80, 0.80, z * f0, z * f1, z * 0.985 * f0, z * 0.985 * f1, cut(P, t0, 0.2, t1, 0.5), 1);
      flank(x0, x1, 0.80, 0.80, top[n], top[n + 1], z * 0.985 * f0, z * 0.985 * f1, z * 0.94 * f0, z * 0.94 * f1, cut(P, t0, 0.0, t1, 0.2), 1);
    }
    k.tint(1.3, 1.3, 1.35);
    var zb = z * 0.94, zt = sd * (T + 0.02);                 // narrower at the top, as the two screens lean
    if (sd > 0) { k.quad(-0.95, 0.99, zb, 1.29, 1.00, zb, 0.74, 1.42, zt, -0.54, 1.42, zt, WALL.glass, 1, 1); } else { k.quad(1.29, 1.00, zb, -0.95, 0.99, zb, -0.54, 1.42, zt, 0.74, 1.42, zt, WALL.glass, 1, 1); }
    k.tint(c[0] * 0.8, c[1] * 0.8, c[2] * 0.8);
    band(-0.56, 0.76, 1.38, 1.38, 1.46, 1.47, sd * (T + 0.03), sd * T, cut(P, 0, 0, 1, 0.1), 1);
    band(0.10, 0.20, 0.99, 0.99, 1.42, 1.42, z * 0.95, sd * (T + 0.03), cut(P, 0, 0, 1, 0.1), 1);
    k.tint(1, 1, 1);
    for (var e = -1; e < 2; e += 2) {
      var x = e * 1.28, R = 0.33, zz = sd * 0.875;
      k.tint(0.03, 0.03, 0.035);
      for (var h = 0; h < 4; h++) {                              // the dark of the arch
        var h0 = Math.PI * h / 4, h1 = Math.PI * (h + 1) / 4, zq = sd * 0.868;
        band(x - Math.cos(h0) * 0.42, x - Math.cos(h1) * 0.42, 0.24, 0.24, 0.24 + Math.sin(h0) * 0.46, 0.24 + Math.sin(h1) * 0.46, zq * 0.97, zq, WALL.white, 1);
      }
      k.tint(0.12, 0.12, 0.13);
      k.pipe([x, R, sd * 0.66], [x, R, zz], R, R, 9, WALL.white, 0.6, true);
      k.tint(1, 1, 1);
      band(x - 0.15, x + 0.15, R - 0.15, R - 0.15, R + 0.15, R + 0.15, zz + sd * 0.012, zz + sd * 0.012, cut(WALL.wheel, 0.27, 0.27, 0.73, 0.73), 0.9);
    }
  }
  // lamps and plates
  k.tint(1, 1, 1);
  for (e = -1; e < 2; e += 2) {
    k.quad(L + 0.01, 0.62, e * 0.62 + 0.14, L + 0.01, 0.62, e * 0.62 - 0.14, L + 0.01, 0.80, e * 0.62 - 0.14, L + 0.01, 0.80, e * 0.62 + 0.14, cut(WALL.white, 0.2, 0.2, 0.8, 0.8));
    k.tint(1.3, 0.2, 0.15);
    k.quad(-L - 0.01, 0.62, e * 0.64 - 0.12, -L - 0.01, 0.62, e * 0.64 + 0.12, -L - 0.01, 0.80, e * 0.64 + 0.12, -L - 0.01, 0.80, e * 0.64 - 0.12, WALL.white);
    k.tint(1, 1, 1);
  }
  k.tint(1.2, 1.2, 1.0);
  k.quad(L + 0.02, 0.44, 0.26, L + 0.02, 0.44, -0.26, L + 0.02, 0.56, -0.26, L + 0.02, 0.56, 0.26, WALL.white);
  // the dark underneath
  k.tint(0.05, 0.05, 0.06);
  k.quad(-L * 0.98, 0.03, -W * 0.94, L * 0.98, 0.03, -W * 0.94, L * 0.98, 0.03, W * 0.94, -L * 0.98, 0.03, W * 0.94, WALL.white);
  k.quad(-L * 0.98, 0.03, W * 0.94, L * 0.98, 0.03, W * 0.94, L * 0.98, 0.03, -W * 0.94, -L * 0.98, 0.03, -W * 0.94, WALL.white);
  k.tint(1, 1, 1);
}

function barrel(k, u, w, r, lying) {
  k.tint(r > 0.5 ? 0.35 : 1.1, r > 0.5 ? 0.6 : 0.35, r > 0.5 ? 0.9 : 0.22);
  if (lying) { k.pipe([u - 0.45, 0.3, w], [u + 0.45, 0.3, w], 0.3, 0.3, 9, WALL.paint, 1, true); } else { k.pipe([u, 0, w], [u, 0.9, w], 0.3, 0.3, 9, WALL.paint, 0.5, true); }
  k.tint(1, 1, 1);
}

function bins(k, u, w, r) {
  for (var i = 0; i < 2 + Math.floor(r() * 2); i++) {
    var g = r() < 0.5;
    k.tint(g ? 0.18 : 0.20, g ? 0.42 : 0.24, g ? 0.24 : 0.34);
    k.box(u + i * 0.72, 0.06, w + r() * 0.2, 0.56, 0.92, 0.62, WALL.white, 0.6);
    k.tint(0.12, 0.13, 0.15);
    k.box(u + i * 0.72, 0.98, w + 0.05, 0.62, 0.09, 0.72, WALL.white);
  }
  k.tint(1, 1, 1);
}

function crates(k, u, w, r) {
  var x = u - 0.9;
  for (var i = 0; i < 3; i++) {
    var a = 0.55 + r() * 0.35, g = 0.75 + r() * 0.4;
    k.tint(g, g * 0.92, g * 0.8);
    k.box(x + a / 2, 0, w + (r() - 0.5) * 0.2, a, a * 0.8, a, WALL.plank, 0.6);
    if (r() < 0.5) { k.box(x + a / 2 + 0.05, a * 0.8, w, a * 0.8, a * 0.62, a * 0.8, WALL.plank); }
    x += a + 0.06 + r() * 0.3;
  }
  k.tint(1, 1, 1);
}

function barrels(k, u, w, r) {
  for (var i = 0; i < 3; i++) { barrel(k, u - 0.75 + i * 0.7, w + (r() - 0.5) * 0.3, r(), false); }
  if (r() < 0.6) { barrel(k, u + 1.7, w + 0.1, r(), true); }
}

function bollards(k, u, w) {
  for (var i = 0; i < 4; i++) {
    k.tint(0.8, 0.8, 0.85);
    k.pipe([u - 2.7 + i * 1.8, 0, w + 0.85], [u - 2.7 + i * 1.8, 0.85, w + 0.85], 0.10, 0.08, 6, WALL.iron, 0.6, true);
    k.tint(1.3, 1.3, 1.25);
    k.pipe([u - 2.7 + i * 1.8, 0.66, w + 0.85], [u - 2.7 + i * 1.8, 0.75, w + 0.85], 0.095, 0.095, 6, WALL.white);
  }
  k.tint(1, 1, 1);
}

/** Boards across the pavement that somebody hoped would stop them. One still blinks. */
function barrier(k, u, w, r, p) {
  for (var i = 0; i < 2; i++) {
    var x = u - 1.05 + i * 2.15, z = w + 0.25 * i;
    k.tint(1.05, 1.05, 1);
    k.box(x, 0.62, z, 1.9, 0.30, 0.05, WALL.hazard);
    k.tint(0.5, 0.5, 0.55);
    for (var e = -1; e < 2; e += 2) { k.box(x + e * 0.8, 0, z, 0.06, 0.95, 0.06, WALL.iron, 0.6); k.box(x + e * 0.8, 0, z, 0.06, 0.06, 0.6, WALL.iron, 0.6); }
  }
  k.tint(1, 1, 1);
  if (r() < 0.6) { smallLight(p, k, u - 0.25, 1.08, w + 0.1, 1.0, 0.5, 0.08, 0, 0.5); }
}

/** Where the bus used to stop. */
function shelter(k, u, w, r) {
  k.tint(0.7, 0.75, 0.8);
  for (var i = 0; i < 4; i++) { k.box(u + (i & 1 ? 1.5 : -1.5), 0, w + (i & 2 ? 0.55 : -0.55), 0.07, 2.3, 0.07, WALL.iron); }
  k.box(u, 2.3, w, 3.3, 0.10, 1.4, WALL.tin);
  k.tint(1.2, 1.25, 1.3);
  k.face(u - 1.45, u + (r() < 0.5 ? 0.0 : 1.45), 0.35, 2.1, w - 0.55, WALL.glass);
  k.tint(1, 1, 1);
  k.box(u, 0.46, w - 0.32, 2.4, 0.06, 0.36, WALL.plank);
}

/** A barrow left where it stood: a tray, two wheels, a striped cover. */
function barrow(k, u, w, r) {
  k.tint(0.95, 0.85, 0.7);
  k.box(u, 0.62, w, 1.9, 0.34, 0.95, WALL.plank);
  k.tint(1, 1, 1);
  for (var e = -1; e < 2; e += 2) {
    k.pipe([u + 0.3, 0.36, w + e * 0.5], [u + 0.3, 0.36, w + e * 0.56], 0.36, 0.36, 9, WALL.bark, 1, true);
    k.box(u - 0.85, 0, w + e * 0.4, 0.07, 0.66, 0.07, WALL.plank);
    k.box(u + e * 0.88, 0.96, w - 0.42, 0.05, 1.1, 0.05, WALL.plank); k.box(u + e * 0.88, 0.96, w + 0.42, 0.05, 0.95, 0.05, WALL.plank);
  }
  var g = r() < 0.5;
  for (var i = 0; i < 6; i++) {
    if (i & 1) { k.tint(1.1, 1.08, 1.0); } else { k.tint(g ? 0.25 : 0.95, g ? 0.62 : 0.25, g ? 0.45 : 0.18); }
    var x = u - 1.05 + i * 0.35;
    k.quad(x, 1.86, w + 0.62, x + 0.35, 1.86, w + 0.62, x + 0.35, 2.12, w - 0.5, x, 2.12, w - 0.5, WALL.white);
    k.quad(x, 1.70, w + 0.63, x + 0.35, 1.70, w + 0.63, x + 0.35, 1.86, w + 0.62, x, 1.86, w + 0.62, WALL.white);
  }
  k.tint(1, 1, 1);
}

function logs(k, u, w, r) {
  k.pipe([u - 1.9, 0.26, w], [u + 1.6, 0.24, w + 0.3], 0.27, 0.22, 8, WALL.bark, 0.8, true);
  k.pipe([u - 1.3, 0.22, w - 0.55], [u + 2.1, 0.20, w - 0.5], 0.22, 0.18, 7, WALL.bark, 0.8, true);
  if (r() < 0.6) { k.pipe([u - 1.0, 0.62, w - 0.25], [u + 1.7, 0.58, w - 0.1], 0.2, 0.16, 7, WALL.bark, 0.8, true); }
}

/** What stands about in each district, and how: cars as [metres into the piece, chance, how askew]; the rest at metres, minus for the left. */
var LITTER = [
  { cars: [[16, 0.7, 0], [42, 0.35, 0]], at: [24, 50], of: [bench, bins, bollards, bench] },
  { cars: [[44, 0.5, 0.10]], at: [-18, 22, 52], of: [barrow, bollards, crates, bench] },
  { cars: [[12, 0.45, 0.55]], at: [-30, 20, -50, 46], of: [barrels, crates, barrier, crates] },
  { cars: [[13, 0.8, 0], [19.5, 0.7, 0], [46, 0.6, 0]], at: [-34, 18, 52], of: [bins, crates, bins, bench] },
  { cars: [[24, 0.75, -0.7], [48, 0.6, 0.3]], at: [-14, 26, 48], of: [shelter, barrier, bins, barrier] },
  { cars: [[50, 0.4, -0.5]], at: [-12, 24, -28, 52], of: [barrels, barrier, barrels, logs] },
  { cars: [[34, 0.35, 0.8]], at: [-20, 24, -48], of: [logs, bench, logs] },
  { cars: [[20, 0.55, 0], [36, 0.3, 0.4]], at: [-13, -30, -50], of: [crates, bench, bollards, barrels] }
];

/* ---------------- buildings: each is given a front `wide` metres long, from u = 0 ---------------- */

var FLOOR = 3.0;

function chimney(k, u, v, w, tall) {
  k.tint(0.85, 0.8, 0.8);
  k.box(u, v, w, 0.9, tall, 0.55, cut(WALL.brick, 0, 0, 0.23, 0.5));
  k.tint(1.1, 0.7, 0.55);
  k.pipe([u - 0.2, v + tall, w], [u - 0.2, v + tall + 0.35, w], 0.12, 0.10, 5, WALL.white);
  k.pipe([u + 0.2, v + tall, w], [u + 0.2, v + tall + 0.42, w], 0.12, 0.10, 5, WALL.white);
  k.tint(1, 1, 1);
}

/**
 * An ordinary house: storeys of windows, a door, a roof along the street or gable to it.
 * o: { mat, win: [cells], door, floors, deep, roof, tint, rtint, gable, shop, lit }
 */
function house(p, k, wide, r, o) {
  var mat = WALL[o.mat];
  var H = o.floors * FLOOR + 0.35;
  var deep = o.deep || 7.5;
  var t = o.tint || [1, 1, 1];
  var bay = 2.0;
  var n = Math.max(2, Math.floor((wide - 0.5) / 2.75));
  var step = wide / n;
  var doorAt = o.shop ? -1 : Math.floor(r() * n);
  k.tint(t[0], t[1], t[2]);
  // light over the door first, so that it falls on the front
  if (doorAt >= 0 && r() < 0.55) { smallLight(p, k, (doorAt + 0.5) * step, 2.75, 0.45, 1.0, 0.62, 0.28, 5.5, 0.42); }
  if (o.shop) { smallLight(p, k, 1.8, 1.6, 0.7, 1.0, 0.68, 0.32, 7, 0); }
  for (var f = 0; f < o.floors; f++) {
    var v = f * FLOOR + (f ? 0.35 : 0);
    var h = f ? FLOOR : FLOOR + 0.35;
    if (!f && o.shop) {
      k.tint(1, 1, 1);
      k.face(0, Math.min(wide, 4.6), 0, 3.35, 0.10, WALL[o.shop], 0.85, 1);
      k.tint(t[0], t[1], t[2]);
      if (wide > 4.6) { k.plain(4.6, wide, 0, 3.35, 0, mat); }
      continue;
    }
    for (var b = 0; b < n; b++) {
      var c = (b + 0.5) * step;
      var x0 = b * step, x1 = x0 + step;
      if (!f && b === doorAt) {
        k.plain(x0, c - 1, v, v + h, 0, mat);
        k.plain(c + 1, x1, v, v + h, 0, mat);
        k.tint(1, 1, 1);
        k.face(c - 1, c + 1, 0, 3.35, 0.02, WALL[o.door], 0.8, 1);
        k.tint(0.9, 0.9, 0.9);
        k.box(c, 0, 0.35, 1.7, 0.17, 0.7, cut(WALL.concrete, 0, 0, 0.5, 0.1));
        k.tint(t[0], t[1], t[2]);
        continue;
      }
      var lit = r() < (o.lit || 0.26);
      var q = WALL[lit ? o.win[0] : o.win[1 + Math.floor(r() * (o.win.length - 1))]];
      k.plain(x0, c - bay / 2, v, v + h, 0, mat);
      k.plain(c + bay / 2, x1, v, v + h, 0, mat);
      if (h > FLOOR) { k.plain(c - bay / 2, c + bay / 2, v, v + 0.35, 0, mat); }
      k.face(c - bay / 2, c + bay / 2, v + h - FLOOR, v + h, 0, q, f ? 1 : 0.85, 1);
    }
  }
  // a course under the eaves
  k.tint(t[0] * 0.8, t[1] * 0.8, t[2] * 0.8);
  k.box(wide / 2, H - 0.16, 0.07, wide + 0.1, 0.16, 0.18, cut(WALL.concrete, 0, 0.1, 1, 0.14));
  k.tint(t[0], t[1], t[2]);
  k.flank(-deep, 0, 0, H, 0, -1, mat);
  k.flank(-deep, 0, 0, H, wide, 1, mat);
  var rt = o.rtint || [1, 1, 1];
  var roof = WALL[o.roof || 'slate'];
  var over = 0.38;
  if (o.gable) {
    var rise = wide * 0.62;
    k.gable([0, H, 0], [wide, H, 0], [wide / 2, H + rise, 0], cut(mat, 0, 0, 1, 1));
    if (rise > 3.2) { k.tint(1, 1, 1); k.face(wide / 2 - 0.62, wide / 2 + 0.62, H + 0.35, H + 2.2, 0.03, WALL[r() < 0.4 ? o.win[0] : o.win[1]]); }
    k.tint(rt[0], rt[1], rt[2]);
    // two slopes, seen from the side
    for (var sd = 0; sd < 2; sd++) {
      var e = sd ? wide + over : -over;
      var ey = H - over * 1.24;
      for (var w = -deep; w < 0.2; w += 3.9) {
        var w2 = Math.min(0.3, w + 3.9);
        var cc = cut(roof, 0, 0, (w2 - w) / 4, 1);
        if (sd) { k.quad(e, ey, w2, e, ey, w, wide / 2, H + rise + 0.06, w, wide / 2, H + rise + 0.06, w2, cc); } else { k.quad(e, ey, w, e, ey, w2, wide / 2, H + rise + 0.06, w2, wide / 2, H + rise + 0.06, w, cc); }
      }
    }
    k.tint(0.55, 0.45, 0.36);
    k.quad(-over, H - over * 1.24, 0.31, wide / 2, H + rise + 0.06, 0.31, wide / 2, H + rise - 0.24, 0.31, -over, H - over * 1.24 - 0.3, 0.31, WALL.plank);
    k.quad(-over, H - over * 1.24 - 0.3, 0.31, wide / 2, H + rise - 0.24, 0.31, wide / 2, H + rise + 0.06, 0.31, -over, H - over * 1.24, 0.31, WALL.plank);
    k.quad(wide / 2, H + rise - 0.24, 0.31, wide + over, H - over * 1.24 - 0.3, 0.31, wide + over, H - over * 1.24, 0.31, wide / 2, H + rise + 0.06, 0.31, WALL.plank);
    chimney(k, wide * 0.72, H + rise * 0.3, -deep * 0.6, rise * 0.75 + 0.7);
  } else {
    var up = deep * 0.42;
    k.tint(rt[0], rt[1], rt[2]);
    k.slope(-0.12, wide + 0.12, H - 0.16, over, H + up, -deep / 2, roof);
    k.slope(-0.12, wide + 0.12, H - 0.16, -deep - over, H + up, -deep / 2, roof);
    k.tint(t[0], t[1], t[2]);
    k.gable([0, H, -deep], [0, H, 0], [0, H + up, -deep / 2], mat);
    k.gable([wide, H, 0], [wide, H, -deep], [wide, H + up, -deep / 2], mat);
    chimney(k, r() < 0.5 ? 0.7 : wide - 0.7, H + up - 0.9, -deep / 2, 1.9);
  }
  k.tint(1, 1, 1);
}

/** The strip between pavement and wall. */
function frontGarden(p, wide, r, kind) {
  var c = KC;
  if (kind === 'rail') { c.fence('railing', 0, wide, 0.05, 2.0, 1.15); } else if (kind === 'picket') { c.fence('picket', 0, wide, 0.0, 2.2); } else if (kind === 'hedge') { c.fence('hedge', 0.2, wide - 1.5, 0.0, 2.1); c.fence('hedge', 0.2, wide - 1.5, 0.05, 1.75); }
  if (r() < 0.6) { c.card('shrub', 0.8 + r() * (wide - 1.6), 0, 0.7, 0.8 + r() * 0.4, 0.2, 0, r() < 0.5); }
}

/* What may stand on a plot. Each returns how much road it used. */
var PLOT = {
  cottage: function (p, side, s, room, r) {
    var wide = Math.min(room, 7 + r() * 2.5);
    put2(p, s, wide, side, 9.4);
    house(p, KW, wide - 0.8, r, { mat: 'plaster', win: ['winE', 'winD', 'winF', 'winD'], door: r() < 0.5 ? 'doorA' : 'doorA', floors: 2, roof: r() < 0.5 ? 'tile' : 'slate', tint: [[1.1, 1.06, 1], [0.95, 1.05, 1.15], [1.15, 0.92, 0.82], [0.88, 1.0, 0.88]][Math.floor(r() * 4)], lit: 0.34 });
    frontGarden(p, wide, r, r() < 0.5 ? 'picket' : 'hedge');
    return wide;
  },
  terrace: function (p, side, s, room, r) {
    var n = Math.min(3, Math.max(1, Math.floor(room / 6)));
    var t = 0.82 + r() * 0.25;
    for (var i = 0; i < n; i++) {
      put2(p, s + i * 6, 6, side, 8.2);
      var g = t * (0.94 + r() * 0.12);
      house(p, KW, 6, r, { mat: 'brick', win: ['winA', 'winC', 'winC', 'winB'], door: 'doorB', floors: 2, roof: 'slate', tint: [g, g * 0.97, g * 0.95], rtint: [1, 1, 1.05], lit: 0.26, deep: 8 });
    }
    KC.go(KW.ox, KW.oy, KW.oz, KC.yaw);
    if (r() < 0.5) { bins(KW, 0.6, 0.9, r); }
    return n * 6 + 0.4;
  },
  gable: function (p, side, s, room, r) {
    var wide = Math.min(room, 5.6 + r() * 1.8);
    put2(p, s, wide, side, 7.6 + r() * 0.7);
    KW.shift(0, 0, 0);
    house(p, KW, wide - 0.25, r, { mat: r() < 0.65 ? 'plaster' : 'stone', win: ['winE', 'winD', 'winF', 'winD'], door: 'doorA', floors: 2 + (r() < 0.45 ? 1 : 0), roof: r() < 0.55 ? 'tile' : 'slate', gable: true, shop: r() < 0.25 ? 'shopA' : '', tint: [[1.05, 0.98, 0.84], [1.1, 1.02, 0.95], [0.95, 0.9, 0.88], [1.12, 0.94, 0.78]][Math.floor(r() * 4)], lit: 0.30, deep: 8 });
    return wide;
  },
  stone: function (p, side, s, room, r) {
    var wide = Math.min(room, 8);
    put2(p, s, wide, side, 8.6);
    house(p, KW, wide - 0.4, r, { mat: 'stone', win: ['winE', 'winF', 'winD'], door: 'doorA', floors: 2, roof: 'slate', lit: 0.3 });
    KC.fence('railing', 0, wide, 0.05, 1.8, 1.2);
    return wide;
  },
  shop: function (p, side, s, room, r) {
    var wide = Math.min(room, 6.6);
    put2(p, s, wide, side, 7.4);
    house(p, KW, wide - 0.2, r, { mat: 'brick', win: ['winB', 'winC', 'winA'], door: 'doorB', floors: 2 + (r() < 0.4 ? 1 : 0), roof: 'slate', shop: r() < 0.6 ? 'shopA' : 'shopB', lit: 0.35, tint: [0.95, 0.9, 0.9] });
    return wide;
  },
  cabin: function (p, side, s, room, r) {
    var wide = Math.min(room, 7 + r() * 2);
    put2(p, s, wide, side, 10.5);
    house(p, KW, wide - 0.8, r, { mat: 'boards', win: ['winE', 'winG', 'winG', 'winF'], door: 'doorC', floors: 1 + (r() < 0.4 ? 1 : 0), roof: r() < 0.5 ? 'slate' : 'tile', gable: r() < 0.6, tint: [[1, 1.02, 1], [1.2, 1.1, 0.9], [0.85, 1.05, 0.95]][Math.floor(r() * 3)], lit: 0.4, deep: 6.5 });
    frontGarden(p, wide, r, 'picket');
    KC.card(r() < 0.5 ? 'bareA' : 'bareB', wide - 0.6, 0, 1.0 - 4 * r(), 0.8 + 0.3 * r(), 0.3, 0, r() < 0.5);
    return wide + 1;
  },
  hut: function (p, side, s, room, r) {
    var wide = Math.min(room, 5.2);
    put2(p, s, wide, side, 7.6 + r());
    house(p, KW, wide - 0.6, r, { mat: 'boards', win: ['winE', 'winG', 'winG'], door: 'doorC', floors: 1 + (r() < 0.5 ? 1 : 0), roof: 'slate', gable: true, tint: [[1.35, 0.62, 0.5], [0.6, 0.85, 1.25], [1.3, 1.25, 1.1], [0.55, 1.0, 0.85], [1.4, 1.1, 0.5]][Math.floor(r() * 5)], lit: 0.4, deep: 6 });
    if (r() < 0.5) { barrel(KW, 0.4, 1.0, r()); }
    return wide;
  },
  boats: function (p, side, s, room, r) {
    var wide = Math.min(room, 12);
    put2(p, s, wide, side, 9);
    boat(KW, KC, 3, 0, 1, r, true);
    if (wide > 9) { boat(KW, KC, 8.6, 0, 0, r, true); }
    KC.fence('link', 0, wide, 0, 2.5, 1.7);
    return wide;
  },
  church: function (p, side, s, room, r) {
    if (room < 24) { return PLOT.graves(p, side, s, room, r); }
    put2(p, s, 24, side, 15);
    church(p, KW, r);
    put2(p, s, 24, side, 7.2);
    graves(p, 24, 7, r);
    KC.fence('railing', 0, 10.5, 0.12, 0, 1.5);
    KC.fence('railing', 13.5, 24, 0.12, 0, 1.5);
    KW.tint(1, 1, 1);
    KW.box(10.4, 0, 0, 0.5, 1.9, 0.5, cut(WALL.stone, 0, 0, 0.25, 0.6), 0.6);
    KW.box(13.6, 0, 0, 0.5, 1.9, 0.5, cut(WALL.stone, 0.3, 0, 0.55, 0.6), 0.6);
    return 24;
  },
  graves: function (p, side, s, room, r) {
    var wide = Math.min(room, 14);
    put2(p, s, wide, side, 7.2);
    graves(p, wide, 14, r);
    KC.fence('railing', 0, wide, 0.12, 0, 1.5);
    KC.card('yewA', 2 + r() * 2, 0, -5 - r() * 3, 0.9 + r() * 0.3, 0.2);
    KC.card('yewB', wide - 3, 0, -8 - r() * 3, 1.1, -0.2);
    KC.card('bareC', wide * 0.55, 0, -4 - r() * 2, 1.05, 0.1, 0.03);
    return wide;
  },
  trees: function (p, side, s, room, r) {
    var wide = Math.min(room, 11);
    put2(p, s, wide, side, 7.6);
    var n = ['bareA', 'bareB', 'bareC', 'yewA'];
    for (var i = 0; i < 5; i++) {
      KC.card(n[Math.floor(r() * 3.4)], (i + r()) * wide / 5, 0, -r() * 9 - (i % 2) * 3 + 0.4, 0.8 + r() * 0.5, (r() - 0.5) * 0.9, (r() - 0.5) * 0.06, r() < 0.5);
    }
    for (i = 0; i < 4; i++) { KC.card('shrub', r() * wide, 0, 0.8 - r() * 5, 0.8 + r() * 0.7, (r() - 0.5) * 0.8, 0, r() < 0.5); }
    KC.fence(r() < 0.5 ? 'picket' : 'hedge', 0, wide, 0, 1.2);
    return wide;
  },
  park: function (p, side, s, room, r) {
    var wide = Math.min(room, 13);
    put2(p, s, wide, side, 7.4);
    KC.fence('railing', 0, wide, 0.1, 0.2, 1.3);
    KC.card('bareA', wide * 0.25, 0, -4 - r() * 2, 1.15, 0.2);
    KC.card('bareB', wide * 0.8, 0, -3 - r() * 5, 1.0, -0.3, 0.04, true);
    KC.card('shrub', wide * 0.55, 0, -1.5, 1.2, 0.1);
    KC.card('hedge', wide * 0.5, 0, -7, 1.5, 0);
    bench(KW, wide * 0.55, 1.0, r);
    return wide;
  },
  warehouse: function (p, side, s, room, r) {
    var wide = Math.min(room, 15 + r() * 5);
    if (wide < 11) { return PLOT.yard(p, side, s, room, r); }
    put2(p, s, wide, side, 10.5);
    shed(p, KW, wide - 0.8, 5.4 + r() * 1.6, 13, r() < 0.55 ? 'tin' : 'brick', r);
    return wide;
  },
  boxes: function (p, side, s, room, r) {
    var wide = Math.min(room, 14);
    put2(p, s, wide, side, 9.4);
    var cols = [[1.15, 0.30, 0.20], [0.22, 0.48, 0.85], [1.1, 0.72, 0.2], [0.30, 0.66, 0.50], [0.9, 0.9, 0.86]];
    for (var i = 0; i < Math.floor(wide / 6.6); i++) {
      for (var j = 0; j < 1 + Math.floor(r() * 2.6); j++) {
        var c = cols[Math.floor(r() * 5)];
        KW.tint(c[0], c[1], c[2]);
        container(KW, 3.2 + i * 6.7 + (r() - 0.5) * 0.4, j * 2.55, -1 + (r() - 0.5) * 0.7);
      }
    }
    KW.tint(1, 1, 1);
    KC.fence('link', 0, wide, 0, 1.6, 2.0);
    if (r() < 0.6) { barrel(KW, wide * 0.4, 2.3, r()); barrel(KW, wide * 0.4 + 0.8, 2.5, r()); }
    return wide;
  },
  yard: function (p, side, s, room, r) {
    var wide = Math.min(room, 10);
    put2(p, s, wide, side, 7.6);
    KC.fence('link', 0, wide, 0, 0, 2.1);
    KW.shift(wide * 0.5, 0, -3.4);
    car(KW, r);
    KW.shift(-wide * 0.5, 0, 3.4);
    barrel(KW, 1, -1, r()); barrel(KW, 1.8, -1.3, r()); barrel(KW, wide - 1.6, -0.9, r(), true);
    KC.card('weeds', wide * 0.3, 0, 0.3, 1.2, 0); KC.card('weeds', wide * 0.8, 0, 0.35, 1.0, 0.3);
    KC.card('bareC', wide - 1, 0, -8, 1.0, 0);
    return wide;
  },
  tower: function (p, side, s, room, r) {
    var wide = Math.min(room, 14);
    if (wide < 11) { return PLOT.park(p, side, s, room, r); }
    put2(p, s, wide, side, 11);
    tower(p, KW, wide - 1, 7 + Math.floor(r() * 4), r);
    KC.card('bareC', 0.4, 0, 2.6, 0.75, 0.2); KC.card('shrub', wide * 0.7, 0, 1.4, 1.1, 0.2);
    return wide;
  },
  works: function (p, side, s, room, r) {
    var wide = Math.min(room, 18);
    if (wide < 12) { return PLOT.tanks(p, side, s, room, r); }
    put2(p, s, wide, side, 10.5);
    shed(p, KW, wide * 0.62, 6.5, 12, 'brick', r);
    // the stack, banded, with a red light on top
    var h = 20 + r() * 7;
    KW.tint(0.95, 0.85, 0.82);
    for (var i = 0; i < 6; i++) { KW.pipe([wide * 0.82, h * i / 6, -5], [wide * 0.82, h * (i + 1) / 6, -5], 1.35 - 0.10 * i, 1.35 - 0.10 * (i + 1), 10, cut(WALL.brick, 0, 0, 1, 0.9), i ? 1 : 0.6); }
    KW.tint(0.6, 0.6, 0.62);
    KW.pipe([wide * 0.82, h, -5], [wide * 0.82, h + 0.7, -5], 0.95, 0.95, 10, WALL.concrete);
    smallLight(p, KW, wide * 0.82, h + 1.1, -5, 1.0, 0.16, 0.10, 0, 1.5);
    pipes(KW, 0.5, wide - 0.4, 3.9, 1.1);
    return wide;
  },
  tanks: function (p, side, s, room, r) {
    var wide = Math.min(room, 12);
    put2(p, s, wide, side, 9);
    KW.tint(0.95, 1.0, 1.0);
    for (var i = 0; i < Math.floor(wide / 5.6); i++) {
      var u = 2.9 + i * 5.6, h = 4 + r() * 3;
      KW.pipe([u, 0, -3], [u, h, -3], 2.3, 2.3, 14, WALL.tin, 0.6);
      KW.pipe([u, h, -3], [u, h + 0.8, -3], 2.35, 0.3, 14, WALL.tin, 1, true);
    }
    KW.tint(1, 1, 1);
    KC.fence('link', 0, wide, 0, 0.6, 2.0);
    pipes(KW, 0, wide, 2.6, 0.2);
    return wide;
  },
  mill: function (p, side, s, room, r) {
    var wide = Math.min(room, 16);
    if (wide < 12) { return PLOT.terrace(p, side, s, room, r); }
    put2(p, s, wide, side, 9.6);
    house(p, KW, wide - 0.6, r, { mat: 'brick', win: ['winA', 'winC', 'winC', 'winC'], door: 'doorB', floors: 4, roof: 'slate', tint: [0.78, 0.72, 0.70], lit: 0.16, deep: 10 });
    KC.fence('railing', 0, wide, 0.05, 2.2, 1.3);
    return wide;
  },
  gateway: function (p, side, s, room, r) {
    // The old north gate, over the road: two towers and an arch.
    if (room < 14 || hash2(p.i, 5) < 0.45) { return PLOT.tower(p, side, s, room, r); }
    var a = s + 7;
    KW.go(0, 0, 0, 0);
    onRoad(KW, p, a, 0, facing(a, -1) - Math.PI / 2, 0);
    northGate(KW);
    onRoad(KC, p, a, 0, facing(a, -1) - Math.PI / 2, 0);
    KC.card('ivy', -6.5, 2.2, 1.7, 1.6, 0); KC.card('ivy', 6.9, 3.0, 1.7, 1.5, 0, 0, true);
    return 14;
  }
};

/** Sets both kits on a plot: `s` its near end along the road, `back` how far the wall stands from the crown. */
function put2(p, s, wide, side, back) {
  // u runs forward along the road on the left, and backward on the right
  var m = s + wide / 2;
  var yaw = facing(m, side);
  onRoad(KW, p, m, side * back, yaw, 0.08);
  KW.shift(-wide / 2, 0, 0);
  KC.go(KW.ox, KW.oy, KW.oz, yaw);
  KC.yaw = yaw;
}

function bench(k, u, w, r) {
  k.tint(1, 0.95, 0.85);
  for (var i = 0; i < 3; i++) { k.box(u, 0.44, w - 0.16 + i * 0.16, 1.7, 0.05, 0.12, WALL.plank); }
  for (i = 0; i < 2; i++) { k.box(u, 0.62 + i * 0.18, w - 0.28, 1.7, 0.12, 0.05, WALL.plank); }
  k.tint(1, 1, 1);
  for (i = -1; i < 2; i += 2) {
    k.box(u + i * 0.7, 0, w - 0.24, 0.06, 0.90, 0.05, WALL.iron); k.box(u + i * 0.7, 0, w + 0.18, 0.06, 0.62, 0.05, WALL.iron);
    k.box(u + i * 0.7, 0.62, w - 0.03, 0.07, 0.04, 0.46, WALL.iron);
  }
}

function container(k, u, v, w) {
  // the picture's rust is part of it; tin is ribbed the right way for one
  var q = cut(WALL.paint, 0, 0, 1, 1);
  k.box(u, v, w, 6.1, 2.5, 2.44, q, v ? 0.9 : 0.6);
  for (var i = 0; i < 12; i++) { k.box(u - 2.8 + i * 0.51, v + 0.12, w + 1.23, 0.16, 2.2, 0.07, cut(WALL.paint, 0.1, 0, 0.3, 1), 0.8, true); }
}

function pipes(k, u0, u1, v, w) {
  k.tint(0.9, 0.85, 0.8);
  for (var j = 0; j < 2; j++) { k.pipe([u0, v + j * 0.55, w], [u1, v + j * 0.55, w], 0.19, 0.19, 7, WALL.tin); }
  k.tint(1, 1, 1);
  for (var u = u0 + 0.8; u < u1; u += 4.4) { k.box(u, 0, w, 0.16, v + 0.4, 0.16, WALL.iron); }
}

function shed(p, k, wide, H, deep, mat, r) {
  var q = WALL[mat];
  var doors = Math.max(1, Math.floor(wide / 8));
  var at = [];
  for (var i = 0; i < doors; i++) { at.push((i + 0.5) * wide / doors + (r() - 0.5) * 1.4); }
  smallLight(p, k, at[0], 4.6, 0.7, 0.95, 0.80, 0.50, 9, 0.6);
  var t = mat === 'tin' ? [1, 1, 1] : [0.85, 0.8, 0.78];
  k.tint(t[0], t[1], t[2]);
  var u = 0;
  for (i = 0; i < doors; i++) {
    k.plain(u, at[i] - 2, 0, H, 0, q);
    k.plain(at[i] - 2, at[i] + 2, 3.9, H, 0, q);
    k.tint(1, 1, 1);
    k.face(at[i] - 2, at[i] + 2, 0, 3.9, -0.12, WALL.roll || cut(WALL.tin, 0, 0, 1, 0.9), 0.6, 1);
    k.tint(0.9, 0.7, 0.2);
    k.box(at[i] - 2.05, 0, 0.12, 0.22, 1.2, 0.22, WALL.hazard); k.box(at[i] + 2.05, 0, 0.12, 0.22, 1.2, 0.22, WALL.hazard);
    k.tint(t[0], t[1], t[2]);
    u = at[i] + 2;
  }
  k.plain(u, wide, 0, H, 0, q);
  k.flank(-deep, 0, 0, H, 0, -1, q);
  k.flank(-deep, 0, 0, H, wide, 1, q);
  // a saw-tooth roof: three low ridges
  var n = Math.max(2, Math.round(wide / 6));
  k.tint(0.8, 0.85, 0.9);
  for (i = 0; i < n; i++) {
    var a = wide * i / n, b = wide * (i + 1) / n, m = (a + b) / 2;
    k.quad(a, H, 0.15, m, H + 1.6, 0.15, m, H + 1.6, -deep, a, H, -deep, WALL.tin);
    k.quad(b, H, -deep, m, H + 1.6, -deep, m, H + 1.6, 0.15, b, H, 0.15, WALL.tin);
    k.gable([a, H, 0.1], [b, H, 0.1], [m, H + 1.6, 0.1], q);
  }
  k.tint(1, 1, 1);
}

function tower(p, k, wide, floors, r) {
  var fh = 2.9;
  var H = floors * fh + 1;
  var deep = 11;
  k.tint(0.95, 0.96, 1.0);
  smallLight(p, k, wide / 2, 2.7, 0.8, 0.8, 0.85, 0.75, 8, 0.6);
  var n = Math.floor(wide / 3.2);
  var st = wide / n;
  for (var f = 0; f < floors; f++) {
    var v = f ? 1 + f * fh : 0;
    var h = f ? fh : fh + 1;
    // a band of concrete, then windows over balconies
    for (var i = 0; i < n; i++) {
      var c = (i + 0.5) * st;
      if (!f) {
        k.plain(c - st / 2, c + st / 2, 0, h, 0, WALL.concrete);
        continue;
      }
      var lit = r() < 0.17;
      k.plain(c - st / 2, c - 0.95, v, v + h, 0, WALL.concrete);
      k.plain(c + 0.95, c + st / 2, v, v + h, 0, WALL.concrete);
      k.face(c - 0.95, c + 0.95, v, v + h, 0, WALL[lit ? (r() < 0.5 ? 'winE' : 'winA') : r() < 0.3 ? 'winD' : 'winF']);
      if (i % 2 === 0) {
        k.tint(0.8, 0.82, 0.86);
        k.box(c, v - 0.10, 0.5, 2.4, 0.95, 1.0, cut(WALL.concrete, 0, 0, 0.6, 0.24));
        k.tint(0.95, 0.96, 1.0);
      }
    }
  }
  // the way in
  k.tint(1, 1, 1);
  k.face(wide / 2 - 1.3, wide / 2 + 1.3, 0, 2.6, 0.05, cut(WALL.shopB, 0.05, 0.3, 0.66, 0.82), 0.8);
  k.tint(0.8, 0.82, 0.86);
  k.box(wide / 2, 2.7, 0.9, 3.6, 0.22, 1.8, cut(WALL.concrete, 0, 0, 1, 0.06));
  k.tint(0.86, 0.88, 0.94);
  k.flank(-deep, 0, 0, H, 0, -1, WALL.concrete);
  k.flank(-deep, 0, 0, H, wide, 1, WALL.concrete);
  k.lid(0, wide, -deep, 0, H, cut(WALL.concrete, 0, 0, 0.5, 0.5));
  k.box(wide * 0.3, H, -deep / 2, 3, 2.2, 3, WALL.concrete);
  k.pipe([wide * 0.3, H + 2.2, -deep / 2], [wide * 0.3, H + 6, -deep / 2], 0.06, 0.03, 4, WALL.iron);
  smallLight(p, k, wide * 0.3, H + 6.1, -deep / 2, 1.0, 0.16, 0.10, 0, 1.2);
  k.tint(1, 1, 1);
}

function church(p, k, r) {
  // the nave runs away from the road; its tower is at the front with the door in it
  var S = WALL.stone;
  k.tint(1.05, 1.05, 1.08);
  smallLight(p, k, 6, 3.4, 1.0, 1.0, 0.66, 0.30, 7, 0.5);
  k.tint(1.05, 1.05, 1.08);
  // tower, 5 m square
  k.plain(3.5, 4.75, 0, 13, 0, S); k.plain(7.25, 8.5, 0, 13, 0, S); k.plain(4.75, 7.25, 3.6, 7, 0, S); k.plain(4.75, 7.25, 11, 13, 0, S);
  k.tint(1, 1, 1);
  k.face(4.75, 7.25, 0, 3.6, 0, WALL.gate, 0.8, 1);
  k.face(4.75, 7.25, 7, 11, 0, WALL.chapel, 1, 1);
  k.tint(1.05, 1.05, 1.08);
  k.flank(-5, 0, 0, 13, 3.5, -1, S);
  k.flank(-5, 0, 0, 13, 8.5, 1, S);
  for (var i = 0; i < 4; i++) { k.box(3.75 + i * 1.5, 13, 0, 0.8, 0.8, 0.5, cut(S, 0.1, 0.1, 0.4, 0.4)); k.box(3.5, 13, -0.5 - i * 1.4, 0.5, 0.8, 0.8, cut(S, 0.1, 0.1, 0.4, 0.4)); k.box(8.5, 13, -0.5 - i * 1.4, 0.5, 0.8, 0.8, cut(S, 0.1, 0.1, 0.4, 0.4)); }
  // the spire
  k.tint(1.0, 1.0, 1.1);
  var sl = WALL.slate;
  k.gable([3.8, 13, -0.3], [8.2, 13, -0.3], [6, 21.5, -2.5], sl);
  k.gable([8.2, 13, -0.3], [8.2, 13, -4.7], [6, 21.5, -2.5], sl);
  k.gable([3.8, 13, -4.7], [3.8, 13, -0.3], [6, 21.5, -2.5], sl);
  k.gable([8.2, 13, -4.7], [3.8, 13, -4.7], [6, 21.5, -2.5], sl);
  k.box(6, 21.3, -2.5, 0.10, 1.7, 0.10, WALL.iron); k.box(6, 22.3, -2.5, 0.8, 0.10, 0.10, WALL.iron);
  // the nave beside it
  k.tint(1.0, 1.0, 1.03);
  for (i = 0; i < 4; i++) {
    var a = 8.5 + i * 3.6;
    k.plain(a, a + 0.8, 0, 6.2, -2, S); k.plain(a + 2.8, a + 3.6, 0, 6.2, -2, S);
    k.plain(a + 0.8, a + 2.8, 0, 1.2, -2, S); k.plain(a + 0.8, a + 2.8, 5.6, 6.2, -2, S);
    k.tint(1, 1, 1);
    k.face(a + 0.8, a + 2.8, 1.2, 5.6, -2, WALL.chapel);
    k.tint(1.0, 1.0, 1.03);
    k.box(a, 0, -1.7, 0.55, 5.2, 0.8, cut(S, 0.5, 0, 0.7, 1), 0.7);
  }
  k.flank(-10, -2, 0, 6.2, 22.9, 1, S);
  k.gable([22.9, 6.2, -2], [22.9, 6.2, -10], [22.9, 10.8, -6], S);
  k.tint(1, 1, 1.05);
  k.slope(8.4, 23.1, 6.0, -1.7, 10.9, -6, sl);
  k.tint(1, 1, 1);
}

function graves(p, wide, n, r) {
  for (var i = 0; i < n; i++) {
    var u = 0.8 + r() * (wide - 1.6), w = -1.2 - r() * 6.5;
    var g = 0.75 + r() * 0.35;
    var lean = (r() - 0.5) * 0.35;
    KW.tint(g, g * 1.02, g * 1.05);
    var h = 0.7 + r() * 0.55, b = 0.30 + r() * 0.10;
    var kind = r();
    var q = cut(WALL.stone, 0.1 + 0.5 * r(), 0.1, 0.3 + 0.5 * r(), 0.5);
    if (kind < 0.7) {
      // a slab with a round head
      var pts = [[-b, 0], [b, 0], [b, h * 0.75], [b * 0.62, h * 0.95], [0, h], [-b * 0.62, h * 0.95], [-b, h * 0.75]];
      for (var j = 1; j < 6; j++) {
        var A = pts[0], B = pts[j], C = pts[j + 1];
        KW.gable([u + A[0] + lean * A[1], A[1], w + 0.07], [u + B[0] + lean * B[1], B[1], w + 0.07], [u + C[0] + lean * C[1], C[1], w + 0.07], q);
        KW.gable([u + C[0] + lean * C[1], C[1], w - 0.07], [u + B[0] + lean * B[1], B[1], w - 0.07], [u + A[0] + lean * A[1], A[1], w - 0.07], q);
        KW.quad(u + B[0] + lean * B[1], B[1], w + 0.07, u + B[0] + lean * B[1], B[1], w - 0.07, u + C[0] + lean * C[1], C[1], w - 0.07, u + C[0] + lean * C[1], C[1], w + 0.07, q);
      }
    } else {
      KW.box(u, 0, w, 0.62, 0.22, 0.45, q, 0.6);
      KW.box(u, 0.22, w, 0.15, h + 0.35, 0.13, q); KW.box(u, h * 0.75, w, 0.60, 0.15, 0.13, q);
    }
    if (r() < 0.4) { KC.card('weeds', u + 0.3, 0, w + 0.3, 0.8, 0); }
  }
  KW.tint(1, 1, 1);
}

/** A small boat: hull, wheelhouse, mast. On trestles ashore, or riding in the water. */
function boat(k, c, u, v, w, r, ashore) {
  var L = 2.7, y = ashore ? v + 0.55 : v - 0.25;
  var col = [[1.2, 0.25, 0.18], [0.20, 0.42, 0.80], [0.18, 0.55, 0.42], [1.1, 0.75, 0.2]][Math.floor(r() * 4)];
  // the hull in five ribs
  var ribs = [[-L, 0.80, 0.95], [-L * 0.55, 1.0, 0.85], [0.3, 1.02, 0.85], [L * 0.62, 0.72, 0.98], [L, 0.05, 1.25]];
  for (var i = 0; i < 4; i++) {
    var a = ribs[i], b = ribs[i + 1];
    k.tint(col[0], col[1], col[2]);
    k.quad(u + a[0], y, w + a[1] * 0.45, u + b[0], y, w + b[1] * 0.45, u + b[0], y + b[2], w + b[1], u + a[0], y + a[2], w + a[1], WALL.paint, 0.6, 1);
    k.quad(u + b[0], y, w - b[1] * 0.45, u + a[0], y, w - a[1] * 0.45, u + a[0], y + a[2], w - a[1], u + b[0], y + b[2], w - b[1], WALL.paint, 0.6, 1);
    k.tint(1.1, 1.1, 1.05);
    k.quad(u + a[0], y + a[2], w + a[1], u + b[0], y + b[2], w + b[1], u + b[0], y + b[2] + 0.12, w + b[1], u + a[0], y + a[2] + 0.12, w + a[1], WALL.white);
    k.tint(1, 0.9, 0.8);
    k.quad(u + a[0], y + a[2] - 0.12, w + a[1], u + b[0], y + b[2] - 0.12, w + b[1], u + b[0], y + b[2] - 0.12, w - b[1], u + a[0], y + a[2] - 0.12, w - a[1], WALL.plank);
  }
  k.tint(col[0], col[1], col[2]);
  k.quad(u - L, y, w - 0.36, u - L, y, w + 0.36, u - L, y + 0.95, w + 0.80, u - L, y + 0.95, w - 0.80, WALL.paint);
  k.tint(1.1, 1.1, 1.05);
  k.box(u - 0.7, y + 0.75, w, 1.5, 1.35, 1.2, WALL.white, 0.9);
  k.tint(1, 1, 1);
  k.face(u - 1.35, u - 0.05, y + 1.35, y + 1.90, w + 0.62, ashore ? WALL.glass : cut(WALL.lamp, 0.1, 0.1, 0.9, 0.9));
  k.tint(col[0], col[1], col[2]);
  k.box(u - 0.7, y + 2.1, w, 1.8, 0.10, 1.5, WALL.white);
  k.tint(0.9, 0.8, 0.7);
  k.pipe([u + 0.5, y + 0.8, w], [u + 0.35, y + 5.2, w], 0.07, 0.04, 5, WALL.plank);
  k.pipe([u + 0.45, y + 2.6, w], [u - 1.9, y + 3.6, w], 0.04, 0.03, 4, WALL.plank);
  k.tint(1, 1, 1);
  if (ashore) { k.box(u - 1.4, 0, w, 0.18, 0.6, 1.4, WALL.plank); k.box(u + 1.2, 0, w, 0.18, 0.6, 1.3, WALL.plank); }
}

function northGate(k) {
  // u across the road, w along it
  var S = WALL.stone;
  for (var sd = -1; sd < 2; sd += 2) {
    var c = sd * 7.6;
    k.tint(1, 1, 1);
    k.plain(c - 2.4, c + 2.4, 0, 9.5, 1.6, S);
    k.flank(-1.6, 1.6, 0, 9.5, c - 2.4, -1, S);
    k.flank(-1.6, 1.6, 0, 9.5, c + 2.4, 1, S);
    for (var i = 0; i < 4; i++) { k.box(c - 1.95 + i * 1.3, 9.5, 1.3, 0.75, 0.8, 0.6, cut(S, 0.1, 0.1, 0.4, 0.4)); }
    k.face(c - 0.9, c + 0.9, 5.2, 7.9, 1.63, WALL.winE);
    k.quad(c + 2.4, 0, -1.6, c - 2.4, 0, -1.6, c - 2.4, 9.5, -1.6, c + 2.4, 9.5, -1.6, S);
  }
  // the arch between, as eight wedges, and the wall over it
  var R = 5.2;
  for (i = 0; i < 8; i++) {
    var a = Math.PI * i / 8, b = Math.PI * (i + 1) / 8;
    var ax = -Math.cos(a) * R, ay = 3.0 + Math.sin(a) * 2.7, bx = -Math.cos(b) * R, by = 3.0 + Math.sin(b) * 2.7;
    var q = cut(S, i / 8, 0, (i + 1) / 8, 1);
    k.quad(ax, ay, 1.4, bx, by, 1.4, bx, 8.2, 1.4, ax, 8.2, 1.4, q);
    k.quad(bx, by, -1.4, ax, ay, -1.4, ax, 8.2, -1.4, bx, 8.2, -1.4, q);
    k.quad(ax, ay, -1.4, bx, by, -1.4, bx, by, 1.4, ax, ay, 1.4, cut(S, 0, 0, 0.6, 0.3), 0.6, 0.6);
    k.box((ax + bx) / 2, 8.2, 1.2, 0.7, 0.7, 0.4, cut(S, 0.1, 0.1, 0.4, 0.4));
  }
}

/* ---------------- a side of the road ---------------- */

function waterside(p, side, r) {
  // a low wall and rail along the edge, boats beyond, lights on the far bank
  var s;
  for (s = p.s0; s < p.s0 + PIECE - 1; s += 6) {
    if (side > 0 && clearingAt(s + 3) < 16) { continue; }
    onRoad(KW, p, s + 3, side * 7.0, facing(s + 3, side), 0);
    KW.tint(0.9, 0.9, 0.95);
    KW.box(0, 0, 0, 6.1, 0.62, 0.42, cut(WALL.stone, 0, 0, 1, 0.16), 0.6);
    KW.quad(3.05, -1.35, -0.2, -3.05, -1.35, -0.2, -3.05, 0.3, -0.2, 3.05, 0.3, -0.2, cut(WALL.stone, 0, 0.2, 1, 0.6));
    onRoad(KC, p, s + 3, side * 7.0, facing(s + 3, side), 0);
    KC.fence('railing', -3.05, 3.05, 0.6, 0, 0.75);
  }
  for (s = p.s0 + 7; s < p.s0 + PIECE - 8; s += 17 + r() * 8) {
    onRoad(KW, p, s, side * (12.5 + r() * 5), facing(s, side) + (r() - 0.5) * 0.3, -1.15);
    KC.go(KW.ox, KW.oy, KW.oz, 0);
    boat(KW, KC, 0, 0, 0, r, false);
    smallLight(p, KW, -0.7, 1.4, 0.8, 1.0, 0.66, 0.30, 0, 0.9);
  }
  if (side < 0) {
    for (s = p.s0 + 5; s < p.s0 + PIECE; s += 19) {
      onRoad(KC, p, s, side * 6.6, facing(s, side), 0.1);
      KC.card('bareA', 0, 0, 0, 0.85 + r() * 0.2, (r() - 0.5), 0.05, r() < 0.5);
    }
  }
}

function buildSide(p, side, half) {
  var s = p.s0 + half * PIECE / 2 + 0.3;
  var end = p.s0 + (half + 1) * PIECE / 2 - 0.2;
  var r = seeded(p.i * 977 + side * 31 + half * 7 + 5 + districtAt(p.s0 + 30) * 5003);
  var guard = 0;
  while (s < end - 4 && guard++ < 14) {
    if (clearingAt(s) < 17 || clearingAt(s + 6) < 17) { s += 2; continue; }
    var P = PLACES[districtAt(s)];
    var L = side < 0 ? P.left : P.right;
    if (typeof L === 'string') { return; }
    var room = end - s;
    for (var q = 2; q < room; q += 2) { if (clearingAt(s + q) < 17) { room = q; break; } }
    var name = L[Math.floor(r() * L.length)];
    if (name === p.last && r() < 0.6) { name = L[Math.floor(r() * L.length)]; }
    p.last = name;
    if (room < 5) { KC.yaw = 0; put2(p, s, room, side, 7.6); KC.card('shrub', room / 2, 0, 0, 1.2, 0); s += room; continue; }
    s += Math.max(3, PLOT[name](p, side, s, room, r)) + (r() < 0.4 ? r() * 1.6 : 0.1);
  }
}

function buildFurniture(p) {
  var here = districtAt(p.s0 + 30), F = LITTER[here];
  var r = seeded(p.i * 53 + 11 + here * 7919);
  var s;
  for (var j = Math.ceil((p.s0 - 9) / 30); j * 30 + 9 < p.s0 + PIECE; j++) {
    var L = lampAt(j);
    if (!L) { continue; }
    onRoad(KW, p, L.s, L.lat, facing(L.s, L.side), 0.1);
    lampPost(KW, L);
  }
  // parked cars on the left, one or two; litter, cones, a sign
  var P = PLACES[districtAt(p.s0 + 30)];
  for (var i = 0; i < F.cars.length; i++) {
    var C = F.cars[i];                                       // where in the sixty metres, how likely, how askew
    s = p.s0 + C[0] + r() * 6;
    if (r() >= C[1] || clearingAt(s) < 32) { r(); continue; }
    onRoad(KW, p, s, -4.8 - Math.abs(C[2]) * 0.6, facing(s, -1) + (r() < 0.5 ? Math.PI : 0) + C[2] * (0.6 + 0.8 * r()) + (r() - 0.5) * 0.12, P.walk ? 0.10 : 0.0);
    car(KW, r);
  }
  var was = -1;
  for (i = 0; i < F.at.length; i++) {
    var side = F.at[i] < 0 ? -1 : 1;
    s = p.s0 + Math.abs(F.at[i]) + r() * 5;
    if (side > 0 && P.right === 'sea' || side < 0 && P.left === 'river' || clearingAt(s) < 20 || r() > 0.86) { continue; }
    var w = Math.floor(r() * F.of.length);
    if (w === was) { w = (w + 1) % F.of.length; }
    was = w;
    onRoad(KW, p, s, side * (5.35 + r() * 0.25), facing(s, side), P.walk ? 0.13 : 0.02);
    F.of[w](KW, 0, 0, r, p);
  }
  // the district's name, where it begins and here and there
  var first = Math.abs(((p.s0 + 30 - game.ds) % DISTRICT_M + DISTRICT_M) % DISTRICT_M - 30) < 31;
  if (first || p.i % 5 === 2) {
    s = p.s0 + 33;
    var d = districtAt(s);
    onRoad(KC, p, s, 5.0, 0 - roadTurn(s), 0);
    KC.card('sign' + d, 0, 2.2, 0.04, 0.72, 0); KC.card('sign' + d, 0, 2.2, -0.04, 0.72, Math.PI);
    onRoad(KW, p, s, 5.0, 0 - roadTurn(s), 0);
    KW.pipe([-0.7, 0, 0], [-0.7, 2.7, 0], 0.04, 0.04, 5, WALL.iron); KW.pipe([0.7, 0, 0], [0.7, 2.7, 0], 0.04, 0.04, 5, WALL.iron);
  }
  for (j = 0; j < 7; j++) {
    s = p.s0 + r() * PIECE;
    var sd = r() < 0.5 ? -1 : 1;
    onRoad(KC, p, s, sd * (P.walk ? 6.3 : 4.6 + r() * 1.6), facing(s, sd), 0.03);
    if (!(P.right === 'sea' && sd > 0) && !(P.left === 'river' && sd < 0)) { KC.card('weeds', 0, 0, 0, 0.8 + r() * 0.7, r() * 0.6, 0, r() < 0.5); }
  }
}

/* ---------------- building in slices, and drawing ---------------- */

function plan(p) {
  var P = PLACES[districtAt(p.s0 + 30)];
  return [
    function () { KW.clear(); KC.clear(); p.lamps.length = 0; gatherLamps(p); buildRoadThings(p); },
    function () { buildSide(p, -1, 0); },
    function () { buildSide(p, -1, 1); },
    function () { buildSide(p, 1, 0); },
    function () { buildSide(p, 1, 1); },
    function () {
      var r = seeded(p.i * 17 + 3 + districtAt(p.s0 + 30) * 401);
      if (P.left === 'river') { waterside(p, -1, r); }
      if (P.right === 'sea') { waterside(p, 1, r); }
    },
    function () { buildFurniture(p); },
    function () { buildGround(p); },
    function () { upload(p); }
  ];
}

function upload(p) {
  var a = KG.nv * 28, b = KW.nv * 28, c = KC.nv * 28;
  p.vb = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, p.vb);
  gl.bufferData(gl.ARRAY_BUFFER, a + b + c, gl.STATIC_DRAW);
  gl.bufferSubData(gl.ARRAY_BUFFER, 0, KG.u8.subarray(0, a));
  gl.bufferSubData(gl.ARRAY_BUFFER, a, KW.u8.subarray(0, b));
  gl.bufferSubData(gl.ARRAY_BUFFER, a + b, KC.u8.subarray(0, c));
  p.ib = gl.createBuffer();
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, p.ib);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, (KG.ni + KW.ni + KC.ni) * 2, gl.STATIC_DRAW);
  gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, 0, KG.idx.subarray(0, KG.ni));
  gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, KG.ni * 2, KW.idx.subarray(0, KW.ni));
  gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, (KG.ni + KW.ni) * 2, KC.idx.subarray(0, KC.ni));
  p.g = { vb: p.vb, ib: p.ib, n: KG.ni, at: 0, first: 0 };
  p.w = { vb: p.vb, ib: p.ib, n: KW.ni, at: a, first: KG.ni * 2 };
  p.c = { vb: p.vb, ib: p.ib, n: KC.ni, at: a + b, first: (KG.ni + KW.ni) * 2 };
  p.done = true;
}

function dropPiece(p) {
  if (p.vb) { gl.deleteBuffer(p.vb); gl.deleteBuffer(p.ib); }
  p.vb = p.ib = null;
}

function streetInit() {
  if (!KG) {
    KG = new Kit(700, 3600);
    KW = new Kit(17000, 36000);
    KC = new Kit(2400, 5400);
  }
  street.pieces = {};
  street.jobs = [];
  street.now = null;
}

function streetClear() {
  Object.keys(street.pieces).forEach(function (k) { dropPiece(street.pieces[k]); });
  street.pieces = {};
  street.jobs = [];
  street.now = null;
}

/** Keeps the pieces from `back` metres behind to `on` metres ahead, spending no more than `ms` on it. */
function streetStep(s, back, on, ms) {
  var a = Math.floor((s - back) / PIECE), b = Math.floor((s + on) / PIECE);
  var keys = Object.keys(street.pieces);
  for (var i = 0; i < keys.length; i++) {
    var p = street.pieces[keys[i]];
    if (p.i < a - 1 || p.i > b + 1) {
      if (street.now === p) { street.now = null; street.jobs = []; }
      dropPiece(p);
      delete street.pieces[keys[i]];
    }
  }
  var t0 = performance.now();
  var left = 0;
  for (var o = 0; o <= b - a; o++) {
    // the nearest first: here, then behind (that is where we look), then ahead
    var c = Math.floor(s / PIECE);
    var q = o === 0 ? c : o <= c - a ? c - o : c + (o - (c - a));
    p = street.pieces[q];
    if (p && p.done) { continue; }
    left++;
    if (performance.now() - t0 > ms) { continue; }
    if (street.now && street.now.i !== q) { continue; }
    if (!p) { p = street.pieces[q] = new Piece(q); }
    if (!street.now) { street.now = p; street.jobs = plan(p); }
    while (street.jobs.length && performance.now() - t0 <= ms) { street.jobs.shift()(); }
    if (!street.jobs.length) { street.now = null; left--; }
  }
  street.left = left;
  return left;
}

var seen = [];

/** Which pieces are in the picture, nearest first. */
function streetSee(far) {
  seen.length = 0;
  var keys = Object.keys(street.pieces);
  for (var i = 0; i < keys.length; i++) {
    var p = street.pieces[keys[i]];
    if (!p.done) { continue; }
    var m = p.s0 + PIECE / 2;
    var x = roadX(m) - cam.x, y = roadY(m) + 4 - cam.y, z = -m - cam.z;
    p.d = Math.sqrt(x * x + z * z);
    if (p.d - 34 > far || !R3.sphereVisible(cam.planes, x, y, z, 44)) { continue; }
    seen.push(p);
  }
  seen.sort(function (a, b) { return a.d - b.d; });
}

function streetDraw(part, pr) {
  for (var i = 0; i < seen.length; i++) {
    var p = seen[i];
    if (part === 'c' && p.d > 150 * lodBias) { continue; }
    Lay.draw(pr, p[part], -cam.x, -cam.y, -p.s0 - cam.z, 0);
  }
}
