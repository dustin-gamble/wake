'use strict';

/**
 * What stands on the banks. SITES.duel is a regatta on a summer evening: the crowd, the stand and the finish tower on the
 * right bank with the sun on them, willows and big trees against the light on the left.
 */

/** A band of grass, the way every bank here is coloured; w: how wooded, grav: gravel, bare: worn earth. */
function turf(M, x, y, z, nx, ny, nz, t, sh, w, grav, bare, mown) {
  var n1 = vnoise(x * 0.03, z * 0.03);
  var A = SE.grass[0];
  var G = SE.grass[1];
  var W = SE.wood;
  var m = clamp(n1 * 1.3 - 0.15 + (mown || 0), 0, 1);
  var steep = smoothstep(0.78, 0.48, ny);
  M.ground(x, y, z, nx, ny, nz, clamp(1 - (y - 0.02) * (SE.snow ? 9 : 4), 0, 1), lerp(lerp(A[0], G[0], m), W[0], w * 0.8), lerp(lerp(A[1], G[1], m), W[1], w * 0.8), lerp(lerp(A[2], G[2], m), W[2], w * 0.8),
    SE.snow ? 0.4 + 0.6 * sh : sh, t < 0.1 ? 0.85 : grav, steep, w * 0.8 * SE.litter + (mown === undefined ? 0.12 : 0), bare);
}

