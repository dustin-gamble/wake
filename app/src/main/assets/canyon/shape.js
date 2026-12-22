'use strict';

/**
 * Where the rock is (3.39). The canyon as numbers, nothing drawn: the line it winds along, its walls
 * bed by bed, the river, the ledge that climbs under the flight line, and the great slabs the rules
 * put across it. land.js turns this into triangles; the camera, the shadows, the plane and everything
 * that lives here ask it where the ground is.
 *
 * z runs down the canyon, STRETCH metres of it to a metre of the rower's run. A place across it is `s`:
 * metres to the RIGHT of the flight line as you fly (x = pathX(z) - s; the camera looks up +z, so right
 * is -x). Heights are metres over the river. The canyon is worked out a row every DZ metres and kept
 * in a ring, because the shadows look a long way up it.
 *
 * What the rules own, and this file must repeat exactly (CanyonFlightGame.corridor): over |s| < 10 the
 * floor stands at floorY(z) and the roof at roofY(z), and a fork's rock fills its bands, to within a
 * metre and never outside them. Everything else is scenery and may be anywhere.
 */

var STRETCH = 8;
var LOW = 14;                    // metres over the river at height 0
var SPAN = 90;                   // and from there up to height 1
var DZ = 4.8;
var EXIT_Z = 2000 * STRETCH;
var FORK_LEN = 170;
var NARROW_AT = 150;
var NARROW_OVER = 1800;

function heightOf(alt) { return LOW + SPAN * alt; }

/* ---------------- the line ---------------- */

var PX0 = -220;                  // first row of the table
var PXN = 4100;
var PX = new Float64Array(PXN);

(function () {
  for (var i = 0; i < PXN; i++) {
    var z = (i + PX0) * DZ;
    var k = smoothstep(-250, 420, z) * (1 - smoothstep(14700, 15600, z));
    var a = 66 + 44 * vnoise(z / 1900, 3.7);
    var b = 14 + 20 * vnoise(z / 1300, 8.1);
    PX[i] = k * (a * Math.sin(z / 218 + 1.1 * Math.sin(z / 1210 + 0.6)) + b * Math.sin(z / 97 + 2.0 * Math.sin(z / 700)));
  }
})();

function pathX(z) {
  var f = z / DZ - PX0;
  var i = Math.floor(f);
  if (i < 0) { return PX[0]; }
  if (i >= PXN - 1) { return PX[PXN - 1]; }
  return PX[i] + (PX[i + 1] - PX[i]) * (f - i);
}

/** dx/dz of the line, over a stretch long enough to be a heading and not a wiggle. */
function pathSlope(z, half) {
  return (pathX(z + half) - pathX(z - half)) / (2 * half);
}

/* ---------------- what the rules say ---------------- */

var rule = { c: [-0.21, 0.31, 1.21, 0.90], forks: [], key: '' };

function narrowAt(m) { return clamp((m - NARROW_AT) / NARROW_OVER, 0, 1); }
function floorAlt(m) { return lerp(rule.c[0], rule.c[1], narrowAt(m)); }
function roofAlt(m) { return lerp(rule.c[2], rule.c[3], narrowAt(m)); }
function floorY(z) { return heightOf(floorAlt(z / STRETCH)); }
function roofY(z) { return heightOf(roofAlt(z / STRETCH)); }

function forkAt(m) {
  for (var i = 0; i < rule.forks.length; i++) {
    var f = rule.forks[i];
    if (m >= f.start && m <= f.start + FORK_LEN) {
      return f;
    }
  }
  return null;
}

// A fork's rock grows out of the right wall this many metres of run before the rules put any over the line.
var LEAD = 10;

/** The fork's rock at m: fills lo/hi (heights 0..1) and says how many bands there are. */
var bandLo = [0, 0];
var bandHi = [0, 0];
function bandsAt(f, m) {
  var ramp = clamp(Math.min(m - f.start, f.start + FORK_LEN - m) / 25, 0, 1);
  var lo = Math.max(floorAlt(m), 0);
  var hi = Math.min(roofAlt(m), 1);
  var mid = (lo + hi) / 2;
  var span = hi - lo;
  if (f.slot) {
    var off = span * 0.125;
    var h2 = span * 0.062 * ramp;
    bandLo[0] = mid - off - h2;
    bandHi[0] = mid - off + h2;
    bandLo[1] = mid + off - h2;
    bandHi[1] = mid + off + h2;
    return 2;
  }
  var h = span * 0.13 * ramp;
  bandLo[0] = mid - h;
  bandHi[0] = mid + h;
  return 1;
}

/* ---------------- the beds ---------------- */

/*
 * The walls, bed on bed: foot and top (m), how far the bed's top stands back from its foot, and what it
 * is: 0 cliff, 1 slope, 2 ledges. gen_rock.py paints the same beds at the same heights.
 */
var BEDS = [
  { a: 5, b: 24, run: 27, k: 1 },
  { a: 24, b: 58, run: 2.6, k: 0 },
  { a: 58, b: 68, run: 9, k: 2 },
  { a: 68, b: 88, run: 2.0, k: 0 },
  { a: 88, b: 102, run: 17, k: 1 },
  { a: 102, b: 150, run: 2.8, k: 0 },
  { a: 150, b: 174, run: 17, k: 2 },
  { a: 174, b: 200, run: 1.6, k: 0 },
  { a: 200, b: 222, run: 15, k: 2 },
  { a: 222, b: 238, run: 1.4, k: 0 }
];

// Columns up a wall: bed, how far up it, how far back. Pairs close together keep an edge an edge.
var WCOL = [];
(function () {
  function add(b, f, r) { WCOL.push({ b: b, f: f, r: r }); }
  for (var b = 0; b < BEDS.length; b++) {
    var k = BEDS[b].k;
    if (k === 0) {
      var tall = BEDS[b].b - BEDS[b].a;
      add(b, 0, 0);
      if (tall > 40) { add(b, 0.10, 0.02); add(b, 0.28, 0.08); add(b, 0.50, 0.18); add(b, 0.72, 0.30); add(b, 0.88, 0.40); }
      else if (tall > 22) { add(b, 0.16, 0.05); add(b, 0.50, 0.20); add(b, 0.82, 0.38); }
      else { add(b, 0.5, 0.25); }
      add(b, 0.965, 0.55); add(b, 1, 1);
    } else if (k === 1) {
      add(b, 0.06, 0.08); add(b, 0.45, 0.48); add(b, 0.96, 0.97);
    } else {
      add(b, 0.03, 0.30); add(b, 0.42, 0.36); add(b, 0.46, 0.66); add(b, 0.93, 0.72);
    }
  }
})();
var NW = WCOL.length;            // columns on the rock of one wall
var RIM_OUT = [40, 150, 700];    // how far behind the rim each of these stands (m)
var NR = 3;                      // and out over the top of it
var NF = 21;                     // columns of floor between the two walls: 0-9 to the river and over it, 10-19 the fin, 20 the right wall's foot
var NG = 32;                     // the shadow test's heights, GH metres apart
var GH = 8;

