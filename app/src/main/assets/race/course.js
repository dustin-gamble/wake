'use strict';

/**
 * The course and its banks: a line down the middle of the water, the land either side of it, and what stands there, built
 * a few milliseconds at a time in lengths of 500 m. DUEL's is dead straight; PACK's four wind as the game's own bends do.
 * s is metres from the start along the middle, lat metres to the right of it, t metres back from the water's edge.
 *
 * What a place looks like is in SITES: its light (sky.js), how wide the water is, how the land lies, and `dress`.
 */
var SITES = {};              // filled in by site.js

var STEP = 5;                // between two lines across the ground
var LEN = 500;               // a length of bank
var BL = 50;                 // the pieces it is drawn in
var NB = LEN / BL;
var BEFORE = 250;            // how much of the river there is before the start, and after the finish
var AFTER = 450;

function Course(kind, R, bends, bridges) {
  var S = SITES[kind];
  this.kind = kind;
  this.site = S;
  this.R = R;
  this.bends = bends || [];
  this.bridges = (bridges || []).map(function (b) { return { s: b[0] * R, name: b[1] }; });
  this.s0 = -BEFORE;
  this.n = Math.ceil((BEFORE + R + AFTER) / LEN) * LEN / STEP;
  this.s1 = this.s0 + this.n * STEP;
  var n = this.n + 1;
  this.x = new Float32Array(n);
  this.z = new Float32Array(n);
  this.h = new Float32Array(n);
  this.e = [new Float32Array(n), new Float32Array(n)];         // how far the water reaches: left, right
  this.room = [new Float32Array(n), new Float32Array(n)];      // and how far the land may go before it folds over itself
  this.shade = null;
  this.reaches = [];
  for (var i = 0; i < this.n * STEP / LEN; i++) {
    // dark: the shade its trees throw; shaded: the ground on show has it.
    this.reaches.push({ k: i, built: false, ox: 0, oz: 0, plants: null, solid: null, folk: null, sign: null, dark: [], shaded: false });
  }
  this.ground = null;
  this.lists = null;                 // where each piece of the ground is in its mesh: the two only ever change together
  this.signs = null;                 // its banners and boards, as a picture
  this.line0 = 0;
  // The way the line runs: each bend turns by what a crew could steer, eased in and out.
  var turn = 0;
  var wob = S.wander || 0;
  var x = 0;
  var z = 0;
  for (i = 0; i < n; i++) {
    var s = this.s0 + i * STEP;
    var q = s / R;
    var h = 0;
    for (var b = 0; b < this.bends.length; b++) {
      var B = this.bends[b];
      var all = Math.min(0.92, (B[1] - B[0]) * R / 170);
      h += (B[2] ? 1 : -1) * all * smoothstep(B[0], B[1], q);
    }
    h += wob * Math.sin(s * 0.0125 + 1.7) * smoothstep(-20, 120, s) * smoothstep(R + 100, R - 60, s);
    this.h[i] = h;
    if (i) {
      var m = (h + this.h[i - 1]) / 2;
      x += Math.sin(m) * STEP;
      z -= Math.cos(m) * STEP;
    }
    this.x[i] = x;
    this.z[i] = z;
  }
  for (i = 0; i < n; i++) {
    s = this.s0 + i * STEP;
    var k = (this.h[Math.min(n - 1, i + 3)] - this.h[Math.max(0, i - 3)]) / (6 * STEP);
    for (var j = 0; j < 2; j++) {
      var sd = j ? 1 : -1;
      var e = S.edge(this, sd, s);
      this.e[j][i] = e;
      this.room[j][i] = k * sd > 0.0004 ? Math.min(150, 0.86 / (k * sd) - e) : 150;
    }
  }
}

