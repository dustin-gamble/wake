'use strict';

/**
 * The canyon floor as numbers (3.40), nothing drawn: the line it winds along, the two walls, the road, the stream that
 * wanders across it, the rock that splits a fork and the arches overhead. land.js turns this into triangles; the
 * shadows, the wheels, the camera and everything that stands here ask it where the ground is.
 *
 * z runs down the canyon, STRETCH metres of it to a metre of the rower's run. A place across it is `s`: metres to the
 * RIGHT of the racing line as you drive (x = pathX(z) - s; the camera looks up +z, so right is -x). Heights are metres
 * over the stream, which is level.
 *
 * What the rules own (CanyonChaseGame): the buggy's place across, -13..13, and where rock stops it. Its half width is
 * a metre, so at the height of its flanks the rock stands at HARD on both sides, SQUEEZE nearer on the left of a plain
 * fork; a fork's rock is 3 to each side of the line, or two fins 1.5 to each side of 6.5. Those faces are exact. What
 * is higher than a roof may lean in over the road, and what is behind them is scenery.
 */

var STRETCH = 5;
var DZ = 2;                      // metres between rows
var HARD = 14.12;                // the rock at the edge of the floor, at the height of a buggy's flank
var FORK_LEN = 90;
var FORK_RAMP = 12;
var SQUEEZE = 2;
var EXIT_M = 2000;
var EXIT_Z = EXIT_M * STRETCH;
var BEND = 4.2;                  // the canyon of the rules, drawn this much wider so that its bends are seen
var CLIP = 26;                   // buggies and structures only care about rock lower than this

/* What the feed has said so far: runs change the hour, forks arrive as they are decided. */
var rule = { n: -1, forks: [] };

/* ---------------- the line ---------------- */

/** CanyonChaseGame.centreAt, in metres to the right. */
function centreAt(m) { return Math.sin(m / 46) * 9.5 + Math.sin(m / 17) * 3.2; }

var PX0 = -200;
var PXN = Math.ceil((EXIT_Z + 1800) / DZ) + 200;
var PX = new Float64Array(PXN);
(function () {
  for (var i = 0; i < PXN; i++) {
    var z = (i + PX0) * DZ;
    PX[i] = -BEND * centreAt(z / STRETCH) * (1 - smoothstep(EXIT_Z - 260, EXIT_Z + 60, z)) - BEND * centreAt((EXIT_Z - 100) / STRETCH) * smoothstep(EXIT_Z - 260, EXIT_Z + 60, z);
  }
})();
function pxAt(i) { i -= PX0; return PX[i < 0 ? 0 : i >= PXN ? PXN - 1 : i]; }
function pathX(z) {
  var f = z / DZ;
  var i = Math.floor(f);
  var a = pxAt(i);
  return a + (pxAt(i + 1) - a) * (f - i);
}
/** dx/dz of the line, over a stretch long enough to be a heading. */
function pathSlope(z, half) { return (pathX(z + half) - pathX(z - half)) / (2 * half); }

/* ---------------- forks ---------------- */

function forkAt(m) {
  for (var i = 0; i < rule.forks.length; i++) {
    var f = rule.forks[i];
    if (m >= f.start && m <= f.start + FORK_LEN) { return f; }
  }
  return null;
}
/** CanyonChaseGame.forkRamp: 0 outside the rock, 1 from 12 m in. */
function rampAt(f, m) { return clamp(Math.min(m - f.start, f.start + FORK_LEN - m) / FORK_RAMP, 0, 1); }
/** How near a fork is, 1 inside it, 0 from `room` metres of run away. */
function nearFork(m, room) {
  var k = 0;
  for (var i = 0; i < rule.forks.length; i++) {
    var f = rule.forks[i];
    k = Math.max(k, 1 - clamp(Math.max(f.start - m, m - f.start - FORK_LEN) / room, 0, 1));
  }
  return k;
}
/** The middle of a road through a fork, metres off the line: 0 left, 1 right, 2 the slot. (CanyonChaseGame.roadCentre) */
function laneOf(f, road) {
  if (road === 2) { return 0; }
  var edge = f.slot ? 9 : 4;
  return road === 0 ? -((f.slot ? 13 : 11) + edge) / 2 : (13 + edge) / 2;
}

/* ---------------- the stream ---------------- */

