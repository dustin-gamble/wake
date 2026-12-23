'use strict';

/**
 * What the street is built with: a vertex format, the three shaders that draw it, and a builder that
 * thinks in walls and boxes instead of triangles. street.js and things.js put up houses with it.
 *
 * A vertex is 28 bytes: place (3 floats), normal and how open to the sky (4 bytes), picture place
 * (2 shorts), colour (4 bytes, 128 = as painted) and the lamplight on it (4 bytes, 128 = 1).
 */

var LAY_VS =
  'attribute vec3 aPos;\n' +
  'attribute vec4 aNor;\n' +
  'attribute vec2 aUV;\n' +
  'attribute vec4 aCol;\n' +
  'attribute vec4 aLamp;\n' +
  'uniform mat4 uVP;\n' +
  'uniform vec4 uAt;\n' +           // where it stands, from the lens; w a turn about up
  AIR_VS;

/* What a flare or the torch adds, worked out per corner: near enough for walls. */
var LOCAL_GLSL =
  'uniform vec4 uFlare;\n' +        // place from the lens; w its strength
  'uniform vec3 uFlareC;\n' +
  'uniform vec4 uTorch;\n' +        // place; w strength
  'uniform vec3 uBeam;\n' +         // which way the torch points
  'vec3 local(vec3 p, vec3 n) {\n' +
  '  vec3 f = uFlare.xyz - p;\n' +
  '  float d = dot(f, f);\n' +
  '  float a = uFlare.w * max(dot(n, f) / sqrt(d + 0.1) * 0.7 + 0.3, 0.0) / (1.0 + d * 0.020);\n' +
  '  vec3 t = p - uTorch.xyz;\n' +
  '  float e = length(t);\n' +
  '  float s = smoothstep(0.84, 0.995, dot(t, uBeam) / max(e, 0.01));\n' +
  '  float b = uTorch.w * s * max(-dot(n, t) / max(e, 0.01) * 0.7 + 0.3, 0.0) / (1.0 + e * e * 0.006);\n' +
  '  return uFlareC * a + vec3(1.0, 0.92, 0.74) * b;\n' +
  '}\n';
var LOCAL_U = ['uFlare', 'uFlareC', 'uTorch', 'uBeam'];

var WALL_VS =
  LAY_VS + LOCAL_GLSL +
  'uniform vec3 uKey;\n' +
  'uniform vec3 uKeyC;\n' +
  'uniform vec3 uSky;\n' +
  'uniform vec3 uGnd;\n' +
  'uniform float uFlat;\n' +        // cut-outs: lit alike from both sides
  'varying vec2 vUV;\n' +
  'varying vec3 vL;\n' +
  'varying float vCut;\n' +
  'void main() {\n' +
  '  float c = cos(uAt.w);\n' +
  '  float s = sin(uAt.w);\n' +
  '  vec3 q = vec3(aPos.x * c + aPos.z * s, aPos.y, aPos.z * c - aPos.x * s);\n' +
  '  vec3 n = vec3(aNor.x * c + aNor.z * s, aNor.y, aNor.z * c - aNor.x * s);\n' +
  '  vec3 p = q + uAt.xyz;\n' +
  '  float k = dot(n, uKey);\n' +
  '  k = mix(max(k, 0.0), abs(k) * 0.55 + 0.25, uFlat);\n' +
  '  vL = (mix(uGnd, uSky, n.y * 0.5 + 0.5) * (aNor.w * 0.5 + 0.5) + uKeyC * k + aLamp.rgb * 1.9922 + local(p, n)) * aCol.rgb * 1.9922;\n' +
  '  vUV = aUV;\n' +
  // a flat tree swept past edge-on would be a scratch down the screen: it thins to nothing as the lens nears its plane
  '  vCut = 1.1 - 0.68 * smoothstep(0.3, 1.2, abs(dot(normalize(n.xz + 0.0001), p.xz)) + 9.0 - 9.0 * uFlat);\n' +
  '  air(p);\n' +
  '  gl_Position = uVP * vec4(p, 1.0);\n' +
  '}\n';