var Build = (function () {
  var IVORY = [244, 240, 228];
  var TEAL = [52, 158, 146];
  var DARKW = [104, 78, 56];
  var WOOD = [168, 128, 90];
  var IRON = [66, 72, 80];

  /** Tiers of people under a cloth roof, `len` along the bank, its front t metres back from the water. */
  function stand(sd, s, t, len, seed) {
    var y = Site.pin(sd, s, t) - 0.3;
    Site.pinAt(spt[0], y, spt[2], spt[3] - sd * Math.PI / 2);
    var h = len / 2;
    var m = [0, 3, -4];
    var N = 7;
    var k;
    var x;
    Site.solids();
    Site.again();
    Kit.face([-h, 0, 0], [h, 0, 0], [h, 1.5, 0], [-h, 1.5, 0], 'boards', IVORY, Math.round(len / 4), 1, m);
    for (k = 0; k < N; k++) {
      var y0 = 1.0 + k * 0.62;
      var z0 = -0.5 - k * 0.95;
      Kit.face([-h, y0, z0], [h, y0, z0], [h, y0, z0 - 0.95], [-h, y0, z0 - 0.95], 'planks', WOOD, Math.round(len / 5), 1, null, [0, 1, 0]);
      Kit.face([-h, y0, z0 - 0.95], [h, y0, z0 - 0.95], [h, y0 + 0.62, z0 - 0.95], [-h, y0 + 0.62, z0 - 0.95], 'white', [122, 98, 74], 1, 1, null, [0, 0, 1]);
    }
    var zb = -0.5 - N * 0.95;
    var yb = 1.0 + N * 0.62;
    for (k = -1; k <= 1; k += 2) {
      Kit.face([k * h, 0, 0], [k * h, 0, zb], [k * h, yb, zb], [k * h, 1.5, 0], 'boards', IVORY, 2, 1, m);
      Kit.face([k * h, 1.5, 0], [k * h, yb, zb], [k * h, yb + 1.0, zb], [k * h, 2.4, 0], 'white', TEAL, 1, 1, m);
    }
    Kit.face([h, 0, zb], [-h, 0, zb], [-h, yb + 2.6, zb], [h, yb + 2.6, zb], 'boards', IVORY, Math.round(len / 4), 2, m);
    var posts = Math.round(len / 8);
    for (k = 0; k <= posts; k++) {
      x = lerp(-h + 0.15, h - 0.15, k / posts);
      Kit.beam([x, 0, 0.2], [x, 7.9, 0.2], 0.16, 'white', IVORY);
      Kit.beam([x, 7.9, 0.2], [x, 7.0, zb], 0.14, 'white', IVORY);
    }
    Site.cloths();
    Site.again();
    // The front: teal cloth with the name on it. The roof: striped cloth, scalloped.
    var n = Math.round(len / 8);
    for (k = 0; k < n; k++) {
      var a = lerp(-h, h, k / n);
      var b = lerp(-h, h, (k + 1) / n);
      Kit.face([a, 0.55, 0.06], [b, 0.55, 0.06], [b, 1.62, 0.06], [a, 1.62, 0.06], 'canvas', [44, 150, 138], 2, 1, null, [0, 0, 1]);
      if (k % 2) {
        Kit.face([lerp(a, b, 0.76), 0.76, 0.09], [lerp(a, b, 0.24), 0.76, 0.09], [lerp(a, b, 0.24), 1.44, 0.09], [lerp(a, b, 0.76), 1.44, 0.09], 'wake', [255, 252, 240], 1, 1, null, [0, 0, 1]);
      }
      Kit.face([a, 7.95, 0.9], [b, 7.95, 0.9], [b, 7.0, zb - 0.4], [a, 7.0, zb - 0.4], 'tentA', [255, 255, 255], 1, 1, null, [0, 1, 0.12]);
      Kit.face([a, 7.28, 0.92], [b, 7.28, 0.92], [b, 7.98, 0.92], [a, 7.98, 0.92], 'scallop', [255, 255, 255], 2, 1, null, [0, 0.2, 1]);
    }
    for (k = 0; k < N; k++) {
      var p = Kit.world(-h + 0.3, 1.0 + k * 0.62 - 0.12, -0.95 - k * 0.95);
      var q = Kit.world(h - 0.3, 1.0 + k * 0.62 - 0.12, -0.95 - k * 0.95);
      Site.row(p[0], p[1], p[2], q[0], q[2], hash2(seed, k * 3 + 1) * 0.9);
    }
    for (k = 0; k <= posts; k += 2) {
      Site.flag(lerp(-h + 0.2, h - 0.2, k / posts), 7.9, 0.1, 3.4, 2.1, k / 2 + seed, sd * 0.94, -0.34);
    }
  }

  /** A striped tent w along the bank, d deep, with a peak, or a ridge if it is long. */
  function tent(sd, s, t, w, d, h, cell, turn) {
    Site.pin(sd, s, t);
    Site.pinAt(spt[0], spt[1], spt[2], spt[3] - sd * Math.PI / 2 + (turn || 0));
    Site.cloths();
    Site.again();
    var x = w / 2;
    var z = d / 2;
    var m = [0, h / 2, 0];
    var W = [255, 255, 255];
    var n = Math.max(1, Math.round(w / 3.4));
    var g = Math.max(1, Math.round(d / 3.4));
    var e = 0.28;
    var ridge = Math.max(0, x - z);
    var top = h + d * 0.40;
    Kit.face([-x, -0.2, -z], [x, -0.2, -z], [x, h, -z], [-x, h, -z], cell, W, n, 1, m);
    for (var i = -1; i <= 1; i += 2) {
      Kit.face([i * x, -0.2, -z], [i * x, -0.2, z], [i * x, h, z], [i * x, h, -z], cell, W, g, 1, m);
      // Open in front: the cloth drawn back to the corners.
      Kit.face([i * x, -0.2, z], [i * x * 0.70, -0.2, z], [i * x * 0.42, h, z], [i * x, h, z], cell, W, 1, 1, null, [0, 0, 1]);
    }
    Kit.face([-x, 0, -z * 0.2], [x, 0, -z * 0.2], [x, h, -z * 0.2], [-x, h, -z * 0.2], 'canvas', [92, 78, 62], 1, 1, null, [0, 0, 1]);
    for (i = -1; i <= 1; i += 2) {
      Kit.face([-x - e, h - 0.12, i * (z + e)], [x + e, h - 0.12, i * (z + e)], [ridge, top, 0], [-ridge, top, 0], cell, W, n, 1, null, [0, 0.72, i * 0.7]);
      Kit.face([i * (x + e), h - 0.12, -z - e], [i * (x + e), h - 0.12, z + e], [i * ridge, top, 0.01], [i * ridge, top, -0.01], cell, W, g, 1, null, [i * 0.7, 0.72, 0]);
      Kit.face([-x - e, h - 0.52, i * (z + e)], [x + e, h - 0.52, i * (z + e)], [x + e, h - 0.08, i * (z + e)], [-x - e, h - 0.08, i * (z + e)], 'scallop', W, Math.max(1, Math.round(w / 4)), 1, null, [0, 0.2, i]);
      Kit.face([i * (x + e), h - 0.52, -z - e], [i * (x + e), h - 0.52, z + e], [i * (x + e), h - 0.08, z + e], [i * (x + e), h - 0.08, -z - e], 'scallop', W, Math.max(1, Math.round(d / 4)), 1, null, [i, 0.2, 0]);
    }
    Site.flag(ridge, top - 0.1, 0, 1.5, 1.1, Math.round(s), sd * 0.94, -0.34);
  }

  /** The finish tower: three white storeys, a gallery, a clock, people at the windows. */
  function tower(sd, s, t) {
    Site.pin(sd, s, t);
    Site.solids();
    Site.again();
    var W = IVORY;
    Kit.box(0, -1, 0, 5.0, 4.4, 5.0, 'boards', W, 2.4);
    Kit.box(0, 3.4, 0, 6.4, 0.28, 6.4, 'planks', [196, 170, 134], 3);
    Kit.box(0, 3.68, 0, 4.6, 3.0, 4.6, 'boards', W, 2.4);
    Kit.box(0, 6.68, 0, 5.8, 0.26, 5.8, 'planks', [196, 170, 134], 3);
    Kit.box(0, 6.94, 0, 4.0, 2.7, 4.0, 'boards', W, 2.4);
    Kit.roof(0, 9.64, 0, 4.4, 4.4, 1.7, 'slate', [104, 132, 140], 'boards', W);
    // Bands of colour, rails, windows on three sides.
    for (var f = 0; f < 3; f++) {
      var y = [0.9, 4.5, 7.6][f];
      var r = [2.53, 2.33, 2.03][f];
      for (var k = -1; k <= 1; k++) {
        Kit.face([k * 1.35 - 0.5, y, r], [k * 1.35 + 0.5, y, r], [k * 1.35 + 0.5, y + 1.35, r], [k * 1.35 - 0.5, y + 1.35, r], 'white', f ? [255, 226, 166, 90] : [54, 66, 76], 1, 1, null, [0, 0, 1]);
        for (var q = -1; q <= 1; q += 2) {
          Kit.face([q * r, y, k * 1.35 - 0.5], [q * r, y, k * 1.35 + 0.5], [q * r, y + 1.35, k * 1.35 + 0.5], [q * r, y + 1.35, k * 1.35 - 0.5], 'white', f ? [255, 226, 166, 90] : [54, 66, 76], 1, 1, null, [q, 0, 0]);
        }
      }
      if (f < 2) {
        var R = f ? 2.8 : 3.1;
        var y1 = f ? 6.94 : 3.68;
        for (k = -1; k <= 1; k += 2) {
          Kit.beam([-R, y1 + 0.95, k * R], [R, y1 + 0.95, k * R], 0.09, 'white', TEAL);
          Kit.beam([k * R, y1 + 0.95, -R], [k * R, y1 + 0.95, R], 0.09, 'white', TEAL);
          Kit.beam([-R, y1 + 0.5, k * R], [R, y1 + 0.5, k * R], 0.05, 'white', W);
          Kit.beam([k * R, y1 + 0.5, -R], [k * R, y1 + 0.5, R], 0.05, 'white', W);
          for (q = -1; q <= 1; q++) {
            Kit.beam([q * R, y1, k * R], [q * R, y1 + 0.95, k * R], 0.09, 'white', W);
          }
        }
      }
    }
    for (k = 0; k < 7; k++) {
      var up = k > 3;
      var a = up ? [-1.7, 0, 1.6][k - 4] : -2.4 + k * 1.6;
      var p = Kit.world(a, up ? 6.94 : 3.68, up ? 2.45 : 2.75);
      Site.person(p[0], p[1], p[2], k * 3 + 1, 1);
    }
    Site.flag(2.1, 10.2, 1.9, 3.2, 2.4, 0, sd * 0.94, -0.34);
    Site.flag(-2.1, 10.2, 1.9, 3.2, 2.4, 1, sd * 0.94, -0.34);
  }

  /** Two masts and a cable across the water, small flags along it and a name in the middle. */
  function gantry(c, s, H, cell, w, h, off) {
    off = off || 0;                             // the board's middle, metres right of the rope's
    var a = [0, 0, 0];
    var b = [0, 0, 0];
    var el = c.edge(-1, s) + 1.4;
    var er = c.edge(1, s) + 1.4;
    c.on(s, 0, a);
    Site.pinAt(a[0], 0, a[1], a[2]);            // x across the water, z on up the course
    Site.solids();
    Site.again();
    for (var k = -1; k <= 1; k += 2) {
      var x = k < 0 ? -el : er;
      Kit.beam([x, -0.5, 0], [x, H + 1.4, 0], 0.34, 'white', IVORY);
      Kit.beam([x, H + 1.0, 0], [x + k * 4.5, 0.2, 0], 0.07, 'white', IRON);
      Kit.beam([x, H * 0.5, 0], [x, H * 0.5 + 1.2, 0], 0.37, 'white', [216, 70, 60]);
      Kit.beam([x, H * 0.5 + 2.4, 0], [x, H * 0.5 + 3.6, 0], 0.37, 'white', [216, 70, 60]);
    }
    var sag = function (x) { var q = x / ((el + er) / 2); return H + 1.1 * (q * q - 1); };
    var N = 10;
    for (k = 0; k < N; k++) {
      var x0 = lerp(-el, er, k / N);
      var x1 = lerp(-el, er, (k + 1) / N);
      Kit.beam([x0, sag(x0) + 0.02, 0], [x1, sag(x1) + 0.02, 0], 0.07, 'white', IRON);
    }
    Site.cloths();
    Site.again();
    for (k = -1; k <= 1; k += 2) {
      var from = w / 2 + 0.6 + k * off;
      var to = (k < 0 ? el : er) - 0.8;
      var n = Math.max(1, Math.round((to - from) / 8));
      for (var i = 0; i < n; i++) {
        x0 = k * lerp(from, to, i / n);
        x1 = k * lerp(from, to, (i + 1) / n);
        Kit.face([x0, sag(x0) - 1.05, 0], [x1, sag(x1) - 1.05, 0], [x1, sag(x1) + 0.1, 0], [x0, sag(x0) + 0.1, 0], 'bunting', [255, 255, 255], 1, 1, null, [0, 0.3, -1]);
      }
    }
    Site.signs();
    Site.again();
    var y = sag(off) - 0.25;
    for (k = -1; k <= 1; k += 2) {
      Kit.face([off + k * w / 2, y - h, k * 0.05], [off - k * w / 2, y - h, k * 0.05], [off - k * w / 2, y, k * 0.05], [off + k * w / 2, y, k * 0.05], cell, [222, 240, 255], 1, 1, null, [0, 0, k], 1);
      // (Read from down the course: its left is the reader's left.)
    }
  }

  /** How far it is, on a board at the water's edge that faces the crews coming up. */
  function board(sd, s, cell, t, k) {
    k = k || 1;
    Site.pin(sd, s, t);
    Site.pinAt(spt[0], spt[1], spt[2], spt[3] + Math.PI - sd * 0.42);
    Site.solids();
    Site.again();
    Kit.beam([-1.3 * k, -0.5, 0], [-1.3 * k, 3.1 * k, 0], 0.13, 'planks', WOOD);
    Kit.beam([1.3 * k, -0.5, 0], [1.3 * k, 3.1 * k, 0], 0.13, 'planks', WOOD);
    Kit.box(0, 1.35 * k, 0, 3.7 * k, 1.86 * k, 0.10, 'white', [240, 184, 44], 9);
    Site.signs();
    Site.again();
    Kit.face([1.74 * k, 1.44 * k, 0.07], [-1.74 * k, 1.44 * k, 0.07], [-1.74 * k, 3.12 * k, 0.07], [1.74 * k, 3.12 * k, 0.07], cell, [255, 255, 255], 1, 1, null, [0, 0, 1]);
    Kit.face([-1.74 * k, 1.44 * k, -0.07], [1.74 * k, 1.44 * k, -0.07], [1.74 * k, 3.12 * k, -0.07], [-1.74 * k, 3.12 * k, -0.07], cell, [255, 255, 255], 1, 1, null, [0, 0, -1]);
  }

  /** Red boards over the water on piles, two slips, a clock turret (from river/places.js). */
  function boathouse(sd, s, red) {
    var i;
    Site.pin(sd, s, 1.6, 0);
    Site.solids();
    Site.again();
    for (i = -2; i <= 2; i++) {
      Kit.drum(i * 2.6, -1.6, 4.4, 0.18, 0.18, 2.5, 6, 'planks', DARKW, 1, 1);
    }
    var hw = 5.6;
    var m = [0, 3, 0];
    Kit.face([-hw, 0.95, -4.4], [hw, 0.95, -4.4], [hw, 0.95, 6.6], [-hw, 0.95, 6.6], 'planks', SE.snow ? [206, 206, 214] : [172, 140, 104], 4, 4, null, [0, 1, 0]);
    Kit.face([-hw, 0.7, 6.6], [hw, 0.7, 6.6], [hw, 0.95, 6.6], [-hw, 0.95, 6.6], 'planks', DARKW, 4, 1, null, [0, 0, 1]);
    [[-5.6, -4.6], [-0.7, 0.7], [4.6, 5.6]].forEach(function (b) { Kit.face([b[0], 0.95, 4.3], [b[1], 0.95, 4.3], [b[1], 4.3, 4.3], [b[0], 4.3, 4.3], 'boards', red, 1, 2, null, [0, 0, 1]); });
    Kit.face([-hw, 3.5, 4.32], [hw, 3.5, 4.32], [hw, 4.5, 4.32], [-hw, 4.5, 4.32], 'boards', red, 6, 1, null, [0, 0, 1]);
    [[-4.6, -0.7], [0.7, 4.6]].forEach(function (b) {
      Kit.face([b[0], 0.95, 3.2], [b[1], 0.95, 3.2], [b[1], 3.5, 3.2], [b[0], 3.5, 3.2], 'white', [60, 44, 32], 1, 1, null, [0, 0, 1]);
      Kit.beam([b[0], 3.5, 4.36], [b[1], 3.5, 4.36], 0.2, 'white', IVORY);
      Kit.beam([b[0], 0.95, 4.36], [b[0], 3.5, 4.36], 0.2, 'white', IVORY);
      Kit.beam([b[1], 0.95, 4.36], [b[1], 3.5, 4.36], 0.2, 'white', IVORY);
      Kit.beam([b[0] + 0.5, 1.6, 3.9], [b[1] - 0.5, 1.6, 3.9], 0.42, 'white', b[0] < 0 ? [236, 178, 60] : [96, 140, 190]);
      Kit.beam([b[0] + 0.5, 2.5, 3.8], [b[1] - 0.5, 2.5, 3.8], 0.42, 'white', b[0] < 0 ? [200, 74, 62] : [240, 236, 226]);
    });
    for (i = -1; i <= 1; i += 2) {
      Kit.face([i * hw, -0.5, -4.4], [i * hw, -0.5, 4.3], [i * hw, 4.5, 4.3], [i * hw, 4.5, -4.4], 'boards', red, 4, 2, m);
    }
    Kit.roof(0, 4.5, 0, 2 * hw, 8.8, 3.6, 'shake', [140, 112, 88], 'boards', red);
    Kit.box(0, 7.6, 0, 1.5, 1.9, 1.5, 'boards', IVORY, 1.5);
    Kit.roof(0, 9.5, 0, 1.6, 1.7, 1.1, 'slate', [110, 116, 128], 'white', IVORY);
    Kit.beam([-1.6, 5.2, 4.55], [1.6, 6.6, 4.55], 0.14, 'planks', [226, 184, 112]);
    Kit.beam([1.6, 5.2, 4.56], [-1.6, 6.6, 4.56], 0.14, 'planks', [226, 184, 112]);
    Kit.pane(-3, 5.0, 4.4, 0.9, 0.8, 1);
    Kit.pane(3, 5.0, 4.4, 0.9, 0.8, 1);
  }

  /** A pavilion: white, two storeys, a gallery with people on it. */
  function pavilion(sd, s, t) {
    Site.pin(sd, s, t);
    Site.solids();
    Site.again();
    Kit.house(17, 8, 6.2, { wall: [250, 246, 234], front: 'wallA', bays: 2, roof: 'slate', tint: [120, 140, 146], steep: 0.36 });
    Kit.face([-9, 3.0, 4], [9, 3.0, 4], [9, 3.0, 6.6], [-9, 3.0, 6.6], 'planks', [206, 186, 156], 5, 1, null, [0, 1, 0]);
    Kit.face([-9, 2.75, 6.6], [9, 2.75, 6.6], [9, 3.05, 6.6], [-9, 3.05, 6.6], 'white', TEAL, 1, 1, null, [0, 0, 1]);
    for (var i = 0; i <= 6; i++) {
      Kit.beam([-8.9 + i * 2.966, 0, 6.5], [-8.9 + i * 2.966, 4.0, 6.5], 0.14, 'white', IVORY);
    }
    Kit.beam([-8.9, 4.0, 6.5], [8.9, 4.0, 6.5], 0.11, 'white', IVORY);
    Kit.beam([-8.9, 3.5, 6.5], [8.9, 3.5, 6.5], 0.06, 'white', IVORY);
    for (i = 0; i < 11; i++) {
      var p = Kit.world(-8.2 + i * 1.62, 3.0, 5.9);
      Site.person(p[0], p[1], p[2], i * 7 + 2, 1);
    }
    Site.flag(0, 9.0, 0, 3.6, 2.6, 0, sd * 0.94, -0.34);
  }

  /** People along the bank: n to the 50 m, in up to three ranks behind the rope. */
  function crowd(sd, s0, s1, n, t0, ranks, rng) {
    for (var i = 0; i < n; i++) {
      var s = s0 + (i + 0.15 + 0.7 * rng()) / n * (s1 - s0);
      var t = t0 + Math.floor(rng() * ranks) * 0.95 + 0.3 * rng();
      var who = Math.floor(rng() * 10);
      if (!Site.clear(sd, s, t)) {
        continue;
      }
      Site.B.c.spot(sd, s, t, spt);
      Site.person(spt[0], spt[1] - 0.02, spt[2], who, 0.96 + 0.1 * rng());
    }
  }

  return { stand: stand, tent: tent, tower: tower, gantry: gantry, board: board, boathouse: boathouse, pavilion: pavilion, crowd: crowd, IVORY: IVORY, TEAL: TEAL, WOOD: WOOD, DARKW: DARKW, IRON: IRON };
})();