/* Where it changes sides: that is a ford. */
var FORDS = [];
(function () {
  var r = seeded(414);
  var z = 175;
  while (z < EXIT_Z + 600) {
    FORDS.push(z);
    z += 300 + 330 * r();
  }
})();
function streamAt(z) {
  var side = -1;
  for (var j = 0; j < FORDS.length && z > FORDS[j] - 40; j++) {
    side = lerp(side, j & 1 ? -1 : 1, smoothstep(FORDS[j] - 27, FORDS[j] + 27, z));
  }
  return side * 9.4 + 1.5 * Math.sin(z / 31) * (1 - Math.abs(side) * 0.4) + 0.8 * Math.sin(z / 13.7);
}
/** Half its width, 0 where it runs under the sand: in a fork, and here and there. */
function streamHalf(z) {
  var w = 2.1 + 1.3 * vnoise(z / 44, 7.5);
  return w * (1 - nearFork(z / STRETCH, 14)) * smoothstep(0.26, 0.40, vnoise(z / 210, 15.5)) * (1 - smoothstep(EXIT_Z - 180, EXIT_Z - 60, z));
}

/* ---------------- rows ---------------- */

var FS = [-1, -0.88, -0.74, -0.60, -0.47, -0.35, -0.24, -0.13, 0, 0.13, 0.24, 0.35, 0.47, 0.60, 0.74, 0.88, 1];   // the floor's columns, of its half width
var NF = FS.length;
var NW = 23;                     // columns of a wall, foot to rim
var NP = 12;                     // of a fin, over the top of it
var NG = 27;                     // heights the walls are kept at for the shadows
var GH = 5;
var RING = 900;
var rowKey = new Int32Array(RING).fill(-99999);
var rowFH = new Float32Array(RING * NF);      // the ground
var rowFX = new Float32Array(RING * NF);
var rowWS = [new Float32Array(RING * NW), new Float32Array(RING * NW)];
var rowWH = [new Float32Array(RING * NW), new Float32Array(RING * NW)];
var rowG = [new Float32Array(RING * NG), new Float32Array(RING * NG)];
var rowPS = [new Float32Array(RING * NP), new Float32Array(RING * NP)];
var rowPH = [new Float32Array(RING * NP), new Float32Array(RING * NP)];
var rowPN = new Uint8Array(RING);             // fins in this row
var rowSW = new Float32Array(RING);           // the stream's middle
var rowSH = new Float32Array(RING);           // and half width
var rowSE = [new Float32Array(RING), new Float32Array(RING)];   // from its middle to the water's edge, left and right; under 0 where it is dry
var rowBK = [new Float32Array(RING), new Float32Array(RING)];   // how much of a bench there is, each side
var rowBD = [new Float32Array(RING), new Float32Array(RING)];
var rowOut = new Float32Array(RING);          // 0 in the canyon .. 1 out in the open past its end

function clearRows() { rowKey.fill(-99999); }

/* Heights up the two cliffs, as parts of each. */
var UP1 = [0.13, 0.27, 0.42, 0.57, 0.72, 0.86, 1];
var UP2 = [0.16, 0.36, 0.58, 0.80, 1];

/** Where the ground lies at s, before the walls have their say. */
/** The ground with no stream in it. */
function bankRaw(s, z, half) {
  var bank = 0.34 + 1.9 * Math.pow(vnoise(z / 88, 21.5), 2) + 0.35 * vnoise(z / 23, 27.5);
  bank *= 1 - 0.55 * nearFork(z / STRETCH, 10);
  var g = bank + 0.30 * (vnoise(z / 9, s / 6 + 31) - 0.5) + 0.07 * Math.sin(z * 0.55 + s * 0.1) * vnoise(z / 40, 35.5);
  // Up against the walls lies what has come off them.
  return g + 0.75 * smoothstep(half - 3.6, half, Math.abs(s)) * (0.4 + vnoise(z / 14, s > 0 ? 41.5 : 44.5));
}
function bedOf(sh) { return -0.42 * smoothstep(0.1, 1.6, sh); }
function groundRaw(s, z, sw, sh, half) {
  var g = bankRaw(s, z, half);
  return sh > 0.05 ? lerp(bedOf(sh), g, smoothstep(sh * 0.72, sh + 3.0, Math.abs(s - sw))) : g;
}
/**
 * How far from the stream's middle the ground comes up through the water, on one side. The ground's own columns are 1.7 m
 * apart, and a stream crossing them on the slant would have an edge like a saw: distance to this one is a straight line
 * between any two columns, so what is painted by it is smooth however coarse the ground.
 */