var WALL_FS =
  'precision mediump float;\n' +
  'uniform sampler2D uTex;\n' +
  'uniform float uGlow;\n' +
  'varying vec2 vUV;\n' +
  'varying vec3 vL;\n' +
  SHOW_FS +
  'void main() {\n' +
  '  vec4 t = texture2D(uTex, vUV);\n' +
  '  vec3 a = t.rgb * t.rgb;\n' +
  '  float g = clamp(1.0 - (t.a - 0.15) * 1.176, 0.0, 1.0);\n' +
  '  gl_FragColor = vec4(show(a * mix(vL, vec3(uGlow), g)), 1.0);\n' +
  '}\n';

var CARD_FS =
  'precision mediump float;\n' +
  'uniform sampler2D uTex;\n' +
  'varying vec2 vUV;\n' +
  'varying vec3 vL;\n' +
  'varying float vCut;\n' +
  SHOW_FS +
  'void main() {\n' +
  '  vec4 t = texture2D(uTex, vUV);\n' +
  '  if (t.a < vCut) { discard; }\n' +
  '  gl_FragColor = vec4(show(t.rgb * t.rgb * vL), 1.0);\n' +
  '}\n';

/* The road and what lies beside it: asphalt, paving, grass or water by the colour's four parts, and wet. */
var GROUND_VS =
  LAY_VS +
  'varying HP vec2 vUV;\n' +
  'varying HP vec3 vP;\n' +
  'varying vec4 vW;\n' +
  'varying vec3 vL;\n' +
  'void main() {\n' +
  '  vec3 p = aPos + uAt.xyz;\n' +
  '  vP = p;\n' +
  '  vUV = vec2(aUV.x * 32.0 - 16.0, aUV.y * 16.0);\n' +
  '  vW = aCol;\n' +
  '  vL = aLamp.rgb * 1.9922;\n' +
  '  air(p);\n' +
  '  gl_Position = uVP * vec4(p, 1.0);\n' +
  '}\n';

var GROUND_FS =
  'precision HP float;\n' +
  'uniform sampler2D uTex;\n' +
  'uniform sampler2D uPud;\n' +
  'uniform vec3 uKeyC;\n' +
  'uniform vec3 uSky;\n' +
  'uniform vec3 uMoonDir;\n' +
  'uniform vec3 uFar;\n' +          // what a puddle mirrors low down
  LOCAL_GLSL +
  'uniform float uTime;\n' +
  'varying HP vec2 vUV;\n' +
  'varying HP vec3 vP;\n' +
  'varying vec4 vW;\n' +
  'varying vec3 vL;\n' +
  SHOW_FS +
  'void main() {\n' +
  '  vec3 g = texture2D(uTex, vUV).rgb;\n' +
  '  float q = texture2D(uPud, vUV * 0.2666667).r;\n' +
  '  float sea = max(1.0 - vW.r - vW.g - vW.b, 0.0);\n' +
  '  vec3 a = vec3(0.060, 0.063, 0.072) * (g.r * 2.1) * vW.r + vec3(0.135, 0.130, 0.122) * (g.g * 1.8) * vW.g\n' +
  '    + vec3(0.040, 0.058, 0.030) * (g.b * 2.3) * vW.b;\n' +
  '  float wet = vW.a * smoothstep(0.55, 0.68, q + (g.r - 0.46) * 0.30) * (1.0 - vW.b * 0.75);\n' +
  '  wet = max(wet, sea);\n' +
  '  float damp = max(wet, vW.a * 0.42 * (1.0 - 0.8 * vW.b));\n' +
  '  float d = length(vP);\n' +
  '  vec3 e = -vP / d;\n' +
  '  float ru = (g.r - 0.46) * (1.0 - wet) * 0.55 + sea * 0.05 * sin(vUV.x * 9.0 + vUV.y * 4.0 + uTime * 1.3 + 6.0 * q);\n' +
  '  vec3 n = normalize(vec3(ru, 1.0, ru * 0.7));\n' +
  '  vec3 r = reflect(-e, n);\n' +
  '  float f = 1.0 - max(dot(e, n), 0.0);\n' +
  '  f = 0.03 + 0.97 * f * f * f * f;\n' +
  '  float m = max(dot(r, uMoonDir), 0.0);\n' +
  '  float m2 = m * m; m2 *= m2; m2 *= m2;\n' +               // ^8
  '  float m3 = m2 * m2; m3 *= m3; m3 *= m3;\n' +             // ^64
  '  vec3 env = mix(uFar, uSky * 0.55, min(r.y * 2.2, 1.0)) + uKeyC * (m2 * 0.10 + m3 * 0.22 + m3 * m3 * 1.5) * (1.0 - vW.g * 0.7);\n' +
  '  vec3 l = uSky * 0.9 + uKeyC * 0.25 + vL + local(vP, vec3(0.0, 1.0, 0.0)) * (1.0 + damp * f * 5.0);\n' +
  '  vec3 c = a * l * (1.0 - 0.45 * damp) + (env + vL * 0.16) * f * (0.26 * damp + 0.40 * wet);\n' +
  '  gl_FragColor = vec4(show(c), 1.0);\n' +
  '}\n';