/** out: x, z and heading at s, lat metres right of the middle. */
Course.prototype.on = function (s, lat, out) {
  var f = clamp((s - this.s0) / STEP, 0, this.n - 0.001);
  var i = Math.floor(f);
  f -= i;
  var h = this.h[i] + (this.h[i + 1] - this.h[i]) * f;
  out[0] = this.x[i] + (this.x[i + 1] - this.x[i]) * f + Math.cos(h) * lat;
  out[1] = this.z[i] + (this.z[i + 1] - this.z[i]) * f + Math.sin(h) * lat;
  out[2] = h;
  return out;
};
Course.prototype.edge = function (sd, s) {
  var f = clamp((s - this.s0) / STEP, 0, this.n - 0.001);
  var i = Math.floor(f);
  var E = this.e[sd > 0 ? 1 : 0];
  return E[i] + (E[i + 1] - E[i]) * (f - i);
};
Course.prototype.space = function (sd, s) { return this.room[sd > 0 ? 1 : 0][clamp(Math.round((s - this.s0) / STEP), 0, this.n)]; };
/** The inside of a bend must not fold over itself: distances back from the water are drawn in. */
function squeeze(t, most) { return t <= 0 || most >= 149.9 ? t : t / (1 + t * (1 / Math.max(2, most) - 1 / 150)); }

/** out: x, ground height, z, heading, at t metres back from the water. */
Course.prototype.spot = function (sd, s, t, out) {
  t = squeeze(t, this.space(sd, s));
  this.on(s, sd * (this.edge(sd, s) + t), tmp3);
  out[0] = tmp3[0];
  out[1] = this.site.lie(this, sd, s, t, tmp3[0], tmp3[1]);
  out[2] = tmp3[1];
  out[3] = tmp3[2];
  return out;
};
var tmp3 = [0, 0, 0];
var spt = [0, 0, 0, 0];

/* ---------------- plants ---------------- */

var WHITE = [1, 1, 1];
var TREE = {
  oak: [['oak0', 'oak1'], 14, 'oak'], alder: [['alder0'], 11.5, 'alder'], willow: [['will0'], 11.5, 'willow'], birch: [['birch0', 'birch1'], 15, 'birch'],
  pine: [['pine0'], 19, null], fir: [['fir0', 'fir1'], 19, null], pop: [['pop0', 'pop1'], 21, 'poplar'], snag: [['snag0'], 8, null]
};
function pick(list, u) { return list[Math.min(list.length - 1, Math.floor(u * list.length))]; }

/**
 * One length of bank while it is being built: four meshes, each with what is seen from afar (`big`) and what only counts close to,
 * piece by piece, so that a run of either is one draw.
 */
