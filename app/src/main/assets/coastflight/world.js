'use strict';

/**
 * The coast itself: an 840 km procedural coastline, the same every flight, built a kilometre at a
 * time ahead of the bird. Nothing here is real geography - the regions and landmarks are WAKE's own.
 *
 * Coordinates: world z is metres along the route (the bird's `along`), y is up, and x is across:
 * land lies at +x (off the LEFT wing, flying toward +z) and the open sea at -x. The shoreline is a
 * function x = shoreX(z) and the terrain is defined in u = x - shoreX(z), the distance inland, so
 * the detail sits where the coast is. Region settings (cliff height, beach width, which trees, how
 * many towns) live in a table every 250 m and blend over 6 km at each border.
 *
 * Everything is deterministic: noise from a fixed table, objects from a per-kilometre seed. A
 * stretch you know is a stretch you can learn, which is what the leg times are for.
 */

var ROUTE_LENGTH = 840000;
var CHUNK = 1000;
var ROWS = 32;
var RSTEP = CHUNK / ROWS;

/* ---------------- random numbers and noise ---------------- */

function Rng(seed) {
  this.s = (seed | 0) || 1;
}

Rng.prototype.next = function () {
  this.s = (this.s + 0x6D2B79F5) | 0;
  var t = this.s;
  t = Math.imul(t ^ (t >>> 15), t | 1);
  t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
  return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
};

Rng.prototype.range = function (a, b) {
  return a + (b - a) * this.next();
};

var PERM = new Uint8Array(512);
var NVAL = new Float32Array(256);
(function () {
  var r = new Rng(91373);
  var p = [];
  for (var i = 0; i < 256; i++) {
    p.push(i);
    NVAL[i] = r.next() * 2 - 1;
  }
  for (var k = 255; k > 0; k--) {
    var j = Math.floor(r.next() * (k + 1));
    var t = p[k];
    p[k] = p[j];
    p[j] = t;
  }
  for (var m = 0; m < 512; m++) {
    PERM[m] = p[m & 255];
  }
})();

/** Value noise, -1..1, smooth, period 256 in both axes. */
function vnoise(x, z) {
  var xi = Math.floor(x);
  var zi = Math.floor(z);
  var fx = x - xi;
  var fz = z - zi;
  var ux = fx * fx * (3 - 2 * fx);
  var uz = fz * fz * (3 - 2 * fz);
  var x0 = xi & 255;
  var x1 = (xi + 1) & 255;
  var a = NVAL[PERM[(PERM[x0] + zi) & 255]];
  var b = NVAL[PERM[(PERM[x1] + zi) & 255]];
  var c = NVAL[PERM[(PERM[x0] + zi + 1) & 255]];
  var d = NVAL[PERM[(PERM[x1] + zi + 1) & 255]];
  return a + (b - a) * ux + (c - a) * uz + (a - b - c + d) * ux * uz;
}

function fbm(x, z) {
  return vnoise(x, z) * 0.6 + vnoise(x * 2.03 + 17.1, z * 2.03 + 5.3) * 0.28
    + vnoise(x * 4.1 + 3.7, z * 4.1 + 11.9) * 0.12;
}

/** 0..1 from two integers: a stable dice roll for one object. */
function hash2(i, j) {
  var h = Math.imul(i | 0, 374761393) + Math.imul(j | 0, 668265263);
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  return ((h ^ (h >>> 16)) >>> 0) / 4294967296;
}

function clamp(v, lo, hi) { return v < lo ? lo : v > hi ? hi : v; }
function smooth01(t) { t = clamp(t, 0, 1); return t * t * (3 - 2 * t); }
function lerp(a, b, t) { return a + (b - a) * t; }
function wrapZ(z) { return ((z % ROUTE_LENGTH) + ROUTE_LENGTH) % ROUTE_LENGTH; }

/**
 * Where the sun is over metre `z` of the route: an afternoon at the start that sinks to a sunset
 * at the end. The page lights the world with this, and the chunk builder leans the fog deck's
 * normals toward it, so both must come from one place. Returns elevation in degrees.
 */
function sunAt(z, out) {
  var k = smooth01((wrapZ(z) / ROUTE_LENGTH - 0.04) / 0.94);
  var el = 36 - 33 * Math.pow(k, 1.15);
  var az = (58 + 34 * k) * Math.PI / 180;
  var er = el * Math.PI / 180;
  out[0] = -Math.sin(az) * Math.cos(er);
  out[1] = Math.sin(er);
  out[2] = Math.cos(az) * Math.cos(er);
  return el;
}

/* ---------------- regions ----------------

   Sixteen stretches of coast with names of their own. Numbers are metres; colours 0..1. The
   defaults are a green bluff coast; each region overrides what makes it itself. */

var REGION_DEFAULTS = {
  beachW: 25, cliffH: 60, cliffRun: 60, shelf: 0.05, maxDepth: 60, hill: 150, range: 400, rough: 6,
  med: 500, small: 110, off: 380, dry: 0.3, conifer: 0, oak: 0, cypress: 0, palm: 0, trees: 1,
  town: 0, stacks: 0, whales: 0.2, road: 1, roadU: 300, fog: 0.5, lift: 0, farms: 0, dune: 0,
  grass: [0.40, 0.56, 0.27], rock: [0.55, 0.48, 0.40], sand: [0.88, 0.80, 0.60],
  roof: [0.62, 0.27, 0.18], wall: [0.94, 0.91, 0.85]
};

var REGIONS = [
  { km: 0, name: 'Gull Gate Harbour', sub: 'A red bridge over the harbour mouth',
    p: { beachW: 22, cliffH: 72, cliffRun: 70, hill: 130, range: 300, grass: [0.36, 0.55, 0.28],
      cypress: 0.4, oak: 0.4, conifer: 0.3, town: 0.5, stacks: 0.1, fog: 0.2, med: 380, off: 420,
      whales: 0.1, roadU: 260 } },
  { km: 28, name: 'Fogwhistle Bluffs', sub: 'Green bluffs and the marine layer',
    p: { beachW: 10, cliffH: 95, cliffRun: 42, hill: 160, range: 450, grass: [0.33, 0.52, 0.27],
      conifer: 0.5, cypress: 0.4, town: 0.15, stacks: 0.4, fog: 1.0, lift: 1, med: 600 } },
  { km: 70, name: 'Pelican Strand', sub: 'Long beaches and rolling surf',
    p: { beachW: 120, cliffH: 14, cliffRun: 140, shelf: 0.012, maxDepth: 40, hill: 70, range: 300,
      grass: [0.55, 0.60, 0.36], cypress: 0.15, oak: 0.1, town: 0.35, whales: 0.4, dune: 0.6,
      fog: 0.6, med: 350, small: 60, off: 360 } },
  { km: 117, name: 'Redwood Reach', sub: 'Giant forest down to the sea',
    p: { beachW: 12, cliffH: 110, cliffRun: 55, hill: 220, range: 650, grass: [0.24, 0.41, 0.21],
      conifer: 1.0, trees: 1.7, stacks: 0.5, fog: 0.8, lift: 1, med: 550 } },
  { km: 177, name: 'Otter Bay', sub: 'A crescent bay where the whales feed',
    p: { beachW: 75, cliffH: 22, cliffRun: 90, shelf: 0.02, hill: 120, range: 500,
      grass: [0.40, 0.56, 0.30], oak: 0.4, cypress: 0.4, conifer: 0.2, town: 0.6, whales: 1.0,
      fog: 0.4, med: 900, off: 460 } },
  { km: 229, name: 'Cypress Cliffs', sub: 'Granite headlands and wind-bent trees',
    p: { beachW: 6, cliffH: 55, cliffRun: 35, rock: [0.56, 0.55, 0.53], grass: [0.38, 0.52, 0.28],
      cypress: 1.0, town: 0.2, stacks: 0.9, whales: 0.5, fog: 0.6, small: 170 } },
  { km: 280, name: 'Highcliff Coast', sub: 'Mountains that fall into the sea',
    p: { beachW: 8, cliffH: 230, cliffRun: 70, hill: 300, range: 950, rough: 10,
      grass: [0.42, 0.55, 0.29], dry: 0.6, conifer: 0.45, stacks: 0.6, whales: 0.7, fog: 0.7,
      lift: 1, roadU: 420, med: 650 } },
  { km: 364, name: 'Condor Ridges', sub: 'Ridge lift over golden slopes',
    p: { beachW: 15, cliffH: 150, cliffRun: 80, hill: 280, range: 1000,
      grass: [0.60, 0.58, 0.32], dry: 0.7, oak: 0.35, conifer: 0.3, stacks: 0.4, lift: 1, fog: 0.4 } },
  { km: 420, name: 'Amberfield Hills', sub: 'Farms, oaks and gold grass',
    p: { beachW: 30, cliffH: 32, cliffRun: 70, hill: 150, range: 320, grass: [0.74, 0.62, 0.33],
      dry: 0.9, oak: 0.55, farms: 1.0, town: 0.3, fog: 0.2, roof: [0.60, 0.20, 0.15] } },
  { km: 485, name: 'Thunder Dunes', sub: 'Sand hills and a rock in the bay',
    p: { beachW: 170, cliffH: 8, cliffRun: 200, shelf: 0.015, hill: 60, range: 260,
      grass: [0.62, 0.62, 0.40], dune: 1.0, cypress: 0.1, town: 0.3, whales: 0.5, fog: 0.5,
      sand: [0.91, 0.83, 0.64] } },
  { km: 537, name: 'Sunset Point', sub: 'The cape where the coast turns',
    p: { beachW: 12, cliffH: 70, cliffRun: 45, hill: 140, range: 500, grass: [0.62, 0.60, 0.34],
      dry: 0.6, cypress: 0.35, oak: 0.2, lift: 1, fog: 0.8, med: 1100 } },
  { km: 570, name: 'Palm Riviera', sub: 'Red roofs and palm trees',
    p: { beachW: 55, cliffH: 40, cliffRun: 60, hill: 200, range: 750, grass: [0.46, 0.56, 0.30],
      dry: 0.5, palm: 0.7, oak: 0.3, town: 1.0, roof: [0.74, 0.34, 0.20], wall: [0.97, 0.93, 0.86],
      fog: 0.3 } },
  { km: 645, name: 'Lantern Coast', sub: 'Beach towns and the big wheel',
    p: { beachW: 130, cliffH: 12, cliffRun: 120, shelf: 0.014, hill: 80, range: 450,
      grass: [0.50, 0.58, 0.32], palm: 0.6, town: 1.0, fog: 0.2, wall: [0.96, 0.88, 0.82] } },
  { km: 700, name: 'Coral Coves', sub: 'Little coves and pastel villages',
    p: { beachW: 25, cliffH: 45, cliffRun: 45, small: 180, rock: [0.72, 0.58, 0.42],
      grass: [0.50, 0.56, 0.30], cypress: 0.3, palm: 0.3, town: 0.6, stacks: 0.5, fog: 0.3,
      wall: [0.94, 0.86, 0.80] } },
  { km: 761, name: 'Glider Bluffs', sub: 'Sandstone bluffs and rising air',
    p: { beachW: 40, cliffH: 100, cliffRun: 50, rock: [0.78, 0.64, 0.46], grass: [0.58, 0.58, 0.36],
      dry: 0.6, conifer: 0.3, lift: 1, town: 0.25 } },
  { km: 812, name: 'Last Light Point', sub: 'The end of the coast, at sunset',
    p: { beachW: 18, cliffH: 75, cliffRun: 45, hill: 160, range: 450, grass: [0.62, 0.58, 0.34],
      cypress: 0.35, town: 0.35, stacks: 0.4, fog: 0.3, med: 800 } }
];

var PNUM = ['beachW', 'cliffH', 'cliffRun', 'shelf', 'maxDepth', 'hill', 'range', 'rough', 'med',
  'small', 'off', 'dry', 'conifer', 'oak', 'cypress', 'palm', 'trees', 'town', 'stacks', 'whales',
  'road', 'roadU', 'fog', 'lift', 'farms', 'dune'];
var PCOL = ['grass', 'rock', 'sand', 'roof', 'wall'];
var NPV = PNUM.length + PCOL.length * 3;
var PSTEP = 250;
var PCOUNT = ROUTE_LENGTH / PSTEP;
var PTAB = new Float32Array((PCOUNT + 1) * NPV);
var REGION_BLEND = 3000;

(function buildParamTable() {
  var vecs = [];
  for (var r = 0; r < REGIONS.length; r++) {
    var v = new Float32Array(NPV);
    var p = REGIONS[r].p;
    for (var i = 0; i < PNUM.length; i++) {
      var n = PNUM[i];
      v[i] = p[n] !== undefined ? p[n] : REGION_DEFAULTS[n];
    }
    for (var c = 0; c < PCOL.length; c++) {
      var col = p[PCOL[c]] || REGION_DEFAULTS[PCOL[c]];
      v[PNUM.length + c * 3] = col[0];
      v[PNUM.length + c * 3 + 1] = col[1];
      v[PNUM.length + c * 3 + 2] = col[2];
    }
    REGIONS[r].start = REGIONS[r].km * 1000;
    vecs.push(v);
  }
  for (var r2 = 0; r2 < REGIONS.length; r2++) {
    REGIONS[r2].end = r2 + 1 < REGIONS.length ? REGIONS[r2 + 1].start : ROUTE_LENGTH;
  }
  // Partition of unity: each region's weight rises over 6 km at its start and falls at its end,
  // evaluated a lap either side so the wrap from the last region to the first blends too.
  for (var k = 0; k <= PCOUNT; k++) {
    var z = k * PSTEP;
    var sum = 0;
    var o = k * NPV;
    for (var q = 0; q < REGIONS.length; q++) {
      var w = 0;
      for (var lap = -1; lap <= 1; lap++) {
        var zz = z + lap * ROUTE_LENGTH;
        w += smooth01((zz - REGIONS[q].start + REGION_BLEND) / (2 * REGION_BLEND))
          - smooth01((zz - REGIONS[q].end + REGION_BLEND) / (2 * REGION_BLEND));
      }
      w = Math.max(0, w);
      if (w <= 0) {
        continue;
      }
      sum += w;
      for (var e = 0; e < NPV; e++) {
        PTAB[o + e] += vecs[q][e] * w;
      }
    }
    for (var e2 = 0; e2 < NPV; e2++) {
      PTAB[o + e2] /= sum || 1;
    }
  }
})();

function newParams() {
  var o = {};
  for (var i = 0; i < PNUM.length; i++) {
    o[PNUM[i]] = 0;
  }
  for (var c = 0; c < PCOL.length; c++) {
    o[PCOL[c]] = [0, 0, 0];
  }
  return o;
}

/** Fills `out` with the blended region settings at z. Allocates nothing. */
function paramsAt(z, out) {
  var k = wrapZ(z) / PSTEP;
  var i = Math.floor(k);
  if (i >= PCOUNT) {
    i = PCOUNT - 1;
  }
  var f = k - i;
  var a = i * NPV;
  var b = a + NPV;
  for (var n = 0; n < PNUM.length; n++) {
    out[PNUM[n]] = PTAB[a + n] + (PTAB[b + n] - PTAB[a + n]) * f;
  }
  for (var c = 0; c < PCOL.length; c++) {
    var arr = out[PCOL[c]];
    var o = PNUM.length + c * 3;
    arr[0] = PTAB[a + o] + (PTAB[b + o] - PTAB[a + o]) * f;
    arr[1] = PTAB[a + o + 1] + (PTAB[b + o + 1] - PTAB[a + o + 1]) * f;
    arr[2] = PTAB[a + o + 2] + (PTAB[b + o + 2] - PTAB[a + o + 2]) * f;
  }
  return out;
}

/** One number from the table, for the hot paths (shoreline, path). */
function param1(z, index) {
  var k = wrapZ(z) / PSTEP;
  var i = Math.floor(k);
  if (i >= PCOUNT) {
    i = PCOUNT - 1;
  }
  var f = k - i;
  var a = i * NPV + index;
  return PTAB[a] + (PTAB[a + NPV] - PTAB[a]) * f;
}

var PI_MED = PNUM.indexOf('med');
var PI_SMALL = PNUM.indexOf('small');
var PI_OFF = PNUM.indexOf('off');

function regionAt(z) {
  var zr = wrapZ(z);
  for (var i = REGIONS.length - 1; i >= 0; i--) {
    if (zr >= REGIONS[i].start) {
      return i;
    }
  }
  return 0;
}

/* ---------------- the shoreline and the bird's line ---------------- */

