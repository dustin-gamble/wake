'use strict';

/**
 * The night: how light it is, the sky and the moon, what stands on the horizon, and everything that
 * glows or drifts. The moon is always behind the horde, low and too big, because that is how it would be
 * in the film: it rims everybody, and it lays a path down the wet road from them to you.
 */

var SKY_VS =
  'attribute vec3 aPos;\n' +
  'attribute vec2 aUV;\n' +
  'uniform mat4 uVP;\n' +
  'varying vec2 vUV;\n' +
  'varying float vH;\n' +
  'void main() {\n' +
  '  vUV = aUV;\n' +
  '  vH = aPos.y;\n' +
  '  gl_Position = (uVP * vec4(aPos, 1.0)).xyww;\n' +
  '}\n';
var SKY_FS =
  'precision mediump float;\n' +
  'uniform sampler2D uTex;\n' +
  'uniform vec4 uTone;\n' +
  'uniform vec3 uFogA;\n' +
  'varying vec2 vUV;\n' +
  'varying float vH;\n' +
  'void main() {\n' +
  '  vec3 c = texture2D(uTex, vUV).rgb;\n' +
  '  c = c * c * uTone.rgb + uTone.w;\n' +
  '  c = mix(c, uFogA, 0.75 * exp(-max(vH, 0.0) * 0.085));\n' +
  '  c = c * (1.0 + c * 0.12) / (1.0 + c * 0.62);\n' +
  '  gl_FragColor = vec4(sqrt(c), 1.0);\n' +
  '}\n';

var GLOW_VS =
  'attribute vec3 aPos;\n' +
  'attribute vec4 aUV;\n' +
  'attribute vec4 aCol;\n' +
  'uniform mat4 uVP;\n' +
  'varying vec2 vUV;\n' +
  'varying vec4 vC;\n' +
  'void main() {\n' +
  '  vUV = aUV.xy * 0.99609375;\n' +
  '  vC = aCol;\n' +
  '  gl_Position = uVP * vec4(aPos, 1.0);\n' +
  '}\n';
/* One call for what shines and what veils: the colour is added, and the alpha says how much of what is behind it goes. */
var GLOW_FS =
  'precision mediump float;\n' +
  'uniform sampler2D uTex;\n' +
  'varying vec2 vUV;\n' +
  'varying vec4 vC;\n' +
  'void main() {\n' +
  '  vec4 t = texture2D(uTex, vUV);\n' +
  '  vec3 c = t.rgb * vC.rgb * t.a;\n' +
  '  float n = fract(dot(gl_FragCoord.xy, vec2(0.7548777, 0.5698403)));\n' +       // no rings in the dark
  '  gl_FragColor = vec4(c + (n - 0.5) * 0.006 * step(0.002, c.g), t.a * vC.a);\n' +
  '}\n';

