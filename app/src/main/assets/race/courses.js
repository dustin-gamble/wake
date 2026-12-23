'use strict';

/**
 * PACK's four rivers. The rules put the course in a river thirty metres across, its bridges' piers a fifth of the way in from each
 * side, and the short water on the inside of every bend; what stands round that is made up here. Each has a day of its own (MOODS).
 */
var PIER = 9;                        // metres from the middle to a pier: 0.2 and 0.8 of thirty
var LINE = 15.9;                     // where the marks stand that a crew may not cut inside

/* ---------------- bridges ---------------- */

var Bridge = (function () {
  var SNOW = [236, 241, 250];

  function dim(c, k) { return [Math.min(255, c[0] * k), Math.min(255, c[1] * k), Math.min(255, c[2] * k)]; }

  /** Its name over the middle arch, and a striped board on the nose of each pier: this is what you must not hit. */
  function marks(c, s, i, D, y, noName) {
    Site.solids();
    Site.again();
    for (var k = -1; k <= 1; k += 2) {
      for (var q = 0; q < 4; q++) {
        Kit.box(k * PIER, 0.75 + q * 0.42, -D - 1.42, 1.5, 0.42, 0.16, 'white', q & 1 ? [240, 240, 236] : [214, 52, 44], 9);
      }
    }
    if (noName) {
      return;
    }
    Kit.box(0, y, -D - 0.24, 10.4, 1.34, 0.12, 'white', [240, 184, 44], 20);
    Site.signs();
    Site.again();
    Kit.face([-5.05, y + 0.09, -D - 0.32], [5.05, y + 0.09, -D - 0.32], [5.05, y + 1.25, -D - 0.32], [-5.05, y + 1.25, -D - 0.32], 'b' + i, [255, 255, 255], 1, 1, null, [0, 0, -1]);
  }

  function frame(c, s) {
    c.on(s, 0, tmp3);
    Site.pinAt(tmp3[0], 0, tmp3[1], tmp3[2]);                 // x across the water, z on up the course
  }

  /** People along the parapet, looking down at the crews. */
  function crowd(L, y, D, n, seed) {
    for (var i = 0; i < n; i++) {
      var u = hash2(seed, i * 3 + 1) * 2 - 1;
      var p = Kit.world(u * L, y(u * L) - 0.55, -D + 0.45);
      Site.person(p[0], p[1], p[2], Math.floor(hash2(i, seed) * 10), 1);
    }
  }

  function lantern(x, y, z, h) {
    Kit.beam([x, y, z], [x, y + h, z], 0.13, 'white', [58, 62, 68]);
    Kit.box(x, y + h, z, 0.42, 0.55, 0.42, 'white', [255, 214, 140, 24], 9);
    Kit.box(x, y + h + 0.55, z, 0.56, 0.12, 0.56, 'white', [58, 62, 68], 9);
  }

  /**
   * Masonry: a broad arch in the middle, a smaller one each side. o: H the crown over the water, col, hump, D half its depth, high
   * the wall over the crown, round (1 a half circle, less a flat arch), lamps, folk.
   */
  function stone(c, s, i, o) {
    var el = c.edge(-1, s);
    var er = c.edge(1, s);
    frame(c, s);
    Site.solids();
    Site.again();
    var D = o.D || 2.6;
    var col = o.col;
    var W = 1.35;
    var top = function (x) { return o.H + (o.high || 1.3) - (o.hump || 0) * x * x; };
    var bays = [[0, PIER - W, o.H], [(PIER + W + er - 0.4) / 2, (er - 0.4 - PIER - W) / 2, o.H * (o.side || 0.80)], [-(PIER + W + el - 0.4) / 2, (el - 0.4 - PIER - W) / 2, o.H * (o.side || 0.80)]];
    var foot = o.foot === undefined ? 0.7 : o.foot;
    var pow = o.round ? 0.5 : 0.62;
    var bow = o.round ? 2 : 2.3;
    var xs = [];
    bays.forEach(function (b, j) {
      var N = j ? 7 : 10;
      for (var q = 0; q < N; q++) {
        var x0 = -Math.cos(q / N * Math.PI);
        var x1 = -Math.cos((q + 1) / N * Math.PI);
        xs.push([b[0] + b[1] * x0, b[0] + b[1] * x1, foot + (b[2] - foot) * Math.pow(Math.max(0, 1 - Math.pow(Math.abs(x0), bow)), pow), foot + (b[2] - foot) * Math.pow(Math.max(0, 1 - Math.pow(Math.abs(x1), bow)), pow), true]);
      }
    });
    [[-el - 11, -el + 0.4], [-PIER - W, -PIER + W], [PIER - W, PIER + W], [er - 0.4, er + 11]].forEach(function (b) { xs.push([b[0], b[1], -1.6, -1.6, false]); });
    for (var q = 0; q < xs.length; q++) {
      var x = xs[q];
      var a = x[0];
      var b = x[1];
      var t0 = top(a);
      var t1 = top(b);
      var cl = dim(col, 0.90 + 0.18 * hash2(q, 5 + i));
      var nu = clamp(Math.round((b - a) / 3), 1, 4);
      for (var k = -1; k <= 1; k += 2) {
        var n = [0, 0, k];
        var z = k * D;
        Kit.face([a, x[2], z], [b, x[3], z], [b, t1, z], [a, t0, z], 'stone', cl, nu, clamp(Math.round((t0 - x[2]) / 2.6), 1, 5), null, n);
        if (x[4]) {
          // A ring of paler stones along the arch.
          Kit.face([a, x[2], z * 1.035], [b, x[3], z * 1.035], [b, Math.min(x[3] + 0.5, t1), z * 1.035], [a, Math.min(x[2] + 0.5, t0), z * 1.035], 'stone', dim(col, 1.22), 1, 1, null, n);
        }
        Kit.face([a, t0 - 0.05, z * 1.06], [b, t1 - 0.05, z * 1.06], [b, t1 + 0.95, z * 1.06], [a, t0 + 0.95, z * 1.06], 'stone', dim(cl, 1.08), nu, 1, null, n);
        var lid = SE.snow ? SNOW : dim(col, 1.16);
        Kit.face([a, t0 + 0.96, z * 0.90], [b, t1 + 0.96, z * 0.90], [b, t1 + 0.96, z * 1.12], [a, t0 + 0.96, z * 1.12], SE.snow ? 'white' : 'concrete', lid, 1, 1, null, [0, 1, 0]);
        Kit.face([a, t0 + 0.80, z * 1.12], [b, t1 + 0.80, z * 1.12], [b, t1 + 0.97, z * 1.12], [a, t0 + 0.97, z * 1.12], SE.snow ? 'white' : 'concrete', dim(lid, 0.94), 1, 1, null, n);
      }
      if (x[4]) {
        Kit.face([a, x[2], -D], [b, x[3], -D], [b, x[3], D], [a, x[2], D], 'stone', dim(col, 0.60), 1, 2, null, [0, -1, 0]);
      }
    }
    Kit.face([-el - 11, top(el + 11), -D], [0, top(0), -D], [0, top(0), D], [-el - 11, top(el + 11), D], 'concrete', SE.snow ? SNOW : [150, 142, 128], 3, 1, null, [0, 1, 0]);
    Kit.face([0, top(0), -D], [er + 11, top(er + 11), -D], [er + 11, top(er + 11), D], [0, top(0), D], 'concrete', SE.snow ? SNOW : [150, 142, 128], 3, 1, null, [0, 1, 0]);
    for (k = -1; k <= 1; k += 2) {
      Kit.face([k * (PIER - W), -1.6, -D], [k * (PIER - W), -1.6, D], [k * (PIER - W), foot, D], [k * (PIER - W), foot, -D], 'stone', dim(col, 0.62), 2, 1, null, [-k, 0, 0]);
      Kit.face([k * (PIER + W), -1.6, -D], [k * (PIER + W), -1.6, D], [k * (PIER + W), foot, D], [k * (PIER + W), foot, -D], 'stone', dim(col, 0.62), 2, 1, null, [k, 0, 0]);
      for (q = -1; q <= 1; q += 2) {
        var hh = Math.min(3.4, o.H * 0.62);
        Kit.drum(k * PIER, -1.4, q * D, 1.42, 1.22, hh + 1.4, 8, 'stone', dim(col, 0.94), 1.6);
        Kit.drum(k * PIER, hh, q * D, 1.34, 0.06, 0.95, 8, SE.snow ? 'white' : 'stone', SE.snow ? SNOW : dim(col, 1.1), 2, 1);
        if (o.lamps) {
          lantern(k * PIER, top(PIER) + 0.9, q * D, 1.7);
          lantern(k * 18, top(18) + 0.9, q * D, 1.7);
        }
      }
    }
    if (o.towers) {
      for (k = -1; k <= 1; k += 2) {
        var ex = k < 0 ? -el - 5 : er + 5;
        for (q = -1; q <= 1; q += 2) {
          Kit.drum(ex, -1, q * (D + 1.2), 2.4, 2.2, o.H + 9, 9, 'stone', dim(col, 0.92), 2.2);
          Kit.drum(ex, o.H + 8, q * (D + 1.2), 2.7, 2.7, 1.3, 9, 'stone', dim(col, 1.08), 1.6);
          Kit.drum(ex, o.H + 9.3, q * (D + 1.2), 2.6, 0.1, 3.8, 9, 'slate', SE.snow ? SNOW : [120, 130, 146], 2);
          Kit.face([ex - 0.5, o.H + 4.4, q * (D + 1.2) - 2.36], [ex + 0.5, o.H + 4.4, q * (D + 1.2) - 2.36], [ex + 0.5, o.H + 6.6, q * (D + 1.2) - 2.36], [ex - 0.5, o.H + 6.6, q * (D + 1.2) - 2.36], 'white', [255, 206, 128, 30], 1, 1, null, [0, 0, -1]);
        }
      }
    }
    marks(c, s, i, D, o.H + 0.36);
    Site.mark(Site.B.b, false);
    Site.cloths();
    Site.again();
    crowd(el - 1, function (v) { return top(v); }, D, o.folk || 7, i + 3);
    Site.mark(Site.B.b, true);
  }

  /** Iron: a latticed girder each side on two pairs of round piers. o: H its underside, col, rail: a train stands on it. */
  function iron(c, s, i, o) {
    var el = c.edge(-1, s);
    var er = c.edge(1, s);
    frame(c, s);
    Site.solids();
    Site.again();
    var D = o.D || 2.7;
    var H = o.H;
    var T = H + 2.5;
    var col = o.col;
    var N = 16;
    var x0 = -el - 3;
    var x1 = er + 3;
    Kit.box((x0 + x1) / 2, H - 0.05, 0, x1 - x0, 0.5, D * 2, 'steel', dim(col, 0.62), 6);
    for (var k = -1; k <= 1; k += 2) {
      var z = k * D;
      Kit.beam([x0, H + 0.1, z], [x1, H + 0.1, z], 0.44, 'white', col);
      Kit.beam([x0, T, z], [x1, T, z], 0.36, 'white', dim(col, 1.1));
      for (var q = 0; q < N; q++) {
        var a = lerp(x0, x1, q / N);
        var b = lerp(x0, x1, (q + 1) / N);
        Kit.beam([a, H + 0.2, z], [b, T, z], 0.17, 'white', col);
        Kit.beam([a, T, z], [b, H + 0.2, z], 0.17, 'white', dim(col, 0.88));
        if (q % 2 === 0) {
          Kit.beam([a, H, z], [a, T + 0.1, z], 0.26, 'white', dim(col, 1.05));
        }
      }
      // Under the girder an arched rib over each opening.
      [[-el + 0.6, -PIER - 1], [-PIER + 1, PIER - 1], [PIER + 1, er - 0.6]].forEach(function (g) {
        for (var j = 0; j < 6; j++) {
          var u0 = j / 6 * 2 - 1;
          var u1 = (j + 1) / 6 * 2 - 1;
          Kit.beam([lerp(g[0], g[1], j / 6), H - 1.7 * Math.pow(Math.abs(u0), 2.2), z], [lerp(g[0], g[1], (j + 1) / 6), H - 1.7 * Math.pow(Math.abs(u1), 2.2), z], 0.24, 'white', dim(col, 0.92));
        }
      });
      for (q = -1; q <= 1; q += 2) {
        Kit.drum(q * PIER, -1.5, z, 1.22, 1.22, 3.0, 10, 'stone', o.pier, 1.6);
        Kit.drum(q * PIER, 1.5, z, 0.98, 0.94, H - 2.2, 10, 'concrete', o.pier, 3);
        Kit.drum(q * PIER, H - 0.75, z, 0.98, 1.34, 0.7, 10, 'concrete', dim(o.pier, 1.05), 3, 1);
        if (o.lamps) {
          lantern(q * PIER, T + 0.1, z, 1.6);
        }
      }
    }
    for (k = -1; k <= 1; k += 2) {
      var ex = k < 0 ? -el - 5.4 : er + 5.4;
      Kit.box(ex, -1, 0, 10, H + 1.4, D * 2 + 1.8, 'stone', o.pier, 3, 'concrete', SE.snow ? SNOW : o.pier);
      Kit.box(ex - k * 3.6, H + 0.4, -D, 1.9, 4.2, 1.9, 'stone', dim(o.pier, 1.05), 2);
      Kit.box(ex - k * 3.6, H + 0.4, D, 1.9, 4.2, 1.9, 'stone', dim(o.pier, 1.05), 2);
      Kit.box(ex - k * 3.6, H + 4.6, -D, 2.3, 0.4, 2.3, SE.snow ? 'white' : 'concrete', SE.snow ? SNOW : dim(o.pier, 1.12), 3);
      Kit.box(ex - k * 3.6, H + 4.6, D, 2.3, 0.4, 2.3, SE.snow ? 'white' : 'concrete', SE.snow ? SNOW : dim(o.pier, 1.12), 3);
    }
    if (o.rail) {
      for (q = 0; q < 4; q++) {
        var cx = -16.5 + q * 11;
        Kit.box(cx, H + 0.9, 0, 10.4, 2.9, 2.7, 'metal', q ? [122, 40, 48] : [44, 62, 88], 12, 'white', SE.snow ? SNOW : [70, 70, 76]);
        for (var w = 0; w < 6; w++) {
          Kit.face([cx - 4.5 + w * 1.6, H + 2.2, -1.38], [cx - 3.4 + w * 1.6, H + 2.2, -1.38], [cx - 3.4 + w * 1.6, H + 3.2, -1.38], [cx - 4.5 + w * 1.6, H + 3.2, -1.38], 'white', [255, 212, 140, 20], 1, 1, null, [0, 0, -1]);
        }
      }
    }
    marks(c, s, i, D, T - 1.9);
    if (!o.rail) {
      Site.mark(Site.B.b, false);
      Site.cloths();
      Site.again();
      crowd(el - 2, function () { return H + 1.15; }, D - 0.3, o.folk || 6, i + 5);
      Site.mark(Site.B.b, true);
    }
  }

  function put(c, i) {
    var b = c.bridges[i];
    var o = c.site.bridges[i % c.site.bridges.length];
    (o.iron ? iron : stone)(c, b.s, i, o);
  }
  /** How high the road to a bridge lifts the bank at s, t metres back. */
  function ramp(c, s, t) {
    var y = 0;
    for (var i = 0; i < c.bridges.length; i++) {
      var d = Math.abs(s - c.bridges[i].s);
      if (d < 36 && t > 0.6) {
        var o = c.site.bridges[i % c.site.bridges.length];
        y = Math.max(y, (o.H + (o.iron ? 0.3 : (o.high || 1.3) - (o.hump || 0) * 900) - 0.2) * smoothstep(0.6, 7, t) * (1 - smoothstep(5, 36, d)) * (1 - smoothstep(50, 130, t)));
      }
    }
    return y;
  }

  return { put: put, ramp: ramp, lantern: lantern };
})();

