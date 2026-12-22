'use strict';

/**
 * Everything SPACE paints, computed in code and written as raw RGBA bytes: the nebula (a cube map),
 * the lava planet, the moon, the ring, the hull plating and the particle atlas. No image files, no
 * network. Pure functions over typed arrays, no DOM and no GL, so a texture can be previewed in
 * node and the work can be cut into slices (Job) that run a few milliseconds a frame.
 *
 * Every big texture is baked twice: a quick small pass so the first frame comes up in about a second
 * on the tablet, then the full one, swapped in when it is done.
 *
 * The full pass runs in web workers. On the main thread it cost the tablet 12-24 ms of script a frame
 * for its first minute (17.7 s in all), which pushed the adaptive resolution from 0.7 to its 0.5 floor
 * before a shot was fired, and left the 32-pixel placeholder sky up all that time: that was the
 * "blocks in the nebula". A worker cannot load a file:// script, so the whole module is one named
 * function whose own source text is handed to the worker as a blob (scene.js starts them, and falls
 * back to slices on the main thread if a worker will not start).
 */

function BakeFactory() {
  /* ---------------- noise ---------------- */

  var P = new Uint8Array(512);
  var V = new Float32Array(256);

  function seed(s) {
    var x = s >>> 0;
    function rnd() {
      x = (x * 1664525 + 1013904223) >>> 0;
      return x / 4294967296;
    }
    var i;
    for (i = 0; i < 256; i++) {
      P[i] = i;
      V[i] = rnd() * 2 - 1;
    }
    for (i = 255; i > 0; i--) {
      var j = Math.floor(rnd() * (i + 1));
      var t = P[i];
      P[i] = P[j];
      P[j] = t;
    }
    for (i = 0; i < 256; i++) {
      P[i + 256] = P[i];
    }
  }
  seed(20261209);

  /** Value noise, -1..1, smooth. */
  function n3(x, y, z) {
    var xi = Math.floor(x);
    var yi = Math.floor(y);
    var zi = Math.floor(z);
    var xf = x - xi;
    var yf = y - yi;
    var zf = z - zi;
    xi &= 255;
    yi &= 255;
    zi &= 255;
    var u = xf * xf * (3 - 2 * xf);
    var v = yf * yf * (3 - 2 * yf);
    var w = zf * zf * (3 - 2 * zf);
    var a = P[xi] + yi;
    var aa = P[a] + zi;
    var ab = P[a + 1] + zi;
    var b = P[xi + 1] + yi;
    var ba = P[b] + zi;
    var bb = P[b + 1] + zi;
    var x00 = V[P[aa]] + (V[P[ba]] - V[P[aa]]) * u;
    var x10 = V[P[ab]] + (V[P[bb]] - V[P[ab]]) * u;
    var x01 = V[P[aa + 1]] + (V[P[ba + 1]] - V[P[aa + 1]]) * u;
    var x11 = V[P[ab + 1]] + (V[P[bb + 1]] - V[P[ab + 1]]) * u;
    var y0 = x00 + (x10 - x00) * v;
    var y1 = x01 + (x11 - x01) * v;
    return y0 + (y1 - y0) * w;
  }

  /** Fractal sum, roughly -1..1. Each octave is shifted so the lattices do not line up. */
  function fbm(x, y, z, oct) {
    var s = 0;
    var a = 0.5;
    var norm = 0;
    for (var i = 0; i < oct; i++) {
      s += a * n3(x, y, z);
      norm += a;
      x = x * 2.03 + 17.1;
      y = y * 2.03 - 9.3;
      z = z * 2.03 + 4.7;
      a *= 0.5;
    }
    return s / norm;
  }

  /**
   * Gradient noise, about -1..1. Rounder than n3, whose lattice shows as soft squares when one low
   * octave is stretched over half the sky; dearer, so only the small grids of low octaves use it.
   */
  function gr(h, x, y, z) {
    h &= 15;
    var u = h < 8 ? x : y;
    var v = h < 4 ? y : (h === 12 || h === 14 ? x : z);
    return ((h & 1) ? -u : u) + ((h & 2) ? -v : v);
  }

  function g3(x, y, z) {
    var xi = Math.floor(x);
    var yi = Math.floor(y);
    var zi = Math.floor(z);
    var xf = x - xi;
    var yf = y - yi;
    var zf = z - zi;
    xi &= 255;
    yi &= 255;
    zi &= 255;
    var u = xf * xf * xf * (xf * (xf * 6 - 15) + 10);
    var v = yf * yf * yf * (yf * (yf * 6 - 15) + 10);
    var w = zf * zf * zf * (zf * (zf * 6 - 15) + 10);
    var a = P[xi] + yi;
    var aa = P[a] + zi;
    var ab = P[a + 1] + zi;
    var b = P[xi + 1] + yi;
    var ba = P[b] + zi;
    var bb = P[b + 1] + zi;
    var x00 = gr(P[aa], xf, yf, zf);
    x00 += (gr(P[ba], xf - 1, yf, zf) - x00) * u;
    var x10 = gr(P[ab], xf, yf - 1, zf);
    x10 += (gr(P[bb], xf - 1, yf - 1, zf) - x10) * u;
    var x01 = gr(P[aa + 1], xf, yf, zf - 1);
    x01 += (gr(P[ba + 1], xf - 1, yf, zf - 1) - x01) * u;
    var x11 = gr(P[ab + 1], xf, yf - 1, zf - 1);
    x11 += (gr(P[bb + 1], xf - 1, yf - 1, zf - 1) - x11) * u;
    var y0 = x00 + (x10 - x00) * v;
    var y1 = x01 + (x11 - x01) * v;
    return (y0 + (y1 - y0) * w) * 1.35;
  }

  /** Fractal sums whose octaves are turned as well as shifted, so no direction lines up with the cube. */
  function turned(x, y, z, oct, smoothOnes) {
    var s = 0;
    var a = 0.5;
    var norm = 0;
    for (var i = 0; i < oct; i++) {
      s += a * (i < smoothOnes ? g3(x, y, z) : n3(x, y, z));
      norm += a;
      var nx = (0.8 * y + 0.6 * z) * 2.03 + 17.1;
      var ny = (-0.8 * x + 0.36 * y - 0.48 * z) * 2.03 - 9.3;
      z = (-0.6 * x - 0.48 * y + 0.64 * z) * 2.03 + 4.7;
      x = nx;
      y = ny;
      a *= 0.5;
    }
    return s / norm;
  }

  /** Ridges: 1 on the zero lines of the noise, falling away from them. */
  function ridge(x, y, z) {
    return 1 - Math.abs(n3(x, y, z));
  }

  function clamp01(v) {
    return v < 0 ? 0 : v > 1 ? 1 : v;
  }

  function smooth(e0, e1, v) {
    var t = clamp01((v - e0) / (e1 - e0));
    return t * t * (3 - 2 * t);
  }

  /** A tiny deterministic random for layout (stars, plates), separate from the noise tables. */
  function Rand(s) {
    this.x = s >>> 0;
  }
  Rand.prototype.next = function () {
    this.x = (this.x * 1664525 + 1013904223) >>> 0;
    return this.x / 4294967296;
  };

  /* ---------------- jobs: work cut into rows ---------------- */

  /**
   * A texture painted texel by texel. `fn(x, y, out, o)` writes 4 bytes at out[o]. step(ms) paints
   * until its budget is used, stopping inside a row if it must: one row of sky is 10 ms on the tablet,
   * and whole rows turned a 3 ms budget into a 12 ms one.
   */
  function Job(w, h, fn) {
    this.w = w;
    this.h = h;
    this.fn = fn;
    this.after = null;
    this.bytes = new Uint8Array(w * h * 4);
    this.row = 0;
    this.col = 0;
    this.done = false;
    this.ms = 0;
  }

  Job.prototype.step = function (budgetMs, now) {
    var t0 = now();
    var w = this.w;
    var x = this.col;
    while (this.row < this.h) {
      var y = this.row;
      var o = (y * w + x) * 4;
      var end = Math.min(w, x + 32);
      for (; x < end; x++) {
        this.fn(x, y, this.bytes, o);
        o += 4;
      }
      if (x >= w) {
        x = 0;
        this.row++;
      }
      if (now() - t0 > budgetMs) {
        break;
      }
    }
    this.col = x;
    this.ms += now() - t0;
    if (this.row >= this.h) {
      if (this.after) {
        this.after(this.bytes);
      }
      this.done = true;
    }
    return this.done;
  };

  /** Run to the end in one go (node previews, and the quick passes). */
  Job.prototype.finish = function (now) {
    while (!this.done) {
      this.step(1e9, now);
    }
    return this.bytes;
  };

  function put(out, o, r, g, b, a, dither) {
    out[o] = r * 255 + dither < 0 ? 0 : r * 255 + dither > 255 ? 255 : r * 255 + dither;
    out[o + 1] = g * 255 + dither < 0 ? 0 : g * 255 + dither > 255 ? 255 : g * 255 + dither;
    out[o + 2] = b * 255 + dither < 0 ? 0 : b * 255 + dither > 255 ? 255 : b * 255 + dither;
    out[o + 3] = a * 255 < 0 ? 0 : a * 255 > 255 ? 255 : a * 255;
  }

  /* ---------------- the sky: nebula on a cube ---------------- */

  // Directions the scene is built around (shared with scene.js).
  var SUN = norm3([-0.52, 0.38, 0.76]);
  var BAND = norm3([0.28, 0.86, -0.42]);   // the galactic band's pole: the band is its great circle

  function norm3(v) {
    var l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) || 1;
    return [v[0] / l, v[1] / l, v[2] / l];
  }

  /** The cube face direction of texel (x, y) on face f, OpenGL's cube-map convention. */
  function faceDir(f, x, y, size, out) {
    var u = (2 * (x + 0.5)) / size - 1;
    var v = (2 * (y + 0.5)) / size - 1;
    var dx;
    var dy;
    var dz;
    if (f === 0) { dx = 1; dy = -v; dz = -u; }
    else if (f === 1) { dx = -1; dy = -v; dz = u; }
    else if (f === 2) { dx = u; dy = 1; dz = v; }
    else if (f === 3) { dx = u; dy = -1; dz = -v; }
    else if (f === 4) { dx = u; dy = -v; dz = 1; }
    else { dx = -u; dy = -v; dz = -1; }
    var l = Math.sqrt(dx * dx + dy * dy + dz * dz);
    out[0] = dx / l;
    out[1] = dy / l;
    out[2] = dz / l;
  }

  var tmp = [0, 0, 0];

  // The slow fields of the sky (the big clouds, the warp that bends them, the hue) change over tens of
  // degrees, so each face carries them on a coarse grid and the texels interpolate: half the work of
  // the old sky per texel, which pays for four times the texels.
  var GN = 48;
  var GF = 7;

  function nebulaGridRow(face, gy, out) {
    var d = [0, 0, 0];
    for (var gx = 0; gx <= GN; gx++) {
      // grid nodes sit exactly on the face's edges, so neighbouring faces agree along them
      faceDir(face, gx - 0.5, gy - 0.5, GN, d);
      var x = d[0];
      var y = d[1];
      var z = d[2];
      var o = (gy * (GN + 1) + gx) * GF;
      out[o] = 0.72 * turned(x * 0.95 + 1.3, y * 0.95, z * 0.95 - 2.1, 3, 3);
      out[o + 1] = 0.7 * turned(x * 1.5 + 3.1, y * 1.5, z * 1.5, 3, 3);
      out[o + 2] = 0.7 * turned(x * 1.5, y * 1.5 + 7.7, z * 1.5, 3, 3);
      out[o + 3] = 0.7 * turned(x * 1.5, y * 1.5, z * 1.5 - 5.2, 3, 3);
      out[o + 4] = 0.8 * turned(x * 1.1 + 20, y * 1.1, z * 1.1, 2, 2);
      out[o + 5] = 0.8 * turned(x * 1.7 - 12, y * 1.7 + 4, z * 1.7, 2, 2);
      out[o + 6] = turned(x * 1.3 + 31, y * 1.3 - 8, z * 1.3, 2, 2);
    }
  }

  /**
   * The sky colour toward d; g holds the slow fields there. Layers, back to front: a deep blue-black;
   * the band's unresolved starlight; violet-magenta and cold blue gas warped into filaments and
   * curdled into bright knots where it is thickest; a warm haze toward the sun; dark dust lanes cutting through all of it. Kept dark
   * enough that bolts, engines and the planet's lava read over it.
   */
  function nebula(x, y, z, g, out, o, dither) {
    var b = x * BAND[0] + y * BAND[1] + z * BAND[2];
    var band = Math.exp(-b * b * 7);
    var big = g[0];
    var qx = x * 2.2 + g[1] * 1.2;
    var qy = y * 2.2 + g[2] * 1.2;
    var qz = z * 2.2 + g[3] * 1.2;
    var dens = turned(qx, qy, qz, 6, 1) * 0.52 + 0.5;
    var lum = smooth(0.36, 0.9, dens + band * 0.17 + big * 0.34);
    var glow = smooth(-0.5, 0.7, big + band * 0.6);
    // Filaments: bright threads along the zero lines of a second warped field, only inside gas.
    var fr = 1 - Math.abs(turned(qx * 2.2 + 9, qy * 2.2, qz * 2.2, 3, 0));
    fr *= fr;
    fr *= fr;
    var fil = fr * fr * smooth(0.3, 0.75, dens + big * 0.2) * (0.3 + 0.7 * smooth(-0.3, 0.4, g[6]));
    // Knots: where the gas is thickest it breaks into bright curdled lumps.
    var knot = smooth(0.5, 0.95, lum) * smooth(-0.1, 0.5, g[6]);
    if (knot > 0.01) {
      knot *= 0.35 + 0.95 * (1 - 1.8 * Math.abs(turned(qx * 5.2 - 3, qy * 5.2, qz * 5.2, 3, 0)));
    }
    var hue = smooth(-0.35, 0.35, g[4]);
    var teal = smooth(0.1, 0.5, g[5]) * (1 - hue * 0.5);
    var dust = smooth(0.1, 0.46, turned(qx * 2.6 + 50, qy * 2.6, qz * 2.6, 4, 0)) * smooth(0.1, 0.6, lum + band * 0.3);
    var s = x * SUN[0] + y * SUN[1] + z * SUN[2];
    var sunHaze = s > 0 ? s * s * s * s * s * s : 0;

    // deep space, never quite black: a blue-violet floor that lifts toward the band
    var r = 0.012 + glow * 0.028 + band * 0.036;
    var gn = 0.014 + glow * 0.022 + band * 0.03;
    var bl = 0.038 + glow * 0.058 + band * 0.05;
    // the gas: magenta where hue is low, a cold blue where it is high
    var gr0 = 0.47 * (1 - hue) + 0.11 * hue;
    var gg = 0.095 * (1 - hue) + 0.2 * hue;
    var gb = 0.43 * (1 - hue) + 0.6 * hue;
    var L = lum * lum * (0.42 + 0.48 * glow);
    r += gr0 * L;
    gn += gg * L;
    bl += gb * L;
    gn += teal * L * 0.32;
    bl += teal * L * 0.24;
    // threads glow brighter and pinker
    r += fil * (0.3 * (1 - hue) + 0.13);
    gn += fil * (0.12 + 0.17 * hue);
    bl += fil * 0.32;
    // the knots are the hottest gas: rose on the magenta side, ice on the blue
    if (knot > 0.01) {
      r += knot * (0.3 * (1 - hue) + 0.07);
      gn += knot * (0.1 + 0.13 * hue);
      bl += knot * (0.16 + 0.13 * hue);
    }
    // warm toward the sun
    r += sunHaze * 0.34;
    gn += sunHaze * 0.17;
    bl += sunHaze * 0.05;
    var eat = (1 - dust * 0.78) * 0.84;
    r *= eat;
    gn *= eat;
    bl *= eat;
    r = r / (1 + r * 0.5);
    gn = gn / (1 + gn * 0.5);
    bl = bl / (1 + bl * 0.5);
    put(out, o, r, gn, bl, 1, dither);
  }

  /** One face of the sky. `starry` also paints the faint unresolved stars into it. */
  function nebulaJob(face, size, starry) {
    var grid = new Float32Array((GN + 1) * (GN + 1) * GF);
    var have = -1;
    var g = new Float32Array(GF);
    var rand = new Rand(77 + face * 131);
    var job = new Job(size, size, function (x, y, out, o) {
      var fy = ((y + 0.5) / size) * GN;
      var gy = Math.min(GN - 1, Math.floor(fy));
      while (have < gy + 1) {
        have++;
        nebulaGridRow(face, have, grid);
      }
      var fx = ((x + 0.5) / size) * GN;
      var gx = Math.min(GN - 1, Math.floor(fx));
      fx -= gx;
      fy -= gy;
      var i0 = (gy * (GN + 1) + gx) * GF;
      var i1 = i0 + (GN + 1) * GF;
      for (var k = 0; k < GF; k++) {
        var a = grid[i0 + k] + (grid[i0 + GF + k] - grid[i0 + k]) * fx;
        var c = grid[i1 + k] + (grid[i1 + GF + k] - grid[i1 + k]) * fx;
        g[k] = a + (c - a) * fy;
      }
      faceDir(face, x, y, size, tmp);
      nebula(tmp[0], tmp[1], tmp[2], g, out, o, rand.next() - 0.5);
    });
    if (starry) {
      job.after = function (bytes) {
        starDust(face, size, bytes);
      };
    }
    return job;
  }

  // Open clusters: [direction, spread, stars]. Near the lines the loop flies along.
  var CLUSTERS = [[norm3([-0.18, 0.3, 0.93]), 0.05, 130], [norm3([0.75, 0.42, 0.2]), 0.08, 150],
    [norm3([-0.55, 0.12, -0.82]), 0.06, 130], [norm3([0.2, 0.34, -0.9]), 0.035, 90]];

  /**
   * Thousands of faint stars painted straight into the sky's texels: they cost the frame nothing,
   * where each star point costs a vertex and a sprite. Denser along the band, tight in the clusters.
   */
  function starDust(face, size, out) {
    var rand = new Rand(9001 + face * 77);
    var d = [0, 0, 0];
    function splat(px, py, c, v) {
      var x0 = Math.floor(px - 0.5);
      var y0 = Math.floor(py - 0.5);
      for (var j = 0; j < 2; j++) {
        for (var i = 0; i < 2; i++) {
          var x = x0 + i;
          var y = y0 + j;
          if (x < 0 || y < 0 || x >= size || y >= size) {
            continue;
          }
          var w = (1 - Math.abs(px - 0.5 - x)) * (1 - Math.abs(py - 0.5 - y)) * v;
          var o = (y * size + x) * 4;
          out[o] = Math.min(255, out[o] + c[0] * w);
          out[o + 1] = Math.min(255, out[o + 1] + c[1] * w);
          out[o + 2] = Math.min(255, out[o + 2] + c[2] * w);
        }
      }
    }
    var n = Math.round(size * size * 0.012);
    for (var i = 0; i < n; i++) {
      var px = rand.next() * size;
      var py = rand.next() * size;
      faceDir(face, px - 0.5, py - 0.5, size, d);
      var b = d[0] * BAND[0] + d[1] * BAND[1] + d[2] * BAND[2];
      var u = (2 * px) / size - 1;
      var v = (2 * py) / size - 1;
      var area = 1 / Math.pow(1 + u * u + v * v, 1.5);   // texels near a corner cover less sky
      var m = rand.next();
      var c = STAR_COLS[Math.floor(Math.pow(rand.next(), 1.9) * STAR_COLS.length)];
      if (rand.next() > area * (0.16 + 0.84 * Math.exp(-b * b * 16))) {
        continue;
      }
      splat(px, py, c, 0.1 + 0.5 * m * m * m * m);
    }
    for (var k = 0; k < CLUSTERS.length; k++) {
      var cl = CLUSTERS[k];
      var cr = new Rand(300 + k);
      for (var q = 0; q < cl[2]; q++) {
        var rr = cl[1] * Math.pow(cr.next(), 0.9) * 1.6;
        var an = cr.next() * 6.2832;
        var an2 = cr.next() * 6.2832;
        var p = norm3([cl[0][0] + rr * Math.cos(an), cl[0][1] + rr * Math.sin(an) * Math.cos(an2),
          cl[0][2] + rr * Math.sin(an) * Math.sin(an2)]);
        var br = 0.22 + 0.75 * Math.pow(cr.next(), 3);
        var col = STAR_COLS[cr.next() < 0.75 ? 0 : 5];
        if (toFace(face, p, size)) {
          splat(faceXY[0], faceXY[1], col, br);
        }
      }
    }
  }

  var faceXY = [0, 0];

  /** Texel position of a direction on a face, into faceXY; false if it is on another face. */
  function toFace(f, p, size) {
    var ax = Math.abs(p[0]);
    var ay = Math.abs(p[1]);
    var az = Math.abs(p[2]);
    var u;
    var v;
    if (ax >= ay && ax >= az) {
      if ((p[0] > 0 ? 0 : 1) !== f) {
        return false;
      }
      u = (f === 0 ? -p[2] : p[2]) / ax;
      v = -p[1] / ax;
    } else if (ay >= az) {
      if ((p[1] > 0 ? 2 : 3) !== f) {
        return false;
      }
      u = p[0] / ay;
      v = (f === 2 ? p[2] : -p[2]) / ay;
    } else {
      if ((p[2] > 0 ? 4 : 5) !== f) {
        return false;
      }
      u = (f === 4 ? p[0] : -p[0]) / az;
      v = -p[1] / az;
    }
    faceXY[0] = (u + 1) * 0.5 * size;
    faceXY[1] = (v + 1) * 0.5 * size;
    return true;
  }

  /* ---------------- stars ---------------- */

  var STAR_COLS = [[140, 170, 255], [190, 210, 255], [246, 247, 255], [255, 240, 224], [255, 220, 165],
    [255, 188, 120], [255, 146, 96]];

  /**
   * Star points: 20 bytes each - direction float32 x3 | size/16, twinkle phase, flare, 0 | rgb,
   * brightness. Denser along the band, like a galaxy seen edge-on. The faint ones are baked into the
   * sky (starDust); these are the ones that twinkle, and only the few brightest get the flare - when
   * every tenth star had one, the sky was a repeat pattern of little crosses.
   */
  function stars(count) {
    var r = new Rand(4242);
    var buf = new ArrayBuffer(count * 20);
    var f = new Float32Array(buf);
    var u = new Uint8Array(buf);
    var n = 0;
    var guard = 0;
    while (n < count && guard++ < count * 20) {
      var z = r.next() * 2 - 1;
      var t = r.next() * Math.PI * 2;
      var q = Math.sqrt(1 - z * z);
      var x = q * Math.cos(t);
      var y = q * Math.sin(t);
      var b = x * BAND[0] + z * BAND[1] + y * BAND[2];
      var keep = 0.28 + 0.72 * Math.exp(-b * b * 14);
      if (r.next() > keep) {
        continue;
      }
      var o = n * 5;
      f[o] = x;
      f[o + 1] = z;
      f[o + 2] = y;
      var m = r.next();
      var bright = Math.pow(m, 7);
      var size = 1.6 + bright * 4.2;
      var flare = m > 0.976 ? 1 : 0;
      if (flare) {
        size = 11 + (m - 0.976) / 0.024 * 20;
      }
      var uo = n * 20 + 12;
      u[uo] = Math.min(255, Math.round((size / 32) * 255));
      u[uo + 1] = Math.floor(r.next() * 255);
      u[uo + 2] = flare ? 255 : 0;
      u[uo + 3] = 0;
      var c = STAR_COLS[Math.floor(Math.pow(r.next(), 1.3) * STAR_COLS.length)];
      u[uo + 4] = c[0];
      u[uo + 5] = c[1];
      u[uo + 6] = c[2];
      u[uo + 7] = Math.round(255 * Math.min(1, 0.22 + 0.55 * m + bright));
      n++;
    }
    return { buf: buf, count: n };
  }

  /* ---------------- the lava planet ---------------- */

  /**
   * Equirectangular: rgb is the ground (and the colour of the lava where there is any), alpha the
   * lava's heat. Basalt and ash continents, molten lowlands with crust plates rafting on them, and
   * two scales of glowing rifts. The planet shader lights rgb by the sun and adds rgb x heat on the
   * night side, so a rift is a thin orange line by day and a glowing yellow-red web by night.
   */
  var wor = [0, 0];

  /** Cellular noise: distance to the nearest and second-nearest jittered point, in wor[0], wor[1]. */
  function worley(x, y, z) {
    var xi = Math.floor(x);
    var yi = Math.floor(y);
    var zi = Math.floor(z);
    var f1 = 9;
    var f2 = 9;
    for (var dz = -1; dz <= 1; dz++) {
      var cz = zi + dz;
      for (var dy = -1; dy <= 1; dy++) {
        var cy = yi + dy;
        for (var dx = -1; dx <= 1; dx++) {
          var cx = xi + dx;
          var h = P[P[P[cx & 255] + (cy & 255)] + (cz & 255)];
          var px = cx + 0.5 + 0.42 * V[h] - x;
          var py = cy + 0.5 + 0.42 * V[(h + 85) & 255] - y;
          var pz = cz + 0.5 + 0.42 * V[(h + 170) & 255] - z;
          var dd = px * px + py * py + pz * pz;
          if (dd < f1) {
            f2 = f1;
            f1 = dd;
          } else if (dd < f2) {
            f2 = dd;
          }
        }
      }
    }
    wor[0] = Math.sqrt(f1);
    wor[1] = Math.sqrt(f2);
  }

  /**
   * Equirectangular: rgb is the ground (and the colour of the lava where there is any), alpha the
   * lava's heat. A crust of basalt plates (cellular noise, warped so the seams wander), the seams
   * glowing where the ground is active and closed where it is not; fine rifts and a few lava lakes
   * in the active regions; ash and sulphur on the cold high ground. The planet shader lights rgb
   * by the sun and adds rgb x heat on the night side: thin orange lines by day, a glowing web by night.
   */
  function planetJob(w, h) {
    return new Job(w, h, function (px, py, out, o) {
      var lon = ((px + 0.5) / w) * Math.PI * 2;
      var lat = (0.5 - (py + 0.5) / h) * Math.PI;
      var cl = Math.cos(lat);
      var x = cl * Math.cos(lon);
      var y = Math.sin(lat);
      var z = cl * Math.sin(lon);
      var act = smooth(-0.3, 0.5, fbm(x * 1.3 + 4, y * 1.3, z * 1.3, 4));
      var wx = n3(x * 2.4 + 1, y * 2.4, z * 2.4) + 0.3 * n3(x * 9, y * 9 + 2, z * 9);
      var wy = n3(x * 2.4, y * 2.4 + 5, z * 2.4) + 0.3 * n3(x * 9 + 4, y * 9, z * 9);
      var wz = n3(x * 2.4, y * 2.4, z * 2.4 - 8) + 0.3 * n3(x * 9, y * 9, z * 9 - 3);
      worley(x * 7 + wx * 0.9, y * 7 + wy * 0.9, z * 7 + wz * 0.9);
      var edge = wor[1] - wor[0];
      var seamW = 0.02 + 0.13 * act;
      var seam = (1 - smooth(0, seamW, edge)) * smooth(0.04, 0.55, act);
      var rough = fbm(x * 9 + 5, y * 9, z * 9, 3);
      var ash = smooth(0.0, 0.45, fbm(x * 2.2 - 3, y * 2.2, z * 2.2, 4) - act * 0.4);
      var r = 0.07 + 0.2 * ash + rough * 0.025;
      var g = 0.056 + 0.16 * ash + rough * 0.02;
      var b = 0.052 + 0.125 * ash + rough * 0.018;
      var sul = smooth(0.3, 0.6, fbm(x * 3.3 - 8, y * 3.3, z * 3.3, 3)) * ash;
      r += sul * 0.1;
      g += sul * 0.08;
      // plates near a live seam are darker (cooled, cracked edges)
      var lip = smooth(seamW * 3.5, seamW, edge) * smooth(0.04, 0.55, act) * (1 - seam);
      r *= 1 - lip * 0.5;
      g *= 1 - lip * 0.5;
      b *= 1 - lip * 0.5;
      var river = smooth(0.978, 0.996, ridge(x * 2.3 + wx * 0.7, y * 2.3 + wy * 0.7, z * 2.3 + wz * 0.7))
        * (0.35 + 0.65 * act);
      var fine = smooth(0.955, 0.993, ridge(x * 13 + wx, y * 13 - wz, z * 13 + wy)) * smooth(0.3, 0.8, act);
      var lake = smooth(0.93, 0.98, act + fbm(x * 5, y * 5 + 2, z * 5, 3) * 0.22);
      var crust = smooth(-0.05, 0.25, fbm(x * 16, y * 16 + 3, z * 16, 2));
      var heat = Math.max(seam * (0.45 + 0.55 * act), river * 0.6, fine * 0.65, lake * (1 - crust * 0.75));
      heat = Math.max(heat, act * act * act * 0.14 * (1 - edge * 3));
      heat = clamp01(heat);
      var hot = heat * heat;
      var lr = 0.85 + 0.15 * hot;
      var lg = 0.16 + 0.64 * hot;
      var lb = 0.03 + 0.32 * hot * hot;
      var k = smooth(0.0, 0.4, heat);
      r = r + (lr - r) * k;
      g = g + (lg - g) * k;
      b = b + (lb - b) * k;
      put(out, o, r, g, b, heat, 0);
    });
  }

  /* ---------------- the moon ---------------- */

  function moonJob(w, h) {
    var rr = new Rand(99);
    var craters = [];
    for (var i = 0; i < 70; i++) {
      var z0 = rr.next() * 2 - 1;
      var t0 = rr.next() * Math.PI * 2;
      var q0 = Math.sqrt(1 - z0 * z0);
      var size = 0.03 + Math.pow(rr.next(), 3) * 0.22;
      craters.push([q0 * Math.cos(t0), z0, q0 * Math.sin(t0), Math.cos(size), size]);
    }
    return new Job(w, h, function (px, py, out, o) {
      var lon = ((px + 0.5) / w) * Math.PI * 2;
      var lat = (0.5 - (py + 0.5) / h) * Math.PI;
      var cl = Math.cos(lat);
      var x = cl * Math.cos(lon);
      var y = Math.sin(lat);
      var z = cl * Math.sin(lon);
      var maria = smooth(0.05, 0.3, fbm(x * 1.7, y * 1.7, z * 1.7, 4));
      var v = 0.5 - maria * 0.2 + fbm(x * 9, y * 9, z * 9, 3) * 0.08;
      for (var c = 0; c < craters.length; c++) {
        var cr = craters[c];
        var dd = x * cr[0] + y * cr[1] + z * cr[2];
        if (dd < cr[3] - 0.02) {
          continue;
        }
        var ang = Math.acos(Math.min(1, dd)) / cr[4];
        if (ang < 1.25) {
          v += ang < 0.85 ? -0.08 * (1 - ang * 0.6) : 0.12 * (1 - Math.abs(ang - 1.0) * 4);
        }
      }
      v = clamp01(v);
      put(out, o, v * 0.98, v * 0.93, v * 0.88, 0, 0);
    });
  }

  /* ---------------- the ring ---------------- */

  /** A 512 x 1 strip, inner edge to outer: dusty bands, gaps, a bright outer ringlet. */
  /**
   * The planet's ring across its width, inner edge to outer: a thin flat sheet of ice and dust. Many
   * bands of every width and only slightly different, in a slow swell of density, with one clear gap.
   * (Regular bands with round edges looked like a bundle of ropes.)
   */
  function ringBytes() {
    var w = 1024;
    var out = new Uint8Array(w * 4);
    var r = new Rand(77);
    var band = new Float32Array(w);
    var i = 0;
    while (i < w) {
      // mostly hairlines, now and then a broad quiet stretch
      var len = 2 + Math.floor(Math.pow(r.next(), 3) * 44);
      var v = r.next() - 0.5;
      for (var j = 0; j < len && i < w; j++) {
        band[i++] = v;
      }
    }
    for (i = 0; i < w; i++) {
      var t = i / (w - 1);
      var b = (band[Math.max(0, i - 1)] + band[i] * 2 + band[Math.min(w - 1, i + 1)]) / 4;
      var swell = n3(t * 5.3, 0.5, 0.5) * 0.16 + n3(t * 17, 2.5, 0.5) * 0.1;
      // thin and see-through inside, dense in the middle, a fainter outer ring past the gap
      var dens = 0.5 * Math.pow(smooth(0, 0.34, t), 1.6) + 0.1 * smooth(0.36, 0.44, t);
      if (t > 0.735) {
        dens = 0.4 * (1 - 0.35 * smooth(0.8, 1, t));
      }
      var a = dens * (1 + b * 0.62 + swell);
      a *= 1 - 0.97 * smooth(0.68, 0.69, t) * (1 - smooth(0.735, 0.745, t));    // the gap
      a *= 1 - smooth(0.975, 1, t);
      // sand near the planet, going to grey ice outside
      var ice = smooth(0.1, 0.9, t);
      var lum = 0.94 + b * 0.16 + swell * 0.3;
      put(out, i * 4, (0.72 - 0.16 * ice) * lum, (0.6 - 0.03 * ice) * lum, (0.5 + 0.12 * ice) * lum, clamp01(a), 0);
    }
    return { w: w, h: 1, bytes: out };
  }

  /* ---------------- rock ---------------- */

  /** 128 x 128, tileable, the same four things as the plating: craters and pits, for the asteroids. */
  function rockBytes() {
    var S = 128;
    var hgt = new Float32Array(S * S);
    var out = new Uint8Array(S * S * 4);
    var r = new Rand(9090);
    var i;
    for (i = 0; i < 46; i++) {
      var big = i < 7;
      var cx = r.next() * S;
      var cy = r.next() * S;
      var rad = big ? 13 + r.next() * 11 : 3.5 + r.next() * 5;
      var deep = rad * (0.24 + 0.16 * r.next());
      var reach = Math.ceil(rad * 1.5);
      for (var y = -reach; y <= reach; y++) {
        for (var x = -reach; x <= reach; x++) {
          var d = Math.sqrt(x * x + y * y) / rad;
          if (d < 1.5) {
            // a bowl, a raised lip, and a skirt running out to nothing
            var h = d < 1 ? (d * d - 0.72) : 0.28 * (1 - (d - 1) / 0.5) * (1 - (d - 1) / 0.5);
            hgt[((Math.floor(cy + y) + S) % S) * S + ((Math.floor(cx + x) + S) % S)] += h * deep;
          }
        }
      }
    }
    for (i = 0; i < S * S; i++) {
      var px = i % S;
      var py = (i / S) | 0;
      var row = py * S;
      var dx = hgt[row + ((px + 1) % S)] - hgt[row + ((px + S - 1) % S)];
      var dy = hgt[((py + 1) % S) * S + px] - hgt[((py + S - 1) % S) * S + px];
      var g = n3((px / S) * 8, (py / S) * 8, 0.5) * 0.09 + n3((px / S) * 32, (py / S) * 32, 0.5) * 0.05;
      out[i * 4] = clamp01(0.5 + g + Math.max(-0.2, Math.min(0.1, hgt[i] * 0.045))) * 255;
      out[i * 4 + 1] = 20;
      out[i * 4 + 2] = clamp01(0.5 - dx * 0.2) * 255;
      out[i * 4 + 3] = clamp01(0.5 - dy * 0.2) * 255;
    }
    return { w: S, h: S, bytes: out };
  }

  /* ---------------- hull plating ---------------- */

  /**
   * 256 x 256, tileable. Four things in one fetch: r the paint (mean ~0.5, the shader doubles it),
   * g how much of the sun's highlight the plate gives back, and ba the slope of the surface along u
   * and v. The shader lights that slope with the sun's direction, so every seam, hatch and vent has a
   * lit lip and a shadowed one that swap over as the ship rolls. Plates are big on purpose, and
   * nothing on them is finer than about three pixels at half resolution: anything smaller is noise.
   */
  function panelBytes() {
    var S = 256;
    var alb = new Float32Array(S * S);
    var spc = new Float32Array(S * S);
    var hgt = new Float32Array(S * S);
    var r = new Rand(31337);
    var i;
    function rect(arr, x0, y0, w, h, v, add) {
      for (var y = y0; y < y0 + h; y++) {
        var row = ((y + S) % S) * S;
        for (var x = x0; x < x0 + w; x++) {
          var k = row + ((x + S) % S);
          arr[k] = add ? arr[k] + v : v;
        }
      }
    }
    function plate(x, y, w, h) {
      // one coat of paint: plates differ by a few percent. Any more, and at half resolution a hull
      // turns into pixel camouflage - the seams and the relief say "plates", not the brightness
      var shade = 0.485 + r.next() * 0.05;
      var tone = r.next();
      if (tone < 0.1) {
        shade = 0.44;       // a replaced plate here and there
      } else if (tone > 0.93) {
        shade = 0.55;
      }
      var level = r.next() * 0.9;
      rect(alb, x, y, w, h, shade);
      rect(spc, x, y, w, h, 0.38 + r.next() * 0.12);
      rect(hgt, x, y, w, h, level);
      // the seam: a dark groove, three texels so it is still a line two mip levels down
      rect(alb, x, y, w, 3, 0.27);
      rect(alb, x, y, 3, h, 0.27);
      rect(spc, x, y, w, 3, 0.1);
      rect(spc, x, y, 3, h, 0.1);
      rect(hgt, x, y, w, 3, level - 1.4);
      rect(hgt, x, y, 3, h, level - 1.4);
      var g = r.next();
      if (g < 0.16 && w > 40 && h > 40) {
        // a vent: two broad slots, not a comb of thin ones (which came out as checks)
        var vw = Math.min(34, w - 18);
        var vx = x + 9 + Math.floor(r.next() * (w - 17 - vw));
        for (var k = 0; k < 2; k++) {
          rect(alb, vx, y + 11 + k * 13, vw, 7, 0.3);
          rect(hgt, vx, y + 11 + k * 13, vw, 7, level - 1.3);
        }
      } else if (g < 0.44 && w > 34 && h > 34) {
        // a hatch, proud of the plate
        rect(hgt, x + 10, y + 10, w - 18, h - 18, level + 0.9);
      }
    }
    // Plates: split the tile recursively, so seams line up the way welded panels do.
    function split(x, y, w, h, depth) {
      if ((w < 80 && h < 80) || (depth > 1 && r.next() < 0.3)) {
        plate(x, y, w, h);
        return;
      }
      var cut;
      if (w > h * (0.7 + r.next() * 0.6)) {
        cut = Math.max(34, Math.min(w - 34, Math.round(w * (0.3 + r.next() * 0.4) / 4) * 4));
        split(x, y, cut, h, depth + 1);
        split(x + cut, y, w - cut, h, depth + 1);
      } else {
        cut = Math.max(34, Math.min(h - 34, Math.round(h * (0.3 + r.next() * 0.4) / 4) * 4));
        split(x, y, w, cut, depth + 1);
        split(x, y + cut, w, h - cut, depth + 1);
      }
    }
    split(0, 0, S, S, 0);
    var out = new Uint8Array(S * S * 4);
    for (i = 0; i < S * S; i++) {
      var px = i % S;
      var py = (i / S) | 0;
      var xm = py * S + ((px + S - 1) % S);
      var xp = py * S + ((px + 1) % S);
      var ym = ((py + S - 1) % S) * S + px;
      var yp = ((py + 1) % S) * S + px;
      // grime and long streaks, tiled by the period of the noise
      var gri = n3((px / S) * 8, (py / S) * 8, 0.5) * 0.026 + n3((px / S) * 32, (py / S) * 4, 1.5) * 0.014;
      var v = clamp01(alb[i] + gri);
      out[i * 4] = v * 255;
      out[i * 4 + 1] = clamp01(spc[i] + gri * 2) * 255;
      out[i * 4 + 2] = clamp01(0.5 + (hgt[xm] - hgt[xp]) * 0.24) * 255;
      out[i * 4 + 3] = clamp01(0.5 + (hgt[ym] - hgt[yp]) * 0.24) * 255;
    }
    return { w: S, h: S, bytes: out };
  }

  /* ---------------- the particle atlas ---------------- */

  // 512 x 512 in an 8 x 8 grid of 64 px cells; the sun takes a 2 x 2 block. The index is what space.js
  // asks for.
  var CELL = { BLOB: 0, CORE: 1, RING: 2, FLARE: 3, BOLT: 4, SPARK: 5, HEX: 6, GHOST: 7, STREAK: 8, TRAIL: 9,
    DUST: 10, SHOCK: 11, PLUME: 12, MUZZLE: 13, IMPACT: 14, FIRE: 16, SMOKE: 20, SUN: 24 };
  var ATLAS = 512;
  var ATLAS_CELLS = 25;

  function atlasBytes() {
    var S = ATLAS;
    var C = 64;
    var out = new Uint8Array(S * S * 4);
    function cell(idx, fn, span) {
      var n = C * (span || 1);
      var cx = (idx % 8) * C;
      var cy = ((idx / 8) | 0) * C;
      for (var y = 0; y < n; y++) {
        for (var x = 0; x < n; x++) {
          // -1..1 across the cell, with a 2 px empty border so filtering never bleeds
          var u = ((x + 0.5) / n) * 2 - 1;
          var v = ((y + 0.5) / n) * 2 - 1;
          var res = fn(u * 1.07, v * 1.07);
          var o = ((cy + y) * S + cx + x) * 4;
          out[o] = res[0] * 255;
          out[o + 1] = res[1] * 255;
          out[o + 2] = res[2] * 255;
          out[o + 3] = clamp01(res[3]) * 255;
        }
      }
    }
    var px = [1, 1, 1, 0];
    function white(a) {
      px[0] = 1; px[1] = 1; px[2] = 1; px[3] = a;
      return px;
    }
    cell(CELL.BLOB, function (u, v) {
      var d2 = u * u + v * v;
      return white(d2 >= 1 ? 0 : Math.exp(-d2 * 4.2) * (1 - d2));
    });
    cell(CELL.CORE, function (u, v) {
      var d2 = u * u + v * v;
      return white(d2 >= 1 ? 0 : (Math.exp(-d2 * 18) * 0.85 + Math.exp(-d2 * 3.5) * 0.35) * (1 - d2));
    });
    cell(CELL.RING, function (u, v) {
      var d = Math.sqrt(u * u + v * v);
      return white(d >= 1 ? 0 : Math.exp(-(d - 0.78) * (d - 0.78) * 90) * (1 - d) * 4);
    });
    cell(CELL.FLARE, function (u, v) {
      var d2 = u * u + v * v;
      if (d2 >= 1) {
        return white(0);
      }
      var core = Math.exp(-d2 * 30);
      var halo = Math.exp(-d2 * 6) * 0.3;
      var sx = Math.exp(-v * v * 900) * (1 - Math.abs(u)) * 0.9;
      var sy = Math.exp(-u * u * 900) * (1 - Math.abs(v)) * 0.9;
      return white(Math.min(1, core + halo + sx + sy) * (1 - d2 * 0.5));
    });
    cell(CELL.BOLT, function (u, v) {
      // a capsule along u: hot thin core, soft sheath, rounded ends
      var ax = Math.max(0, Math.abs(u) - 0.55) / 0.45;
      var d2 = ax * ax + v * v;
      return white(d2 >= 1 ? 0 : Math.exp(-d2 * 9) * 0.6 + Math.exp(-d2 * 60) * 0.6);
    });
    cell(CELL.SPARK, function (u, v) {
      var d2 = u * u * 0.6 + v * v * 14;
      return white(d2 >= 1 ? 0 : Math.exp(-d2 * 4));
    });
    cell(CELL.HEX, function (u, v) {
      // a hexagonal cell edge, tiled by the shield shader
      var x = Math.abs(u);
      var y = Math.abs(v);
      var h = Math.max(x * 0.866 + y * 0.5, y);
      var e = Math.exp(-(h - 0.86) * (h - 0.86) * 300);
      return white(clamp01(e * 1.2 + 0.08));
    });
    cell(CELL.GHOST, function (u, v) {
      var x = Math.abs(u);
      var y = Math.abs(v);
      var h = Math.max(x * 0.866 + y * 0.5, y);
      var a = h > 0.9 ? 0 : 0.35 + 0.65 * smooth(0.55, 0.88, h);
      return white(a * (1 - smooth(0.86, 0.9, h)));
    });
    cell(CELL.STREAK, function (u, v) {
      return white(Math.exp(-v * v * 160) * Math.exp(-u * u * 2.2) * (1 - u * u));
    });
    cell(CELL.TRAIL, function (u, v) {
      return white(Math.exp(-v * v * 7) * (1 - v * v));
    });
    cell(CELL.DUST, function (u, v) {
      var d2 = u * u + v * v;
      return white(d2 >= 1 ? 0 : Math.exp(-d2 * 10));
    });
    cell(CELL.SHOCK, function (u, v) {
      // a slice across a shock front, v = -1 inside .. 1 outside: a long wash behind a hard bright lip
      var n = 0.75 + 0.35 * n3(u * 3 + 5, v * 2.2, 8.8);
      var a = v > 0.72 ? smooth(0.98, 0.76, v) : Math.pow(clamp01((v + 1) / 1.72), 3.4);
      return white(a * (v > 0.5 ? 1 : n));
    });
    cell(CELL.PLUME, function (u, v) {
      // an exhaust along u: -1 at the nozzle, 1 at the tip. A white-hot throat, shock diamonds that
      // shrink as they go, a coloured sheath that frays at the edge.
      var t = (u + 1) * 0.5;
      if (t <= 0 || t >= 1) {
        return white(0);
      }
      var wide = 0.62 * (1 - t * 0.72) + 0.1 * Math.sin(Math.min(1, t * 4) * Math.PI);
      var q = Math.abs(v) / wide;
      var fray = n3(u * 5, v * 7, 2.2) * 0.3 * t;
      var sheath = Math.exp(-q * q * 2.4) * (1 - t) * clamp01(1.15 - q * 0.55 + fray);
      var beat = Math.pow(0.5 + 0.5 * Math.cos(t * 6.2832 * 4.2), 3);
      var dia = Math.exp(-q * q * (7 + 26 * (1 - beat))) * Math.pow(1 - t, 1.3);
      var hot = clamp01(dia * (0.35 + 0.9 * beat) + Math.exp(-t * 14) * Math.exp(-q * q * 3));
      px[0] = 0.55 + 0.45 * hot; px[1] = 0.7 + 0.3 * hot; px[2] = 1;
      px[3] = clamp01(sheath * 0.62 + hot);
      return px;
    });
    cell(CELL.MUZZLE, function (u, v) {
      // a gun's flash: six uneven petals round a white heart
      var d = Math.sqrt(u * u + v * v);
      if (d >= 1) {
        return white(0);
      }
      var an = Math.atan2(v, u);
      var pet = 0.5 + 0.5 * Math.cos(an * 6 + 0.6 * Math.sin(an * 2 + 1));
      var reach = 0.26 + 0.7 * pet * pet * (0.75 + 0.25 * Math.sin(an * 3 + 2));
      return white(clamp01(Math.exp(-d * d * 22) + smooth(reach, reach * 0.25, d) * (1 - d) * 0.95));
    });
    cell(CELL.IMPACT, function (u, v) {
      // where a bolt lands: a ragged splash of thin rays
      var d = Math.sqrt(u * u + v * v);
      if (d >= 1) {
        return white(0);
      }
      var an = Math.atan2(v, u);
      var ray = Math.pow(0.5 + 0.5 * Math.sin(an * 9 + 2.4 * Math.sin(an * 2)), 5) * (0.55 + 0.45 * Math.sin(an * 4 + 1));
      return white(clamp01(Math.exp(-d * d * 26) + ray * Math.pow(1 - d, 1.6) * 0.95 + Math.exp(-d * d * 5) * 0.16));
    });
    /*
     * Fire and smoke are drawn eaten away: the page raises a threshold as a puff ages (the fourth
     * texture byte, FX_FS) and only what is denser than it survives. So the alpha here is a density
     * field with real holes in it, a billow breaks up into scraps as it dies instead of fading like a
     * lamp, and four shapes, spun, look like dozens.
     */
    var pr = new Rand(41);
    var puffs = [];
    var k;
    for (k = 0; k < 8; k++) {
      // a cauliflower: a dozen and a half balls packed into the cell, biggest in the middle
      var set = [];
      for (var i = 0; i < 17; i++) {
        var an0 = i * 2.4 + pr.next();
        var rad = 0.62 * Math.sqrt(i / 17) * (0.8 + 0.35 * pr.next());
        set.push([Math.cos(an0) * rad, Math.sin(an0) * rad, 0.4 - 0.26 * (i / 17) + 0.08 * pr.next()]);
      }
      puffs.push(set);
    }
    var bn = [0, 0];

    /** Height of cluster k at (u, v), 0..1, with its slope left in bn. */
    function billow(u, v, k) {
      var ox = k * 7.3 + 3;
      var w1 = n3(u * 4 + ox, v * 4, 0.7);
      var w2 = n3(u * 4, v * 4 + ox, 4.7);
      var w3 = n3(u * 9 + ox, v * 9, 8.1);
      u += w1 * 0.1 + w3 * 0.035;
      v += w2 * 0.1 - w3 * 0.035;
      var best = 0;
      var set = puffs[k];
      bn[0] = 0;
      bn[1] = 0;
      for (var i = 0; i < set.length; i++) {
        var dx = u - set[i][0];
        var dy = v - set[i][1];
        var h2 = set[i][2] * set[i][2] - dx * dx - dy * dy;
        if (h2 > 0) {
          // nearer the middle sits higher, so the balls overlap like a heap and not like a net
          var h = Math.sqrt(h2) + 0.16 * (1 - Math.sqrt(set[i][0] * set[i][0] + set[i][1] * set[i][1]));
          if (h > best) {
            best = h;
            bn[0] = dx / set[i][2];
            bn[1] = dy / set[i][2];
          }
        }
      }
      var d = Math.sqrt(u * u + v * v);
      return clamp01((best * 1.9 + w3 * 0.1) * (1 - smooth(0.62, 1.0, d)));
    }
    function fire(u, v) {
      var D = billow(u, v, k);
      // the creases between the balls are cooler, their crowns hotter
      var h = clamp01(D * 1.15 - (bn[0] * bn[0] + bn[1] * bn[1]) * 0.42);
      px[0] = clamp01(0.36 + h * 1.35);
      px[1] = clamp01(0.03 + h * 0.18 + h * h * 0.95);
      px[2] = clamp01(h * h * h * 0.9);
      px[3] = smooth(0, 0.85, D);
      return px;
    }
    function smoke(u, v) {
      var D = billow(u, v, k + 4);
      var sh = clamp01(0.5 - bn[0] * 0.3 - bn[1] * 0.36 + (D - 0.5) * 0.3);
      px[0] = sh; px[1] = sh; px[2] = sh; px[3] = smooth(0, 0.8, D);
      return px;
    }
    for (k = 0; k < 4; k++) {
      cell(CELL.FIRE + k, fire);
      cell(CELL.SMOKE + k, smoke);
    }
    cell(CELL.SUN, function (u, v) {
      // disc, glare and starburst in one sprite: it was three, stacked, each a third of the screen high
      var d2 = u * u + v * v;
      if (d2 >= 1) {
        return white(0);
      }
      var d = Math.sqrt(d2);
      var an = Math.atan2(v, u);
      var ray = Math.pow(Math.abs(Math.cos(an * 3 + 0.3)), 60) * 0.5 + Math.pow(Math.abs(Math.cos(an * 2 - 0.5)), 90) * 0.35;
      var disc = smooth(0.17, 0.12, d);
      var glare = Math.exp(-d * 6.5) * 0.85 + Math.exp(-d2 * 3) * 0.16;
      var a = clamp01(disc + glare + ray * Math.pow(1 - d, 2.4)) * (1 - d2 * d2);
      px[0] = 1; px[1] = clamp01(0.62 + disc + glare * 0.7); px[2] = clamp01(0.34 + disc + glare * 0.8);
      px[3] = a;
      return px;
    }, 2);
    return { w: S, h: S, bytes: out, cell: CELL };
  }

  /** Byte UVs of a cell, inset 2 px: [u0, v0, u1, v1]. */
  function cellUV(idx) {
    var cx = (idx % 8) * 64;
    var cy = ((idx / 8) | 0) * 64;
    var n = idx === CELL.SUN ? 128 : 64;
    return [Math.round(((cx + 2) / ATLAS) * 255), Math.round(((cy + 2) / ATLAS) * 255),
      Math.round(((cx + n - 2) / ATLAS) * 255), Math.round(((cy + n - 2) / ATLAS) * 255)];
  }

  /**
   * The worker: this module's own source, and a loop that bakes what it is asked for and hands the
   * bytes back without copying them.
   */
  function workerSource() {
    return '"use strict";var Bake=(' + BakeFactory.toString() + ')();'
      + 'self.onmessage=function(e){var q=e.data;for(var i=0;i<q.length;i++){var t=performance.now();var j=q[i];'
      + 'var b=(j.kind==="sky"?Bake.nebulaJob(j.face,j.size,true):j.kind==="planet"?Bake.planetJob(j.size,j.size/2)'
      + ':Bake.moonJob(j.size,j.size/2)).finish(function(){return 0;});'
      + 'self.postMessage({kind:j.kind,face:j.face||0,size:j.size,bytes:b,ms:performance.now()-t},[b.buffer]);}};';
  }

  return {
    seed: seed,
    n3: n3,
    fbm: fbm,
    Rand: Rand,
    Job: Job,
    SUN: SUN,
    BAND: BAND,
    nebulaJob: nebulaJob,
    stars: stars,
    planetJob: planetJob,
    moonJob: moonJob,
    ringBytes: ringBytes,
    rockBytes: rockBytes,
    panelBytes: panelBytes,
    atlasBytes: atlasBytes,
    cellUV: cellUV,
    CELL: CELL,
    ATLAS_CELLS: ATLAS_CELLS,
    workerSource: workerSource
  };
}

var Bake = BakeFactory();

if (typeof module !== 'undefined') {
  module.exports = Bake;
}