/** Where the water meets the land, across the route, at z. */
function shoreX(z) {
  var m = param1(z, PI_MED);
  var s = param1(z, PI_SMALL);
  return 2400 * Math.sin(z / 41000 + 1.3) + 1300 * Math.sin(z / 16300 + 0.4)
    + m * (Math.sin(z / 5300 + 2.0) * 0.75 + Math.sin(z / 3100 + 0.7) * 0.45)
    + s * (Math.sin(z / 1170 + 2.2) + 0.5 * Math.sin(z / 610 + 0.3));
}

/** The line the bird follows: the coast's big curves, a little offshore. Headlands poke under it. */
function pathX(z) {
  var m = param1(z, PI_MED);
  return 2400 * Math.sin(z / 41000 + 1.3) + 1300 * Math.sin(z / 16300 + 0.4)
    + m * Math.sin(z / 5300 + 2.0) * 0.4 - param1(z, PI_OFF);
}

/* ---------------- landmarks ----------------

   Every one is a leg destination, a photo challenge and a passport stamp. Three are postcard
   stops, where the camera swings round for the picture. Names are WAKE's own. */

var LANDMARKS = [
  { km: 4, kind: 'bridge', name: 'Gull Gate Bridge', card: 'gullgate' },
  { km: 22, kind: 'lighthouse', name: 'Fogbell Light' },
  { km: 45, kind: 'town', name: 'Fogwhistle' },
  { km: 68, kind: 'seaarch', name: 'Keyhole Arch' },
  { km: 92, kind: 'pier', name: 'Saltpier' },
  { km: 113, kind: 'lighthouse', name: 'Pelican Point Light' },
  { km: 137, kind: 'grove', name: 'Giants’ Grove' },
  { km: 160, kind: 'stacks', name: 'The Sentinels' },
  { km: 185, kind: 'harbour', name: 'Otter Harbour' },
  { km: 208, kind: 'lighthouse', name: 'Kelp Point Light' },
  { km: 233, kind: 'lone', name: 'The Lone Watcher' },
  { km: 256, kind: 'seaarch', name: 'Cypress Arch' },
  { km: 281, kind: 'town', name: 'Ravenrock' },
  { km: 302, kind: 'archbridge', name: 'Highcliff Arch Bridge', card: 'higharch' },
  { km: 326, kind: 'falls', name: 'Silverfall Cove', card: 'silverfall' },
  { km: 348, kind: 'lighthouse', name: 'Point Solace Light' },
  { km: 373, kind: 'stacks', name: 'Condor Teeth' },
  { km: 398, kind: 'castle', name: 'Skyhold Manor' },
  { km: 425, kind: 'barn', name: 'Amber Ranch' },
  { km: 450, kind: 'town', name: 'Oakvale' },
  { km: 474, kind: 'pier', name: 'Clamshell Pier' },
  { km: 497, kind: 'dome', name: 'Thunder Rock' },
  { km: 520, kind: 'lighthouse', name: 'Dune Light' },
  { km: 548, kind: 'lighthouse', name: 'Sunset Point Light' },
  { km: 575, kind: 'mission', name: 'Mission Bells' },
  { km: 600, kind: 'pier', name: 'Palmshore Pier' },
  { km: 625, kind: 'seaarch', name: 'Rainbow Arch' },
  { km: 655, kind: 'ferris', name: 'Lantern Pier' },
  { km: 680, kind: 'harbour', name: 'Breakwater Marina' },
  { km: 712, kind: 'town', name: 'Coral Cove' },
  { km: 735, kind: 'lighthouse', name: 'Tidepool Light' },
  { km: 758, kind: 'seaarch', name: 'Needle’s Eye' },
  { km: 782, kind: 'town', name: 'Bluffside' },
  { km: 806, kind: 'harbour', name: 'Breakers Harbour' },
  { km: 832, kind: 'lighthouse', name: 'Last Light' }
];

/* Where on the coast each kind stands, in u (metres inland; negative is out to sea), and how high
   it is worth framing it from. */
var LANDMARK_U = { bridge: 250, lighthouse: 40, town: 260, seaarch: -110, pier: 0, grove: 260,
  stacks: -220, harbour: 0, lone: -45, archbridge: 0, falls: 0, castle: 1250, barn: 700, dome: -460,
  mission: 380, ferris: 0 };
var LANDMARK_H = { bridge: 150, lighthouse: 60, town: 40, seaarch: 30, pier: 20, grove: 120,
  stacks: 60, harbour: 20, lone: 25, archbridge: 120, falls: 130, castle: 160, barn: 40, dome: 120,
  mission: 60, ferris: 60 };

(function () {
  for (var i = 0; i < LANDMARKS.length; i++) {
    var L = LANDMARKS[i];
    // Mid-kilometre, so a landmark and its village sit inside the one chunk that builds them.
    L.z = L.km * 1000 + 500;
    L.u = LANDMARK_U[L.kind] || 0;
    L.h = LANDMARK_H[L.kind] || 40;
    L.index = i;
  }
})();

var BRIDGE = LANDMARKS[0];

/** Landmark world position (x, height to frame it at, z) on a lap whose start is lapZ. */
function landmarkPos(L, lapZ, out) {
  var z = lapZ + L.z;
  out.x = shoreX(z) + L.u;
  out.z = z;
  out.y = L.h;
  return out;
}

/* ---------------- carves: where a landmark reshapes the ground ---------------- */

var CARVE = [];
(function () {
  for (var i = 0; i < LANDMARKS.length; i++) {
    var L = LANDMARKS[i];
    if (L.kind === 'bridge') {
      CARVE.push({ L: L, kind: 'strait', z0: L.z - 3200, z1: L.z + 3200 });
    } else if (L.kind === 'archbridge') {
      CARVE.push({ L: L, kind: 'gully', z0: L.z - 160, z1: L.z + 160 });
    } else if (L.kind === 'castle' || L.kind === 'barn') {
      CARVE.push({ L: L, kind: 'pad', z0: L.z - 260, z1: L.z + 260 });
    } else if (L.kind === 'dome') {
      CARVE.push({ L: L, kind: 'spit', z0: L.z - 80, z1: L.z + 80 });
    } else if (L.kind === 'falls') {
      CARVE.push({ L: L, kind: 'cove', z0: L.z - 260, z1: L.z + 260 });
    }
  }
})();

function carveAt(zr) {
  for (var i = 0; i < CARVE.length; i++) {
    if (zr >= CARVE[i].z0 && zr <= CARVE[i].z1) {
      return CARVE[i];
    }
  }
  return null;
}

/** Half-width of the harbour mouth and the bay behind it, by distance inland. */
function straitHalf(u) {
  if (u > 6500) {
    return 0;
  }
  var w = 700 + 1700 * smooth01((u - 900) / 1300);
  if (u > 5200) {
    w *= 1 - smooth01((u - 5200) / 1300);
  }
  return w;
}

/* ---------------- terrain height ---------------- */

/** The natural ground at u metres inland, before any landmark or the road touches it. */
function baseHeight(u, z, P) {
  if (u < 0) {
    var d = -u;
    var h = -Math.min(P.maxDepth, 0.6 + d * P.shelf) + vnoise(u * 0.004, z * 0.004 + 3.1) * 1.5;
    if (d < 170 && P.cliffH > 30) {
      // Rocky reefs below the cliffs: a few heads break the surface.
      h += Math.max(0, vnoise(u * 0.05 + 11.3, z * 0.05) - 0.3) * 10 * (1 - d / 170);
    }
    return h;
  }
  var bw = P.beachW * (0.5 + 0.5 * (vnoise(z * 0.0011, 7.7) + 1));
  if (u < bw) {
    var hb = 0.5 + 3.0 * (u / Math.max(bw, 1));
    if (P.dune > 0.05) {
      hb += P.dune * Math.max(0, vnoise(u * 0.018 + 4.1, z * 0.018)) * 9 * smooth01(u / 40);
    }
    return hb;
  }
  var t = (u - bw) / Math.max(P.cliffRun, 1);
  var ch = P.cliffH * (0.6 + 0.4 * (vnoise(z * 0.0008, 3.3) * 0.5 + 0.5));
  var h2 = 3.5 + ch * smooth01(t);
  if (P.dune > 0.05) {
    h2 += P.dune * Math.max(0, vnoise(u * 0.012 + 9.1, z * 0.012)) * 14 * smooth01((u - bw) / 60);
  }
  var hu = u - bw - P.cliffRun;
  if (hu > 0) {
    h2 += (fbm(u * 0.0017, z * 0.0017) * 0.5 + 0.5) * P.hill * Math.min(1, hu / 500);
    h2 += P.range * smooth01((hu - 900) / 3500) * (0.55 + 0.45 * fbm(u * 0.0006 + 9.0, z * 0.0006));
  }
  h2 += vnoise(u * 0.012 + 1.7, z * 0.012) * P.rough * smooth01(t * 2);
  return h2;
}

/** What a landmark does to the ground. `flag.carved` tells the road not to fill it back in. */
function carveHeight(C, u, z, zr, h, flag) {
  var dz = zr - C.L.z;
  var adz = Math.abs(dz);
  if (C.kind === 'strait') {
    var half = straitHalf(u);
    if (half > 0 && adz < half + 160) {
      var k = smooth01((half + 160 - adz) / 220);
      var floor = -14 - Math.min(20, Math.max(0, u) * 0.006);
      if (k > 0) {
        flag.carved = true;
        return h + (Math.min(h, floor) - h) * k;
      }
    }
    return h;
  }
  if (C.kind === 'gully') {
    if (u > -20 && u < 2200 && adz < 130) {
      flag.carved = true;
      var bed = 4 + Math.max(0, u) * 0.045;
      var s = Math.pow(adz / 130, 1.4);
      return Math.min(h, bed + (h - bed) * s);
    }
    return h;
  }
  if (C.kind === 'pad') {
    var du = u - C.L.u;
    var r = Math.sqrt(du * du + dz * dz);
    if (r < 240) {
      var P = C.P || (C.P = paramsAt(C.L.z, newParams()));
      var padH = C.padH !== undefined ? C.padH : (C.padH = baseHeight(C.L.u, C.L.z, P));
      return h + (padH - h) * smooth01((240 - r) / 110);
    }
    return h;
  }
  if (C.kind === 'spit') {
    if (u < 0 && u > C.L.u && adz < 70) {
      return Math.max(h, 1.0 - adz / 45 * 2.4);
    }
    return h;
  }
  if (C.kind === 'cove') {
    // A small round cove with a beach, under the waterfall.
    var cu = u - 40;
    var rr = Math.sqrt(cu * cu * 0.5 + dz * dz);
    if (rr < 230) {
      flag.carved = true;
      var bowl = -4 + rr * 0.045;
      return Math.min(h, bowl + (h - bowl) * smooth01((rr - 120) / 110));
    }
    return h;
  }
  return h;
}

/* ---------------- the coast road ---------------- */

var ROAD_WIDTH = 9;

function roadU(z, P) {
  var bw = P.beachW * 1.5;
  var u = P.roadU + 110 * Math.sin(z / 830 + 0.5) + 50 * Math.sin(z / 310 + 1.1);
  u = Math.max(u, bw + P.cliffRun + 45);
  // On to the bridge deck at the harbour mouth.
  var dz = wrapZ(z) - BRIDGE.z;
  if (Math.abs(dz) < 2400) {
    var line = BRIDGE_X() - shoreX(z);
    u = lerp(u, line, smooth01((2400 - Math.abs(dz)) / 900));
  }
  return u;
}

var bridgeXCache = null;
function BRIDGE_X() {
  if (bridgeXCache === null) {
    bridgeXCache = shoreX(BRIDGE.z) + BRIDGE.u;
  }
  return bridgeXCache;
}

var roadMemo = {};
var roadMemoCount = 0;
var roadP = null;

function roadKey(k) {
  var v = roadMemo[k];
  if (v !== undefined) {
    return v;
  }
  if (roadMemoCount > 30000) {
    roadMemo = {};
    roadMemoCount = 0;
  }
  if (!roadP) {
    roadP = newParams();
  }
  var z = k * 20;
  var sum = 0;
  for (var o = -2; o <= 2; o++) {
    var zz = z + o * 45;
    paramsAt(zz, roadP);
    sum += baseHeight(roadU(zz, roadP), zz, roadP);
  }
  var h = Math.max(5, sum / 5);
  var dz = Math.abs(wrapZ(z) - BRIDGE.z);
  if (dz < 1500) {
    var deck = 74 + 5 * (1 - Math.min(1, (dz / 1100) * (dz / 1100)));
    h = dz < 1100 ? deck : lerp(deck, h, smooth01((dz - 1100) / 400));
  }
  roadMemo[k] = h;
  roadMemoCount++;
  return h;
}

/** Height of the road surface at z, smooth along its length. */
function roadH(z) {
  var k = Math.floor(z / 20);
  var f = z / 20 - k;
  return lerp(roadKey(k), roadKey(k + 1), f);
}

/* ---------------- the full height query ---------------- */

var hq = { carved: false };
var hP = null;

/** Ground (or sea floor) height at u inland. Pass P for the row if you have it. */
function heightU(u, z, P) {
  if (!P) {
    if (!hP) {
      hP = newParams();
    }
    P = paramsAt(z, hP);
  }
  var h = baseHeight(u, z, P);
  var zr = wrapZ(z);
  hq.carved = false;
  var C = carveAt(zr);
  if (C) {
    h = carveHeight(C, u, z, zr, h, hq);
  }
  if (P.road > 0.5 && !hq.carved) {
    var du = Math.abs(u - roadU(z, P));
    if (du < 75) {
      var rh = roadH(z) - 0.4;
      h += (rh - h) * smooth01((75 - du) / 50);
    }
  }
  return h;
}

/** Ground height at a world point. */
function heightAt(x, z) {
  return heightU(x - shoreX(z), z, null);
}

/* ---------------- fog banks, fronts and ridge lift: where they are ---------------- */

/**
 * Top of the marine layer (m above the sea) at z, or 0 in clear air. Regions with no fog have
 * none. It tapers to nothing at a bank's edges, so the white deck the bird sees from above and
 * the fog it sinks into are the same thing.
 */
function fogTopAt(z) {
  var zr = wrapZ(z);
  if (zr < 9000) {
    return 0;   // clear air over the harbour for take-off and its postcard
  }
  var x = z / 1000;
  var n = Math.sin(x * 0.29 + 0.7) + 0.6 * Math.sin(x * 0.83 + 2.1) + 0.35 * Math.sin(x * 2.1);
  var w = param1(z, PNUM.indexOf('fog'));
  var thresh = 0.95 - 0.5 * w;
  if (n < thresh) {
    return 0;
  }
  var body = smooth01((n - thresh) / 0.3);
  return (215 + 45 * Math.sin(x * 0.11)) * body;
}

/* ---------------- the chunk builder ---------------- */

// Columns across the coast, in u. Dense where the coast is, sparse far out to sea and far inland.
var UCOLS = [-9000, -6000, -4000, -2700, -1800, -1200, -800, -540, -370, -250, -165, -105, -62,
  -30, -10, 0, 12, 26, 42, 60, 80, 103, 129, 158, 190, 225, 265, 310, 360, 415, 478, 550, 630, 720,
  820, 935, 1065, 1210, 1380, 1580, 1810, 2080, 2400, 2780, 3220, 3740, 4350, 5050, 5900, 7000];
var NC = UCOLS.length;
var COL0 = UCOLS.indexOf(0);

var scratch = null;
var surfScratch = null;
var gridH = new Float32Array((ROWS + 1) * NC);
var rowZ = new Float64Array(ROWS + 1);
var rowShore = new Float64Array(ROWS + 1);
var rowRoad = new Float64Array(ROWS + 1);
var rowP = [];
for (var rpi = 0; rpi <= ROWS; rpi++) {
  rowP.push(newParams());
}

function byte3(r, g, b) {
  return [clamp(Math.round(r * 255), 0, 255), clamp(Math.round(g * 255), 0, 255),
    clamp(Math.round(b * 255), 0, 255)];
}

var tmpCol = [0, 0, 0];
var FLOWER_ICE = [0.74, 0.40, 0.56];
var FLOWER_POPPY = [0.93, 0.56, 0.20];
var FLOWER_MUSTARD = [0.88, 0.80, 0.28];
var FLOWER_LUPINE = [0.52, 0.48, 0.70];

