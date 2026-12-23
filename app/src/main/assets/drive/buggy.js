'use strict';

/**
 * The three that race (3.40): the rower's open desert buggy in teal, her pink sister, and the truck behind. Metres,
 * x right, y up from the ground, z forward; kit.js says what the groups do.
 */

var HUBS = [[-0.95, 0.42, 1.40], [0.95, 0.42, 1.40], [-0.97, 0.50, -1.24], [0.97, 0.50, -1.24]];
var TYRE_F = 0.42;
var TYRE_R = 0.50;
var T_HUBS = [[-1.32, 0.82, 1.95], [1.32, 0.82, 1.95], [-1.32, 0.82, -1.95], [1.32, 0.82, -1.95]];

var CREAMC = [240, 226, 194];
var STEELC = [150, 152, 156];
var DARKC = [46, 47, 52];
var RUBBERC = [50, 46, 45];
var ORANGEC = [246, 124, 34];

/** A knobbly tyre with its rim, about x = 0 of its hub. */
function tyre(k, h, r, w, g, lugs) {
  var side = h[0] < 0 ? -1 : 1;
  var n = lugs * 2;
  var seg = [];
  for (var i = 0; i <= n; i++) { seg.push(i / n); }
  // The tread: every second block stands proud, and the two rows are half a step apart.
  [-1, 1].forEach(function (half, row) {
    var vs = [];
    for (var i = 0; i < n; i++) { vs.push(i / n + 0.0005, (i + 1) / n - 0.0005); }
    k.sheet([0, 1, 2], vs, function (u, v) {
      var up = (Math.floor(v * n) + row) & 1;
      var a = v * 6.2832;
      var rr = u < 1.5 ? r * (up ? 1.0 : 0.925) : r * 0.86;
      return [h[0] + half * w * (u < 0.5 ? 0.04 : u < 1.5 ? 0.42 : 0.52), h[1] + Math.cos(a) * rr, h[2] + Math.sin(a) * rr];
    }, function () { return h; }, { col: function (u, v) { return (Math.floor(v * n) + row) & 1 ? [66, 58, 54] : [26, 23, 22]; }, gloss: 0.05, g: g, ao: 0.9 });
  });
  k.lathe(h, 0, [[side * w * 0.52, r * 0.86], [side * w * 0.55, r * 0.72], [side * w * 0.44, r * 0.62]], 20, { col: RUBBERC, gloss: 0.12, g: g });
  k.lathe(h, 0, [[-side * w * 0.52, r * 0.86], [-side * w * 0.40, r * 0.40], [-side * w * 0.38, 0.02]], 14, { col: [30, 28, 28], gloss: 0.1, g: g, ao: 0.5 });
  k.sheet([0.02, 0.55, 1], k.steps(0, 1, 18), function (u, v) { return [h[0] + side * w * (0.44 - 0.10 * (1 - u)), h[1] + Math.cos(v * 6.2832) * u * r * 0.63, h[2] + Math.sin(v * 6.2832) * u * r * 0.63]; },
    function () { return [h[0] - side, h[1], h[2]]; }, { paint: 'rim', gloss: 0.8, g: g, uv: function (u, v) { return [0.5 + Math.sin(v * 6.2832) * u * 0.49, 0.5 - Math.cos(v * 6.2832) * u * 0.49]; } });
}

/** A coil spring over its damper, a on the body and b on the axle. */
function spring(k, a, b, r, g) {
  var us = k.upTo(k.q > 0.7 ? 17 : 5);
  var top = us.length - 1;
  k.sheet(us, k.steps(0, 1, 7), function (u, v) {
    var f = u / top;
    var t = v * 6.2832;
    var q = r * (Math.floor(u) & 1 ? 1 : 0.62);
    return [lerp(a[0], b[0], f) + Math.cos(t) * q, lerp(a[1], b[1], f), lerp(a[2], b[2], f) + Math.sin(t) * q];
  }, function (u) { var f = u / top; return [lerp(a[0], b[0], f), lerp(a[1], b[1], f), lerp(a[2], b[2], f)]; },
  { col: function (u) { return Math.floor(u) & 1 ? ORANGEC : [70, 40, 24]; }, gloss: 0.7, g: g, k: function (u) { return u / top; } });
}
function arm(k, a, b, r, g, col) {
  k.stick(a, b, r, r, { col: col || STEELC, gloss: 0.6, g: g, k: function (u) { return u; } });
}

