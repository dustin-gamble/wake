'use strict';

/**
 * Things that move, written fresh into one mesh every frame without making any garbage: hulls, people, oars,
 * animals on cards. Everything wears the things atlas (planks, plain paint, animals), so it is one draw.
 * Coordinates given to it are in a frame set with `at`: x right, y up, z forward.
 */
function Dyn(maxV, maxI) {
  this.m = new RMesh(maxV, maxI);
  this.mesh = null;
  this.X = this.Y = this.Z = 0;
  this.c = 1;
  this.s = 0;
  this.r = 0;
  this.k = 0;
  this.q = 1;                      // how much larger than life; pin() puts it back to 1
  this.near = 0;                   // how far off, squared, the closest thing in it is
}
Dyn.prototype.begin = function () { this.m.reset(); this.near = 1e9; };
Dyn.prototype.upload = function () {
  var m = this.m;
  if (!this.mesh) {
    this.mesh = { vbo: gl.createBuffer(), ibo: gl.createBuffer(), n: 0, v: new Uint8Array(m.buf), i: m.idx };
    gl.bindBuffer(gl.ARRAY_BUFFER, this.mesh.vbo);
    gl.bufferData(gl.ARRAY_BUFFER, m.buf.byteLength, gl.DYNAMIC_DRAW);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.mesh.ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, m.idx.byteLength, gl.DYNAMIC_DRAW);
  }
  this.mesh.n = m.ni;
  if (m.ni) {
    gl.bindBuffer(gl.ARRAY_BUFFER, this.mesh.vbo);
    gl.bufferSubData(gl.ARRAY_BUFFER, 0, this.mesh.v.subarray(0, m.nv * 28));
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.mesh.ibo);
    gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, 0, m.idx.subarray(0, m.ni));
  }
};
Dyn.prototype.lost = function () { this.mesh = null; };
/** Camera-relative place, heading, and roll about z (radians, right side down). */
Dyn.prototype.pin = function (x, y, z, h, roll) {
  this.X = x;
  this.Y = y;
  this.Z = z;
  this.c = Math.cos(h);
  this.s = Math.sin(h);
  this.r = Math.sin(roll || 0);
  this.k = Math.cos(roll || 0);
  this.q = 1;
  this.near = Math.min(this.near, x * x + z * z);
};
Dyn.prototype.v = function (x, y, z, nx, ny, nz, r, g, b, a, u, v, kind) {
  var q = this.q;
  var x1 = (x * this.k + y * this.r) * q;
  var y1 = (y * this.k - x * this.r) * q;
  z *= q;
  var n1 = nx * this.k + ny * this.r;
  var n2 = ny * this.k - nx * this.r;
  return this.m.solid(this.X + x1 * this.c + z * this.s, this.Y + y1, this.Z + x1 * this.s - z * this.c, n1 * this.c + nz * this.s, n2, n1 * this.s - nz * this.c, kind || 0, r, g, b, a, u, v);
};
/** A tapered limb, spar or trunk between two points; n sides. */
Dyn.prototype.tube = function (ax, ay, az, bx, by, bz, ra, rb, n, r, g, b, cell) {
  var m = this.m;
  if (!m.room(n * 2 + 2, n * 6)) {
    return;
  }
  var dx = bx - ax;
  var dy = by - ay;
  var dz = bz - az;
  var l = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
  dx /= l; dy /= l; dz /= l;
  // Two directions square to it.
  var px;
  var py;
  var pz;
  if (Math.abs(dy) < 0.8) {
    var q = Math.sqrt(dx * dx + dz * dz);
    px = -dz / q; py = 0; pz = dx / q;
  } else {
    q = Math.sqrt(dy * dy + dz * dz);
    px = 0; py = -dz / q; pz = dy / q;
  }
  var wx = dy * pz - dz * py;
  var wy = dz * px - dx * pz;
  var wz = dx * py - dy * px;
  var C = cell || THINGS.white;
  var u0 = C[0] + 0.004;
  var u1 = C[2] - 0.004;
  var v0 = C[1] + 0.004;
  var v1 = C[3] - 0.004;
  var base = m.nv;
  for (var i = 0; i <= n; i++) {
    var a = i / n * Math.PI * 2;
    var c = Math.cos(a);
    var s = Math.sin(a);
    var nx = px * c + wx * s;
    var ny = py * c + wy * s;
    var nz = pz * c + wz * s;
    var v = v0 + (v1 - v0) * i / n;
    this.v(ax + nx * ra, ay + ny * ra, az + nz * ra, nx, ny, nz, r, g, b, 255, u0, v);
    this.v(bx + nx * rb, by + ny * rb, bz + nz * rb, nx, ny, nz, r, g, b, 255, u1, v);
  }
  for (i = 0; i < n; i++) {
    var o = base + i * 2;
    m.quad(o, o + 1, o + 3, o + 2);
  }
};
Dyn.prototype.ball = function (x, y, z, rx, ry, rz, r, g, b, cap) {
  var N = 7;
  var R = 4;
  var m = this.m;
  if (!m.room((N + 1) * (R + 1), N * R * 6)) {
    return;
  }
  var C = THINGS.white;
  var u = (C[0] + C[2]) / 2;
  var v = (C[1] + C[3]) / 2;
  var base = m.nv;
  var lo = cap ? 0.05 : -Math.PI / 2;
  for (var j = 0; j <= R; j++) {
    var a = lo + (Math.PI / 2 - lo) * j / R;
    var ca = Math.cos(a);
    var sa = Math.sin(a);
    for (var i = 0; i <= N; i++) {
      var e = i / N * Math.PI * 2;
      var dx = Math.cos(e) * ca;
      var dz = Math.sin(e) * ca;
      this.v(x + dx * rx, y + sa * ry, z + dz * rz, dx, sa, dz, r, g, b, 255, u, v);
    }
  }
  for (j = 0; j < R; j++) {
    for (i = 0; i < N; i++) {
      var q = base + j * (N + 1) + i;
      m.quad(q, q + 1, q + N + 2, q + N + 1);
    }
  }
};
/** Four corners, one normal; the cell laid once over it. al < 255 glows. */
Dyn.prototype.quad = function (ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, nx, ny, nz, r, g, b, al, cell, kind) {
  var m = this.m;
  if (!m.room(4, 6)) {
    return;
  }
  var C = cell || THINGS.white;
  var e = 0.002;
  var q = this.v(ax, ay, az, nx, ny, nz, r, g, b, al, C[0] + e, C[3] - e, kind);
  this.v(bx, by, bz, nx, ny, nz, r, g, b, al, C[2] - e, C[3] - e, kind);
  this.v(cx, cy, cz, nx, ny, nz, r, g, b, al, C[2] - e, C[1] + e, kind);
  this.v(dx, dy, dz, nx, ny, nz, r, g, b, al, C[0] + e, C[1] + e, kind);
  m.quad(q, q + 1, q + 2, q + 3);
};
Dyn.prototype.box = function (x, y, z, w, h, d, r, g, b, al) {
  var a = x - w / 2;
  var e = x + w / 2;
  var f = z - d / 2;
  var k = z + d / 2;
  var t = y + h;
  this.quad(a, y, k, e, y, k, e, t, k, a, t, k, 0, 0, 1, r, g, b, al);
  this.quad(e, y, f, a, y, f, a, t, f, e, t, f, 0, 0, -1, r, g, b, al);
  this.quad(e, y, k, e, y, f, e, t, f, e, t, k, 1, 0, 0, r, g, b, al);
  this.quad(a, y, f, a, y, k, a, t, k, a, t, f, -1, 0, 0, r, g, b, al);
  this.quad(a, t, k, e, t, k, e, t, f, a, t, f, 0, 1, 0, r, g, b, al);
};
/** A picture that turns to the camera: middle of its foot, camera-relative; no frame. flip: faces left. */
Dyn.prototype.card = function (x, y, z, w, h, cell, flip, r, g, b, lean) {
  var m = this.m;
  if (!m.room(4, 6)) {
    return;
  }
  var l = Math.sqrt(x * x + z * z) || 1;
  this.near = Math.min(this.near, l * l);
  var rx = -z / l * w / 2;
  var rz = x / l * w / 2;
  var e = 0.002;
  var u0 = flip ? cell[2] - e : cell[0] + e;
  var u1 = flip ? cell[0] + e : cell[2] - e;
  var k = lean || 0;
  var q = m.solid(x - rx, y - k * w / 2, z - rz, 0, 1, 0, 1, r, g, b, 255, u0, cell[3] - e);
  m.solid(x + rx, y + k * w / 2, z + rz, 0, 1, 0, 1, r, g, b, 255, u1, cell[3] - e);
  m.solid(x + rx, y + h + k * w / 2, z + rz, 0, 1, 0, 1, r, g, b, 255, u1, cell[1] + e);
  m.solid(x - rx, y + h - k * w / 2, z - rz, 0, 1, 0, 1, r, g, b, 255, u0, cell[1] + e);
  m.quad(q, q + 1, q + 2, q + 3);
};