var Lay = (function () {
  var wall = null;
  var card = null;
  var ground = null;
  var tex = {};
  var lit = { flare: [0, 0, 0, 0], flareCol: [1.0, 0.26, 0.10], torch: [0, 0, 0, 0], beam: [0, 0, -1] };

  function init() {
    var HP = R3.info.fragHigh ? 'highp' : 'mediump';
    var at = ['aPos', 'aNor', 'aUV', 'aCol', 'aLamp'];
    var all = ['uVP', 'uAt', 'uTex', 'uKey', 'uKeyC', 'uSky', 'uGnd', 'uFlat', 'uGlow'].concat(AIR_U, LOCAL_U);
    wall = R3.program(WALL_VS, WALL_FS, at, all);
    card = R3.program(WALL_VS, CARD_FS, at, all);
    // One light routine is in both ground shaders' worlds: the fragment one here, so its precision is its own.
    ground = R3.program(GROUND_VS.replace(/HP/g, HP), GROUND_FS.replace(/HP/g, HP), at, ['uVP', 'uAt', 'uTex', 'uPud', 'uKeyC', 'uSky', 'uMoonDir', 'uFar', 'uTime'].concat(AIR_U, LOCAL_U));
    tex.walls = dotTex(110, 105, 100, 255);
    tex.cards = dotTex(0, 0, 0, 0);
    tex.ground = dotTex(118, 140, 110, 255);
    tex.puddle = dotTex(110, 110, 110, 255);
    picture(TEX_WALLS, function (im) { tex.walls = texFrom(im, false, true); });
    picture(TEX_CARDS, function (im) { tex.cards = texFrom(im, false, false); });
    picture(TEX_GROUND, function (im) { tex.ground = texFrom(im, true, true); });
    picture(TEX_PUDDLE, function (im) { tex.puddle = texFrom(im, true, false); });
  }

  function common(pr) {
    R3.use(pr);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, cam.vp);
    setAir(pr);
    gl.uniform3fv(u.uKeyC, night.keyCol);
    gl.uniform3fv(u.uSky, night.sky);
    gl.uniform4fv(u.uFlare, lit.flare);
    gl.uniform3fv(u.uFlareC, lit.flareCol);
    gl.uniform4fv(u.uTorch, lit.torch);
    gl.uniform3fv(u.uBeam, lit.beam);
    gl.uniform1i(u.uTex, 0);
    gl.disable(gl.BLEND);
    gl.depthMask(true);
  }

  function walls(isCard) {
    var pr = isCard ? card : wall;
    common(pr);
    gl.uniform3fv(pr.u.uKey, night.key);
    gl.uniform3fv(pr.u.uGnd, night.gnd);
    gl.uniform1f(pr.u.uFlat, isCard ? 1 : 0);
    if (pr.u.uGlow) { gl.uniform1f(pr.u.uGlow, night.gain); }
    bindTex(0, isCard ? tex.cards : tex.walls);
    if (isCard) { gl.disable(gl.CULL_FACE); } else { gl.enable(gl.CULL_FACE); }
    return pr;
  }

  function grounds() {
    common(ground);
    gl.uniform1i(ground.u.uPud, 1);
    gl.uniform3fv(ground.u.uMoonDir, night.moon);
    gl.uniform3f(ground.u.uFar, night.fog[0] * 0.8 + night.fogMoon[0] * 0.10, night.fog[1] * 0.8 + night.fogMoon[1] * 0.10, night.fog[2] * 0.9 + night.fogMoon[2] * 0.12);
    gl.uniform1f(ground.u.uTime, Stage.seconds % 628.3185);
    bindTex(1, tex.puddle);
    bindTex(0, tex.ground);
    gl.disable(gl.CULL_FACE);
    return ground;
  }

  /** Points the five inputs at a range of a buffer that starts `at` bytes in. */
  function point(at) {
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 28, at);
    gl.vertexAttribPointer(1, 4, gl.BYTE, true, 28, at + 12);
    gl.vertexAttribPointer(2, 2, gl.UNSIGNED_SHORT, true, 28, at + 16);
    gl.vertexAttribPointer(3, 4, gl.UNSIGNED_BYTE, true, 28, at + 20);
    gl.vertexAttribPointer(4, 4, gl.UNSIGNED_BYTE, true, 28, at + 24);
  }

  /** A finished mesh (Kit.mesh): one draw. */
  function draw(pr, m, x, y, z, yaw) {
    if (!m || !m.n) { return; }
    gl.uniform4f(pr.u.uAt, x, y, z, yaw || 0);
    gl.bindBuffer(gl.ARRAY_BUFFER, m.vb);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, m.ib);
    point(m.at || 0);
    gl.drawElements(gl.TRIANGLES, m.n, gl.UNSIGNED_SHORT, m.first || 0);
    drew(m.n / 3);
  }

  return { init: init, walls: walls, grounds: grounds, draw: draw, point: point, lit: lit, tex: tex };
})();