function shoreOf(side, z, sw, sh, half) {
  var g = Math.max(0.05, bankRaw(clamp(sw + side * (sh * 0.85 + 1.4), -half, half), z, half));
  var bed = bedOf(sh);
  var x = 0.5 - Math.sin(Math.asin(1 - 2 * bed / (bed - g)) / 3);
  return sh * 0.72 + x * (sh * 0.28 + 3.0) - 2.2 * (1 - smoothstep(0.1, 1.3, sh));
}

/** One wall at a row: its places out and up, foot to rim. side 0 left, 1 right. */
function wallRow(q, side, z, m) {
  var o = q * NW;
  var S = rowWS[side];
  var H = rowWH[side];
  var sd = side ? 500 : 100;
  var f = forkAt(m);
  var base = HARD - (f && !f.slot && side === 0 ? SQUEEZE * rampAt(f, m) : 0);
  var g0 = rowFH[q * NF + (side ? NF - 1 : 0)];
  var nf = nearFork(m, 30);
  // A bench: the rock at the road's edge is only a step, and the wall stands well back behind it, so the sun gets in.
  var bk = smoothstep(0.40, 0.60, vnoise(z / 165, sd + 1.5) + (side ? -0.09 : 0.10) + 0.22 * smoothstep(-60, 90, -z + 160));
  bk = Math.max(bk * (1 - nf * (side ? 0.75 : 0.35)), rowOut[q]);
  rowBK[side][q] = bk;
  var deep = (24 + 44 * vnoise(z / 120, sd + 2.5)) + rowOut[q] * 240;
  rowBD[side][q] = deep;
  var lip = 1.9 + 3.6 * vnoise(z / 37, sd + 3.5) + 0.8 * vnoise(z / 7, sd + 4.5);
  lip = lerp(lip, 1.2 + 0.7 * vnoise(z / 11, sd + 4.5), rowOut[q]);
  var tall = 27 + 24 * vnoise(z / 150, sd + 5.5);
  var top = tall + 34 + 40 * vnoise(z / 190, sd + 6.5);
  // Blocks and buttresses: the plan of the face, in steps as rock breaks and not in waves.
  var n1 = vnoise(z / 26, sd + 7.5);
  var butt = (Math.floor(n1 * 5 + 0.35 * vnoise(z / 4.3, sd + 8.5)) / 5 + 0.25 * n1) * 5.2;
  var rough = 0.5 * (vnoise(z / 5.1, sd + 9.5) - 0.5);
  // The foot: exactly where the rules have it.
  S[o] = base - 0.45; H[o] = g0 - 0.55;
  S[o + 1] = base; H[o + 1] = g0 + 0.45;
  S[o + 2] = base + 0.02; H[o + 2] = g0 + 1.35;
  S[o + 3] = base + 0.25 + 0.5 * vnoise(z / 6, sd + 11.5); H[o + 3] = g0 + 1.35 + (lip - 1.35) * 0.55;
  // Bench, or face: the same four columns do for either.
  var e4 = base + 0.55 + 0.9 * vnoise(z / 8, sd + 12.5);
  var back = base + deep;
  S[o + 4] = e4; H[o + 4] = g0 + lip;
  S[o + 5] = lerp(e4 + 0.12, base + 3 + 3 * vnoise(z / 9, sd + 13.5), bk); H[o + 5] = g0 + lerp(lip + 1.2, lip + 0.35, bk);
  S[o + 6] = lerp(e4 + 0.2, base + deep * 0.52, bk); H[o + 6] = g0 + lerp(lip + 2.5, lip + 0.8 + deep * 0.05 + 2.2 * vnoise(z / 21, sd + 14.5), bk);
  S[o + 7] = lerp(e4 + 0.3, back, bk); H[o + 7] = g0 + lerp(lip + 3.8, lip + 5 + deep * 0.20 + 4 * vnoise(z / 17, sd + 15.5), bk);
  // The lower cliff. Where it stands at the road's edge it may be cut away under, and lean out overhead.
  var at = S[o + 7];
  var from = H[o + 7];
  var lean = (vnoise(z / 47, sd + 16.5) - 0.40) * (1 - bk);
  var bay = smoothstep(0.62, 0.80, vnoise(z / 58, sd + 17.5));     // an alcove, eaten back under a brow
  for (var k = 0; k < 7; k++) {
    var u = UP1[k];
    var y = lerp(from, Math.max(from + 12, tall), u);
    var brow = Math.sin(Math.min(1, u * 1.15) * Math.PI);
    var x = at + butt * smoothstep(0, 0.30, u) * (0.45 + 0.55 * bk) + rough * (1 + u) + 1.3 * (vnoise(z / 10, y / 7 + sd) - 0.5)
      - lean * 13 * u * u + bay * brow * (4 + 5 * bk) - bay * 2.2 * smoothstep(0.75, 1, u);
    if (y > 5) { x = Math.max(x, base - 5.6 * smoothstep(5, 15, y)); } else { x = Math.max(x, base + 0.3); }
    S[o + 8 + k] = x;
    H[o + 8 + k] = y + (k < 6 ? 0.9 * (vnoise(z / 9, k * 3.1 + sd) - 0.5) : 0);
  }
  var e = S[o + 14];
  // A shelf, and the upper cliff.
  var shelf = 5 + 17 * vnoise(z / 75, sd + 18.5);
  S[o + 15] = e + shelf; H[o + 15] = H[o + 14] + 1.5 + shelf * 0.22;
  for (k = 0; k < 5; k++) {
    u = UP2[k];
    y = lerp(H[o + 15], Math.max(H[o + 15] + 14, top), u);
    S[o + 16 + k] = e + shelf + butt * 0.9 * (1 - 0.3 * u) + 2.4 * (vnoise(z / 13, y / 9 + sd + 50) - 0.5) + u * 2.5;
    H[o + 16 + k] = y;
  }
  S[o + 21] = S[o + 20] + 13; H[o + 21] = H[o + 20] + 1.5 * vnoise(z / 20, sd + 19.5);
  S[o + 22] = S[o + 20] + 80; H[o + 22] = H[o + 20] - 3;
  if (rowOut[q] > 0) {
    // Past the end the walls fall away to low country.
    var w = rowOut[q];
    for (k = 8; k < NW; k++) { H[o + k] = lerp(H[o + k], H[o + 7] + (k - 7) * 0.45, w); S[o + k] = lerp(S[o + k], S[o + 7] + (k - 7) * 30, w); }
  }
  // For the shadows: how far out the rock is at each height.
  var G = rowG[side];
  var gi = q * NG;
  k = 0;
  for (var g = 0; g < NG; g++) {
    y = g * GH + 1;
    while (k < NW - 2 && H[o + k + 1] < y) { k++; }
    G[gi + g] = H[o + k + 1] < y ? 999 : S[o + k] + (S[o + k + 1] - S[o + k]) * clamp((y - H[o + k]) / Math.max(0.01, H[o + k + 1] - H[o + k]), 0, 1);
  }
}

