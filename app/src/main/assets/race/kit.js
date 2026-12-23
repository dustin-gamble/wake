'use strict';

/**
 * A small builder's kit: boxes, towers, roofs, houses and boulders, set down in a frame of their own (x to the
 * right, y up, z the way the frame faces) on any RMesh, with the coast's masonry on them.
 */
var Kit = (function () {
  var M = null;
  var T = null;                      // the table of cells its pictures come from
  var gx = 0;
  var gz = 0;
  var X = 0;
  var Y = 0;
  var Z = 0;
  var C = 1;
  var S = 0;

  /** Build into `mesh`, whose origin is at (ox, oz) in the world, with pictures from `table`. */
  function on(mesh, ox, oz, table) {
    M = mesh;
    T = table || ATLAS;
    gx = ox;
    gz = oz;
  }
  /** World place and heading of the frame: z runs along the heading, x to its right. */
  function pin(x, y, z, h) {
    X = x - gx;
    Y = y;
    Z = z - gz;
    C = Math.cos(h);
    S = Math.sin(h);
  }
  function vert(p, n, col, a, u, v, kind) {
    return M.solid(X + p[0] * C + p[2] * S, Y + p[1], Z + p[0] * S - p[2] * C, n[0] * C + n[2] * S, n[1], n[0] * S - n[2] * C, kind || 0, col[0], col[1], col[2], a, u, v);
  }
  /** Where a point of the frame is in the world. */
  function world(x, y, z) { return [gx + X + x * C + z * S, Y + y, gz + Z + x * S - z * C]; }
  function mid3(a, b, t) { return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t]; }
  function normal(a, b, d, c) {
    var ux = b[0] - a[0];
    var uy = b[1] - a[1];
    var uz = b[2] - a[2];
    var vx = d[0] - a[0];
    var vy = d[1] - a[1];
    var vz = d[2] - a[2];
    var n = [uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx];
    var l = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]) || 1;
    // Away from `c`, the middle of the thing.
    var s = c && n[0] * (a[0] - c[0]) + n[1] * (a[1] - c[1]) + n[2] * (a[2] - c[2]) < 0 ? -1 / l : 1 / l;
    return [n[0] * s, n[1] * s, n[2] * s];
  }
  /** a, b along the foot, c, d above them; the picture laid nu times along and nv times up. col's 4th number: 255, or less for a thing that glows. */
  function face(a, b, c, d, cell, col, nu, nv, away, n, kind) {
    var A = T[cell];
    nu = nu || 1;
    nv = nv || 1;
    n = n || normal(a, b, d, away);
    var e = 0.0006;
    var al = col.length > 3 ? col[3] : 255;
    for (var i = 0; i < nu; i++) {
      for (var j = 0; j < nv; j++) {
        if (!M.room(4, 6)) {
          return;
        }
        var p0 = nu * nv === 1 ? a : mid3(mid3(a, b, i / nu), mid3(d, c, i / nu), j / nv);
        var p1 = nu * nv === 1 ? b : mid3(mid3(a, b, (i + 1) / nu), mid3(d, c, (i + 1) / nu), j / nv);
        var p2 = nu * nv === 1 ? c : mid3(mid3(a, b, (i + 1) / nu), mid3(d, c, (i + 1) / nu), (j + 1) / nv);
        var p3 = nu * nv === 1 ? d : mid3(mid3(a, b, i / nu), mid3(d, c, i / nu), (j + 1) / nv);
        var q = vert(p0, n, col, al, A[0] + e, A[3] - e, kind);
        vert(p1, n, col, al, A[2] - e, A[3] - e, kind);
        vert(p2, n, col, al, A[2] - e, A[1] + e, kind);
        vert(p3, n, col, al, A[0] + e, A[1] + e, kind);
        M.quad(q, q + 1, q + 2, q + 3);
      }
    }
  }
  function tri(a, b, c, cell, col, away) {
    var A = T[cell];
    var n = normal(a, b, c, away);
    if (!M.room(3, 3)) {
      return;
    }
    var q = vert(a, n, col, 255, A[0] + 0.001, A[3] - 0.001);
    vert(b, n, col, 255, A[2] - 0.001, A[3] - 0.001);
    vert(c, n, col, 255, (A[0] + A[2]) / 2, A[1] + 0.001);
    M.tri(q, q + 1, q + 2);
  }
  /** Middle of the foot; w across, h up, d along. px: metres a picture covers. top: another cell and colour for the lid. */
  function box(x, y, z, w, h, d, cell, col, px, top, topCol) {
    var hw = w / 2;
    var hd = d / 2;
    var m = [x, y + h / 2, z];
    var P = [[x - hw, y, z - hd], [x + hw, y, z - hd], [x + hw, y, z + hd], [x - hw, y, z + hd]];
    var Q = P.map(function (p) { return [p[0], y + h, p[2]]; });
    px = px || 3;
    var nv = clamp(Math.round(h / px), 1, 8);
    for (var i = 0; i < 4; i++) {
      var j = (i + 1) & 3;
      face(P[i], P[j], Q[j], Q[i], cell, col, clamp(Math.round((i & 1 ? d : w) / px), 1, 16), nv, m);
    }
    face(Q[0], Q[1], Q[2], Q[3], top || cell, topCol || col, clamp(Math.round(w / px), 1, 16), clamp(Math.round(d / px), 1, 16), m);
  }
  /** A beam between two points, t thick. */
  function beam(a, b, t, cell, col) {
    var dx = b[0] - a[0];
    var dy = b[1] - a[1];
    var dz = b[2] - a[2];
    var l = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
    var side = Math.abs(dy) / l > 0.9 ? [1, 0, 0] : [-dz / Math.sqrt(dx * dx + dz * dz), 0, dx / Math.sqrt(dx * dx + dz * dz)];
    var up = [(dy * side[2] - dz * side[1]) / l, (dz * side[0] - dx * side[2]) / l, (dx * side[1] - dy * side[0]) / l];
    var m = mid3(a, b, 0.5);
    var h = t / 2;
    var R = [];
    for (var i = 0; i < 4; i++) {
      var su = i === 0 || i === 3 ? -h : h;
      var sv = i < 2 ? -h : h;
      R.push([side[0] * su + up[0] * sv, side[1] * su + up[1] * sv, side[2] * su + up[2] * sv]);
    }
    for (i = 0; i < 4; i++) {
      var j = (i + 1) & 3;
      face([a[0] + R[i][0], a[1] + R[i][1], a[2] + R[i][2]], [b[0] + R[i][0], b[1] + R[i][1], b[2] + R[i][2]], [b[0] + R[j][0], b[1] + R[j][1], b[2] + R[j][2]], [a[0] + R[j][0], a[1] + R[j][1], a[2] + R[j][2]], cell, col, 1, 1, m);
    }
  }
  /** A round tower: r0 at the foot, r1 at the top, n sides, smooth. */
  function drum(x, y, z, r0, r1, h, n, cell, col, px, nv) {
    var A = T[cell];
    nv = nv || clamp(Math.round(h / (px || 3)), 1, 10);
    var al = col.length > 3 ? col[3] : 255;
    var reps = Math.max(1, Math.round(2 * Math.PI * r0 / n / (px || 3)));
    for (var i = 0; i < n; i++) {
      var a0 = i / n * Math.PI * 2;
      var a1 = (i + 1) / n * Math.PI * 2;
      for (var j = 0; j < nv; j++) {
        if (!M.room(4, 6)) {
          return;
        }
        var q0 = lerp(r0, r1, j / nv);
        var q1 = lerp(r0, r1, (j + 1) / nv);
        var y0 = y + h * j / nv;
        var y1 = y + h * (j + 1) / nv;
        var up = (r0 - r1) / Math.max(0.1, h);
        var n0 = [Math.sin(a0), up, Math.cos(a0)];
        var n1 = [Math.sin(a1), up, Math.cos(a1)];
        var u0 = A[0] + 0.0006;
        var u1 = reps > 1 ? A[2] - 0.0006 : A[2] - 0.0006;
        var q = vert([x + n0[0] * q0, y0, z + n0[2] * q0], n0, col, al, u0, A[3] - 0.0006);
        vert([x + n1[0] * q0, y0, z + n1[2] * q0], n1, col, al, u1, A[3] - 0.0006);
        vert([x + n1[0] * q1, y1, z + n1[2] * q1], n1, col, al, u1, A[1] + 0.0006);
        vert([x + n0[0] * q1, y1, z + n0[2] * q1], n0, col, al, u0, A[1] + 0.0006);
        M.quad(q, q + 1, q + 2, q + 3);
      }
    }
  }
  /** A gable roof over w (along the ridge, x) by d, from height y, rh to the ridge, with eaves; the end walls' gables too. */
  function roof(x, y, z, w, d, rh, cell, col, wall, wcol) {
    var hw = w / 2 + 0.35;
    var hd = d / 2 + 0.45;
    var e = y - 0.45 * rh / (d / 2);
    var m = [x, y - 2, z];
    var snow = SE.snow;
    var c = snow ? [238, 243, 252] : col;
    var k = snow ? 'concrete' : cell;
    for (var s = -1; s <= 1; s += 2) {
      face([x - hw, e, z + s * hd], [x + hw, e, z + s * hd], [x + hw, y + rh, z], [x - hw, y + rh, z], k, c, clamp(Math.round(w / 4), 1, 6), 1, m);
      if (snow) {
        // The edge of it: a thickness of snow, and the dark of the eaves below.
        face([x - hw, e - 0.02, z + s * (hd + 0.02)], [x + hw, e - 0.02, z + s * (hd + 0.02)], [x + hw, e + 0.22, z + s * (hd + 0.04)], [x - hw, e + 0.22, z + s * (hd + 0.04)], 'white', [225, 233, 247], 1, 1, m);
      }
      if (wall) {
        tri([x + s * w / 2, y, z - d / 2], [x + s * w / 2, y, z + d / 2], [x + s * w / 2, y + rh, z], wall, wcol, m);
      }
    }
  }
  var LIT = [255, 206, 128, 30];
  /** A lit window pane on a wall that faces z (side 1 or -1) at the frame's own coordinates. */
  function pane(x, y, z, w, h, side) {
    face([x - w / 2, y, z], [x + w / 2, y, z], [x + w / 2, y + h, z], [x - w / 2, y + h, z], 'white', LIT, 1, 1, null, [0, 0, side]);
  }
  /** Something to live in: w along the ridge, d deep, h to the eaves; its front looks along +z. */
  function house(w, d, h, o) {
    o = o || {};
    var wall = o.wall || [236, 226, 206];
    var m = [0, h / 2, 0];
    var hw = w / 2;
    var hd = d / 2;
    var rh = d * (o.steep || 0.42);
    face([-hw, -2, hd], [hw, -2, hd], [hw, 0.02, hd], [-hw, 0.02, hd], 'stone', [168, 160, 146], Math.round(w / 3), 1, m);
    face([-hw, -2, -hd], [hw, -2, -hd], [hw, 0.02, -hd], [-hw, 0.02, -hd], 'stone', [168, 160, 146], Math.round(w / 3), 1, m);
    face([-hw, -2, -hd], [-hw, -2, hd], [-hw, 0.02, hd], [-hw, 0.02, -hd], 'stone', [168, 160, 146], Math.round(d / 3), 1, m);
    face([hw, -2, -hd], [hw, -2, hd], [hw, 0.02, hd], [hw, 0.02, -hd], 'stone', [168, 160, 146], Math.round(d / 3), 1, m);
    var front = o.front || 'wallA';
    face([-hw, 0, hd], [hw, 0, hd], [hw, h, hd], [-hw, h, hd], front, wall, o.bays || 1, 1, m);
    face([hw, 0, -hd], [-hw, 0, -hd], [-hw, h, -hd], [hw, h, -hd], o.back || 'wallB', wall, o.bays || 1, 1, m);
    face([-hw, 0, -hd], [-hw, 0, hd], [-hw, h, hd], [-hw, h, -hd], o.side || 'wallS', wall, 1, 1, m);
    face([hw, 0, hd], [hw, 0, -hd], [hw, h, -hd], [hw, h, hd], o.side || 'wallS', wall, 1, 1, m);
    roof(0, h, 0, w, d, rh, o.roof || 'tile', o.tint || [176, 98, 72], o.gable || 'concrete', o.gcol || wall);
    if (o.chimney !== 0) {
      var cx = hw * 0.62;
      box(cx, h + rh * 0.25, 0, 0.85, rh * 0.75 + 1.1, 0.85, 'stone', [178, 138, 116], 1.2);
      if (SE.snow) {
        box(cx, h + rh + 1.1, 0, 0.95, 0.14, 0.95, 'white', [238, 243, 252], 2);
      }
    }
    if (o.lit !== 0) {
      pane(-w * 0.34, h * 0.40, hd + 0.05, w * 0.10, h * 0.26, 1);
      pane(w * 0.30, h * 0.40, hd + 0.05, w * 0.10, h * 0.26, 1);
      pane(w * 0.12, h * 0.40, -hd - 0.05, w * 0.10, h * 0.26, -1);
    }
    return rh;
  }

  /** A weathered boulder on a `ground` mesh: world place, radii, half sunk. */
  var PN = new Float32Array(44);
  function boulder(G, L, x, y, z, rx, ry, seed, dark) {
    var N = 11;
    var R = 6;
    if (!G.room((N + 1) * (R + 1), N * R * 6)) {
      return;
    }
    x -= L.x[0];
    z -= L.z[0];
    var base = G.nv;
    var turn = seed * 1.7;
    // Rock breaks in planes: what is left inside eleven of them, five round the sides, five leaning in above, one on top.
    for (var i = 0; i < 11; i++) {
      var u = hash2(seed * 3 + 1, i + 7);
      var a = (i % 5) * 1.257 + (i > 4 ? 0.6 : 0) + (u - 0.5) * 0.9 + turn;
      var t = i < 5 ? 0.05 + 0.30 * u : i < 10 ? 0.62 + 0.35 * hash2(seed, i) : 1.35 + 0.15 * u;
      PN[i * 4] = Math.cos(a) * Math.cos(t);
      PN[i * 4 + 1] = Math.sin(t);
      PN[i * 4 + 2] = Math.sin(a) * Math.cos(t);
      PN[i * 4 + 3] = (i < 5 ? 0.74 : i < 10 ? 0.70 : 0.72) + 0.30 * hash2(seed * 5 + 2, i);
    }
    for (var j = 0; j <= R; j++) {
      a = -0.5 + (Math.PI / 2 + 0.5) * j / R;
      for (i = 0; i <= N; i++) {
        var b = i % N / N * Math.PI * 2 + turn;
        var ca = Math.cos(a);
        var dx = Math.cos(b) * ca;
        var dy = Math.sin(a);
        var dz = Math.sin(b) * ca;
        var k = 9;
        var w = 0;
        for (var q = 0; q < 11; q++) {
          var c = dx * PN[q * 4] + dy * PN[q * 4 + 1] + dz * PN[q * 4 + 2];
          if (c > 0.05 && PN[q * 4 + 3] / c < k) {
            k = PN[q * 4 + 3] / c;
            w = q;
          }
        }
        k = Math.min(k, 1.25) * (0.96 + 0.10 * vnoise(dx * 3.6 + seed + 20, dz * 3.6 + dy * 3.4 + 20));
        var py = dy * ry * k;
        // Lit by the plane it lies on; snow lies on the top alone.
        var top = smoothstep(0.55, 0.90, dy);
        G.ground(x + dx * rx * k, y + py, z + dz * rx * k * 0.9, PN[w * 4] * 0.8 + dx * 0.2, (PN[w * 4 + 1] * 0.8 + dy * 0.2) * (0.55 + 0.45 * top), PN[w * 4 + 2] * 0.8 + dz * 0.2, clamp(1.15 - (py - 0.10) * 2.6, 0, 1), 0.50, 0.49, 0.46,
          clamp(0.66 + 0.46 * (py / ry), 0.5, 1.05) * (dark || 1), 1 - top, dy > 0.8 ? 0.75 : 1, 0, 0);
      }
    }
    for (j = 0; j < R; j++) {
      for (i = 0; i < N; i++) {
        var o = base + j * (N + 1) + i;
        G.quad(o, o + 1, o + N + 2, o + N + 1);
      }
    }
  }

  return { on: on, pin: pin, world: world, face: face, tri: tri, box: box, beam: beam, drum: drum, roof: roof, house: house, pane: pane, boulder: boulder, LIT: LIT };
})();
