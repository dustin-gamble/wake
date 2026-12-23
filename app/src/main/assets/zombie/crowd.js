'use strict';

/**
 * The rest of the horde. Forty bodies would be eighty thousand triangles, so only the front few are
 * real: behind them come pictures of the same bodies, taken once at the start (five of them, eight
 * moments of the stride), stood up in the street with their own eyes, height, colour and step. The same
 * pictures laid on the road are everybody's shadow, stretched towards you by the moon behind them.
 */

var CROWD_VS =
  'attribute vec3 aPos;\n' +
  'attribute vec2 aUV;\n' +
  'attribute vec4 aCol;\n' +
  'uniform mat4 uVP;\n' +
  AIR_VS +
  'varying vec2 vUV;\n' +
  'varying vec4 vC;\n' +
  'void main() {\n' +
  '  vUV = aUV;\n' +
  '  vC = aCol;\n' +
  '  air(aPos);\n' +
  '  gl_Position = uVP * vec4(aPos, 1.0);\n' +
  '}\n';
var CROWD_FS =
  'precision mediump float;\n' +
  'uniform sampler2D uTex;\n' +
  'varying vec2 vUV;\n' +
  'varying vec4 vC;\n' +
  SHOW_FS +
  'void main() {\n' +
  '  vec4 t = texture2D(uTex, vUV);\n' +
  '  if (t.a < 0.45) { discard; }\n' +
  '  vec3 c = t.rgb * t.rgb;\n' +
  '  c *= (1.0 + 0.55 * c) * vC.rgb * 2.0;\n' +
  '  gl_FragColor = vec4(show(c), 1.0);\n' +
  '}\n';
var SHADE_FS =
  'precision mediump float;\n' +
  'uniform sampler2D uTex;\n' +
  'varying vec2 vUV;\n' +
  'varying vec4 vC;\n' +
  'varying vec4 vAir;\n' +
  'void main() {\n' +
  '  gl_FragColor = vec4(0.004, 0.006, 0.014, texture2D(uTex, vUV).a * vC.a * vAir.a);\n' +
  '}\n';