/* ---------------- what the four have in common ---------------- */

var River = (function () {
  /** A mark in the water: an orange cone on a float, or a yellow one that starts and ends a bend. */
  function buoy(c, s, lat, big) {
    c.on(s, lat, tmp3);
    Site.pinAt(tmp3[0], 0, tmp3[1], 0);
    Site.solids();
    Site.again();
    var k = big ? 1.7 : 1;
    var C = big ? [250, 196, 34] : [244, 104, 36];
    Kit.drum(0, -0.12, 0, 0.42 * k, 0.40 * k, 0.26 * k, 7, 'white', [240, 240, 236], 9, 1);
    Kit.drum(0, 0.14 * k, 0, 0.34 * k, 0.05, 0.86 * k, 7, 'white', C, 9, 1);
  }

  /** A board on two posts, w by h, that faces the crews coming up. */
  function sign(sd, s, t, cell, w, h, up, edge) {
    Site.pin(sd, s, t);
    Site.pinAt(spt[0], spt[1], spt[2], spt[3] + Math.PI - sd * 0.30);
    Site.solids();
    Site.again();
    for (var k = -1; k <= 1; k += 2) {
      Kit.beam([k * w * 0.36, -0.6, 0], [k * w * 0.36, up + h, 0], 0.15, 'planks', Build.WOOD);
    }
    Kit.box(0, up - 0.09, 0, w + 0.18, h + 0.18, 0.10, 'white', edge, 9);
    Site.signs();
    Site.again();
    Kit.face([w / 2, up, 0.07], [-w / 2, up, 0.07], [-w / 2, up + h, 0.07], [w / 2, up + h, 0.07], cell, [255, 255, 255], 1, 1, null, [0, 0, 1]);
    Kit.face([-w / 2, up, -0.07], [w / 2, up, -0.07], [w / 2, up + h, -0.07], [-w / 2, up + h, -0.07], cell, [255, 255, 255], 1, 1, null, [0, 0, -1]);
  }

  /** What the race itself puts out: marks on the inside of the bends, boards, the line. */
  function race(c, B, b, s0) {
    var s1 = s0 + BL;
    var i;
    var s;
    Site.mark(b, true);
    for (i = 0; i < c.bends.length; i++) {
      var q = c.bends[i];
      var sd = q[2] ? 1 : -1;
      var a = q[0] * c.R;
      var z = q[1] * c.R;
      if (a - 22 >= s0 && a - 22 < s1) {
        sign(sd, a - 22, 1.3, sd < 0 ? 'keepL' : 'keepR', 7.4, 1.85, 1.5, [250, 196, 34]);
      }
      var n = Math.max(2, Math.round((z - a) / 24));
      for (var k = 0; k <= n; k++) {
        s = lerp(a, z, k / n);
        if (s >= s0 && s < s1) {
          buoy(c, s, sd * LINE, k === 0 || k === n);
        }
      }
    }
    for (var m = 250; m < c.R; m += 250) {
      if (m >= s0 && m < s1 && SIGNS['m' + m]) {
        sign(m % 500 ? -1 : 1, m, 1.2, 'm' + m, 4.2, 1.5, 1.5, [240, 240, 236]);
      }
    }
    for (i = 0; i < c.bridges.length; i++) {
      if (c.bridges[i].s >= s0 && c.bridges[i].s < s1) {
        B.b = b;
        Bridge.put(c, i);
      }
    }
    if (s0 === 0) {
      // (Over the water ahead of you while you wait, not over your head.)
      Build.gantry(c, 30, 6.6, 'start', 15, 1.9, 8);
    }
    if (c.R >= s0 && c.R < s1) {
      Build.gantry(c, c.R, 8.05, 'finish', 25, 2.75);
    }
  }
  /** Ground that is spoken for: the bridges' roads, the boards. */
  function keep(c, B) {
    B.keep.push([-1, c.R - 8, c.R + 8, -3, 7], [1, c.R - 8, c.R + 8, -3, 7], [-1, -7, 7, -3, 7], [1, -7, 7, -3, 7]);
    c.bridges.forEach(function (b) { B.keep.push([-1, b.s - 15, b.s + 15, -4, 60], [1, b.s - 15, b.s + 15, -4, 60]); });
    c.bends.forEach(function (q) { B.keep.push([q[2] ? 1 : -1, q[0] * c.R - 60, q[0] * c.R - 12, -4, 8]); });
  }

  /** A wood along the back, joined from piece to piece. */
  function backdrop(c, B, s0, t, h, set, dimk, name) {
    for (var sd = -1; sd <= 1; sd += 2) {
      var at = c.space(sd, s0) < 60 || c.space(sd, s0 + BL) < 60 ? 0.62 : 1;
      var j = Math.round(s0 / BL);
      var h0 = h * (0.72 + 0.5 * hash2(j, sd * 7));
      var h1 = h * (0.72 + 0.5 * hash2(j + 1, sd * 7));
      c.spot(sd, s0, t * at, spt);
      var x = spt[0];
      var y = spt[1] - 1.5;
      var z = spt[2];
      c.spot(sd, s0 + BL, t * at, spt);
      var ph = 0.5 * (Math.abs(j) % 2);
      Site.board(name || 'wood0', x, y, z, spt[0], spt[1] - 1.5, spt[2], h0, h1, pick(set, hash2(j, sd * 11)), dimk, 1200, 0, ph, ph + 0.5, pick(set, hash2(j + 1, sd * 11)));
    }
  }
  /** Reeds and grass at the water's edge, in beds, never in a row. */
  function reeds(c, B, sd, s0, thick) {
    var rng = B.rng;
    for (var i = 0; i < 30; i++) {
      var s = s0 + rng() * BL;
      var g = vnoise(s * 0.05 + 11, sd * 3 + 5);
      if (g < 1 - thick || !Site.clear(sd, s, 0)) {
        continue;
      }
      c.spot(sd, s, -0.7 + 1.5 * rng(), spt);
      Site.card(rng() < 0.7 ? 'reed' + (rng() < 0.5 ? 0 : 1) : 'tuft' + Math.floor(rng() * 3), spt[0], Math.max(-0.1, spt[1] - 0.1), spt[2], 1.3 + 1.1 * rng(), pick(SE.reed, rng()), 0.8 + 0.35 * rng(), 150, 0.10, rng() < 0.5);
    }
  }
  function low(c, B, sd, s0, n, t0, t1) {
    var rng = B.rng;
    for (var i = 0; i < n; i++) {
      var s = s0 + rng() * BL;
      var t = t0 + (t1 - t0) * rng() * rng();
      if (!Site.clear(sd, s, t)) {
        continue;
      }
      var u = rng();
      c.spot(sd, s, t, spt);
      Site.card(u < 0.55 ? 'shrub' + Math.floor(u * 5.4) : u < 0.8 ? 'bramble' : 'fern', spt[0], spt[1] - 0.05, spt[2], 1.0 + 1.5 * rng(), u < 0.8 ? pick(SE.shrub, rng()) : SE.fern, 0.75 + 0.3 * rng(), 260, 0.05, rng() < 0.5);
    }
  }

  /** A barge that somebody lives on, tied up along the bank. */
  function barge(sd, s, len, C) {
    Site.pin(sd, s, -1.75, 0);
    Site.solids();
    Site.again();
    var h = len / 2;
    var K = [30, 32, 38];
    Kit.box(0, -0.4, 0, len, 1.25, 3.1, 'white', K, 30, 'planks', [142, 112, 82]);
    for (var k = -1; k <= 1; k += 2) {
      Kit.face([k * h, -0.4, 1.55], [k * (h + 1.9), 0.1, 0], [k * (h + 1.9), 1.15, 0], [k * h, 0.85, 1.55], 'white', K, 1, 1, null, [k * 0.6, 0, 0.8]);
      Kit.face([k * h, -0.4, -1.55], [k * (h + 1.9), 0.1, 0], [k * (h + 1.9), 1.15, 0], [k * h, 0.85, -1.55], 'white', K, 1, 1, null, [k * 0.6, 0, -0.8]);
      Kit.tri([k * h, 0.85, 1.55], [k * h, 0.85, -1.55], [k * (h + 1.9), 1.15, 0], 'planks', [142, 112, 82], null);
    }
    Kit.box(0, 0.62, 1.56, len, 0.22, 0.06, 'white', C, 30);
    Kit.box(-0.7, 0.85, 0, len - 3.6, 1.35, 2.3, 'boards', C, 3, 'white', SE.snow ? [236, 241, 250] : [214, 206, 188]);
    var n = Math.floor((len - 5) / 2);
    for (k = 0; k < n; k++) {
      var x = -0.7 - (len - 5) / 2 + (k + 0.5) * (len - 5) / n;
      Kit.face([x - 0.42, 1.22, 1.17], [x + 0.42, 1.22, 1.17], [x + 0.42, 1.80, 1.17], [x - 0.42, 1.80, 1.17], 'white', k % 3 ? [250, 214, 150, 90] : [52, 62, 74], 1, 1, null, [0, 0, 1]);
    }
    Kit.beam([h * 0.4, 2.1, -0.4], [h * 0.4, 3.1, -0.4], 0.2, 'white', K);
    Kit.box(-h * 0.5, 2.2, 0.2, 1.3, 0.35, 0.6, 'planks', [150, 74, 52], 1, 'hedge', [120, 160, 80]);
  }

  return { buoy: buoy, sign: sign, race: race, keep: keep, backdrop: backdrop, reeds: reeds, low: low, barge: barge };
})();