/* ---------------- rows ---------------- */

var RING = 512;
var rowKey = new Int32Array(RING).fill(-99999);
var rowS = [new Float32Array(RING * (NW + NR)), new Float32Array(RING * (NW + NR))];   // left and right wall
var rowH = [new Float32Array(RING * (NW + NR)), new Float32Array(RING * (NW + NR))];
var rowFS = new Float32Array(RING * NF);
var rowFH = new Float32Array(RING * NF);
var rowV = [new Float32Array(RING * (NW + NR)), new Float32Array(RING * (NW + NR))];   // how far the beds have wandered here (m)
var rowG = [new Float32Array(RING * NG), new Float32Array(RING * NG)];                  // wall by height
var rowRim = [new Float32Array(RING), new Float32Array(RING)];
var rowRC = new Float32Array(RING);         // the river's middle and half width
var rowRW = new Float32Array(RING);
var rowBench = new Float32Array(RING);      // the fin's left and right edge, the floor of the dry gulch beyond it, and how much of a fin it is
var rowBenR = new Float32Array(RING);
var rowGul = new Float32Array(RING);
var rowBK = new Float32Array(RING);
var rowDip = new Float32Array(RING);
var NSL = 4;                                // slabs a row can carry: two of a fork, the roof from the right wall, the roof from the left
var NSC = 21;                               // points round one; the last is the first again
var rowSN = new Uint8Array(RING * NSL);     // is there one
var rowSS = new Float32Array(RING * NSL * NSC);
var rowSH = new Float32Array(RING * NSL * NSC);
var rowSB = new Float32Array(RING * NSL);   // its underside, top and lip, for shadows and the camera
var rowST = new Float32Array(RING * NSL);
var rowSL = new Float32Array(RING * NSL);
var rowSR = new Float32Array(RING * NSL);   // and where it ends on the side of its own wall
var SLAB_SIDE = [1, 1, 1, -1];              // which wall it springs from: 1 the right

function clearRows() { rowKey.fill(-99999); }

/** 0..1..0 over a half width w, flat in the middle. */
function hump(d, w, flat) {
  d = Math.abs(d) / w;
  return 1 - smoothstep(flat, 1, d);
}

/* Things placed along the walls once and for all: side canyons, alcoves. side 0 left, 1 right. */
var gulches = [[], []];
var alcoves = [[], []];
(function () {
  for (var side = 0; side < 2; side++) {
    var r = seeded(911 + side * 77);
    var z = 420 + side * 330;
    while (z < 15300) {
      gulches[side].push({ z: z, w: 34 + 34 * r(), d: 70 + 90 * r(), up: r() < 0.35 ? 88 : -30 });
      z += 430 + 620 * r();
    }
    z = 160 + side * 90;
    while (z < 15800) {
      var b = r() < 0.72 ? 5 : r() < 0.5 ? 3 : 1;
      alcoves[side].push({ z: z, w: (b === 5 ? 20 : 13) + 18 * r(), d: 7 + 11 * r(), b: b });
      z += 120 + 300 * r();
    }
  }
})();

function near(list, z, reach) {
  // The lists are short and in order; rows come in order too, but the shadows jump about.
  var lo = 0;
  var hi = list.length;
  while (lo < hi) {
    var m = (lo + hi) >> 1;
    if (list[m].z < z - reach) { lo = m + 1; } else { hi = m; }
  }
  return lo;
}

function dipAt(z) { return 5 * Math.sin(z / 1700 + 1) + 2.5 * Math.sin(z / 530); }

/** Which bed's top the wall stops at here. The left side comes down as the day goes, and lets the sun in. */
function rimBed(side, z) {
  roofAt(z);
  var n = vnoise(z / 240, 40.5 + side * 9) * 0.7 + vnoise(z / 71, 71.5 + side * 5) * 0.3;
  var m = z / STRETCH;
  if (side === 0) {
    var e = lerp(8.4, 5.6, smoothstep(250, 900, m)) - 1.9 * smoothstep(1000, 1330, m);
    // It has to stand higher than a roof that springs from it.
    // Toward evening it is down almost to the fin in places, and the last sun comes in flat across the gorge.
    e -= 1.5 * smoothstep(1480, 1640, m);
    return clamp(Math.round(lerp(e + (n - 0.5) * 5.4, 5.6 + n * 1.6, roofL)), roofL > 0.02 ? 5 : m > 1540 ? 2 : 3, 9);
  }
  // Across from a roof on the left the right wall is low, and the sky comes in over it.
  return clamp(Math.round(lerp(8.3 + (n - 0.5) * 6.5, 3.6 + n * 1.8, roofL * (1 - roofR))), roofR > 0.02 ? 6 : 4, 9);
}