var Crowd = (function () {
  var TYPES = ['clerk', 'gran', 'cook', 'gown', 'dasher', 'survivor', 'runner', 'brute'];
  var PH = 8;
  var CW = 64, CH = 128;
  var pr = null, sh = null;
  var tex = null, tries = 0;
  var taken = false;
  var vbo = null, ibo = null;
  var MAX = 90;
  var buf = new ArrayBuffer(MAX * 4 * 24);
  var f = new Float32Array(buf), u8 = new Uint8Array(buf);
  var n = 0, base = 0;
  var tall = {};

  function init() {
    pr = R3.program(CROWD_VS, CROWD_FS, ['aPos', 'aUV', 'aCol'], ['uVP', 'uTex'].concat(AIR_U));
    sh = R3.program(CROWD_VS, SHADE_FS, ['aPos', 'aUV', 'aCol'], ['uVP', 'uTex'].concat(AIR_U));
    taken = false; tex = null; tries = 0;
    vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, buf.byteLength, gl.DYNAMIC_DRAW);
    var q = new Uint16Array(MAX * 6);
    for (var i = 0; i < MAX; i++) { q.set([i * 4, i * 4 + 1, i * 4 + 2, i * 4, i * 4 + 2, i * 4 + 3], i * 6); }
    ibo = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, q, gl.STATIC_DRAW);
  }

  /** Photographs everybody, head on. Once, when their pictures are up; a few milliseconds. */
  function take() {
    if (taken || tries > 3 || gl.isContextLost()) { return; }
    taken = true;
    tries++;
    var W = PH * CW, H = TYPES.length * CH;
    if (tex) { gl.deleteTexture(tex); }
    var sheet = Picture.target(W, H, null, true);              // checked and tried again: a bad one would be an invisible horde
    tex = sheet.tex;
    gl.bindFramebuffer(gl.FRAMEBUFFER, sheet.fb);
    gl.viewport(0, 0, W, H);
    gl.clearColor(0.10, 0.12, 0.14, 0);
    gl.depthMask(true);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.enable(gl.DEPTH_TEST);
    var air = night.air.slice(), key = night.key.slice(), kc = night.keyCol.slice(), sk = night.sky.slice(), gd = night.gnd.slice(), fg = night.fog.slice(), fm = night.fogMoon.slice();
    setNight(0, 0);
    night.air = [0, 1, 0];
    night.fog = [0, 0, 0]; night.fogMoon = [0, 0, 0];
    // lit from in front of us: the figures below look down +z, as they will down the road
    var vp = new Float32Array(16);
    R3.viewProj(vp, 2 * Math.atan(1.10 / 30), CW / CH, 1, 90, [0, 0, 1], [0, 1, 0]);
    for (var t = 0; t < TYPES.length; t++) {
      var kind = { dasher: 'dasher', survivor: 'survivor', runner: 'you', brute: 'brute' }[TYPES[t]] || 'walker';
      var fig = new Figure(TYPES[t], kind, 11 + t * 5);
      var k = kind === 'brute' ? 0.86 : 1;
      tall[TYPES[t]] = 2.2 / k;
      fig.reach = 1;
      fig.v = kind === 'dasher' ? 5.2 : kind === 'you' ? 3.8 : 3.3;
      fig.s = 1000;
      for (var j = 0; j < 40; j++) { fig.s += fig.v / 60; fig.walk(1 / 60); }
      for (var p = 0; p < PH; p++) {
        var goal = Math.floor(fig.ph) + 1 + p / PH;
        while (fig.ph < goal) { fig.s += fig.v / 120; fig.walk(1 / 120); }
        fig.yaw = -roadTurn(fig.s);
        fig.warmCol = [0.05, 0.035, 0.02];
        fig.pose(roadX(fig.s), roadY(fig.s) + 1.06 / k, -fig.s - 30 / 1);
        for (var b = 0; b < 14; b++) { for (var c = 0; c < 12; c++) { fig.bones[b * 12 + c] *= k; } fig.bones[b * 12 + 11] += 30 - 30 * k; }
        gl.viewport(p * CW, t * CH, CW, CH);
        cam.ground = 0; cam.y = 0;
        Folk.begin(vp, 1.25);
        Folk.draw(fig);
      }
    }
    // is anybody there? Every type, across the middle of its first picture
    var row = new Uint8Array(CW * 4), there = 0;
    for (t = 0; t < TYPES.length; t++) {
      gl.readPixels(0, t * CH + (CH >> 1), CW, 1, gl.RGBA, gl.UNSIGNED_BYTE, row);
      for (var x = 3, solid = 0; x < row.length; x += 4) { if (row[x] > 40) { solid++; } }
      if (solid > 2) { there++; }
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.generateMipmap(gl.TEXTURE_2D);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_NEAREST);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.deleteFramebuffer(sheet.fb);
    gl.deleteRenderbuffer(sheet.rb);
    night.air = air; night.key = key; night.keyCol = kc; night.sky = sk; night.gnd = gd; night.fog = fg; night.fogMoon = fm;
    if ((sheet.bad || there < TYPES.length) && !gl.isContextLost()) {
      report('horde', 'pictures ' + there + ' of ' + TYPES.length + ', buffer ' + sheet.bad + ', try ' + tries);
      taken = false;
      if (tries > 3) { tell('fail', 'the horde could not be drawn'); }       // the flat street knows how
    }
  }

  function corner(x, y, z, u, v, r, g, b, a) {
    var o = n * 6;
    f[o] = x; f[o + 1] = y; f[o + 2] = z; f[o + 3] = u; f[o + 4] = v;
    var c = n * 24 + 20;
    u8[c] = r; u8[c + 1] = g; u8[c + 2] = b; u8[c + 3] = a;
    n++;
  }

  function start() { n = 0; }

  function cell(type, ph) {
    var p = Math.floor((ph - Math.floor(ph)) * PH) % PH;
    return [p / PH + 0.002, type / TYPES.length + 0.002, (p + 1) / PH - 0.002, (type + 1) / TYPES.length - 0.002];
  }

  /** Standing up, facing the lens but upright. x, y, z from the lens, at the feet. */
  function stand(type, ph, x, y, z, scale, flip, r, g, b, lean) {
    if (n > MAX * 4 - 8) { return; }
    var q = cell(type, ph);
    var h = tall[TYPES[type]] * scale, w = h * 0.25;
    var d = Math.sqrt(x * x + z * z) || 1;
    var rx = -z / d * w, rz = x / d * w;
    if (flip) { rx = -rx; rz = -rz; }
    var lx = rx / w * (lean || 0) * h, lz = rz / w * (lean || 0) * h;
    y -= 0.02 * h;
    corner(x - rx, y, z - rz, q[0], q[1], r, g, b, 255);
    corner(x + rx, y, z + rz, q[2], q[1], r, g, b, 255);
    corner(x + rx + lx, y + h, z + rz + lz, q[2], q[3], r, g, b, 255);
    corner(x - rx + lx, y + h, z - rz + lz, q[0], q[3], r, g, b, 255);
  }

  /** Lying on the road away from the moon. */
  function lie(type, ph, x, y, z, scale, long, dark) {
    if (n > MAX * 4 - 8) { return; }
    var q = cell(type, ph);
    var w = tall[TYPES[type]] * scale * 0.25;
    var kx = -night.key[0], kz = -night.key[2];
    var l = Math.sqrt(kx * kx + kz * kz);
    kx /= l; kz /= l;
    var px = -kz * w, pz = kx * w;
    x -= kx * 0.10; z -= kz * 0.10;
    var L = long * scale;
    y += 0.035;
    corner(x - px, y, z - pz, q[0], q[1], 0, 0, 0, dark);
    corner(x + px, y, z + pz, q[2], q[1], 0, 0, 0, dark);
    corner(x + px + kx * L, y, z + pz + kz * L, q[2], q[3], 0, 0, 0, dark * 0.25);
    corner(x - px + kx * L, y, z - pz + kz * L, q[0], q[3], 0, 0, 0, dark * 0.25);
  }

  function upload() {
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    if (n) { gl.bufferSubData(gl.ARRAY_BUFFER, 0, u8.subarray(0, n * 24)); }
  }

  /** Quads from a to b of what was gathered since start(): the shadows, or the bodies. */
  function draw(shade, a, b) {
    if (b <= a) { return; }
    var p = shade ? sh : pr;
    R3.use(p);
    gl.uniformMatrix4fv(p.u.uVP, false, cam.vp);
    setAir(p);
    gl.uniform1i(p.u.uTex, 0);
    bindTex(0, tex);
    gl.disable(gl.CULL_FACE);
    if (shade) {
      gl.enable(gl.BLEND);
      gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
      gl.depthMask(false);
    } else {
      gl.disable(gl.BLEND);
      gl.depthMask(true);
    }
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 24, 0);
    gl.vertexAttribPointer(1, 2, gl.FLOAT, false, 24, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 24, 20);
    gl.drawElements(gl.TRIANGLES, (b - a) * 6, gl.UNSIGNED_SHORT, a * 12);
    drew((b - a) * 2);
    gl.disable(gl.BLEND);
    gl.depthMask(true);
  }

  return { init: init, take: take, start: start, stand: stand, lie: lie, upload: upload, draw: draw, count: function () { return n / 4; }, TYPES: TYPES, taken: function () { return taken; } };
})();
