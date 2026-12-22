'use strict';

/**
 * Every ship and the station, behind one small interface so detailed models can replace them.
 *
 *   Ships.get(kind) -> Model     kinds: 'player', 'raider', 'gunship', 'station'
 *   Ships.define(kind, model)    put a different model in place of the built-in one
 *
 * A Model is everything the renderer and the game need and nothing about how it was made:
 *
 *   mesh      { vbo, ibo, count } in R3's lit format (20 bytes a vertex, gl.js MeshBuilder)
 *   tris      triangles, for the frame budget
 *   radius    bounding sphere in model units (metres), for culling and hit sparks
 *   panel     hull-plating repeats per metre (0 = no plating texture)
 *   engines   [{ p:[x,y,z], r, col:[r,g,b] }]  glow sprites, flare and trails
 *   guns      [[x,y,z]]                         where bolts leave from
 *   lights    [{ p, col, blink, phase, size }]  running lights (sprites; blink 0 = steady)
 *   shield    [rx, ry, rz] or null              the bubble the shield shader draws
 *   spin      optional { mesh, tris, axis:'z', rate } a part drawn with its own rotation
 *
 * Model space: +z is the nose, +y up, +x the ship's LEFT (so (x, y, z) -> (left, up, forward) is
 * right-handed and maps onto the flight basis without a mirror).
 *
 * The rower will later supply GLB models. A loader then only has to produce this same object: its
 * accessors uploaded into the lit vertex layout (or a textured variant), the hardpoints read from
 * named nodes, and Ships.define(kind, model). Nothing else in the page looks inside a model.
 */

