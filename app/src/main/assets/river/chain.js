'use strict';

/**
 * The river's shape: 400 m stretches, each placed at the end of the one it flows out of, so whatever the
 * rower's route the water, the banks and the woods join exactly. The game sends a stretch's figures once
 * it comes into range (two curvatures and what stands where) and which stretch is its parent.
 *
 * World: x and z in metres, y up, heading 0 looks along -z and grows to the right. `s` is metres up the
 * stretch, `lat` metres to the right of the middle when you look upstream.
 */
var SEG = 400;
var STEP = 4;                      // metres between rows
var ROWS = SEG / STEP;             // 100 of them, 101 lines
var HALF = 15;                     // half the river's width: HALF_WIDTH in the game
var FORK = 0.64;                   // radians each arm turns away
var TURN_M = 54;                   // over which it does
var WEIR_UP = 2.6;                 // the sill's height: a little above the eye of someone in the boat
var APRON = 4.6;                   // length of the face below it
var RAPIDS_M = 152;
var RAPIDS_UP = 1.1;

function Reach(g) {
  this.id = g[0];
  this.parent = g[1];
  this.index = g[2];
  this.turn = g[3];
  this.a = g[4] * 1e-4;
  this.b = g[5] * 1e-4;
  this.mark = g[6];
  this.markAt = g[7];
  this.markSide = g[8];
  this.rapidsAt = g[9];
  this.weirAt = g[10];
  this.weirDone = g[11];
  this.rocks = g.length > 12 ? g.slice(12, 18) : null;
  this.x = new Float64Array(ROWS + 1);
  this.z = new Float64Array(ROWS + 1);
  this.h = new Float64Array(ROWS + 1);
  this.y = new Float64Array(ROWS + 1);
  this.placed = false;
  this.sib = 0;                    // the other arm's id, at a fork
  this.seen = 0;
  this.built = null;               // bank.js
  this.dest = null;                // {s, kind} when the named place is on this stretch
}

/** Heading turned since the stretch began: the fork's turn eased in, then the two bends. */
Reach.prototype.bend = function (s) {
  var k = Math.PI / SEG;
  return this.turn * FORK * smooth01(s / TURN_M) + this.a / k * (1 - Math.cos(s * k)) + this.b / (2 * k) * (1 - Math.cos(2 * s * k));
};

/** Metres the water has climbed since the stretch began. */
Reach.prototype.climb = function (s) {
  var y = 0;
  if (this.rapidsAt >= 0) {
    y += RAPIDS_UP * clamp((s - this.rapidsAt) / RAPIDS_M, 0, 1);
  }
  if (this.weirAt >= 0) {
    var t = clamp((s - this.weirAt + APRON) / APRON, 0, 1);
    y += WEIR_UP * t * t * (3 - 2 * t);
  }
  return y;
};

/* ---------------- white water ---------------- */

/** Metres across to the clear way past a rock. */
function clearSide(rock) { return rock > 0 ? -5 : 5; }

/**
 * How the water stands at (s, lat) where it is broken: out = [metres above the level, how white 0..1, how much it
 * heaves in metres]. The waves stand still and the river runs through them, as they do.
 */