/** The ground's colour for one face: sea bed, sand, rock or grass, by height, slope and region. */
function groundColour(u, h, ny, P, x, z, out) {
  var r;
  var g;
  var b;
  var jit = 0.94 + hash2(Math.floor(x * 0.07), Math.floor(z * 0.07)) * 0.12;
  if (h < -0.25) {
    // Seen through the translucent sea: sand in the shallows, teal, then deep blue.
    var d = -h;
    if (d < 2) {
      r = P.sand[0] * 0.88; g = P.sand[1] * 0.9; b = P.sand[2] * 0.86;
    } else if (d < 9) {
      var t = (d - 2) / 7;
      r = lerp(P.sand[0] * 0.8, 0.30, t); g = lerp(P.sand[1] * 0.85, 0.62, t); b = lerp(P.sand[2] * 0.85, 0.58, t);
    } else if (d < 26) {
      var t2 = (d - 9) / 17;
      r = lerp(0.30, 0.08, t2); g = lerp(0.62, 0.34, t2); b = lerp(0.58, 0.44, t2);
    } else {
      var t3 = Math.min(1, (d - 26) / 30);
      r = lerp(0.08, 0.03, t3); g = lerp(0.34, 0.15, t3); b = lerp(0.44, 0.25, t3);
    }
    if (ny < 0.8) {
      r *= 0.75; g *= 0.75; b *= 0.8;
    }
    // Kelp beds off the rocky shores and in the whales' bays: dark olive patches seen through the
    // water, broken at the edges so they read as growth, not paint.
    if (d > 3 && d < 24 && (P.cliffH > 28 || P.whales > 0.6)) {
      var kn = vnoise(x * 0.0072 + 21.7, z * 0.0072 - 3.3) + (hash2(Math.floor(x * 0.04), Math.floor(z * 0.04)) - 0.5) * 0.5;
      if (kn > 0.3) {
        var kk = Math.min(0.62, (kn - 0.3) * 2.2);
        r = lerp(r, 0.17, kk); g = lerp(g, 0.21, kk); b = lerp(b, 0.10, kk);
      }
    }
  } else if (h < 6.5 && u < P.beachW * 1.6 + 8 && ny > 0.8) {
    var wet = h < 1.2 ? 0.82 : 1;
    r = P.sand[0] * wet; g = P.sand[1] * wet; b = P.sand[2] * wet;
    if (P.dune > 0.3 && h > 3 && hash2(Math.floor(x * 0.03), Math.floor(z * 0.03)) > 0.6) {
      r = lerp(r, P.grass[0], 0.45); g = lerp(g, P.grass[1], 0.45); b = lerp(b, P.grass[2], 0.45);
    }
  } else if (ny < 0.66) {
    // Rock, in broken bands: strata that wander, never ruled lines.
    var band = Math.sin(h * 0.11 + vnoise(x * 0.01, z * 0.01) * 2.5) * 0.08;
    r = P.rock[0] + band; g = P.rock[1] + band; b = P.rock[2] + band * 0.8;
    if (ny < 0.4) {
      r *= 0.9; g *= 0.9; b *= 0.92;
    }
    if (h < 10 && u < P.beachW * 2 + 40) {
      // The foot of the cliffs: wet and dark from the spray, and here and there a cave mouth.
      var hc = hash2(Math.floor(x * 0.09) + 5, Math.floor(z * 0.033));
      if (ny < 0.5 && h < 7 && hc < 0.09) {
        r = 0.13; g = 0.12; b = 0.12;
      } else {
        r *= 0.78; g *= 0.78; b *= 0.8;
      }
    } else if (u < 400 && hash2(Math.floor(x * 0.05) - 3, Math.floor(z * 0.05) + 9) < 0.12) {
      // Lichen on the sea-facing rock.
      r = lerp(r, 0.74, 0.35); g = lerp(g, 0.56, 0.35); b = lerp(b, 0.30, 0.35);
    }
  } else {
    r = P.grass[0]; g = P.grass[1]; b = P.grass[2];
    // Higher and drier goes gold; patches of darker scrub break it up.
    var dryness = clamp(P.dry * smooth01((h - 40) / 300) + vnoise(x * 0.003, z * 0.003) * 0.25, 0, 1);
    r = lerp(r, 0.76, dryness * 0.5); g = lerp(g, 0.64, dryness * 0.5); b = lerp(b, 0.36, dryness * 0.5);
    var scrub = vnoise(x * 0.011 + 3.3, z * 0.011);
    if (scrub > 0.25) {
      var k = (scrub - 0.25) * 0.9;
      r = lerp(r, r * 0.62, k); g = lerp(g, g * 0.78, k); b = lerp(b, b * 0.65, k);
    }
    if (P.conifer > 0.6) {
      r *= 0.82; g *= 0.9; b *= 0.82;
    }
    // Wildflowers, in drifts: ice plant over the bluffs of the warm coast, poppies and mustard on
    // the dry hills, lupine on the green ones. Sparse, clumped and ragged-edged, and only near the
    // sea, where the faces are small enough to make a drift rather than a block.
    if (ny > 0.75 && u < 1600) {
      var fl = vnoise(x * 0.0047 + 40.1, z * 0.0047 + 7.7) + (hash2(Math.floor(x * 0.06) + 1, Math.floor(z * 0.045)) - 0.5) * 0.35;
      var edge = P.beachW + P.cliffRun + 170;
      var ice = (P.palm > 0.25 || P.town > 0.7) && u < edge;
      var fth = ice ? 0.36 : 0.5;
      if (fl > fth) {
        var fk = Math.min(0.45, (fl - fth) * 2.6);
        var fc;
        if (ice) {
          fc = FLOWER_ICE;
        } else if (P.dry > 0.5) {
          fc = vnoise(x * 0.002 + 3.0, z * 0.002) > 0 ? FLOWER_POPPY : FLOWER_MUSTARD;
        } else {
          fc = FLOWER_LUPINE;
        }
        r = lerp(r, fc[0], fk); g = lerp(g, fc[1], fk); b = lerp(b, fc[2], fk);
      }
    }
    if (P.farms > 0.3 && ny > 0.9 && u > 250 && u < 3400) {
      // Fields: a patchwork that follows no grid you could rule, because the cell is skewed.
      var cx = Math.floor((x + z * 0.31) / 150);
      var cz = Math.floor((z - x * 0.22) / 190);
      var fh = hash2(cx, cz);
      if (fh < 0.62 * P.farms) {
        var FIELD = [[0.47, 0.60, 0.28], [0.80, 0.70, 0.40], [0.56, 0.42, 0.28], [0.62, 0.70, 0.34],
          [0.84, 0.76, 0.46]];
        var fc = FIELD[Math.floor(hash2(cx + 7, cz - 3) * FIELD.length)];
        r = fc[0]; g = fc[1]; b = fc[2];
        // Furrows: a faint stripe across the field's long side.
        if (fh < 0.25 && Math.sin((x * 0.9 + z * 0.43) * 0.35) > 0.4) {
          r *= 0.9; g *= 0.9; b *= 0.9;
        }
      }
    }
  }
  out[0] = clamp(Math.round(r * jit * 255), 0, 255);
  out[1] = clamp(Math.round(g * jit * 255), 0, 255);
  out[2] = clamp(Math.round(b * jit * 255), 0, 255);
  return out;
}

/** Height on the built grid, on the exact triangle that was drawn. (u, zl) in chunk space. */
function gridAt(u, zl) {
  var fi = zl / RSTEP;
  var i = Math.floor(fi);
  if (i < 0) { i = 0; }
  if (i >= ROWS) { i = ROWS - 1; }
  var fz = clamp(fi - i, 0, 1);
  var j = 0;
  while (j < NC - 2 && UCOLS[j + 1] < u) {
    j++;
  }
  var fu = clamp((u - UCOLS[j]) / (UCOLS[j + 1] - UCOLS[j]), 0, 1);
  var A = gridH[i * NC + j];
  var B = gridH[(i + 1) * NC + j];
  var C = gridH[i * NC + j + 1];
  var D = gridH[(i + 1) * NC + j + 1];
  if (fu + fz <= 1) {
    return A + (B - A) * fz + (C - A) * fu;
  }
  return D + (B - D) * (1 - fu) + (C - D) * (1 - fz);
}

/** Slope of the grid there, 0 flat .. 1 vertical-ish (by height change over ~12 m). */
function gridSlope(u, zl) {
  var h = gridAt(u, zl);
  var a = Math.abs(gridAt(u + 12, zl) - h);
  var b = Math.abs(gridAt(u, zl + 12) - h);
  return Math.max(a, b) / 12;
}

function rowXAt(zl) {
  var fi = clamp(zl / RSTEP, 0, ROWS);
  var i = Math.min(ROWS - 1, Math.floor(fi));
  return lerp(rowShore[i], rowShore[i + 1], fi - i);
}

function rowPAt(zl) {
  return rowP[clamp(Math.round(zl / RSTEP), 0, ROWS)];
}

/**
 * Builds one kilometre, a few milliseconds a frame (a generator), so a kilometre never costs a
 * hitch. The order of the dice (rng, drng) is part of the coast: clouds, boats and sights come out of
 * the same stream as the towns and rocks before them, so those keep drawing from it as they always have.
 * What is drawn for them lives in land.js: a skin of ground and rock, and the props standing on it.
 */
function* chunkJob(ch) {
  var z0 = ch.z0;
  var zr0 = wrapZ(z0);
  if (!scratch) {
    scratch = new R3.MeshBuilder(65000, 170000);
    surfScratch = new R3.MeshBuilder(6000, 9000);
  }
  var mb = scratch;
  mb.reset();
  surfScratch.reset();
  ch.clouds = [];
  ch.cards = [];
  ch.boats = [];
  ch.gulls = [];
  ch.spray = [];
  ch.lamps = [];
  ch.ships = [];
  ch.balloons = [];
  ch.gliders = [];
  var minY = -60;
  var maxY = 50;

  for (var i = 0; i <= ROWS; i++) {
    var zi = z0 + i * RSTEP;
    rowZ[i] = zi;
    rowShore[i] = shoreX(zi);
    paramsAt(zi, rowP[i]);
  }
  for (var i2 = 0; i2 <= ROWS; i2++) {
    rowRoad[i2] = rowP[i2].road > 0.5 ? roadU(rowZ[i2], rowP[i2]) : -1e9;
  }
  yield 0;

  // ---- heights ----
  for (var r = 0; r <= ROWS; r++) {
    for (var c = 0; c < NC; c++) {
      var hh = heightU(UCOLS[c], rowZ[r], rowP[r]);
      gridH[r * NC + c] = hh;
      if (hh > maxY) {
        maxY = hh;
      }
    }
    if (r % 4 === 3) {
      yield 0;
    }
  }

  SkySea.buildSea(ch);
  yield 0;

  // ---- the skin of the ground (land.js): its own columns, a row at a time ----
  landBegin(ch);
  for (var lr = -1; lr <= LNR + 1; lr++) {
    landRow(lr, z0, (lr & 1) === 0 || lr < 2 || lr > LNR - 2);
    if (lr % 8 === 7) {
      yield 0;
    }
  }
  landFlatten();
  yield 0;
  for (var lv = 0; lv <= LNR; lv++) {
    landVerts(LM, lv, z0);
    if (lv % 12 === 11) {
      yield 0;
    }
  }
  yield 0;
  landRoad(PM, z0);
  var roadEnd = PM.ni;
  yield 0;

  // Surf along the waterline (its own mesh and draw).
  SkySea.buildSurf(surfScratch, z0);
  yield 0;

  var lapZ = z0 - zr0;
  for (var li = 0; li < LANDMARKS.length; li++) {
    var L = LANDMARKS[li];
    if (L.z >= zr0 && L.z < zr0 + CHUNK) {
      var top = buildLandmark(PM, surfScratch, ch, L, z0, lapZ);
      if (top > maxY) {
        maxY = top;
      }
      yield 0;
    }
  }

  var markEnd = PM.ni;
  landFarms(PM, z0);
  var rng = new Rng(Math.floor(zr0 / CHUNK) * 7919 + 17);
  var Pm = rowP[ROWS >> 1];
  if (rng.next() < Pm.town * 0.55) {
    var vz = rng.range(150, 850);
    var vu = Math.max(Pm.beachW * 1.5 + Pm.cliffRun + 40, rng.range(120, 700));
    buildTown(PM, z0, vu, vz, Math.round(rng.range(10, 28)), rng, 220);
  }
  yield 0;
  buildRocks(PM, surfScratch, z0, rng);
  yield 0;

  var cloudTop = buildSky(mb, ch, z0, rng);
  if (cloudTop > maxY) {
    maxY = cloudTop;
  }
  yield 0;

  // The countryside and the shore's small change. Its own dice, so the clouds, boats and trees
  // of every kilometre are exactly where they were before 3.32.
  var drng = new Rng(Math.floor(zr0 / CHUNK) * 2711 + 91);
  buildCountry(PM, surfScratch, z0, drng);
  var countryEnd = PM.ni;
  yield 0;

  // ---- near only: beach life and buoys ----
  buildBeachLife(PM, z0, drng);
  landHedgesOut(PM);
  var lifeEnd = PM.ni;
  yield 0;

  LM.big = LM.ni;
  landScree(z0);
  yield 0;

  // Boats and birds for the actor pass: positions only, built here once.
  planLife(ch, z0, rng);
  planSights(ch, z0, drng);

  // ---- the wild trees ----
  var trng = new Rng(Math.floor(zr0 / CHUNK) * 104729 + 3);
  for (var tr = 0; tr < LNR; tr += 8) {
    landWood(z0, trng, tr, tr + 8);
    yield 0;
  }
  var cut = new Int32Array(LT_BANDS);
  landTreesOut(PM, cut, z0);
  yield 0;

  // ---- upload: a buffer a slice ----
  var minX = Math.min(rowShore[0], rowShore[ROWS]) - 9000;
  var maxX = Math.max(rowShore[0], rowShore[ROWS]) + 7000;
  ch.box = [minX, minY, 0, maxX, maxY + 45, CHUNK];
  ch.mesh = mb.ni > 0 ? R3.upload(mb) : null;
  yield 0;
  var land = landEnds(z0);
  land.cut = cut;
  land.mesh = landUpload(R3.gl, LM);
  yield 0;
  landGroundIdx(land);
  yield 0;
  land.props = landUpload(R3.gl, PM);
  yield 0;
  landPropIdx(land, roadEnd, markEnd, countryEnd, lifeEnd);
  yield 0;
  ch.land = land;
  var group = landGroupAdd(ch, land);
  if (group) {
    yield 0;
    landGroupBuild(group);
  }
  ch.surf = surfScratch.nv > 0 ? R3.upload(surfScratch) : null;
  ch.tris = (land.near + land.pTree + cut[0]) / 3;
  ch.verts = LM.nv + PM.nv;
  ch.ready = true;
}

/* ---------------- surf: skysea.js ---------------- */

/** A ring of white water round anything standing in the sea. */
function surfRing(sb, x, zl, r, width) {
  SkySea.surfRing(sb, x, zl, r, width);
}

/* ---------------- object helpers ---------------- */

function col255(c, k) {
  k = k === undefined ? 1 : k;
  return [clamp(Math.round(c[0] * 255 * k), 0, 255), clamp(Math.round(c[1] * 255 * k), 0, 255),
    clamp(Math.round(c[2] * 255 * k), 0, 255)];
}

/** A box between two points: cables, beams, deck, piers - anything straight. */
function beam(mb, x0, y0, z0, x1, y1, z1, w, h, c, a) {
  var dx = x1 - x0;
  var dy = y1 - y0;
  var dz = z1 - z0;
  var l = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
  dx /= l; dy /= l; dz /= l;
  // A side vector across the beam, then an up across both.
  var sx;
  var sy;
  var sz;
  if (Math.abs(dy) > 0.9) {
    sx = 1; sy = 0; sz = 0;
  } else {
    sx = -dz; sy = 0; sz = dx;
    var sl = Math.sqrt(sx * sx + sz * sz) || 1;
    sx /= sl; sz /= sl;
  }
  var ux = sy * dz - sz * dy;
  var uy = sz * dx - sx * dz;
  var uz = sx * dy - sy * dx;
  var hw = w / 2;
  var hh = h / 2;
  var P = [];
  for (var e = 0; e < 2; e++) {
    var bx = e ? x1 : x0;
    var by = e ? y1 : y0;
    var bz = e ? z1 : z0;
    for (var k = 0; k < 4; k++) {
      var s1 = k === 0 || k === 3 ? -1 : 1;
      var s2 = k < 2 ? -1 : 1;
      P.push(bx + sx * hw * s1 + ux * hh * s2, by + sy * hw * s1 + uy * hh * s2, bz + sz * hw * s1 + uz * hh * s2);
    }
  }
  var cx = (x0 + x1) / 2;
  var cy = (y0 + y1) / 2;
  var cz = (z0 + z1) / 2;
  quad(mb, P, 0, 1, 5, 4, c, a, cx, cy, cz);
  quad(mb, P, 1, 2, 6, 5, c, a, cx, cy, cz);
  quad(mb, P, 2, 3, 7, 6, c, a, cx, cy, cz);
  quad(mb, P, 3, 0, 4, 7, c, a, cx, cy, cz);
  quad(mb, P, 0, 3, 2, 1, c, a, cx, cy, cz);
  quad(mb, P, 4, 5, 6, 7, c, a, cx, cy, cz);
}

