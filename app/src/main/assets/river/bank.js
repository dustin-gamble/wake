'use strict';

/**
 * What stands on the ground: for each 400 m stretch its two banks, its water surface, its plants and the
 * solid things beside it, built a few milliseconds at a time by a generator. The same stretch is always
 * built the same (its id seeds everything), so the river is the river the rower remembers.
 */

/* ---------------- the four seasons ---------------- */

// oak, alder, willow, birch, poplar, shrub, reed, tuft, fringe: the tints a crown may take (1 = as painted).
var SEASONS = [
  { name: 'spring', grass: [[0.27, 0.41, 0.11], [0.36, 0.46, 0.15]], wood: [0.24, 0.29, 0.12], far: [0.20, 0.32, 0.12], snow: 0, litter: 0.35, ice: 0,
    oak: [[0.84, 0.98, 0.44], [0.70, 0.90, 0.38], [0.92, 0.98, 0.50]], blossom: 0.42, bloom: [[1.62, 1.28, 1.40], [1.66, 1.56, 1.52], [1.55, 1.10, 1.26]],
    alder: [[0.66, 0.86, 0.38]], willow: [[0.96, 1.08, 0.54]], birch: [[0.88, 1.06, 0.48]], poplar: [[0.78, 0.96, 0.44]], shrub: [[0.66, 0.86, 0.36], [0.80, 0.96, 0.42]],
    reed: [[0.86, 1.02, 0.48]], tuft: [[0.80, 1.05, 0.34]], fringe: [0.74, 1.0, 0.32], fern: [0.70, 1.0, 0.34] },
  { name: 'summer', grass: [[0.25, 0.36, 0.10], [0.42, 0.44, 0.17]], wood: [0.19, 0.24, 0.10], far: [0.16, 0.27, 0.10], snow: 0, litter: 0.3, ice: 0,
    oak: [[0.56, 0.78, 0.28], [0.48, 0.70, 0.25], [0.64, 0.82, 0.30]], blossom: 0, bloom: [[1, 1, 1]],
    alder: [[0.46, 0.68, 0.28]], willow: [[0.74, 0.92, 0.46]], birch: [[0.68, 0.90, 0.36]], poplar: [[0.58, 0.80, 0.34]], shrub: [[0.48, 0.70, 0.28], [0.60, 0.78, 0.32]],
    reed: [[0.66, 0.86, 0.40]], tuft: [[0.66, 0.84, 0.32]], fringe: [0.62, 0.84, 0.30], fern: [0.52, 0.78, 0.28] },
  { name: 'autumn', grass: [[0.36, 0.35, 0.12], [0.47, 0.40, 0.17]], wood: [0.36, 0.21, 0.08], far: [0.38, 0.23, 0.09], snow: 0, litter: 0.75, ice: 0,
    oak: [[1.42, 0.80, 0.24], [1.36, 1.02, 0.26], [1.18, 0.46, 0.18], [0.98, 0.82, 0.28]], blossom: 0, bloom: [[1, 1, 1]],
    alder: [[0.88, 0.72, 0.28], [1.10, 0.62, 0.22]], willow: [[1.22, 1.08, 0.38]], birch: [[1.58, 1.22, 0.28]], poplar: [[1.52, 1.14, 0.24]], shrub: [[1.20, 0.52, 0.20], [1.06, 0.78, 0.24], [0.76, 0.74, 0.28]],
    reed: [[1.20, 0.98, 0.52]], tuft: [[1.04, 0.86, 0.42]], fringe: [0.92, 0.80, 0.36], fern: [1.22, 0.70, 0.26] },
  { name: 'winter', grass: [[0.42, 0.37, 0.24], [0.48, 0.43, 0.30]], wood: [0.33, 0.26, 0.19], far: [0.36, 0.34, 0.36], snow: 1, litter: 0.6, ice: 1,
    oak: [[1, 1, 1]], blossom: 0, bloom: [[1, 1, 1]], alder: [[1, 1, 1]], willow: [[1, 1, 1]], birch: [[1, 1, 1]], poplar: [[1, 1, 1]], shrub: [[1, 1, 1]], reed: [[0.92, 0.92, 0.92]], tuft: [[0.95, 0.95, 0.95]], fringe: [1, 1, 1], fern: [1, 1, 1] }
];
var season = 0;
var SE = SEASONS[0];