function buildBuggy(q) {
  return Kit.make(q, function (k) {
    var full = q > 0.7;
    var i;
    // ---- tub: [z, half width, bottom, shoulder, top]
    var S = [[2.02, 0.16, 0.52, 0.60, 0.64], [1.72, 0.27, 0.46, 0.66, 0.76], [1.20, 0.37, 0.40, 0.78, 0.92], [0.62, 0.47, 0.37, 0.88, 1.03], [0.28, 0.55, 0.36, 0.92, 0.99],
      [-0.55, 0.60, 0.36, 0.90, 0.92], [-0.98, 0.52, 0.40, 0.82, 0.86], [-1.62, 0.34, 0.46, 0.68, 0.70]];
    function sec(u) { var a = Math.min(S.length - 2, Math.floor(u)); var f = u - a; return S[a].map(function (v, j) { return lerp(v, S[a + 1][j], f); }); }
    var us = k.upTo(S.length);
    [-1, 1].forEach(function (s) {
      k.sheet(us, [0, 0.45, 1], function (u, v) { var c = sec(u); return [s * c[1] * (v < 0.45 ? lerp(0.78, 1.06, v / 0.45) : lerp(1.06, 1, (v - 0.45) / 0.55)), lerp(c[2], c[3], v), c[0]]; }, function (u) { var c = sec(u); return [0, 0.6, c[0]]; },
        { paint: 'side', gloss: 0.7, uv: function (u, v) { return [s > 0 ? u / 7 : 1 - u / 7, 1 - v]; }, ao: function (u, v) { return 0.7 + 0.3 * v; } });
      // Bonnet and scuttle, in two halves meeting on a crease.
      k.sheet([0, 1, 2, 3, 4], [0, 0.6, 1], function (u, v) { var c = sec(u); return [s * c[1] * (1 - v), lerp(c[3], c[4], Math.sin(v * 1.57)), c[0]]; }, function (u) { return [0, 0, sec(u)[0]]; },
        { paint: 'deck', gloss: 0.8, uv: function (u, v) { return [0.5 + s * 0.5 * (1 - v) * 0.8, 1 - u / 4]; } });
      k.sheet([5, 6, 7], [0, 1], function (u, v) { var c = sec(u); return [s * c[1] * (1 - v), lerp(c[3], c[4], v), c[0]]; }, function (u) { return [0, 0, sec(u)[0]]; }, { paint: 'deck', gloss: 0.6, uv: function (u, v) { return [0.5 + s * 0.4 * (1 - v), (u - 5) / 2]; } });
      // Number disc, side tank, running board tube.
      k.sheet([0, 1], [0, 1], function (u, v) { return [s * 0.655, 0.94 - v * 0.50, lerp(0.20, -0.30, s > 0 ? 1 - u : u)]; }, function (u, v) { return [0, 0.94 - v * 0.5, 0]; }, { paint: 'seven', gloss: 0.6, uv: function (u, v) { return [u, v]; } });
      k.path([[s * 0.52, 0.42, 0.92], [s * 0.74, 0.38, 0.62], [s * 0.76, 0.38, -0.55], [s * 0.54, 0.42, -0.86]], 0.036, { col: DARKC, gloss: 0.7 });
    });
    k.sheet(us, [0, 1], function (u, v) { var c = sec(u); return [(v * 2 - 1) * c[1] * 0.78, c[2], c[0]]; }, function (u) { return [0, 2, sec(u)[0]]; }, { col: [70, 66, 64], gloss: 0.2, ao: 0.4 });
    // ---- cockpit: a dark well, a seat, somebody in it
    k.sheet([0, 1], [0, 1], function (u, v) { return [(v * 2 - 1) * 0.54, 0.80 - 0.10 * u, lerp(0.30, -0.55, u)]; }, function () { return [0, 0, 0]; }, { col: [34, 30, 30], gloss: 0, ao: 0.3 });
    k.box([0, 0.98, -0.52], [0.27, 0.32, 0.07], { paint: 'cloth', col: [58, 54, 58], gloss: 0.15 });
    k.box([0, 1.34, -0.53], [0.15, 0.08, 0.06], { paint: 'cloth', col: [58, 54, 58], gloss: 0.15 });
    k.ball([0, 1.04, -0.30], [0.27, 0.26, 0.18], { col: CREAMC, gloss: 0.15, n: 7, g: 10, k: 0.6 });
    [-1, 1].forEach(function (s) {
      k.stick([s * 0.24, 1.14, -0.30], [s * 0.34, 0.98, -0.02], 0.075, 0.06, { col: CREAMC, gloss: 0.1, g: 10, k: 0.5 });
      k.stick([s * 0.34, 0.98, -0.02], [s * 0.15, 1.02, 0.20], 0.06, 0.05, { col: ORANGEC, gloss: 0.1, g: 10, k: 0.3 });
      if (full) { k.stick([s * 0.12, 1.30, -0.36], [s * 0.10, 1.02, -0.14], 0.028, 0.028, { col: ORANGEC, g: 10, k: 0.6 }); }
    });
    k.ball([0, 1.42, -0.27], [0.155, 0.17, 0.18], { paint: 'stripe', gloss: 1, n: 9, g: 10, k: 1, uv: function (u, v) { return [v, u]; } });
    k.ball([0, 1.43, -0.17], [0.128, 0.075, 0.10], { col: [24, 26, 32], gloss: 1, n: 6, g: 10, k: 1 });
    k.lathe([0, 1.03, 0.20], 2, [[0, 0.15], [0.03, 0.17], [0.05, 0.15]], 12, { col: DARKC });
    // ---- the cage
    var T = { col: CREAMC, gloss: 0.8, n: 6 };
    [-1, 1].forEach(function (s) {
      k.path([[s * 0.56, 0.88, -0.62], [s * 0.53, 1.40, -0.64], [s * 0.42, 1.68, -0.62], [0, 1.72, -0.62]], 0.034, T);
      k.path([[s * 0.52, 0.94, 0.46], [s * 0.42, 1.60, -0.02], [s * 0.42, 1.68, -0.62]], 0.032, T);
      k.path([[s * 0.44, 1.64, -0.64], [s * 0.44, 1.18, -1.18], [s * 0.40, 0.78, -1.86]], 0.032, T);
      if (full) {
        k.stick([s * 0.55, 1.16, -0.62], [s * 0.54, 0.98, 0.38], 0.022, 0.022, T);
        k.stick([s * 0.44, 1.18, -1.18], [s * 0.56, 0.90, -0.64], 0.024, 0.024, T);
      }
      // ---- wheels, arms, springs
      var F = HUBS[s < 0 ? 0 : 1], R = HUBS[s < 0 ? 2 : 3];
      var gf = s < 0 ? 1 : 2, gr = s < 0 ? 3 : 4;
      tyre(k, F, TYRE_F, 0.27, gf, full ? 15 : 9);
      tyre(k, R, TYRE_R, 0.40, gr, full ? 17 : 9);
      arm(k, [s * 0.30, 0.50, 1.62], [s * 0.82, 0.44, 1.42], 0.026, gf + 4);
      arm(k, [s * 0.36, 0.50, 1.10], [s * 0.82, 0.44, 1.38], 0.026, gf + 4);
      arm(k, [s * 0.34, 0.74, 1.35], [s * 0.82, 0.56, 1.40], 0.022, gf + 4);
      spring(k, [s * 0.42, 1.00, 1.18], [s * 0.70, 0.50, 1.38], 0.062, gf + 4);
      arm(k, [s * 0.52, 0.46, -0.62], [s * 0.76, 0.50, -1.24], 0.050, gr + 4, [96, 98, 104]);
      arm(k, [s * 0.26, 0.56, -1.30], [s * 0.76, 0.50, -1.24], 0.036, gr + 4, DARKC);
      spring(k, [s * 0.50, 1.24, -1.02], [s * 0.70, 0.54, -1.36], 0.078, gr + 4);
      // Mudguards: over the rear wheels in the car's own paint, over the front ones a lick of cream.
      k.sheet(k.steps(0, 1, 7), [0, 0.15, 0.85, 1], function (u, v) { var a = lerp(-0.62, 1.12, u); var r = v > 0.1 && v < 0.9 ? 0.665 : 0.60; return [s * lerp(0.74, 1.20, v), 0.54 + Math.cos(a) * r, -1.24 - Math.sin(a) * r]; }, function () { return [s * 0.97, 0.4, -1.24]; },
        { paint: 'deck', gloss: 0.8, uv: function (u, v) { return [v, u]; } });
      k.stick([s * 0.46, 1.14, -1.12], [s * 0.78, 1.18, -1.20], 0.022, 0.022, T);
      k.sheet(k.steps(0, 1, 5), [0, 1], function (u, v) { var a = lerp(-0.55, 0.85, u); return [s * lerp(0.80, 1.09, v), 0.44 + Math.cos(a) * 0.52, 1.40 - Math.sin(a) * 0.52]; }, function () { return [s * 0.95, 0.4, 1.4]; }, { paint: 'deck', gloss: 0.8, g: gf + 4, k: 1, uv: function (u, v) { return [0.06 + 0.08 * v, u]; } });
      // Tail lamp, head lamp, a pipe.
      k.lathe([s * 0.47, 0.86, -1.93], 2, [[0.10, 0.03], [0.09, 0.085], [0, 0.092]], 10, { col: DARKC, gloss: 0.5 });
      k.sheet([0.02, 1], k.steps(0, 1, 10), function (u, v) { return [s * 0.47 + Math.sin(v * 6.2832) * u * 0.085, 0.86 + Math.cos(v * 6.2832) * u * 0.085, -1.935]; }, function () { return [0, 0.86, 0]; }, { col: [255, 52, 34], glow: 1, gloss: 1 });
      k.lathe([s * 0.30, 0.86, 1.62], 2, [[-0.06, 0.03], [0, 0.10], [0.05, 0.10]], 10, { col: CREAMC, gloss: 0.8 });
      k.sheet([0.02, 1], k.steps(0, 1, 10), function (u, v) { return [s * 0.30 + Math.sin(v * 6.2832) * u * 0.098, 0.86 + Math.cos(v * 6.2832) * u * 0.098, 1.672]; }, function () { return [0, 0.86, 0]; }, { paint: 'lamp', glow: 1, gloss: 1, uv: function (u, v) { return [0.5 + Math.sin(v * 6.2832) * u * 0.4, 0.5 + Math.cos(v * 6.2832) * u * 0.4]; } });
      k.path([[s * 0.20, 0.62, -1.42], [s * 0.24, 0.58, -1.72], [s * 0.21, 0.98, -2.00]], 0.040, { col: [168, 120, 84], gloss: 0.9 });
      k.stick([s * 0.21, 0.98, -2.00], [s * 0.205, 1.22, -2.16], 0.046, 0.082, { col: STEELC, gloss: 1, n: 9 });
      k.sheet([0.02, 1], k.steps(0, 1, 8), function (u, v) { return [s * 0.205 + Math.sin(v * 6.2832) * u * 0.074, 1.212 + Math.cos(v * 6.2832) * u * 0.055, -2.155 - Math.cos(v * 6.2832) * u * -0.03]; }, function () { return [0, 0, -1]; }, { col: [14, 12, 12], ao: 0.1, gloss: 0 });
    });
    k.stick([-0.42, 1.60, -0.02], [0.42, 1.60, -0.02], 0.032, 0.032, T);
    // A tin roof, and at the back a deck that kicks up over the engine: from behind these are most of her paint.
    k.sheet([0, 1], [0, 0.5, 1], function (u, v) { return [(v * 2 - 1) * 0.41, lerp(1.63, 1.74, u) + 0.035 * Math.sin(v * 3.1416), lerp(0.02, -0.66, u)]; }, function () { return [0, 1, -0.3]; }, { paint: 'deck', gloss: 0.9, uv: function (u, v) { return [v, u]; } });
    k.sheet([0, 1], [0, 0.5, 1], function (u, v) { return [(v * 2 - 1) * 0.41, lerp(1.62, 1.73, u) + 0.035 * Math.sin(v * 3.1416), lerp(0.02, -0.66, u)]; }, function () { return [0, 3, -0.3]; }, { col: [70, 66, 64], ao: 0.5 });
    k.sheet([0, 0.6, 1], k.steps(0, 1, 4), function (u, v) { return [(v * 2 - 1) * lerp(0.50, 0.64, u), 0.98 + 0.05 * Math.sin(v * 3.1416) + (u > 0.8 ? 0.16 : 0.02 * u), lerp(-1.42, -2.02, u)]; }, function () { return [0, 0, -1.7]; }, { paint: 'deck', gloss: 0.9, uv: function (u, v) { return [v, u * 0.8]; } });
    k.sheet([0, 1], k.steps(0, 1, 4), function (u, v) { return [(v * 2 - 1) * 0.64, 0.98 + 0.05 * Math.sin(v * 3.1416) + 0.16 - 0.10 * u, -2.02 - 0.012 * u]; }, function () { return [0, 1, 0]; }, { paint: 'stripe', gloss: 0.8, uv: function (u, v) { return [v, u]; } });
    // ---- the lamps over its brow
    for (i = 0; i < 4; i++) {
      var lx = -0.33 + i * 0.22;
      k.lathe([lx, 1.72, 0.0], 2, [[-0.10, 0.03], [-0.05, 0.085], [0.03, 0.095]], 10, { col: DARKC, gloss: 0.7 });
      k.sheet([0.02, 1], k.steps(0, 1, 9), function (u, v) { return [lx + Math.sin(v * 6.2832) * u * 0.09, 1.72 + Math.cos(v * 6.2832) * u * 0.09, 0.032]; }, function () { return [lx, 1.7, -1]; }, { paint: 'lamp', glow: 1, gloss: 1, uv: function (u, v) { return [0.5 + Math.sin(v * 6.2832) * u * 0.4, 0.5 + Math.cos(v * 6.2832) * u * 0.4]; } });
    }
    // ---- the engine, all of it in the open
    k.box([0, 0.66, -1.52], [0.24, 0.17, 0.30], { col: [104, 106, 112], gloss: 0.5 });
    k.lathe([0, 0.92, -1.62], 2, [[-0.16, 0.05], [-0.16, 0.21], [-0.02, 0.25], [0.12, 0.23], [0.16, 0.10]], 16, { col: [214, 206, 186], gloss: 0.6 });
    k.sheet([0.03, 1], k.steps(0, 1, 14), function (u, v) { return [Math.sin(v * 6.2832) * u * 0.20, 0.92 + Math.cos(v * 6.2832) * u * 0.20, -1.785]; }, function () { return [0, 0.92, 0]; }, { paint: 'grille', gloss: 0.3, uv: function (u, v) { return [0.5 + Math.sin(v * 6.2832) * u * 0.5, 0.5 + Math.cos(v * 6.2832) * u * 0.5]; } });
    [-1, 1].forEach(function (s) {
      k.box([s * 0.36, 0.70, -1.50], [0.12, 0.10, 0.17], { paint: 'grille', gloss: 0.4, col: [200, 200, 205], uv: function (u, v) { return [0.5 + u * 0.4, 0.5 + v * 0.45]; } });
    });
    k.stick([0, 1.10, -1.42], [0, 1.24, -1.42], 0.05, 0.05, { col: STEELC });
    // ---- the spare, strapped flat over it
    var P0 = [0, 1.17, -1.06];
    var ca = Math.cos(0.62), sa = Math.sin(0.62);
    function lie(x, y, z) { return [P0[0] + x, P0[1] + y * ca + z * sa, P0[2] - y * sa + z * ca]; }
    var pr = [[-0.10, 0.30], [-0.13, 0.40], [-0.06, 0.445], [0.06, 0.445], [0.13, 0.40], [0.10, 0.30]];
    k.sheet(k.upTo(6), k.steps(0, 1, 20), function (u, v) { var a = Math.min(4, Math.floor(u)); var f = u - a; var r = lerp(pr[a][1], pr[a + 1][1], f); return lie(Math.sin(v * 6.2832) * r, lerp(pr[a][0], pr[a + 1][0], f), Math.cos(v * 6.2832) * r); }, function (u, v) { return lie(Math.sin(v * 6.2832) * 0.36, 0, Math.cos(v * 6.2832) * 0.36); },
      { col: function (u, v) { return u > 1.5 && u < 3.5 && Math.floor(v * 20) & 1 ? [26, 23, 22] : RUBBERC; }, gloss: 0.1 });
    k.sheet([0.02, 1], k.steps(0, 1, 18), function (u, v) { return lie(Math.sin(v * 6.2832) * u * 0.31, 0.07, Math.cos(v * 6.2832) * u * 0.31); }, function () { return lie(0, -1, 0); }, { paint: 'rim', gloss: 0.8, uv: function (u, v) { return [0.5 + Math.sin(v * 6.2832) * u * 0.49, 0.5 - Math.cos(v * 6.2832) * u * 0.49]; } });
    // ---- bumper, plate, whip with its flag
    k.path([[-0.62, 0.56, -1.60], [-0.60, 0.56, -2.02], [0.60, 0.56, -2.02], [0.62, 0.56, -1.60]], 0.038, { col: DARKC, gloss: 0.7 });
    k.path([[-0.40, 0.80, -1.88], [-0.40, 0.56, -2.02]], 0.028, { col: DARKC, gloss: 0.7 });
    k.path([[0.40, 0.80, -1.88], [0.40, 0.56, -2.02]], 0.028, { col: DARKC, gloss: 0.7 });
    k.board('tail', 0, 0.68, -2.075, 0.40, 0.10, { bare: true, glow: 0.30, tilt: 0.2 });
    k.path([[-0.30, 0.52, 1.98], [-0.34, 0.80, 2.06], [0.34, 0.80, 2.06], [0.30, 0.52, 1.98]], 0.034, { col: DARKC, gloss: 0.7 });
    k.stick([-0.50, 0.90, -1.66], [-0.50, 1.7, -1.72], 0.016, 0.013, { col: CREAMC, n: 5, g: 9, k: function (u) { return u * 0.4; } });
    k.stick([-0.50, 1.7, -1.72], [-0.50, 2.75, -1.80], 0.013, 0.009, { col: CREAMC, n: 5, g: 9, k: function (u) { return 0.4 + u * 0.6; } });
    k.sheet([0, 0.35, 0.7, 1], [0, 1], function (u, v) { return [-0.50, 2.74 - 0.28 * v * (1 - 0.8 * u) - 0.13 * u, -1.80 - 0.62 * u]; }, function (u, v) { return [-1, 2.6, -2]; }, { col: [255, 222, 84], glow: 0.35, gloss: 0.05, g: 11, m: 1, k: function (u) { return u; } });
  }, HUBS);
}