/** An open boat, bow toward +z: len long, hw half wide, from the water to the gunwale d. Planked outside and in. */
Dyn.prototype.hull = function (len, hw, d, r, g, b, deck) {
  var m = this.m;
  var N = 9;
  if (!m.room((N + 1) * 10, N * 48)) {
    return;
  }
  var C = THINGS.plank;
  var W = THINGS.white;
  var wu = (W[0] + W[2]) / 2;
  var wv = (W[1] + W[3]) / 2;
  var base = m.nv;
  for (var i = 0; i <= N; i++) {
    var t = i / N * 2 - 1;
    var z = t * len / 2;
    var f = Math.pow(Math.max(0, 1 - Math.pow(Math.abs(t), t > 0 ? 2.1 : 2.8)), 0.72);
    var w = Math.max(0.015, hw * f);
    var y = d * (1 + 0.45 * t * t * (t > 0 ? 1 : 0.6));
    var u = C[0] + 0.004 + (C[2] - C[0] - 0.008) * i / N;
    var nz = (t > 0 ? 1 : -1) * Math.abs(t) * 0.7;
    for (var s = -1; s <= 1; s += 2) {
      // keel line, turn of the bilge at the water, gunwale outside, gunwale inside, floor
      this.v(s * w * 0.72, -0.10, z * 0.97, s * 0.8, -0.3, nz, r * 0.55, g * 0.55, b * 0.55, 255, u, C[3] - 0.004);
      this.v(s * w, y, z, s * 0.9, 0.25, nz, r, g, b, 255, u, C[1] + 0.004);
      this.v(s * (w + 0.035), y + 0.02, z, s * 0.3, 1, 0, 236, 206, 156, 255, wu, wv);
      this.v(s * w * 0.88, y - 0.02, z * 0.98, -s * 0.7, 0.6, 0, 190, 150, 104, 255, u, C[1] + 0.004);
      this.v(s * w * 0.5, deck ? y - 0.04 : 0.06, z * 0.9, -s * 0.3, 1, 0, deck ? r * 0.92 : 128, deck ? g * 0.92 : 98, deck ? b * 0.92 : 66, 255, u, C[3] - 0.004);
    }
  }
  for (i = 0; i < N; i++) {
    for (s = 0; s < 2; s++) {
      var o = base + i * 10 + s * 5;
      for (var k = 0; k < 4; k++) {
        m.quad(o + k, o + k + 10, o + k + 11, o + k + 1);
      }
    }
    o = base + i * 10;
    m.quad(o + 4, o + 14, o + 19, o + 9);
  }
};