Reach.prototype.rough = function (s, lat, out) {
  var h = 0;
  var f = 0;
  var a = 0;
  var n = 0;
  if (this.rapidsAt >= 0 && this.rocks) {
    var q = s - this.rapidsAt;
    var m = smoothstep(-4, 14, q) * smoothstep(164, 146, q);
    if (m > 0) {
      var k = clamp((q - 20) / 22, 0, 5);
      var k0 = Math.floor(k);
      var la = clearSide(this.rocks[k0]);
      var lb = clearSide(this.rocks[Math.min(5, k0 + 1)]);
      var line = la + (lb - la) * smooth01((k - k0) * 1.5 - 0.25);
      var off = Math.abs(lat - line);
      var open = smoothstep(2.0, 5.6, off);
      n = vnoise(s * 0.10 + 3, lat * 0.17 + 9);
      // Short steep waves across the river, broken into pieces.
      var w = Math.sin((s + 5.5 * vnoise(lat * 0.21 + 5, s * 0.045)) * 1.62);
      var up = w > 0 ? w * w : -0.4 * w * w;
      var amp = 0.36 * (0.10 + 0.90 * open) * (0.30 + 1.0 * n);
      h += amp * up;
      f = Math.max(f, open * (0.10 + 0.36 * n) + open * (0.40 + n) * 0.85 * smoothstep(0.35, 0.95, w));
      a += 0.07 * open;
      for (var j = Math.max(0, k0 - 1); j <= Math.min(5, k0 + 2); j++) {
        var ds = q - 20 - 22 * j;
        if (ds > 6 || ds < -21) {
          continue;
        }
        var dl = Math.abs(lat - this.rocks[j]);
        // It heaps up against the rock, tears off down both sides of it and leaves a hole behind.
        var g = Math.exp(-(ds - 1.9) * (ds - 1.9) / 1.5 - dl * dl / 4.5);
        h += 0.46 * g;
        f = Math.max(f, 1.1 * g);
        if (ds < 0) {
          var arm = dl - 1.7 + 0.27 * ds;
          g = Math.exp(-arm * arm / (0.45 - 0.05 * ds)) * Math.exp(ds / 10) * smoothstep(0, -1.4, ds);
          h += 0.42 * g;
          f = Math.max(f, 1.15 * g);
          g = Math.exp(-dl * dl / 2.4) * Math.exp(ds / 5) * smoothstep(0, -0.8, ds);
          h -= 0.22 * g;
          f = Math.max(f, 0.9 * g);
          // Beside it the clear way narrows to a tongue between two lips of white, and stands up in waves where that ends.
          var side = lat - clearSide(this.rocks[j]);
          side = side < 0 ? -side : side;
          var wide = 0.7 + 2.9 * clamp((ds + 13) / 13, 0, 1);
          var lip = side - wide;
          g = Math.exp(-lip * lip / 0.30) * smoothstep(-14, -10, ds) * smoothstep(0, -2, ds);
          h += 0.24 * g;
          f = Math.max(f, 0.75 * g);
          g = Math.exp(-side * side / 5.5) * smoothstep(-21, -17, ds) * smoothstep(-11, -13.5, ds);
          w = Math.sin((ds + 0.5 * side) * 2.0);
          h += 0.34 * g * (w > 0 ? w * w : -0.4 * w * w);
          f = Math.max(f, g * (0.2 + 0.8 * smoothstep(0.2, 0.9, w)));
        }
      }
      h *= m;
      f *= m;
      a *= m;
    }
  }
  if (this.weirAt >= 0) {
    var d = s - this.weirAt;
    if (d > -58 && d < 1) {
      n = vnoise(lat * 0.33 + 7, s * 0.30 + this.id % 61);
      // The boil at the foot, thrown up in a lumpy wall, and the waves that march away from it.
      var b = d + APRON + 1.9;
      h += (0.22 + 0.75 * n) * Math.exp(-b * b / 2.4);
      w = Math.sin((d + 2.2 * vnoise(lat * 0.25 + 3, 8)) * 1.75);
      h += (w > 0 ? w * w : -0.4 * w * w) * 0.36 * (0.4 + n) * smoothstep(-APRON - 2.6, -APRON - 5, d) * Math.exp((d + APRON + 4) / 9);
      f = Math.max(f, smoothstep(-APRON - 7.5 - 3 * n, -APRON - 3, d) * smoothstep(1, -APRON + 0.2, d) * 1.2,
        (0.10 + 0.55 * n + 0.45 * smoothstep(0.3, 0.95, w)) * smoothstep(-34, -APRON - 5, d) * smoothstep(-APRON + 1, -APRON, d), 0.20 * smoothstep(-58, -30, d) * smoothstep(-APRON + 1, -APRON, d));
      a = Math.max(a, 0.17 * Math.exp(-b * b / 9));
    }
  }
  out[0] = h;
  out[1] = f;
  out[2] = a;
  return out;
};

Reach.prototype.place = function (x, z, h, y) {
  var n = 8;
  this.x[0] = x; this.z[0] = z; this.h[0] = h; this.y[0] = y;
  for (var i = 1; i <= ROWS; i++) {
    for (var k = 0; k < n; k++) {
      var t = h + this.bend(((i - 1) + (k + 0.5) / n) * STEP);
      x += Math.sin(t) * STEP / n;
      z -= Math.cos(t) * STEP / n;
    }
    this.x[i] = x; this.z[i] = z;
    this.h[i] = h + this.bend(i * STEP);
    this.y[i] = y + this.climb(i * STEP);
  }
  this.placed = true;
};

/** Place it so that it ends where the next one begins. */
Reach.prototype.placeBack = function (x, z, h, y) {
  this.place(0, 0, h - this.bend(SEG), y - this.climb(SEG));
  var dx = x - this.x[ROWS];
  var dz = z - this.z[ROWS];
  for (var i = 0; i <= ROWS; i++) {
    this.x[i] += dx;
    this.z[i] += dz;
  }
};