/* ---------------- the builder ---------------- */

/** Lamps near what is being built, in its own metres: x, y, z, r, g, b, reach. Set before building. */
var kitLamps = [];

function Kit(nv, ni) {
  this.buf = new ArrayBuffer(nv * 28);
  this.f = new Float32Array(this.buf);
  this.i8 = new Int8Array(this.buf);
  this.u8 = new Uint8Array(this.buf);
  this.u16 = new Uint16Array(this.buf);
  this.idx = new Uint16Array(ni);
  this.max = nv - 8;
  this.maxI = ni - 12;
  this.clear();
}

Kit.prototype.clear = function () {
  this.nv = 0;
  this.ni = 0;
  this.go(0, 0, 0, 0);
  this.tint(1, 1, 1);
  this.open = 1;
};

/** The place walls are given from: u along the wall, v up, w out of it. `yaw` 0: u is +x, out is +z. */
Kit.prototype.go = function (x, y, z, yaw) {
  this.ox = x; this.oy = y; this.oz = z;
  var c = Math.cos(yaw), s = Math.sin(yaw);
  this.ux = c; this.uz = -s;
  this.wx = s; this.wz = c;
};

/** Moves the place along itself. */
Kit.prototype.shift = function (u, v, w) {
  this.ox += this.ux * u + this.wx * w;
  this.oy += v;
  this.oz += this.uz * u + this.wz * w;
};

Kit.prototype.tint = function (r, g, b) { this.r = r; this.g = g; this.b = b; };

Kit.prototype.vert = function (x, y, z, nx, ny, nz, u, v, shade) {
  var i = this.nv;
  if (i >= this.max) { return this.max - 1; }
  this.nv++;
  var o = i * 7;
  this.f[o] = x; this.f[o + 1] = y; this.f[o + 2] = z;
  var b = i * 28;
  this.i8[b + 12] = nx * 127; this.i8[b + 13] = ny * 127; this.i8[b + 14] = nz * 127;
  this.i8[b + 15] = clamp(this.open * shade * 2 - 1, -1, 1) * 127;
  this.u16[b / 2 + 8] = u * 65535; this.u16[b / 2 + 9] = v * 65535;
  this.u8[b + 20] = clamp(this.r * shade * 128, 0, 255); this.u8[b + 21] = clamp(this.g * shade * 128, 0, 255); this.u8[b + 22] = clamp(this.b * shade * 128, 0, 255); this.u8[b + 23] = 255;
  var lr = 0, lg = 0, lb = 0;
  for (var k = 0; k < kitLamps.length; k++) {
    var L = kitLamps[k];
    var dx = L[0] - x, dy = L[1] - y, dz = L[2] - z;
    var d2 = dx * dx + dy * dy + dz * dz;
    var q = 1 - d2 / (L[6] * L[6]);
    if (q <= 0) { continue; }
    var d = Math.sqrt(d2) + 0.01;
    var n = (dx * nx + dy * ny + dz * nz) / d * 0.75 + 0.25;
    if (n <= 0) { continue; }
    var a = q * q * n * 3.2 / (1 + d2 * 0.09);
    lr += L[3] * a; lg += L[4] * a; lb += L[5] * a;
  }
  this.u8[b + 24] = Math.min(255, lr * 128); this.u8[b + 25] = Math.min(255, lg * 128); this.u8[b + 26] = Math.min(255, lb * 128); this.u8[b + 27] = 255;
  return i;
};

