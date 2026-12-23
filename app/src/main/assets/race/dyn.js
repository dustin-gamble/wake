'use strict';

/**
 * Things that move, written fresh into one mesh every frame without making any garbage: shells, crews, oars,
 * buoys, birds on cards. Everything wears the folk atlas, so it is one draw.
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
  var C = cell || FOLK.white;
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
  var C = FOLK.white;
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
  var C = cell || FOLK.white;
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