function quad(mb, P, i0, i1, i2, i3, c, a, cx, cy, cz) {
  if (mb.skin) {
    landSkin(mb, P, i0, i1, i2, i3, c, a, cx, cy, cz);
    return;
  }
  mb.face(P[i0 * 3], P[i0 * 3 + 1], P[i0 * 3 + 2], P[i1 * 3], P[i1 * 3 + 1], P[i1 * 3 + 2],
    P[i2 * 3], P[i2 * 3 + 1], P[i2 * 3 + 2], c, a, cx, cy, cz);
  mb.face(P[i0 * 3], P[i0 * 3 + 1], P[i0 * 3 + 2], P[i2 * 3], P[i2 * 3 + 1], P[i2 * 3 + 2],
    P[i3 * 3], P[i3 * 3 + 1], P[i3 * 3 + 2], c, a, cx, cy, cz);
}

/** An upright box with its base at y, turned by `rot` radians. */
function box(mb, x, y, z, w, d, h, rot, c, a) {
  var cs = Math.cos(rot);
  var sn = Math.sin(rot);
  var P = [];
  for (var e = 0; e < 2; e++) {
    for (var k = 0; k < 4; k++) {
      var lx = (k === 0 || k === 3 ? -w : w) / 2;
      var lz = (k < 2 ? -d : d) / 2;
      P.push(x + lx * cs - lz * sn, y + (e ? h : 0), z + lx * sn + lz * cs);
    }
  }
  var cy = y + h / 2;
  quad(mb, P, 0, 1, 5, 4, c, a, x, cy, z);
  quad(mb, P, 1, 2, 6, 5, c, a, x, cy, z);
  quad(mb, P, 2, 3, 7, 6, c, a, x, cy, z);
  quad(mb, P, 3, 0, 4, 7, c, a, x, cy, z);
  quad(mb, P, 4, 5, 6, 7, c, a, x, cy, z);
}

/** A house: walls, a gable roof along its long side, sometimes a lit window. */
function house(mb, x, y, z, w, d, h, rot, wall, roof, lit) {
  landHouse(mb, x, y, z, w, d, h, rot, wall, roof, lit);
}

var WINDOW = [255, 196, 110];

function tri3(mb, a, b, c, col, cx, cy, cz, alpha) {
  mb.face(a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2], col, alpha, cx, cy, cz);
}

/** An n-sided tapering column, flat-shaded: towers, stacks, trunks of landmarks. */
function column(mb, x, y0, z, y1, r0, r1, sides, c, a, jitter, seed) {
  var P0 = [];
  var P1 = [];
  for (var s = 0; s < sides; s++) {
    var ang = (s / sides) * Math.PI * 2 + 0.3;
    var j0 = jitter ? 1 + (hash2(seed + s, 11) - 0.5) * jitter : 1;
    var j1 = jitter ? 1 + (hash2(seed + s, 29) - 0.5) * jitter : 1;
    P0.push([x + Math.cos(ang) * r0 * j0, y0, z + Math.sin(ang) * r0 * j0]);
    P1.push([x + Math.cos(ang) * r1 * j1, y1, z + Math.sin(ang) * r1 * j1]);
  }
  var cy = (y0 + y1) / 2;
  for (var k = 0; k < sides; k++) {
    var n = (k + 1) % sides;
    tri3(mb, P0[k], P0[n], P1[n], c, x, cy, z, a);
    tri3(mb, P0[k], P1[n], P1[k], c, x, cy, z, a);
  }
  return P1;
}

function capFan(mb, ring, apex, c, a) {
  var cx = 0;
  var cz = 0;
  for (var i = 0; i < ring.length; i++) {
    cx += ring[i][0];
    cz += ring[i][2];
  }
  cx /= ring.length;
  cz /= ring.length;
  var cy = ring[0][1] - 5;
  for (var k = 0; k < ring.length; k++) {
    tri3(mb, ring[k], ring[(k + 1) % ring.length], apex, c, cx, cy, cz, a);
  }
}

/* An icosahedron, for clouds, boulders and the big rock. */
var ICO_V = (function () {
  var t = (1 + Math.sqrt(5)) / 2;
  var v = [[-1, t, 0], [1, t, 0], [-1, -t, 0], [1, -t, 0], [0, -1, t], [0, 1, t], [0, -1, -t],
    [0, 1, -t], [t, 0, -1], [t, 0, 1], [-t, 0, -1], [-t, 0, 1]];
  for (var i = 0; i < v.length; i++) {
    var l = Math.sqrt(v[i][0] * v[i][0] + v[i][1] * v[i][1] + v[i][2] * v[i][2]);
    v[i] = [v[i][0] / l, v[i][1] / l, v[i][2] / l];
  }
  return v;
})();
var ICO_F = [[0, 11, 5], [0, 5, 1], [0, 1, 7], [0, 7, 10], [0, 10, 11], [1, 5, 9], [5, 11, 4],
  [11, 10, 2], [10, 7, 6], [7, 1, 8], [3, 9, 4], [3, 4, 2], [3, 2, 6], [3, 6, 8], [3, 8, 9],
  [4, 9, 5], [2, 4, 11], [6, 2, 10], [8, 6, 7], [9, 8, 1]];

/** A lumpy blob: an icosahedron with each corner pushed in or out, flat-shaded. */
function blob(mb, x, y, z, rx, ry, rz, c, seed, jitter, floorY, topCol) {
  var P = [];
  for (var i = 0; i < 12; i++) {
    var j = 1 + (hash2(seed, i) - 0.5) * jitter;
    var py = y + ICO_V[i][1] * ry * j;
    if (floorY !== undefined && py < floorY) {
      py = floorY;
    }
    P.push([x + ICO_V[i][0] * rx * j, py, z + ICO_V[i][2] * rz * j]);
  }
  for (var f = 0; f < 20; f++) {
    var F = ICO_F[f];
    var cc = c;
    if (topCol && P[F[0]][1] + P[F[1]][1] + P[F[2]][1] > 3 * (y + ry * 0.35)) {
      cc = topCol;
    }
    tri3(mb, P[F[0]], P[F[1]], P[F[2]], cc, x, y, z);
  }
}

/* ---------------- trees ---------------- */

/* Trees are cards from the atlas (land.js); these are the ones world.js plants by hand. */
function conifer(mb, x, y, z, H, v) {
  landTree('conifer', x, y, z, H, v);
}

function oak(mb, x, y, z, H, v) {
  landTree('oak', x, y, z, H, v);
}

function cypress(mb, x, y, z, H, v) {
  landTree('cypress', x, y, z, H, v);
}

function palm(mb, x, y, z, H, v) {
  landTree('palm', x, y, z, H, v);
}

/* ---------------- villages ---------------- */

function buildTown(mb, z0, uc, zc, count, rng, radius) {
  var P = rowPAt(zc);
  var wall = col255(P.wall);
  var roof = col255(P.roof);
  var placed = 0;
  var tries = 0;
  // The town's grid follows the coast, so the streets read as a plan, but the plots are uneven.
  var x0a = rowXAt(Math.max(0, zc - 40));
  var x1a = rowXAt(Math.min(CHUNK, zc + 40));
  var rot = Math.atan2(x1a - x0a, Math.min(CHUNK, zc + 40) - Math.max(0, zc - 40));
  while (placed < count && tries < count * 5 && mb.room(80, 80)) {
    tries++;
    var gx = Math.round(rng.range(-1, 1) * radius / 26) * 26 + rng.range(-5, 5);
    var gz = Math.round(rng.range(-1, 1) * radius / 30) * 30 + rng.range(-5, 5);
    if (gx * gx + gz * gz > radius * radius) {
      continue;
    }
    var u = uc + gx;
    var zl = zc + gz;
    if (zl < 5 || zl > CHUNK - 5) {
      continue;
    }
    var h = gridAt(u, zl);
    if (h < 2.5 || gridSlope(u, zl) > 0.45) {
      continue;
    }
    var Pz = rowPAt(zl);
    if (Pz.road > 0.5 && Math.abs(u - roadU(z0 + zl, Pz)) < 14) {
      continue;
    }
    var x = rowXAt(zl) + u;
    var w = rng.range(9, 15);
    var d = rng.range(8, 12);
    var hh = rng.range(5, 9);
    var tint = 0.9 + rng.next() * 0.12;
    var wc = [Math.min(255, Math.round(wall[0] * tint)), Math.min(255, Math.round(wall[1] * tint)),
      Math.min(255, Math.round(wall[2] * (tint - 0.02)))];
    rng.next();
    rng.next();
    placed++;
  }
  // The dice are thrown as they always were; the town itself is laid out in land.js.
  if (placed > 3) {
    landTown(mb, z0, uc, zc, placed, radius);
  }
  return placed;
}

/* ---------------- rocks and sea stacks ---------------- */

function buildRocks(mb, sb, z0, rng) {
  var P = rowP[ROWS >> 1];
  var rock = col255(P.rock, 0.85);
  var grassCap = col255(P.grass, 0.95);
  // Boulders along a rocky waterline.
  if (P.cliffH > 30) {
    for (var b = 0; b < 26; b++) {
      var zl = rng.next() * CHUNK;
      var u = rng.range(-40, 12);
      var h = gridAt(u, zl);
      var x = rowXAt(zl) + u;
      var r = rng.range(3, 9);
      landBoulder(x, Math.max(h, -2), zl, r * 0.8, b * 31 + Math.floor(z0) % 9973);
    }
  }
  // Sea stacks: tall, irregular, grass on top, white water round the foot.
  var n = Math.floor(P.stacks * 4 + rng.next() * P.stacks * 2);
  for (var s = 0; s < n; s++) {
    var zs = rng.range(60, CHUNK - 60);
    var us = rng.range(-420, -50);
    var xs = rowXAt(zs) + us;
    var hs = rng.range(18, 34 + P.cliffH * 0.3);
    var rs = rng.range(9, 20);
    landStack(xs, zs, hs, rs, s * 17 + Math.floor(z0 / 1000));
    surfRing(sb, xs, zs, rs * 1.05, 9);
  }
}

/* ---------------- the sky: clouds, the marine layer, weather fronts ---------------- */

var SUN_TMP = [0, 0, 0];
var CLOUD_WHITE = [250, 251, 253];
var CLOUD_STORM = [118, 124, 136];


/**
 * A cumulus, built the way they grow: a flat base of wide lumps in a rough line, a heap of rounder
 * ones over the middle, and one or two towers on top - the cauliflower. Sizes and spacing are
 * drawn from the dice every time, so no two match.
 */
function cumulus(mb, ch, x, y, zl, z0, size, rng, colr) {
  var storm = colr === CLOUD_STORM;
  var depth = size * (storm ? 1.25 : 1.6);
  var lumps = [];
  var ang = rng.range(0, Math.PI);
  var ca = Math.cos(ang);
  var sa = Math.sin(ang);
  var len = size * rng.range(0.9, 1.8);
  var seed = Math.floor(zl * 7 + x);
  var nb = 3 + Math.floor(rng.next() * 3);
  for (var i = 0; i < nb; i++) {
    var t = (i / (nb - 1) - 0.5) * len + rng.range(-0.15, 0.15) * size;
    var r = size * rng.range(0.42, 0.64);
    var ox = ca * t + rng.range(-0.2, 0.2) * size;
    var oz = sa * t * 0.8 + rng.range(-0.2, 0.2) * size;
    var oy = r * 0.32;
    lumps.push(x + ox, y + oy, z0 + zl + oz, r * 0.85);
  }
  var nm = 2 + Math.floor(rng.next() * 2);
  for (var m = 0; m < nm; m++) {
    var tm = rng.range(-0.3, 0.3) * len;
    var rm = size * rng.range(0.38, 0.56);
    var mx = ca * tm + rng.range(-0.15, 0.15) * size;
    var mz = sa * tm * 0.8 + rng.range(-0.15, 0.15) * size;
    var my = size * rng.range(0.42, 0.62) * (storm ? 0.8 : 1);
    lumps.push(x + mx, y + my, z0 + zl + mz, rm * 0.85);
  }
  var nt = storm ? 1 : (rng.next() < 0.55 ? 1 : 2);
  for (var q = 0; q < nt; q++) {
    var rt = size * rng.range(0.27, 0.4);
    var tx = rng.range(-0.25, 0.25) * len * ca;
    var tz = rng.range(-0.25, 0.25) * len * sa;
    var ty = size * rng.range(0.86, 1.06) * (storm ? 0.75 : 1);
    lumps.push(x + tx, y + ty, z0 + zl + tz, rt * 0.85);
  }
  ch.clouds.push(lumps);
  SkySea.planCloud(ch, lumps, storm, seed);
  return y + depth;
}

/** The top of the white deck at a world point, -40 in clear air: how deep in the murk the camera is. */
function deckAt(x, z) {
  return SkySea.deckAt(x, z);
}

function buildSky(mb, ch, z0, rng) {
  var top = 0;
  var zr0 = wrapZ(z0);
  // Fair-weather cumulus. A few sit low enough to fly into on a strong climb.
  var nC = 2 + Math.floor(rng.next() * 3);
  for (var i = 0; i < nC; i++) {
    var zl = rng.range(0, CHUNK);
    var x = rowXAt(zl) + rng.range(-5500, 3500);
    var y = rng.range(470, 780);
    var size = rng.range(70, 190);
    top = Math.max(top, cumulus(mb, ch, x, y, zl, z0, size, rng, CLOUD_WHITE));
  }
  // The marine layer, where a fog bank lies: a white deck over the sea, spilling in over the low ground.
  top = Math.max(top, SkySea.buildDeck(ch, z0));
  // A weather front: a dark, low ceiling of cloud across the coast.
  for (var f = 0; f < FRONT_LIST.length; f++) {
    var F = FRONT_LIST[f];
    if (F.end > zr0 && F.start < zr0 + CHUNK) {
      for (var j = 0; j < 7; j++) {
        var fz = rng.range(Math.max(0, F.start - zr0), Math.min(CHUNK, F.end - zr0));
        var fx = rowXAt(fz) + rng.range(-5000, 1800);
        top = Math.max(top, cumulus(mb, ch, fx, rng.range(400, 470), fz, z0, rng.range(170, 300), rng, CLOUD_STORM));
      }
    }
  }
  SkySea.sortCards(ch);
  return top;
}

/* Weather fronts along the route: every ~14 km with a fixed jitter, 2 km across. The same
   every flight - a stretch you know is a stretch you can learn. */
var FRONT_LIST = [];
(function () {
  var names = ['a squall line', 'a rain band', 'a headwind front', 'a sea squall'];
  var i = 0;
  for (var m = 12000; m < ROUTE_LENGTH - 2500; m += 14000) {
    var centre = m + ((i * 7919) % 4200) - 2100;
    // Never on top of a landmark's photo: those need a clear view.
    var clash = false;
    for (var k = 0; k < LANDMARKS.length; k++) {
      if (Math.abs(LANDMARKS[k].z - centre) < 2500) {
        clash = true;
      }
    }
    if (!clash) {
      FRONT_LIST.push({ start: centre - 1000, end: centre + 1000, name: names[i % names.length] });
    }
    i++;
  }
})();

/* ---------------- the countryside and the shore's small change (3.32) ----------------

   "More detail, more objects, more things to look at." Spread by weight and clustered, never on
   a ruler: farmsteads and vineyards in the farm country, tors on the rough hills, cottages by the
   road, tide-cut rock shelves under the cliffs, beach huts and palm promenades by the resort
   towns, umbrellas and lifeguard towers on their beaches and buoys off the harbours. Everything is
   a few dozen triangles of vertex colour merged into the kilometre's mesh: no new draw calls. The
   beach life and buoys are near-only (in the bands, so they are trimmed behind the camera and
   never drawn past ~1.2 km); the palms go with the trees' full set; the rest is shared. */

var UMB_WHITE = [248, 248, 242];
var UMBRELLA_COLS = [[222, 64, 52], [244, 204, 66], [44, 150, 204], [242, 124, 44], [64, 172, 124],
  [232, 96, 152], [70, 96, 200]];
var TOWEL_COLS = [[250, 250, 244], [244, 204, 66], [62, 120, 210], [232, 96, 152], [240, 130, 60],
  [90, 190, 170]];
var HUT_COLS = [[244, 186, 194], [172, 212, 238], [250, 232, 152], [184, 228, 194], [246, 246, 240],
  [232, 194, 152], [204, 184, 232]];