var Bank = (function () {
  var COLS = [-2.6, -0.15, 0.22, 0.75, 1.9, 4.2, 8.5, 16, 31, 58, 98, 150];
  // Where there is a cliff the lines crowd on to its face, so it can have ledges.
  var FACE = [-2.6, -0.15, 0.22, 0.75, 1.45, 2.25, 3.0, 3.9, 8.5, 24, 70, 150];
  var NC = COLS.length;
  var WC = [-1.09, -0.95, -0.80, -0.60, -0.40, -0.20, 0, 0.20, 0.40, 0.60, 0.80, 0.95, 1.09];
  var NW = WC.length;
  var BLOCK = 10;                    // rows to a block of 40 m
  var BLOCKS = ROWS / BLOCK;
  var LODS = [1, 2, 5];
  var GM = null;                     // scratch meshes, shared by whatever is being built
  var WM = null;
  var PM = null;
  var SM = null;
  var t4 = [0, 0, 0, 0];
  var tt = [0, 0, 0, 0];

  function init() {
    GM = GM || new RMesh(2600, 40000);
    WM = WM || new RMesh(6200, 36000);
    if (!PM) {
      PM = new RMesh(9000, 13500);
      PM.idx = new Uint16Array(27000);         // room for the trees twice over: see the end of plants()
    }
    SM = SM || new RMesh(16000, 40000);
    var all = Chain.all();           // after a lost context: everything again
    for (var k in all) {
      all[k].built = null;
    }
  }

  /* ---------------- the lie of the land ---------------- */

  // Six qualities of a bank, each a number 0..1 at 0, 100 .. 400 m: wood, reeds, gravel, rise, height of the bank, conifers.
  var Q = { wood: 0, reed: 1, grav: 2, rise: 3, bank: 4, fir: 5, field: 6 };
  function quality(r, sd, q, s) {
    if (r.turn && sd === -r.turn && r.sib) {
      // The point between two arms: a wooded one, the same from both sides.
      var k = smoothstep(190, 330, s);
      var P0 = [0.95, 0.45, lerp(1, 0.30, smoothstep(58, 84, s)), 0.10, 0.35, hash2(r.parent, 77), 0.1];
      return lerp(P0[q], own(r, sd, q, Math.max(s, 200)), k);
    }
    // Across the water from that point the land lies open, so each way shows as a gap with the sky in it.
    var v = own(r, sd, q, s);
    return r.turn && (q === Q.wood || q === Q.rise) ? v * (1 - 0.9 * smoothstep(0, 24, s) * smoothstep(300, 210, s)) : v;
  }
  function own(r, sd, q, s) {
    var f = clamp(s / 100, 0, 3.9999);
    var i = Math.floor(f);
    var a = knot(r, sd, q, i);
    var b = knot(r, sd, q, i + 1);
    return a + (b - a) * smooth01((f - i) * 1.6 - 0.3);
  }
  function knot(r, sd, q, i) {
    var key = (sd > 0 ? 31 : 0) + q * 7;
    var v = i === 0 ? hash2(r.parent + 9, key) : i === 4 ? hash2(r.id + 9, key) : hash2(r.id * 5 + i, key + 400);
    if (q === Q.wood) {
      return smooth01(v * 1.35 - 0.10);
    }
    if (q === Q.reed || q === Q.grav) {
      return smooth01(v * 2.2 - 1.0);
    }
    return v;
  }

  /** How far the water reaches from the middle on that side. */
  /** 1 over the middle of a stretch, 0 at its ends: what belongs to one stretch alone must be gone where it joins the next. */
  function ends(s, w) { return smoothstep(0, w, s) * smoothstep(SEG, SEG - w, s); }

  function edgeAt(r, sd, s) {
    var n = r.index * SEG + s;
    // Coves and points: mostly a metre or two, now and then a bay.
    var big = vnoise(n * 0.021 + 40, sd * 3.1);
    var e = HALF + 0.2 + 7.5 * smoothstep(0.55, 0.98, big) + 1.8 * vnoise(n * 0.061, sd * 5.7) + 1.1 * vnoise(n * 0.19, sd * 8.7);
    if (r.mark >= 0 && sd === r.markSide && r.mark !== 0 && r.mark !== 5) {
      e = lerp(HALF + 1.2, e, smoothstep(12, 30, Math.abs(s - r.markAt)));
    }
    // The river spreads out before it divides, and the point between the arms stands well forward in it.
    if ((r.index + 1) % 3 === 0) {
      e += 8 * smoothstep(320, 392, s);
    }
    if (r.turn) {
      e = sd === r.turn ? e + 8 * smoothstep(60, 0, s) : lerp(11.5, e, smoothstep(60, 130, s));
    }
    var D = r.dest;
    if (D && D.kind === 0) {
      e += 46 * smoothstep(190, 40, Math.abs(s - D.s - 25)) * (0.85 + 0.3 * vnoise(n * 0.02, sd * 9)) * ends(s, 70);
    }
    if (D && D.kind === 1) {
      e += 9 * smoothstep(46, 12, Math.abs(s - D.s - 4)) * ends(s, 26);
    }
    if (r.mark === 2 && sd === r.markSide) {
      e += 6 * smoothstep(16, 4, Math.abs(s - r.markAt));
    }
    return e;
  }

  /** Extra height of rock on that side at s: the gorge, the falls' walls, a waterfall's crag. */
  function cliffAt(r, sd, s) {
    var D = r.dest;
    var c = 0;
    if (D && D.kind === 1) {
      c = Math.max(c, 15.5 * smoothstep(-62, -26, s - D.s) * smoothstep(120, 60, s - D.s) * (0.90 + 0.2 * vnoise(s * 0.09, sd * 2)));
    }
    if (D && D.kind === 2) {
      c = Math.max(c, 25 * smoothstep(-95, -20, s - D.s) * smoothstep(150, 90, s - D.s) * (0.72 + 0.5 * vnoise(s * 0.045, sd * 2 + 5)));
    }
    if (r.mark === 2 && sd === r.markSide) {
      c = Math.max(c, 11 * smoothstep(34, 9, Math.abs(s - r.markAt)));
    }
    return c * ends(s, 34);
  }

  /* Per stretch: for each line and side, where the water ends and how far the bank may go. */
  function prepare(r) {
    var B = r.built = { ready: false, edge: [new Float32Array(ROWS + 1), new Float32Array(ROWS + 1)], reach: [new Float32Array(ROWS + 1), new Float32Array(ROWS + 1)],
      cliff: [new Float32Array(ROWS + 1), new Float32Array(ROWS + 1)], shade: new Float32Array((ROWS + 1) * NC * 2), ground: null, water: null, white: null, plants: null, solid: null, trees: [], life: [], wk: null,
      gl: [], wl: [], bigL: null, nearL: null, tip: -1 };
    var other = r.sib ? Chain.get(r.sib) : null;
    for (var j = 0; j < 2; j++) {
      var sd = j ? 1 : -1;
      var cl = 0;
      for (var i = 0; i <= ROWS; i++) {
        var s = i * STEP;
        var e = edgeAt(r, sd, s);
        var k = (r.h[Math.min(ROWS, i + 2)] - r.h[Math.max(0, i - 2)]) / (Math.min(ROWS, i + 2) - Math.max(0, i - 2)) / STEP * sd;
        var most = k > 0 ? Math.min(150, 0.82 / k - e) : 150;     // the inside of a bend must not fold over itself
        if (other && sd === -r.turn) {
          var b = halfway(r, other, i, sd);
          if (b < e) {
            e = b;
          }
          most = Math.min(most, b - e);
        }
        B.edge[j][i] = e;
        B.reach[j][i] = Math.max(0, most);
        B.cliff[j][i] = cliffAt(r, sd, s);
        if (other && sd === -r.turn && B.tip < 0 && B.reach[j][i] >= 0.6) {
          B.tip = s;
        }
      }
    }
    return B;
  }

  /**
   * How deep the water is drawn, 0 at a bank to 1 out in the stream. Between two arms, below the point that parts them,
   * there is no bank: one water runs into the other.
   */
  function depth(r, s, f, lat, j, e) {
    if (f === 0) {
      return 1;
    }
    var d = (e - Math.abs(lat)) / 9;
    return clamp((j ? 1 : -1) === -r.turn ? Math.max(d, (r.built.tip - s) / 9) : d, 0, 1);
  }

  /** Metres from the middle of r at line i, going toward the other arm, to where the other arm is as near. */
  function halfway(r, o, i, sd) {
    var nx = Math.cos(r.h[i]) * sd;
    var nz = Math.sin(r.h[i]) * sd;
    var lo = 0;
    var hi = 160;
    for (var n = 0; n < 12; n++) {
      var m = (lo + hi) / 2;
      var x = r.x[i] + nx * m;
      var z = r.z[i] + nz * m;
      var best = 1e9;
      for (var j = Math.max(0, i - 24); j <= Math.min(ROWS, i + 24); j++) {
        var dx = o.x[j] - x;
        var dz = o.z[j] - z;
        best = Math.min(best, dx * dx + dz * dz);
      }
      if (Math.sqrt(best) > m) {
        lo = m;
      } else {
        hi = m;
      }
    }
    return lo;
  }

  function squeeze(t, most) {
    return t <= 0 ? t * Math.min(1, most / 3) : most >= 149.9 ? t : t / (1 + t * (1 / Math.max(0.02, most) - 1 / 150));
  }

  /** Height of the ground above the water beside it, t metres from the water's edge. x, z: world, for the undulation. */
  function lie(r, sd, s, t, most, cliff, x, z) {
    if (t <= 0) {
      return -0.95 * smooth01(-t / 2.4) - 0.06;
    }
    var g = quality(r, sd, Q.grav, s);
    var bh = lerp(0.35, 1.5, quality(r, sd, Q.bank, s)) * (1 - 0.45 * g);
    var tip = Math.min(1, most / 5);
    var y = bh * lerp(smooth01(t / 1.0), smooth01(t / 6.5), Math.max(g, smooth01((r.turn && sd === -r.turn && s < 260 ? vnoise(s * 0.035 + r.parent % 97, 7) : vnoise(s * 0.035 + r.id % 97, sd * 7)) * 2.2 - 0.9) * 0.8)) * tip;
    y += lerp(4, 26, Math.pow(quality(r, sd, Q.rise, s), 1.5)) * Math.pow(t / 150, 1.7);
    y += (vnoise(x * 0.045, z * 0.045) - 0.4) * 1.9 * Math.min(1, t / 16) + (vnoise(x * 0.21, z * 0.21) - 0.5) * 0.35 * Math.min(1, t / 3);
    if (cliff > 0) {
      // Two storeys of rock with a ledge between, standing forward in buttresses and split by gullies.
      var a = vnoise(s * 0.105 + sd * 5, 3.3);
      var b = vnoise(s * 0.31 + sd * 9, 7.1);
      var u = t + 1.7 * (a - 0.5) * smooth01(t / 1.2);
      var mid = 0.30 + 0.34 * vnoise(s * 0.06 + 40, sd * 4);
      y += cliff * (0.88 * (mid * smooth01((u - 0.2) / 1.25) + (1 - mid) * smooth01((u - 2.2) / 1.7)) + 0.12 * smooth01((t - 5) / 26)) * (0.80 + 0.30 * a + 0.22 * b);
    }
    return y;
  }

  /** out: x, ground height, z at t metres back from the water. */
  function spot(r, sd, s, t, out) {
    var B = r.built;
    var i = clamp(Math.round(s / STEP), 0, ROWS);
    var j = sd > 0 ? 1 : 0;
    var f = clamp(s / STEP, 0, ROWS);
    var i0 = Math.min(ROWS - 1, Math.floor(f));
    f -= i0;
    var e = B.edge[j][i0] + (B.edge[j][i0 + 1] - B.edge[j][i0]) * f;
    var most = Math.min(B.reach[j][i0], B.reach[j][i0 + 1]);
    var c = B.cliff[j][i0] + (B.cliff[j][i0 + 1] - B.cliff[j][i0]) * f;
    r.pin(s, sd * (e + t), tt);
    out[0] = tt[0];
    out[1] = tt[3] + lie(r, sd, s, t, most, c, tt[0], tt[1]);
    out[2] = tt[1];
    out[3] = tt[2];
    out[4] = most;
    return i;
  }

  /** Is there land out to the far wood here? */
  function far140(r, sd, s) { return r.built.reach[sd > 0 ? 1 : 0][clamp(Math.round(s / STEP), 0, ROWS)] > 140; }

  /* ---------------- plants ---------------- */

  var spt = [0, 0, 0, 0, 0];
  function pick(list, u) { return list[Math.min(list.length - 1, Math.floor(u * list.length))]; }

  /** A plant: H metres tall, turned to the camera. */
  function take(m, src, run) {
    m.idx.set(src.subarray(run[0], run[0] + run[1]), m.ni);
    m.ni += run[1];
  }

  function card(L, name, x, y, z, H, tint, dim, seen, sway, flip) {
    var C = PLANTS[name];
    if (!PM.room(4, 6)) {
      return;
    }
    var hw = H * C[4] / C[5] * 0.5;
    var u0 = flip ? C[2] : C[0];
    var u1 = flip ? C[0] : C[2];
    var r = tint[0] * dim;
    var g = tint[1] * dim;
    var b = tint[2] * dim;
    y -= H * 0.012 + 0.03;
    x -= L.x[0];
    z -= L.z[0];
    var a = PM.plant(x, y, z, -hw, 0, r, g, b, u0, C[3], 0, seen, 0, 0);
    PM.plant(x, y, z, hw, 0, r, g, b, u1, C[3], 0, seen, 0, 0);
    PM.plant(x, y, z, hw, H, r, g, b, u1, C[1], sway, seen, 0, 0);
    PM.plant(x, y, z, -hw, H, r, g, b, u0, C[1], sway, seen, 0, 0);
    PM.quad(a, a + 1, a + 2, a + 3);
  }

  /** A card that stands as built: from left metres to right metres along the direction `turn` (radians). */
  function board(L, name, x, y, z, left, right, H, turn, tint, dim, seen, sway, u0, u1, y2, H2) {
    var C = PLANTS[name];
    if (!PM.room(4, 6)) {
      return;
    }
    var q = Math.round((((turn / (Math.PI * 2)) % 1) + 1) % 1 * 255) % 255;
    var r = tint[0] * dim;
    var g = tint[1] * dim;
    var b = tint[2] * dim;
    var a0 = C[0] + (C[2] - C[0]) * u0;
    var a1 = C[0] + (C[2] - C[0]) * u1;
    var dy = y2 === undefined ? 0 : y2 - y;
    x -= L.x[0];
    z -= L.z[0];
    var a = PM.plant(x, y, z, left, 0, r, g, b, a0, C[3], 0, seen, 1, q);
    PM.plant(x, y + dy, z, right, 0, r, g, b, a1, C[3], 0, seen, 1, q);
    PM.plant(x, y + dy, z, right, H2 === undefined ? H : H2, r, g, b, a1, C[1], sway, seen, 1, q);
    PM.plant(x, y, z, left, H, r, g, b, a0, C[1], sway, seen, 1, q);
    PM.quad(a, a + 1, a + 2, a + 3);
  }

  function shadeAt(r, sd, s, t, rad, k) {
    var B = r.built;
    var i0 = Math.max(0, Math.floor((s - rad) / STEP));
    var i1 = Math.min(ROWS, Math.ceil((s + rad) / STEP));
    var base = sd > 0 ? (ROWS + 1) * NC : 0;
    for (var i = i0; i <= i1; i++) {
      var ds = i * STEP - s;
      for (var j = 1; j < NC; j++) {
        var dt = COLS[j] - t;
        var q = 1 - (ds * ds + dt * dt) / (rad * rad);
        if (q > 0) {
          B.shade[base + i * NC + j] += k * q;
        }
      }
    }
  }

  /** Is this spot kept clear for something that will stand there? */
  /** False where water comes down the rock. */
  function bare(r, sd, s) {
    if (r.mark === 2 && sd === r.markSide && s > r.markAt - 6 && s < r.markAt + 9.5) {
      return false;
    }
    var D = r.dest;
    return !(D && (D.kind === 1 && s > D.s - 11 && s < D.s + 21 || D.kind === 2 && Math.abs((s - D.s + 44) / 26 - Math.round((s - D.s + 44) / 26)) < 0.08));
  }

  function clear(r, sd, s, t) {
    for (var i = 0; i < r.built.keep.length; i++) {
      var K = r.built.keep[i];
      if (K[0] === sd && s > K[1] && s < K[2] && t > K[3] && t < K[4]) {
        return false;
      }
    }
    return true;
  }

  var TREE = {
    oak: [['oak0', 'oak1'], 14, 'oak'], alder: [['alder0'], 11.5, 'alder'], willow: [['will0'], 11.5, 'willow'], birch: [['birch0', 'birch1'], 15, 'birch'],
    pine: [['pine0'], 19, null], fir: [['fir0', 'fir1'], 19, null], pop: [['pop0', 'pop1'], 21, 'poplar'], snag: [['snag0'], 8, null]
  };
  var WHITE = [1, 1, 1];

  function tree(L, r, sd, s, t, kind, k, rng, seen) {
    if (!clear(r, sd, s, t)) {
      return;
    }
    spot(r, sd, s, t, spt);
    if (t > spt[4] - 0.4 && spt[4] < 149) {
      if (spt[4] < 3) {
        return;
      }
      t = spt[4] * (0.3 + 0.65 * rng());
      spot(r, sd, s, t, spt);
    }
    var T = TREE[kind];
    var tint = T[2] ? pick(SE[T[2]], rng()) : WHITE;
    if (kind === 'oak' && SE.blossom && rng() < SE.blossom) {
      tint = pick(SE.bloom, rng());
      k *= 0.62;
    }
    var H = T[1] * k * (0.82 + 0.36 * rng());
    card(L, pick(T[0], rng()), spt[0], spt[1], spt[2], H, tint, 0.84 + 0.30 * rng(), seen, 0.05, rng() < 0.5);
    shadeAt(r, sd, s, t, Math.max(4.5, H * 0.42), 0.55);
  }

  function* plants(r) {
    var rng = seeded(r.id * 77 + 5);
    var B = r.built;
    var L = r;
    var sd;
    var s;
    var t;
    var n = 0;
    PM.reset();
    B.keep = [];
    Places.keep(r, B.keep);
    // Blocks of 80 m, each its big plants first and then the small ones, so that a run of either is one draw.
    var runs = [];
    var small = [];
    var PB = 5;
    for (var b = 0; b < PB; b++) {
      var s0 = b * SEG / PB;
      var s1 = s0 + SEG / PB;
      var from = PM.ni;
      for (var j = 0; j < 2; j++) {
        sd = j ? 1 : -1;
        var other = quality(r, sd, Q.fir, (s0 + s1) / 2);
        // The front row, close over the water: what makes it feel fast. In clumps, with gaps, and now and then a giant.
        s = s0 + rng() * 7;
        while (s < s1) {
          var wood = quality(r, sd, Q.wood, s);
          var reed = quality(r, sd, Q.reed, s);
          var fir = quality(r, sd, Q.fir, s);
          var u = rng();
          if (rng() < 0.16 + 0.80 * wood) {
            t = 1.4 + 5.5 * rng() * rng() + 1.5 * reed;
            if (u < 0.13 && B.cliff[j][Math.round(s / STEP)] < 1 && B.reach[j][Math.round(s / STEP)] > 6 && clear(r, sd, s, 1)) {
              // One that hangs over the river.
              spot(r, sd, s, 1.7, spt);
              var C = PLANTS.lean0;
              var H = 9.4 * (0.8 + 0.5 * rng());
              var W = H * C[4] / C[5];
              board(L, 'lean0', spt[0], spt[1] - 1.15, spt[2], -0.2 * W, 0.8 * W, H, spt[3] + (sd > 0 ? Math.PI : 0), pick(rng() < 0.5 ? SE.willow : SE.oak, rng()), 0.86 + 0.25 * rng(), 520, 0.05, 0, 1);
              shadeAt(r, sd, s, 1, 5, 0.6);
            } else {
              var kind = fir > 0.62 ? (u < 0.5 ? 'fir' : u < 0.74 ? 'pine' : u < 0.90 ? 'birch' : 'alder')
                : reed > 0.4 ? (u < 0.5 ? 'willow' : u < 0.85 ? 'alder' : 'birch')
                  : u < 0.40 ? 'oak' : u < 0.56 ? 'alder' : u < 0.70 ? 'willow' : u < 0.86 ? 'birch' : u < 0.93 ? 'fir' : 'snag';
              tree(L, r, sd, s, t, kind, rng() < 0.10 ? 1.42 : 1, rng, 800);
            }
          }
          s += lerp(17, 7.5, wood) * (0.35 + 1.3 * rng());
        }
        // Behind it: the depth of the wood, or single trees in a meadow.
        for (n = 0; n < 15; n++) {
          s = s0 + rng() * (s1 - s0);
          var w2 = quality(r, sd, Q.wood, s);
          if (rng() < 0.12 + 0.88 * w2) {
            t = 8 + 22 * rng();
            var u2 = rng();
            tree(L, r, sd, s, t, other > 0.62 ? (u2 < 0.62 ? 'fir' : u2 < 0.85 ? 'pine' : 'birch') : u2 < 0.50 ? 'oak' : u2 < 0.72 ? 'birch' : u2 < 0.86 ? 'alder' : 'fir', 0.98, rng, 640);
          }
        }
        for (n = 0; n < 9; n++) {
          s = s0 + (n + rng()) * (s1 - s0) / 9;
          var w3 = quality(r, sd, Q.wood, s);
          t = 30 + 100 * Math.pow(rng(), 1.3);
          spot(r, sd, s, t, spt);
          if (spt[4] > t + 4 && rng() < 0.32 + 0.68 * w3 && clear(r, sd, s, t)) {
            card(L, other > 0.55 ? 'copse1' : 'copse0', spt[0], spt[1] - 0.6, spt[2], 12 * (0.8 + 0.5 * rng()), pick(SE.oak, rng()), 0.72 + 0.25 * rng(), 1000, 0, rng() < 0.5);
            shadeAt(r, sd, s, t, 16, 0.6);
          }
        }
        // The far side of the fields: a wall of wood that follows the valley.
        for (n = 0; n < 2; n++) {
          // Its lengths meet end to end, and the last one of a run goes down to a hedge.
          var wn = b * 2 + n;
          s = wn * 40;
          if (far140(r, sd, s) && far140(r, sd, s + 40)) {
            var h0 = wn > 0 && !far140(r, sd, s - 40) ? 2.5 : 17 * (0.8 + 0.4 * hash2(r.index * 10 + wn, sd * 7));
            var h1 = wn < 9 && !far140(r, sd, s + 80) ? 2.5 : 17 * (0.8 + 0.4 * hash2(r.index * 10 + wn + 1, sd * 7));
            spot(r, sd, s, 128 + 7 * hash2(r.index * 10 + wn, sd * 3), spt);
            var xw = spt[0];
            var yw = spt[1] - 1.5;
            var zw = spt[2];
            spot(r, sd, s + 40, 128 + 7 * hash2(r.index * 10 + wn + 1, sd * 3), spt);
            var ph = 0.5 * ((r.index * 10 + wn) % 2);
            board(L, other > 0.55 ? 'wood1' : 'wood0', xw, yw, zw, 0, Math.sqrt((spt[0] - xw) * (spt[0] - xw) + (spt[2] - zw) * (spt[2] - zw)), h0, Math.atan2(spt[2] - zw, spt[0] - xw), pick(SE.oak, rng()), 0.70, 1200, 0, ph, ph + 0.5, spt[1] - 1.5, h1);
          }
        }
        yield;
      }
      runs.push([from, PM.ni - from]);
    }
    for (b = 0; b < PB; b++) {
      s0 = b * SEG / PB;
      s1 = s0 + SEG / PB;
      from = PM.ni;
      for (j = 0; j < 2; j++) {
        sd = j ? 1 : -1;
        undergrowth(L, r, sd, s0, s1, rng);
        yield;
      }
      small.push([from, PM.ni - from]);
    }
    // The order of drawing: block by block, trees and undergrowth together (near), then the trees alone (far).
    var src = PM.idx.slice(0, PM.ni);
    PM.ni = 0;
    B.nearL = [];
    B.bigL = [];
    for (b = 0; b < PB; b++) {
      from = PM.ni;
      take(PM, src, runs[b]);
      take(PM, src, small[b]);
      B.nearL.push(from, PM.ni - from);
    }
    for (b = 0; b < PB; b++) {
      from = PM.ni;
      take(PM, src, runs[b]);
      B.bigL.push(from, PM.ni - from);
    }
    B.plants = PM.upload();
    yield;
  }

  /** Reeds, shrubs, brambles, ferns, tussocks, turf hanging over the lip, fences and hedges. */
  function undergrowth(L, r, sd, s0, s1, rng) {
    var j = sd > 0 ? 1 : 0;
    var B = r.built;
    var s = s0;
    var t;
    // Turf over the edge of the cut bank.
    while (s < s1 - 1) {
      var w = Math.min(s1 - s, 4);
      var i = Math.round(s / STEP);
      if (B.cliff[j][i] < 1.5 && B.reach[j][i] > 3 && quality(r, sd, Q.grav, s) < 0.55) {
        spot(r, sd, s, 0.8, spt);
        var fx = spt[0];
        var fy = spt[1];
        var fz = spt[2];
        spot(r, sd, s + w, 0.8, spt);
        var u = rng() * 0.75;
        var fl = Math.hypot(spt[0] - fx, spt[2] - fz);
        if (rng() < 0.82) {
          board(L, 'fringe', fx, fy - 0.50, fz, -0.15, fl + 0.15, 0.62, Math.atan2(spt[2] - fz, spt[0] - fx), SE.fringe, 0.75 + 0.3 * rng(), 170, 0, u, u + 0.24, spt[1] - 0.50);
        }
      }
      s += w;
    }
    // Reed beds stand in the shallows.
    s = s0 + rng() * 3;
    while (s < s1) {
      var reed = quality(r, sd, Q.reed, s);
      if (rng() < 0.10 + 0.9 * reed && B.cliff[j][Math.round(s / STEP)] < 1 && B.reach[j][Math.round(s / STEP)] > 2 && clear(r, sd, s, 0)) {
        t = -1.9 * rng() * (0.3 + 0.7 * reed) + 0.4;
        spot(r, sd, s, t, spt);
        var y = Math.max(spt[1], r.y[Math.round(s / STEP)] - 0.12);
        card(L, rng() < 0.5 ? 'reed0' : 'reed1', spt[0], y, spt[2], 2.1 * (0.75 + 0.6 * rng()), pick(SE.reed, rng()), 0.85 + 0.3 * rng(), 260, 0.10, rng() < 0.5);
      }
      s += lerp(7, 1.5, reed) * (0.5 + rng());
    }
    for (var n = 0; n < 26; n++) {
      s = s0 + rng() * (s1 - s0);
      var wood = quality(r, sd, Q.wood, s);
      if (rng() < 0.30 + 0.6 * wood) {
        t = 0.9 + 15 * rng() * rng();
        spot(r, sd, s, t, spt);
        if (t < spt[4] - 0.3 && clear(r, sd, s, t) && !(t < 5.5 && B.cliff[j][Math.round(s / STEP)] > 1.5)) {
          var k = rng();
          if (k < 0.62) {
            card(L, pick(['shrub0', 'shrub1', 'shrub2'], rng()), spt[0], spt[1], spt[2], 2.7 * (0.55 + 0.9 * rng()), SE.blossom && rng() < 0.3 ? pick(SE.bloom, rng()) : pick(SE.shrub, rng()), 0.8 + 0.35 * rng(), 300, 0.05, rng() < 0.5);
            shadeAt(r, sd, s, t, 3.6, 0.35);
          } else if (k < 0.86) {
            card(L, 'fern', spt[0], spt[1], spt[2], 1.0 * (0.7 + 0.6 * rng()), SE.fern, 0.8 + 0.3 * rng(), 110, 0.05, rng() < 0.5);
          } else {
            card(L, 'bramble', spt[0], spt[1], spt[2], 1.1 * (0.7 + 0.7 * rng()), pick(SE.shrub, rng()), 0.75 + 0.3 * rng(), 200, 0.03, rng() < 0.5);
          }
        }
      }
    }
    for (n = 0; n < 34; n++) {
      s = s0 + rng() * (s1 - s0);
      t = 0.7 + 13 * rng() * rng();
      spot(r, sd, s, t, spt);
      if (t < spt[4] - 0.2 && !(t < 6 && B.cliff[j][Math.round(s / STEP)] > 1.5)) {
        card(L, pick(['tuft0', 'tuft1', 'tuft2'], rng()), spt[0], spt[1], spt[2], 0.62 * (0.6 + 0.9 * rng()), pick(SE.tuft, rng()), 0.8 + 0.35 * rng(), 100, 0.10, rng() < 0.5);
      }
    }
    // On a cliff: a few clumps where a ledge holds some earth, and heather along the top. The rest is bare rock.
    for (n = 0; n < 5; n++) {
      s = s0 + rng() * (s1 - s0);
      var top = rng() < 0.6;
      for (var g = 0; g < 4; g++, s += 0.9 + 1.5 * rng()) {
        if (s > s1 || B.cliff[j][Math.round(s / STEP)] < 4 || !bare(r, sd, s)) {
          continue;
        }
        spot(r, sd, s, top ? 5.4 + 1.8 * rng() : 1.4 + 0.4 * rng(), spt);
        var hh = (top ? 1.5 : 0.75) * (0.6 + 0.8 * rng());
        // Sunk into it to the waist, so that it grows out of the crack and is not stuck on.
        var pull = -sd * hh * (top ? 0.3 : 0.45);
        card(L, top && rng() < 0.6 ? pick(['shrub0', 'shrub1', 'bramble'], rng()) : 'fern', spt[0] + Math.cos(spt[3]) * pull, spt[1] - 0.38 * hh, spt[2] + Math.sin(spt[3]) * pull, hh, rng() < 0.4 ? SE.fern : pick(SE.shrub, rng()), 0.60 + 0.25 * rng(), 260, 0.04, rng() < 0.5);
      }
    }
    // A fallen trunk half in the water.
    if (rng() < 0.42) {
      s = s0 + rng() * (s1 - s0);
      if (B.cliff[j][Math.round(s / STEP)] < 1 && B.reach[j][Math.round(s / STEP)] > 6 && clear(r, sd, s, 1)) {
        spot(r, sd, s, 0.4, spt);
        board(L, 'log', spt[0], r.y[Math.round(s / STEP)] - 0.35, spt[2], -2.2, 3.6, 1.5, spt[3] + (sd > 0 ? Math.PI : 0) + 0.7 * (rng() - 0.5), WHITE, 0.9, 260, 0, 0, 1);
      }
    }
    // Where it is open: a fence down to the water, and hedges between the fields.
    s = s0 + rng() * (s1 - s0);
    if (quality(r, sd, Q.wood, s) < 0.45 && B.cliff[j][Math.round(s / STEP)] < 1) {
      for (n = 0; n < 6; n++) {
        t = 2.5 + n * 7.0;
        spot(r, sd, s, t, spt);
        var ya = spt[1];
        var xa = spt[0];
        var za = spt[2];
        if (spt[4] < t + 9) {
          break;
        }
        spot(r, sd, s, t + 7, spt);
        board(L, 'fence', xa, ya - 0.1, za, 0, 7.05, 1.25, spt[3] + (sd < 0 ? Math.PI : 0), WHITE, 0.95, 330, 0, 0, 1, spt[1] - 0.1);
      }
      for (n = 0; n < 5; n++) {
        t = 46 + n * 15;
        spot(r, sd, s, t, spt);
        if (spt[4] < t + 16 || !clear(r, sd, s, t)) {
          break;
        }
        ya = spt[1];
        xa = spt[0];
        za = spt[2];
        spot(r, sd, s, t + 15, spt);
        board(L, 'hedge', xa, ya - 0.2, za, 0, 15.4, 2.1, spt[3] + (sd < 0 ? Math.PI : 0), pick(SE.shrub, 0.3), 0.85, 700, 0, 0, 1, spt[1] - 0.2);
      }
    }
  }

  /* ---------------- the ground ---------------- */

  function* ground(r) {
    var B = r.built;
    var X = new Float32Array(NC * (ROWS + 1) * 3);
    var ox = r.x[0];
    var oz = r.z[0];
    GM.reset();
    for (var j = 0; j < 2; j++) {
      var sd = j ? 1 : -1;
      var base = j * (ROWS + 1) * NC;
      for (var i = 0; i <= ROWS; i++) {
        var s = i * STEP;
        var cs = Math.cos(r.h[i]) * sd;
        var sn = Math.sin(r.h[i]) * sd;
        for (var c = 0; c < NC; c++) {
          var most = B.reach[j][i];
          var t = squeeze(lerp(COLS[c], FACE[c], clamp(B.cliff[j][i] - 1, 0, 1)), most);
          // (Where two arms' land meets, each goes a hand's breadth under the other: no hairline between them.)
          var out = t + (c === NC - 1 && most < 60 ? 0.3 : 0);
          var x = r.x[i] + cs * (B.edge[j][i] + out);
          var z = r.z[i] + sn * (B.edge[j][i] + out);
          var o = (i * NC + c) * 3;
          X[o] = x - ox;
          X[o + 1] = r.y[i] + (most < 0.6 ? -0.8 : lie(r, sd, s, t, most, B.cliff[j][i], x, z));
          X[o + 2] = z - oz;
        }
        if (i % 12 === 11) {
          yield;
        }
      }
      for (i = 0; i <= ROWS; i++) {
        s = i * STEP;
        var wood = quality(r, sd, Q.wood, s);
        var grav = quality(r, sd, Q.grav, s);
        var field = quality(r, sd, Q.field, s);
        for (c = 0; c < NC; c++) {
          o = (i * NC + c) * 3;
          var a = (Math.max(0, i - 1) * NC + c) * 3;
          var b = (Math.min(ROWS, i + 1) * NC + c) * 3;
          var d = (i * NC + Math.max(0, c - 1)) * 3;
          var e = (i * NC + Math.min(NC - 1, c + 1)) * 3;
          var ux = X[b] - X[a];
          var uy = X[b + 1] - X[a + 1];
          var uz = X[b + 2] - X[a + 2];
          var vx = X[e] - X[d];
          var vy = X[e + 1] - X[d + 1];
          var vz = X[e + 2] - X[d + 2];
          var nx = (uy * vz - uz * vy) * -sd;
          var ny = (uz * vx - ux * vz) * -sd;
          var nz = (ux * vy - uy * vx) * -sd;
          var l = Math.sqrt(nx * nx + ny * ny + nz * nz);
          if (l < 1e-5) {
            nx = nz = 0;
            ny = l = 1;
          }
          nx /= l;
          ny /= l;
          nz /= l;
          if (ny < 0) {
            nx = -nx;
            ny = -ny;
            nz = -nz;
          }
          t = B.reach[j][i] < 60 ? squeeze(COLS[c], B.reach[j][i]) : COLS[c];
          var n1 = vnoise((X[o] + ox) * 0.03, (X[o + 2] + oz) * 0.03);
          var A = SE.grass[0];
          var G = SE.grass[1];
          var W = SE.wood;
          var wd = smooth01(wood * 1.5 - 0.3) * smoothstep(1, 5, t) * smoothstep(80, 40, t);
          var m = clamp(n1 * 1.3 - 0.15 + (t > 30 ? field - 0.5 : 0), 0, 1);
          var cr = lerp(lerp(A[0], G[0], m), W[0], wd * 0.8);
          var cg = lerp(lerp(A[1], G[1], m), W[1], wd * 0.8);
          var cb = lerp(lerp(A[2], G[2], m), W[2], wd * 0.8);
          var sh = SE.snow ? 0.74 + 0.26 / (1 + B.shade[base + i * NC + c] * 0.5) : 0.60 + 0.40 / (1 + B.shade[base + i * NC + c] * 0.55);
          var steep = smoothstep(0.78, 0.48, ny);
          var hi = B.cliff[j][i];
          if (hi > 1) {
            var yy = X[o + 1] - r.y[i];
            sh *= lerp(1, 0.58 + 0.42 * smooth01(yy / 1.5) + 0.62 * (vnoise(s * 0.37 + 11, yy * 0.42) - 0.42), clamp(hi - 1, 0, 1) * steep);
          }
          var crag = clamp(hi - 1, 0, 1) * smoothstep(0.93, 0.70, ny);
          var gr = t < 0.1 ? 0.85 * (1 - crag) : grav * smoothstep(9, 3.5, t) * 1.25 * (1 - crag);
          GM.ground(X[o], X[o + 1], X[o + 2], nx, ny, nz, clamp(1 - (X[o + 1] - r.y[i] - 0.02) * (SE.snow ? 9 : 4), 0, 1), cr, cg, cb, lerp(sh, 1, 0.1) * (t < 1.5 && t > 0 && steep > 0.5 ? 0.8 : 1), gr, Math.max(steep * (1 - grav * 0.8), crag), wd * 0.8 * SE.litter * 1.6, t > 0.2 && t < 1.2 ? 0.45 : 0.10 + 0.5 * wd * SE.litter);
        }
        if (i % 20 === 19) {
          yield;
        }
      }
    }
    for (var lod = 0; lod < LODS.length; lod++) {
      var step = LODS[lod];
      var at = [];
      for (var bl = 0; bl < BLOCKS; bl++) {
        var from = GM.ni;
        for (j = 0; j < 2; j++) {
          base = j * (ROWS + 1) * NC;
          for (i = bl * BLOCK; i < (bl + 1) * BLOCK; i += step) {
            if (Math.max(B.reach[j][i], B.reach[j][Math.min(ROWS, i + step)]) < 0.6) {
              continue;
            }
            for (c = 0; c < NC - 1; c++) {
              var p = base + i * NC + c;
              GM.quad(p, p + step * NC, p + step * NC + 1, p + 1);
            }
          }
        }
        at.push(from, GM.ni - from);
      }
      B.gl.push(at);
      yield;
    }
    B.ground = GM.upload();
    yield;
  }

  /* ---------------- the water ---------------- */

  // Where the water is broken it is a finer piece of its own, laid into the river's surface, and stands up in waves.
  var FC = [-1.09, -0.95, -0.875, -0.80, -0.73, -0.665, -0.60, -0.55, -0.50, -0.45, -0.40, -0.35, -0.30, -0.25, -0.20, -0.15, -0.10, -0.05, 0, 0.05, 0.10, 0.15, 0.20, 0.25, 0.30, 0.35, 0.40, 0.45, 0.50, 0.55, 0.60, 0.665, 0.73, 0.80, 0.875, 0.95, 1.09];
  var NF = FC.length;
  var ro = [0, 0, 0];
  var EPS = 0.35;

  /** The rows of that piece as [from, to, the distances], ends on a line of the plain surface; or null. */
  function broken(r) {
    var at = r.weirAt >= 0 ? r.weirAt : r.rapidsAt;
    if (at < 0) {
      return null;
    }
    var from = Math.max(0, Math.floor((at - (r.weirAt >= 0 ? 58 : 5)) / 8) * 8);
    var to = Math.min(SEG, Math.ceil((at + (r.weirAt >= 0 ? 3 : 166)) / 8) * 8);
    var s = from;
    var list = [];
    while (s < to - 0.3) {
      list.push(s);
      var d = s - at;
      s += r.weirAt < 0 ? 1.3 : d < -30 ? 2 : d < -13 ? 1.1 : d < -APRON - 0.1 ? 0.62 : d < 0.4 ? 0.46 : 1.6;
    }
    list.push(to);
    return [from, to, list];
  }

  /** One point of the surface: f of the way across, at s. face: 1 on the fall of a weir. */
  function wet(r, s, f, flat, face) {
    var B = r.built;
    var u = clamp(s / STEP, 0, ROWS);
    var i = Math.min(ROWS - 1, Math.floor(u));
    u -= i;
    var j = f > 0 ? 1 : 0;
    var reach = Math.min(B.reach[j][i], B.reach[j][i + 1]);
    var e = B.edge[j][i] + (B.edge[j][i + 1] - B.edge[j][i]) * u;
    // Out under the bank where there is one; at the seam between two arms exactly to it.
    var lat = Math.abs(f) > 1 ? (reach < 0.6 ? e + (r.turn > 0 ? 0.5 : 0) : e + 1.3) * (f > 0 ? 1 : -1) : f * e;
    var deep = depth(r, s, f, lat, j, e);
    r.pin(s, lat, tt);
    r.rough(s, lat, ro);
    var h = flat ? 0 : ro[0];
    var foam = ro[1];
    var heave = flat ? 0 : ro[2];
    var sa = (r.climb(Math.min(SEG, s + EPS)) - r.climb(Math.max(0, s - EPS))) / (2 * EPS);
    var sc = 0;
    if (!flat) {
      sa += (r.rough(s + EPS, lat, ro)[0] - r.rough(s - EPS, lat, ro)[0]) / (2 * EPS);
      sc = (r.rough(s, lat + EPS, ro)[0] - r.rough(s, lat - EPS, ro)[0]) / (2 * EPS);
    }
    var rap = r.rapidsAt >= 0 ? smoothstep(-10, 10, s - r.rapidsAt) * smoothstep(166, 142, s - r.rapidsAt) : r.weirAt >= 0 ? 0.8 * smoothstep(-40, -12, s - r.weirAt) * smoothstep(-APRON + 1, -APRON, s - r.weirAt) : 0;
    var id = WM.nv++;
    var o = id * 7;
    var q = id * 28 + 12;
    WM.f[o] = tt[0] - r.x[0];
    WM.f[o + 1] = tt[3] + h;
    WM.f[o + 2] = tt[1] - r.z[0];
    WM.b[q] = clamp(sa / 1.6, -1, 1) * 127;
    WM.b[q + 1] = clamp(sc / 1.6, -1, 1) * 127;
    WM.b[q + 2] = clamp(heave / 0.5, 0, 1) * 127;
    WM.b[q + 3] = face ? 127 : 0;
    WM.u[q + 4] = deep * 255;
    WM.u[q + 5] = b8(face ? 0 : rap);
    WM.u[q + 6] = b8(face ? 0 : foam);
    WM.u[q + 7] = face ? b8(smoothstep(0.10, 0.62, (r.weirAt - s) / APRON + 0.10 * (vnoise(lat * 0.9, 3) - 0.5))) : 0;
    WM.h[(q + 8) >> 1] = s * 32;
    WM.h[(q + 10) >> 1] = lat * 128;
    return id;
  }

  function* water(r) {
    var B = r.built;
    var ox = r.x[0];
    var oz = r.z[0];
    var gap = broken(r);
    WM.reset();
    for (var i = 0; i <= ROWS; i++) {
      var s = i * STEP;
      var cs = Math.cos(r.h[i]);
      var sn = Math.sin(r.h[i]);
      for (var c = 0; c < NW; c++) {
        var f = WC[c];
        var j = f > 0 ? 1 : 0;
        var e = B.edge[j][i];
        // Out under the bank where there is one; at the seam between two arms exactly to it.
        var lat = Math.abs(f) > 1 ? (B.reach[j][i] < 0.6 ? e + (r.turn > 0 ? 0.5 : 0) : e + 1.3) * (f > 0 ? 1 : -1) : f * e;
        var deep = depth(r, s, f, lat, j, e);
        WM.nv = c + i * NW;
        var id = WM.nv++;
        var o = id * 7;
        var q = id * 28 + 12;
        WM.f[o] = r.x[i] + cs * lat - ox;
        WM.f[o + 1] = r.y[i];
        WM.f[o + 2] = r.z[i] + sn * lat - oz;
        WM.b[q] = WM.b[q + 1] = WM.b[q + 2] = WM.b[q + 3] = 0;
        WM.u[q + 4] = deep * 255;
        WM.u[q + 5] = WM.u[q + 6] = WM.u[q + 7] = 0;
        WM.h[(q + 8) >> 1] = s * 32;
        WM.h[(q + 10) >> 1] = lat * 128;
      }
      if (i % 34 === 33) {
        yield;
      }
    }
    for (var bl = 0; bl < BLOCKS; bl++) {
      var from = WM.ni;
      for (i = bl * BLOCK; i < (bl + 1) * BLOCK; i += 2) {
        for (c = 0; c < NW - 1 && !(gap && i * STEP >= gap[0] && i * STEP < gap[1]); c++) {
          var p = i * NW + c;
          WM.quad(p, p + 2 * NW, p + 2 * NW + 1, p + 1);
        }
      }
      B.wl.push(from, WM.ni - from);
    }
    B.water = WM.upload();
    yield;
    if (!gap) {
      return;
    }
    WM.reset();
    var list = gap[2];
    var last = -1;
    for (i = 0; i < list.length; i++) {
      s = list[i];
      var ds = s - r.weirAt;
      var face = r.weirAt >= 0 && ds > -APRON - 0.31 && ds < 0.23 ? 1 : 0;
      // The fall wears its picture another way up from the river's, so the lines where they meet are there twice.
      for (var twice = last >= 0 && face !== last ? 0 : 1; twice < 2; twice++) {
        for (c = 0; c < NF; c++) {
          wet(r, s, FC[c], i === 0 || i === list.length - 1, twice ? face : last);
        }
      }
      if (i > 0) {
        p = WM.nv - NF * (face !== last ? 3 : 2);
        for (c = 0; c < NF - 1; c++) {
          WM.quad(p + c, p + NF + c, p + NF + c + 1, p + c + 1);
        }
      }
      last = face;
      if (i % 7 === 6) {
        yield;
      }
    }
    B.white = WM.upload();
    r.pin((gap[0] + gap[1]) / 2, 0, tt);
    B.white.ball = [tt[0], tt[3], tt[1], (gap[1] - gap[0]) / 2 + 20];
    yield;
  }

  /* ---------------- building and drawing ---------------- */

  function* build(r) {
    if (r.built && r.built.ready) {
      r.old = r.built;               // on show until the new one is done
    }
    prepare(r);
    yield;
    yield* plants(r);
    yield* ground(r);
    yield* water(r);
    SM.reset();
    yield* Places.build(r, SM);
    if (SM.ni) {
      r.built.solid = SM.upload();
      r.built.solid.ball = SM.ball();
    }
    r.built.ready = true;
    if (r.old) {
      var now = r.built;
      r.built = r.old;
      r.old = null;
      free(r);
      r.built = now;
    }
  }

  function free(r) {
    var B = r.built;
    if (B) {
      freeMesh(B.white);
      freeMesh(B.ground);
      freeMesh(B.water);
      freeMesh(B.plants);
      freeMesh(B.solid);
      if (B.extra) {
        B.extra.forEach(freeMesh);
      }
    }
    r.built = null;
    if (r.old) {
      r.built = r.old;
      r.old = null;
      free(r);
    }
  }

  return { init: init, build: build, free: free, spot: spot, quality: quality, Q: Q, safe: clearSide, BLOCKS: BLOCKS, PB: 5 };
})();