Kit.prototype.tri = function (a, b, c) {
  if (this.ni >= this.maxI) { return; }
  var n = this.ni;
  this.idx[n] = a; this.idx[n + 1] = b; this.idx[n + 2] = c;
  this.ni = n + 3;
};

/** Four corners in (u, v, w), counter-clockwise from the front starting bottom left; q is a picture cell. */
Kit.prototype.quad = function (a0, a1, a2, b0, b1, b2, c0, c1, c2, d0, d1, d2, q, s0, s1) {
  var ex = b0 - a0, ey = b1 - a1, ez = b2 - a2, gx = d0 - a0, gy = d1 - a1, gz = d2 - a2;
  if (Math.abs(ex) + Math.abs(ey) + Math.abs(ez) < 1e-5) { ex = c0 - d0; ey = c1 - d1; ez = c2 - d2; }
  if (Math.abs(gx) + Math.abs(gy) + Math.abs(gz) < 1e-5) { gx = c0 - b0; gy = c1 - b1; gz = c2 - b2; }
  var nu = ey * gz - ez * gy, nv = ez * gx - ex * gz, nw = ex * gy - ey * gx;
  var l = Math.sqrt(nu * nu + nv * nv + nw * nw) || 1;
  nu /= l; nv /= l; nw /= l;
  var X = this.ux * nu + this.wx * nw, Z = this.uz * nu + this.wz * nw;
  var lo = s0 === undefined ? 1 : s0, hi = s1 === undefined ? 1 : s1;
  var i = this.put(a0, a1, a2, X, nv, Z, q[0], q[3], lo);
  var j = this.put(b0, b1, b2, X, nv, Z, q[2], q[3], lo);
  var k = this.put(c0, c1, c2, X, nv, Z, q[2], q[1], hi);
  var m = this.put(d0, d1, d2, X, nv, Z, q[0], q[1], hi);
  this.tri(i, j, k);
  this.tri(i, k, m);
};

Kit.prototype.put = function (u, v, w, nx, ny, nz, tu, tv, shade) {
  return this.vert(this.ox + this.ux * u + this.wx * w, this.oy + v, this.oz + this.uz * u + this.wz * w, nx, ny, nz, tu, tv, shade);
};

/** Upright, facing out. */
Kit.prototype.face = function (u0, u1, v0, v1, w, q, s0, s1) {
  this.quad(u0, v0, w, u1, v0, w, u1, v1, w, u0, v1, w, q, s0, s1);
};

/** Upright, facing along u (d > 0) or back along it. */
Kit.prototype.end = function (w0, w1, v0, v1, u, d, q, s0, s1) {
  if (d > 0) { this.quad(u, v0, w1, u, v0, w0, u, v1, w0, u, v1, w1, q, s0, s1); } else { this.quad(u, v0, w0, u, v0, w1, u, v1, w1, u, v1, w0, q, s0, s1); }
};

/** Flat, facing up. */
Kit.prototype.lid = function (u0, u1, w0, w1, v, q, s) {
  this.quad(u0, v, w1, u1, v, w1, u1, v, w0, u0, v, w0, q, s, s);
};