/** What comes after you: tall, blunt and dark, all lamps. */
function buildTruck(q) {
  return Kit.make(q, function (k) {
    var D = [58, 50, 54];
    var i;
    k.box([0, 1.62, 0.9], [1.12, 0.62, 1.75], { col: D, gloss: 0.5 });
    k.box([0, 2.52, -0.1], [1.10, 0.44, 0.95], { col: [48, 42, 46], gloss: 0.5 });
    k.sheet([0, 1], [0, 1], function (u, v) { return [(u * 2 - 1) * 1.02, 2.86 - v * 0.62, 0.88 + v * 0.10]; }, function () { return [0, 2.5, -1]; }, { col: [22, 20, 28], gloss: 1 });
    k.box([0, 1.95, -2.1], [1.16, 0.75, 1.15], { col: [44, 40, 42], gloss: 0.3 });
    k.box([0, 0.95, 0], [0.75, 0.22, 3.0], { col: [30, 28, 30], gloss: 0.2 });
    k.sheet([0, 1], [0, 1], function (u, v) { return [(u * 2 - 1) * 0.74, 2.12 - v * 0.86, 2.665]; }, function () { return [0, 1.7, 0]; }, { paint: 'grille', gloss: 0.6, uv: function (u, v) { return [u, v]; } });
    // Bars across its face, a ram under them, and stacks behind the cab.
    for (i = 0; i < 3; i++) { k.stick([-1.05, 1.18 + i * 0.36, 2.86], [1.05, 1.18 + i * 0.36, 2.86], 0.055, 0.055, { col: [120, 112, 110], gloss: 0.8 }); }
    [-1, 1].forEach(function (s) {
      k.path([[s * 0.92, 0.75, 2.6], [s * 0.96, 1.05, 2.88], [s * 0.90, 2.05, 2.86], [s * 0.86, 2.18, 2.55]], 0.065, { col: [120, 112, 110], gloss: 0.8 });
      k.stick([s * 1.02, 1.9, -0.95], [s * 1.02, 3.35, -0.98], 0.085, 0.085, { col: STEELC, gloss: 1 });
      k.sheet(k.steps(0, 1, 6), [0, 1], function (u, v) { var a = lerp(-1.1, 1.1, u); return [s * lerp(1.02, 1.62, v), 0.86 + Math.cos(a) * 0.98, 1.95 - Math.sin(a) * 0.98]; }, function () { return [s * 1.3, 0.8, 1.95]; }, { col: D, gloss: 0.4 });
      k.sheet(k.steps(0, 1, 6), [0, 1], function (u, v) { var a = lerp(-1.1, 1.1, u); return [s * lerp(1.02, 1.62, v), 0.86 + Math.cos(a) * 0.98, -1.95 - Math.sin(a) * 0.98]; }, function () { return [s * 1.3, 0.8, -1.95]; }, { col: D, gloss: 0.4 });
    });
    k.box([0, 0.92, 2.95], [1.32, 0.24, 0.14], { col: [84, 76, 76], gloss: 0.5 });
    T_HUBS.forEach(function (h, i) { tyre(k, h, 0.82, 0.52, i + 1, 13); });
    function eye(x, y, z, r) {
      k.lathe([x, y, z], 2, [[-0.14, r * 0.4], [-0.04, r * 1.05], [0.03, r * 1.08]], 10, { col: [30, 28, 30], gloss: 0.7 });
      k.sheet([0.02, 1], k.steps(0, 1, 10), function (u, v) { return [x + Math.sin(v * 6.2832) * u * r, y + Math.cos(v * 6.2832) * u * r, z + 0.035]; }, function () { return [x, y, z - 1]; }, { col: [255, 236, 190], glow: 1, gloss: 1 });
    }
    TRUCK_LAMPS.forEach(function (l) { eye(l[0], l[1], l[2], l[3]); });
  }, T_HUBS);
}
var TRUCK_LAMPS = [[-0.90, 3.12, 0.72, 0.15], [-0.54, 3.16, 0.74, 0.15], [-0.18, 3.18, 0.75, 0.15], [0.18, 3.18, 0.75, 0.15], [0.54, 3.16, 0.74, 0.15], [0.90, 3.12, 0.72, 0.15], [-0.84, 1.62, 2.70, 0.19], [0.84, 1.62, 2.70, 0.19]];