var HUT_ROOF = [[236, 236, 230], [214, 92, 70], [70, 120, 160]];
var BARN_RED = [168, 50, 40];
var BARN_ROOF = [116, 108, 100];
var SILO = [204, 204, 198];
var SILO_CAP = [150, 156, 160];
var POND = [62, 108, 128];
var VINE = [[70, 100, 48], [88, 114, 56]];
var LIFEGUARD = [[214, 66, 50], [70, 140, 200], [240, 196, 60]];
var STILT = [236, 232, 222];
var BUOY = [[206, 52, 44], [44, 140, 80]];
var BUOY_LAMP = [255, 214, 150];

/** The beach's width at z - the same expression baseHeight uses. */
function beachWidth(z, P) {
  return P.beachW * (0.5 + 0.5 * (vnoise(z * 0.0011, 7.7) + 1));
}

/** The coast's heading at zl in the chunk (radians, as atan2(dx, dz)). */
function coastDir(zl) {
  var za = Math.max(0, zl - 30);
  var zb = Math.min(CHUNK, zl + 30);
  return Math.atan2(rowXAt(zb) - rowXAt(za), zb - za);
}

/** Ground height for a building at (u, zl), or -1e9 if it is wet, steep, on the road or carved. */
function okGround(z0, u, zl, minH, maxSlope) {
  if (zl < 8 || zl > CHUNK - 8) {
    return -1e9;
  }
  if (carveAt(wrapZ(z0 + zl))) {
    return -1e9;
  }
  var h = gridAt(u, zl);
  if (h < minH || gridSlope(u, zl) > maxSlope) {
    return -1e9;
  }
  var P = rowPAt(zl);
  if (P.road > 0.5 && Math.abs(u - roadU(z0 + zl, P)) < 24) {
    return -1e9;
  }
  return h;
}

/** A hipped cap over an upright box of w x d at height y, turned by rot. */
function roofOver(mb, x, y, z, w, d, rot, peak, c) {
  var cs = Math.cos(rot);
  var sn = Math.sin(rot);
  var ring = [];
  var L = [[-1, -1], [1, -1], [1, 1], [-1, 1]];
  for (var i = 0; i < 4; i++) {
    var lx = (L[i][0] * w) / 2 + L[i][0] * 0.5;
    var lz = (L[i][1] * d) / 2 + L[i][1] * 0.5;
    ring.push([x + lx * cs - lz * sn, y, z + lx * sn + lz * cs]);
  }
  capFan(mb, ring, [x, y + peak, z], c);
}

function buildCountry(mb, sb, z0, rng) {
  // Generous: a farm kilometre adds ~1,500 vertices, and the trees that follow stop at the cap.
  if (!mb.room(9000, 15000)) {
    return;
  }
  var P = rowP[ROWS >> 1];
  var k;
  var tries;
  // Farmsteads: a house, a red barn, a silo, a pond and a few oaks.
  var nF = 0;
  if (P.farms > 0.3) {
    nF = 1 + Math.floor(rng.next() * 2.6);
  } else if ((P.oak > 0.3 && P.dry > 0.5) || (P.cypress > 0.3 && P.town < 0.4)) {
    nF = rng.next() < 0.45 ? 1 : 0;
  }
  for (k = 0; k < nF; k++) {
    for (tries = 0; tries < 6; tries++) {
      var fu = rng.range(260, 2400);
      var fz = rng.range(50, CHUNK - 50);
      var fh = okGround(z0, fu, fz, 4, 0.22);
      if (fh > -1e8) {
        farmstead(mb, fu, fz, fh, rng, P);
        break;
      }
    }
  }
  // Vineyards on the warm slopes.
  if (P.dry > 0.45 && P.oak > 0.15 && rng.next() < 0.6) {
    vineyard(mb, z0, rng);
  }
  // Tors: knots of boulders on the rough hills.
  if (P.rough >= 8 || P.cliffH > 90 || P.stacks > 0.55 || P.dry > 0.65) {
    var nT = 1 + Math.floor(rng.next() * 2);
    for (k = 0; k < nT; k++) {
      tors(mb, z0, rng, P);
    }
  }
  // Cottages along the road between the towns.
  if (P.town < 0.45 && P.road > 0.5) {
    var nCo = Math.floor(rng.next() * 3.4);
    for (k = 0; k < nCo; k++) {
      cottage(mb, z0, rng, P, k);
    }
  }
  // Rock shelves at the foot of the cliffs, awash.
  if (P.cliffH > 30) {
    var nS = 1 + Math.floor(rng.next() * 2.5);
    var shelfRock = col255(P.rock, 0.6);
    for (k = 0; k < nS; k++) {
      var sz = rng.range(40, CHUNK - 40);
      var su = rng.range(-60, -18);
      var rx = rng.range(16, 38);
      var rz = rng.range(10, 24);
      var sx = rowXAt(sz) + su;
      landLump(sx, -0.5, sz, rx, 1.8, rz, k * 7 + Math.floor(z0 / 1000), 0, -3);
      surfRing(sb, sx, sz, Math.max(rx, rz) * 0.92, 7);
    }
  }
  // Beach huts in pastel rows behind the resort beaches.
  if (P.town > 0.45 && P.beachW > 38 && rng.next() < 0.6) {
    beachHuts(mb, z0, rng);
  }
  // Palm promenades: runs of palms along the back of the beach, with gaps.
  if (P.palm > 0.4 && P.town > 0.5) {
    promenade(mb, z0, rng);
  }
}

function farmstead(mb, u, zl, h, rng, P) {
  var rot = coastDir(zl) + (rng.next() < 0.5 ? 0 : Math.PI / 2) + rng.range(-0.15, 0.15);
  var cs = Math.cos(rot);
  var sn = Math.sin(rot);
  var x = rowXAt(zl) + u;
  house(mb, x, h, zl, 12, 9, 6, rot, col255(P.wall), col255(P.roof), true);
  // The barn, a little way off and square to the house.
  var bx = x + cs * 26 - sn * 9;
  var bz = zl + sn * 26 + cs * 9;
  if (bz > 6 && bz < CHUNK - 6) {
    var bh = gridAt(bx - rowXAt(bz), bz);
    if (bh > 3) {
      house(mb, bx, bh, bz, 20, 13, 8, rot, BARN_RED, BARN_ROOF, false);
      var sx = bx + cs * 16 + sn * 5;
      var sz = bz + sn * 16 - cs * 5;
      if (sz > 4 && sz < CHUNK - 4) {
        var sh = gridAt(sx - rowXAt(sz), sz);
        column(mb, sx, sh - 1, sz, sh + 15, 3.2, 3.2, 7, SILO);
        capFan(mb, circle(sx, sh + 15, sz, 3.2, 7), [sx, sh + 18, sz], SILO_CAP);
      }
    }
  }
  // A pond on the flat below the yard.
  var pz = zl - cs * 32;
  var px = x + sn * 32 - cs * 10;
  if (pz > 12 && pz < CHUNK - 12) {
    var pu = px - rowXAt(pz);
    if (gridSlope(pu, pz) < 0.07) {
      var ph = gridAt(pu, pz) + 0.25;
      var pr = rng.range(8, 13);
      for (var s = 0; s < 6; s++) {
        var a0 = (s / 6) * Math.PI * 2 + 0.4;
        var a1 = ((s + 1) / 6) * Math.PI * 2 + 0.4;
        var j0 = 1 + (hash2(s, Math.floor(pz)) - 0.5) * 0.5;
        var j1 = 1 + (hash2((s + 1) % 6, Math.floor(pz)) - 0.5) * 0.5;
        mb.face(px, ph, pz, px + Math.cos(a0) * pr * j0, ph, pz + Math.sin(a0) * pr * j0,
          px + Math.cos(a1) * pr * j1, ph, pz + Math.sin(a1) * pr * j1, POND, undefined, px, ph - 5, pz);
      }
    }
  }
  // Oaks round the yard.
  var nO = 2 + Math.floor(rng.next() * 2);
  for (var o = 0; o < nO; o++) {
    var ox = x + rng.range(-34, 34);
    var oz = clamp(zl + rng.range(-34, 34), 4, CHUNK - 4);
    var oh = gridAt(ox - rowXAt(oz), oz);
    if (oh > 3 && (Math.abs(ox - x) > 10 || Math.abs(oz - zl) > 10)) {
      oak(mb, ox, oh, oz, 15 * rng.range(0.85, 1.25), o + 1, P.dry > 0.5);
    }
  }
}

/** Rows of vines along the contour: the one place a ruled pattern is right, because it is. */
function vineyard(mb, z0, rng) {
  for (var tries = 0; tries < 6; tries++) {
    var u0 = rng.range(250, 1900);
    var zl0 = rng.range(30, CHUNK - 190);
    var len = rng.range(90, 150);
    var rows = 9 + Math.floor(rng.next() * 6);
    var gap = 7;
    var w = rows * gap;
    if (okGround(z0, u0, zl0, 4, 0.32) < -1e8 || okGround(z0, u0 + w, zl0, 4, 0.32) < -1e8
      || okGround(z0, u0, zl0 + len, 4, 0.32) < -1e8 || okGround(z0, u0 + w, zl0 + len, 4, 0.32) < -1e8
      || okGround(z0, u0 + w / 2, zl0 + len / 2, 4, 0.32) < -1e8) {
      continue;
    }
    landVines(mb, u0, zl0, w, len, rows);
    return;
  }
}

function tors(mb, z0, rng, P) {
  var rock = col255(P.rock, 0.95);
  for (var tries = 0; tries < 5; tries++) {
    var u = rng.range(300, 3800);
    var zl = rng.range(40, CHUNK - 40);
    var h = okGround(z0, u, zl, 25, 0.75);
    if (h < -1e8) {
      continue;
    }
    var x = rowXAt(zl) + u;
    var n = 2 + Math.floor(rng.next() * 3);
    for (var b = 0; b < n; b++) {
      var s = rng.range(5, 13) * (b === 0 ? 1.5 : 1);
      var bx = x + rng.range(-16, 16);
      var bz = clamp(zl + rng.range(-16, 16), 3, CHUNK - 3);
      var bh = gridAt(bx - rowXAt(bz), bz);
      landLump(bx, bh + s * 0.3 + landDrop(bx, bz), bz, s, s * rng.range(0.7, 1.25), s * rng.range(0.7, 1.0),
        Math.floor(bx * 3 + bz), 0);
    }
    return;
  }
}

function cottage(mb, z0, rng, P, k) {
  var zl = rng.range(20, CHUNK - 20);
  var Pz = rowPAt(zl);
  var ru = roadU(z0 + zl, Pz);
  var u = ru + (rng.next() < 0.5 ? -1 : 1) * rng.range(28, 75);
  var h = okGround(z0, u, zl, 3, 0.4);
  if (h < -1e8) {
    return;
  }
  var x = rowXAt(zl) + u;
  var rot = coastDir(zl) + rng.range(-0.25, 0.25);
  house(mb, x, h, zl, rng.range(9, 13), rng.range(7, 10), rng.range(4.5, 6.5), rot, col255(P.wall),
    col255(P.roof), rng.next() < 0.6);
  var oz = clamp(zl + rng.range(-12, 12), 4, CHUNK - 4);
  var ox = x + (rng.next() < 0.5 ? -1 : 1) * rng.range(10, 16);
  var oh = gridAt(ox - rowXAt(oz), oz);
  if (oh > 3) {
    if (P.cypress > P.oak && rng.next() < 0.6) {
      cypress(mb, ox, oh, oz, 14, k);
    } else {
      oak(mb, ox, oh, oz, 14 * rng.range(0.9, 1.2), k, P.dry > 0.5);
    }
  }
}

function beachHuts(mb, z0, rng) {
  var zl = rng.range(60, CHUNK - 260);
  var n = 5 + Math.floor(rng.next() * 7);
  var roof = HUT_ROOF[Math.floor(rng.next() * HUT_ROOF.length)];
  for (var i = 0; i < n && zl < CHUNK - 8; i++) {
    var bw = beachWidth(z0 + zl, rowPAt(zl));
    if (bw > 30) {
      var u = bw * rng.range(0.8, 0.9);
      var h = gridAt(u, zl);
      if (h > 1.2) {
        house(mb, rowXAt(zl) + u, h, zl, 5.4, 4.6, 3.4, coastDir(zl),
          HUT_COLS[Math.floor(rng.next() * HUT_COLS.length)], roof, false);
      }
    }
    zl += rng.range(7, 10.5) * (rng.next() < 0.18 ? 3 : 1);
  }
}

function promenade(mb, z0, rng) {
  var zl = rng.range(10, 140);
  while (zl < CHUNK - 10) {
    var run = 3 + Math.floor(rng.next() * 6);
    for (var i = 0; i < run && zl < CHUNK - 10; i++) {
      var bw = beachWidth(z0 + zl, rowPAt(zl));
      var u = bw + rng.range(3, 10);
      var h = gridAt(u, zl);
      if (h > 2 && gridSlope(u, zl) < 0.5) {
        palm(mb, rowXAt(zl) + u, h, zl, 18 * rng.range(0.85, 1.15), i + Math.floor(zl));
      }
      zl += rng.range(13, 22);
    }
    zl += rng.range(110, 280);
  }
}

/** A beach umbrella: six panels, every other one white, on a pole too thin to draw. */
function umbrella(mb, x, y, z, r, c, rot) {
  var h = 2.8;
  var ay = y + h + r * 0.42;
  for (var k = 0; k < 6; k++) {
    var a0 = (k / 6) * Math.PI * 2 + rot;
    var a1 = ((k + 1) / 6) * Math.PI * 2 + rot;
    mb.face(x, ay, z, x + Math.cos(a0) * r, y + h, z + Math.sin(a0) * r, x + Math.cos(a1) * r, y + h,
      z + Math.sin(a1) * r, k & 1 ? UMB_WHITE : c, undefined, x, y + h - 3, z);
  }
}

function towel(mb, x, y, z, c, rot) {
  var cs = Math.cos(rot);
  var sn = Math.sin(rot);
  var hw = 1.1;
  var hl = 2.1;
  var ax = x - hw * cs + hl * sn;
  var az = z - hw * sn - hl * cs;
  var bx = x + hw * cs + hl * sn;
  var bz = z + hw * sn - hl * cs;
  var cx = x + hw * cs - hl * sn;
  var cz = z + hw * sn + hl * cs;
  var dx = x - hw * cs - hl * sn;
  var dz = z - hw * sn + hl * cs;
  mb.face(ax, y, az, bx, y, bz, cx, y, cz, c, undefined, x, y - 5, z);
  mb.face(ax, y, az, cx, y, cz, dx, y, dz, c, undefined, x, y - 5, z);
}

function lifeguard(mb, x, y, z, rot, c) {
  column(mb, x, y - 1, z, y + 4.2, 0.8, 0.6, 4, STILT);
  box(mb, x, y + 4.2, z, 4.6, 3.8, 2.8, rot, c);
  roofOver(mb, x, y + 7.0, z, 4.6, 3.8, rot, 1.4, STILT);
}

/** Near-only small things, filed into the bands so the camera's own band trims them. */
function buildBeachLife(mb, z0, rng) {
  if (!mb.room(6000, 9000)) {
    return;
  }
  var P = rowP[ROWS >> 1];
  if (P.town > 0.25 && P.beachW > 26) {
    var clusters = 1 + Math.floor(rng.next() * (1 + P.town * 2));
    for (var c = 0; c < clusters; c++) {
      var zc = rng.range(50, CHUNK - 50);
      var bw = beachWidth(z0 + zc, rowPAt(zc));
      if (bw < 20 || carveAt(wrapZ(z0 + zc))) {
        continue;
      }
      var n = 4 + Math.floor(rng.next() * 11);
      for (var i = 0; i < n; i++) {
        var zl = zc + rng.range(-1, 1) * (20 + 35 * rng.next());
        var u = bw * rng.range(0.28, 0.78);
        if (zl < 3 || zl > CHUNK - 3) {
          continue;
        }
        var h = gridAt(u, zl);
        if (h < 1.1) {
          continue;
        }
        var x = rowXAt(zl) + u;
        umbrella(mb, x, h, zl, rng.range(2.3, 2.9), UMBRELLA_COLS[Math.floor(rng.next() * UMBRELLA_COLS.length)], rng.next() * 3);
        if (rng.next() < 0.55) {
          towel(mb, x + rng.range(2.6, 4.6), h + 0.15, zl + rng.range(-2, 2),
            TOWEL_COLS[Math.floor(rng.next() * TOWEL_COLS.length)], rng.next() * 3);
        }
      }
      if (rng.next() < 0.65) {
        var lz = clamp(zc + rng.range(-70, 70), 5, CHUNK - 5);
        var lbw = beachWidth(z0 + lz, rowPAt(lz));
        var lu = lbw * 0.52;
        var lh = gridAt(lu, lz);
        if (lh > 1.1) {
            lifeguard(mb, rowXAt(lz) + lu, lh, lz, coastDir(lz), LIFEGUARD[Math.floor(rng.next() * LIFEGUARD.length)]);
        }
      }
    }
  }
  // Buoys marking the way in to the towns' moorings, red to one side and green to the other.
  if (P.town > 0.4) {
    var nb = 2 + Math.floor(rng.next() * 4);
    var bz = rng.range(120, CHUNK - 120);
    var bu = -rng.range(100, 280);
    var dir = rng.next() < 0.5 ? 1 : -1;
    for (var b = 0; b < nb; b++) {
      var zb = bz + dir * b * rng.range(55, 110);
      var ub = bu + rng.range(-25, 25) + (b & 1 ? 30 : 0);
      if (zb < 4 || zb > CHUNK - 4 || gridAt(ub, zb) > -2.5) {
        continue;
      }
      var xb = rowXAt(zb) + ub;
      column(mb, xb, -2, zb, 2.4, 1.0, 0.6, 5, BUOY[b & 1]);
      column(mb, xb, 2.4, zb, 3.2, 0.4, 0.4, 4, BUOY_LAMP, 60);
    }
  }
}