/** How far out from the line bed b's foot stands. */
var bedOff = new Float32Array(BEDS.length + 1);
var bedLift = new Float32Array(BEDS.length + 1);      // each bed's foot is a little higher or lower than the book says
function wallRow(side, z, guard) {
  var sd = side * 31.7;
  var m = z / STRETCH;
  var late = smoothstep(560, 900, m);
  var out = smoothstep(EXIT_Z - 260, EXIT_Z + 520, z);
  var base = side === 0 ? 79 + 11 * late + 22 * (vnoise(z / 330, 5.5) - 0.5) : 63 + 20 * (vnoise(z / 290, 12.5) - 0.5);
  base += out * out * (side === 0 ? 900 : 700) + 60 * out;
  var g = 0;
  var gUp = -30;
  var L = gulches[side];
  for (var i = near(L, z, 90); i < L.length && L[i].z < z + 90; i++) {
    var h = hump(z - L[i].z, L[i].w, 0.45) * L[i].d;
    if (h > g) { g = h; gUp = L[i].up; }
  }
  g *= 1 - guard;
  var prev = 0;
  for (var b = 0; b < BEDS.length; b++) {
    var up = b / 9;
    // Rock stands out in sharp noses and is worn back between them in round bays: folded noise.
    var d = (Math.abs(vnoise(z / 116, b * 0.30 + sd) - 0.5) * 2.4 - 0.55) * (17 + 30 * up)
      + (Math.abs(vnoise(z / 43, b * 0.55 + sd + 50) - 0.5) * 2.4 - 0.55) * (11 + 9 * up)
      + (vnoise(z / 17, b * 1.13 + sd + 90) - 0.5) * 5;
    // Joints: a cleft here and there, a row or two wide, worn back by the water that falls down it.
    var c = vnoise(z / 11.5, b * 0.21 + sd + 140);
    if (c > 0.74) { d += (c - 0.74) * 30 * (BEDS[b].k === 0 ? 1 : 0.4); }
    // The upper beds stand back in places, as a second canyon wall on top of the first.
    if (b >= 6) { d += 70 * smoothstep(0.60, 0.80, vnoise(z / 190, sd + 200)) * (side === 1 ? 1 : 0.6); }
    if (BEDS[b].a >= gUp) { d += g * (0.75 + 0.25 * up); }
    bedOff[b] = b === 0 ? d * 0.7 : Math.max(prev - 2.2, d + BEDSTAND[b]);
    prev = bedOff[b] + BEDS[b].run;
  }
  for (b = 0; b < BEDS.length; b++) { bedOff[b] += base; }
  for (b = 1; b <= BEDS.length; b++) { bedLift[b] = 14 * (vnoise(z / 260, b * 1.9 + sd + 300) - 0.5) + 1.2 * (vnoise(z / 37, b * 2.3 + sd + 340) - 0.5); }
  bedLift[0] = 0;
}
// Where each bed would stand with no noise at all: the runs of those below it.
var BEDSTAND = (function () {
  var a = [];
  var s = -27;
  for (var b = 0; b < BEDS.length; b++) { a.push(s); s += BEDS[b].run; }
  return a;
})();

/** Makes row i and says where in the ring it lives. */
function row(i) {
  var q = ((i % RING) + RING) % RING;
  if (rowKey[q] !== i) {
    rowKey[q] = i;
    makeRow(i, q);
  }
  return q;
}

function makeRow(i, q) {
  var z = i * DZ;
  var m = z / STRETCH;
  var n = NW + NR;
  var dip = dipAt(z);
  var F = floorY(z);
  var bk = smoothstep(6, 15, F) * (1 - smoothstep(EXIT_Z + 20, EXIT_Z + 160, z));
  var fork = forkAt(m);
  var reach = fork || forkAt(m + LEAD) || forkAt(m - LEAD);
  roofAt(z);
  var roofK = roofOn;
  var guard = Math.max(reach ? 1 : 0, roofR > 0 ? 1 : 0);
  var guardL = roofL > 0 ? 1 : 0;
  rowDip[q] = dip;
  rowBK[q] = bk;
  for (var side = 0; side < 2; side++) {
    wallRow(side, z, side === 1 ? guard : guardL);
    var rim = rimBed(side, z);
    var rimH = BEDS[rim].b + bedLift[rim + 1] + dip + 2 * (vnoise(z / 23, 7 + side) - 0.5);
    rowRim[side][q] = rimH;
    var o = q * n;
    var S = rowS[side];
    var H = rowH[side];
    var V = rowV[side];
    var A = alcoves[side];
    var a0 = near(A, z, 40);
    var last = 0;
    for (var c = 0; c < NW; c++) {
      var W = WCOL[c];
      var B = BEDS[W.b];
      var s = bedOff[W.b] + B.run * W.r;
      var h = B.a + (B.b - B.a) * W.f;
      var v = lerp(bedLift[W.b], bedLift[W.b + 1], W.f) + dip * smoothstep(20, 40, h);
      h += v;
      if (B.k === 0) {
        // The face itself bulges and sinks between its two edges.
        s += (vnoise(z / 19, h / 13 + side * 60) - 0.5) * 4.6 * Math.sin(Math.PI * clamp(W.f, 0, 1));
        for (var a = a0; a < A.length && A[a].z < z + 40; a++) {
          if (A[a].b === W.b && W.f < 0.9) {
            var e = (z - A[a].z) / A[a].w;
            var r2 = e * e + W.f * W.f * 1.25;
            if (r2 < 1) { s += A[a].d * Math.sqrt(1 - r2); }
          }
        }
      } else if (B.k === 1) {
        s += (vnoise(z / 13, h / 9 + side * 60) - 0.5) * 3.4;
        h += (vnoise(z / 9, c * 1.7 + side * 60) - 0.5) * 2.4;
      } else {
        h += (vnoise(z / 21, c * 0.9 + side * 60) - 0.5) * 2.6;
      }
      if (W.b > rim) {
        // Above the rim: the leftover columns are one point, and skinIndices leaves out what is between them.
        s = last + 3.5;
        h = rimH + 0.8 + 3 * (vnoise(z / 17, 0.8 + side * 9) - 0.4);
      } else {
        last = s;
      }
      S[o + c] = s;
      H[o + c] = h;
      V[o + c] = v;
    }
    // Out over the top: domes and swells, then the country beyond.
    for (var p = 0; p < NR; p++) {
      S[o + NW + p] = S[o + NW - 1] + RIM_OUT[p];
      V[o + NW + p] = V[o + NW - 1];
      H[o + NW + p] = rimH + 5 + (p === 2 ? -6 : 16 * (vnoise(z / 90, p * 3 + side * 9) - 0.2));
    }
    // The wall by height, for the shadows: the first rock met going out at each level.
    var G = rowG[side];
    var k = 0;
    for (var g = 0; g < NG; g++) {
      var y = g * GH + 2;
      while (k < n - 1 && H[o + k] < y) { k++; }
      if (H[o + k] < y) { G[q * NG + g] = 1e6; continue; }
      if (k === 0) { G[q * NG + g] = S[o]; continue; }
      var t = (y - H[o + k - 1]) / Math.max(0.01, H[o + k] - H[o + k - 1]);
      G[q * NG + g] = S[o + k - 1] + (S[o + k] - S[o + k - 1]) * clamp(t, 0, 1);
    }
  }
  floorRow(i, q, z, m, F, bk, reach ? 1 : 0);
  slabRow(q, z, m, reach, roofK, F);
}