/* ---------------- what stands over the road ---------------- */

var WOODC = [196, 172, 146];
function timber(k, a, b, r, o) { k.stick(a, b, r, r * 0.9, Object.assign({ paint: 'wood', col: WOODC, gloss: 0.04, n: 5, uv: function (u, v) { return [u, v * 0.24]; } }, o)); }
function lantern(k, x, y, z) {
  k.ball([x, y, z], [0.20, 0.26, 0.20], { col: [255, 214, 130], glow: 1, gloss: 1, n: 6 });
  k.stick([x, y + 0.24, z], [x, y + 0.42, z], 0.10, 0.03, { col: DARKC });
}
/** A post of two legs and rungs, h tall, at x. */
function trestle(k, x, h, w) {
  timber(k, [x - w, -1, 0], [x - w * 0.4, h, 0], 0.19);
  timber(k, [x + w, -1, 0], [x + w * 0.4, h, 0], 0.19);
  for (var i = 1; i < 4; i++) { var y = h * i / 4; var e = lerp(w, w * 0.4, i / 4) + 0.2; timber(k, [x - e, y, 0.1], [x + e, y, 0.1], 0.11); }
  timber(k, [x - w * 0.95, 0.3, 0.12], [x + w * 0.55, h * 0.52, 0.12], 0.08);
}