var Ships = (function () {
  var models = {};

  /* ---------------- building blocks (all convex, each wound away from its own centre) ---------------- */

  var PANEL = R3.MAT.PANEL;
  var METAL = R3.MAT.METAL;
  var PLAIN = R3.MAT.PLAIN;
  var GLASS = R3.MAT.GLASS;

  function cen(pts) {
    var x = 0;
    var y = 0;
    var z = 0;
    for (var i = 0; i < pts.length; i++) {
      x += pts[i][0];
      y += pts[i][1];
      z += pts[i][2];
    }
    return [x / pts.length, y / pts.length, z / pts.length];
  }

  function q4(mb, a, b, c, d, col, al, ce) {
    mb.quad(a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2], d[0], d[1], d[2], col, al,
      ce[0], ce[1], ce[2]);
  }

  /** Eight corners -> a closed six-sided block (a slab, a tapered wing, a skewed box). */
  // Corner order: 0..3 one end (around), 4..7 the other end (same order).
  function hexa(mb, k, col, al, cols) {
    var ce = cen(k);
    var c = cols || [col, col, col, col, col, col];
    q4(mb, k[0], k[1], k[2], k[3], c[0], al, ce);
    q4(mb, k[4], k[5], k[6], k[7], c[1], al, ce);
    q4(mb, k[0], k[1], k[5], k[4], c[2], al, ce);
    q4(mb, k[1], k[2], k[6], k[5], c[3], al, ce);
    q4(mb, k[2], k[3], k[7], k[6], c[4], al, ce);
    q4(mb, k[3], k[0], k[4], k[7], c[5], al, ce);
  }

  /** Axis-aligned box from its centre and half sizes. `skipBottom` drops the face against a hull. */
  function box(mb, cx, cy, cz, hx, hy, hz, col, al) {
    hexa(mb, [
      [cx - hx, cy - hy, cz - hz], [cx + hx, cy - hy, cz - hz], [cx + hx, cy + hy, cz - hz], [cx - hx, cy + hy, cz - hz],
      [cx - hx, cy - hy, cz + hz], [cx + hx, cy - hy, cz + hz], [cx + hx, cy + hy, cz + hz], [cx - hx, cy + hy, cz + hz]
    ], col, al);
  }

  /** A box along any frame: centre c, half-extent vectors ax, ay, az. */
  function obox(mb, c, ax, ay, az, col, al) {
    var k = [];
    var s = [[-1, -1, -1], [1, -1, -1], [1, 1, -1], [-1, 1, -1], [-1, -1, 1], [1, -1, 1], [1, 1, 1], [-1, 1, 1]];
    for (var i = 0; i < 8; i++) {
      k.push([c[0] + ax[0] * s[i][0] + ay[0] * s[i][1] + az[0] * s[i][2],
        c[1] + ax[1] * s[i][0] + ay[1] * s[i][1] + az[1] * s[i][2],
        c[2] + ax[2] * s[i][0] + ay[2] * s[i][1] + az[2] * s[i][2]]);
    }
    hexa(mb, k, col, al);
  }

  /**
   * Rings of points (same count, convex, in order around) joined into a hull. `colAt(i, k)` may
   * colour each quad; caps close the ends.
   */
  function loft(mb, rings, col, al, colAt, noCapA, noCapB, capCol) {
    var n = rings[0].length;
    for (var i = 0; i < rings.length - 1; i++) {
      var A = rings[i];
      var B = rings[i + 1];
      var ce = cen(A.concat(B));
      for (var k = 0; k < n; k++) {
        var k2 = (k + 1) % n;
        var c = colAt ? colAt(i, k) : col;
        q4(mb, A[k], A[k2], B[k2], B[k], c, al, ce);
      }
    }
    if (!noCapA) {
      cap(mb, rings[0], cen(rings[1]), capCol || col, al);
    }
    if (!noCapB) {
      cap(mb, rings[rings.length - 1], cen(rings[rings.length - 2]), capCol || col, al);
    }
  }

  function cap(mb, ring, inside, col, al) {
    var c = cen(ring);
    for (var k = 0; k < ring.length; k++) {
      var a = ring[k];
      var b = ring[(k + 1) % ring.length];
      mb.face(c[0], c[1], c[2], a[0], a[1], a[2], b[0], b[1], b[2], col, al, inside[0], inside[1], inside[2]);
    }
  }

  /** A ring of `n` points around the z axis at z, an ellipse w x h, rotated by `rot`, shifted by y. */
  function ringZ(z, w, h, n, y, rot) {
    var out = [];
    for (var i = 0; i < n; i++) {
      var a = (i / n) * Math.PI * 2 + (rot || 0);
      out.push([Math.cos(a) * w, (y || 0) + Math.sin(a) * h, z]);
    }
    return out;
  }

  /** A hexagonal section, flattened: the fighter look. Bottom narrower than top. */
  function hexZ(z, w, h, y) {
    return [[w, y, z], [w * 0.62, y + h, z], [-w * 0.62, y + h, z], [-w, y, z], [-w * 0.55, y - h * 0.8, z],
      [w * 0.55, y - h * 0.8, z]];
  }

  /** A tapered cylinder between two points. */
  function cyl(mb, p0, p1, r0, r1, n, col, al, colCapA, colCapB) {
    var dx = p1[0] - p0[0];
    var dy = p1[1] - p0[1];
    var dz = p1[2] - p0[2];
    var l = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
    var ax = [dx / l, dy / l, dz / l];
    var up = Math.abs(ax[1]) < 0.9 ? [0, 1, 0] : [1, 0, 0];
    var u = norm(cross(ax, up));
    var v = cross(ax, u);
    var A = [];
    var B = [];
    for (var i = 0; i < n; i++) {
      var a = (i / n) * Math.PI * 2;
      var ca = Math.cos(a);
      var sa = Math.sin(a);
      A.push([p0[0] + (u[0] * ca + v[0] * sa) * r0, p0[1] + (u[1] * ca + v[1] * sa) * r0, p0[2] + (u[2] * ca + v[2] * sa) * r0]);
      B.push([p1[0] + (u[0] * ca + v[0] * sa) * r1, p1[1] + (u[1] * ca + v[1] * sa) * r1, p1[2] + (u[2] * ca + v[2] * sa) * r1]);
    }
    var ce = cen(A.concat(B));
    for (var k = 0; k < n; k++) {
      var k2 = (k + 1) % n;
      q4(mb, A[k], A[k2], B[k2], B[k], col, al, ce);
    }
    if (colCapA) {
      cap(mb, A, ce, colCapA[0], colCapA[1]);
    }
    if (colCapB) {
      cap(mb, B, ce, colCapB[0], colCapB[1]);
    }
    return { A: A, B: B };
  }

  /** A flat quad lying on a surface, facing along normal n (windows, stripes, hatches). */
  function decal(mb, c, ux, uy, n, col, al) {
    var a = [c[0] - ux[0] - uy[0], c[1] - ux[1] - uy[1], c[2] - ux[2] - uy[2]];
    var b = [c[0] + ux[0] - uy[0], c[1] + ux[1] - uy[1], c[2] + ux[2] - uy[2]];
    var d = [c[0] + ux[0] + uy[0], c[1] + ux[1] + uy[1], c[2] + ux[2] + uy[2]];
    var e = [c[0] - ux[0] + uy[0], c[1] - ux[1] + uy[1], c[2] - ux[2] + uy[2]];
    q4(mb, a, b, d, e, col, al, [c[0] - n[0], c[1] - n[1], c[2] - n[2]]);
  }

  /**
   * A big plated block that reads from close up: panel texture, lit window runs on its long faces,
   * and bright trim along its long edges, so a face turned from the sun is still a named thing - a
   * dark slab you cannot name reads as a rendering fault. Centre c, half-extent vectors ax (long),
   * ay, az. Windows go on the +/-ay and +/-az faces, in runs along ax.
   */
  function litBox(mb, c, ax, ay, az, col, rnd, win) {
    var mat = mb.mat;
    mb.mat = PANEL;
    obox(mb, c, ax, ay, az, col, 255);
    mb.mat = PLAIN;
    var la = Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]);
    var ua = [ax[0] / la, ax[1] / la, ax[2] / la];
    var faces = [[ay, az], [az, ay]];
    for (var fi = 0; fi < 2; fi++) {
      var nv = faces[fi][0];
      var tv = faces[fi][1];
      var ln = Math.sqrt(nv[0] * nv[0] + nv[1] * nv[1] + nv[2] * nv[2]);
      var lt = Math.sqrt(tv[0] * tv[0] + tv[1] * tv[1] + tv[2] * tv[2]);
      var un = [nv[0] / ln, nv[1] / ln, nv[2] / ln];
      var ut = [tv[0] / lt, tv[1] / lt, tv[2] / lt];
      for (var sg = -1; sg <= 1; sg += 2) {
        var fc = [c[0] + nv[0] * sg * 1.004, c[1] + nv[1] * sg * 1.004, c[2] + nv[2] * sg * 1.004];
        var n = [un[0] * sg, un[1] * sg, un[2] * sg];
        // trim: a bright band along both long edges of the face
        for (var e = -1; e <= 1; e += 2) {
          var ec = [fc[0] + ut[0] * e * (lt - 0.7), fc[1] + ut[1] * e * (lt - 0.7), fc[2] + ut[2] * e * (lt - 0.7)];
          decal(mb, ec, [ua[0] * (la - 0.5), ua[1] * (la - 0.5), ua[2] * (la - 0.5)], [ut[0] * 0.45, ut[1] * 0.45, ut[2] * 0.45],
            n, [205, 214, 230], 222);
        }
        if (!win || lt < 3) {
          continue;
        }
        // window runs: rows across the face, broken into lit stretches along its length
        var rows = Math.max(1, Math.min(6, Math.floor((lt * 2 - 3) / 3.4)));
        for (var r = 0; r < rows; r++) {
          var off = (rows === 1 ? 0 : (r / (rows - 1) - 0.5) * (lt * 2 - 4));
          var z = -la + 2 + rnd.next() * 6;
          var wc = rnd.next() < 0.75 ? WIN_WARM : WIN_COOL;
          while (z < la - 4) {
            var run = Math.min(la - 2 - z, 4 + rnd.next() * 16);
            if (rnd.next() < 0.8) {
              var zc = z + run / 2;
              decal(mb, [fc[0] + ut[0] * off + ua[0] * zc, fc[1] + ut[1] * off + ua[1] * zc, fc[2] + ut[2] * off + ua[2] * zc],
                [ua[0] * run / 2, ua[1] * run / 2, ua[2] * run / 2], [ut[0] * 0.7, ut[1] * 0.7, ut[2] * 0.7], n, wc,
                138 + Math.floor(rnd.next() * 34));
            }
            z += run + 2 + rnd.next() * 7;
          }
        }
      }
    }
    mb.mat = mat;
  }

  function cross(a, b) {
    return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
  }

  function norm(a) {
    var l = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]) || 1;
    return [a[0] / l, a[1] / l, a[2] / l];
  }

  function mirrorX(pts) {
    var out = [];
    for (var i = 0; i < pts.length; i++) {
      out.push([-pts[i][0], pts[i][1], pts[i][2]]);
    }
    return out;
  }

  /** Scale a built mesh in place (model units stay metres for the hardpoints given after). */
  function scaleBuilt(mb, k) {
    for (var i = 0; i < mb.nv; i++) {
      mb.f[i * 5] *= k;
      mb.f[i * 5 + 1] *= k;
      mb.f[i * 5 + 2] *= k;
    }
  }

  function sc3(p, k) {
    return [p[0] * k, p[1] * k, p[2] * k];
  }

  function mix3(a, b, t) {
    return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t];
  }

  /** A quad with its own colour and glow at each corner ([r, g, b, alpha]): heat that fades along a face. */
  function quadG(mb, a, b, c, d, ca, cb, cc, cd, ce) {
    var o = mb.nv * 20 + 16;
    q4(mb, a, b, c, d, ca, 255, ce);
    var cs = [ca, cb, cc, cd];
    for (var i = 0; i < 4; i++) {
      for (var k = 0; k < 4; k++) {
        mb.u[o + i * 20 + k] = cs[i][k];
      }
    }
  }

  /**
   * A hull section: n points of a squared-off ellipse (sq 1 = ellipse, lower = boxier), its lower half
   * `low` times as deep as the upper.
   */
  function section(z, w, h, y, n, sq, low) {
    var out = [];
    for (var i = 0; i < n; i++) {
      var a = ((i + 0.5) / n) * Math.PI * 2;
      var c = Math.cos(a);
      var q = Math.sin(a);
      var px = Math.pow(Math.abs(c), sq) * (c < 0 ? -1 : 1);
      var py = Math.pow(Math.abs(q), sq) * (q < 0 ? -1 : 1);
      out.push([px * w, y + py * h * (py < 0 ? low : 1), z]);
    }
    return out;
  }

  /**
   * A blade or wing: sections of { le, te, n, t } (leading edge, trailing edge, which way is up, half
   * thickness) joined into a lens-shaped solid. cols(i, k): i the span, k the face - 0 the leading
   * strip on top, 1 the top, 2 the trailing strip on top, 3..5 the same underneath from the back.
   */
  function blade(mb, secs, cols) {
    var rings = [];
    for (var i = 0; i < secs.length; i++) {
      var q = secs[i];
      var up = function (f, t) {
        return [q.le[0] + (q.te[0] - q.le[0]) * f + q.n[0] * t, q.le[1] + (q.te[1] - q.le[1]) * f + q.n[1] * t,
          q.le[2] + (q.te[2] - q.le[2]) * f + q.n[2] * t];
      };
      rings.push([q.le, up(0.2, q.t), up(0.74, q.t * 0.8), q.te, up(0.74, -q.t * 0.6), up(0.2, -q.t * 0.8)]);
    }
    loft(mb, rings, null, 255, cols, false, false, cols(0, 4));
  }

  function mirrorSecs(secs) {
    var out = [];
    for (var i = 0; i < secs.length; i++) {
      var q = secs[i];
      out.push({ le: [-q.le[0], q.le[1], q.le[2]], te: [-q.te[0], q.te[1], q.te[2]], n: [-q.n[0], q.n[1], q.n[2]], t: q.t });
    }
    return out;
  }

  /**
   * One armour plate of a segmented back: an open shell from z0 to z1 between two ellipses, over the
   * angles a0..a1 (0 = left, PI/2 = up). Its rear edge stands proud of the plate behind it: a worn
   * bright rim, then a step down that glows toward the bottom, as if the ship were a furnace with a
   * shell on it. The step is what we see of a raider all game, since we chase it.
   */
  function shell(mb, z0, w0, h0, z1, w1, h1, y, a0, a1, n, col, rim, glow, sink) {
    var ce = [0, y, (z0 + z1) / 2];
    var zb = z1 + (z0 - z1) * 0.13;
    var wb = w1 + (w0 - w1) * 0.13;
    var hb = h1 + (h0 - h1) * 0.13;
    var pt = function (a, w, h, z) {
      return [Math.cos(a) * w, y + Math.sin(a) * h, z];
    };
    for (var i = 0; i < n; i++) {
      var a = a0 + (a1 - a0) * (i / n);
      var b = a0 + (a1 - a0) * ((i + 1) / n);
      var A = pt(a, wb, hb, zb);
      var B = pt(b, wb, hb, zb);
      mb.mat = PANEL;
      q4(mb, pt(a, w0, h0, z0), pt(b, w0, h0, z0), B, A, typeof col === 'function' ? col((i + 0.5) / n) : col, 255, ce);
      mb.mat = METAL;
      var A2 = pt(a, w1 * 0.965, h1 * 0.965, z1);
      var B2 = pt(b, w1 * 0.965, h1 * 0.965, z1);
      q4(mb, A, B, B2, A2, rim, 255, ce);
      mb.mat = PLAIN;
      // the step: dark under the rim, hot where it meets the plate behind
      var hot = [glow[0], glow[1], glow[2], 150];
      var dim = [glow[0] * 0.34, glow[1] * 0.2, glow[2] * 0.2, 255];
      quadG(mb, A2, B2, pt(b, w1 * sink, h1 * sink, z1 + (z0 - z1) * 0.1), pt(a, w1 * sink, h1 * sink, z1 + (z0 - z1) * 0.1),
        dim, dim, hot, hot, [0, y, z0]);
    }
    // the two ends of the arc
    for (var e = 0; e < 2; e++) {
      var an = e ? a1 : a0;
      mb.mat = PLAIN;
      q4(mb, pt(an, w0, h0, z0), pt(an, w1, h1, z1), pt(an, w1 * sink, h1 * sink, z1), pt(an, w0 * sink, h0 * sink, z0),
        rim, 255, pt((a0 + a1) / 2, w0, h0, (z0 + z1) / 2));
    }
  }

  /**
   * An engine bell opening toward -z at p: a metal lip, and inside it a throat that goes from a dull
   * glow at the mouth to white heat at the bottom, with a plug in the middle. Set back like this it
   * has depth from every side; a lit cap across the mouth reads as a flat plate.
   */
  function nozzle(mb, p, r, len, n, lip, hot, core) {
    var ring = function (rr, z) {
      var out = [];
      for (var i = 0; i < n; i++) {
        var a = ((i + 0.5) / n) * Math.PI * 2;
        out.push([p[0] + Math.cos(a) * rr, p[1] + Math.sin(a) * rr, z]);
      }
      return out;
    };
    var z = p[2];
    var out0 = ring(r * 0.84, z + len);
    var out1 = ring(r, z + len * 0.25);
    var out2 = ring(r * 0.95, z);
    var in0 = ring(r * 0.82, z + len * 0.02);
    var in1 = ring(r * 0.62, z + len * 0.45);
    var in2 = ring(r * 0.4, z + len * 0.8);
    var axis = [p[0], p[1], z + len * 0.5];
    var light = [Math.min(255, lip[0] * 1.5), Math.min(255, lip[1] * 1.5), Math.min(255, lip[2] * 1.5)];
    var glow = function (c, a) {
      return [c[0], c[1], c[2], a];
    };
    for (var i = 0; i < n; i++) {
      var j = (i + 1) % n;
      mb.mat = METAL;
      q4(mb, out0[i], out0[j], out1[j], out1[i], lip, 255, axis);
      q4(mb, out1[i], out1[j], out2[j], out2[i], light, 255, axis);
      q4(mb, out2[i], out2[j], in0[j], in0[i], light, 255, [p[0], p[1], z + len]);
      mb.mat = PLAIN;
      // facing in and back: away from a point outside the wall
      var m = mix3(in0[i], in0[j], 0.5);
      var away = [p[0] + (m[0] - p[0]) * 2.4, p[1] + (m[1] - p[1]) * 2.4, z + len * 1.4];
      var dull = mix3([hot[0] * 0.35, hot[1] * 0.25, hot[2] * 0.25], hot, 0.25);
      quadG(mb, in0[i], in0[j], in1[j], in1[i], glow(dull, 84), glow(dull, 84), glow(hot, 34), glow(hot, 34), away);
      quadG(mb, in1[i], in1[j], in2[j], in2[i], glow(hot, 34), glow(hot, 34), glow(core, 0), glow(core, 0), away);
      mb.face(p[0], p[1], z + len * 0.82, in2[i][0], in2[i][1], in2[i][2], in2[j][0], in2[j][1], in2[j][2], core, 0,
        p[0], p[1], z + len * 2);
    }
    // the plug glows too, a shade cooler than the throat: a cold one was a black pupil in an orange eye
    var plug = mix3(hot, core, 0.35);
    cyl(mb, [p[0], p[1], z + len * 0.8], [p[0], p[1], z + len * 0.3], r * 0.2, r * 0.05, 6, plug, 62);
    mb.mat = PANEL;
  }

  /** A string of tapering rods through points (barbs, mandibles, masts). */
  function horn(mb, pts, radii, n, cols) {
    for (var i = 0; i < pts.length - 1; i++) {
      cyl(mb, pts[i], pts[i + 1], radii[i], radii[i + 1], n, cols[i], 255, i === 0 ? [cols[i], 255] : null,
        i === pts.length - 2 ? [cols[i], 255] : null);
    }
  }

  /**
   * Shade the crannies: every triangle marks a coarse grid, then each vertex looks out from its face in
   * five directions and is darkened by what it finds. Baked into the colours, so it costs a frame
   * nothing; it is what makes a turret sit ON a hull and a wing root look joined.
   */
  function occlude(mb, cells, strength) {
    var f = mb.f;
    var lo = [1e9, 1e9, 1e9];
    var hi = [-1e9, -1e9, -1e9];
    var i;
    var k;
    for (i = 0; i < mb.nv; i++) {
      for (k = 0; k < 3; k++) {
        lo[k] = Math.min(lo[k], f[i * 5 + k]);
        hi[k] = Math.max(hi[k], f[i * 5 + k]);
      }
    }
    var cell = Math.max(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]) / cells;
    var N = [Math.ceil((hi[0] - lo[0]) / cell) + 1, Math.ceil((hi[1] - lo[1]) / cell) + 1, Math.ceil((hi[2] - lo[2]) / cell) + 1];
    var g = new Uint8Array(N[0] * N[1] * N[2]);
    for (i = 0; i < mb.ni; i += 3) {
      var a = mb.idx[i] * 5;
      var b = mb.idx[i + 1] * 5;
      var c = mb.idx[i + 2] * 5;
      var e1 = Math.max(Math.abs(f[b] - f[a]), Math.abs(f[b + 1] - f[a + 1]), Math.abs(f[b + 2] - f[a + 2]));
      var e2 = Math.max(Math.abs(f[c] - f[a]), Math.abs(f[c + 1] - f[a + 1]), Math.abs(f[c + 2] - f[a + 2]));
      var su = Math.min(80, Math.ceil(e1 / cell) + 1);
      var sv = Math.min(80, Math.ceil(e2 / cell) + 1);
      for (var u = 0; u <= su; u++) {
        for (var v = 0; v <= sv * (1 - u / su); v++) {
          var x = f[a] + (f[b] - f[a]) * u / su + (f[c] - f[a]) * v / sv;
          var y = f[a + 1] + (f[b + 1] - f[a + 1]) * u / su + (f[c + 1] - f[a + 1]) * v / sv;
          var z = f[a + 2] + (f[b + 2] - f[a + 2]) * u / su + (f[c + 2] - f[a + 2]) * v / sv;
          g[((((z - lo[2]) / cell) | 0) * N[1] + (((y - lo[1]) / cell) | 0)) * N[0] + (((x - lo[0]) / cell) | 0)] = 1;
        }
      }
    }
    var reach = [2.2, 3.6, 5.6];
    var weight = [1, 0.7, 0.4];
    for (i = 0; i < mb.nv; i++) {
      var o = i * 20;
      if (mb.u[o + 19] < 255) {
        continue;
      }
      var nx = mb.b[o + 12] / 127;
      var ny = mb.b[o + 13] / 127;
      var nz = mb.b[o + 14] / 127;
      // two directions across the face
      var tx = Math.abs(ny) < 0.9 ? nz : 0;
      var ty = Math.abs(ny) < 0.9 ? 0 : -nz;
      var tz = Math.abs(ny) < 0.9 ? -nx : ny;
      var tl = Math.sqrt(tx * tx + ty * ty + tz * tz) || 1;
      tx /= tl; ty /= tl; tz /= tl;
      var bx = ny * tz - nz * ty;
      var by = nz * tx - nx * tz;
      var bz = nx * ty - ny * tx;
      var occ = 0;
      for (k = 0; k < 5; k++) {
        var p1 = k === 1 ? 0.9 : (k === 2 ? -0.9 : 0);
        var p2 = k === 3 ? 0.9 : (k === 4 ? -0.9 : 0);
        var dx = nx + tx * p1 + bx * p2;
        var dy = ny + ty * p1 + by * p2;
        var dz = nz + tz * p1 + bz * p2;
        for (var r = 0; r < 3; r++) {
          var gx = ((f[i * 5] + dx * reach[r] * cell - lo[0]) / cell) | 0;
          var gy = ((f[i * 5 + 1] + dy * reach[r] * cell - lo[1]) / cell) | 0;
          var gz = ((f[i * 5 + 2] + dz * reach[r] * cell - lo[2]) / cell) | 0;
          if (gx >= 0 && gy >= 0 && gz >= 0 && gx < N[0] && gy < N[1] && gz < N[2] && g[(gz * N[1] + gy) * N[0] + gx]) {
            occ += weight[r];
            break;
          }
        }
      }
      var s = 1 - strength * Math.min(1, occ / 4.2);
      mb.u[o + 16] *= s;
      mb.u[o + 17] *= s;
      mb.u[o + 18] *= s;
    }
  }

  function finish(mb, extra) {
    var mesh = R3.upload(mb);
    var m = {
      mesh: mesh, tris: mb.ni / 3, radius: 1, panel: 0, engines: [], guns: [], lights: [], shield: null,
      spin: null
    };
    for (var k in extra) {
      if (Object.prototype.hasOwnProperty.call(extra, k)) {
        m[k] = extra[k];
      }
    }
    return m;
  }

  /* ---------------- the player's fighter ---------------- */

  // Colours. Alpha: 255 plain, 128..254 steady glow, 0..127 engine glow (flares with the drive).
  // the paint stops short of white, so sunlight still has room to show the curve of the hull
  var WHITE = [184, 192, 206];
  var PALE = [158, 166, 182];
  var MIDG = [116, 124, 142];
  var DARK = [58, 64, 78];
  var GUN = [70, 76, 90];
  var TEAL = [40, 214, 200];
  var TEAL_DIM = [30, 156, 160];
  var ORANGE = [236, 128, 44];
  var CANOPY = [26, 58, 84];
  var ENG_CYAN = [120, 226, 255];

  function buildPlayer() {
    var mb = new R3.MeshBuilder(12000, 16000);
    var side;
    mb.mat = PANEL;
    // Fuselage: twelve-sided, waisted behind the cockpit, blunt at the stern and long in the nose.
    var fus = [section(-4.7, 0.98, 0.82, 0.1, 12, 0.72, 0.8), section(-3.5, 1.24, 1.0, 0.12, 12, 0.72, 0.85),
      section(-1.9, 1.32, 1.1, 0.12, 12, 0.76, 0.85), section(0.2, 1.16, 1.0, 0.12, 12, 0.8, 0.85),
      section(2.2, 0.86, 0.76, 0.05, 12, 0.84, 0.85), section(4.2, 0.48, 0.42, -0.02, 12, 0.9, 0.9),
      section(5.6, 0.2, 0.17, -0.08, 12, 1, 1)];
    loft(mb, fus, WHITE, 255, function (i, k) {
      // k runs round from the left: 2 and 3 are the spine, 6..11 the belly
      if (k === 2 || k === 3) {
        return i >= 4 ? DARK : (i === 0 ? TEAL_DIM : WHITE);     // an anti-glare panel ahead of the canopy
      }
      if (k <= 5) {
        return i === 0 ? TEAL_DIM : WHITE;       // one teal band round the stern, and the rest clean
      }
      return k === 7 || k === 8 || k === 9 || k === 10 ? DARK : MIDG;
    }, true, false, DARK);
    // The stern: a recessed bay of machinery, not a flat plate - it is what the camera looks at.
    mb.mat = PLAIN;
    cap(mb, section(-4.35, 0.94, 0.78, 0.1, 12, 0.72, 0.8), [0, 0.1, 0], [30, 33, 42], 255);
    mb.mat = PLAIN;
    // one warm slot across it, big enough to be a shape
    decal(mb, [0, 0.14, -4.4], [0.56, 0, 0], [0, 0.12, 0], [0, 0, -1], ORANGE, 160);
    // The cockpit: a lit tub, a pilot, and a glass canopy cut by a frame.
    mb.mat = PLAIN;
    hexa(mb, [[0.3, 1.02, -0.4], [-0.3, 1.02, -0.4], [-0.2, 0.9, 1.7], [0.2, 0.9, 1.7],
      [0.4, 0.8, -0.4], [-0.4, 0.8, -0.4], [-0.26, 0.6, 1.7], [0.26, 0.6, 1.7]], [70, 190, 200], 190);
    mb.mat = GLASS;
    var can = [section(-0.75, 0.3, 0.1, 1.06, 10, 1, 0.1), section(-0.1, 0.5, 0.44, 1.0, 10, 1, 0.1),
      section(0.9, 0.54, 0.55, 0.92, 10, 1, 0.1), section(1.9, 0.44, 0.42, 0.8, 10, 1, 0.1),
      section(2.9, 0.18, 0.12, 0.66, 10, 1, 0.1)];
    var g0 = mb.nv;
    loft(mb, can, CANOPY, 255);
    mb.smooth(g0, 0.6);
    mb.mat = METAL;
    // one broad frame, standing just off the glass (thin ones broke up into dots)
    var hoops = [[0.5, 0.53, 0.53, 0.95]];
    for (var hp = 0; hp < hoops.length; hp++) {
      var hq = hoops[hp];
      for (var hs = 0; hs < 6; hs++) {
        var h0 = (hs / 6) * Math.PI;
        var h1 = ((hs + 1) / 6) * Math.PI;
        var hc = [0, hq[3], hq[0]];
        q4(mb, [Math.cos(h0) * hq[1] * 1.04, hq[3] + Math.sin(h0) * hq[2] * 1.05, hq[0] - 0.13],
          [Math.cos(h1) * hq[1] * 1.04, hq[3] + Math.sin(h1) * hq[2] * 1.05, hq[0] - 0.13],
          [Math.cos(h1) * hq[1] * 1.04, hq[3] + Math.sin(h1) * hq[2] * 1.05, hq[0] + 0.13],
          [Math.cos(h0) * hq[1] * 1.04, hq[3] + Math.sin(h0) * hq[2] * 1.05, hq[0] + 0.13], WHITE, 255, hc);
      }
    }
    // The spine behind the canopy is bare paint: every small part there broke up into dots.
    mb.mat = METAL;
    cyl(mb, [0, 1.05, -3.1], [0, 1.98, -3.62], 0.07, 0.03, 5, GUN, 255);
    // Wings: swept, with a root glove, a drooped tip, control surfaces and a teal lip.
    var wing = [{ le: [0.95, 0.2, 1.5], te: [0.95, 0.16, -3.9], n: [0, 1, 0], t: 0.26 },
      { le: [2.4, 0.1, -0.55], te: [2.4, 0.04, -4.0], n: [0.05, 1, 0], t: 0.19 },
      { le: [4.3, -0.1, -1.7], te: [4.3, -0.14, -4.25], n: [0.1, 1, 0], t: 0.13 },
      { le: [6.0, -0.3, -2.7], te: [6.0, -0.32, -4.4], n: [0.12, 1, 0], t: 0.08 }];
    var wcol = function (i, k) {
      // clean paint on top, dark underneath, a broad teal tip
      return k > 2 ? (k === 5 ? MIDG : DARK) : (i === 2 && k === 1 ? TEAL_DIM : WHITE);
    };
    mb.mat = PANEL;
    blade(mb, wing, wcol);
    blade(mb, mirrorSecs(wing), wcol);
    for (side = -1; side <= 1; side += 2) {
      mb.mat = PLAIN;
      // the lip light, in three runs with gaps: one unbroken line read as a wire
      var runs = [[1.35, 2.3], [2.55, 4.1], [4.4, 5.8]];
      for (var rn = 0; rn < runs.length; rn++) {
        var lipAt = function (x) {
          var a = x < 2.4 ? wing[0] : (x < 4.3 ? wing[1] : wing[2]);
          var b = x < 2.4 ? wing[1] : (x < 4.3 ? wing[2] : wing[3]);
          return mix3(a.le, b.le, (x - a.le[0]) / (b.le[0] - a.le[0]));
        };
        var l0 = lipAt(runs[rn][0]);
        var l1 = lipAt(runs[rn][1]);
        hexa(mb, [[l0[0] * side, l0[1] + 0.03, l0[2] + 0.05], [l0[0] * side, l0[1] + 0.12, l0[2] - 0.2],
          [l0[0] * side, l0[1] + 0.06, l0[2] - 0.22], [l0[0] * side, l0[1] - 0.04, l0[2]],
          [l1[0] * side, l1[1] + 0.03, l1[2] + 0.05], [l1[0] * side, l1[1] + 0.09, l1[2] - 0.17],
          [l1[0] * side, l1[1] + 0.04, l1[2] - 0.19], [l1[0] * side, l1[1] - 0.04, l1[2]]], TEAL, 140);
      }
      // chin intakes: a lip, and a dark mouth
      mb.mat = PANEL;
      var ik = [[0.8 * side, -0.05, 2.0], [1.42 * side, -0.02, 1.7], [1.46 * side, -0.72, 1.5], [0.7 * side, -0.78, 1.8],
        [0.9 * side, 0.0, -1.6], [1.5 * side, 0.0, -1.6], [1.36 * side, -0.76, -1.6], [0.7 * side, -0.8, -1.6]];
      hexa(mb, ik, PALE, 255, [DARK, DARK, PALE, WHITE, DARK, DARK]);
      mb.mat = PLAIN;
      hexa(mb, [[0.88 * side, -0.13, 2.02], [1.34 * side, -0.1, 1.8], [1.36 * side, -0.64, 1.62], [0.8 * side, -0.68, 1.86],
        [0.9 * side, -0.13, 1.4], [1.3 * side, -0.1, 1.4], [1.3 * side, -0.6, 1.4], [0.84 * side, -0.64, 1.4]], [16, 20, 28], 255);
      // wingtip gun pods: body, cooling jacket, barrel, a hot muzzle ring
      mb.mat = PANEL;
      var gx = 6.15 * side;
      cyl(mb, [gx, -0.34, -4.7], [gx, -0.34, -4.2], 0.12, 0.27, 8, DARK, 255, [DARK, 255], null);
      cyl(mb, [gx, -0.34, -4.2], [gx, -0.34, -1.9], 0.27, 0.27, 8, WHITE, 255);
      cyl(mb, [gx, -0.34, -1.9], [gx, -0.34, -1.4], 0.27, 0.16, 8, ORANGE, 255);
      mb.mat = METAL;
      cyl(mb, [gx, -0.34, -1.4], [gx, -0.34, -0.2], 0.13, 0.13, 8, GUN, 255);
      cyl(mb, [gx, -0.34, -0.2], [gx, -0.34, 0.75], 0.1, 0.1, 6, GUN, 255);
      cyl(mb, [gx, -0.34, 0.75], [gx, -0.34, 1.05], 0.13, 0.12, 6, GUN, 255, [GUN, 255], [[20, 22, 28], 255]);
      // engine nacelle: intake lip, plated body with a collar, the bell
      var nx = 1.85 * side;
      mb.mat = METAL;
      cyl(mb, [nx, 0.05, -0.55], [nx, 0.05, -1.0], 0.5, 0.64, 12, PALE, 255, [[14, 17, 24], 255], null);
      mb.mat = PANEL;
      cyl(mb, [nx, 0.05, -1.0], [nx, 0.05, -2.9], 0.64, 0.74, 12, WHITE, 255);
      cyl(mb, [nx, 0.05, -2.9], [nx, 0.05, -4.5], 0.74, 0.7, 12, WHITE, 255);
      mb.mat = PLAIN;
      cyl(mb, [nx, 0.05, -2.75], [nx, 0.05, -3.05], 0.8, 0.8, 12, TEAL_DIM, 255, [GUN, 255], [GUN, 255]);
      nozzle(mb, [nx, 0.05, -5.5], 0.74, 1.05, 12, GUN, ENG_CYAN, [236, 252, 255]);
      // canted tail fin with a painted tip
      mb.mat = PANEL;
      var fin = [{ le: [nx + 0.02 * side, 0.6, -2.0], te: [nx + 0.02 * side, 0.6, -4.7], n: [side, -0.3, 0], t: 0.12 },
        { le: [nx + 0.4 * side, 1.65, -3.35], te: [nx + 0.4 * side, 1.65, -4.95], n: [side, -0.3, 0], t: 0.08 },
        { le: [nx + 0.6 * side, 2.2, -4.05], te: [nx + 0.6 * side, 2.2, -5.1], n: [side, -0.3, 0], t: 0.05 }];
      blade(mb, fin, function (i, k) {
        return i === 1 ? TEAL_DIM : (k === 0 || k === 5 ? PALE : WHITE);
      });
    }
    // Nose: a sensor ring and a probe, faintly lit.
    mb.mat = PLAIN;
    cyl(mb, [0, -0.08, 5.5], [0, -0.08, 5.72], 0.22, 0.17, 8, TEAL, 170, null, [DARK, 255]);
    mb.mat = METAL;
    cyl(mb, [0, -0.08, 5.7], [0, -0.08, 6.6], 0.05, 0.015, 5, PALE, 255);
    mb.smooth(0, 0.8);
    occlude(mb, 40, 0.62);
    return finish(mb, {
      radius: 7.5,
      panel: 0.12,
      engines: [{ p: [1.85, 0.05, -5.6], r: 0.62, col: ENG_CYAN }, { p: [-1.85, 0.05, -5.6], r: 0.62, col: ENG_CYAN }],
      guns: [[6.15, -0.34, 1.1], [-6.15, -0.34, 1.1]],
      lights: [
        { p: [6.15, -0.34, -4.8], col: [255, 60, 50], blink: 0, phase: 0, size: 0.6 },
        { p: [-6.15, -0.34, -4.8], col: [60, 255, 120], blink: 0, phase: 0, size: 0.6 },
        { p: [0, 1.98, -3.62], col: [255, 255, 255], blink: 1.3, phase: 0, size: 0.7 }
      ],
      shield: [7.2, 3.2, 7.6]
    });
  }

  /* ---------------- the raiders: hostile fighters ---------------- */

  // One family: crimson shell plates over black machinery, bone-coloured cutting edges, and furnace
  // light in every gap. Bold blocks of light and dark, because a raider in range is 55-150 pixels wide
  // on the tablet: there the shape and the glow lines are the ship, and the rest is a bonus up close.
  var CHAR = [58, 52, 62];
  var CHAR_D = [34, 30, 38];
  var CRIMSON = [214, 34, 40];
  var CRIMSON_D = [136, 22, 34];
  var BONE = [238, 216, 184];
  var IRON = [128, 116, 122];
  var FURNACE = [255, 116, 34];
  var ENG_RED = [255, 96, 40];
  var RAIDER_SCALE = 3.4;

  /**
   * A raider: a hunched, armour-plated back over a furnace, two scythe wings that rise at the shoulder
   * and curve down and forward to bone-tipped points, and two shorter blades below. From behind that
   * is a bold M over a round burning engine - nothing else in the sky has that outline.
   */
  function buildRaider() {
    var mb = new R3.MeshBuilder(9000, 14000);
    var side;
    var i;
    // the machinery under the shell
    mb.mat = PANEL;
    loft(mb, [section(-3.6, 0.84, 0.74, 0, 10, 0.9, 1), section(-2.0, 1.1, 0.88, 0, 10, 0.85, 1.05),
      section(0.2, 1.24, 0.96, 0, 10, 0.85, 1.05), section(2.0, 1.06, 0.8, 0.02, 10, 0.85, 0.95),
      section(3.3, 0.74, 0.52, -0.04, 10, 0.9, 0.95), section(4.3, 0.24, 0.16, -0.16, 10, 1, 1)], CHAR, 255,
    function (r, k) {
      return k >= 5 ? CHAR_D : (r === 4 ? CRIMSON_D : CHAR);
    });
    // the back: five plates, each standing proud of the one behind it
    var plates = [[3.15, 0.86, 0.66, 1.35, 1.66, 1.42], [1.75, 1.3, 1.08, 0.05, 1.9, 1.62], [0.45, 1.38, 1.14, -1.2, 1.76, 1.5],
      [-0.85, 1.24, 1.02, -2.35, 1.52, 1.3], [-2.0, 1.02, 0.84, -3.4, 1.26, 1.1]];
    for (i = 0; i < plates.length; i++) {
      var q = plates[i];
      shell(mb, q[0], q[1], q[2], q[3], q[4], q[5], 0.06, -0.42, Math.PI + 0.42, 10, function (f) {
        // darker down the flanks, so the shell looks round even face-on to the light
        return Math.abs(f - 0.5) > 0.36 ? CRIMSON_D : CRIMSON;
      }, BONE, FURNACE, 0.7);
    }
    // a crest of three fins down the spine
    mb.mat = METAL;
    for (i = 0; i < 3; i++) {
      var fz = 0.5 - i * 1.25;
      var fy = 1.62 - i * 0.16;
      var fh = 0.62 + i * 0.26;
      blade(mb, [{ le: [0, fy - 0.2, fz + 0.5], te: [0, fy - 0.2, fz - 0.75], n: [1, 0, 0], t: 0.13 },
        { le: [0, fy + fh, fz - 0.95], te: [0, fy + fh, fz - 1.3], n: [1, 0, 0], t: 0.04 }], function () {
        return BONE;
      });
    }
    var tips = [];
    for (side = -1; side <= 1; side += 2) {
      // the scythes
      var wing = [{ le: [1.25, 0.55, 2.0], te: [1.25, 0.5, -2.0], n: [-0.55, 0.84, 0], t: 0.4 },
        { le: [3.15, 2.2, 1.5], te: [3.1, 2.1, -1.8], n: [-0.3, 0.95, 0], t: 0.33 },
        { le: [4.5, 1.7, 2.0], te: [4.35, 1.55, -1.0], n: [0.6, 0.8, 0], t: 0.27 },
        { le: [5.2, 0.25, 2.9], te: [5.08, 0.2, 0.5], n: [0.97, 0.25, 0], t: 0.18 },
        { le: [4.95, -1.75, 3.9], te: [5.0, -1.6, 3.0], n: [0.98, -0.2, 0], t: 0.05 }];
      if (side < 0) {
        wing = mirrorSecs(wing);
      }
      mb.mat = PANEL;
      blade(mb, wing, function (r, k) {
        if (r === 3) {
          return BONE;                        // the cutting tip
        }
        if (k === 0 || k === 5) {
          return r === 2 ? BONE : CHAR;       // leading edge
        }
        return k === 1 ? CRIMSON : (k === 2 ? (r === 1 ? CRIMSON : CRIMSON_D) : CHAR);
      });
      // furnace light along the trailing edge, the edge we see: it draws the M at any range
      mb.mat = PLAIN;
      for (i = 0; i < 3; i++) {
        var a = wing[i].te;
        var b = wing[i + 1].te;
        var p0 = mix3(a, b, i === 0 ? 0.3 : 0.05);
        var p1 = mix3(a, b, 0.93);
        var th = 0.1 - i * 0.015;
        hexa(mb, [[p0[0], p0[1] + th, p0[2] + 0.1], [p0[0], p0[1] - th, p0[2] + 0.1], [p0[0], p0[1] - th, p0[2] - 0.09],
          [p0[0], p0[1] + th, p0[2] - 0.09], [p1[0], p1[1] + th, p1[2] + 0.1], [p1[0], p1[1] - th, p1[2] + 0.1],
          [p1[0], p1[1] - th, p1[2] - 0.09], [p1[0], p1[1] + th, p1[2] - 0.09]], FURNACE, 146 + i * 10);
      }
      // the elbow: an armoured knuckle with a bone boss
      mb.mat = METAL;
      cyl(mb, [3.15 * side, 2.2, 1.25], [3.15 * side, 2.2, -1.6], 0.3, 0.42, 8, IRON, 255, [BONE, 255], [CHAR_D, 255]);
      tips.push([4.96 * side, -1.75, 3.7]);
      // the lower blades
      var low = [{ le: [0.9, -0.55, 1.4], te: [0.9, -0.5, -2.2], n: [0.75, -0.6, 0], t: 0.3 },
        { le: [2.05, -1.75, 1.35], te: [1.95, -1.7, -1.3], n: [0.85, -0.5, 0], t: 0.22 },
        { le: [2.45, -3.35, 2.9], te: [2.45, -3.15, 1.5], n: [0.98, -0.15, 0], t: 0.05 }];
      if (side < 0) {
        low = mirrorSecs(low);
      }
      mb.mat = PANEL;
      blade(mb, low, function (r, k) {
        return r === 1 ? (k === 0 || k === 5 ? BONE : CRIMSON) : (k === 1 || k === 2 ? CRIMSON_D : CHAR);
      });
      tips.push([2.45 * side, -3.3, 2.7]);
      // cannon: one on each shoulder, one in the crook of each lower blade
      for (var g = 0; g < 2; g++) {
        var gy = g ? -1.84 : 1.84;
        var gx = 1.84 * side;
        mb.mat = PANEL;
        cyl(mb, [gx, gy, -1.5], [gx, gy, 0.7], g ? 0.2 : 0.34, g ? 0.22 : 0.3, 8, CHAR, 255, [CHAR_D, 255], [CHAR_D, 255]);
        mb.mat = METAL;
        cyl(mb, [gx, gy, 0.7], [gx, gy, 2.3], 0.13, 0.11, 6, IRON, 255);
        cyl(mb, [gx, gy, 2.2], [gx, gy, 2.6], 0.19, 0.17, 6, CHAR, 255, [CHAR, 255], [FURNACE, 170]);
      }
      // the face: three small eyes a side and a pair of mandibles
      mb.mat = PLAIN;
      var eyes = [[0.3, 0.3, 3.72, 0.13], [0.52, 0.27, 3.3, 0.16], [0.74, 0.18, 2.8, 0.15]];
      for (i = 0; i < 3; i++) {
        var e = eyes[i];
        cyl(mb, [e[0] * side, e[1], e[2] - 0.1], [e[0] * 1.25 * side, e[1] * 1.35, e[2] + 0.12], e[3], e[3] * 0.4, 6, [255, 190, 70],
          140, null, [[255, 230, 150], 130]);
      }
      mb.mat = METAL;
      horn(mb, [[0.52 * side, -0.36, 3.2], [0.86 * side, -0.62, 4.5], [0.28 * side, -0.6, 5.5]], [0.2, 0.15, 0.03], 6,
        [CHAR, BONE]);
    }
    // the engine: a ring of petals round a deep hot bell
    mb.mat = METAL;
    for (i = 0; i < 8; i++) {
      var pa = ((i + 0.5) / 8) * Math.PI * 2;
      var ca = Math.cos(pa);
      var sa = Math.sin(pa);
      hexa(mb, [[ca * 0.92 - sa * 0.3, sa * 0.92 + ca * 0.3, -3.3], [ca * 0.92 + sa * 0.3, sa * 0.92 - ca * 0.3, -3.3],
        [ca * 1.12 + sa * 0.32, sa * 1.12 - ca * 0.32, -3.5], [ca * 1.12 - sa * 0.32, sa * 1.12 + ca * 0.32, -3.5],
        [ca * 0.98 - sa * 0.18, sa * 0.98 + ca * 0.18, -4.85], [ca * 0.98 + sa * 0.18, sa * 0.98 - ca * 0.18, -4.85],
        [ca * 1.1 + sa * 0.18, sa * 1.1 - ca * 0.18, -4.8], [ca * 1.1 - sa * 0.18, sa * 1.1 + ca * 0.18, -4.8]],
      i % 2 ? CHAR : IRON, 255);
    }
    nozzle(mb, [0, 0, -4.55], 0.95, 1.2, 12, CHAR, [255, 84, 24], [255, 214, 120]);
    mb.smooth(0, 0.8);
    occlude(mb, 36, 0.6);
    // Built at fighter size, flown at 3.4x (35 m tip to tip): at 60-160 m that is 110-300 px across.
    var K = RAIDER_SCALE;
    scaleBuilt(mb, K);
    return finish(mb, {
      radius: 6.5 * K,
      panel: 0.11 / K,
      engines: [{ p: sc3([0, 0, -4.7], K), r: 1.05 * K, col: ENG_RED }],
      guns: [sc3([1.84, 1.84, 2.6], K), sc3([-1.84, -1.84, 2.6], K)],
      // the four blade tips glow: red points that say raider at any range
      lights: [{ p: sc3([0, 2.55, -3.2], K), col: [255, 50, 40], blink: 0.9, phase: 0.3, size: 0.8 * K },
        { p: sc3(tips[0], K), col: [255, 70, 50], blink: 0, phase: 0, size: 0.5 * K },
        { p: sc3(tips[1], K), col: [255, 70, 50], blink: 0, phase: 0, size: 0.45 * K },
        { p: sc3(tips[2], K), col: [255, 70, 50], blink: 0, phase: 0, size: 0.5 * K },
        { p: sc3(tips[3], K), col: [255, 70, 50], blink: 0, phase: 0, size: 0.45 * K }],
      shield: null
    });
  }

  /* ---------------- the gunship ---------------- */

  /** The raiders' mother: the same shell and furnace at six times the size, with a tower and turrets. */
  function buildGunship() {
    var mb = new R3.MeshBuilder(24000, 36000);
    var s;
    var i;
    mb.mat = PANEL;
    loft(mb, [section(-31, 11.5, 6.6, 0, 14, 0.7, 0.95), section(-14, 13.5, 7.4, 0.3, 14, 0.72, 1),
      section(8, 12, 6.6, 0.3, 14, 0.75, 1), section(24, 8, 4.4, 0, 14, 0.8, 1), section(37, 2.6, 1.8, -0.6, 14, 0.9, 1)],
    CHAR, 255, function (r, k) {
      return k >= 7 ? CHAR_D : CHAR;
    }, false, false, CHAR_D);
    var plates = [[30, 6.2, 3.9, 13, 13.0, 8.0], [17, 11.4, 7.0, 0, 15.2, 9.6], [4, 13.0, 8.0, -13, 16.0, 10.2],
      [-9, 13.4, 8.2, -24, 15.4, 9.6], [-20, 12.6, 7.6, -32.5, 13.8, 8.4]];
    for (i = 0; i < plates.length; i++) {
      var q = plates[i];
      shell(mb, q[0], q[1], q[2], q[3], q[4], q[5], 0.2, -0.2, Math.PI + 0.2, 14, function (f) {
        return Math.abs(f - 0.5) > 0.4 ? CRIMSON_D : (Math.abs(f - 0.5) < 0.09 ? CHAR : CRIMSON);
      }, BONE, FURNACE, 0.8);
    }
    for (s = -1; s <= 1; s += 2) {
      // the split prow: two hooked mandibles
      mb.mat = PANEL;
      var jaw = [{ le: [9.5, 0.6, 26], te: [3.2, 0.6, 24], n: [0, 1, 0], t: 2.6 },
        { le: [10.6, 0, 36], te: [5.0, 0, 34], n: [0, 1, 0], t: 1.9 }, { le: [5.6, -0.6, 44.5], te: [3.0, -0.6, 41], n: [0, 1, 0], t: 0.6 }];
      if (s < 0) {
        jaw = mirrorSecs(jaw);
      }
      blade(mb, jaw, function (r, k) {
        return k === 0 || k === 5 ? BONE : (k < 3 ? CRIMSON : CHAR);
      });
      // flank shields: broad blades that stand off the hull and curve down past the engines
      var fl = [{ le: [12.5, 5.2, 15], te: [13, 5.0, -26], n: [-0.3, 0.95, 0], t: 1.7 },
        { le: [20, 6.2, 9], te: [20.5, 5.8, -29], n: [0.35, 0.94, 0], t: 1.6 },
        { le: [25.5, 0.5, 6], te: [25.8, 0.5, -31], n: [0.96, 0.25, 0], t: 1.3 },
        { le: [24.5, -9.5, 13], te: [24.6, -9, -21], n: [0.97, -0.24, 0], t: 0.8 },
        { le: [21.0, -15.5, 24], te: [21.2, -15, 6], n: [0.9, -0.4, 0], t: 0.25 }];
      if (s < 0) {
        fl = mirrorSecs(fl);
      }
      mb.mat = PANEL;
      blade(mb, fl, function (r, k) {
        if (r === 3) {
          return BONE;
        }
        return k === 0 || k === 5 ? (r === 2 ? BONE : CHAR) : (k === 1 ? (r === 1 ? CRIMSON : CRIMSON_D) : (k === 2 ? CRIMSON : CHAR));
      });
      mb.mat = PLAIN;
      for (i = 0; i < 3; i++) {
        var a = fl[i].te;
        var b = fl[i + 1].te;
        var p0 = mix3(a, b, 0.12);
        var p1 = mix3(a, b, 0.88);
        hexa(mb, [[p0[0], p0[1] + 0.45, p0[2] + 0.4], [p0[0], p0[1] - 0.45, p0[2] + 0.4], [p0[0], p0[1] - 0.45, p0[2] - 0.35],
          [p0[0], p0[1] + 0.45, p0[2] - 0.35], [p1[0], p1[1] + 0.45, p1[2] + 0.4], [p1[0], p1[1] - 0.45, p1[2] + 0.4],
          [p1[0], p1[1] - 0.45, p1[2] - 0.35], [p1[0], p1[1] + 0.45, p1[2] - 0.35]], FURNACE, 150);
      }
      // struts from the hull to the shields, and vents down the hull between them
      mb.mat = METAL;
      cyl(mb, [12 * s, -1, -14], [24.6 * s, -2.5, -15], 0.9, 0.7, 6, IRON, 255);
      cyl(mb, [12 * s, -1, 6], [24.6 * s, -2.5, 4], 0.9, 0.7, 6, IRON, 255);
      mb.mat = PLAIN;
      var gaps = [2.6, 3.4, 2.2, 4.0, 2.4, 3.0];
      var vz = 11;
      for (i = 0; i < gaps.length; i++) {
        quadG(mb, [13.9 * s, -0.6, vz], [13.9 * s, -0.6, vz - gaps[i]], [13.2 * s, -3.6, vz - gaps[i]], [13.2 * s, -3.6, vz],
          [255, 150, 60, 136], [255, 150, 60, 136], [200, 40, 20, 190], [200, 40, 20, 190], [0, -1, vz]);
        vz -= gaps[i] + 1.4 + (i % 2) * 1.2;
      }
    }
    // the keel
    mb.mat = PANEL;
    blade(mb, [{ le: [0, -5.5, 14], te: [0, -5.5, -25], n: [1, 0, 0], t: 1.6 }, { le: [0, -13, 2], te: [0, -12.5, -25], n: [1, 0, 0], t: 0.9 },
      { le: [0, -18.5, -13], te: [0, -18, -25.5], n: [1, 0, 0], t: 0.25 }], function (r, k) {
      return r === 1 ? BONE : (k === 0 || k === 5 ? IRON : CHAR);
    });
    // the bridge tower: stepped, crimson-capped, with ports lit front and back
    hexa(mb, [[5.4, 8, -3], [-5.4, 8, -3], [-5.4, 8, -21], [5.4, 8, -21],
      [4.1, 13, -6], [-4.1, 13, -6], [-4.1, 13, -19.4], [4.1, 13, -19.4]], IRON, 255);
    hexa(mb, [[5.0, 13, -5], [-5.0, 13, -5], [-5.0, 13, -19.6], [5.0, 13, -19.6],
      [3.8, 15.2, -6.6], [-3.8, 15.2, -6.6], [-3.8, 15.2, -18.4], [3.8, 15.2, -18.4]], CRIMSON, 255);
    mb.mat = PLAIN;
    for (var w = 0; w < 6; w++) {
      if (w === 2) {
        continue;
      }
      decal(mb, [3.4 - w * 1.35, 11.4, -4.9], [0.45, 0, 0], [0, 0.5, -0.3], [0, 0.5, 0.86], [255, 170, 90], 136);
      // the same band round the back of the tower
      decal(mb, [3.4 - w * 1.35, 11.4, -20.05], [0.45, 0, 0], [0, 0.55, 0.17], [0, 0.3, -0.95], [255, 184, 104], 136);
    }
    // Turrets: four, each a squat drum with an armoured hood and twin barrels.
    var turrets = [[0, 9.2, 10], [0, 15.2, -12], [9, 6.6, -2], [-9, 6.6, -2]];
    var guns = [];
    for (var t = 0; t < turrets.length; t++) {
      var p = turrets[t];
      mb.mat = PANEL;
      cyl(mb, [p[0], p[1] - 1.6, p[2]], [p[0], p[1] + 0.2, p[2]], 2.9, 2.6, 10, IRON, 255, null, [CHAR, 255]);
      hexa(mb, [[p[0] + 1.9, p[1], p[2] + 1.9], [p[0] - 1.9, p[1], p[2] + 1.9], [p[0] - 2.1, p[1], p[2] - 2], [p[0] + 2.1, p[1], p[2] - 2],
        [p[0] + 1.3, p[1] + 1.3, p[2] + 0.8], [p[0] - 1.3, p[1] + 1.3, p[2] + 0.8], [p[0] - 1.6, p[1] + 1.5, p[2] - 1.7],
        [p[0] + 1.6, p[1] + 1.5, p[2] - 1.7]], CRIMSON, 255);
      mb.mat = METAL;
      for (var bb = -1; bb <= 1; bb += 2) {
        cyl(mb, [p[0] + bb * 0.7, p[1] + 0.3, p[2] + 1.2], [p[0] + bb * 0.7, p[1] + 0.35, p[2] + 6.6], 0.36, 0.3, 6, IRON, 255);
        cyl(mb, [p[0] + bb * 0.7, p[1] + 0.35, p[2] + 6.4], [p[0] + bb * 0.7, p[1] + 0.35, p[2] + 7.5], 0.5, 0.5, 6, CHAR, 255,
          [CHAR, 255], [FURNACE, 170]);
      }
      guns.push([p[0], p[1] + 0.3, p[2] + 7.8]);
    }
    // Three main engines, collared, in a stern of pipes.
    var eng = [];
    var ep = [[0, 0.5, -33], [7, -1, -32], [-7, -1, -32]];
    for (var e = 0; e < ep.length; e++) {
      var n = ep[e];
      mb.mat = PANEL;
      cyl(mb, [n[0], n[1], n[2] + 6], [n[0], n[1], n[2] - 0.4], 3.5, 3.7, 12, CHAR, 255);
      nozzle(mb, [n[0], n[1], n[2] - 4.3], 3.9, 4.6, 14, IRON, [255, 84, 24], [255, 214, 120]);
      eng.push({ p: [n[0], n[1], n[2] - 4.4], r: 2.6, col: ENG_RED });
    }
    mb.mat = METAL;
    cyl(mb, [-11, 4.6, -31.6], [11, 4.6, -31.6], 0.6, 0.6, 6, BONE, 255, [IRON, 255], [IRON, 255]);
    cyl(mb, [-10, -5.6, -31.4], [10, -5.6, -31.4], 0.5, 0.5, 6, IRON, 255, [IRON, 255], [IRON, 255]);
    cyl(mb, [3.6, 4.4, -31.8], [3.4, -5.4, -31.6], 0.4, 0.4, 6, IRON, 255);
    cyl(mb, [-3.6, 4.4, -31.8], [-3.4, -5.4, -31.6], 0.4, 0.4, 6, IRON, 255);
    // Antennae.
    cyl(mb, [2, 15, -15], [2.5, 22, -17], 0.35, 0.1, 5, IRON, 255);
    cyl(mb, [-2, 15, -15], [-2.4, 19, -16], 0.35, 0.1, 5, IRON, 255);
    mb.smooth(0, 0.8);
    occlude(mb, 48, 0.62);
    return finish(mb, {
      radius: 46,
      panel: 0.024,
      engines: eng,
      guns: guns,
      lights: [
        { p: [2.5, 22, -17], col: [255, 40, 40], blink: 1.1, phase: 0, size: 2.2 },
        { p: [21, -15.2, 22], col: [255, 80, 40], blink: 0, phase: 0, size: 1.6 },
        { p: [-21, -15.2, 22], col: [255, 80, 40], blink: 0, phase: 0, size: 1.6 },
        // stern running lights, so its outline reads from behind
        { p: [25.9, 0.5, -31.5], col: [255, 170, 90], blink: 0, phase: 0, size: 1.3 },
        { p: [-25.9, 0.5, -31.5], col: [255, 170, 90], blink: 0, phase: 0, size: 1.3 },
        { p: [0, 9.4, -33], col: [255, 60, 40], blink: 1.6, phase: 0.5, size: 1.5 }
      ],
      shield: [34, 22, 52]
    });
  }

  /* ---------------- the station ---------------- */

  var ST_LIGHT = [180, 186, 198];
  var ST_MID = [138, 144, 158];
  var ST_DARK = [80, 85, 98];
  var ST_DEEP = [44, 48, 58];
  var ST_ACCENT = [196, 130, 60];
  var WIN_WARM = [255, 214, 150];
  var WIN_COOL = [150, 220, 255];
  var PV = [34, 52, 104];

  /**
   * ANVIL, the ore refinery the raiders are after: a plated spine 900 m long with a command block at
   * the bow, a reactor at the stern, a habitat ring that turns, solar wings, radiators, docking arms,
   * turrets, and lit windows by the thousand.
   */
  function buildStation() {
    var mb = new R3.MeshBuilder(60000, 90000);
    var rnd = new Bake.Rand(808);
    var lights = [];
    var SIDES = 12;
    var R = 42;
    var Z0 = -400;
    var Z1 = 400;
    var SEG = 8;
    var segL = (Z1 - Z0) / SEG;
    var i;
    var f;
    mb.mat = PANEL;
    // the spine, section by section, with raised collars between
    for (i = 0; i < SEG; i++) {
      var za = Z0 + i * segL + 3;
      var zb = Z0 + (i + 1) * segL - 3;
      loft(mb, [ringZ(za, R, R, SIDES, 0, Math.PI / SIDES), ringZ(zb, R, R, SIDES, 0, Math.PI / SIDES)],
        i === 2 || i === 5 ? ST_MID : ST_LIGHT, 255, null, true, true);
      if (i > 0) {
        loft(mb, [ringZ(za - 6, R + 6, R + 6, SIDES, 0, Math.PI / SIDES), ringZ(za, R + 6, R + 6, SIDES, 0, Math.PI / SIDES)],
          ST_DARK, 255, null, false, false);
      }
    }
    mb.smooth(0, 0.8);
    // windows: lit runs along the spine's faces - long enough to read as lines of light from 2 km
    mb.mat = PLAIN;
    for (i = 0; i < SEG; i++) {
      for (f = 0; f < SIDES; f++) {
        if (rnd.next() < 0.35) {
          continue;
        }
        var fa = ((f + 0.5) / SIDES) * Math.PI * 2 + Math.PI / SIDES;
        var nrm = [Math.cos(fa), Math.sin(fa), 0];
        var rr = R * Math.cos(Math.PI / SIDES) + 0.25;
        var tang = [-Math.sin(fa), Math.cos(fa), 0];
        var rows = 1 + Math.floor(rnd.next() * 3);
        for (var row = 0; row < rows; row++) {
          var off = (row - (rows - 1) / 2) * 6.4;
          var zr = Z0 + i * segL + 8 + rnd.next() * 10;
          var zend = Z0 + (i + 1) * segL - 8;
          var col = rnd.next() < 0.78 ? WIN_WARM : WIN_COOL;
          while (zr < zend - 6) {
            var run = Math.min(zend - zr, 14 + rnd.next() * 36);
            var cc = [nrm[0] * rr + tang[0] * off, nrm[1] * rr + tang[1] * off, zr + run / 2];
            decal(mb, cc, [0, 0, run / 2], [tang[0] * 1.3, tang[1] * 1.3, 0], nrm, col, 130 + Math.floor(rnd.next() * 40));
            zr += run + 7 + rnd.next() * 18;
          }
        }
      }
    }
    // greebles: boxes over the spine, none so small that it is a speck at half resolution
    mb.mat = PANEL;
    for (i = 0; i < 150; i++) {
      var ga = Math.floor(rnd.next() * SIDES);
      var gang = ((ga + 0.5) / SIDES) * Math.PI * 2 + Math.PI / SIDES;
      var gn = [Math.cos(gang), Math.sin(gang), 0];
      var gt = [-Math.sin(gang), Math.cos(gang), 0];
      var gz = Z0 + 6 + rnd.next() * (Z1 - Z0 - 12);
      var big = rnd.next() < 0.3;
      var gw = (big ? 5 : 3) + rnd.next() * (big ? 6 : 3);
      var gl = (big ? 10 : 5) + rnd.next() * (big ? 18 : 9);
      var gh = 0.6 + rnd.next() * (big ? 5 : 2.2);
      var go = (rnd.next() - 0.5) * 16;
      var base = R * Math.cos(Math.PI / SIDES);
      var gc = [gn[0] * (base + gh) + gt[0] * go, gn[1] * (base + gh) + gt[1] * go, gz];
      var gcol = rnd.next() < 0.6 ? ST_MID : ST_DARK;
      obox(mb, gc, [gt[0] * gw, gt[1] * gw, 0], [gn[0] * gh, gn[1] * gh, 0], [0, 0, gl], gcol, 255);
    }
    // pipes along the spine
    mb.mat = PLAIN;
    for (i = 0; i < 6; i++) {
      var pa = (i / 6) * Math.PI * 2 + 0.1;
      var pr = R + 2.5;
      cyl(mb, [Math.cos(pa) * pr, Math.sin(pa) * pr, Z0 + 10], [Math.cos(pa) * pr, Math.sin(pa) * pr, Z1 - 10], 1.3, 1.3, 6,
        i % 2 ? ST_ACCENT : ST_DEEP, 255);
    }
    // the bow: a stepped command block, its bridge, a hangar mouth, masts and a dish
    mb.mat = PANEL;
    litBox(mb, [0, 0, 445], [0, 0, 45], [58, 0, 0], [0, 34, 0], ST_LIGHT, rnd, true);
    litBox(mb, [0, 6, 505], [0, 0, 15], [42, 0, 0], [0, 26, 0], ST_MID, rnd, true);
    litBox(mb, [0, 46, 452], [0, 0, 26], [30, 0, 0], [0, 12, 0], ST_MID, rnd, true);
    litBox(mb, [0, 62, 448], [0, 0, 14], [18, 0, 0], [0, 6, 0], ST_DARK, rnd, false);
    mb.mat = PANEL;
    mb.mat = PLAIN;
    // hangar mouth: dark frame, glowing interior
    box(mb, 0, -10, 520.6, 30, 11, 0.5, ST_DEEP, 255);
    decal(mb, [0, -10, 521.2], [26, 0, 0], [0, 8.5, 0], [0, 0, 1], [190, 226, 255], 150);
    for (var hl = 0; hl < 7; hl++) {
      lights.push({ p: [-24 + hl * 8, -21.5, 521.5], col: [255, 190, 90], blink: 1.6, phase: hl * 0.12, size: 2.2 });
    }
    // bridge windows, a long lit band
    for (var bw = 0; bw < 14; bw++) {
      decal(mb, [-26 + bw * 4, 50, 478.3], [1.5, 0, 0], [0, 2.2, 0], [0, 0, 1], WIN_COOL, 140);
    }
    for (var lw = 0; lw < 22; lw++) {
      decal(mb, [58.3, -12 + (lw % 2) * 10, 410 + Math.floor(lw / 2) * 7.5], [0, 0, 2.2], [0, 1.6, 0], [1, 0, 0], WIN_WARM, 140);
      decal(mb, [-58.3, -12 + (lw % 2) * 10, 410 + Math.floor(lw / 2) * 7.5], [0, 0, 2.2], [0, 1.6, 0], [-1, 0, 0], WIN_WARM, 150);
    }
    cyl(mb, [12, 68, 446], [12, 128, 446], 1.6, 0.6, 5, ST_DARK, 255);
    cyl(mb, [-14, 68, 452], [-14, 100, 452], 1.2, 0.5, 5, ST_DARK, 255);
    lights.push({ p: [12, 129, 446], col: [255, 60, 50], blink: 1.4, phase: 0, size: 5 });
    lights.push({ p: [-14, 101, 452], col: [255, 255, 255], blink: 2.2, phase: 0.5, size: 4 });
    mb.mat = PANEL;
    cyl(mb, [-36, 40, 430], [-48, 58, 422], 2.0, 16, 10, ST_LIGHT, 255, null, [ST_DARK, 255]);
    // the stern: reactor drum, glowing ring, four thruster bells
    cyl(mb, [0, 0, -400], [0, 0, -470], 70, 72, 16, ST_MID, 255, [ST_DARK, 255], null);
    mb.mat = PLAIN;
    cyl(mb, [0, 0, -470], [0, 0, -478], 72, 64, 16, ST_DARK, 255, null, [ST_DEEP, 255]);
    cyl(mb, [0, 0, -478.5], [0, 0, -479.5], 50, 50, 24, [120, 200, 255], 20, null, [[120, 200, 255], 20]);
    for (var th = 0; th < 4; th++) {
      var ta = (th / 4) * Math.PI * 2 + Math.PI / 4;
      var tx = Math.cos(ta) * 46;
      var ty = Math.sin(ta) * 46;
      cyl(mb, [tx, ty, -476], [tx, ty, -500], 9, 15, 12, ST_DEEP, 255, null, [[150, 210, 255], 30]);
    }
    // the reactor drum's lit bands
    for (var rb = 0; rb < 16; rb++) {
      var rba = (rb / 16) * Math.PI * 2;
      decal(mb, [Math.cos(rba) * 71.4, Math.sin(rba) * 71.4, -435], [0, 0, 22], [-Math.sin(rba) * 3, Math.cos(rba) * 3, 0],
        [Math.cos(rba), Math.sin(rba), 0], [120, 200, 255], 170);
    }
    // radiators: four big fins at the stern quarter. Tubes of molten waste heat run out from the spine
    // and cool as they go - white-yellow at the root, dull red at the tip - between ribs, in frames;
    // evenly bright stripes read as paint.
    for (var rf = 0; rf < 4; rf++) {
      var ra = (rf / 4) * Math.PI * 2 + Math.PI / 4;
      var rcx = Math.cos(ra);
      var rcy = Math.sin(ra);
      var fin = function (r, side, z) {
        return [rcx * r - rcy * side, rcy * r + rcx * side, z];
      };
      mb.mat = PANEL;
      obox(mb, [rcx * 115, rcy * 115, -300], [rcx * 70, rcy * 70, 0], [-rcy * 1.0, rcx * 1.0, 0], [0, 0, 55], ST_DEEP, 255);
      mb.mat = METAL;
      // the frame round it, and ribs across at uneven spacings
      obox(mb, [rcx * 115, rcy * 115, -245], [rcx * 72, rcy * 72, 0], [-rcy * 2.2, rcx * 2.2, 0], [0, 0, 2.2], ST_MID, 255);
      obox(mb, [rcx * 115, rcy * 115, -355], [rcx * 72, rcy * 72, 0], [-rcy * 2.2, rcx * 2.2, 0], [0, 0, 2.2], ST_MID, 255);
      obox(mb, [rcx * 186, rcy * 186, -300], [rcx * 2, rcy * 2, 0], [-rcy * 2.6, rcx * 2.6, 0], [0, 0, 57], ST_LIGHT, 255);
      var ribs = [66, 88, 104, 131, 152, 170];
      for (var rib = 0; rib < ribs.length; rib++) {
        obox(mb, [rcx * ribs[rib], rcy * ribs[rib], -300], [rcx * 0.9, rcy * 0.9, 0], [-rcy * 2.4, rcx * 2.4, 0], [0, 0, 54],
          rib % 2 ? ST_DARK : ST_MID, 255);
      }
      mb.mat = PLAIN;
      var temps = [[255, 226, 150, 136], [255, 158, 62, 142], [232, 78, 26, 162], [128, 28, 16, 200]];
      var reach = [48, 84, 128, 178];
      for (var hs = -1; hs <= 1; hs += 2) {
        var hz = -350;
        for (var hc = 0; hc < 9; hc++) {
          // tubes in unequal pairs; every one cools a little differently
          var hw = hc % 3 === 1 ? 2.6 : 1.7;
          var far = 1 - 0.16 * rnd.next();
          for (var seg = 0; seg < 3; seg++) {
            var c0 = temps[seg];
            var c1 = temps[seg + 1];
            var r0 = 48 + (reach[seg] - 48) * far;
            var r1 = 48 + (reach[seg + 1] - 48) * far;
            quadG(mb, fin(r0, hs * 1.5, hz - hw), fin(r0, hs * 1.5, hz + hw), fin(r1, hs * 1.5, hz + hw), fin(r1, hs * 1.5, hz - hw),
              c0, c0, c1, c1, fin(115, 0, hz));
          }
          hz += hc % 2 ? 14.5 : 9.5;
        }
      }
    }
    // solar wings: two masts with four panels each side
    for (var sw = -1; sw <= 1; sw += 2) {
      litBox(mb, [sw * 270, 0, 200], [230, 0, 0], [0, 3, 0], [0, 0, 3], ST_MID, rnd, false);
      for (var sp = 0; sp < 4; sp++) {
        var spx = sw * (95 + sp * 112);
        mb.mat = PANEL;
        for (var sv = -1; sv <= 1; sv += 2) {
          // cells in a silver frame: a single blue sheet looked like a missing texture
          mb.mat = METAL;
          box(mb, spx, 0, 200 + sv * 48, 51, 1.0, 43, ST_MID, 255);
          mb.mat = GLASS;
          for (var cx0 = 0; cx0 < 5; cx0++) {
            for (var cz0 = 0; cz0 < 3; cz0++) {
              var shade = 0.72 + 0.5 * rnd.next();
              for (var sf = -1; sf <= 1; sf += 2) {
                decal(mb, [spx - 40 + cx0 * 20, sf * 1.15, 200 + sv * 48 - 27.5 + cz0 * 27.5], [9, 0, 0], [0, 0, 12.6], [0, sf, 0],
                  [PV[0] * shade, PV[1] * shade, PV[2] * shade], 255);
              }
            }
          }
        }
      }
      lights.push({ p: [sw * 500, 0, 200], col: sw < 0 ? [60, 255, 120] : [255, 60, 50], blink: 0, phase: 0, size: 6 });
    }
    // docking arms with clamps and beacons
    mb.mat = PANEL;
    var armA = [Math.PI / 2, Math.PI * 7 / 6, Math.PI * 11 / 6];
    for (var da = 0; da < 3; da++) {
      var ax = Math.cos(armA[da]);
      var ay = Math.sin(armA[da]);
      litBox(mb, [ax * 110, ay * 110, 300], [ax * 68, ay * 68, 0], [-ay * 4, ax * 4, 0], [0, 0, 5], ST_MID, rnd, true);
      litBox(mb, [ax * 182, ay * 182, 300], [-ay * 16, ax * 16, 0], [ax * 8, ay * 8, 0], [0, 0, 16], ST_MID, rnd, true);
      // the clamp's mouth: a lit docking collar on its outer face
      decal(mb, [ax * 190.3, ay * 190.3, 300], [-ay * 11, ax * 11, 0], [0, 0, 11], [ax, ay, 0], [150, 220, 255], 150);
      lights.push({ p: [ax * 192, ay * 192, 300], col: [255, 90, 40], blink: 1.0, phase: da * 0.33, size: 5 });
    }
    // ore silos: fat tanks in a cradle, some lit by what is inside them
    var silo = [[1, 0.35, -40, 15, 46], [-1, 0.5, 150, 13, 40], [0.7, -0.75, 200, 17, 34], [-0.8, -0.6, -60, 14, 52], [0.25, 1, 215, 11, 30]];
    for (var si = 0; si < silo.length; si++) {
      var so = silo[si];
      var sl0 = Math.sqrt(so[0] * so[0] + so[1] * so[1]);
      var sx0 = so[0] / sl0 * (R + 8 + so[3]);
      var sy0 = so[1] / sl0 * (R + 8 + so[3]);
      var g0 = mb.nv;
      mb.mat = PANEL;
      loft(mb, [ringZ(so[2] - so[4] - so[3] * 0.8, so[3] * 0.4, so[3] * 0.4, 14, 0), ringZ(so[2] - so[4] - so[3] * 0.4, so[3] * 0.8, so[3] * 0.8, 14, 0),
        ringZ(so[2] - so[4], so[3], so[3], 14, 0), ringZ(so[2] + so[4], so[3], so[3], 14, 0),
        ringZ(so[2] + so[4] + so[3] * 0.4, so[3] * 0.8, so[3] * 0.8, 14, 0), ringZ(so[2] + so[4] + so[3] * 0.8, so[3] * 0.4, so[3] * 0.4, 14, 0)],
      si % 2 ? ST_LIGHT : ST_MID, 255, function (r) {
        return r === 2 ? (si % 2 ? ST_LIGHT : ST_MID) : ST_ACCENT;
      });
      mb.smooth(g0, 0.8);
      mb.mat = METAL;
      for (var sb = 0; sb < 3; sb++) {
        var bz = so[2] + (sb - 1) * so[4] * 0.7;
        loft(mb, [ringZ(bz - 1.6, so[3] + 1.4, so[3] + 1.4, 14, 0), ringZ(bz + 1.6, so[3] + 1.4, so[3] + 1.4, 14, 0)], ST_DARK, 255);
        obox(mb, [0, 0, bz], [so[0] / sl0 * 0.5, so[1] / sl0 * 0.5, 0], [0, 0, 1], [0, 0.5, 0], ST_DARK, 255);
      }
      // it was built on the axis: move it out to its cradle
      for (var mv = g0; mv < mb.nv; mv++) {
        mb.f[mv * 5] += sx0;
        mb.f[mv * 5 + 1] += sy0;
      }
      mb.mat = METAL;
      obox(mb, [sx0 * 0.62, sy0 * 0.62, so[2] - so[4] * 0.5], [sx0 * 0.22, sy0 * 0.22, 0], [-so[1] / sl0 * 2.5, so[0] / sl0 * 2.5, 0], [0, 0, 3], ST_DARK, 255);
      obox(mb, [sx0 * 0.62, sy0 * 0.62, so[2] + so[4] * 0.5], [sx0 * 0.22, sy0 * 0.22, 0], [-so[1] / sl0 * 2.5, so[0] / sl0 * 2.5, 0], [0, 0, 3], ST_DARK, 255);
    }
    // painted section bands: one orange collar and two hazard rings give the spine a scale
    mb.mat = PANEL;
    loft(mb, [ringZ(92, R + 0.8, R + 0.8, SIDES, 0, Math.PI / SIDES), ringZ(108, R + 0.8, R + 0.8, SIDES, 0, Math.PI / SIDES)],
      ST_ACCENT, 255, null, false, false);
    loft(mb, [ringZ(-208, R + 0.8, R + 0.8, SIDES, 0, Math.PI / SIDES), ringZ(-202, R + 0.8, R + 0.8, SIDES, 0, Math.PI / SIDES)],
      ST_ACCENT, 255, null, false, false);
    // turrets: drums with twin barrels on the spine
    var turrets = [];
    var tp = [[0, 1, -250], [0, -1, -250], [1, 0, 60], [-1, 0, 60], [0, 1, 330], [0, -1, 330]];
    for (var tt = 0; tt < tp.length; tt++) {
      var tn = tp[tt];
      var tb = [tn[0] * (R + 3), tn[1] * (R + 3), tn[2]];
      mb.mat = PANEL;
      cyl(mb, [tb[0] - tn[0] * 2, tb[1] - tn[1] * 2, tb[2]], [tb[0] + tn[0] * 6, tb[1] + tn[1] * 6, tb[2]], 11, 9, 10,
        ST_DARK, 255, null, [ST_MID, 255]);
      mb.mat = PLAIN;
      for (var tb2 = -1; tb2 <= 1; tb2 += 2) {
        var side = [tn[1] * tb2 * 3, -tn[0] * tb2 * 3, 0];
        cyl(mb, [tb[0] + tn[0] * 4 + side[0], tb[1] + tn[1] * 4 + side[1], tb[2] + 4],
          [tb[0] + tn[0] * 6 + side[0], tb[1] + tn[1] * 6 + side[1], tb[2] + 30], 1.3, 1.0, 6, ST_DEEP, 255, null, [ST_DEEP, 255]);
      }
      turrets.push([tb[0] + tn[0] * 6, tb[1] + tn[1] * 6, tb[2] + 31]);
    }
    // floodlights along the flanks
    for (var fl = 0; fl < 10; fl++) {
      var flz = Z0 + 40 + fl * 80;
      var fls = fl % 2 ? 1 : -1;
      lights.push({ p: [fls * (R + 8), 12, flz], col: [255, 236, 200], blink: 0, phase: 0, size: 6 });
    }
    // running lights down the spine's back, chasing toward the bow
    for (var rl = 0; rl < 12; rl++) {
      lights.push({ p: [0, R + 7, Z0 + 30 + rl * 68], col: [255, 255, 255], blink: 2.4, phase: rl * 0.06, size: 3.2 });
      lights.push({ p: [0, -R - 7, Z0 + 30 + rl * 68], col: [255, 255, 255], blink: 2.4, phase: rl * 0.06 + 0.5, size: 3.2 });
    }
    occlude(mb, 90, 0.55);
    var m = finish(mb, {
      radius: 560,
      // plates about 20 m across: smaller ones were a grey check from anywhere on the loop
      panel: 1 / 112,
      engines: [{ p: [0, 0, -480], r: 52, col: [120, 200, 255] }],
      guns: turrets,
      lights: lights,
      shield: null
    });
    m.spin = buildHabitat();
    return m;
  }

  /** The habitat ring: its own mesh so it can turn. Centred on the spine at z = -150. */
  function buildHabitat() {
    var mb = new R3.MeshBuilder(30000, 45000);
    var rnd = new Bake.Rand(919);
    var N = 48;
    var RR = 215;
    var TH = 20;
    var HW = 22;
    var zc = -150;
    mb.mat = PANEL;
    var inner = [];
    var outer = [];
    for (var i = 0; i < N; i++) {
      var a = (i / N) * Math.PI * 2;
      inner.push([Math.cos(a), Math.sin(a)]);
    }
    for (var s = 0; s < N; s++) {
      var A = inner[s];
      var B = inner[(s + 1) % N];
      var r0 = RR - TH / 2;
      var r1 = RR + TH / 2;
      var k = [
        [A[0] * r0, A[1] * r0, zc - HW], [B[0] * r0, B[1] * r0, zc - HW], [B[0] * r1, B[1] * r1, zc - HW], [A[0] * r1, A[1] * r1, zc - HW],
        [A[0] * r0, A[1] * r0, zc + HW], [B[0] * r0, B[1] * r0, zc + HW], [B[0] * r1, B[1] * r1, zc + HW], [A[0] * r1, A[1] * r1, zc + HW]
      ];
      // a long run of one paint, then a short run of the other: every other segment was a checkerboard
      hexa(mb, k, (s % 16) < 3 ? ST_MID : ST_LIGHT, 255);
      // windows in rows on both faces
      mb.mat = PLAIN;
      var mid = [(A[0] + B[0]) / 2, (A[1] + B[1]) / 2];
      var ml = Math.sqrt(mid[0] * mid[0] + mid[1] * mid[1]);
      var tg = [-mid[1] / ml, mid[0] / ml, 0];
      for (var face = -1; face <= 1; face += 2) {
        for (var wr = 0; wr < 2; wr++) {
          for (var wc = 0; wc < 2; wc++) {
            if (rnd.next() < 0.3) {
              continue;
            }
            // galleries, not portholes: portholes were single pixels
            var rad = RR - 5 + wr * 9;
            var along = (wc - 0.5) * 13.5;
            var c = [mid[0] / ml * rad + tg[0] * along, mid[1] / ml * rad + tg[1] * along, zc + face * (HW + 0.25)];
            decal(mb, c, [tg[0] * 5.4, tg[1] * 5.4, 0], [mid[0] / ml * 1.7, mid[1] / ml * 1.7, 0], [0, 0, face],
              rnd.next() < 0.85 ? WIN_WARM : WIN_COOL, 135 + Math.floor(rnd.next() * 35));
          }
        }
      }
      mb.mat = PANEL;
      if (s % 3 === 0) {
        // fins on the rim
        obox(mb, [mid[0] / ml * (RR + TH / 2 + 3), mid[1] / ml * (RR + TH / 2 + 3), zc],
          [mid[0] / ml * 3, mid[1] / ml * 3, 0], [tg[0] * 2, tg[1] * 2, 0], [0, 0, HW * 0.7], ST_DARK, 255);
      }
    }
    // four spokes
    for (var sp = 0; sp < 4; sp++) {
      var sa = (sp / 4) * Math.PI * 2 + Math.PI / 4;
      var cx = Math.cos(sa);
      var cy = Math.sin(sa);
      obox(mb, [cx * 128, cy * 128, zc], [cx * 80, cy * 80, 0], [-cy * 5, cx * 5, 0], [0, 0, 6], ST_DARK, 255);
    }
    occlude(mb, 60, 0.5);
    var mesh = R3.upload(mb);
    return { mesh: mesh, tris: mb.ni / 3, axis: 'z', rate: 0.05 };
  }

  /* ---------------- rocks ---------------- */

  /**
   * The ore the station is here for: cratered asteroids off to the side of the loop, in a few static
   * meshes, so passing them shows speed for one draw each. `clear(x, y, z, size)` says whether a rock
   * may be there: out of the flight corridor, and never in the middle of the view, where the target
   * and its bracket are. They are dark and cool, so none is mistaken for a target.
   */
  function rocks(path, clear) {
    var rnd = new Bake.Rand(4242);
    var t = (1 + Math.sqrt(5)) / 2;
    var ico = [[-1, t, 0], [1, t, 0], [-1, -t, 0], [1, -t, 0], [0, -1, t], [0, 1, t], [0, -1, -t], [0, 1, -t],
      [t, 0, -1], [t, 0, 1], [-t, 0, -1], [-t, 0, 1]];
    var tri = [[0, 11, 5], [0, 5, 1], [0, 1, 7], [0, 7, 10], [0, 10, 11], [1, 5, 9], [5, 11, 4], [11, 10, 2], [10, 7, 6],
      [7, 1, 8], [3, 9, 4], [3, 4, 2], [3, 2, 6], [3, 6, 8], [3, 8, 9], [4, 9, 5], [2, 4, 11], [6, 2, 10], [8, 6, 7], [9, 8, 1]];
    var out = [];
    var at = [0, 0, 0];
    var FIELDS = 5;
    var EACH = 7;
    for (var fd = 0; fd < FIELDS; fd++) {
      var mb = new R3.MeshBuilder(16000, 16000);
      var mid = [0, 0, 0];
      path((fd + 0.3 + 0.4 * rnd.next()) / FIELDS, mid);
      var far = 0;
      for (var n = 0; n < EACH; n++) {
        var big = n < 2;
        var size = big ? 36 + rnd.next() * 40 : 9 + rnd.next() * rnd.next() * 26;
        var ok = false;
        for (var tries = 0; tries < 220 && !ok; tries++) {
          at[0] = mid[0] + (rnd.next() - 0.5) * 1300;
          at[1] = mid[1] + (rnd.next() - 0.5) * 1900;
          at[2] = mid[2] + (rnd.next() - 0.5) * 1300;
          ok = (Math.sqrt(at[0] * at[0] + at[1] * at[1]) > 330 + size || Math.abs(at[2]) > 620 + size)
            && clear(at[0], at[1], at[2], size * 1.35);
        }
        if (!ok) {
          continue;
        }
        far = Math.max(far, size * 1.5 + Math.sqrt(Math.pow(at[0] - mid[0], 2) + Math.pow(at[1] - mid[1], 2) + Math.pow(at[2] - mid[2], 2)));
        rock(mb, at[0] - mid[0], at[1] - mid[1], at[2] - mid[2], size, rnd, ico, tri, big);
      }
      if (mb.ni) {
        out.push({ mesh: R3.upload(mb), tris: mb.ni / 3, at: mid, radius: far });
      }
    }
    return out;
  }

  function rock(mb, x, y, z, size, rnd, ico, tri, big) {
    var from = mb.nv;
    var seed = rnd.next() * 60;
    var sq = [0.75 + rnd.next() * 0.5, 0.65 + rnd.next() * 0.45, 0.75 + rnd.next() * 0.5];
    var g = 0.85 + 0.3 * rnd.next();
    var col = [96 * g, 106 * g, 124 * g];
    // a few craters big enough to change its outline
    var bowls = [];
    for (var w = 0; w < 4; w++) {
      var a0 = rnd.next() * 6.28;
      var h0 = rnd.next() * 2 - 1;
      var q0 = Math.sqrt(1 - h0 * h0);
      bowls.push([Math.cos(a0) * q0, h0, Math.sin(a0) * q0, 0.82 + rnd.next() * 0.12]);
    }
    var put = function (a) {
      var l = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
      var u = [a[0] / l, a[1] / l, a[2] / l];
      var r = 1 + 0.42 * Bake.n3(u[0] * 1.6 + seed, u[1] * 1.6, u[2] * 1.6) + 0.12 * Bake.n3(u[0] * 4 + seed, u[1] * 4, u[2] * 4 + 7);
      for (var i = 0; i < bowls.length; i++) {
        var b = bowls[i];
        var c = u[0] * b[0] + u[1] * b[1] + u[2] * b[2];
        if (c > b[3]) {
          r -= 0.26 * Math.sqrt((c - b[3]) / (1 - b[3]));
        }
      }
      return [x + u[0] * r * size * sq[0], y + u[1] * r * size * sq[1], z + u[2] * r * size * sq[2]];
    };
    var emit = function (a, b, c, depth) {
      if (depth > 0) {
        var ab = mix3(a, b, 0.5);
        var bc = mix3(b, c, 0.5);
        var ca = mix3(c, a, 0.5);
        emit(a, ab, ca, depth - 1);
        emit(ab, b, bc, depth - 1);
        emit(ca, bc, c, depth - 1);
        emit(ab, bc, ca, depth - 1);
        return;
      }
      var A = put(a);
      var B = put(b);
      var C0 = put(c);
      mb.face(A[0], A[1], A[2], B[0], B[1], B[2], C0[0], C0[1], C0[2], col, 255, x, y, z);
    };
    mb.mat = PANEL;           // Scene.tex.rock is laid on it the way plating is on a hull
    for (var i = 0; i < tri.length; i++) {
      emit(ico[tri[i][0]], ico[tri[i][1]], ico[tri[i][2]], big ? 2 : 1);
    }
    // rounded all over: worn stone, no facets
    mb.smooth(from, -0.2);
  }

  /* ---------------- the interface ---------------- */

  var BUILDERS = { player: buildPlayer, raider: buildRaider, gunship: buildGunship, station: buildStation };

  function get(kind) {
    if (!models[kind]) {
      models[kind] = BUILDERS[kind]();
    }
    return models[kind];
  }

  function define(kind, model) {
    models[kind] = model;
  }

  /** Drop every GPU model (after a lost context); they rebuild on next use. */
  function reset() {
    models = {};
  }

  return { get: get, define: define, reset: reset, rocks: rocks, kinds: ['player', 'raider', 'gunship', 'station'] };
})();