/** One fin of a fork's rock: up its left side, over, and down its right. */
function finRow(q, b, z, f, r) {
  var c = f.slot ? (b ? 6.5 : -6.5) : 0;
  var hw = Math.max(0.05, (f.slot ? 1.5 : 3) * r);
  var S = rowPS[b];
  var H = rowPH[b];
  var o = q * NP;
  var sd = 900 + b * 40 + f.start;
  var g0 = groundNow(q, c - hw);
  var g1 = groundNow(q, c + hw);
  var tall = (3.4 + 15 * Math.pow(vnoise(z / 46, sd), 1.2) + (f.slot ? 6 : 9) * vnoise(z / 17, sd + 1.5)) * smoothstep(0, 0.55, r) + 1.6 * smoothstep(0, 0.12, r);
  var n = function (k) { return (vnoise(z / 5.7, sd + k * 2.3) - 0.5) * hw * 0.5; };
  var y0 = Math.min(g0, g1) - 0.5;
  S[o] = c - hw - 0.35; H[o] = y0;
  S[o + 1] = c - hw; H[o + 1] = g0 + 0.4;
  S[o + 2] = c - hw * 0.99; H[o + 2] = g0 + Math.min(1.6, tall * 0.4);
  S[o + 3] = c - hw * 0.98 + n(3); H[o + 3] = g0 + tall * 0.45;
  S[o + 4] = c - hw * 0.80 + n(4); H[o + 4] = g0 + tall * 0.78;
  S[o + 5] = c - hw * 0.45 + n(5) * 0.6; H[o + 5] = g0 + tall;
  S[o + 6] = c + hw * 0.42 + n(6) * 0.6; H[o + 6] = g1 + tall * (0.90 + 0.12 * vnoise(z / 6, sd + 9));
  S[o + 7] = c + hw * 0.82 + n(7); H[o + 7] = g1 + tall * 0.72;
  S[o + 8] = c + hw * 0.98 + n(8); H[o + 8] = g1 + tall * 0.42;
  S[o + 9] = c + hw * 0.99; H[o + 9] = g1 + Math.min(1.6, tall * 0.4);
  S[o + 10] = c + hw; H[o + 10] = g1 + 0.4;
  S[o + 11] = c + hw + 0.35; H[o + 11] = y0;
}