/** The boards over a fork's roads, and the chevrons on the nose of the rock that parts them. */
function buildForkSign(slot, nose) {
  return Kit.make(1, function (k) {
    var Y = 6.9;
    if (slot) {
      trestle(k, -13.7, Y + 1.0, 0.5); trestle(k, 13.7, Y + 1.0, 0.5);
      timber(k, [-14, Y + 0.95, 0], [14, Y + 0.95, 0], 0.17); timber(k, [-14, Y - 0.85, 0.05], [14, Y - 0.85, 0.05], 0.13);
      k.board('SHORTCUT', -9.9, Y, -0.16, 3.5, 0.66); k.board('WIDE', 9.9, Y, -0.16, 3.5, 0.66);
      // The middle one is bigger and hangs under the beams: up between the others the driving mirror hid it.
      k.board('SLOT', 0, Y - 2.0, -0.16, 4.9, 0.92);
      timber(k, [-4.2, Y - 1.2, 0.02], [-4.2, Y + 0.95, 0.02], 0.09); timber(k, [4.2, Y - 1.2, 0.02], [4.2, Y + 0.95, 0.02], 0.09);
      [-6.2, 6.2].forEach(function (x) { lantern(k, x, Y + 1.5, 0); });
    } else {
      trestle(k, -12.6, Y + 1.1, 0.5); trestle(k, 13.7, Y + 1.1, 0.5);
      timber(k, [-13, Y + 1.05, 0], [14, Y + 1.05, 0], 0.17); timber(k, [-13, Y - 1.0, 0.05], [14, Y - 1.0, 0.05], 0.13);
      k.board('SHORTCUT', -6.9, Y, -0.16, 4.5, 0.84); k.board('WIDE', 7.6, Y, -0.16, 4.5, 0.84);
      [-12.2, 0.35, 13].forEach(function (x) { lantern(k, x, Y + 1.6, 0); });
    }
    if (nose) {
      (slot ? [-6.5, 6.5] : [0]).forEach(function (x) {
        var z = slot ? 36 : 26;
        var w = slot ? 0.62 : 1.0;
        timber(k, [x - w, -0.6, z + 0.2], [x - w, 2.5, z + 0.2], 0.10); timber(k, [x + w, -0.6, z + 0.2], [x + w, 2.5, z + 0.2], 0.10);
        k.board('arrow', x - w * 0.55, 1.75, z, w * 0.55, 0.52, { flip: true }); k.board('arrow', x + w * 0.55, 1.75, z, w * 0.55, 0.52);
      });
    }
  });
}