var Site = (function () {
  var PM = null;
  var SM = null;
  var FM = null;
  var GM = null;
  var XM = null;
  var B = { c: null, r: null, ox: 0, oz: 0, rng: null, s0: 0, s1: 0, keep: [], dark: null };
  var marks = [];

  function init() {
    PM = PM || twice(new RMesh(15000, 24000));
    SM = SM || twice(new RMesh(30000, 60000));
    FM = FM || twice(new RMesh(16000, 26000));
    XM = XM || twice(new RMesh(600, 1200));
    GM = GM || new RMesh(34000, 200000);
  }
  function twice(m) {
    m.idx = new Uint16Array(m.maxI * 2);         // room for the far list after the near one
    return m;
  }

  /** A plant H metres tall that turns to the camera. */
  function card(name, x, y, z, H, tint, dim, seen, sway, flip) {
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
    x -= B.ox;
    z -= B.oz;
    var a = PM.plant(x, y, z, -hw, 0, r, g, b, u0, C[3], 0, seen, 0, 0);
    PM.plant(x, y, z, hw, 0, r, g, b, u1, C[3], 0, seen, 0, 0);
    PM.plant(x, y, z, hw, H, r, g, b, u1, C[1], sway, seen, 0, 0);
    PM.plant(x, y, z, -hw, H, r, g, b, u0, C[1], sway, seen, 0, 0);
    PM.quad(a, a + 1, a + 2, a + 3);
  }
  /** One that stands as built, between two places on the ground. */
  function board(name, x0, y0, z0, x1, y1, z1, H0, H1, tint, dim, seen, sway, u0, u1, tint1) {
    var C = PLANTS[name];
    if (!PM.room(4, 6)) {
      return;
    }
    var turn = Math.atan2(z1 - z0, x1 - x0);
    var L = Math.sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0));
    var q = Math.round((((turn / (Math.PI * 2)) % 1) + 1) % 1 * 255) % 255;
    var r = tint[0] * dim;
    var g = tint[1] * dim;
    var b = tint[2] * dim;
    var a0 = C[0] + (C[2] - C[0]) * u0;
    var a1 = C[0] + (C[2] - C[0]) * u1;
    x0 -= B.ox;
    z0 -= B.oz;
    // (The corner is stretched along by at most 255 m in 1/128 steps.)
    var a = PM.plant(x0, y0, z0, 0, 0, r, g, b, a0, C[3], 0, seen, 1, q);
    PM.plant(x0, y0, z0, 0, H0, r, g, b, a0, C[1], sway, seen, 1, q);
    if (tint1) {                     // it goes over into the colour of the next one along
      r = tint1[0] * dim;
      g = tint1[1] * dim;
      b = tint1[2] * dim;
    }
    PM.plant(x0, y1, z0, L, 0, r, g, b, a1, C[3], 0, seen, 1, q);
    PM.plant(x0, y1, z0, L, H1, r, g, b, a1, C[1], sway, seen, 1, q);
    PM.quad(a, a + 2, a + 3, a + 1);
  }

  function clear(sd, s, t) {
    for (var i = 0; i < B.keep.length; i++) {
      var K = B.keep[i];
      if (K[0] === sd && s > K[1] && s < K[2] && t > K[3] && t < K[4]) {
        return false;
      }
    }
    return true;
  }
  function tree(sd, s, t, kind, k, seen) {
    var rng = B.rng;
    var u = rng();
    var v = rng();
    var w = rng();
    if (!clear(sd, s, t) || B.c.space(sd, s) < t * 0.5) {
      return;
    }
    B.c.spot(sd, s, t, spt);
    var T = TREE[kind];
    var tint = T[2] ? pick(SE[T[2]], u) : WHITE;
    var H = T[1] * k * (0.80 + 0.40 * v);
    card(pick(T[0], w), spt[0], spt[1], spt[2], H, tint, 0.84 + 0.30 * ((u * 7) % 1), seen || 800, 0.05, v * 9 % 1 < 0.5);
    dark(sd, s, t, Math.max(4.5, H * 0.42), 0.55);
  }
  /** The ground under it is darker. */
  function dark(sd, s, t, rad, k) { B.dark.push(sd, s, t, rad, k); }

  /** From here on, what is built belongs to piece b; big: seen from afar. */
  function mark(b, big) {
    closeMark();
    marks.push({ b: b, big: big, p: PM.ni, s: SM.ni, f: FM.ni, x: XM.ni, n: null });
  }
  function closeMark() {
    var m = marks[marks.length - 1];
    if (m && !m.n) {
      m.n = [PM.ni - m.p, SM.ni - m.s, FM.ni - m.f, XM.ni - m.x];
    }
  }
  /** Put a mesh's triangles in the order they are drawn in: near lists, then far ones. */
  function order(M, key, q) {
    if (!M.ni) {
      return null;
    }
    var src = M.idx.slice(0, M.ni);
    var near = [];
    var far = [];
    M.ni = 0;
    for (var pass = 0; pass < 2; pass++) {
      for (var b = 0; b < NB; b++) {
        var from = M.ni;
        for (var g = 0; g < (pass ? 1 : 2); g++) {
          for (var i = 0; i < marks.length; i++) {
            var m = marks[i];
            if (m.b === b && m.big === !g && m.n[q]) {
              M.idx.set(src.subarray(m[key], m[key] + m.n[q]), M.ni);
              M.ni += m.n[q];
            }
          }
        }
        (pass ? far : near).push(from, M.ni - from);
      }
    }
    var up = M.upload();
    up.near = near;
    up.far = far;
    return up;
  }

  /*
   * Both builders below are run a slice at a time, with frames drawn between the slices. So whatever is on show stays as it was until
   * the last slice, which puts the new thing in its place whole.
   */

  /** Everything on one length of bank. */
  function* reach(c, r) {
    B.c = c;
    B.r = r;
    B.s0 = c.s0 + r.k * LEN;
    B.s1 = B.s0 + LEN;
    c.on(B.s0 + LEN / 2, 0, tmp3);
    B.ox = tmp3[0];
    B.oz = tmp3[1];
    B.dark = [];
    B.rng = seeded(r.k * 977 + c.site.seed);
    B.keep = [];
    marks.length = 0;
    PM.reset();
    SM.reset();
    FM.reset();
    XM.reset();
    c.site.keep(c, B);
    for (var b = 0; b < NB; b++) {
      yield* c.site.dress(c, B, b, B.s0 + b * BL);
      yield;
    }
    closeMark();
    var made = [null, null, null, null];
    var done = false;
    try {
      made[0] = order(PM, 'p', 0);
      yield;
      made[1] = order(SM, 's', 1);
      yield;
      made[2] = order(FM, 'f', 2);
      made[3] = order(XM, 'x', 3);
      drop(r);
      r.ox = B.ox;
      r.oz = B.oz;
      r.plants = made[0];
      r.solid = made[1];
      r.folk = made[2];
      r.sign = made[3];
      r.shaded = r.shaded && r.dark.length === B.dark.length;      // the same trees again after a while out of sight: no new ground for that
      r.dark = B.dark;
      r.built = done = true;
    } finally {
      if (!done) {                   // given up half way, for another course
        made.forEach(freeMesh);
      }
    }
  }

  function solids() { Kit.on(SM, B.ox, B.oz, ATLAS); }
  function cloths() { Kit.on(FM, B.ox, B.oz, FOLK); }
  function signs() { Kit.on(XM, B.ox, B.oz, SIGNS); }

  /** Someone on the bank. who: which of them; pose is the shader's business. */
  function person(x, y, z, who, k) {
    if (!FM.room(4, 6)) {
      return;
    }
    var C = FOLK['p' + (season > 1 ? 1 : 0) + (who % 10) + '0'];
    var w = C[4] / 2 / 1.2 * k;
    var h = C[5] / 2.4 * k;
    var ph = hash2(Math.round(x * 31), Math.round(z * 17)) * 2 - 1;
    var l = 214 + 41 * hash2(who, 9 + Math.round(x * 7));
    var e = 0.0004;
    x -= B.ox;
    z -= B.oz;
    var a = FM.solid(x, y, z, -w, 0, ph, 0.25, l, l, l, 255, C[0] + e, C[3] - e);
    FM.solid(x, y, z, w, 0, ph, 0.25, l, l, l, 255, C[2] - e, C[3] - e);
    FM.solid(x, y, z, w, h, ph, 0.25, l, l, l, 255, C[2] - e, C[1] + e);
    FM.solid(x, y, z, -w, h, ph, 0.25, l, l, l, 255, C[0] + e, C[1] + e);
    FM.quad(a, a + 1, a + 2, a + 3);
  }
  /** A row of them from (x0, z0) to (x1, z1) at height y: the strip is cut at `u` so that no two rows match. */
  function row(x0, y, z0, x1, z1, u) {
    var C = FOLK['row' + (season > 1 ? 1 : 0) + '0'];
    var L = Math.sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0));
    var at = 0;
    var e = 0.0006;
    while (at < L - 0.05) {
      var go = Math.min(L - at, (1 - u) * 8);
      if (!FM.room(4, 6)) {
        return;
      }
      var a0 = at / L;
      var a1 = (at + go) / L;
      var ph = hash2(Math.round(x0 * 7 + at), Math.round(y * 40)) * 2 - 1;
      var l = 200 + 45 * hash2(Math.round(at * 3 + x0), Math.round(y * 9));
      var u0 = C[0] + e + (C[2] - C[0] - 2 * e) * u;
      var u1 = C[0] + e + (C[2] - C[0] - 2 * e) * (u + go / 8);
      var ax = lerp(x0, x1, a0) - B.ox;
      var az = lerp(z0, z1, a0) - B.oz;
      var bx = lerp(x0, x1, a1) - B.ox;
      var bz = lerp(z0, z1, a1) - B.oz;
      var a = FM.solid(ax, y, az, 0, 0, ph, 0.5, l, l, l, 255, u0, C[3] - e);
      FM.solid(bx, y, bz, 0, 0, ph, 0.5, l, l, l, 255, u1, C[3] - e);
      FM.solid(bx, y + C[5], bz, 0, 0, ph, 0.5, l, l, l, 255, u1, C[1] + e);
      FM.solid(ax, y + C[5], az, 0, 0, ph, 0.5, l, l, l, 255, u0, C[1] + e);
      FM.quad(a, a + 1, a + 2, a + 3);
      at += go;
      u = 0;
    }
  }
  /** A flag on a pole at the frame's (x, y, z), h tall; it flies downwind in the frame's own directions (dx, dz). */
  function flag(x, y, z, h, w, which, dx, dz) {
    solids();
    pinAgain();
    Kit.beam([x, y, z], [x, y + h, z], 0.09, 'white', [236, 234, 226]);
    var C = FOLK['flag' + (((which % 4) + 4) & 3)];
    var p = Kit.world(x, y + h - 0.08, z);
    var q = Kit.world(x + dx * w, y + h - 0.08, z + dz * w);
    if (!FM.room(6, 12)) {
      return;
    }
    var e = 0.001;
    var hh = w * 0.66;
    var nx = -(q[2] - p[2]) / w;
    var nz = (q[0] - p[0]) / w;
    var a = FM.nv;
    for (var i = 0; i < 3; i++) {
      var f = i / 2;
      for (var k = 0; k < 2; k++) {
        FM.solid(lerp(p[0], q[0], f) - B.ox, p[1] - k * hh, lerp(p[2], q[2], f) - B.oz, nx, 0.1, nz, 0.75, 255, 255, 255, f * 255, C[0] + e + (C[2] - C[0] - 2 * e) * f, k ? C[3] - e : C[1] + e);
      }
    }
    FM.quad(a, a + 1, a + 3, a + 2);
    FM.quad(a + 2, a + 3, a + 5, a + 4);
  }
  var pinned = [0, 0, 0, 0];
  /** The frame for the kit: z looks out over the water, x along the bank (with the race on the right bank, against it on the left). */
  function pin(sd, s, t, y) {
    B.c.spot(sd, s, t, spt);
    var g = y === undefined ? spt[1] : y;
    pinAt(spt[0], g, spt[2], spt[3] - sd * Math.PI / 2);
    return g;
  }
  function pinAt(x, y, z, h) {
    pinned[0] = x;
    pinned[1] = y;
    pinned[2] = z;
    pinned[3] = h;
    pinAgain();
  }
  function pinAgain() { Kit.pin(pinned[0], pinned[1], pinned[2], pinned[3]); }

  /* ---------------- the ground ---------------- */

  /** All of it at once, coarse in two degrees: the land is broad and quiet, so it is one mesh and one or two draws. */
  function* ground(c) {
    var COLS = c.site.cols;
    var NC = COLS.length;
    var NR = c.n + 1;
    var X = new Float32Array(NC * NR * 3);
    var D = new Float32Array(NC * NR);
    var shade = [];
    var with1 = c.reaches.filter(function (r) { return r.dark.length; });
    with1.forEach(function (r) { shade.push.apply(shade, r.dark); });
    GM.reset();
    for (var j = 0; j < 2; j++) {
      var sd = j ? 1 : -1;
      // The shade of the trees, from the list the plants left. (Reaches that are not built yet have none.)
      var d = shade;
      D.fill(0);
      for (var q = 0; q < d.length; q += 5) {
        if (d[q] !== sd) {
          continue;
        }
        var i0 = Math.max(0, Math.floor((d[q + 1] - d[q + 3] - c.s0) / STEP));
        var i1 = Math.min(c.n, Math.ceil((d[q + 1] + d[q + 3] - c.s0) / STEP));
        for (var i = i0; i <= i1; i++) {
          var ds = c.s0 + i * STEP - d[q + 1];
          for (var k = 1; k < NC; k++) {
            var dt = COLS[k] - d[q + 2];
            var w = 1 - (ds * ds + dt * dt) / (d[q + 3] * d[q + 3]);
            if (w > 0) {
              D[i * NC + k] += d[q + 4] * w;
            }
          }
        }
      }
      yield;
      for (i = 0; i < NR; i++) {
        var s = c.s0 + i * STEP;
        for (k = 0; k < NC; k++) {
          var t = squeeze(COLS[k], c.room[j][i]);
          c.on(s, sd * (c.e[j][i] + t), tmp3);
          var o = (i * NC + k) * 3;
          X[o] = tmp3[0];
          X[o + 1] = c.site.lie(c, sd, s, t, tmp3[0], tmp3[1]);
          X[o + 2] = tmp3[1];
        }
        if (i % 24 === 23) {
          yield;
        }
      }
      for (i = 0; i < NR; i++) {
        s = c.s0 + i * STEP;
        for (k = 0; k < NC; k++) {
          o = (i * NC + k) * 3;
          var a = (Math.max(0, i - 1) * NC + k) * 3;
          var b = (Math.min(NR - 1, i + 1) * NC + k) * 3;
          var l = (i * NC + Math.max(0, k - 1)) * 3;
          var m = (i * NC + Math.min(NC - 1, k + 1)) * 3;
          var ux = X[b] - X[a];
          var uy = X[b + 1] - X[a + 1];
          var uz = X[b + 2] - X[a + 2];
          var vx = X[m] - X[l];
          var vy = X[m + 1] - X[l + 1];
          var vz = X[m + 2] - X[l + 2];
          var nx = (uy * vz - uz * vy) * -sd;
          var ny = (uz * vx - ux * vz) * -sd;
          var nz = (ux * vy - uy * vx) * -sd;
          var n = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
          if (ny < 0) {
            n = -n;
          }
          c.site.paint(c, GM, X[o], X[o + 1], X[o + 2], nx / n, ny / n, nz / n, sd, s, squeeze(COLS[k], c.room[j][i]), 0.60 + 0.40 / (1 + D[i * NC + k] * 0.55));
        }
        if (i % 24 === 23) {
          yield;
        }
      }
    }
    var lists = [];
    for (var lod = 0; lod < 2; lod++) {
      var list = [];
      for (var bl = 0; bl * BL < c.n * STEP; bl++) {
        var from = GM.ni;
        for (j = 0; j < 2; j++) {
          for (i = bl * BL / STEP; i < (bl + 1) * BL / STEP; i += lod ? BL / STEP : 1) {
            var hop = lod ? BL / STEP : 1;
            for (k = 0; k < NC - 1; k++) {
              var p = j * NR * NC + i * NC + k;
              GM.quad(p, p + hop * NC, p + hop * NC + 1, p + 1);
            }
          }
        }
        list.push(from, GM.ni - from);
      }
      lists.push(list);
      yield;
    }
    var old = c.ground;
    c.ground = GM.upload();
    c.lists = lists;
    freeMesh(old);
    with1.forEach(function (r) { r.shaded = true; });
  }

  return { init: init, B: B, reach: reach, ground: ground, mark: mark, card: card, board: board, tree: tree, dark: dark, clear: clear, person: person, row: row, flag: flag, pin: pin, pinAt: pinAt, again: pinAgain, solids: solids, cloths: cloths, signs: signs };
})();

/** Is there a length of bank whose trees throw no shade yet? */
Course.prototype.pale = function () {
  return !this.ground || this.reaches.some(function (r) { return r.built && r.dark.length && !r.shaded; });
};
Course.prototype.free = function () {
  freeMesh(this.ground);
  this.ground = this.lists = null;
  if (this.signs) {
    gl.deleteTexture(this.signs);
    this.signs = null;
  }
  this.reaches.forEach(function (r) { drop(r); });
};
function drop(r) {
  r.plants = freeMesh(r.plants);
  r.solid = freeMesh(r.solid);
  r.folk = freeMesh(r.folk);
  r.sign = freeMesh(r.sign);
  r.built = false;
}

/** Points along the water, for the hills to stand back from: x, z, x, z ... */
Course.prototype.line = function (out, max) {
  var hop = Math.max(6, Math.ceil(this.n * 2 / (max - 4)));
  var k = 0;
  for (var i = 0; i <= this.n && k < max - 2; i += hop) {
    out[k++] = this.x[i];
    out[k++] = this.z[i];
  }
  return k;
};