/* ---------------- THE TIDEWAY: a cold still morning, the sun coming up through the mist ---------------- */

SITES.tide = {
  seed: 23,
  mood: 'tide',
  fowl: 1,
  geese: 1,
  litter: 1,
  breath: 1,
  wander: 0.05,
  chop: 0.05,
  wet: [-1.05, -1, -0.93, -0.80, -0.58, -0.435, -0.29, -0.145, 0, 0.145, 0.29, 0.435, 0.58, 0.80, 0.93, 1, 1.05],
  cols: [-2.6, -0.4, 0.3, 1.0, 2.6, 3.1, 5.6, 6.2, 12, 26, 50, 90, 150],
  bridges: [{ H: 5.0, hump: 0.0028, col: [206, 190, 160], folk: 8 }, { iron: true, H: 5.6, col: [70, 122, 104], pier: [196, 184, 164], folk: 7 }],

  edge: function (c, sd, s) { return 20.4 + (sd < 0 ? 2.6 * vnoise(s * 0.017 + 9, 3) + 0.9 * vnoise(s * 0.09, 7) : 0.6 * vnoise(s * 0.05, 5)); },
  lie: function (c, sd, s, t, x, z) {
    if (t <= 0) {
      return -0.95 * smooth01(-t / 2.4) - 0.05;
    }
    var y = (sd > 0 ? 1.05 : 0.45) * smooth01(t / (sd > 0 ? 2.4 : 2.0)) + 0.008 * t;
    y += 9 * Math.pow(Math.max(0, t - 36) / 110, 1.6) + (vnoise(x * 0.045, z * 0.045) - 0.4) * 1.3 * smoothstep(7, 30, t);
    return Math.max(y, Bridge.ramp(c, s, t));
  },
  paint: function (c, M, x, y, z, nx, ny, nz, sd, s, t, sh) {
    var path = sd > 0 && t > 2.9 && t < 5.9 ? 1 : 0;
    // (The roads up to the bridges are turfed, steep or not.)
    turf(M, x, y, z, nx, t > 2.6 ? Math.max(ny, 0.8) : ny, nz, t, sh, sd < 0 ? smoothstep(7, 18, t) * 0.85 : smoothstep(24, 50, t) * 0.7, path, t < 2.6 ? 0.55 : 0);
  },
  keep: function (c, B) {
    River.keep(c, B);
    B.keep.push([1, -90, 34, 3, 26], [1, -10000, 10000, 2.6, 6.2]);
  },
  dress: function* (c, B, b, s0) {
    var rng = B.rng;
    var s;
    var n;
    var u;
    River.race(c, B, b, s0);
    yield;
    Site.mark(b, true);
    // Left: willows and alders leaning over their reeds. Right: the towpath, old trees apart along it, a line of poplars here and there.
    for (s = s0 + rng() * 9; s < s0 + BL; ) {
      var gap = vnoise(s * 0.013 + 3, 2);
      if (gap > 0.30) {
        u = rng();
        Site.tree(-1, s, 1.2 + 8 * rng() * rng(), u < 0.42 ? 'willow' : u < 0.72 ? 'alder' : u < 0.9 ? 'birch' : 'oak', rng() < 0.2 ? 1.25 : 0.95, 800);
      }
      s += lerp(24, 9, gap) * (0.5 + rng());
    }
    for (n = 0; n < 5; n++) {
      Site.tree(-1, s0 + rng() * BL, 13 + 26 * rng(), rng() < 0.7 ? 'oak' : 'birch', 1.1, 800);
    }
    for (n = 0; n < 2; n++) {
      if (rng() < 0.8) {
        Site.tree(1, s0 + (n + rng()) * BL / 2, 7.4 + 5 * rng(), rng() < 0.55 ? 'willow' : 'oak', 1.1, 800);
      }
    }
    if (hash2(Math.round(s0 / 50), 8) < 0.34) {
      for (n = 0; n < 6; n++) {
        if (rng() < 0.84) {
          Site.tree(1, s0 + 3 + n * 7.6 + 4 * rng(), 21 + 4 * rng(), 'pop', 0.8 + 0.4 * rng(), 800);
        }
      }
    }
    for (n = 0; n < 4; n++) {
      Site.tree(1, s0 + rng() * BL, 26 + 40 * rng(), rng() < 0.7 ? 'oak' : 'fir', 1.1, 800);
    }
    River.backdrop(c, B, s0, 96, 15, SE.oak, 0.74);
    if (s0 === -50 || s0 === -100) {
      Build.boathouse(1, s0 + 30, s0 === -50 ? [150, 60, 50] : [92, 118, 104]);
    }
    if (hash2(Math.round(s0 / 50), 21) < 0.22 && s0 > 40) {
      River.barge(-1, s0 + 14, 17, [46, 92, 110]);
      if (rng() < 0.6) {
        River.barge(-1, s0 + 36, 14, [140, 48, 48]);
      }
    }
    yield;
    Site.mark(b, false);
    River.reeds(c, B, -1, s0, 0.62);
    River.reeds(c, B, 1, s0, 0.30);
    River.low(c, B, -1, s0, 9, 1.5, 14);
    River.low(c, B, 1, s0, 5, 7, 20);
    var f0 = s0 - c.R;
    Build.crowd(1, s0, s0 + BL, Math.round(3 + 34 * smoothstep(-190, -60, f0) * smoothstep(90, 30, f0) + 12 * smoothstep(-90, -30, s0) * smoothstep(60, 10, s0)), 6.3, 2, rng);
  }
};