/* ---------------- the floor: river, bars, terraces, and the ledge under the line ---------------- */

/* The floor's columns: which are rock faces, which the fin's own top. land.js paints by these. */
var FIN_L = 10;                  // foot of the left face, a ledge half-way (two), the edge (two)
var FIN_TOP = 14;                // the left edge itself is 14, the middle 15, the right edge 16
var FIN_R = 17;                  // under the right edge, its foot (two), the gulch
var NAT_F = [0.05, 0.11, 0.17, 0.24, 0.32, 0.42, 0.52, 0.62, 0.74, 0.87];

/**
 * Under the flight line the rules raise the floor to F. Here that is a fin: a long broken wall of rock with the
 * river's gorge down its left side and a dry gulch down its right. In places the gulch is choked, and the
 * ground goes up in steps from the fin to the wall instead.
 */
function floorRow(i, q, z, m, F, bk, fork) {
  var n = NW + NR;
  var lf = -rowS[0][q * n];
  var rf = rowS[1][q * n];
  var out = smoothstep(EXIT_Z - 40, EXIT_Z + 420, z);
  var rw = 13.5 + 7 * (vnoise(z / 160, 21.5) - 0.3) + 4 * Math.sin(z / 61);
  var rc = lerp(13 * Math.sin(z / 131) - 8 * Math.sin(z / 57 + 1), -47 - 5 * Math.sin(z / 143), smoothstep(0.02, 0.7, bk));
  rw = lerp(rw, Math.min(rw, -29 - rc), smoothstep(0.5, 0.8, bk));
  // Past the exit the river spreads into the lake.
  rw = lerp(rw, 210, out);
  rc = lerp(rc, -150, out);
  rc = clamp(rc, lf + rw + 9, rf - rw - 9);
  rowRC[q] = rc;
  rowRW[q] = rw;
  var right = rc + rw;
  var FS = rowFS;
  var FH = rowFH;
  var o = q * NF;
  var bank = 1.5 + 1.5 * vnoise(z / 33, 55.5);
  var low = 3.2 + 3.4 * vnoise(z / 47, 57.5);
  var top = F - 0.4;
  function set(c, s, h) { FS[o + c] = s; FH[o + c] = h; }
  var lt = rc - rw;
  set(0, lf, rowH[0][q * n]);
  set(1, lerp(lf, lt - 5, 0.35), 7.5 + 2.5 * vnoise(z / 21, 51.5));
  set(2, lerp(lf, lt - 5, 0.72), low);
  set(3, lt - 5, bank);
  set(4, lt + 1.2, -0.35);
  set(5, rc - rw * 0.45, -1.9 - 1.3 * vnoise(z / 25, 58.5));
  set(6, rc + 0.05 * rw, -2.4);
  set(7, rc + rw * 0.5, -1.4 + 1.55 * smoothstep(0.5, 0.75, vnoise(z / 52, 61.5)));
  set(8, right - 1.2, -0.35);
  set(9, right + 5, bank * 0.9);
  // How wide the fin is on each side of the line: never less than the rules' ten metres, bitten into by joints,
  // now and then swelling into a table.
  var bulge = smoothstep(0.55, 0.85, vnoise(z / 74, 37.5));
  var j1 = vnoise(z / 13, 33.5);
  var j2 = vnoise(z / 12, 34.5);
  var wl = 10.8 + 4.5 * vnoise(z / 29, 35.5) + 6 * bulge - 4.5 * smoothstep(0.66, 0.86, j1);
  var wr = 10.8 + 5 * vnoise(z / 33, 38.5) + 7 * bulge - 5 * smoothstep(0.66, 0.86, j2);
  wl = Math.max(wl, 10.4);
  wr = Math.max(wr, 10.4);
  var ledge = 0.40 + 0.24 * vnoise(z / 41, 39.5);
  var foot = 5 + 4.5 * vnoise(z / 24, 62.5);
  var tall = Math.max(top - foot, 0.5);
  var rl = 2.2 + 3.4 * vnoise(z / 19, 40.5);        // how far the ledge half-way down stands out
  var rr = 2.2 + 4.2 * vnoise(z / 23, 42.5);
  // The gulch: choked in places, but never where the rules put rock over it as well.
  var fill = smoothstep(0.56, 0.72, vnoise(z / 215, 36.5)) * (1 - fork);
  var gf = lerp(Math.min(foot + 1 + 3 * vnoise(z / 37, 43.5), top - 1), top + 3.2 + 2.0 * vnoise(z / 27, 44.5), fill);
  var gw = lerp(gf + 3 + 3 * vnoise(z / 31, 45.5), top + 9 + 5 * vnoise(z / 35, 46.5), fill);
  rowBench[q] = lerp(right + 0.35 * (rf - right), -wl, bk);
  rowBenR[q] = wr;
  rowGul[q] = gf;
  var k = smoothstep(0, 0.45, bk);                   // the fin's place comes before its height
  function fin(c, s, h) {
    var f = NAT_F[c - 10];
    var ns = lerp(right + 5, rf, f);
    var nh = low * (0.9 + 0.75 * f) + 1.6 * (vnoise(z / 17, c * 1.7 + 60) - 0.5) + 2 * f * f;
    FS[o + c] = lerp(ns, s, k);
    FH[o + c] = lerp(nh, h, bk);
  }
  fin(10, Math.max(-wl - rl - 2.4, right + 5.6), foot);
  fin(11, -wl - rl - 0.6, foot + tall * (ledge - 0.07));
  fin(12, -wl - 1.1, foot + tall * ledge);
  fin(13, -wl - 0.3 - 0.5 * j2, top - 1.3 - 1.4 * j1);
  // Never above what the rules call the floor, and within a stone's height of it over the line.
  fin(14, -wl + 0.7, top - 1.1 * vnoise(z / 9, 63.5));
  fin(15, 1.5, top - 1.0 * vnoise(z / 11, 64.5));
  fin(16, wr - 0.7, top - 1.1 * vnoise(z / 8, 65.5));
  fin(17, wr + 0.5 + 0.6 * j1, lerp(foot + tall * (1 - ledge * 0.8), gf - 0.6, fill));
  fin(18, wr + rr + 1.4, lerp(gf + 1.5, gf + 0.4, fill));
  fin(19, lerp(wr + rr + 1.4, rf, 0.55), lerp(gf - 0.8, lerp(gf, gw, 0.45), fill));
  set(20, rf, rowH[1][q * n]);
  // The right wall's foot is buried as the gulch's floor comes up it.
  var c;
  if (bk > 0) {
    var S = rowS[1];
    var H = rowH[1];
    for (c = 0; c < NW; c++) {
      var lift = gw - 1.6 * vnoise(S[q * n + c] / 6, z / 12) + (c + 1) * 0.10;
      if (H[q * n + c] < lift) { H[q * n + c] = lerp(H[q * n + c], lift, bk); }
    }
    FH[o + 20] = H[q * n];
  }
  // Past the way out the ground goes down into the lake.
  var drown = smoothstep(EXIT_Z + 130, EXIT_Z + 430, z);
  if (drown > 0) { for (c = 1; c < NF - 1; c++) { FH[o + c] = lerp(FH[o + c], -5, drown); } }
}