var MOON_AZ = Math.atan2(-0.125, 0.988);
var Sky = (function () {
  var pr = null, gp = null;
  var vb = null, ib = null, n = 0;
  var tex = null, loose = null;
  var far = [];
  var dyn = null;
  var MAX = 620;

  function init() {
    pr = R3.program(SKY_VS, SKY_FS, ['aPos', 'aUV'], ['uVP', 'uTex', 'uTone', 'uFogA']);
    gp = R3.program(GLOW_VS, GLOW_FS, ['aPos', 'aUV', 'aCol'], ['uVP', 'uTex']);
    tex = dotTex(20, 30, 52, 255);
    loose = dotTex(0, 0, 0, 0);
    picture(TEX_SKY, function (im) { tex = texFrom(im, true, false); });
    picture(TEX_LOOSE, function (im) { loose = texFrom(im, false, false); });
    var v = [], q = [];
    var seg = 36, rows = [[-6, 1], [0, 0.995], [6, 0.85], [14, 0.65], [26, 0.35], [40, 0.01]];
    for (var r = 0; r < rows.length; r++) {
      for (var i = 0; i <= seg; i++) {
        var a = i / seg * Math.PI * 2 + MOON_AZ - Math.PI, e = rows[r][0] * Math.PI / 180;
        v.push(Math.sin(a) * Math.cos(e) * 100, Math.sin(e) * 100, Math.cos(a) * Math.cos(e) * 100, i / seg, rows[r][1]);
        if (r && i) { var k = r * (seg + 1) + i; q.push(k - seg - 2, k - seg - 1, k, k - seg - 2, k, k - 1); }
      }
    }
    vb = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, vb); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(v), gl.STATIC_DRAW);
    ib = gl.createBuffer(); gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ib); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(q), gl.STATIC_DRAW);
    n = q.length;
    far = [];
    dyn = new R3.DynBuffer(MAX * 6);
  }

  function draw() {
    R3.use(pr);
    gl.uniformMatrix4fv(pr.u.uVP, false, cam.vp);
    gl.uniform4f(pr.u.uTone, night.skyTone, night.skyTone, night.skyTone * 1.04, night.flash * 0.10);
    var m = Math.max(0, (cam.fwd[0] * night.moon[0] + cam.fwd[2] * night.moon[2]));
    m = m * m * 0.35;
    gl.uniform3f(pr.u.uFogA, night.fog[0] + night.fogMoon[0] * m, night.fog[1] + night.fogMoon[1] * m, night.fog[2] + night.fogMoon[2] * m);
    gl.uniform1i(pr.u.uTex, 0);
    bindTex(0, tex);
    gl.depthFunc(gl.LEQUAL);
    gl.depthMask(false);
    gl.disable(gl.CULL_FACE);
    gl.disable(gl.BLEND);
    gl.bindBuffer(gl.ARRAY_BUFFER, vb);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ib);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 2, gl.FLOAT, false, 20, 12);
    gl.drawElements(gl.TRIANGLES, n, gl.UNSIGNED_SHORT, 0);
    gl.depthFunc(gl.LESS);
    drew(n / 3);
  }

  /* ---------------- the horizon: one mesh a district, seen only as shapes in the haze ---------------- */

  function horizon(d) {
    if (far[d]) { return far[d]; }
    var k = new Kit(6000, 12000);
    var r = seeded(d * 97 + 13);
    kitLamps = [];
    var W = WALL.white;
    function put(a, dist) { k.go(Math.sin(a) * dist, -1, Math.cos(a) * dist, a + Math.PI); }
    // one roof against the sky, no two alike: ridge off centre, a hip, a lean-to, a flat with a tank on it
    function block(u, w, h, dark) {
      var l = u - w / 2, q = u + w / 2, t = r(), rise = w * (0.22 + r() * 0.24);
      k.tint(dark, dark, dark * 1.15);
      k.face(l, q, 0, h, 0, W);
      if (t < 0.34) { k.gable([l, h, 0], [q, h, 0], [u + (r() - 0.5) * w * 0.4, h + rise, 0], W); }
      else if (t < 0.62) { var c = w * (0.18 + r() * 0.14); k.quad(l, h, 0, q, h, 0, q - c, h + rise * 0.7, 0, l + c, h + rise * 0.7, 0, W); }
      else if (t < 0.80) { k.gable([l, h, 0], [q, h, 0], [r() < 0.5 ? l : q, h + rise * 0.7, 0], W); }
      else { k.face(l + w * 0.2, l + w * 0.45, h, h + 1.1, 0, W); }
      if (r() < 0.6) { var cx = l + w * (0.12 + r() * 0.76); k.face(cx - 0.35, cx + 0.35, h * 0.9, h + rise * 0.8 + 0.9, 0.05, W); }
      k.tint(1, 1, 1);
      if (r() < 0.42) { var x = u + (r() - 0.5) * w * 0.7, y = 1.6 + r() * Math.max(0.5, h - 3); k.face(x, x + 0.42, y, y + 0.66, 0.3, WALL.lamp); }
    }
    for (var n = 0; n < 64; n++) {                             // the far row first: on 16 bits of depth, order decides
      var near = n >= 32, i = near ? (n - 32) * 2 + 1 : n * 2, a = i / 64 * Math.PI * 2 + r() * 0.07, dist = near ? 104 + r() * 16 : 138 + r() * 26;
      put(a, dist);
      var K = near ? 0.55 : 0.75, D = near ? 0.03 : 0.05;
      var sea = d === 7 && Math.sin(a) > 0.35 || d === 0 && Math.sin(a) < -0.35;
      if (sea) { if (r() < 0.4) { k.tint(1, 1, 1); k.face(-0.25, 0.25, 1.2, 1.7, 0, WALL.lamp); } if (r() < 0.5) { block(0, 8 + r() * 5, 1.6 + r() * 2, D); } continue; }
      if (d === 6) {
        k.tint(D, D * 1.3, D);
        for (var q = 0; q < 4; q++) {
          var u = (r() - 0.5) * 13, h = (9 + r() * 10) * K, w = (5 + r() * 6) * K;
          k.quad(u - w * 0.3, 0, 0, u + w * 0.3, 0, 0, u + w * 0.5, h * 0.45, 0, u - w * 0.5, h * 0.5, 0, W);
          k.quad(u - w * 0.5, h * 0.5, 0, u + w * 0.5, h * 0.45, 0, u + w * 0.26, h * 0.86, 0, u - w * 0.2, h, 0, W);
        }
        continue;
      }
      var tall = d === 4 ? (8 + r() * 13) : (5 + r() * 5);
      block(-3.4 - r() * 2, 5 + r() * 5, tall * K * 1.35, D);
      if (r() < 0.8) { block(3 + r() * 3, 4 + r() * 5, (tall * (0.6 + r() * 0.6)) * K * 1.35, D); }
      if (d === 1 && i % 9 === 4) { k.tint(D, D, D); k.face(-1.4, 1.4, 0, 13, 0.3, W); k.gable([-1.7, 13, 0.3], [1.7, 13, 0.3], [0, 24, 0.3], W); }
      if ((d === 5 && i % 5 === 2) || (d === 3 && i % 12 === 5)) { k.tint(D, D, D); k.quad(-1.3, 0, 0.3, 1.3, 0, 0.3, 0.8, 26, 0.3, -0.8, 26, 0.3, W); k.tint(1, 1, 1); k.face(-0.4, 0.4, 26, 26.8, 0.4, WALL.redlamp); }
      if ((d === 2 || d === 7) && i % 7 === 3) {                // a crane: two legs, a mast, a long arm
        k.tint(D, D, D);
        k.face(-3.4, -2.8, 0, 14, 0.3, W); k.face(2.8, 3.4, 0, 14, 0.3, W); k.face(-3.4, 3.4, 13.6, 14.8, 0.3, W); k.face(-0.6, 0.6, 14, 24, 0.3, W);
        k.quad(-13, 18.4, 0.3, 8, 20.1, 0.3, 8, 21, 0.3, -13, 19, 0.3, W);
        k.tint(1, 1, 1); k.face(-13.4, -12.7, 18.4, 19.1, 0.4, WALL.redlamp);
      }
    }
    if (d === 7) { put(2.2, 130); k.tint(0.07, 0.07, 0.08); k.quad(-1.4, 0, 0, 1.4, 0, 0, 0.9, 16, 0, -0.9, 16, 0, W); k.tint(1, 1, 1); k.face(-1, 1, 16, 17.6, 0.1, WALL.lamp); }
    return (far[d] = k.mesh());
  }

  function horizonDraw(pr2, d) {
    gl.depthRange(0.9994, 0.9997);                           // behind the street and in front of the moon, however near it is modelled
    gl.depthFunc(gl.LEQUAL);
    Lay.draw(pr2, horizon(d), 0, cam.ground - cam.y, 0, 0);
    gl.depthRange(0, 1);
    gl.depthFunc(gl.LESS);
  }

  /* ---------------- glows, veils and sparks: gathered through the frame, drawn at the end ---------------- */

  var CELL = { moon: [0, 0, 128, 128], puff: [128, 0, 255, 128], soft: [0, 128, 128, 255], streak: [129, 129, 191, 255], spark: [193, 129, 255, 255] };
  var B = null;

  function start() { B = dyn; B.mb.nv = 0; }

  /** Any four-cornered piece, corners relative to the lens, running round it. */
  function piece(c, ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, r, g, b, a) {
    if (B.mb.nv > MAX * 6 - 8) { return; }
    var q = CELL[c];
    r = r > 255 ? 255 : r; g = g > 255 ? 255 : g; b = b > 255 ? 255 : b;
    B.fxVert(ax, ay, az, q[0], q[3], r, g, b, a);
    B.fxVert(bx, by, bz, q[2], q[3], r, g, b, a);
    B.fxVert(cx, cy, cz, q[2], q[1], r, g, b, a);
    B.fxVert(ax, ay, az, q[0], q[3], r, g, b, a);
    B.fxVert(cx, cy, cz, q[2], q[1], r, g, b, a);
    B.fxVert(dx, dy, dz, q[0], q[1], r, g, b, a);
  }

  /** Facing the lens: x, y, z in the world, w x h metres. */
  function face(c, x, y, z, w, h, r, g, b, a) {
    x -= cam.x; y -= cam.y; z -= cam.z;
    var f = cam.fwd;
    if (x * f[0] + y * f[1] + z * f[2] < 0.6) { return; }
    var R = cam.right, U = cam.upv;
    w /= 2; h /= 2;
    var rx = R[0] * w, ry = R[1] * w, rz = R[2] * w, ux = U[0] * h, uy = U[1] * h, uz = U[2] * h;
    piece(c, x - rx - ux, y - ry - uy, z - rz - uz, x + rx - ux, y + ry - uy, z + rz - uz, x + rx + ux, y + ry + uy, z + rz + uz, x - rx + ux, y - ry + uy, z - rz + uz, r, g, b, a);
  }

  /** What a light leaves on wet ground: a streak from below it towards the lens. */
  function gleam(x, y, z, ground, r, g, b, long, wide) {
    var dx = x - cam.x, dz = z - cam.z;
    var d = Math.sqrt(dx * dx + dz * dz);
    if (d < 1.5) { return; }
    var hl = Math.max(0.2, y - ground), hc = Math.max(0.3, cam.y - ground);
    var t = hc / (hc + hl);
    var px = dx / d, pz = dz / d;
    var at = d * t;
    var a0 = Math.max(0.8, at * 0.80), a1 = Math.min(d * 0.94, at + long * (0.7 + at * 0.09));
    // the road goes up and down on the way: follow it, or the streak hangs in the air and crosses people's legs
    var g0 = roadY(-(pz * a0 + cam.z)) - cam.y + 0.05, g1 = roadY(-(pz * a1 + cam.z)) - cam.y + 0.05;
    var w = wide * (0.5 + at * 0.035);
    piece('streak', px * a0 - pz * w, g0, pz * a0 + px * w, px * a0 + pz * w, g0, pz * a0 - px * w, px * a1 + pz * w, g1, pz * a1 - px * w, px * a1 - pz * w, g1, pz * a1 + px * w, r, g, b, 0);
  }

  function flush() {
    if (!B.mb.nv) { return; }
    B.flush();
    R3.use(gp);
    gl.uniformMatrix4fv(gp.u.uVP, false, cam.vp);
    gl.uniform1i(gp.u.uTex, 0);
    bindTex(0, loose);
    gl.disable(gl.CULL_FACE);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.depthMask(false);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 20, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
    gl.drawArrays(gl.TRIANGLES, 0, B.mb.nv);
    drew(B.mb.nv / 3);
    gl.disable(gl.BLEND);
    gl.depthMask(true);
  }

  function moon() {
    var m = night.moon, d = 360;
    var k = night.moonLit;
    face('soft', cam.x + m[0] * d, cam.y + m[1] * d, cam.z + m[2] * d, 150, 150, 34 * k, 44 * k, 62 * k, 0);
    face('moon', cam.x + m[0] * d, cam.y + m[1] * d, cam.z + m[2] * d, 27, 27, 226 * k + 14, 232 * k + 18, 240 * k + 30, 255);
  }

  return { init: init, draw: draw, horizonDraw: horizonDraw, start: start, face: face, piece: piece, gleam: gleam, flush: flush, moon: moon };
})();