/* ---------------- CITY REACH: a winter dusk, snow on the quays, lamps and windows lit ---------------- */

var Town = (function () {
  var BRICK = [[168, 106, 84], [186, 128, 96], [152, 96, 82], [204, 176, 146], [176, 150, 130], [140, 104, 96]];
  /** A house front w metres wide and `f` storeys over a shop or an arcade, its lamps lit here and there. x along the bank, z to the water. */
  function house(sd, s, t, w, f, seed, y0) {
    Site.pin(sd, s, t, y0);
    Site.solids();
    Site.again();
    var C = BRICK[seed % BRICK.length];
    var h0 = 4.2;
    var d = 11;
    var nu = Math.max(1, Math.round(w / 12));
    var nv = Math.max(1, Math.round(f / 4));
    var h = h0 + f * 3.1;
    var m = [0, h / 2, -d / 2];
    var x = w / 2;
    Kit.face([-x, -1, 0], [x, -1, 0], [x, h0, 0], [-x, h0, 0], seed % 3 ? 'arches' : 'shop', seed % 3 ? C : [214, 206, 192], nu, 1, null, [0, 0, 1]);
    Kit.face([-x, h0, 0], [x, h0, 0], [x, h, 0], [-x, h, 0], 'block', C, nu, nv, null, [0, 0, 1]);
    for (var k = -1; k <= 1; k += 2) {
      Kit.face([k * x, -1, 0], [k * x, -1, -d], [k * x, h, -d], [k * x, h, 0], 'block', [C[0] * 0.92, C[1] * 0.92, C[2] * 0.92], 1, nv, m);
    }
    Kit.box(0, h, 0.12, w + 0.3, 0.45, 0.5, 'white', SE.snow ? [234, 240, 250] : C, 40);
    if (seed % 4 === 1) {
      // A gable end to the river, or a row of dormers.
      Kit.face([-x, h, -0.02], [x, h, -0.02], [x * 0.34, h + 4.4, -0.02], [-x * 0.34, h + 4.4, -0.02], 'stone', C, 2, 1, null, [0, 0, 1]);
    }
    Kit.roof(0, h, -d / 2, w, d, 4.2, 'slate', [120, 130, 150], 'stone', C);
    Kit.box(x * 0.6, h + 2, -d * 0.4, 1.5, 4.6, 1.1, 'stone', [168, 120, 100], 2);
    var bw = w / nu;
    var bh = (h - h0) / nv;
    for (var i = 0; i < nu * 5; i++) {
      for (var j = 0; j < nv * 4; j++) {
        if (hash2(seed * 31 + i * 7, j * 13 + seed) < 0.36) {
          var px = -x + (Math.floor(i / 5) + 0.12 + (i % 5) * 0.19) * bw;
          var py = h - (Math.floor(j / 4) + 0.13 + (j % 4) * 0.222) * bh;
          Kit.face([px - bw * 0.055, py - bh * 0.075, 0.05], [px + bw * 0.055, py - bh * 0.075, 0.05], [px + bw * 0.055, py + bh * 0.075, 0.05], [px - bw * 0.055, py + bh * 0.075, 0.05], 'white', hash2(i, j) < 0.12 ? [188, 206, 236, 60] : [255, 150 + 44 * hash2(j, i + seed), 74 + 30 * hash2(i, j + 5), 20 + 90 * hash2(i * 3, j + seed)], 1, 1, null, [0, 0, 1]);
        }
      }
    }
    for (i = 0; i < nu * 3 && seed % 3 === 0; i++) {
      px = -x + (i + 0.55) * w / (nu * 3);
      Kit.face([px - w / nu * 0.13, 0.35, 0.05], [px + w / nu * 0.13, 0.35, 0.05], [px + w / nu * 0.13, 1.9, 0.05], [px - w / nu * 0.13, 1.9, 0.05], 'white', [255, 184, 104, 40], 1, 1, null, [0, 0, 1]);
    }
    return h;
  }
  /** Square, with a lit clock on each face and a spire. */
  function clockTower(sd, s, t, y0, H) {
    Site.pin(sd, s, t, y0);
    Site.solids();
    Site.again();
    var C = [206, 190, 164];
    Kit.box(0, -1, 0, 6.4, H + 1, 6.4, 'stone', C, 4);
    Kit.box(0, H, 0, 7.4, 0.8, 7.4, 'concrete', [222, 208, 184], 4);
    Kit.box(0, H + 0.8, 0, 6.6, 6.4, 6.6, 'stone', C, 4);
    for (var k = 0; k < 3; k++) {
      var n = [[0, 0, 1], [1, 0, 0], [-1, 0, 0]][k];
      for (var i = 0; i < 10; i++) {
        var a0 = i / 10 * 6.2832;
        var a1 = (i + 1) / 10 * 6.2832;
        var p = function (a, r) { return n[2] ? [Math.sin(a) * r, H + 4 + Math.cos(a) * r, 3.36] : [n[0] * 3.36, H + 4 + Math.cos(a) * r, Math.sin(a) * r]; };
        Kit.face(p(a0, 0), p(a0, 2.3), p(a1, 2.3), p(a1, 0), 'white', [255, 238, 196, 12], 1, 1, null, n);
      }
      var q = function (x, y, z) { return n[2] ? [x, H + 4 + y, 3.42 + z] : [n[0] * (3.42 + z), H + 4 + y, x]; };
      Kit.beam(q(0, 0, 0), q(1.1, 0.9, 0), 0.22, 'white', [40, 40, 46]);
      Kit.beam(q(0, 0, 0), q(-0.3, 1.9, 0), 0.18, 'white', [40, 40, 46]);
    }
    Kit.box(0, H + 7.2, 0, 7.4, 0.6, 7.4, 'white', SE.snow ? [234, 240, 250] : C, 9);
    Kit.drum(0, H + 7.8, 0, 4.4, 0.15, 10, 4, 'slate', SE.snow ? [206, 216, 232] : [110, 124, 140], 3);
  }
  function stack(sd, s, t, H) {
    Site.pin(sd, s, t);
    Site.solids();
    Site.again();
    Kit.drum(0, -1, 0, 2.3, 1.45, H, 10, 'stone', [160, 98, 80], 3);
    Kit.drum(0, H - 1, 0, 1.5, 1.8, 1.4, 10, 'stone', [120, 74, 64], 3, 1);
  }
  return { house: house, clockTower: clockTower, stack: stack };
})();