/** out: x, z, heading, water level at s (0..400) and lat metres right of the middle. */
Reach.prototype.pin = function (s, lat, out) {
  var f = clamp(s / STEP, 0, ROWS);
  var i = Math.min(ROWS - 1, Math.floor(f));
  f -= i;
  var h = this.h[i] + (this.h[i + 1] - this.h[i]) * f;
  out[0] = this.x[i] + (this.x[i + 1] - this.x[i]) * f + Math.cos(h) * lat;
  out[1] = this.z[i] + (this.z[i + 1] - this.z[i]) * f + Math.sin(h) * lat;
  out[2] = h;
  out[3] = this.y[0] + this.climb(clamp(s, 0, SEG));
  return out;
};

var Chain = (function () {
  var all = {};                    // id -> Reach
  var here = 0;                    // the stretch the boat is on
  var next = 0;
  var clock = 0;
  var lost = 0;

  function childOf(id) {
    for (var k in all) {
      if (all[k].parent === id && all[k].placed) {
        return all[k];
      }
    }
    return null;
  }

  function settle() {
    // A few passes: each one may place the neighbour of what the last one placed.
    for (var pass = 0; pass < 4; pass++) {
      var more = false;
      for (var k in all) {
        var r = all[k];
        if (r.placed) {
          continue;
        }
        var up = all[r.parent];
        if (r.parent && up && up.placed) {
          r.place(up.x[ROWS], up.z[ROWS], up.h[ROWS], up.y[ROWS]);
          more = true;
          continue;
        }
        var kid = childOf(r.id);
        if (kid) {
          r.placeBack(kid.x[0], kid.z[0], kid.h[0], kid.y[0]);
          more = true;
        }
      }
      if (!more) {
        break;
      }
    }
  }

  function add(g) {
    var r = all[g[0]];
    if (r) {
      r.seen = clock;
      r.weirDone = g[11];
      return;
    }
    r = all[g[0]] = new Reach(g);
    r.seen = clock;
    for (var k in all) {
      if (r.turn && all[k] !== r && all[k].parent === r.parent && all[k].turn === -r.turn) {
        r.sib = all[k].id;
        all[k].sib = r.id;
      }
    }
    if (r.id === here || !here) {
      var any = false;
      for (var j in all) {
        any = any || all[j].placed;
      }
      if (!any) {
        r.place(0, 0, 0, 0);
      }
    }
    settle();
  }

  /** Where the boat is now. Somewhere quite else (another expedition) starts the world again. */
  function where(on, nx, dt) {
    here = on;
    next = nx;
    clock += dt;
    var r = all[on];
    if (r && !r.placed) {
      lost += dt;
      if (lost > 0.4) {
        for (var k in all) {
          if (all[k].placed) {
            drop(all[k]);
          }
        }
        r.place(0, 0, 0, 0);
        settle();
        lost = 0;
      }
    } else {
      lost = 0;
    }
    if (r) {
      r.seen = clock;
    }
    for (var j in all) {
      var q = all[j];
      if (clock - q.seen > 6 && Math.abs(q.index - (r ? r.index : 0)) > 0) {
        drop(q);
      }
    }
  }

  function drop(r) {
    if (r.built) {
      Bank.free(r);
    }
    delete all[r.id];
    for (var k in all) {
      if (all[k].sib === r.id) {
        all[k].sib = 0;
      }
    }
  }

  function clear() {
    for (var k in all) {
      drop(all[k]);
    }
    here = next = 0;
  }

  /** The stretch and place on it `s` metres from the start of `r`, following the rower's way where it is known. */
  function walk(r, s) {
    var n = 0;
    while (r && s < 0 && n++ < 6) {
      var up = all[r.parent];
      if (!up || !up.placed) {
        break;
      }
      r = up;
      s += SEG;
    }
    while (r && s > SEG && n++ < 6) {
      var best = null;
      for (var k in all) {
        var c = all[k];
        if (c.parent === r.id && c.placed && (!best || c.id === next || c.id === here)) {
          best = c;
        }
      }
      if (!best) {
        break;
      }
      r = best;
      s -= SEG;
    }
    walked.r = r;
    walked.s = s;
    return walked;
  }
  var walked = { r: null, s: 0 };

  return { add: add, where: where, walk: walk, clear: clear, all: function () { return all; }, get: function (id) { return all[id]; }, here: function () { return all[here]; }, next: function () { return next; } };
})();