function row(i) {
  var q = ((i % RING) + RING) % RING;
  if (rowKey[q] === i) { return q; }
  rowKey[q] = i;
  var z = i * DZ;
  var m = z / STRETCH;
  rowOut[q] = smoothstep(EXIT_Z - 40, EXIT_Z + 150, z);
  var sw = rowSW[q] = streamAt(z);
  var sh = rowSH[q] = streamHalf(z);
  var f = forkAt(m);
  var left = HARD - (f && !f.slot ? SQUEEZE * rampAt(f, m) : 0);
  for (var c = 0; c < NF; c++) {
    var s = FS[c] * (FS[c] < 0 ? left : HARD);
    rowFX[q * NF + c] = s;
    rowFH[q * NF + c] = groundRaw(s, z, sw, sh, FS[c] < 0 ? left : HARD);
  }
  rowSE[0][q] = shoreOf(-1, z, sw, sh, left);
  rowSE[1][q] = shoreOf(1, z, sw, sh, HARD);
  wallRow(q, 0, z, m);
  wallRow(q, 1, z, m);
  rowPN[q] = 0;
  if (f) {
    var r = rampAt(f, m);
    if (r > 0.004) {
      rowPN[q] = f.slot ? 2 : 1;
      finRow(q, 0, z, f, r);
      if (f.slot) { finRow(q, 1, z, f, r); }
    }
  }
  return q;
}

/** How far s is from the water's edge in a row that is made: over 0 on the sand, under 0 in the stream. */
function shoreNow(q, s) {
  var d = s - rowSW[q];
  return d < 0 ? -d - rowSE[0][q] : d - rowSE[1][q];
}
/** The ground at s in a row that is made. */
function groundNow(q, s) {
  var o = q * NF;
  if (s <= rowFX[o]) { return rowFH[o]; }
  for (var c = 1; c < NF; c++) {
    if (s <= rowFX[o + c]) {
      var w = rowFX[o + c] - rowFX[o + c - 1];
      return rowFH[o + c - 1] + (rowFH[o + c] - rowFH[o + c - 1]) * (s - rowFX[o + c - 1]) / w;
    }
  }
  return rowFH[o + NF - 1];
}
/** And on a bench beside the road, up to where the wall begins. */
function benchNow(q, s) {
  var side = s > 0 ? 1 : 0;
  var a = Math.abs(s);
  var o = q * NW;
  if (a < rowWS[side][o + 4]) { return groundNow(q, s); }
  for (var k = 4; k < 7; k++) {
    var p = rowWS[side][o + k];
    var n = rowWS[side][o + k + 1];
    if (a <= n && n > p) { return rowWH[side][o + k] + (rowWH[side][o + k + 1] - rowWH[side][o + k]) * (a - p) / (n - p); }
  }
  return rowWH[side][o + 7];
}
function groundAt(s, z) {
  var f = z / DZ;
  var i = Math.floor(f);
  var a = groundNow(row(i), s);
  return a + (groundNow(row(i + 1), s) - a) * (f - i);
}
/** How deep the water is at s, 0 on dry ground. */
function waterAt(s, z) {
  var q = row(Math.round(z / DZ));
  return rowSH[q] > 0.4 && Math.abs(s - rowSW[q]) < rowSH[q] + 1.6 ? Math.max(0, -groundAt(s, z)) : 0;
}