/** A box standing at u, v, w (its middle, its foot, its middle). */
Kit.prototype.box = function (u, v, w, du, dv, dw, q, s0, noTop) {
  var a = u - du / 2, b = u + du / 2, c = w - dw / 2, d = w + dw / 2;
  this.face(a, b, v, v + dv, d, q, s0);
  this.end(c, d, v, v + dv, a, -1, q, s0);
  this.end(c, d, v, v + dv, b, 1, q, s0);
  this.quad(b, v, c, a, v, c, a, v + dv, c, b, v + dv, c, q, s0);
  if (!noTop) { this.lid(a, b, c, d, v + dv, q); }
};

/** A round post or pipe between two places, n-sided, r0 to r1. */
Kit.prototype.pipe = function (a, b, r0, r1, n, q, s0, cap) {
  var dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
  var l = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
  dx /= l; dy /= l; dz /= l;
  var px = Math.abs(dy) > 0.9 ? 1 : 0, py = Math.abs(dy) > 0.9 ? 0 : 1;
  var ax = dy * 0 - dz * py, ay = dz * px - dx * 0, az = dx * py - dy * px;
  var al = Math.sqrt(ax * ax + ay * ay + az * az);
  ax /= al; ay /= al; az /= al;
  var bx = dy * az - dz * ay, by = dz * ax - dx * az, bz = dx * ay - dy * ax;
  var first = -1, last0 = 0, last1 = 0;
  for (var i = 0; i <= n; i++) {
    var t = i / n * 6.28318;
    var c = Math.cos(t), s = Math.sin(t);
    var nx = ax * c + bx * s, ny = ay * c + by * s, nz = az * c + bz * s;
    var X = this.ux * nx + this.wx * nz, Z = this.uz * nx + this.wz * nz;
    var tu = q[0] + (q[2] - q[0]) * i / n;
    var p0 = this.put(a[0] + nx * r0, a[1] + ny * r0, a[2] + nz * r0, X, ny, Z, tu, q[3], s0 === undefined ? 1 : s0);
    var p1 = this.put(b[0] + nx * r1, b[1] + ny * r1, b[2] + nz * r1, X, ny, Z, tu, q[1], 1);
    if (i > 0) { this.tri(last0, p0, p1); this.tri(last0, p1, last1); } else { first = p1; }
    last0 = p0; last1 = p1;
  }
  if (cap) {
    var m = this.put(b[0], b[1], b[2], this.ux * dx + this.wx * dz, dy, this.uz * dx + this.wz * dz, (q[0] + q[2]) / 2, (q[1] + q[3]) / 2, 1);
    for (i = 0; i < n; i++) { this.tri(first + i * 2, first + i * 2 + 2, m); }
  }
};

/** Part of a cell: from a to b across and c to d down, in shares. */
function cut(q, a, c, b, d) {
  return [q[0] + (q[2] - q[0]) * a, q[1] + (q[3] - q[1]) * c, q[0] + (q[2] - q[0]) * b, q[1] + (q[3] - q[1]) * d];
}

/** A stretch of plain wall, four metres of it to a cell, facing out. */
Kit.prototype.plain = function (u0, u1, v0, v1, w, q, s0) {
  var T = 4;
  for (var u = u0; u < u1 - 0.01; u = Math.min(u1, (Math.floor(u / T + 0.001) + 1) * T)) {
    var e = Math.min(u1, (Math.floor(u / T + 0.001) + 1) * T);
    for (var v = v0; v < v1 - 0.01; v = Math.min(v1, (Math.floor(v / T + 0.001) + 1) * T)) {
      var h = Math.min(v1, (Math.floor(v / T + 0.001) + 1) * T);
      var a = u / T - Math.floor(u / T + 0.001), b = v / T - Math.floor(v / T + 0.001);
      this.face(u, e, v, h, w, cut(q, Math.max(0, a), 1 - Math.min(1, b + (h - v) / T), Math.min(1, a + (e - u) / T), 1 - Math.max(0, b)), v < 0.1 ? s0 || 0.7 : 1, 1);
    }
  }
};

/** The same, for the end of a building: turned to face along u. */
Kit.prototype.flank = function (w0, w1, v0, v1, u, d, q, s0) {
  var T = 4;
  for (var w = w0; w < w1 - 0.01; w += T) {
    var e = Math.min(w1, w + T);
    for (var v = v0; v < v1 - 0.01; v += T) {
      var h = Math.min(v1, v + T);
      this.end(w, e, v, h, u, d, cut(q, 0, 1 - (h - v) / T, (e - w) / T, 1), v < 0.1 ? s0 || 0.7 : 1, 1);
    }
  }
};