SITES.city = {
  seed: 41,
  mood: 'city',
  flurry: 1,
  wander: 0,
  chop: 0.12,
  wet: [-1.02, -1, -0.93, -0.80, -0.58, -0.435, -0.29, -0.145, 0, 0.145, 0.29, 0.435, 0.58, 0.80, 0.93, 1, 1.02],
  far: 530,
  glass: 0.5,
  cols: [-1.2, 0.4, 0.8, 2.0, 4, 9, 13, 24, 46, 84, 150],
  bridges: [{ H: 6.0, hump: 0.0016, high: 1.5, col: [212, 200, 178], lamps: true, folk: 9 }, { iron: true, H: 6.4, col: [150, 58, 48], pier: [150, 142, 138], lamps: true, folk: 7 },
    { H: 7.6, round: 1, high: 2.0, side: 0.72, col: [150, 104, 92], towers: true, folk: 5 }, { iron: true, H: 6.8, col: [66, 84, 112], pier: [158, 116, 100], rail: true }],

  edge: function () { return 20.5; },
  lie: function (c, sd, s, t, x, z) {
    // (The ground comes up behind the wall, not in front of it.)
    return t < 0.5 ? -1.2 : Math.max(2.9 + 0.004 * t, Math.min(Bridge.ramp(c, s, t), 9));
  },
  paint: function (c, M, x, y, z, nx, ny, nz, sd, s, t, sh) {
    turf(M, x, y, z, nx, Math.max(ny, 0.8), nz, 3, sh, 0, 0, t > 4 && t < 12 ? 0.8 : 0.25);
  },
  keep: River.keep,
  dress: function* (c, B, b, s0) {
    var rng = B.rng;
    var s;
    var n;
    River.race(c, B, b, s0);
    yield;
    Site.mark(b, true);
    for (var sd = -1; sd <= 1; sd += 2) {
      // The quay wall, its coping white with snow, green where the tide reaches. (The kit's z runs against the world's.)
      for (n = 0; n < 5; n++) {
        c.spot(sd, s0 + n * 10, 0, spt);
        var x = spt[0];
        var z = -spt[2];
        var h = spt[3];
        c.spot(sd, s0 + n * 10 + 10, 0, spt);
        var x1 = spt[0];
        var z1 = -spt[2];
        Site.pinAt(0, 0, 0, 0);
        Site.solids();
        Site.again();
        var ox = -Math.cos(h) * sd;
        var oz = Math.sin(h) * sd;
        var o = [ox, 0, oz];
        var k = 0.90 + 0.16 * hash2(Math.round(s0 / 10) + n, sd + 3);
        Kit.face([x, -1.2, z], [x1, -1.2, z1], [x1, 0.55, z1], [x, 0.55, z], 'stone', [96 * k, 106 * k, 88 * k], 4, 1, null, o);
        Kit.face([x, 0.55, z], [x1, 0.55, z1], [x1, 2.95, z1], [x, 2.95, z], 'stone', [176 * k, 166 * k, 154 * k], 4, 1, null, o);
        var a = 0.16;
        var i0 = -0.8;
        Kit.face([x + ox * a, 2.90, z + oz * a], [x1 + ox * a, 2.90, z1 + oz * a], [x1 + ox * a, 3.24, z1 + oz * a], [x + ox * a, 3.24, z + oz * a], 'white', [224, 232, 246], 1, 1, null, o);
        Kit.face([x + ox * a, 3.24, z + oz * a], [x1 + ox * a, 3.24, z1 + oz * a], [x1 + ox * i0, 3.24, z1 + oz * i0], [x + ox * i0, 3.24, z + oz * i0], 'white', [240, 245, 254], 1, 1, null, [0, 1, 0]);
        if (n === 2) {
          // A ladder down to the water, and a ring to tie up to.
          Kit.face([x + ox * 0.06, -0.4, z + oz * 0.06], [lerp(x, x1, 0.06) + ox * 0.06, -0.4, lerp(z, z1, 0.06) + oz * 0.06], [lerp(x, x1, 0.06) + ox * 0.06, 3.0, lerp(z, z1, 0.06) + oz * 0.06], [x + ox * 0.06, 3.0, z + oz * 0.06], 'planks', [92, 84, 80], 1, 2, null, o);
        }
      }
      // Lamps along the quay.
      for (n = 0; n < 2; n++) {
        s = s0 + 12.5 + n * 25;
        if (Site.clear(sd, s, 3)) {
          Site.pin(sd, s, 1.5, 2.9);
          Site.solids();
          Site.again();
          Bridge.lantern(0, 0, 0, 3.6);
        }
      }
      yield;
      // Houses shoulder to shoulder, a street now and then, a second row looking over them.
      for (s = s0 + 1; s < s0 + BL - 6; ) {
        var seed = Math.floor(rng() * 997);
        var w = pick([11.5, 13, 23, 24.5, 12], rng());
        w = Math.min(w, s0 + BL - s);
        if (Site.clear(sd, s + w / 2, 14) && Site.clear(sd, s + 1, 14) && Site.clear(sd, s + w - 1, 14)) {
          Town.house(sd, s + w / 2, 13.5 + 0.8 * rng(), w - 0.2, pick([4, 4, 5, 6, 4], rng()), seed, 2.9);
        }
        s += w + (rng() < 0.16 ? 7 : 0);
      }
      yield;
      for (n = 0; n < 2; n++) {
        s = s0 + (n + rng()) * BL / 2;
        Site.pin(sd, s, 44 + 20 * rng());
        Site.solids();
        Site.again();
        var q = Math.floor(rng() * 6);
        var H = 17 + 15 * rng();
        var wide = 12 + 9 * rng();
        Kit.face([-wide, -2, 0], [wide, -2, 0], [wide, H, 0], [-wide, H, 0], 'block', [[120, 104, 112], [136, 112, 108], [112, 108, 124]][q % 3], 2, 2, null, [0, 0, 1]);
        Kit.box(0, H, -5, wide * 2, 0.9, 10, 'white', [214, 224, 242], 60);
        for (var i = 0; i < 9; i++) {
          var px = -wide + (Math.floor(rng() * 10) + 0.5 + 0.1) / 10 * wide * 2;
          var py = H - (0.13 + 0.222 * Math.floor(rng() * 4)) * (H + 2) / 2;
          Kit.face([px - 0.7, py - 0.8, 0.06], [px + 0.7, py - 0.8, 0.06], [px + 0.7, py + 0.8, 0.06], [px - 0.7, py + 0.8, 0.06], 'white', [255, 204, 124, 18], 1, 1, null, [0, 0, 1]);
        }
      }
      yield;
    }
    var at = function (f) { return f * c.R >= s0 && f * c.R < s0 + BL; };
    if (at(0.40)) {
      Town.stack(-1, 0.40 * c.R, 34, 38);
      Town.stack(-1, 0.40 * c.R + 11, 36, 34);
    }
    if (at(0.97)) {
      Town.clockTower(-1, 0.97 * c.R, 7, 2.9, 15);
    }
    if (at(0.06)) {
      Town.clockTower(1, 0.06 * c.R, 8, 2.9, 12);
    }
    for (sd = -1; sd <= 1; sd += 2) {
      for (n = 0; n < 2; n++) {
        s = s0 + (n + 0.25) * 25;
        if (rng() < 0.62) {
          Site.tree(sd, s, 4.6, rng() < 0.6 ? 'oak' : 'birch', 0.62, 700);
        }
      }
    }
    Site.mark(b, false);
    var f0 = s0 - c.R;
    for (sd = -1; sd <= 1; sd += 2) {
      Build.crowd(sd, s0, s0 + BL, Math.round(5 + 22 * smoothstep(-190, -60, f0) * smoothstep(90, 30, f0)), 0.9, 2, rng);
    }
  }
};