/* ---------------- sights for the actor pass (3.32) ----------------

   Ships far out on the haze, balloons over the farm country, paragliders working the lift on the
   bluffs. Positions only, planned once per kilometre; fly.js moves and draws them. */

var GLIDER_COLS = [[236, 72, 60], [250, 200, 60], [60, 160, 220], [120, 210, 120], [236, 120, 200], [250, 140, 50]];
var BALLOON_COLS = [[[230, 70, 60], [250, 210, 80]], [[60, 120, 210], [250, 250, 244]], [[240, 140, 50], [130, 60, 150]],
  [[70, 170, 110], [250, 230, 120]], [[220, 60, 120], [80, 200, 210]]];

function planSights(ch, z0, rng) {
  var P = rowP[ROWS >> 1];
  if (rng.next() < 0.38) {
    var zl = rng.range(0, CHUNK);
    var sx = rowXAt(zl) - rng.range(2600, 6200);
    // A ship sails at most SHIP_RUN either way; it must stay well off the coast all that way.
    var clear = true;
    for (var dz = -SHIP_RUN; dz <= SHIP_RUN; dz += 500) {
      if (shoreX(z0 + zl + dz) - sx < 1500) {
        clear = false;
      }
    }
    if (clear) {
      ch.ships.push({ x: sx, z: z0 + zl, dir: rng.next() < 0.5 ? 1 : -1, speed: rng.range(4, 8),
        kind: Math.floor(rng.next() * 3), seed: Math.floor(rng.next() * 1000) });
    }
  }
  if (P.farms > 0.3 || (P.dry > 0.6 && P.hill > 150)) {
    var nb = Math.floor(rng.next() * 2.3 * Math.max(P.farms, 0.5));
    for (var b = 0; b < nb; b++) {
      var bz = rng.range(0, CHUNK);
      var bu = rng.range(250, 3200);
      // They drift 140 m either way: clear the highest ground in that box.
      var g = Math.max(0, highGround(bu, bz, 150));
      ch.balloons.push({ x: rowXAt(bz) + bu, y: g + rng.range(150, 460), z: z0 + bz,
        phase: rng.next() * 6.28, cols: BALLOON_COLS[Math.floor(rng.next() * BALLOON_COLS.length)] });
    }
  }
  if (P.lift > 0.5 && P.cliffH > 40) {
    var ng = Math.floor(rng.next() * 3.2);
    for (var q = 0; q < ng; q++) {
      var gz = rng.range(0, CHUNK);
      var gu = P.beachW + P.cliffRun + rng.range(-40, 140);
      var gr = rng.range(60, 140);
      var top = Math.max(30, highGround(gu, gz, gr));
      ch.gliders.push({ x: rowXAt(gz) + gu, y: top + rng.range(60, 170), z: z0 + gz, r: gr,
        speed: rng.range(0.1, 0.2) * (rng.next() < 0.5 ? 1 : -1), phase: rng.next() * 6.28,
        col: GLIDER_COLS[Math.floor(rng.next() * GLIDER_COLS.length)] });
    }
  }
}

var SHIP_RUN = 1500;

/** The highest ground at five points of a box r either way of (u, zl), clamped to the chunk. */
function highGround(u, zl, r) {
  var h = gridAt(u, zl);
  h = Math.max(h, gridAt(u + r, clamp(zl, 0, CHUNK)), gridAt(Math.max(0, u - r), zl));
  h = Math.max(h, gridAt(u, clamp(zl + r, 0, CHUNK)), gridAt(u, clamp(zl - r, 0, CHUNK)));
  return h;
}

/* ---------------- life: boats and gulls, placed once per chunk ---------------- */

function planLife(ch, z0, rng) {
  var P = rowP[ROWS >> 1];
  var nb = 1 + Math.floor(rng.next() * 2 + P.town * 2.5);
  for (var b = 0; b < nb; b++) {
    var zl = rng.range(0, CHUNK);
    var u = -rng.range(150, 2600);
    if (gridAt(u, zl) > -3) {
      continue;
    }
    ch.boats.push({ x: rowXAt(zl) + u, z: z0 + zl, heading: (rng.next() < 0.5 ? 0 : Math.PI) + rng.range(-0.4, 0.4),
      speed: rng.range(3, 7), kind: rng.next() < 0.6 ? 0 : 1, seed: b + Math.floor(z0) });
  }
  if (P.cliffH > 25 || P.town > 0.4) {
    var ng = 1 + Math.floor(rng.next() * 2);
    for (var g = 0; g < ng; g++) {
      var gz = rng.range(0, CHUNK);
      var gu = rng.range(-180, 120);
      ch.gulls.push({ x: rowXAt(gz) + gu, y: Math.max(25, gridAt(Math.max(0, gu), gz)) + rng.range(25, 80),
        z: z0 + gz, r: rng.range(35, 90), n: 2 + Math.floor(rng.next() * 3), phase: rng.next() * 6.28,
        speed: rng.range(0.15, 0.3) * (rng.next() < 0.5 ? 1 : -1) });
    }
  }
}

/* ---------------- landmarks ---------------- */

var WHITE = [242, 240, 234];
var RED = [184, 52, 40];
var DARK = [52, 52, 58];
var CONCRETE = [196, 192, 184];
var BRIDGE_RED = [196, 74, 40];
var LAMP = [255, 222, 140];

function buildLandmark(mb, sb, ch, L, z0, lapZ) {
  var zl = (lapZ + L.z) - z0;
  var P = rowPAt(zl);
  var x0 = rowXAt(zl);
  var top = 60;
  var u;
  var x;
  var h;
  switch (L.kind) {
    case 'bridge':
      return buildBridge(mb, sb, z0, lapZ);
    case 'lighthouse':
      u = Math.max(P.beachW * 1.2 + P.cliffRun * 0.9 + 12, 30);
      x = x0 + u;
      h = gridAt(u, zl);
      lighthouse(mb, ch, x, h, zl, z0, 34);
      house(mb, x + 18, gridAt(u + 18, zl + 12), zl + 12, 12, 9, 6, 0.2, WHITE, RED, true);
      return h + 50;
    case 'town':
      buildTown(mb, z0, Math.max(L.u, P.beachW * 1.4 + P.cliffRun + 40), zl, 70, new Rng(L.index * 977), 380);
      // A church or a tower in the middle, so the village has a shape from the air.
      var tu = Math.max(L.u, P.beachW * 1.4 + P.cliffRun + 40);
      var tx = x0 + tu;
      var th = gridAt(tu, zl);
      mb.skin = { cell: 'wallS', w: 9, h: 9 };
      box(mb, tx, th - 2, zl, 9, 9, 26, 0, WHITE);
      mb.skin = null;
      capFan(mb, [[tx - 5, th + 24, zl - 5], [tx + 5, th + 24, zl - 5], [tx + 5, th + 24, zl + 5], [tx - 5, th + 24, zl + 5]], [tx, th + 36, zl], col255(P.roof));
      return th + 40;
    case 'seaarch':
      seaArch(mb, sb, x0 + L.u, zl, col255(P.rock, 0.85), col255(P.grass), L.index);
      return 60;
    case 'pier':
      pier(mb, sb, ch, x0, zl, P, z0, false);
      buildTown(mb, z0, Math.max(80, P.beachW * 1.4 + 30), zl, 40, new Rng(L.index * 31), 300);
      return 40;
    case 'harbour':
      harbour(mb, sb, ch, x0, zl, P, z0, L.index);
      buildTown(mb, z0, Math.max(90, P.beachW * 1.4 + 30), zl, 55, new Rng(L.index * 53), 340);
      return 50;
    case 'grove':
      for (var g = 0; g < 26; g++) {
        var gr = new Rng(L.index * 100 + g);
        var gu = L.u + gr.range(-180, 260);
        var gz = zl + gr.range(-260, 260);
        var gh = gridAt(gu, gz);
        if (gh > 3) {
          conifer(mb, rowXAt(gz) + gu, gh, gz, gr.range(105, 150), g);
        }
      }
      return 160;
    case 'stacks':
      for (var s = 0; s < 7; s++) {
        var sr = new Rng(L.index * 50 + s);
        var su = sr.range(-420, -70);
        var sz = zl + sr.range(-320, 320);
        var sx = rowXAt(sz) + su;
        var srad = sr.range(12, 26);
        landStack(sx, sz, sr.range(45, 95), srad, L.index * 9 + s);
        surfRing(sb, sx, sz, srad * 1.05, 11);
      }
      return 100;
    case 'lone':
      x = x0 + L.u;
      landLump(x, -3, zl, 26, 14, 20, L.index * 7, 1, -12);
      surfRing(sb, x, zl, 25, 10);
      cypress(mb, x - 2, 9, zl, 22, 1);
      return 40;
    case 'archbridge':
      return archBridge(mb, x0, zl, z0, P);
    case 'falls':
      return waterfall(mb, sb, ch, x0, zl, z0, P);
    case 'castle':
      u = L.u;
      x = x0 + u;
      h = gridAt(u, zl);
      mb.skin = { cell: 'manor', w: 22, h: 12 };
      box(mb, x, h - 2, zl, 64, 26, 24, 0.1, WHITE);
      box(mb, x + 20, h - 2, zl + 30, 30, 18, 16, 0.1, WHITE);
      for (var t = -1; t <= 1; t += 2) {
        var twx = x - 30 * Math.cos(0.1) * t;
        var twz = zl - 30 * Math.sin(0.1) * t;
        box(mb, twx, h - 2, twz, 13, 13, 46, 0.1, WHITE);
        capFan(mb, [[twx - 8, h + 44, twz - 8], [twx + 8, h + 44, twz - 8], [twx + 8, h + 44, twz + 8], [twx - 8, h + 44, twz + 8]], [twx, h + 62, twz], RED);
      }
      mb.skin = null;
      house(mb, x, h + 21, zl, 64, 26, 2, 0.1, WHITE, RED, false);
      for (var cy = 0; cy < 14; cy++) {
        var cr = new Rng(cy * 7 + 5);
        var ang = cr.range(0, 6.28);
        var cu = u + Math.cos(ang) * cr.range(70, 150);
        var cz = zl + Math.sin(ang) * cr.range(70, 150);
        cypress(mb, rowXAt(cz) + cu, gridAt(cu, cz), cz, cr.range(14, 20), cy);
      }
      return h + 70;
    case 'barn':
      u = L.u;
      x = x0 + u;
      h = gridAt(u, zl);
      house(mb, x, h, zl, 34, 20, 12, 0.3, [176, 48, 38], [210, 206, 196], false);
      column(mb, x + 24, h - 2, zl + 16, h + 26, 6, 6, 8, [190, 190, 186]);
      capFan(mb, circle(x + 24, h + 26, zl + 16, 6, 8), [x + 24, h + 31, zl + 16], [150, 150, 150]);
      house(mb, x - 50, gridAt(u - 50, zl - 40), zl - 40, 16, 12, 7, 0.3, WHITE, [90, 70, 60], true);
      return h + 40;
    case 'dome':
      x = x0 + L.u;
      thunderRock(mb, x, zl, col255(P.rock, 0.7), col255(P.grass, 0.85), L.index);
      surfRing(sb, x, zl, 150, 18);
      return 160;
    case 'mission':
      u = L.u;
      buildTown(mb, z0, u + 120, zl, 50, new Rng(L.index * 61), 320);
      x = x0 + u;
      h = gridAt(u, zl);
      house(mb, x, h, zl, 48, 18, 13, 0.1, WHITE, [186, 86, 54], false);
      box(mb, x - 28, h - 2, zl - 4, 10, 10, 32, 0.1, WHITE);
      capFan(mb, [[x - 34, h + 30, zl - 10], [x - 22, h + 30, zl - 10], [x - 22, h + 30, zl + 2], [x - 34, h + 30, zl + 2]], [x - 28, h + 40, zl - 4], [186, 86, 54]);
      return h + 45;
    case 'ferris':
      pier(mb, sb, ch, x0, zl, P, z0, true);
      buildTown(mb, z0, Math.max(90, P.beachW * 1.4 + 30), zl, 60, new Rng(L.index * 71), 380);
      return 110;
    default:
      return top;
  }
}

function circle(x, y, z, r, n) {
  var out = [];
  for (var i = 0; i < n; i++) {
    var a = (i / n) * Math.PI * 2;
    out.push([x + Math.cos(a) * r, y, z + Math.sin(a) * r]);
  }
  return out;
}

function lighthouse(mb, ch, x, y, zl, z0, H) {
  var b = y - 3;
  column(mb, x, b, zl, y + H * 0.55, 4.4, 3.5, 8, WHITE);
  column(mb, x, y + H * 0.55, zl, y + H * 0.72, 3.5, 3.2, 8, RED);
  column(mb, x, y + H * 0.72, zl, y + H, 3.2, 2.9, 8, WHITE);
  column(mb, x, y + H, zl, y + H + 0.9, 4.0, 4.0, 8, DARK);
  column(mb, x, y + H + 0.9, zl, y + H + 4.2, 2.3, 2.3, 8, LAMP, 70);
  var cap = column(mb, x, y + H + 4.2, zl, y + H + 4.6, 3.0, 3.0, 8, RED);
  capFan(mb, cap, [x, y + H + 8, zl], RED);
  ch.lamps.push({ x: x, y: y + H + 2.6, z: z0 + zl, beam: true });
}

function seaArch(mb, sb, x, zl, rock, grass, seed) {
  var H = 42;
  var legs = [-34, 34];
  for (var i = 0; i < 2; i++) {
    surfRing(sb, x, zl + legs[i], 16, 10);
  }
  landArch(x, zl, H, seed);
}

function thunderRock(mb, x, zl, rock, grass, seed) {
  // A rounded dome with a shoulder.
  landLump(x, 40, zl, 150, 135, 125, seed * 11, 0.35, -12);
  landLump(x + 60, 20, zl + 70, 95, 80, 85, seed * 13, 0.5, -12);
}

function pier(mb, sb, ch, x0, zl, P, z0, wheel) {
  var len = wheel ? 430 : 330;
  var y = 7;
  var start = x0 + Math.max(20, P.beachW * 0.6);
  var end = x0 - len;
  mb.skin = { cell: 'planks', w: 12, h: 12 };
  beam(mb, start, y, zl, end, y, zl, 12, 1.6, [214, 184, 150]);
  mb.skin = null;
  for (var p = start - 10; p > end; p -= 28) {
    beam(mb, p, y - 0.8, zl - 4.5, p, -6, zl - 4.5, 1.2, 1.2, [110, 92, 74]);
    beam(mb, p, y - 0.8, zl + 4.5, p, -6, zl + 4.5, 1.2, 1.2, [110, 92, 74]);
  }
  house(mb, end + 16, y + 0.8, zl, 26, 16, 6, 0, [240, 236, 226], [70, 110, 140], true);
  surfRing(sb, end + 10, zl, 10, 6);
  if (wheel) {
    ferrisWheel(mb, ch, end + 80, y + 0.8, zl, z0);
    house(mb, end + 140, y + 0.8, zl + 2, 34, 12, 7, 0, [248, 220, 196], [190, 60, 70], true);
  }
  ch.boats.push({ x: end - 120, z: z0 + zl + 140, heading: 0.3, speed: 0, kind: 0, seed: 5 });
}