function buildGate(n) {
  return Kit.make(1, function (k) {
    var Y = 7.0;
    trestle(k, -13.6, Y + 1.5, 0.6); trestle(k, 13.6, Y + 1.5, 0.6);
    timber(k, [-14.2, Y + 1.4, 0], [14.2, Y + 1.4, 0], 0.19); timber(k, [-14.2, Y - 1.05, 0], [14.2, Y - 1.05, 0], 0.16);
    for (var i = 0; i < 4; i++) {
      var a = 5.4 + i * 2.05;
      [-1, 1].forEach(function (s) { timber(k, [s * a, i & 1 ? Y + 1.4 : Y - 1.05, 0.05], [s * (a + 2.05), i & 1 ? Y - 1.05 : Y + 1.4, 0.05], 0.09); });
    }
    k.board('CHECK', -0.75, Y + 0.18, -0.2, 3.7, 0.92);
    k.board('n' + n, 4.0, Y + 0.18, -0.2, 0.82, 1.1);
    for (i = 0; i < 7; i++) { lantern(k, -12 + i * 4, Y + 1.95, 0); }
    // Bunting, and a strip of chequers down each post.
    [-1, 1].forEach(function (s) {
      k.sheet([0, 1], [0, 1], function (u, v) { return [s * 13.6 + (u - 0.5) * 0.9, 5.2 - v * 3.4, -0.24]; }, function () { return [s * 13.6, 4, 1]; }, { paint: 'chk', gloss: 0.1, glow: 0.2, uv: function (u, v) { return [v, u * 0.5]; } });
    });
    for (i = 0; i < 13; i++) {
      var x = -10.4 + i * 1.7;
      k.facet([[x - 0.42, Y - 1.2, 0], [x + 0.42, Y - 1.2, 0], [x, Y - 2.1, -0.1]], [0, 0, 9], { col: i % 3 === 0 ? [240, 92, 72] : i % 3 === 1 ? CREAMC : [245, 190, 50], g: 11, k: [0, 0, 1], m: (i % 5) / 6, glow: 0.12 });
    }
  });
}