/* ---------------- MILL CUT: narrow, deep in an autumn wood ---------------- */

var Mill = (function () {
  /** The mill: stone below, white boards above, a hoist, and its wheel standing in the river. */
  function mill(sd, s) {
    Site.pin(sd, s, 7.5, 0.9);
    Site.solids();
    Site.again();
    var S = [190, 172, 142];
    var W = [232, 226, 210];
    Kit.box(0, -2, 0, 17, 6.4, 11, 'stone', S, 3);
    Kit.box(0, 4.4, 0, 16.4, 5.8, 10.6, 'boards', W, 3);
    Kit.roof(0, 10.2, 0, 16.4, 10.6, 5.2, 'shake', [138, 100, 74], 'boards', W);
    for (var i = -2; i <= 2; i++) {
      for (var j = 0; j < 3; j++) {
        if (i || j) {
          var y = 1.0 + j * 3.3;
          var zf = j ? 5.34 : 5.54;
          Kit.face([i * 3.2 - 0.62, y, zf], [i * 3.2 + 0.62, y, zf], [i * 3.2 + 0.62, y + 1.4, zf], [i * 3.2 - 0.62, y + 1.4, zf], 'white', hash2(i + 5, j) < 0.55 ? [255, 212, 138, 40] : [54, 58, 62], 1, 1, null, [0, 0, 1]);
        }
      }
    }
    Kit.box(-5.4, 11.2, 4.6, 2.6, 2.6, 3.4, 'boards', W, 3);
    Kit.beam([-5.4, 13.4, 5.6], [-5.4, 13.4, 8.2], 0.26, 'planks', Build.DARKW);
    Kit.beam([-5.4, 13.3, 8], [-5.4, 8.0, 8], 0.06, 'white', [70, 60, 50]);
    Kit.box(-5.4, 7.2, 8, 0.9, 0.9, 0.9, 'planks', [190, 156, 110], 1);
    wheel(5.0, 2.7, 7.0, 3.3, 1.5);
    Kit.box(9.4, -2, 7.2, 1.2, 5.6, 2.6, 'stone', S, 2);
  }
  function wheel(x, y, z, R, w) {
    var C = [122, 88, 60];
    var N = 12;
    for (var i = 0; i < N; i++) {
      var a = i / N * 6.2832;
      var b = (i + 1) / N * 6.2832;
      for (var k = -1; k <= 1; k += 2) {
        Kit.beam([x + Math.cos(a) * R, y + Math.sin(a) * R, z + k * w / 2], [x + Math.cos(b) * R, y + Math.sin(b) * R, z + k * w / 2], 0.24, 'planks', C);
        if (i % 2 === 0) {
          Kit.beam([x, y, z + k * w / 2], [x + Math.cos(a) * R, y + Math.sin(a) * R, z + k * w / 2], 0.16, 'planks', C);
        }
      }
      Kit.face([x + Math.cos(a) * R * 0.80, y + Math.sin(a) * R * 0.80, z - w / 2], [x + Math.cos(a) * R * 0.80, y + Math.sin(a) * R * 0.80, z + w / 2], [x + Math.cos(a) * R * 1.10, y + Math.sin(a) * R * 1.10, z + w / 2], [x + Math.cos(a) * R * 1.10, y + Math.sin(a) * R * 1.10, z - w / 2], 'planks', [150, 112, 78], 1, 1, null, [-Math.sin(a), Math.cos(a), 0]);
    }
    Kit.beam([x, y, z - 2.6], [x, y, z + w / 2 + 0.3], 0.4, 'planks', C);
  }
  function cottage(sd, s, t, seed) {
    Site.pin(sd, s, t);
    Site.solids();
    Site.again();
    Kit.house(9 + (seed % 3), 6.4, 3.1, { wall: pick([[236, 226, 206], [226, 204, 176], [214, 216, 208]], hash2(seed, 2)), front: 'wallA', bays: 1, roof: seed % 2 ? 'tile' : 'shake', tint: seed % 2 ? [164, 86, 62] : [128, 98, 76], steep: 0.56 });
  }
  return { mill: mill, cottage: cottage };
})();