function ferrisWheel(mb, ch, x, y, zl, z0) {
  var R = 42;
  var cy = y + R + 6;
  var seg = 20;
  var COLS = [[255, 120, 150], [120, 220, 255], [255, 230, 120]];
  for (var side = -1; side <= 1; side += 2) {
    var px = x + side * 3;
    for (var s = 0; s < seg; s++) {
      var a0 = (s / seg) * Math.PI * 2;
      var a1 = ((s + 1) / seg) * Math.PI * 2;
      beam(mb, px, cy + Math.sin(a0) * R, zl + Math.cos(a0) * R, px, cy + Math.sin(a1) * R, zl + Math.cos(a1) * R,
        1.4, 1.4, COLS[s % 3], 110);
      if (s % 2 === 0) {
        beam(mb, px, cy, zl, px, cy + Math.sin(a0) * R, zl + Math.cos(a0) * R, 0.8, 0.8, WHITE);
      }
    }
    beam(mb, px, y, zl - 26, px, cy, zl, 2, 2, WHITE);
    beam(mb, px, y, zl + 26, px, cy, zl, 2, 2, WHITE);
  }
  for (var g = 0; g < 10; g++) {
    var ag = (g / 10) * Math.PI * 2;
    box(mb, x, cy + Math.sin(ag) * R - 4, zl + Math.cos(ag) * R, 4, 4, 3.5, 0, COLS[g % 3]);
  }
  ch.lamps.push({ x: x, y: cy, z: z0 + zl, beam: false, wheel: true });
}

function harbour(mb, sb, ch, x0, zl, P, z0, seed) {
  // A breakwater arm: out from the shore, then along it, sheltering the boats.
  var rock = [120, 116, 110];
  var outX = x0 - 320;
  mb.skin = { cell: 'stone', top: 'concrete', w: 16, h: 9 };
  beam(mb, x0 + 20, 2, zl - 220, outX, 2, zl - 220, 9, 7, [176, 170, 160]);
  beam(mb, outX, 2, zl - 220, outX - 20, 2, zl + 200, 9, 7, [176, 170, 160]);
  mb.skin = null;
  landRubble(x0 + 20, zl - 220, outX, zl - 220, seed);
  landRubble(outX, zl - 220, outX - 20, zl + 200, seed + 5);
  surfRing(sb, outX - 20, zl + 200, 9, 8);
  column(mb, outX - 20, 5, zl + 200, 17, 2.2, 1.8, 6, RED);
  column(mb, outX - 20, 17, zl + 200, 19.5, 1.5, 1.5, 6, LAMP, 70);
  ch.lamps.push({ x: outX - 20, y: 18.5, z: z0 + zl + 200, beam: false });
  // Moored boats inside it.
  for (var b = 0; b < 9; b++) {
    var br = new Rng(seed * 17 + b);
    ch.boats.push({ x: x0 - br.range(60, 280), z: z0 + zl + br.range(-180, 160), heading: br.range(0, 6.28),
      speed: 0, kind: br.next() < 0.5 ? 0 : 1, seed: b + seed });
  }
}

function archBridge(mb, x0, zl, z0, P) {
  var z = z0 + zl;
  var ru = roadU(z, P);
  var x = shoreX(z) + ru;
  var deck = roadH(z);
  var bed = 4 + Math.max(0, ru) * 0.045;
  beam(mb, x, deck - 1.2, zl - 150, x, deck - 1.2, zl + 150, 11, 2.2, CONCRETE);
  // Two parallel arch ribs from the ravine sides, rising to just under the deck.
  var span = 105;
  var segs = 12;
  for (var side = -1; side <= 1; side += 2) {
    var ax = x + side * 3.5;
    var prev = null;
    for (var s = 0; s <= segs; s++) {
      var t = s / segs;
      var az = zl - span + t * span * 2;
      var ay = bed + 18 + (deck - 6 - bed - 18) * Math.sin(t * Math.PI);
      if (prev) {
        beam(mb, ax, prev[0], prev[1], ax, ay, az, 2.8, 3.4, CONCRETE);
        if (s % 2 === 0 && s > 0 && s < segs) {
          beam(mb, ax, ay, az, ax, deck - 2, az, 1.8, 1.8, CONCRETE);
        }
      }
      prev = [ay, az];
    }
  }
  return deck + 10;
}

function waterfall(mb, sb, ch, x0, zl, z0, P) {
  // Down the cliff face into the cove: a ribbon of white water following the rock, a little proud.
  var pts = [];
  var uTop = 385;
  var uBot = 195;
  for (var s = 0; s <= 10; s++) {
    var u = uTop - (s / 10) * (uTop - uBot);
    pts.push([x0 + u - 3, heightU(u, z0 + zl, P) + 2.5, zl]);
  }
  var FALL = [236, 244, 255];
  mb.flag = 20;
  var first = mb.nv;
  for (var k = 0; k < pts.length - 1; k++) {
    var a = pts[k];
    var b = pts[k + 1];
    var w = 8 + k * 0.9;
    // Two sheets, the inner one narrower and a little proud, so the strands part and cross.
    for (var sheet = 0; sheet < 2; sheet++) {
      var wa = sheet ? w * 0.5 : w;
      var px = sheet * -1.6;
      var sh = sheet ? 2.5 * Math.sin(k * 1.3) : 0;
      var s2 = sheet ? 2.5 * Math.sin((k + 1) * 1.3) : 0;
      landFace(mb, [b[0] + px, b[1], b[2] + s2 - wa - 0.6], [b[0] + px, b[1], b[2] + s2 + wa + 0.6], [a[0] + px, a[1], a[2] + sh + wa], [a[0] + px, a[1], a[2] + sh - wa],
        'fall', sheet, 1 - sheet, 0, 0.5, FALL, 150);
    }
  }
  mb.flag = 0;
  // One light all the way down: white water glows, whichever way the rock behind it leans.
  for (var q = first * 24 + 12; q < mb.nv * 24; q += 24) {
    mb.b[q] = -80;
    mb.b[q + 1] = 92;
    mb.b[q + 2] = 34;
  }
  var foot = pts[pts.length - 1];
  surfRing(sb, foot[0] - 10, zl, 14, 12);
  ch.spray.push({ x: foot[0] - 16, y: Math.max(1, foot[1]), z: z0 + zl - 11, kind: 'mist' });
  ch.spray.push({ x: foot[0] - 14, y: Math.max(1, foot[1]), z: z0 + zl + 12, kind: 'mist' });
  ch.spray.push({ x: foot[0] - 8, y: Math.max(1, foot[1]), z: z0 + zl, kind: 'mist' });
  return pts[0][1] + 20;
}

function buildBridge(mb, sb, z0, lapZ) {
  var zc = lapZ + BRIDGE.z - z0;
  var x = BRIDGE_X();
  var hw = 13;
  var towerH = 227;
  var deckY = 72;
  // Towers on their piers, each two legs braced by struts.
  for (var t = -1; t <= 1; t += 2) {
    var tz = zc + t * 640;
    box(mb, x, -12, tz, 40, 22, 20, 0, [120, 118, 112]);
    surfRing(sb, x, tz, 22, 10);
    for (var leg = -1; leg <= 1; leg += 2) {
      beam(mb, x + leg * hw, 4, tz, x + leg * hw * 0.85, towerH, tz, 8, 9, BRIDGE_RED);
    }
    var struts = [deckY - 6, 128, 172, 212];
    for (var s = 0; s < struts.length; s++) {
      var sw = 1 - (struts[s] / towerH) * 0.15;
      beam(mb, x - hw * sw, struts[s], tz, x + hw * sw, struts[s], tz, 6, 7, BRIDGE_RED);
    }
  }
  // The deck, following the road's gentle arch.
  var step = 100;
  for (var dz = -1150; dz < 1150; dz += step) {
    var ya = roadH(z0 + zc + dz) - 1.5;
    var yb = roadH(z0 + zc + dz + step) - 1.5;
    mb.skin = { cell: 'steel', top: 'street', w: 28, h: 28 };
    beam(mb, x, ya, zc + dz, x, yb, zc + dz + step, hw * 2 + 2, 6, BRIDGE_RED);
    mb.skin = null;
  }
  // Main cables: a parabola between the towers, falling to the anchorages either side.
  for (var side = -1; side <= 1; side += 2) {
    var cx = x + side * hw * 0.88;
    var prev = null;
    for (var cz = -1100; cz <= 1100; cz += 50) {
      var a = Math.abs(cz);
      var cyv;
      if (a <= 640) {
        cyv = deckY + 6 + (towerH - deckY - 6) * (cz / 640) * (cz / 640);
      } else {
        var k = (a - 640) / 460;
        cyv = towerH - (towerH - deckY - 2) * (1 - (1 - k) * (1 - k));
      }
      if (prev) {
        beam(mb, cx, prev[0], zc + prev[1], cx, cyv, zc + cz, 2, 2, BRIDGE_RED);
        if (a < 620 && Math.round(cz) % 100 === 0) {
          beam(mb, cx, cyv, zc + cz, cx, deckY + 2, zc + cz, 0.7, 0.7, BRIDGE_RED);
        }
      }
      prev = [cyv, cz];
    }
  }
  // Anchorages.
  for (var e = -1; e <= 1; e += 2) {
    var az = zc + e * 1150;
    box(mb, x, roadH(z0 + az) - 25, az, 44, 40, 24, 0, CONCRETE);
  }
  // The harbour city behind, round the bay.
  var rng = new Rng(4242);
  for (var b = 0; b < 46; b++) {
    var bu = rng.range(1500, 4300);
    var bz = zc + (rng.next() < 0.5 ? -1 : 1) * rng.range(1150, 2300);
    if (bz < -1500 || bz > CHUNK + 1500) {
      continue;
    }
    var bx = shoreX(z0 + bz) + bu;
    var bh = heightAt(bx, z0 + bz);
    if (bh < 4) {
      continue;
    }
    var tall = rng.range(18, 34) + (bu < 2600 ? rng.range(10, 80) : 0);
    var w = rng.range(18, 30);
    mb.skin = { cell: 'block', top: 'concrete', w: 20, h: 16 };
    box(mb, bx, bh - 3, bz, w, w * rng.range(0.7, 1.3), tall, rng.range(0, 1), [208, 206, 200]);
    mb.skin = null;
    // Lit floors near the top, for the city at dusk.
    box(mb, bx, bh + tall * 0.55, bz, w + 0.4, w * 0.7 + 0.4, tall * 0.3, 0, WINDOW, 120);
  }
  return towerH + 10;
}

/* ---------------- actors: the birds, boats, cars and whales drawn each frame ----------------

   These write unindexed, flat-shaded triangles straight into the frame's dynamic buffer,
   positioned relative to the camera. A basis (F forward, U up, S right) orients each one. */

var aTmpA = [0, 0, 0];
var aTmpB = [0, 0, 0];
var aTmpC = [0, 0, 0];

function xf(out, px, py, pz, F, U, S, lx, ly, lz, sc) {
  out[0] = px + (S[0] * lx + U[0] * ly + F[0] * lz) * sc;
  out[1] = py + (S[1] * lx + U[1] * ly + F[1] * lz) * sc;
  out[2] = pz + (S[2] * lx + U[2] * ly + F[2] * lz) * sc;
  return out;
}

/** A triangle in the actor's own frame; (cx, cy, cz) local point it faces away from. */
function atri(mb, px, py, pz, F, U, S, sc, a, b, c, col, alpha, cx, cy, cz) {
  xf(aTmpA, px, py, pz, F, U, S, a[0], a[1], a[2], sc);
  xf(aTmpB, px, py, pz, F, U, S, b[0], b[1], b[2], sc);
  xf(aTmpC, px, py, pz, F, U, S, c[0], c[1], c[2], sc);
  var ox = px + (S[0] * cx + U[0] * cy + F[0] * cz) * sc;
  var oy = py + (S[1] * cx + U[1] * cy + F[1] * cz) * sc;
  var oz = pz + (S[2] * cx + U[2] * cy + F[2] * cz) * sc;
  mb.face(aTmpA[0], aTmpA[1], aTmpA[2], aTmpB[0], aTmpB[1], aTmpB[2], aTmpC[0], aTmpC[1], aTmpC[2],
    col, alpha, ox, oy, oz);
}

/* A gull too far off for the real one (bird.js): white body, grey arms, black hands. */
var FAR_ARM = [168, 177, 188];
var FAR_TIP = [46, 48, 54];
var FAR_WHITE = [240, 241, 238];
var FG = { nose: [0, 0.06, 0.95], tail: [0, 0.05, -0.95], lft: [-0.17, 0.02, 0.05], rgt: [0.17, 0.02, 0.05], bot: [0, -0.16, 0.05],
  shF: [0, 0.06, 0.32], shB: [0, 0.05, -0.32], wrF: [0, 0, 0.44], wrB: [0, 0, -0.22], tip: [0, 0, -0.42], hand: [0, 0, 0.02] };

function drawFarGull(mb, px, py, pz, F, U, S, sc, flap) {
  if (!mb.room(36, 0)) {
    return;
  }
  var up = 0.14 + flap * 0.6;
  var over = up - 0.42 - flap * 0.15;
  for (var s = -1; s <= 1; s += 2) {
    var wx = 0.1 + 0.66 * Math.cos(up);
    var wy = 0.06 + 0.66 * Math.sin(up);
    var tx = wx + 0.92 * Math.cos(over);
    var ty = wy + 0.92 * Math.sin(over);
    FG.shF[0] = FG.shB[0] = s * 0.1;
    FG.wrF[0] = FG.wrB[0] = s * wx;
    FG.wrF[1] = wy;
    FG.wrB[1] = wy - 0.02;
    FG.hand[0] = s * (wx + tx) * 0.5;
    FG.hand[1] = (wy + ty) * 0.5;
    FG.tip[0] = s * tx;
    FG.tip[1] = ty;
    atri(mb, px, py, pz, F, U, S, sc, FG.shF, FG.wrF, FG.wrB, FAR_ARM, 255, 0, -2, 0);
    atri(mb, px, py, pz, F, U, S, sc, FG.shF, FG.wrB, FG.shB, FAR_ARM, 255, 0, -2, 0);
    atri(mb, px, py, pz, F, U, S, sc, FG.wrF, FG.hand, FG.wrB, FAR_ARM, 255, 0, -2, 0);
    atri(mb, px, py, pz, F, U, S, sc, FG.hand, FG.tip, FG.wrB, FAR_TIP, 255, 0, -2, 0);
  }
  atri(mb, px, py, pz, F, U, S, sc, FG.nose, FG.rgt, FG.lft, FAR_WHITE, 255, 0, -2, 0);
  atri(mb, px, py, pz, F, U, S, sc, FG.tail, FG.rgt, FG.lft, FAR_WHITE, 255, 0, -2, 0);
  atri(mb, px, py, pz, F, U, S, sc, FG.nose, FG.rgt, FG.bot, FAR_WHITE, 255, 0, 0.2, 0);
  atri(mb, px, py, pz, F, U, S, sc, FG.nose, FG.lft, FG.bot, FAR_WHITE, 255, 0, 0.2, 0);
}

var CAR_COLS = [[200, 40, 40], [40, 90, 190], [235, 235, 230], [40, 40, 44], [230, 180, 40], [60, 140, 90]];

var CAR_CAB_COLS = [];
for (var cci = 0; cci < CAR_COLS.length; cci++) {
  var ccc = CAR_COLS[cci];
  CAR_CAB_COLS.push([Math.round(ccc[0] * 0.6), Math.round(ccc[1] * 0.6), Math.round(ccc[2] * 0.65)]);
}

function boxCorners(hw, y0, hl, h) {
  var y1 = y0 + h;
  return { cy: (y0 + y1) / 2, P: [[-hw, y0, -hl], [hw, y0, -hl], [hw, y0, hl], [-hw, y0, hl],
    [-hw, y1, -hl], [hw, y1, -hl], [hw, y1, hl], [-hw, y1, hl]] };
}
var CAR_BODY = boxCorners(1.6, 0, 4.4, 1.3);
var CAR_CAB = boxCorners(1.35, 1.3, 2.2, 0.9);
var BOAT_CAB = boxCorners(1.6, 1.2, 1.8, 2.2);
var LAMP_L = [[1.2, 0.5, 4.45], [0.5, 0.5, 4.45], [0.85, 1.0, 4.45]];
var LAMP_R = [[-1.2, 0.5, 4.45], [-0.5, 0.5, 4.45], [-0.85, 1.0, 4.45]];
var BOX_Q = [[4, 5, 6, 7], [0, 1, 5, 4], [1, 2, 6, 5], [2, 3, 7, 6], [3, 0, 4, 7]];