/* ---------------- the slabs ---------------- */

/** How far down a pier has come at z: 0 none, 1 standing on the ground. Arches of uneven span between them. */
function pierAt(z, seed, slim) {
  var cell = 176;
  var k = Math.floor(z / cell);
  var best = 0;
  for (var j = -1; j <= 1; j++) {
    var h = hash2(k + j, seed);
    if (h < 0.40) { continue; }
    var c = (k + j + 0.2 + 0.6 * hash2(k + j, seed + 1)) * cell;
    var wide = (8 + 17 * hash2(k + j, seed + 2)) * slim;
    var d = Math.max(0, Math.abs(z - c) - wide) / ((30 + 26 * hash2(k + j, seed + 3)) * (0.4 + 0.6 * slim));
    if (d < 1) { best = Math.max(best, 1 - Math.sqrt(1 - (1 - d) * (1 - d) * 0.999) < 0 ? 0 : 1 - Math.sqrt(Math.max(0, 1 - (1 - d) * (1 - d)))); }
  }
  return best;
}

/* ---- the roof: overhangs that spring now from one wall, now from the other ---- */

var ROOF_Z = 1235 * STRETCH;
var ROOF_L = 690;                // metres of canyon to one of them, about
var LAP = 27;                    // and how far each runs on under the next
var roofOn = 0;                  // set by roofAt: how much of a roof there is here at all,
var roofR = 0;                   // how far out the one from the right wall has come, 0..1,
var roofL = 0;                   // and the one from the left
var roofSky = 0;                 // how much of it is broken away between its wall and the line
var roofEnd = 0;                 // metres to the nearest change of side
function roofEdge(j) { return ROOF_Z - 120 + ROOF_L * (j + 0.34 * (hash2(j, 61) - 0.5)); }

/** Where rock between a wall and the line has fallen out: 0 none of it, 1 all of it. Stretches of 70 to 160 m. */
function gone(z, cell, seed) {
  var c = Math.floor(z / cell);
  var best = 0;
  var end = -1e9;
  var rag = 16 * (vnoise(z / 12, seed + 3.5) - 0.5);          // it broke, nobody sawed it
  for (var i = -1; i <= 1; i++) {
    if (hash2(c + i, seed) < 0.24) { continue; }
    var mid = (c + i + 0.3 + 0.4 * hash2(c + i, seed + 1)) * cell;
    var w = 36 + 44 * hash2(c + i, seed + 2);
    // Two gaps with next to nothing between them are one: what was left there would be a pane of rock.
    if (mid - w - end < 50 && z > end - 30 && z < mid - w + 30) { return 1; }
    end = mid + w;
    best = Math.max(best, smoothstep(0, 30, w - Math.abs(z - mid) + rag));
  }
  return best;
}

function roofAt(z) {
  roofOn = z > EXIT_Z - 14 ? 0 : smoothstep(ROOF_Z, ROOF_Z + 720, z);
  roofR = roofL = roofSky = 0;
  if (z < ROOF_Z - 60 || z > EXIT_Z + 60) { return; }
  var j = Math.floor((z - ROOF_Z + 120) / ROOF_L + 0.5);
  if (z < roofEdge(j) || roofEdge(j) > EXIT_Z - 420) { j--; }
  var a = roofEdge(j);
  var b = roofEdge(j + 1);
  if (j === 0) { a = -1e6; }                          // the first has no edge to come from but its own
  if (b > EXIT_Z - 420) { b = 1e6; }                  // and the last goes on to the way out
  roofEnd = Math.min(z - a, b - z);
  var here = 1;
  var next = Math.max(smoothstep(-LAP, 0, z - b), smoothstep(-LAP, 0, a - z));
  here = Math.max(0, here);
  if (j & 1) { roofL = here; roofR = next; } else { roofR = here; roofL = next; }
  // Skylights: gone between the wall and the line for a while, a bridge that runs the way you fly.
  roofSky = gone(z, 205, 171) * smoothstep(LAP + 6, LAP + 40, roofEnd) * smoothstep(EXIT_Z - 150, EXIT_Z - 230, z) * smoothstep(0.1, 0.4, roofOn);
}

/**
 * One slab: its underside b and top t over the line, how far over the line it reaches (lip), how much it is an
 * arch (span) and what holds it up there (pier). Off the line it is as thick as rock has to be: `fat` more, above
 * and below. `open` draws its root in from the wall to the edge of the line. One from the left wall is worked out as
 * if from the right, and turned over at the end.
 */