SITES.mill = {
  seed: 67,
  mood: 'mill',
  fowl: 1,
  litter: 1,
  breath: 0.6,
  wander: 0.10,
  chop: 0.02,
  wet: [-1.05, -1, -0.93, -0.80, -0.58, -0.435, -0.29, -0.145, 0, 0.145, 0.29, 0.435, 0.58, 0.80, 0.93, 1, 1.05],
  cols: [-2.6, -0.4, 0.3, 1.0, 2.4, 5, 9, 15, 26, 46, 84, 150],
  bridges: [{ H: 3.7, hump: 0.0022, high: 1.0, side: 0.74, foot: 0.35, col: [176, 166, 146], folk: 6 }],

  edge: function (c, sd, s) { return 18.7 + 1.9 * vnoise(s * 0.023 + 5 * sd + 9, 3) + 0.8 * vnoise(s * 0.11, 7 + sd); },
  lie: function (c, sd, s, t, x, z) {
    if (t <= 0) {
      return -0.95 * smooth01(-t / 2.4) - 0.05;
    }
    // The banks climb at once, more on the outside of a bend.
    var y = 0.55 * smooth01(t / 1.3) + 17 * smoothstep(3, 64, t) * (0.55 + 0.8 * vnoise(s * 0.008 + 3 * sd, 4)) + (vnoise(x * 0.07, z * 0.07) - 0.4) * 1.8 * smoothstep(3, 16, t);
    return Math.max(y, Bridge.ramp(c, s, t));
  },
  paint: function (c, M, x, y, z, nx, ny, nz, sd, s, t, sh) {
    turf(M, x, y, z, nx, ny, nz, t, sh, smoothstep(1.5, 8, t), 0, t < 1.4 ? 0.6 : 0.1);
  },
  keep: function (c, B) {
    River.keep(c, B);
    var m = 0.55 * c.R;
    B.keep.push([1, m - 16, m + 16, -5, 26]);
  },
  dress: function* (c, B, b, s0) {
    var rng = B.rng;
    var s;
    var n;
    var u;
    River.race(c, B, b, s0);
    if (0.55 * c.R >= s0 && 0.55 * c.R < s0 + BL) {
      Mill.mill(1, 0.55 * c.R);
    }
    yield;
    Site.mark(b, true);
    for (var sd = -1; sd <= 1; sd += 2) {
      // Over the water on both sides, then rank on rank up the slope.
      for (s = s0 + rng() * 6; s < s0 + BL; s += 4 + 11 * rng()) {
        u = rng();
        Site.tree(sd, s, 0.8 + 3.4 * rng(), u < 0.40 ? 'alder' : u < 0.62 ? 'birch' : u < 0.80 ? 'willow' : 'oak', 0.85 + 0.35 * rng(), 700);
      }
      for (n = 0; n < 8; n++) {
        u = rng();
        Site.tree(sd, s0 + rng() * BL, 7 + 22 * rng(), u < 0.6 ? 'oak' : u < 0.84 ? 'birch' : 'fir', 1.0 + 0.3 * rng(), 700);
      }
      if (hash2(Math.round(s0 / 50), sd * 5 + 40) < 0.14) {
        Mill.cottage(sd, s0 + 25, 12, Math.round(s0 / 50) + 40);
      }
    }
    River.backdrop(c, B, s0, 52, 17, SE.oak, 0.80);
    yield;
    Site.mark(b, false);
    for (sd = -1; sd <= 1; sd += 2) {
      River.reeds(c, B, sd, s0, 0.42);
      River.low(c, B, sd, s0, 11, 0.6, 9);
      if (rng() < 0.35) {
        s = s0 + rng() * BL;
        c.spot(sd, s, -0.5, spt);
        if (Site.clear(sd, s, 0)) {
          Site.card('log', spt[0], -0.15, spt[2], 1.5, WHITE, 0.9, 260, 0, rng() < 0.5);
        }
      }
    }
    var f0 = s0 - c.R;
    Build.crowd(1, s0, s0 + BL, Math.round(1 + 20 * smoothstep(-150, -50, f0) * smoothstep(70, 20, f0)), 1.6, 2, rng);
    Build.crowd(-1, s0, s0 + BL, Math.round(16 * smoothstep(-150, -50, f0) * smoothstep(70, 20, f0)), 1.6, 2, rng);
  }
};

/* ---------------- LOCH ERNE: wide cold water under big hills ---------------- */