/* ---------------- the regatta ---------------- */

SITES.duel = {
  seed: 11,
  mood: 'duel',
  half: 31,
  wander: 0,
  wet: [-1.05, -1, -0.93, -0.80, -0.58, -0.435, -0.29, -0.145, 0, 0.145, 0.29, 0.435, 0.58, 0.80, 0.93, 1, 1.05],
  cols: [-2.6, -0.15, 0.22, 0.8, 2.3, 2.8, 5.3, 5.8, 11, 24, 46, 82, 150],

  edge: function (c, sd, s) { return 31 + (sd < 0 ? 2.2 * vnoise(s * 0.021 + 9, 3) + 0.9 * vnoise(s * 0.11, 7) : 0.5 * vnoise(s * 0.05, 5)); },

  lie: function (c, sd, s, t, x, z) {
    if (t <= 0) {
      return -0.95 * smooth01(-t / 2.4) - 0.06;
    }
    var y = (sd > 0 ? 0.62 : 0.5) * smooth01(t / (sd > 0 ? 0.7 : 1.6)) + 0.010 * t;
    y += 13 * Math.pow(Math.max(0, t - (sd > 0 ? 44 : 16)) / 110, 1.7);
    return y + (vnoise(x * 0.045, z * 0.045) - 0.4) * 1.6 * smoothstep(sd > 0 ? 30 : 6, sd > 0 ? 60 : 26, t) + (vnoise(x * 0.21, z * 0.21) - 0.5) * 0.10 * Math.min(1, t / 3);
  },

  paint: function (c, M, x, y, z, nx, ny, nz, sd, s, t, sh) {
    var w = sd < 0 ? smoothstep(9, 20, t) * smoothstep(120, 70, t) * 0.8 : smoothstep(52, 70, t) * 0.5;
    var path = sd > 0 && t > 2.5 && t < 5.6 ? 1 : 0;
    // The lawn is mown in broad stripes; where the crowd stands it is worn.
    var mown = sd > 0 && t > 5.6 && t < 44 ? ((Math.floor(s / 10) & 1) ? 0.16 : -0.14) : undefined;
    turf(M, x, y, z, nx, ny, nz, t, sh, w, path, sd > 0 && t > 5.6 && t < 13 ? 0.34 * smoothstep(c.R - 320, c.R - 60, s) : 0, mown);
  },

  keep: function (c, B) {
    var R = c.R;
    B.keep.push([1, R - 175, R + 60, 5.5, 34], [1, -80, 24, 5.5, 34], [1, R - 8, R + 8, -3, 14], [-1, 30, 56, -4, 12], [-1, R - 8, R + 8, -3, 5], [-1, -6, 6, -3, 5]);
  },

  dress: function* (c, B, b, s0) {
    var rng = B.rng;
    var R = c.R;
    var s1 = s0 + BL;
    var s;
    var n;
    var i;
    var f0 = s0 - R;                 // this piece from the finish
    var busy = s0 > R - 420 && s0 < R + 60;
    var M = Build;
    Site.mark(b, true);
    // The left bank, against the light: willows over the water, then big trees, then the dark of a wood.
    s = s0 + rng() * 8;
    while (s < s1) {
      var u = rng();
      var gap = vnoise(s * 0.013 + 3, 2);
      if (gap > 0.36) {
        Site.tree(-1, s, 1.5 + 6 * rng() * rng(), u < 0.46 ? 'willow' : u < 0.70 ? 'alder' : u < 0.86 ? 'birch' : 'oak', rng() < 0.16 ? 1.3 : 1, 800);
      }
      s += lerp(26, 10, gap) * (0.5 + rng());
    }
    for (n = 0; n < 5; n++) {
      s = s0 + rng() * BL;
      u = rng();
      Site.tree(-1, s, 12 + 26 * rng(), u < 0.62 ? 'oak' : u < 0.80 ? 'pop' : u < 0.92 ? 'birch' : 'fir', 1.15, 800);
    }
    for (n = 0; n < 3; n++) {
      s = s0 + (n + rng()) * BL / 3;
      var t = 42 + 60 * rng();
      c.spot(-1, s, t, spt);
      Site.card('copse0', spt[0], spt[1] - 0.6, spt[2], 13 * (0.8 + 0.5 * rng()), pick(SE.oak, rng()), 0.72 + 0.25 * rng(), 1000, 0, rng() < 0.5);
      Site.dark(-1, s, t, 16, 0.6);
    }
    // The right bank is a park: great trees standing apart behind the lawn, poplars in a row, a wood along the back.
    for (n = 0; n < 3; n++) {
      s = s0 + (n + 0.2 + 0.6 * rng()) * BL / 3;
      u = rng();
      Site.tree(1, s, 30 + 34 * rng(), u < 0.74 ? 'oak' : u < 0.86 ? 'birch' : 'fir', 1.35, 800);
    }
    if (!busy && rng() < 0.5) {
      Site.tree(1, s0 + rng() * BL, 9 + 9 * rng(), rng() < 0.6 ? 'oak' : 'birch', 1.05, 800);
    }
    if (hash2(Math.round(s0 / 50), 5) < 0.26) {
      // Four or five poplars that somebody planted in a line, a long while ago.
      for (i = 0; i < 5; i++) {
        if (rng() < 0.82) {
          Site.tree(1, s0 + 4 + i * 8.5 + 5 * rng(), 25 + 3 * rng(), 'pop', 0.72 + 0.42 * rng(), 800);
        }
      }
    }
    for (var sd = -1; sd <= 1; sd += 2) {
      var h0 = 17 * (0.8 + 0.4 * hash2(Math.round(s0 / BL), sd * 7));
      var h1 = 17 * (0.8 + 0.4 * hash2(Math.round(s0 / BL) + 1, sd * 7));
      c.spot(sd, s0, sd > 0 ? 112 : 92, spt);
      var x = spt[0];
      var y = spt[1] - 1.5;
      var z = spt[2];
      c.spot(sd, s1, sd > 0 ? 112 : 92, spt);
      var ph = 0.5 * (Math.abs(Math.round(s0 / BL)) % 2);
      Site.board('wood0', x, y, z, spt[0], spt[1] - 1.5, spt[2], h0, h1, pick(SE.oak, hash2(Math.round(s0 / BL), sd * 11)), 0.74, 1200, 0, ph, ph + 0.5,
        pick(SE.oak, hash2(Math.round(s0 / BL) + 1, sd * 11)));
      rng();
    }
    yield;
    /* ---- what people have put there ---- */
    // Crowd: thick from 300 m out to the line, thinner back down the course, a knot of them at the start.
    var thick = smoothstep(-460, -130, f0) * smoothstep(110, 40, f0);
    n = Math.round(4 + 88 * thick + 34 * smoothstep(-90, -30, s0) * smoothstep(110, 30, s0));
    M.crowd(1, s0, s1, n, 6.4, thick > 0.5 ? 3 : 2, rng);
    M.crowd(-1, s0, s1, Math.round(1 + 14 * thick), 1.6, 2, rng);
    if (f0 === -150 || f0 === -100 || (f0 === -200 && R > 600)) {
      M.stand(1, s0 + 24, 13, 40, Math.round(f0 + 400));
    }
    if (s0 === R) {
      M.tower(1, R + 0.5, 9.2);
      M.gantry(c, R, 8.05, 'finish', 25, 2.75);           // GATE in race.js is the top of it
    }
    if (s0 === 0) {
      M.gantry(c, 0, 9, 'start', 17, 2.1);
    }
    if (s0 === -50) {
      M.pavilion(1, -22, 20);
    }
    if (s0 === 0) {
      M.boathouse(-1, 42, [168, 62, 48]);
    }
    if (f0 >= -300 && f0 <= 0) {
      M.tent(1, s0 + 10, 27 + 5 * rng(), 9, 6, 2.5, pick(['tentA', 'tentB', 'tentC'], rng()), 0.1);
      M.tent(1, s0 + 30, 26 + 7 * rng(), 5.4, 5.4, 2.4, pick(['tentA', 'tentB', 'tentC'], rng()), -0.15);
    }
    if (s0 === 50 || s0 === -100 || (f0 === -400 && R > 700)) {
      M.tent(1, s0 + 18, 16, 6, 6, 2.4, 'tentB', 0.2);
      M.tent(1, s0 + 33, 18, 5, 5, 2.3, 'tentA', -0.1);
    }
    yield;
    // Flags along the towpath, closer together toward the line.
    var hop = f0 > -260 && f0 < 60 ? 12.5 : 25;
    for (s = s0; s < s1; s += hop) {
      if ((thick > 0.25 || (s0 > -60 && s0 < 60)) && Math.abs(s - R) > 6 && Math.abs(s) > 6) {
        Site.pin(1, s, 1.6);
        Site.flag(0, -0.2, 0, 5.4, 2.0, Math.round(s / hop) + 40, 0.94, -0.34);
      }
    }
    // The metres gone, every 250.
    for (s = Math.ceil(s0 / 250) * 250; s < s1; s += 250) {
      if (s > 0 && s < R) {
        M.board(1, s, 'm' + s, 1.3, 1.15);
        M.board(-1, s, 'm' + s, 0.4, 1.15);
      }
    }
    yield;
    /* ---- close to ---- */
    Site.mark(b, false);
    // The rope before the crowd; reeds, turf and flowers on the wild side.
    for (s = s0; s < s1 - 0.1; s += 7.143) {
      c.spot(1, s, 6.0, spt);
      x = spt[0];
      y = spt[1] - 0.06;
      z = spt[2];
      c.spot(1, s + 7.143, 6.0, spt);
      if (Math.abs(s - R) > 14) {
        Site.board('fence', x, y, z, spt[0], spt[1] - 0.06, spt[2], 1.05, 1.05, WHITE, 1.15, 300, 0, 0, 1);
      }
    }
    for (var side = -1; side <= 1; side += 2) {
      for (s = s0; s < s1 - 0.1; s += 5) {
        c.spot(side, s, 0.7, spt);
        x = spt[0];
        y = spt[1] - 0.44;
        z = spt[2];
        c.spot(side, s + 5, 0.7, spt);
        u = rng() * 0.7;
        Site.board('fringe', x, y, z, spt[0], spt[1] - 0.44, spt[2], 0.62, 0.62, SE.fringe, 0.75 + 0.3 * rng(), 190, 0, u, u + 0.3);
      }
    }
    s = s0 + rng() * 2;
    while (s < s1) {
      var reed = vnoise(s * 0.03 + 60, 4);
      if (reed > 0.42 && Site.clear(-1, s, 0)) {
        c.spot(-1, s, -2.0 * rng() + 0.4, spt);
        Site.card(rng() < 0.5 ? 'reed0' : 'reed1', spt[0], Math.max(spt[1], -0.12), spt[2], 2.0 * (0.75 + 0.6 * rng()), pick(SE.reed, rng()), 0.85 + 0.3 * rng(), 260, 0.10, rng() < 0.5);
      }
      s += lerp(5, 1.3, reed) * (0.5 + rng());
    }
    for (n = 0; n < 9; n++) {
      s = s0 + rng() * BL;
      t = 1.2 + 12 * rng() * rng();
      u = rng();
      if (Site.clear(-1, s, t)) {
        c.spot(-1, s, t, spt);
        Site.card(u < 0.7 ? pick(['shrub0', 'shrub1', 'shrub2'], rng()) : 'bramble', spt[0], spt[1], spt[2], 2.4 * (0.55 + 0.9 * rng()), pick(SE.shrub, rng()), 0.8 + 0.35 * rng(), 300, 0.05, rng() < 0.5);
        Site.dark(-1, s, t, 3.6, 0.35);
      }
    }
    for (n = 0; n < 16; n++) {
      s = s0 + rng() * BL;
      t = 0.8 + 5 * rng() * rng();
      side = n < 10 ? -1 : 1;
      c.spot(side, s, side > 0 ? 0.7 + rng() : t, spt);
      Site.card(pick(['tuft0', 'tuft1', 'tuft2'], rng()), spt[0], spt[1], spt[2], 0.55 * (0.6 + 0.8 * rng()), pick(SE.tuft, rng()), 0.8 + 0.35 * rng(), 100, 0.10, rng() < 0.5);
    }
  }
};