function buildExit() {
  return Kit.make(1, function (k) {
    var Y = 8.2;
    trestle(k, -13.8, Y + 2.2, 0.8); trestle(k, 13.8, Y + 2.2, 0.8);
    timber(k, [-14.6, Y + 2.1, 0], [14.6, Y + 2.1, 0], 0.22); timber(k, [-14.6, Y - 1.4, 0], [14.6, Y - 1.4, 0], 0.2);
    for (var i = 0; i < 8; i++) { k.sheet([0, 1], [0, 1], function (u, v) { return [-13.6 + (i + u) * 3.4, Y + 1.95 - v * 0.0 - v * 3.2, -0.16]; }, function () { return [0, Y, 1]; }, i === 3 || i === 4 ? { col: DARKC, gloss: 0.1 } : { paint: 'chk', gloss: 0.1, glow: 0.35, uv: function (u, v) { return [u * 0.5 + (i & 1) * 0.5, v]; } }); }
    k.board('EXIT', 0, Y + 0.3, -0.34, 3.9, 1.46);
    for (i = 0; i < 9; i++) { lantern(k, -13 + i * 3.25, Y + 2.7, 0); }
    [-1, 1].forEach(function (s) {
      timber(k, [s * 13.8, Y + 2, 0], [s * 13.8, Y + 6.5, 0], 0.09);
      k.sheet([0, 0.3, 0.65, 1], [0, 1], function (u, v) { return [s * 13.8 + 3.4 * u, Y + 6.3 - 1.7 * v, 0]; }, function () { return [0, 0, 9]; }, { paint: 'chk', glow: 0.25, g: 11, k: function (u) { return u * 3; }, uv: function (u, v) { return [u, v]; } });
    });
  });
}