SITES.loch = {
  seed: 83,
  mood: 'loch',
  fowl: 1,
  geese: 1,
  wander: 0,
  chop: 0.34,
  wet: [-1.02, -1, -0.93, -0.78, -0.56, -0.38, -0.22, -0.10, 0, 0.10, 0.22, 0.38, 0.56, 0.78, 0.93, 1, 1.02],
  cols: [-3, -0.4, 0.3, 1.0, 3, 6, 11, 19, 32, 52, 88, 150],
  bridges: [],

  /** Open water, but the bends go round headlands, and it narrows where the race begins and ends. */
  edge: function (c, sd, s) {
    var w = 62 + 46 * vnoise(s * 0.0052 + sd * 7 + 9, 2);
    var q = s / c.R;
    for (var i = 0; i < c.bends.length; i++) {
      var B = c.bends[i];
      if ((B[2] ? 1 : -1) === sd) {
        var m = (B[0] + B[1]) / 2;
        var h = (B[1] - B[0]) / 2;
        w = lerp(20.5, w, smoothstep(0.55, 1.25, Math.abs(q - m) / h));
      }
    }
    w = lerp(22, w, smoothstep(6, 95, Math.abs(s)));
    w = lerp(22, w, smoothstep(6, 95, Math.abs(s - c.R)));
    return w + 1.4 * vnoise(s * 0.08, 7 + sd);
  },
  lie: function (c, sd, s, t, x, z) {
    if (t <= 0) {
      return -1.1 * smooth01(-t / 3) - 0.05;
    }
    return 0.5 * smooth01(t / 1.6) + 15 * smoothstep(2, 120, t) * (0.4 + 1.0 * vnoise(x * 0.012 + 40, z * 0.012 + 40)) + (vnoise(x * 0.06, z * 0.06) - 0.4) * 2.6 * smoothstep(2, 18, t);
  },
  paint: function (c, M, x, y, z, nx, ny, nz, sd, s, t, sh) {
    // Bent grass, and heather in patches.
    var h = smoothstep(0.44, 0.60, vnoise(x * 0.025 + 9, z * 0.025)) * smoothstep(3, 9, t);
    var g = vnoise(x * 0.05, z * 0.05 + 7);
    M.ground(x, y, z, nx, ny, nz, clamp(1 - (y - 0.02) * 3, 0, 1), lerp(lerp(0.40, 0.50, g), 0.36, h), lerp(lerp(0.37, 0.41, g), 0.22, h), lerp(lerp(0.15, 0.19, g), 0.25, h), sh, t < 1.2 ? 0.7 : 0, smoothstep(0.86, 0.60, ny), 0.05, t < 1.2 ? 0.5 : 0.1);
  },
  keep: function (c, B) {
    River.keep(c, B);
    var m = c.bends.length ? (c.bends[c.bends.length - 1][0] + c.bends[c.bends.length - 1][1]) / 2 * c.R : -1e4;
    B.keep.push([c.bends.length && c.bends[c.bends.length - 1][2] ? 1 : -1, m - 24, m + 24, -4, 36]);
  },
  dress: function* (c, B, b, s0) {
    var rng = B.rng;
    var s;
    var n;
    var u;
    River.race(c, B, b, s0);
    var L = c.bends[c.bends.length - 1];
    var m = L ? (L[0] + L[1]) / 2 * c.R : -1e4;
    if (m >= s0 && m < s0 + BL) {
      keepRuin(L[2] ? 1 : -1, m, 13);
    }
    yield;
    Site.mark(b, true);
    for (var sd = -1; sd <= 1; sd += 2) {
      // Pines in clumps, tall and short together, with bare moor between them, birches at the water.
      var g = vnoise(s0 * 0.011 + sd * 5 + 20, 3);
      for (var q = 0; q < 3; q++) {
        var cs = s0 + rng() * BL;
        var ct = 5 + 46 * rng() * rng();
        var many = rng() < smoothstep(0.22, 0.66, g) ? 3 + Math.floor(5 * rng()) : 0;
        var kind = rng() < 0.70 ? 'pine' : 'fir';
        for (n = 0; n < many; n++) {
          Site.tree(sd, cs + 15 * (rng() - 0.5), Math.max(1.5, ct + 13 * (rng() - 0.5)), rng() < 0.85 ? kind : 'fir', 0.55 + 0.75 * rng(), 900);
        }
      }
      for (n = 0; n < 3; n++) {
        u = rng();
        Site.tree(sd, s0 + rng() * BL, 2 + 12 * rng(), u < 0.8 ? 'birch' : 'snag', 0.7, 800);
      }
    }
    Site.mark(b, false);
    for (sd = -1; sd <= 1; sd += 2) {
      River.reeds(c, B, sd, s0, 0.22);
      for (n = 0; n < 8; n++) {
        s = s0 + rng() * BL;
        c.spot(sd, s, 1 + 22 * rng(), spt);
        Site.card('heath', spt[0], spt[1] - 0.05, spt[2], 0.7 + 0.7 * rng(), WHITE, 0.9, 260, 0.03, rng() < 0.5);
      }
    }
    var f0 = s0 - c.R;
    Build.crowd(1, s0, s0 + BL, Math.round(26 * smoothstep(-110, -50, f0) * smoothstep(70, 20, f0) + 12 * smoothstep(-60, -30, s0) * smoothstep(60, 10, s0)), 1.6, 2, rng);
    Build.crowd(-1, s0, s0 + BL, Math.round(12 * smoothstep(-110, -50, f0) * smoothstep(70, 20, f0)), 1.6, 2, rng);
  }
};

/** What is left of a keep on its headland: a broken tower, two walls, a lower round one. */
function keepRuin(sd, s, t) {
  Site.pin(sd, s, t);
  Site.solids();
  Site.again();
  var S = [158, 152, 142];
  var hs = [15.5, 17, 13, 9, 11.5, 16.4];
  // The tower's four walls, each to its own broken height.
  for (var k = 0; k < 4; k++) {
    var a = [[-4.5, 4], [4.5, 4], [4.5, -4], [-4.5, -4]][k];
    var b = [[4.5, 4], [4.5, -4], [-4.5, -4], [-4.5, 4]][k];
    for (var i = 0; i < 3; i++) {
      var x0 = lerp(a[0], b[0], i / 3);
      var z0 = lerp(a[1], b[1], i / 3);
      var x1 = lerp(a[0], b[0], (i + 1) / 3);
      var z1 = lerp(a[1], b[1], (i + 1) / 3);
      var h0 = hs[(k * 3 + i) % 6];
      var h1 = hs[(k * 3 + i + 1) % 6];
      Kit.face([x0, -3, z0], [x1, -3, z1], [x1, h1, z1], [x0, h0, z0], 'stone', S, 1, 5, [0, 5, 0]);
      Kit.face([x0 * 0.76, -3, z0 * 0.76], [x1 * 0.76, -3, z1 * 0.76], [x1 * 0.76, h1, z1 * 0.76], [x0 * 0.76, h0, z0 * 0.76], 'stone', [118, 114, 108], 1, 5, null, [-(x0 + x1), 0, -(z0 + z1)]);
      Kit.face([x0, h0, z0], [x1, h1, z1], [x1 * 0.76, h1, z1 * 0.76], [x0 * 0.76, h0, z0 * 0.76], 'stone', [178, 172, 158], 1, 1, null, [0, 1, 0]);
    }
  }
  for (k = 0; k < 3; k++) {
    Kit.face([-0.5, 4 + k * 4, 4.05], [0.5, 4 + k * 4, 4.05], [0.5, 5.7 + k * 4, 4.05], [-0.5, 5.7 + k * 4, 4.05], 'white', [44, 44, 50], 1, 1, null, [0, 0, 1]);
  }
  for (k = 0; k < 6; k++) {
    var h = 4.6 - 2.6 * hash2(k, 4);
    Kit.box(-7.4 - k * 2.9, -3, 1.5 + k * 0.4, 3.0, h + 3, 1.3, 'stone', S, 2.6);
  }
  Kit.drum(-25, -3, 3.4, 3.4, 3.2, 9.2, 10, 'stone', S, 2.6);
}