var slabGrown = 1;               // how far the outer edge of a fork's rock has come to its full thickness: past a thin neck it would be a spoon
function slab(q, k, z, b, t, lip, span, pier, ground, thickTop, ex, fat, open) {
  // Even at its tip it is half a stride thick: two faces in one place would flicker.
  var pad = Math.max(0, 0.45 - (t - b) / 2);
  b -= pad;
  t += pad;
  var o = q * NSL + k;
  var th = t - b;
  var W = rowG[SLAB_SIDE[k] > 0 ? 1 : 0];
  var root = 12 + Math.max(W[q * NG + clamp(Math.round((b - 2) / GH), 0, NG - 1)],
    Math.min(140, W[q * NG + clamp(Math.round((t + thickTop - 2) / GH), 0, NG - 1)]));
  root = Math.min(root, 150);
  root = lerp(root, 14.5 + 5 * vnoise(z / 15, 107.5) + 2 * vnoise(z / 6, 108.5), open);
  rowSN[o] = 1;
  rowSB[o] = b;
  rowST[o] = t + thickTop;
  var S = rowSS;
  var H = rowSH;
  var p = o * NSC;
  var rT = Math.min(1.1, th * 0.12);
  function r(a) { return rT * vnoise(a * 1.7 + 3, z / 9); }
  var top = t + thickTop;
  var a = lerp(-11.5, lip, 0.30);
  var bb = lerp(-11.5, lip, 0.78);
  var sag = span * (14 + 10 * vnoise(z / 30, 88.5));          // a bridge grows thicker toward the wall it springs from
  // While its edge is still back near the wall, the points over the line wait behind it.
  function set(c, s, h) { S[p + c] = c < 7 ? Math.max(s, lip + (6.5 - c) * 0.9) : c > 12 && c < 17 ? Math.max(s, lip + (c - 11.5) * 0.9) : s; H[p + c] = h; }
  root = Math.max(root, lip + 9);
  rowSL[o] = lip;
  rowSR[o] = open > 0.5 ? root : 1e6;
  pier *= smoothstep(-13.5, -16, lip);              // nothing stands in the way of the planes
  // Off to the sides of the line the ceiling is worn up into bays, with ribs between.
  function bay(a) { return Math.min(th * 0.34, 8) * smoothstep(0.38, 0.72, vnoise(z / 19, 101.5 + a * 0.8)); }
  var bump = thickTop > 0 ? 4 : 5.5 * (1 - open);
  // Only what is clear of the line may be fatter than the rules say: past it, or not yet at it.
  var shy = smoothstep(11.6, 14, lip);
  var fl = fat * Math.max(smoothstep(-10.5, -13, lip) * slabGrown, shy);
  var fm = fat * shy * 0.9;
  var up = fl * (0.75 + 0.5 * vnoise(z / 11, 109.5));
  var dn = fl * (0.75 + 0.5 * vnoise(z / 13, 110.5));
  // Beside the line its back breaks down a step, so that what you fly over is a causeway and not a plain.
  var drop = thickTop > 0 ? 0 : Math.min(th * 0.42, 9.5) * smoothstep(6, 12, th) * (0.55 + 0.45 * vnoise(z / 33, 112.5));
  set(1, drop > 0.5 ? Math.max(lip, 14.5 + 6 * vnoise(z / 12, 113.5)) : lerp(root, Math.max(12.5, lip), 0.6), top - r(1) + ex * 0.55 + fat - drop + (bump - 1.2) * vnoise(z / 17, 82.5) * (1 - 0.7 * smoothstep(0, 4, drop)));
  // Where it is broken off short its back goes on down, or the edge would stand up like a fence.
  set(0, root, lerp(top + 1 + ex + fat + bump * vnoise(z / 14, 81.5), Math.min(top - th * 0.12, H[p + 1] - 0.6), smoothstep(0.35, 0.95, open)));
  set(2, 11.8, top - r(2) + fm);
  set(3, -2, top - r(3) + fm);
  set(4, -10.8, top - r(4) + fm);
  set(5, a - fl * 0.15, top - r(5) - th * 0.03 + up);
  set(6, bb, top - r(6) - th * 0.05 + up);
  var wob = Math.max(th, 7) * 0.10;
  var lo = b - dn;
  var hi = top + up;
  set(7, lip + Math.min(2.2, 1 + th * 0.05), hi - (hi - lo) * 0.10);
  set(8, lip + wob * vnoise(z / 12, 83.5) - 0.6, lerp(lo, hi, 0.70));
  set(9, lip + wob * 1.6 * vnoise(z / 10, 84.5), lerp(lo, hi, 0.42));
  set(10, lip + wob * vnoise(z / 8, 85.5) + 0.8, lerp(lo, hi, 0.16));
  var gy = ground - 4;
  function down(h, k2) { return lerp(h - sag * k2, gy, pier * (k2 > 0.5 ? 1 : k2 * 1.2)); }
  set(11, lip + 2.4 - pier * 2, down(lo + th * 0.04, 1));
  set(12, lerp(bb + 1.5, lip + 13 + 5 * vnoise(z / 7, 89.5), pier), down(lo + th * 0.01 + bay(1), 0.55));
  set(13, lerp(a + 0.5 - fl * 0.15, Math.min(-11.8, lip + 17), pier), down(lo + r(7) + bay(2) * 0.7, 0.10));
  set(14, -10.8, b + r(8) - fm);
  set(15, -2, b + r(9) - fm);
  set(16, 11.8, b + r(10) - fm);
  // Its underside is a keel over the line, exact, and beside that worn up a step or two: a ceiling with a shape.
  var up2 = Math.min(th * 0.40, 11) * smoothstep(9, 17, th) * (0.45 + 0.55 * vnoise(z / 37, 114.5)) * (1 - smoothstep(0, 0.4, fat));
  set(17, up2 > 0.5 ? Math.max(12.6, lip, Math.min(root - 1, 15 + 7 * vnoise(z / 10, 115.5))) : lerp(root, Math.max(12.5, lip), 0.62), b + r(11) + th * 0.02 + Math.max(up2, bay(3)) - ex * 0.35 - fat);
  set(18, lerp(root, Math.max(12.5, lip), 0.35), b - 2.5 * vnoise(z / 13, 86.5) * Math.min(1, th / 10) + Math.max(up2 * (0.7 + 0.6 * vnoise(z / 16, 116.5)), bay(4) * 0.8) - ex * 0.9 - fat);
  set(19, root, b - 7 * Math.min(1, th / 10) * (1 - open) - ex * 1.6 - fat + open * th * 0.18);
  set(20, S[p], H[p]);
  if (SLAB_SIDE[k] < 0) { for (var c = 0; c < NSC; c++) { S[p + c] = -S[p + c]; } }
}

/** Just inside the wall a slab comes from, at height h: what starts nearer than that starts in mid air. */
function inWall(q, side, h, least) {
  return Math.max(least, Math.min(150, rowG[side > 0 ? 1 : 0][q * NG + clamp(Math.round(h / GH), 0, NG - 1)]) + 7);
}