function drawCar(mb, px, py, pz, F, U, S, colIdx, glow) {
  if (!mb.room(80, 0)) {
    return;
  }
  var k = colIdx % CAR_COLS.length;
  // Body and cabin, as two boxes in the car's frame (metres, a little larger than life).
  carBox(mb, px, py, pz, F, U, S, CAR_BODY, CAR_COLS[k]);
  carBox(mb, px, py, pz, F, U, S, CAR_CAB, CAR_CAB_COLS[k]);
  if (glow > 0.2) {
    atri(mb, px, py, pz, F, U, S, 1, LAMP_L[0], LAMP_L[1], LAMP_L[2], LAMP, 30, 0, 0.7, 0);
    atri(mb, px, py, pz, F, U, S, 1, LAMP_R[0], LAMP_R[1], LAMP_R[2], LAMP, 30, 0, 0.7, 0);
  }
}

function carBox(mb, px, py, pz, F, U, S, bx, c) {
  var P = bx.P;
  var Q = BOX_Q;
  var cy = bx.cy;
  for (var q = 0; q < Q.length; q++) {
    var A = P[Q[q][0]];
    var B = P[Q[q][1]];
    var C = P[Q[q][2]];
    var D = P[Q[q][3]];
    atri(mb, px, py, pz, F, U, S, 1, A, B, C, c, 255, 0, cy, 0);
    atri(mb, px, py, pz, F, U, S, 1, A, C, D, c, 255, 0, cy, 0);
  }
}

var HULL_W = [240, 240, 236];
var BOAT_DECK = [210, 196, 170];
function boatHull(L, W) {
  return { bow: [0, 1.2, L], pl: [-W, 1.2, -L * 0.2], pr: [W, 1.2, -L * 0.2], sl: [-W * 0.85, 1.2, -L],
    sr: [W * 0.85, 1.2, -L], keel: [0, -0.8, -L * 0.1], s1: [0, 1.3, L * 0.35], s2: [0, 13, L * 0.3],
    s3: [0, 1.6, -L * 0.75] };
}
var BOAT_HULL = [boatHull(7, 2.2), boatHull(9, 3)];
var HULL_R = [190, 60, 50];
var SAIL = [250, 248, 240];

function drawBoat(mb, px, py, pz, F, U, S, kind, seed) {
  if (!mb.room(80, 0)) {
    return;
  }
  var hull = seed % 3 === 0 ? HULL_R : HULL_W;
  var H = BOAT_HULL[kind];
  var bow = H.bow;
  var pl = H.pl;
  var pr = H.pr;
  var sl = H.sl;
  var sr = H.sr;
  var keel = H.keel;
  var deck = BOAT_DECK;
  atri(mb, px, py, pz, F, U, S, 1, bow, pr, pl, deck, 255, 0, -2, 0);
  atri(mb, px, py, pz, F, U, S, 1, pl, pr, sr, deck, 255, 0, -2, 0);
  atri(mb, px, py, pz, F, U, S, 1, pl, sr, sl, deck, 255, 0, -2, 0);
  atri(mb, px, py, pz, F, U, S, 1, bow, pl, keel, hull, 255, 0, 0.6, 0);
  atri(mb, px, py, pz, F, U, S, 1, bow, pr, keel, hull, 255, 0, 0.6, 0);
  atri(mb, px, py, pz, F, U, S, 1, pl, sl, keel, hull, 255, 0, 0.6, 0);
  atri(mb, px, py, pz, F, U, S, 1, pr, sr, keel, hull, 255, 0, 0.6, 0);
  atri(mb, px, py, pz, F, U, S, 1, sl, sr, keel, hull, 255, 0, 0.6, 0);
  if (kind === 0) {
    // A sail: mast to boom. Actors draw both faces, so one triangle reads from either beam.
    atri(mb, px, py, pz, F, U, S, 1, H.s1, H.s2, H.s3, SAIL, 255, -1, 6, 0);
  } else {
    carBox(mb, px, py, pz, F, U, S, BOAT_CAB, SAIL);
  }
}

var WHALE_C = [58, 70, 84];
var WHALE_BELLY_C = [170, 176, 180];
var DOLPHIN = [92, 104, 118];
var DOLPHIN_BELLY = [214, 216, 218];

function drawWhale(mb, px, py, pz, F, U, S, sc, tailFlex, body, belly) {
  if (!mb.room(200, 0)) {
    return;
  }
  var WHALE = body || WHALE_C;
  var WHALE_BELLY = belly || WHALE_BELLY_C;
  var RING = [[7.5, 0.9], [5, 1.9], [1.5, 2.3], [-2.5, 1.9], [-6, 1.0], [-8.5, 0.45]];
  var sides = 6;
  var rings = [];
  for (var r = 0; r < RING.length; r++) {
    var ring = [];
    var bend = r >= 3 ? tailFlex * (r - 2) * 0.35 : 0;
    for (var k = 0; k < sides; k++) {
      var a = (k / sides) * Math.PI * 2;
      ring.push([Math.cos(a) * RING[r][1] * 1.1, Math.sin(a) * RING[r][1] * 0.85 + bend, RING[r][0]]);
    }
    rings.push(ring);
  }
  for (var r2 = 0; r2 < rings.length - 1; r2++) {
    for (var k2 = 0; k2 < sides; k2++) {
      var n = (k2 + 1) % sides;
      var c = rings[r2][k2][1] + rings[r2][n][1] < -0.5 ? WHALE_BELLY : WHALE;
      var zc = (RING[r2][0] + RING[r2 + 1][0]) / 2;
      atri(mb, px, py, pz, F, U, S, sc, rings[r2][k2], rings[r2][n], rings[r2 + 1][n], c, 255, 0, 0, zc);
      atri(mb, px, py, pz, F, U, S, sc, rings[r2][k2], rings[r2 + 1][n], rings[r2 + 1][k2], c, 255, 0, 0, zc);
    }
  }
  var nose = [0, 0.1, 9];
  for (var h = 0; h < sides; h++) {
    atri(mb, px, py, pz, F, U, S, sc, rings[0][h], rings[0][(h + 1) % sides], nose, WHALE, 255, 0, 0, 7);
  }
  var tb = tailFlex * 1.6;
  atri(mb, px, py, pz, F, U, S, sc, [0, tb * 0.6, -8.5], [3.4, tb + 0.4, -10.5], [0.5, tb, -9.4], WHALE, 255, 0, -3, -9);
  atri(mb, px, py, pz, F, U, S, sc, [0, tb * 0.6, -8.5], [-3.4, tb + 0.4, -10.5], [-0.5, tb, -9.4], WHALE, 255, 0, -3, -9);
  atri(mb, px, py, pz, F, U, S, sc, [1.8, -0.8, 3.5], [4.8, -1.6, 1.0], [1.9, -0.9, 1.2], WHALE_BELLY, 255, 0, 3, 2);
  atri(mb, px, py, pz, F, U, S, sc, [-1.8, -0.8, 3.5], [-4.8, -1.6, 1.0], [-1.9, -0.9, 1.2], WHALE_BELLY, 255, 0, 3, 2);
}

/* ---------------- sights (3.32): ships on the haze, balloons, paragliders ----------------

   Drawn into the actor buffer like the boats - no draw call of their own. Each is a few dozen
   triangles; there are rarely more than three ships, four balloons and six gliders in view. */

var sbP = [];
for (var sbi = 0; sbi < 8; sbi++) {
  sbP.push([0, 0, 0]);
}
var sbC = [0, 0, 0];

/** A box in the actor's frame from (x0, y0, z0) to (x1, y1, z1), five faces (no floor). */
function aBox(mb, px, py, pz, F, U, S, sc, x0, x1, y0, y1, z0, z1, c) {
  var P = sbP;
  for (var k = 0; k < 4; k++) {
    var lx = k === 0 || k === 3 ? x0 : x1;
    var lz = k < 2 ? z0 : z1;
    P[k][0] = lx; P[k][1] = y0; P[k][2] = lz;
    P[k + 4][0] = lx; P[k + 4][1] = y1; P[k + 4][2] = lz;
  }
  var cx = (x0 + x1) / 2;
  var cy = (y0 + y1) / 2;
  var cz = (z0 + z1) / 2;
  for (var q = 0; q < BOX_Q.length; q++) {
    var Q = BOX_Q[q];
    atri(mb, px, py, pz, F, U, S, sc, P[Q[0]], P[Q[1]], P[Q[2]], c, 255, cx, cy, cz);
    atri(mb, px, py, pz, F, U, S, sc, P[Q[0]], P[Q[2]], P[Q[3]], c, 255, cx, cy, cz);
  }
}

var SHIP_HULLS = [[46, 60, 86], [150, 48, 42], [64, 74, 70], [236, 236, 232]];
var SHIP_DECK = [120, 112, 100];
var SHIP_WHITE = [238, 238, 234];
var CONTAINERS = [[196, 70, 52], [56, 104, 168], [222, 160, 52], [70, 140, 96], [150, 150, 156], [184, 98, 64]];
var FUNNELS = [[30, 30, 34], [196, 52, 44], [232, 180, 50], [40, 80, 150]];
var bowA = [0, 0, 0];
var bowB = [0, 0, 0];
var bowT = [0, 0, 0];
var bowAb = [0, 0, 0];
var bowBb = [0, 0, 0];
var bowK = [0, 0, 0];

/** A ship far out on the haze: a container ship, a tanker or a ferry. Metres, life size. */
function drawShip(mb, px, py, pz, F, U, S, kind, seed) {
  if (!mb.room(320, 0)) {
    return;
  }
  var L = kind === 1 ? 170 : kind === 2 ? 118 : 150;
  var hw = kind === 1 ? 12 : kind === 2 ? 10 : 11;
  var hull = kind === 2 ? SHIP_HULLS[3] : SHIP_HULLS[(seed + kind) % 3];
  var zs = -L / 2;
  var zb = L / 2 - 18;
  aBox(mb, px, py, pz, F, U, S, 1, -hw, hw, -2, 7, zs, zb, hull);
  // The bow: a wedge to a raised stem.
  bowA[0] = -hw; bowA[1] = 7; bowA[2] = zb;
  bowB[0] = hw; bowB[1] = 7; bowB[2] = zb;
  bowT[0] = 0; bowT[1] = 9; bowT[2] = L / 2;
  bowAb[0] = -hw; bowAb[1] = -2; bowAb[2] = zb;
  bowBb[0] = hw; bowBb[1] = -2; bowBb[2] = zb;
  bowK[0] = 0; bowK[1] = -2; bowK[2] = L / 2 - 7;
  atri(mb, px, py, pz, F, U, S, 1, bowA, bowB, bowT, SHIP_DECK, 255, 0, -4, zb);
  atri(mb, px, py, pz, F, U, S, 1, bowA, bowAb, bowK, hull, 255, 2, 3, zb);
  atri(mb, px, py, pz, F, U, S, 1, bowA, bowK, bowT, hull, 255, 2, 3, zb);
  atri(mb, px, py, pz, F, U, S, 1, bowB, bowBb, bowK, hull, 255, -2, 3, zb);
  atri(mb, px, py, pz, F, U, S, 1, bowB, bowK, bowT, hull, 255, -2, 3, zb);
  if (kind === 2) {
    // A ferry: two white decks most of her length, and a funnel.
    aBox(mb, px, py, pz, F, U, S, 1, -hw * 0.92, hw * 0.92, 7, 15, zs + 8, zb - 10, SHIP_WHITE);
    aBox(mb, px, py, pz, F, U, S, 1, -hw * 0.75, hw * 0.75, 15, 21, zs + 18, zb - 26, SHIP_WHITE);
    aBox(mb, px, py, pz, F, U, S, 1, -2.6, 2.6, 21, 29, zs + 30, zs + 37, FUNNELS[seed % 4]);
    return;
  }
  // The bridge at the stern, and its funnel.
  var bh = kind === 1 ? 15 : 18;
  aBox(mb, px, py, pz, F, U, S, 1, -hw * 0.86, hw * 0.86, 7, 7 + bh, zs + 3, zs + 17, SHIP_WHITE);
  aBox(mb, px, py, pz, F, U, S, 1, -2.4, 2.4, 7 + bh, 14 + bh, zs + 6, zs + 11, FUNNELS[seed % 4]);
  if (kind === 1) {
    // A tanker's long low trunk deck and its pipe run.
    aBox(mb, px, py, pz, F, U, S, 1, -hw * 0.45, hw * 0.45, 7, 9, zs + 22, zb - 4, SHIP_DECK);
    aBox(mb, px, py, pz, F, U, S, 1, -3, 3, 9, 12, -6, 6, SHIP_DECK);
    return;
  }
  // Stacks of containers, uneven heights, a gap or two.
  var z = zs + 22;
  var i = 0;
  while (z < zb - 10) {
    var len = 13 + (hash2(seed, i) * 3 | 0) * 6.5;
    var h = 5 + Math.floor(hash2(seed, i + 40) * 3) * 2.6;
    if (hash2(seed, i + 80) > 0.12) {
      aBox(mb, px, py, pz, F, U, S, 1, -hw * 0.9, hw * 0.9, 7, 7 + h, z, Math.min(zb - 4, z + len),
        CONTAINERS[Math.floor(hash2(seed, i + 120) * CONTAINERS.length)]);
    }
    z += len + 1.5;
    i++;
  }
}

/* A hot-air balloon: eight gores in two colours, a basket below. Built round its own centre. */
var BAL_PROF = [[24, 0], [21.5, 7], [17, 10.4], [11, 10.6], [5, 7.6], [0, 3.4]];
var BAL_RING = (function () {
  var rings = [];
  for (var r = 0; r < BAL_PROF.length; r++) {
    var ring = [];
    for (var k = 0; k < 8; k++) {
      var a = (k / 8) * Math.PI * 2;
      ring.push([Math.cos(a) * BAL_PROF[r][1], BAL_PROF[r][0], Math.sin(a) * BAL_PROF[r][1]]);
    }
    rings.push(ring);
  }
  return rings;
})();
var BASKET = [128, 92, 58];

function drawBalloon(mb, px, py, pz, F, U, S, cols, sc) {
  if (!mb.room(260, 0)) {
    return;
  }
  for (var r = 0; r < BAL_RING.length - 1; r++) {
    var A = BAL_RING[r];
    var B = BAL_RING[r + 1];
    var cy = (BAL_PROF[r][0] + BAL_PROF[r + 1][0]) / 2;
    for (var k = 0; k < 8; k++) {
      var n = (k + 1) & 7;
      var c = (k & 1) ? cols[0] : cols[1];
      if (r === 0) {
        atri(mb, px, py, pz, F, U, S, sc, A[0], B[k], B[n], c, 255, 0, 12, 0);
      } else {
        atri(mb, px, py, pz, F, U, S, sc, A[k], A[n], B[n], c, 255, 0, cy, 0);
        atri(mb, px, py, pz, F, U, S, sc, A[k], B[n], B[k], c, 255, 0, cy, 0);
      }
    }
  }
  aBox(mb, px, py, pz, F, U, S, sc, -1.3, 1.3, -6.5, -4.6, -1.3, 1.3, BASKET);
}

/* A paraglider: an arched wing of five cells over a pilot. */
var GL_ARC = (function () {
  var pts = [];
  for (var i = 0; i <= 5; i++) {
    var a = (i / 5 - 0.5) * 2.1;
    pts.push([Math.sin(a) * 6.2, Math.cos(a) * 6.2 + 1.6, 0]);
  }
  return pts;
})();
var glA = [0, 0, 0];
var glB = [0, 0, 0];
var glC = [0, 0, 0];
var glD = [0, 0, 0];
var PILOT = [52, 54, 60];

function drawGlider(mb, px, py, pz, F, U, S, col, sc) {
  if (!mb.room(80, 0)) {
    return;
  }
  for (var i = 0; i < 5; i++) {
    var p = GL_ARC[i];
    var q = GL_ARC[i + 1];
    // Leading edge a little lower than the trailing: the wing's angle of attack.
    glA[0] = p[0]; glA[1] = p[1] - 0.25; glA[2] = 1.5;
    glB[0] = q[0]; glB[1] = q[1] - 0.25; glB[2] = 1.5;
    glC[0] = q[0]; glC[1] = q[1] + 0.2; glC[2] = -1.4;
    glD[0] = p[0]; glD[1] = p[1] + 0.2; glD[2] = -1.4;
    var c = i === 2 ? SHIP_WHITE : col;
    atri(mb, px, py, pz, F, U, S, sc, glA, glB, glC, c, 255, 0, -3, 0);
    atri(mb, px, py, pz, F, U, S, sc, glA, glC, glD, c, 255, 0, -3, 0);
  }
  aBox(mb, px, py, pz, F, U, S, sc, -0.45, 0.45, -5.2, -3.8, -0.5, 0.5, PILOT);
}