/** How light it is, this frame. dark 0..1 is the NIGHT button; flash the lightning. */
function setNight(dark, flash, near) {
  var k = 1 - 0.68 * dark, a = 1 - 0.52 * dark;
  var f = flash;
  night.keyCol[0] = 0.66 * k + 1.6 * f; night.keyCol[1] = 0.82 * k + 1.7 * f; night.keyCol[2] = 1.12 * k + 1.9 * f;
  night.sky[0] = 0.115 * a + 0.5 * f; night.sky[1] = 0.158 * a + 0.55 * f; night.sky[2] = 0.27 * a + 0.7 * f;
  night.gnd[0] = 0.040 * a + 0.1 * f; night.gnd[1] = 0.045 * a + 0.1 * f; night.gnd[2] = 0.062 * a + 0.12 * f;
  night.fog[0] = 0.026 * a * a + 0.05 * f; night.fog[1] = 0.042 * a * a + 0.06 * f; night.fog[2] = 0.076 * a * a + 0.08 * f;
  night.fogMoon[0] = 0.17 * k; night.fogMoon[1] = 0.21 * k; night.fogMoon[2] = 0.29 * k;
  night.air[0] = 0.0035 + 0.0045 * dark; night.air[1] = 1.7 + dark; night.air[2] = 0.018 + 0.014 * dark;
  night.skyTone = 1.35 * (1 - 0.6 * dark);
  night.moonLit = 1 - 0.38 * dark;
  night.gain = 1.9;
  night.dark = dark;
  night.flash = flash;
}