/** What is left of the wagon road: a footbridge slung high from wall to wall. */
function buildSpan() {
  return Kit.make(1, function (k) {
    var L = 24;
    function y(x) { return 15.5 + 4.2 * (x / L) * (x / L); }
    var r = seeded(88);
    for (var i = 0; i < 44; i++) {
      var x = -L + (i + 0.5) * 2 * L / 44;
      if (r() < 0.14) { continue; }
      k.box([x, y(x), 0], [0.42, 0.06, 0.95 + 0.12 * r()], { paint: 'wood', col: WOODC, gloss: 0.04, at: 0.12 * Math.floor(r() * 3) });
    }
    for (var s = -1; s <= 1; s += 2) {
      for (i = 0; i < 16; i++) {
        var a = -L + i * 2 * L / 16, b = a + 2 * L / 16;
        k.stick([a, y(a) - 0.1, s * 0.8], [b, y(b) - 0.1, s * 0.8], 0.07, 0.07, { col: [120, 96, 70], n: 4, gloss: 0 });
        k.stick([a, y(a) + 1.25, s * 1.0], [b, y(b) + 1.25, s * 1.0], 0.045, 0.045, { col: [120, 96, 70], n: 4, gloss: 0 });
        k.stick([a, y(a), s * 0.85], [a, y(a) + 1.25, s * 1.0], 0.03, 0.03, { col: [120, 96, 70], n: 4, gloss: 0 });
      }
    }
  });
}

/** And at a ford, the bents of a bridge that the water took: in pairs along both walls, a few of their beams still up. */
function buildPiers() {
  return Kit.make(1, function (k) {
    var r = seeded(23);
    for (var i = 0; i < 6; i++) {
      var z = -20 + i * 8;
      for (var s = -1; s <= 1; s += 2) {
        var h = 5.6 - 2.6 * r() * r();
        if (r() < 0.12) { continue; }
        timber(k, [s * 13.75, -1.2, z], [s * 13.5, h, z + 0.2 * r()], 0.21);
        timber(k, [s * 15.2, -1.2, z], [s * 14.7, h * 0.95, z], 0.21);
        timber(k, [s * 13.0, h * 0.9, z - 0.25], [s * 16.2, h * 0.88, z - 0.25], 0.17);
        timber(k, [s * 13.7, 1.0, z - 0.25], [s * 15.0, h * 0.8, z - 0.25], 0.10);
        if (r() < 0.72) { timber(k, [s * 13.7, h + 0.15, z - 0.4], [s * 13.7, h - 0.3 * r(), z + 8.2], 0.18); }
      }
    }
    // One stringer still reaches right across.
    timber(k, [-14.6, 5.9, 4], [14.8, 6.5, 4.6], 0.26);
    timber(k, [-14.6, 5.9, 4.9], [3.5, 6.2, 5.0], 0.22);
  });
}