function slabRow(q, z, m, fork, roofK, F) {
  var o = q * NSL;
  rowSN[o] = rowSN[o + 1] = rowSN[o + 2] = rowSN[o + 3] = 0;
  var left = rowG[0][q * NG + 6];
  if (fork) {
    var n = bandsAt(fork, m);
    var from = z - fork.start * STRETCH;
    var to = (fork.start + FORK_LEN) * STRETCH - z;
    var e = Math.min(from, to);
    for (var k = 0; k < n; k++) {
      var ex = (3.5 + 6 * vnoise(z / 27, 70.5 + k * 9)) * smoothstep(-LEAD * STRETCH, -20, e) * (1 - 0.7 * smoothstep(60, 220, e));
      if (bandHi[k] - bandLo[k] < 0.0004 && ex < 0.2) { continue; }
      var seed = Math.round(fork.start) * 7 + k * 3;
      // Right across the canyon at each end - the great bridge - and once more somewhere in the middle.
      var mid = FORK_LEN * STRETCH * (0.36 + 0.3 * hash2(seed, 5));
      var x = Math.max(hump(e - 238, 62, 0.62), hump(from - mid, 44 + 26 * hash2(seed, 6), 0.6));
      if (k === 1) { x = Math.max(hump(e - 262, 40, 0.6), 0); }
      var lip = -(12.5 + 13 * smoothstep(0.3, 0.8, vnoise(z / 63, 90.5 + k)) + 6 * vnoise(z / 14, 92.5 + k));
      // It comes out from the wall in a broken point, and is over the line where the rules begin: a blunt nose, not a blade.
      lip = e < 0 ? lerp(inWall(q, SLAB_SIDE[k], (heightOf(bandLo[k]) + heightOf(bandHi[k])) / 2, 60), 12, smoothstep(-LEAD * STRETCH, -4, e)) + 16 * (vnoise(z / 15, 94.5 + k) - 0.5) * smoothstep(-4, -30, e) : lerp(12, lip, smoothstep(0, 24, e));
      lip = lerp(lip, -left - 14, x);
      var b = heightOf(bandLo[k]);
      var t = heightOf(bandHi[k]);
      // The rules thicken it evenly from nothing. Rock breaks along its beds: it goes up and down in steps, half a step at
      // most from what the rules say, and most of that on the inside.
      var half = (t - b) / 2;
      var full = smoothstep(150, 200, e);
      var st = fork.slot ? 1.5 : 2.4;
      var hq = Math.max(1.5, st * Math.floor(half / st + 0.30 + 0.25 * (vnoise(z / 23, 111.5 + k) - 0.5)));
      half = lerp(hq, half, full);
      b = (b + t) / 2 - half;
      t = b + 2 * half;
      var fat = Math.max(0, (fork.slot ? 7.5 : 11) - 2 * half) / 2 * smoothstep(-LEAD * STRETCH, -10, e);
      var under = k === 0 ? groundAt2(q, lip) : heightOf(bandHi[0]);
      var pier = e > 150 ? pierAt(z, seed + 11, 0.7) * (1 - smoothstep(0, 0.10, x)) : 0;
      // And between those it stands clear of both walls: a bridge that runs the way you fly.
      var open = gone(z + k * 90, 150, 211) * smoothstep(40, 70, e) * (1 - smoothstep(0, 0.12, x));
      slabGrown = lerp(0.30, 1, smoothstep(15, 130, e));
      slab(q, k, z, b, t, lip, x, pier, under, 0, ex, fat, open);
      slabGrown = 1;
    }
  }
  if (roofK > 0.02) {
    var y = roofY(z);
    var last = hump(z - (EXIT_Z - 62), 46, 0.5);              // the last arch, and the way out
    var tall = (15 + 14 * vnoise(z / 120, 99.5) + 5 * vnoise(z / 21, 98.5)) * lerp(0.12, 1, smoothstep(0.02, 0.8, roofK));
    for (k = 2; k < 4; k++) {
      var on = k === 2 ? roofR : roofL;
      if (on <= 0.01) { continue; }
      var far = k === 2 ? left : rowG[1][q * NG + 6];
      // It stops just past the wing tip, so that there is sky and light beyond it; now and then it goes on.
      var lipR = -(11.2 + 3.5 * vnoise(z / 21, 97.5 + k) + 2.5 * vnoise(z / 7, 96.5 + k) + 15 * smoothstep(0.62, 0.86, vnoise(z / 88, 95.5 + k)));
      var from2 = inWall(q, SLAB_SIDE[k], y + tall * 0.5, 74);
      lipR = lerp(from2 + 14, lipR, Math.sqrt(roofK)) + 9 * (1 - roofK) * (vnoise(z / 26, 93.5) - 0.5);
      lipR = lerp(from2, lipR, on);
      lipR = lerp(lipR, -far - 14, last);
      // Where two overlap the one from the left lies a step higher.
      var raise = k === 3 ? 1.3 * smoothstep(LAP + 14, LAP - 6, roofEnd) : 0;
      tall *= lerp(0.4, 1, on);
      slab(q, k, z, y + raise, y + raise + 3, lipR, last * 1.7, pierAt(z, 771 + k, 0.45) * (1 - smoothstep(0, 0.06, last)) * (hash2(Math.floor(z / 118 + 0.5), 3) < 0.45 ? 1 : 0),
        groundAt2(q, k === 2 ? lipR : -lipR), tall, 0, 0, roofSky);
    }
  } else {
    // Early on, a couple of great arches high over everything.
    for (var a2 = 0; a2 < ARCHES.length; a2++) {
      var A = ARCHES[a2];
      var d = z - A.m * STRETCH;
      var w = A.w * (0.85 + 0.3 * vnoise(z / 5, A.m));
      if (Math.abs(d) > w) { continue; }
      slab(q, 2, z, A.y + 5 * Math.abs(d) / w, A.y + 5 * Math.abs(d) / w + 3, -left - 14, 1.5, 0, 0, 12 * (1 - 0.6 * d * d / w / w), 0, 0, 0);
    }
  }
}
var ARCHES = [{ m: 214, y: 114, w: 17 }, { m: 806, y: 113, w: 21 }];

