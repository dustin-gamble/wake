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

  var PANEL = 127;
  var PLAIN = 0;
  var GLASS = -127;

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
  var WHITE = [196, 202, 212];
  var PALE = [150, 158, 172];
  var MIDG = [104, 112, 128];
  var DARK = [52, 58, 70];
  var GUN = [46, 50, 58];
  var TEAL = [40, 214, 200];
  var TEAL_DIM = [40, 150, 150];
  var CANOPY = [30, 52, 72];
  var ENG_CYAN = [120, 226, 255];

  function buildPlayer() {
    var mb = new R3.MeshBuilder(6000, 9000);
    // Fuselage: flattened hexagons from tail to nose. Plated.
    mb.mat = PANEL;
    var fus = [hexZ(-4.7, 1.2, 0.9, 0.05), hexZ(-2.2, 1.45, 1.08, 0.1), hexZ(0.6, 1.22, 1.0, 0.12),
      hexZ(3.2, 0.72, 0.62, 0.04), hexZ(5.7, 0.12, 0.12, -0.08)];
    loft(mb, fus, WHITE, 255, function (i, k) {
      // a pale spine, mid-grey flanks, a dark belly; the teal stripe runs down the top
      if (k === 1) {
        return i === 1 ? TEAL_DIM : WHITE;
      }
      if (k === 0 || k === 2) {
        return PALE;
      }
      return k === 4 ? DARK : MIDG;
    }, false, false, DARK);
    // A dark intake scoop under each side of the nose.
    hexa(mb, [[0.95, -0.15, 1.6], [1.25, -0.15, 1.2], [1.25, -0.62, 1.2], [0.8, -0.62, 1.6],
      [0.95, -0.15, -1.2], [1.4, -0.15, -1.3], [1.4, -0.72, -1.3], [0.8, -0.72, -1.2]], DARK, 255);
    hexa(mb, mirrorX([[0.95, -0.15, 1.6], [1.25, -0.15, 1.2], [1.25, -0.62, 1.2], [0.8, -0.62, 1.6],
      [0.95, -0.15, -1.2], [1.4, -0.15, -1.3], [1.4, -0.72, -1.3], [0.8, -0.72, -1.2]]), DARK, 255);
    // Canopy: glass, a dark visor with the sky in its highlight.
    mb.mat = GLASS;
    var can = [ringZ(-0.7, 0.32, 0.16, 8, 1.12), ringZ(0.4, 0.5, 0.46, 8, 1.14), ringZ(1.9, 0.42, 0.36, 8, 1.0),
      ringZ(3.0, 0.14, 0.1, 8, 0.72)];
    for (var ci = 0; ci < can.length; ci++) {
      for (var cj = 0; cj < can[ci].length; cj++) {
        if (can[ci][cj][1] < 1.0 - ci * 0.06) {
          can[ci][cj][1] = 1.0 - ci * 0.06;   // flat bottom sitting on the fuselage
        }
      }
    }
    loft(mb, can, CANOPY, 255);
    mb.mat = PANEL;
    // Swept wings with a slight droop, and a teal glow strip along each leading edge.
    var wingR = [[1.1, 0.18, 0.7], [1.1, 0.18, -3.7], [1.1, -0.12, -3.7], [1.1, -0.12, 0.7]];
    var wingT = [[6.1, -0.28, -2.55], [6.1, -0.28, -4.35], [6.1, -0.4, -4.35], [6.1, -0.4, -2.55]];
    var wk = [wingR[0], wingR[1], wingR[2], wingR[3], wingT[0], wingT[1], wingT[2], wingT[3]];
    var wc = [DARK, PALE, WHITE, DARK, MIDG, PALE];
    hexa(mb, wk, WHITE, 255, wc);
    hexa(mb, mirrorX(wk), WHITE, 255, wc);
    mb.mat = PLAIN;
    for (var side = -1; side <= 1; side += 2) {
      // leading-edge strip, raised a hair off the wing's top face
      var s0 = [1.4 * side, 0.2, 0.25];
      var s1 = [5.9 * side, -0.25, -2.6];
      hexa(mb, [[s0[0], s0[1], s0[2]], [s1[0], s1[1], s1[2]], [s1[0], s1[1] + 0.06, s1[2] - 0.22],
        [s0[0], s0[1] + 0.06, s0[2] - 0.32], [s0[0], s0[1] - 0.04, s0[2]], [s1[0], s1[1] - 0.04, s1[2]],
        [s1[0], s1[1] + 0.02, s1[2] - 0.22], [s0[0], s0[1] + 0.02, s0[2] - 0.32]], TEAL, 150);
      // wingtip gun pods and barrels
      mb.mat = PANEL;
      cyl(mb, [6.15 * side, -0.34, -4.7], [6.15 * side, -0.34, -1.6], 0.24, 0.22, 6, PALE, 255, [DARK, 255], [DARK, 255]);
      mb.mat = PLAIN;
      cyl(mb, [6.15 * side, -0.34, -1.6], [6.15 * side, -0.34, 1.0], 0.08, 0.07, 5, GUN, 255, null, [GUN, 255]);
      // engine nacelle: plated body, dark intake lip, glowing exhaust
      mb.mat = PANEL;
      var nx = 1.85 * side;
      cyl(mb, [nx, 0.05, -1.0], [nx, 0.05, -5.0], 0.62, 0.72, 10, MIDG, 255, [DARK, 255], null);
      mb.mat = PLAIN;
      cyl(mb, [nx, 0.05, -5.0], [nx, 0.05, -5.55], 0.72, 0.62, 10, DARK, 255, null, [ENG_CYAN, 0]);
      cyl(mb, [nx, 0.05, -0.75], [nx, 0.05, -1.0], 0.5, 0.62, 10, DARK, 255, [GUN, 255], null);
      // canted tail fin
      mb.mat = PANEL;
      hexa(mb, [[nx + 0.08 * side, 0.55, -2.2], [nx + 0.08 * side, 0.55, -4.6], [nx - 0.08 * side, 0.55, -4.6],
        [nx - 0.08 * side, 0.55, -2.2], [nx + 0.62 * side, 2.05, -4.0], [nx + 0.62 * side, 2.05, -5.0],
        [nx + 0.5 * side, 2.05, -5.0], [nx + 0.5 * side, 2.05, -4.0]], WHITE, 255, [WHITE, TEAL, WHITE, WHITE, WHITE, WHITE]);
      mb.mat = PLAIN;
    }
    // Spine details: an antenna and a sensor block.
    box(mb, 0, 1.22, -2.6, 0.32, 0.14, 0.7, DARK, 255);
    cyl(mb, [0, 1.3, -3.0], [0, 1.95, -3.6], 0.04, 0.02, 4, GUN, 255);
    // Nose sensor tip, faintly lit.
    cyl(mb, [0, -0.08, 5.6], [0, -0.08, 6.1], 0.1, 0.03, 5, TEAL, 200);
    return finish(mb, {
      radius: 7.5,
      panel: 0.42,
      engines: [{ p: [1.85, 0.05, -5.6], r: 0.62, col: ENG_CYAN }, { p: [-1.85, 0.05, -5.6], r: 0.62, col: ENG_CYAN }],
      guns: [[6.15, -0.34, 1.1], [-6.15, -0.34, 1.1]],
      lights: [
        { p: [6.15, -0.34, -4.8], col: [255, 60, 50], blink: 0, phase: 0, size: 0.6 },
        { p: [-6.15, -0.34, -4.8], col: [60, 255, 120], blink: 0, phase: 0, size: 0.6 },
        { p: [0, 1.95, -3.6], col: [255, 255, 255], blink: 1.3, phase: 0, size: 0.7 }
      ],
      shield: [7.2, 3.2, 7.6]
    });
  }

  /* ---------------- the raiders: hostile fighters ---------------- */

  var RAID_HULL = [96, 90, 102];
  var RAID_DARK = [40, 37, 45];
  var CRIMSON = [168, 30, 38];
  var RAID_GLOW = [255, 60, 44];
  var ENG_RED = [255, 96, 40];
  // an enemy nozzle's throat: dark, warm and only faintly glowing. Painted ENG_RED it was lit by the
  // sun as a bright orange plate, whatever its emission; the engine sprite is the glow now.
  var THROAT = [110, 44, 28];
  var RAIDER_SCALE = 3.4;

  function buildRaider() {
    var mb = new R3.MeshBuilder(6000, 9000);
    mb.mat = PANEL;
    // The pod: an eight-sided armoured egg, crimson plates down its back.
    var pod = [ringZ(-3.6, 0.7, 0.7, 8, 0, Math.PI / 8), ringZ(-1.6, 1.35, 1.2, 8, 0, Math.PI / 8),
      ringZ(1.0, 1.25, 1.1, 8, 0.05, Math.PI / 8), ringZ(2.9, 0.62, 0.55, 8, 0, Math.PI / 8),
      ringZ(3.9, 0.16, 0.14, 8, -0.05, Math.PI / 8)];
    loft(mb, pod, RAID_HULL, 255, function (i, k) {
      return (k === 1 || k === 2) && i < 3 ? CRIMSON : (k >= 5 ? RAID_DARK : RAID_HULL);
    });
    var tips = [];
    // Four forward-raking blades in an X: the claws.
    for (var b = 0; b < 4; b++) {
      var ang = Math.PI / 4 + (b * Math.PI) / 2;
      var ca = Math.cos(ang);
      var sa = Math.sin(ang);
      // blade frame: out (radial), across (thickness), along z
      var out = [ca, sa, 0];
      var acr = [-sa, ca, 0];
      // Wedge-section blades: wide across at the root, so from behind (where the player sees them)
      // the X has body rather than four hairlines.
      var root0 = 0.9;
      var tip = 5.6;
      var tR = 0.75;
      var tT = 0.18;
      var pt = function (r, z, t) {
        return [out[0] * r + acr[0] * t, out[1] * r + acr[1] * t, z];
      };
      hexa(mb, [pt(root0, 1.2, tR), pt(root0, -2.6, tR), pt(root0, -2.6, -tR), pt(root0, 1.2, -tR),
        pt(tip, 3.1, tT), pt(tip - 0.4, 0.4, tT), pt(tip - 0.4, 0.4, -tT), pt(tip, 3.1, -tT)],
      CRIMSON, 255, [RAID_DARK, CRIMSON, CRIMSON, RAID_DARK, CRIMSON, RAID_DARK]);
      // glowing edge on each claw's inner lip
      mb.mat = PLAIN;
      hexa(mb, [pt(1.8, 1.6, 0.1), pt(1.8, 1.2, 0.1), pt(1.8, 1.2, -0.1), pt(1.8, 1.6, -0.1),
        pt(tip - 0.1, 3.15, 0.05), pt(tip - 0.2, 2.75, 0.05), pt(tip - 0.2, 2.75, -0.05), pt(tip - 0.1, 3.15, -0.05)],
      RAID_GLOW, 150);
      tips.push([pt(tip - 0.05, 3.1, 0)[0], pt(tip - 0.05, 3.1, 0)[1], 3.1]);
      // a stubby cannon under every other claw
      if (b % 2 === 0) {
        cyl(mb, pt(2.6, -0.6, 0), pt(2.6, 2.4, 0), 0.12, 0.1, 5, RAID_DARK, 255, null, [RAID_DARK, 255]);
      }
      mb.mat = PANEL;
    }
    // The eye: a red slit on the nose.
    mb.mat = PLAIN;
    hexa(mb, [[0.55, 0.22, 2.75], [-0.55, 0.22, 2.75], [-0.55, 0.05, 2.75], [0.55, 0.05, 2.75],
      [0.32, 0.2, 3.35], [-0.32, 0.2, 3.35], [-0.32, 0.07, 3.35], [0.32, 0.07, 3.35]], RAID_GLOW, 130);
    // Engine: a heavy bell with a red-hot core.
    // the nozzle's mouth glows only dimly: the engine sprite is the glow (a full-bright cap was a flat
    // orange disc up close)
    cyl(mb, [0, 0, -3.4], [0, 0, -4.6], 0.75, 0.95, 12, RAID_DARK, 255, null, [THROAT, 80]);
    // Spines on the back.
    cyl(mb, [0, 1.1, -0.6], [0, 2.1, -2.4], 0.14, 0.03, 4, RAID_DARK, 255);
    cyl(mb, [0, -1.05, -0.6], [0, -1.8, -2.2], 0.12, 0.03, 4, RAID_DARK, 255);
    // Built at fighter size, flown at 3.4x (27 m tip to tip): at 60-160 m that is 110-300 px across.
    var K = RAIDER_SCALE;
    scaleBuilt(mb, K);
    return finish(mb, {
      radius: 6.5 * K,
      panel: 0.45 / K,
      engines: [{ p: sc3([0, 0, -4.7], K), r: 1.05 * K, col: ENG_RED }],
      guns: [sc3([1.84, 1.84, 2.6], K), sc3([-1.84, -1.84, 2.6], K)],
      // the four claw tips glow: an X of red points that reads as a raider at any range
      lights: [{ p: sc3([0, 2.1, -2.4], K), col: [255, 50, 40], blink: 0.9, phase: 0.3, size: 0.8 * K },
        { p: sc3(tips[0], K), col: [255, 70, 50], blink: 0, phase: 0, size: 0.55 * K },
        { p: sc3(tips[1], K), col: [255, 70, 50], blink: 0, phase: 0, size: 0.55 * K },
        { p: sc3(tips[2], K), col: [255, 70, 50], blink: 0, phase: 0, size: 0.55 * K },
        { p: sc3(tips[3], K), col: [255, 70, 50], blink: 0, phase: 0, size: 0.55 * K }],
      shield: null
    });
  }

  /* ---------------- the gunship ---------------- */

  // Lighter than it looks: we mostly chase it, so we see its shadowed stern.
  var GS_HULL = [112, 100, 106];
  var GS_DARK = [58, 52, 60];
  var GS_RED = [172, 44, 52];

  function buildGunship() {
    var mb = new R3.MeshBuilder(20000, 30000);
    mb.mat = PANEL;
    var hull = [hexZ(-33, 11, 6.5, 0), hexZ(-14, 15, 8, 0.5), hexZ(8, 13, 7, 0.4), hexZ(26, 7, 4, 0), hexZ(36, 2.2, 1.6, -0.5)];
    loft(mb, hull, GS_HULL, 255, function (i, k) {
      return k === 1 || k === 2 ? GS_RED : (k >= 4 ? GS_DARK : GS_HULL);
    });
    // The split prow: two mandibles.
    for (var s = -1; s <= 1; s += 2) {
      hexa(mb, [[4 * s, 1.5, 24], [9 * s, 1.5, 22], [9 * s, -2.5, 22], [4 * s, -2.5, 24],
        [3.2 * s, 0.6, 44], [4.6 * s, 0.6, 43], [4.6 * s, -1.2, 43], [3.2 * s, -1.2, 44]], GS_DARK, 255,
      [GS_DARK, GS_RED, GS_DARK, GS_RED, GS_DARK, GS_DARK]);
      // armoured sponsons along each flank
      hexa(mb, [[14 * s, 3, 14], [19 * s, 2, 10], [19 * s, -4, 10], [14 * s, -5, 14],
        [15 * s, 4, -26], [21 * s, 3, -24], [21 * s, -5, -24], [15 * s, -6, -26]], GS_HULL, 255,
      [GS_HULL, GS_DARK, GS_RED, GS_HULL, GS_DARK, GS_HULL]);
      // red-hot vents down the sponson
      mb.mat = PLAIN;
      for (var v = 0; v < 6; v++) {
        var z = 6 - v * 5.2;
        decal(mb, [21.0 * s + 0.15 * s, -0.8, z - 1.5 - v * 0.2], [0, 0, 1.6], [0, 0.55, 0], [s, 0, 0], RAID_GLOW, 150);
      }
      // and two exhaust slits on its stern, the face we chase
      for (var sl = 0; sl < 2; sl++) {
        decal(mb, [18 * s + 0.05 * s, 1.2 - sl * 3.6, -25.15], [s * 2.3 * 0.949, 0, 2.3 * 0.316], [0, 0.42, 0],
          [s * 0.316, 0, -0.949], RAID_GLOW, 160);
      }
      mb.mat = PANEL;
    }
    // The bridge tower, with a band of lit ports.
    hexa(mb, [[5, 7.5, -4], [-5, 7.5, -4], [-5, 7.5, -20], [5, 7.5, -20],
      [3.5, 14, -7], [-3.5, 14, -7], [-3.5, 14, -18], [3.5, 14, -18]], GS_HULL, 255);
    mb.mat = PLAIN;
    for (var w = 0; w < 7; w++) {
      decal(mb, [3.0 - w * 1.0, 12.2, -5.85 - 0.12], [0.32, 0, 0], [0, 0.42, 0.18], [0, 0.4, 0.92], [255, 120, 80], 140);
      // the same band round the back of the tower
      decal(mb, [3.0 - w * 1.0, 12.2, -18.7], [0.32, 0, 0], [0, 0.4, 0.124], [0, 0.3, -0.95], [255, 150, 90], 140);
    }
    mb.mat = PANEL;
    // Turrets: four, each a squat drum with twin barrels.
    var turrets = [[0, 9.2, 10], [0, 15.2, -12], [9, 6.6, -2], [-9, 6.6, -2]];
    var guns = [];
    for (var t = 0; t < turrets.length; t++) {
      var p = turrets[t];
      cyl(mb, [p[0], p[1] - 1.3, p[2]], [p[0], p[1] + 0.6, p[2]], 2.6, 2.2, 8, GS_DARK, 255, null, [GS_HULL, 255]);
      mb.mat = PLAIN;
      for (var bb = -1; bb <= 1; bb += 2) {
        cyl(mb, [p[0] + bb * 0.7, p[1], p[2] + 1.6], [p[0] + bb * 0.7, p[1] + 0.3, p[2] + 7.5], 0.32, 0.26, 6, GS_DARK, 255, null, [GS_DARK, 255]);
      }
      guns.push([p[0], p[1] + 0.3, p[2] + 7.8]);
      mb.mat = PANEL;
    }
    // Three main engines with blazing cores.
    var eng = [];
    var ep = [[0, 0.5, -33], [7, -1, -32], [-7, -1, -32]];
    for (var e = 0; e < ep.length; e++) {
      var q = ep[e];
      mb.mat = PANEL;
      cyl(mb, [q[0], q[1], q[2] + 6], [q[0], q[1], q[2] - 3], 4.2, 4.6, 10, GS_DARK, 255, null, null);
      mb.mat = PLAIN;
      cyl(mb, [q[0], q[1], q[2] - 3], [q[0], q[1], q[2] - 4.2], 4.6, 3.8, 10, GS_DARK, 255, null, [THROAT, 80]);
      eng.push({ p: [q[0], q[1], q[2] - 4.4], r: 2.6, col: ENG_RED });
    }
    // Antennae.
    cyl(mb, [2, 14, -15], [2.5, 22, -17], 0.3, 0.1, 4, GS_DARK, 255);
    cyl(mb, [-2, 14, -15], [-2.4, 19, -16], 0.3, 0.1, 4, GS_DARK, 255);
    return finish(mb, {
      radius: 46,
      panel: 0.14,
      engines: eng,
      guns: guns,
      lights: [
        { p: [2.5, 22, -17], col: [255, 40, 40], blink: 1.1, phase: 0, size: 2.2 },
        { p: [21, 4, -24], col: [255, 80, 40], blink: 0, phase: 0, size: 1.6 },
        { p: [-21, 4, -24], col: [255, 80, 40], blink: 0, phase: 0, size: 1.6 },
        // stern running lights, so its outline reads from behind
        { p: [10.5, 5.5, -33.5], col: [255, 170, 90], blink: 0, phase: 0, size: 1.3 },
        { p: [-10.5, 5.5, -33.5], col: [255, 170, 90], blink: 0, phase: 0, size: 1.3 },
        { p: [0, 7.5, -33.5], col: [255, 60, 40], blink: 1.6, phase: 0.5, size: 1.5 }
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
        i % 2 ? ST_MID : ST_LIGHT, 255, null, true, true);
      if (i > 0) {
        loft(mb, [ringZ(za - 6, R + 6, R + 6, SIDES, 0, Math.PI / SIDES), ringZ(za, R + 6, R + 6, SIDES, 0, Math.PI / SIDES)],
          ST_DARK, 255, null, false, false);
      }
    }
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
          var off = (row - (rows - 1) / 2) * 4.6;
          var zr = Z0 + i * segL + 8 + rnd.next() * 10;
          var zend = Z0 + (i + 1) * segL - 8;
          var col = rnd.next() < 0.78 ? WIN_WARM : WIN_COOL;
          while (zr < zend - 6) {
            var run = Math.min(zend - zr, 8 + rnd.next() * 34);
            var cc = [nrm[0] * rr + tang[0] * off, nrm[1] * rr + tang[1] * off, zr + run / 2];
            decal(mb, cc, [0, 0, run / 2], [tang[0] * 0.85, tang[1] * 0.85, 0], nrm, col, 130 + Math.floor(rnd.next() * 40));
            zr += run + 4 + rnd.next() * 18;
          }
        }
      }
    }
    // greebles: boxes of every size all over the spine
    mb.mat = PANEL;
    for (i = 0; i < 340; i++) {
      var ga = Math.floor(rnd.next() * SIDES);
      var gang = ((ga + 0.5) / SIDES) * Math.PI * 2 + Math.PI / SIDES;
      var gn = [Math.cos(gang), Math.sin(gang), 0];
      var gt = [-Math.sin(gang), Math.cos(gang), 0];
      var gz = Z0 + 6 + rnd.next() * (Z1 - Z0 - 12);
      var big = rnd.next() < 0.15;
      var gw = (big ? 5 : 1.4) + rnd.next() * (big ? 6 : 3.2);
      var gl = (big ? 8 : 2) + rnd.next() * (big ? 16 : 6);
      var gh = 0.6 + rnd.next() * (big ? 5 : 2.2);
      var go = (rnd.next() - 0.5) * 16;
      var base = R * Math.cos(Math.PI / SIDES);
      var gc = [gn[0] * (base + gh) + gt[0] * go, gn[1] * (base + gh) + gt[1] * go, gz];
      var gcol = rnd.next() < 0.5 ? ST_DARK : (rnd.next() < 0.5 ? ST_MID : ST_DEEP);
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
    // radiators: four big fins at the stern quarter, dark, with glowing heat channels on both faces
    for (var rf = 0; rf < 4; rf++) {
      var ra = (rf / 4) * Math.PI * 2 + Math.PI / 4;
      var rcx = Math.cos(ra);
      var rcy = Math.sin(ra);
      mb.mat = PANEL;
      obox(mb, [rcx * 115, rcy * 115, -300], [rcx * 70, rcy * 70, 0], [-rcy * 1.2, rcx * 1.2, 0], [0, 0, 55], ST_DEEP, 255);
      mb.mat = PLAIN;
      for (var hs = -1; hs <= 1; hs += 2) {
        for (var hc = 0; hc < 6; hc++) {
          var hz = -300 - 45 + hc * 18;
          decal(mb, [rcx * 117 - rcy * 1.3 * hs, rcy * 117 + rcx * 1.3 * hs, hz], [rcx * 62, rcy * 62, 0], [0, 0, 2.2],
            [-rcy * hs, rcx * hs, 0], [255, 110 + hc * 12, 50], 180);
        }
      }
    }
    // solar wings: two masts with four panels each side
    for (var sw = -1; sw <= 1; sw += 2) {
      litBox(mb, [sw * 270, 0, 200], [230, 0, 0], [0, 3, 0], [0, 0, 3], ST_MID, rnd, false);
      for (var sp = 0; sp < 4; sp++) {
        var spx = sw * (95 + sp * 112);
        mb.mat = PANEL;
        box(mb, spx, 0, 200 + 48, 50, 0.8, 42, PV, 255);
        box(mb, spx, 0, 200 - 48, 50, 0.8, 42, PV, 255);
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
    var m = finish(mb, {
      radius: 560,
      panel: 1 / 14,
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
      hexa(mb, k, s % 2 ? ST_LIGHT : ST_MID, 255);
      // windows in rows on both faces
      mb.mat = PLAIN;
      var mid = [(A[0] + B[0]) / 2, (A[1] + B[1]) / 2];
      var ml = Math.sqrt(mid[0] * mid[0] + mid[1] * mid[1]);
      var tg = [-mid[1] / ml, mid[0] / ml, 0];
      for (var face = -1; face <= 1; face += 2) {
        for (var wr = 0; wr < 2; wr++) {
          for (var wc = 0; wc < 4; wc++) {
            if (rnd.next() < 0.3) {
              continue;
            }
            var rad = RR - 5 + wr * 7;
            var along = (wc - 1.5) * 6.2;
            var c = [mid[0] / ml * rad + tg[0] * along, mid[1] / ml * rad + tg[1] * along, zc + face * (HW + 0.25)];
            decal(mb, c, [tg[0] * 1.8, tg[1] * 1.8, 0], [mid[0] / ml * 1.2, mid[1] / ml * 1.2, 0], [0, 0, face],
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
    var mesh = R3.upload(mb);
    return { mesh: mesh, tris: mb.ni / 3, axis: 'z', rate: 0.05 };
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

  return { get: get, define: define, reset: reset, kinds: ['player', 'raider', 'gunship', 'station'] };
})();