/* ---------------- arches ---------------- */

/*
 * Rock across the road: a bow from wall to wall, y over the crown's underside, w its half width down the canyon, t how
 * thick. Between the gates and clear of them; a fork may come under one, and is the better for it.
 */
var ARCHES = [{ m: 74, y: 13.5, w: 5, t: 3.2, a: 0.5 }, { m: 316, y: 15.5, w: 8, t: 4.4, a: -0.4 }, { m: 545, y: 12.5, w: 4.2, t: 2.8, a: 0.9 }, { m: 720, y: 17, w: 10, t: 5, a: 0 }, { m: 985, y: 13, w: 5.5, t: 3.4, a: -0.8 },
  { m: 1290, y: 15, w: 7, t: 4, a: 0.5 }, { m: 1500, y: 12.5, w: 4.6, t: 3, a: -0.3 }, { m: 1770, y: 16, w: 9, t: 4.6, a: 0.3 }, { m: 1905, y: 13, w: 4.4, t: 2.9, a: -0.7 }];
/** The middle of an arch's rock at s: how high, and how thick there. */
var bowY = 0;
var bowT = 0;
var bowW = 0;
var bowZ = 0;
function bowAt(A, s) {
  var u = s / 21;
  bowT = A.t * (0.5 + 0.75 * Math.pow(Math.abs(u), 1.6));
  bowY = A.y + bowT - Math.pow(Math.abs(u), 2.3) * (A.y - 2) + 1.2 * (vnoise(s / 5 + A.m, 3.5) - 0.5);
  bowW = A.w * (0.75 + 0.9 * u * u);
  bowZ = A.m * STRETCH + A.a * s * 0.6;
}

/* ---------------- shadows ---------------- */

/** Metres of air between a point and the nearest rock, about; below 0 inside it. */
function airAt(x, y, z) {
  var f = z / DZ;
  var i = Math.floor(f);
  f -= i;
  var a = airRow(row(i), pxAt(i) - x, y);
  if (f > 0.02 && f < 0.98) { a += (airRow(row(i + 1), pxAt(i + 1) - x, y) - a) * f; }
  if (y < 27) {
    var s = pathX(z) - x;
    for (var k = 0; k < ARCHES.length; k++) {
      var A = ARCHES[k];
      if (Math.abs(z - A.m * STRETCH) > 34) { continue; }
      bowAt(A, clamp(s, -20, 20));
      a = Math.min(a, Math.max(Math.abs(y - bowY) - bowT, Math.abs(z - bowZ) - bowW));
    }
  }
  return a;
}
function airRow(q, s, y) {
  if (y > NG * GH - 6) { return 30; }
  var g = clamp((y - 1) / GH, 0, NG - 1.001);
  var gi = Math.floor(g);
  g -= gi;
  var G = rowG[s > 0 ? 1 : 0];
  var a = Math.min(300, G[q * NG + gi]);
  a += (Math.min(300, G[q * NG + gi + 1]) - a) * g - Math.abs(s);
  for (var b = 0; b < rowPN[q]; b++) {
    var o = q * NP;
    var H = rowPH[b];
    var S = rowPS[b];
    a = Math.min(a, Math.max(S[o + 1] - s, s - S[o + 10], y - Math.max(H[o + 5], H[o + 6]) + 1.2));
  }
  return a;
}

/** Does the light along `d` reach (x, y, z)? 0 no .. 1 yes, soft by how far off the edge is. */
function sunAt(x, y, z, d) {
  if (d[1] < 0.02) { return 0; }
  var t = 1.6;
  var lit = 1;
  for (var i = 0; i < 26 && t < 420; i++) {
    var yy = y + d[1] * t;
    if (yy > 124) { break; }
    var a = airAt(x + d[0] * t, yy, z + d[2] * t);
    var l = 0.5 + a / (0.7 + t * 0.05);
    if (l < lit) { lit = l; }
    if (lit <= 0) { return i < 1 ? 0.3 : 0; }
    t += Math.max(1.6 + t * 0.09, Math.min(a * 0.7, 30));
  }
  return lit;
}