/** The ground's height at s in a row that is made. */
function groundAt2(q, s) {
  var o = q * NF;
  if (s <= rowFS[o]) { return rowFH[o] + (rowFS[o] - s) * 0.7; }
  for (var c = 1; c < NF; c++) {
    if (s <= rowFS[o + c]) {
      var w = rowFS[o + c] - rowFS[o + c - 1];
      return rowFH[o + c - 1] + (rowFH[o + c] - rowFH[o + c - 1]) * (w > 0.01 ? (s - rowFS[o + c - 1]) / w : 1);
    }
  }
  return rowFH[o + NF - 1] + (s - rowFS[o + NF - 1]) * 0.7;
}

/** How far toward its wall the back of a fork's slab goes at z, and just before and after. */
function slabRoot(q, k, z) {
  var i = Math.round(z / DZ);
  var a = row(i - 1) * NSL + k;
  var b = row(i + 1) * NSL + k;
  return Math.min(rowSS[(q * NSL + k) * NSC], rowSN[a] ? rowSS[a * NSC] : 0, rowSN[b] ? rowSS[b * NSC] : 0);
}

/** The top of slab k at s. */
function slabTopAt(q, k, s) {
  var p = (q * NSL + k) * NSC;
  for (var c = 0; c < 6; c++) {
    if (s >= rowSS[p + c + 1]) {
      var w = rowSS[p + c] - rowSS[p + c + 1];
      return rowSH[p + c + 1] + (rowSH[p + c] - rowSH[p + c + 1]) * (w > 0.01 ? clamp((s - rowSS[p + c + 1]) / w, 0, 1) : 0);
    }
  }
  return rowSH[p + 6];
}

function groundAt(s, z) {
  var f = z / DZ;
  var i = Math.floor(f);
  var a = groundAt2(row(i), s);
  return a + (groundAt2(row(i + 1), s) - a) * (f - i);
}

/** Metres of air between the point and the nearest wall, ledge or slab, about; below 0 inside rock. For shadows. */
function airAt(x, y, z) {
  var f = z / DZ;
  var i = Math.floor(f);
  f -= i;
  var a = airRow(row(i), PX[clamp(i - PX0, 0, PXN - 1)] - x, y, z);
  if (f < 0.02) { return a; }
  return a + (airRow(row(i + 1), PX[clamp(i + 1 - PX0, 0, PXN - 1)] - x, y, z) - a) * f;
}
function airRow(q, s, y, z) {
  if (y > 246) { return 30; }
  var g = clamp((y - 2) / GH, 0, NG - 1.001);
  var gi = Math.floor(g);
  g -= gi;
  var G = s > 0 ? rowG[1] : rowG[0];
  var a = Math.min(300, G[q * NG + gi]);
  var d = a + (Math.min(300, G[q * NG + gi + 1]) - a) * g - Math.abs(s);
  if (rowBK[q] > 0.3) {
    d = Math.min(d, Math.max(rowBench[q] - s, s - rowBenR[q], y - floorY(z) + 1.5));
    if (s > rowBenR[q]) { d = Math.min(d, y - rowGul[q] + 1); }
  }
  var o = q * NSL;
  for (var k = 0; k < NSL; k++) {
    if (rowSN[o + k]) {
      var e = s * SLAB_SIDE[k];
      d = Math.min(d, Math.max(rowSB[o + k] - y, y - rowST[o + k], rowSL[o + k] - e, e - rowSR[o + k]));
    }
  }
  return d;
}

/** Is the point inside rock? For shadows, so walls, ledge and slabs only; rows are not interpolated. */
function inRock(x, y, z) {
  var f = z / DZ;
  var i = Math.round(f);
  var q = row(i);
  var s = PX[clamp(i - PX0, 0, PXN - 1)] - x;
  if (y > 246) { return false; }
  var g = Math.max(0, Math.min(NG - 1, Math.round((y - 2) / GH)));
  if (s > rowG[1][q * NG + g] || -s > rowG[0][q * NG + g]) { return true; }
  if (rowBK[q] > 0.3 && s > rowBench[q] && y < (s < rowBenR[q] ? floorY(z) - 2 : rowGul[q] - 2)) { return true; }
  var o = q * NSL;
  for (var k = 0; k < NSL; k++) {
    var e = s * SLAB_SIDE[k];
    if (rowSN[o + k] && y > rowSB[o + k] && y < rowST[o + k] && e > rowSL[o + k] && e < rowSR[o + k]) { return true; }
  }
  return false;
}

/** Open air over the line at z: the nearest rock below and above height y. For the camera and the planes. */
var gapLo = 0;
var gapHi = 0;
function gapAt(z, y) {
  var m = z / STRETCH;
  gapLo = m > EXIT_Z / STRETCH + 12 ? 4 : Math.max(floorY(z), 5);
  gapHi = m > 1290 ? roofY(z) : 400;                // to the line and past it: a plane pressed to it must not leap at the end
  var f = forkAt(m);
  if (!f) { return; }
  var n = bandsAt(f, m);
  for (var k = 0; k < n; k++) {
    var lo = heightOf(bandLo[k]);
    var hi = heightOf(bandHi[k]);
    if (hi - lo < 0.3) { continue; }
    if (y >= (lo + hi) / 2) { gapLo = Math.max(gapLo, hi); } else { gapHi = Math.min(gapHi, lo); }
  }
}

/*
 * How far along each wall the rock's picture has got: the way along its face, not along the canyon. The lower cliffs, the
 * great one and those above it each go in and out for themselves, so each has its own measure; between them lies a flat place.
 */
var ARC_BED = [0, 0, 0, 0, 1, 1, 2, 2, 2, 2];
var ARC_AT = [1, 5, 7];
var ARC = [];
(function () {
  for (var side = 0; side < 2; side++) {
    for (var g = 0; g < 3; g++) { ARC.push(new Float64Array(PXN)); }
    var was = [0, 0, 0];
    for (var i = 0; i < PXN; i++) {
      wallRow(side, (i + PX0) * DZ, 0);
      for (g = 0; g < 3; g++) {
        var x = PX[i] + (side === 0 ? bedOff[ARC_AT[g]] : -bedOff[ARC_AT[g]]);
        var a = ARC[side * 3 + g];
        if (i > 0) { a[i] = a[i - 1] + Math.min(90, Math.sqrt(DZ * DZ + (x - was[g]) * (x - was[g]))); }
        was[g] = x;
      }
    }
  }
})();