/** A sloping plane of roof from the eaves (v0, w0) to the ridge (v1, w1), u0 to u1. */
Kit.prototype.slope = function (u0, u1, v0, w0, v1, w1, q) {
  var T = 4;
  var run = Math.sqrt((v1 - v0) * (v1 - v0) + (w1 - w0) * (w1 - w0));
  var rows = Math.max(1, Math.round(run / T));
  for (var u = u0; u < u1 - 0.01; u += T) {
    var e = Math.min(u1, u + T);
    for (var r = 0; r < rows; r++) {
      var a = r / rows, b = (r + 1) / rows;
      var va = v0 + (v1 - v0) * a, vb = v0 + (v1 - v0) * b, wa = w0 + (w1 - w0) * a, wb = w0 + (w1 - w0) * b;
      var c = cut(q, 0, 0, (e - u) / T, Math.min(1, run / rows / T));
      if (w0 >= w1) { this.quad(u, va, wa, e, va, wa, e, vb, wb, u, vb, wb, c); } else { this.quad(e, va, wa, u, va, wa, u, vb, wb, e, vb, wb, c); }
    }
  }
};

/** Three corners, facing out by their order. */
Kit.prototype.gable = function (a, b, c, q) {
  this.quad(a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2], c[0], c[1], c[2], q);
};

/** Its own buffers, for things that are drawn by themselves. */
Kit.prototype.mesh = function () {
  var m = { vb: gl.createBuffer(), ib: gl.createBuffer(), n: this.ni, at: 0, first: 0 };
  gl.bindBuffer(gl.ARRAY_BUFFER, m.vb);
  gl.bufferData(gl.ARRAY_BUFFER, this.u8.subarray(0, this.nv * 28), gl.STATIC_DRAW);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, m.ib);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, this.idx.subarray(0, this.ni), gl.STATIC_DRAW);
  return m;
};

/** Cut-outs: a card from the CARD sheet, standing with its foot at (u, v, w), turned by its own yaw. */
Kit.prototype.card = function (name, u, v, w, scale, turn, lean, flip) {
  var q = CARD[name];
  // a tree on the kerb is looked at along the road and never across it: turned to the lens, or it is a strip
  if (q[5] > 5 && Math.abs(this.wx) > 0.7) { turn = (turn || 0) * 0.5 + (this.uz < 0 ? 0.95 : -0.95); }
  var c = Math.cos(turn || 0), s = Math.sin(turn || 0), sh = name === 'weeds' ? 0.5 : 1;
  var hw = q[4] * scale / 2, h = q[5] * scale;
  var lx = (lean || 0) * h;
  var X = this.ux * s + this.wx * c, Z = this.uz * s + this.wz * c;
  var u0 = flip ? q[2] : q[0], u1 = flip ? q[0] : q[2];
  var a = this.put(u - hw * c, v, w + hw * s, X, 0.25, Z, u0, q[3], 0.75 * sh);
  var b = this.put(u + hw * c, v, w - hw * s, X, 0.25, Z, u1, q[3], 0.75 * sh);
  var d = this.put(u + hw * c + lx, v + h, w - hw * s, X, 0.35, Z, u1, q[1], sh);
  var e = this.put(u - hw * c + lx, v + h, w + hw * s, X, 0.35, Z, u0, q[1], sh);
  this.tri(a, b, d);
  this.tri(a, d, e);
};

/** A run of fence from u0 to u1, standing on v, `tall` metres or as drawn. */
Kit.prototype.fence = function (name, u0, u1, v, w, tall) {
  var q = CARD[name];
  var step = q[4];
  var n = Math.max(1, Math.round((u1 - u0) / step));
  var h = tall || q[5];
  for (var i = 0; i < n; i++) {
    var a = u0 + (u1 - u0) * i / n, b = u0 + (u1 - u0) * (i + 1) / n;
    this.quad(a, v, w, b, v, w, b, v + h, w, a, v + h, w, q, 0.7, 1);
  }
};
