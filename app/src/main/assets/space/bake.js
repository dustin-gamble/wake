'use strict';

/**
 * Everything SPACE paints, computed in code and written as raw RGBA bytes: the nebula (a cube map),
 * the lava planet, the moon, the ring, the hull plating and the particle atlas. No image files, no
 * network. Pure functions over typed arrays, no DOM and no GL, so a texture can be previewed in
 * node and the work can be cut into slices (Job) that run a few milliseconds a frame.
 *
 * Every big texture is baked twice: a quick small pass so the first frame comes up in well under a
 * second on the tablet, then the full one, swapped in when it is done.
 */

var Bake = (function () {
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
   * A texture painted row by row. `fn(x, y, out, o)` writes 4 bytes at out[o]. step(ms) paints
   * whole rows until its budget is used; done tells when the last row is in.
   */
  function Job(w, h, fn) {
    this.w = w;
    this.h = h;
    this.fn = fn;
    this.bytes = new Uint8Array(w * h * 4);
    this.row = 0;
    this.done = false;
    this.ms = 0;
  }

  Job.prototype.step = function (budgetMs, now) {
    var t0 = now();
    var w = this.w;
    while (this.row < this.h) {
      var y = this.row;
      var o = y * w * 4;
      for (var x = 0; x < w; x++) {
        this.fn(x, y, this.bytes, o);
        o += 4;
      }
      this.row++;
      if (now() - t0 > budgetMs) {
        break;
      }
    }
    this.ms += now() - t0;
    if (this.row >= this.h) {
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
  var nebRand = new Rand(77);

  /**
   * The sky colour toward d. Layers, back to front: a deep blue-black; the band's unresolved
   * starlight; a big violet-magenta cloud warped into filaments; blue and teal veils; a warm haze
   * toward the sun; dark dust lanes cutting through all of it; and hot pink knots where the gas is
   * densest. Kept dark enough that bolts, engines and the planet's lava read over it.
   */
  function nebula(d, out, o, dither) {
    var x = d[0];
    var y = d[1];
    var z = d[2];
    var b = x * BAND[0] + y * BAND[1] + z * BAND[2];
    var band = Math.exp(-b * b * 7);
    var big = fbm(x * 0.8 + 1.3, y * 0.8, z * 0.8 - 2.1, 3);
    var wx = fbm(x * 1.4 + 3.1, y * 1.4, z * 1.4, 3);
    var wy = fbm(x * 1.4, y * 1.4 + 7.7, z * 1.4, 3);
    var wz = fbm(x * 1.4, y * 1.4, z * 1.4 - 5.2, 3);
    var qx = x * 2.1 + wx * 1.15;
    var qy = y * 2.1 + wy * 1.15;
    var qz = z * 2.1 + wz * 1.15;
    var dens = fbm(qx, qy, qz, 6) * 0.5 + 0.5;
    var lum = smooth(0.34, 0.86, dens + band * 0.2 + big * 0.3);
    var glow = smooth(-0.5, 0.7, big + band * 0.6);
    // Filaments: bright threads along the zero lines of a second warped field, only inside gas.
    var fr = 1 - Math.abs(fbm(qx * 2.2 + 9, qy * 2.2, qz * 2.2, 4));
    fr *= fr;
    fr *= fr;
    var fil = fr * fr * smooth(0.25, 0.7, dens + big * 0.2);
    var hue = smooth(-0.35, 0.35, fbm(x * 1.2 + 20, y * 1.2, z * 1.2, 3));
    var teal = smooth(0.15, 0.55, fbm(qx * 0.9 - 12, qy * 0.9 + 4, qz * 0.9, 3)) * (1 - hue * 0.5);
    var dust = smooth(0.12, 0.5, fbm(qx * 2.9 + 50, qy * 2.9, qz * 2.9, 5)) * smooth(0.1, 0.6, lum + band * 0.3);
    var s = x * SUN[0] + y * SUN[1] + z * SUN[2];
    var sunHaze = s > 0 ? s * s * s * s * s * s : 0;

    // deep space, never quite black: a blue-violet floor that lifts toward the band
    var r = 0.014 + glow * 0.03 + band * 0.04;
    var g = 0.014 + glow * 0.022 + band * 0.032;
    var bl = 0.04 + glow * 0.06 + band * 0.05;
    // the gas: magenta where hue is low, a cold blue where it is high
    var gr = 0.62 * (1 - hue) + 0.16 * hue;
    var gg = 0.1 * (1 - hue) + 0.2 * hue;
    var gb = 0.5 * (1 - hue) + 0.72 * hue;
    var L = lum * lum * (0.55 + 0.45 * glow);
    r += gr * L;
    g += gg * L;
    bl += gb * L;
    r += teal * L * 0.02;
    g += teal * L * 0.3;
    bl += teal * L * 0.22;
    // threads glow brighter and pinker
    r += fil * (0.5 * (1 - hue) + 0.25);
    g += fil * (0.18 + 0.22 * hue);
    bl += fil * 0.45;
    // warm toward the sun
    r += sunHaze * 0.34;
    g += sunHaze * 0.17;
    bl += sunHaze * 0.05;
    var eat = 1 - dust * 0.72;
    r *= eat;
    g *= eat;
    bl *= eat;
    r = r / (1 + r * 0.5);
    g = g / (1 + g * 0.5);
    bl = bl / (1 + bl * 0.5);
    put(out, o, r, g, bl, 1, dither);
  }

  function nebulaJob(face, size) {
    return new Job(size, size, function (x, y, out, o) {
      faceDir(face, x, y, size, tmp);
      nebula(tmp, out, o, nebRand.next() - 0.5);
    });
  }

  /* ---------------- stars ---------------- */

  var STAR_COLS = [[155, 176, 255], [202, 216, 255], [248, 247, 255], [255, 244, 234], [255, 229, 186],
    [255, 205, 150], [255, 170, 120]];

  /**
   * Star points: 20 bytes each - direction float32 x3 | size/16, twinkle phase, flare, 0 | rgb,
   * brightness. Denser along the band, like a galaxy seen edge-on. A few bright ones get the flare.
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
      var size = 1.0 + bright * 4.5;
      var flare = bright > 0.5 ? 1 : 0;
      if (flare) {
        size = 9 + bright * 13;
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
  function ringBytes() {
    var w = 512;
    var out = new Uint8Array(w * 4);
    for (var i = 0; i < w; i++) {
      var t = i / (w - 1);
      var a = 0.35 + 0.25 * Math.sin(t * 61) * Math.sin(t * 23 + 1) + 0.2 * n3(t * 40, 0.5, 0.5);
      a *= smooth(0.0, 0.08, t) * smooth(1.0, 0.9, t);
      if (t > 0.58 && t < 0.63) {
        a *= 0.08;   // the big gap
      }
      if (t > 0.86 && t < 0.92) {
        a = Math.max(a, 0.75 * (1 - Math.abs(t - 0.89) / 0.03));
      }
      a = clamp01(a);
      var warm = 0.5 + 0.5 * n3(t * 12, 3.3, 1.1);
      put(out, i * 4, 0.62 + 0.18 * warm, 0.52 + 0.1 * warm, 0.44, a, 0);
    }
    return { w: w, h: 1, bytes: out };
  }

  /* ---------------- hull plating ---------------- */

  /**
   * 256 x 256, tileable, mean ~0.5 (the ship shader doubles it): plates of several sizes, each its
   * own shade, dark seams, a light edge on the sunward lip, rivet rows, vents and the odd hatch.
   */
  function panelBytes() {
    var S = 256;
    var px = new Float32Array(S * S);
    var r = new Rand(31337);
    var i;
    for (i = 0; i < S * S; i++) {
      px[i] = 0.5;
    }
    function rect(x0, y0, w, h, v) {
      for (var y = y0; y < y0 + h; y++) {
        for (var x = x0; x < x0 + w; x++) {
          px[((y + S) % S) * S + ((x + S) % S)] = v;
        }
      }
    }
    function add(x0, y0, w, h, v) {
      for (var y = y0; y < y0 + h; y++) {
        for (var x = x0; x < x0 + w; x++) {
          px[((y + S) % S) * S + ((x + S) % S)] += v;
        }
      }
    }
    // Plates: split the tile recursively, so seams line up the way welded panels do.
    function split(x, y, w, h, depth) {
      if (depth > 4 || (w < 40 && h < 40) || (depth > 1 && r.next() < 0.22)) {
        var shade = 0.44 + r.next() * 0.13;
        rect(x, y, w, h, shade);
        // seams
        add(x, y, w, 1, -0.2);
        add(x, y, 1, h, -0.2);
        add(x, y + 1, w, 1, 0.05);
        add(x + 1, y, 1, h, 0.05);
        // rivets along long plates
        if (w > 36 && r.next() < 0.6) {
          for (var rx = x + 4; rx < x + w - 3; rx += 6) {
            add(rx, y + 3, 1, 1, -0.12);
            add(rx, y + h - 4, 1, 1, -0.12);
          }
        }
        // vents and hatches
        var g = r.next();
        if (g < 0.18 && w > 22 && h > 18) {
          var vx = x + 5 + Math.floor(r.next() * (w - 20));
          var vy = y + 5 + Math.floor(r.next() * (h - 14));
          for (var k = 0; k < 4; k++) {
            add(vx, vy + k * 2, 12, 1, -0.16);
          }
        } else if (g < 0.3 && w > 26 && h > 26) {
          var hx = x + 6;
          var hy = y + 6;
          add(hx, hy, w - 12, 1, -0.13);
          add(hx, hy + h - 13, w - 12, 1, -0.13);
          add(hx, hy, 1, h - 12, -0.13);
          add(hx + w - 13, hy, 1, h - 12, -0.13);
          add(hx + 1, hy + 1, w - 14, h - 14, 0.03);
        }
        return;
      }
      if (w > h * (0.7 + r.next() * 0.6)) {
        var cut = Math.max(8, Math.min(w - 8, Math.round(w * (0.3 + r.next() * 0.4) / 4) * 4));
        split(x, y, cut, h, depth + 1);
        split(x + cut, y, w - cut, h, depth + 1);
      } else {
        var cuty = Math.max(8, Math.min(h - 8, Math.round(h * (0.3 + r.next() * 0.4) / 4) * 4));
        split(x, y, w, cuty, depth + 1);
        split(x, y + cuty, w, h - cuty, depth + 1);
      }
    }
    split(0, 0, S, S, 0);
    // A whisper of grime so big plates are not flat.
    var out = new Uint8Array(S * S * 4);
    for (i = 0; i < S * S; i++) {
      var x = i % S;
      var y = (i / S) | 0;
      var gr = n3((x / S) * 8, (y / S) * 8, 0.5) * 0.025 + n3((x / S) * 32, (y / S) * 32, 1.5) * 0.012;
      var v = clamp01(px[i] + gr);
      out[i * 4] = v * 255;
      out[i * 4 + 1] = v * 255;
      out[i * 4 + 2] = v * 255;
      out[i * 4 + 3] = 255;
    }
    return { w: S, h: S, bytes: out };
  }

  /* ---------------- the particle atlas ---------------- */

  // 256 x 256 in a 4 x 4 grid of 64 px cells. The index is what space.js asks for.
  var CELL = { BLOB: 0, CORE: 1, RING: 2, FLARE: 3, BOLT: 4, FIRE: 5, SMOKE: 6, SPARK: 7, HEX: 8,
    GHOST: 9, STREAK: 10, SHARD: 11, TRAIL: 12, DUST: 13 };

  function atlasBytes() {
    var S = 256;
    var C = 64;
    var out = new Uint8Array(S * S * 4);
    var r = new Rand(555);
    function cell(idx, fn) {
      var cx = (idx % 4) * C;
      var cy = ((idx / 4) | 0) * C;
      for (var y = 0; y < C; y++) {
        for (var x = 0; x < C; x++) {
          // -1..1 across the cell, with a 2 px empty border so filtering never bleeds
          var u = ((x + 0.5) / C) * 2 - 1;
          var v = ((y + 0.5) / C) * 2 - 1;
          var res = fn(u * 1.07, v * 1.07, x, y);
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
    cell(CELL.FIRE, function (u, v) {
      var d = Math.sqrt(u * u + v * v);
      var n = fbm(u * 2.6 + 3, v * 2.6, 0.7, 4);
      var edge = 1 - smooth(0.45, 1.0, d + n * 0.35);
      var lum = clamp01(0.7 + n * 0.6 - d * 0.25);
      px[0] = 1; px[1] = clamp01(0.75 + n * 0.5); px[2] = clamp01(0.55 + n * 0.4);
      px[3] = edge * (0.75 + 0.25 * lum);
      return px;
    });
    cell(CELL.SMOKE, function (u, v) {
      var d = Math.sqrt(u * u + v * v);
      var n = fbm(u * 2.2 - 7, v * 2.2, 3.3, 4);
      var edge = 1 - smooth(0.25, 1.0, d + n * 0.4);
      var shade = clamp01(0.7 + n * 0.5 - v * 0.2);
      px[0] = shade; px[1] = shade; px[2] = shade;
      px[3] = edge * 0.9;
      return px;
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
    cell(CELL.SHARD, function (u, v) {
      // an irregular plate: dark metal with a hot edge
      var ang = Math.atan2(v, u);
      var rad = 0.62 + 0.25 * Math.sin(ang * 3 + 1) + 0.12 * Math.sin(ang * 7);
      var d = Math.sqrt(u * u + v * v);
      if (d > rad) {
        return white(0);
      }
      var rim = smooth(rad - 0.18, rad, d);
      px[0] = 0.22 + rim * 0.78; px[1] = 0.2 + rim * 0.35; px[2] = 0.2 + rim * 0.1;
      px[3] = 1;
      return px;
    });
    cell(CELL.TRAIL, function (u, v) {
      return white(Math.exp(-v * v * 7) * (1 - v * v));
    });
    cell(CELL.DUST, function (u, v) {
      var d2 = u * u + v * v;
      return white(d2 >= 1 ? 0 : Math.exp(-d2 * 10));
    });
    void r;
    return { w: S, h: S, bytes: out, cell: CELL };
  }

  /** Byte UVs of a cell, inset 2 px: [u0, v0, u1, v1]. */
  function cellUV(idx) {
    var cx = (idx % 4) * 64;
    var cy = ((idx / 4) | 0) * 64;
    return [Math.round(((cx + 2) / 256) * 255), Math.round(((cy + 2) / 256) * 255),
      Math.round(((cx + 62) / 256) * 255), Math.round(((cy + 62) / 256) * 255)];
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
    panelBytes: panelBytes,
    atlasBytes: atlasBytes,
    cellUV: cellUV,
    CELL: CELL
  };
})();

if (typeof module !== 'undefined') {
  module.exports = Bake;
}