/**
 * Someone sitting in a boat. (y, z): the seat; f: 1 faces the bow, -1 the stern; lean: radians toward where they
 * face; (hx, hy, hz) the right hand and (gx, gy, gz) the left, in the boat's frame.
 */
Dyn.prototype.person = function (y, z, f, lean, hx, hy, hz, gx, gy, gz, sr, sg, sb, cr, cg, cb, legs) {
  var sl = Math.sin(lean);
  var cl = Math.cos(lean);
  var sy = y + 0.52 * cl;
  var sz = z + f * 0.52 * sl;
  this.tube(0, y - 0.04, z, 0, sy + 0.02, sz, 0.155, 0.185, 7, sr, sg, sb);
  this.ball(0, sy + 0.01, sz, 0.225, 0.10, 0.14, sr, sg, sb);
  // life vest: a brighter band
  this.tube(0, y + 0.12, z + f * 0.12 * sl, 0, sy - 0.04, sz, 0.182, 0.20, 7, cr, cg, cb);
  this.tube(0, sy, sz, 0, sy + 0.14, sz + f * 0.03, 0.055, 0.05, 5, 214, 164, 132);
  this.ball(0, sy + 0.25, sz + f * 0.05, 0.095, 0.125, 0.11, 222, 174, 142);
  this.ball(0, sy + 0.275, sz + f * 0.045, 0.112, 0.12, 0.125, cr * 0.8, cg * 0.8, cb * 0.8, true);
  for (var i = 0; i < 2; i++) {
    var s = i ? -1 : 1;
    var ax = i ? gx : hx;
    var ay = i ? gy : hy;
    var az = i ? gz : hz;
    var mx = (s * 0.21 + ax) / 2 + s * 0.07;
    var my = (sy + ay) / 2 - 0.09;
    var mz = (sz + az) / 2;
    this.tube(s * 0.205, sy - 0.01, sz, mx, my, mz, 0.062, 0.050, 5, sr, sg, sb);
    this.tube(mx, my, mz, ax, ay, az, 0.047, 0.036, 5, 222, 174, 142);
    if (legs) {
      this.tube(s * 0.10, y, z, s * 0.15, y + 0.20, z + f * 0.42, 0.085, 0.065, 5, 52, 58, 74);
      this.tube(s * 0.15, y + 0.20, z + f * 0.42, s * 0.14, y - 0.10, z + f * 0.82, 0.062, 0.05, 5, 52, 58, 74);
    }
  }
};
