'use strict';

/**
 * What the rules put in the air (3.39): rings and what turns in them, the checkpoints, and the sparks,
 * dust, vapour and flame that answer what happens. Positions come straight from the feed: `at` metres of
 * run is at * STRETCH down the canyon, an altitude is heightOf() of it, always on the line.
 */

/* ---------------- rings ---------------- */

var RING_R = 0.16 * SPAN;        // RING_BAND: inside it is a pass
var RINGS = 8;                   // drawn at once
var ringProg = null;
var ringMesh = null;
var ringP = new Float32Array(RINGS * 4);
var ringQ = new Float32Array(RINGS * 4);
var ringC = new Float32Array(RINGS * 4);
var ringS = new Float32Array(RINGS * 4);

function ringInit() {
  var vs = '#define HP highp\nattribute vec4 aA;\nattribute vec3 aB;\nuniform mat4 uVP;\nuniform vec4 uP[' + RINGS + '];\nuniform vec4 uQ[' + RINGS + '];\nuniform vec4 uC[' + RINGS + '];\nuniform vec4 uS[' + RINGS + '];\nuniform vec4 uT;\n' + R3.FOG_GLSL
    + 'varying vec4 vC;\nvarying vec4 vL;\nvoid main() {\n  int i = int(aB.y + 0.5);\n  vec4 P = uP[i];\n  vec4 Q = uQ[i];\n  vec4 C = uC[i];\n  vec4 S = uS[i];\n'
    // aA: round the ring, round the tube. aB.x: 0 the tube, 1 the glow outside it; aB.z: which piece it breaks into.
    + '  float w = Q.z * (1.0 + aB.x * 2.4);\n  float out1 = aA.z * w;\n'
    + '  vec2 o = vec2(aA.x * (P.w + out1), aA.y * (Q.w + out1));\n  float f = aA.w * Q.z * (1.0 - aB.x) * 1.3;\n'
    // Broken: each piece goes its own way.
    + '  float h = fract(sin(aB.z * 12.9898) * 43758.5);\n  float h2 = fract(h * 91.7);\n  o += vec2(aA.x, aA.y) * S.x * (4.0 + 12.0 * h);\n  o.y -= S.x * S.x * (4.0 + 10.0 * h2);\n  f += S.x * (h2 - 0.4) * 22.0;\n'
    + '  vec3 d = vec3(Q.x, 0.0, Q.y);\n  vec3 r = vec3(-d.z, 0.0, d.x);\n'
    + '  vec3 p = P.xyz + r * o.x + vec3(0.0, o.y, 0.0) + d * f;\n  gl_Position = uVP * vec4(p, 1.0);\n'
    + '  vec3 n = r * (aA.x * aA.z) + vec3(0.0, aA.y * aA.z, 0.0) + d * aA.w;\n'
    + '  float l = 0.5 + 0.5 * dot(n, uSun);\n'
    // Lights running round it, faster the nearer it is to being next.
    + '  float a = atan(aA.y, aA.x) * 0.15915;\n  float run = fract(a * 6.0 - uT.x * S.y);\n  run = smoothstep(0.55, 1.0, run);\n'
    + '  vec3 c = C.rgb * (0.50 + 0.60 * l) + C.rgb * run * S.z + vec3(1.0, 0.95, 0.8) * pow(l, 12.0) * 0.5 * S.z;\n'
    + '  vec3 v = p / max(length(p), 0.01);\n  float fg = min(fogAmt(p), 0.55) * (1.0 - aB.x);\n'
    + '  vC = vec4(mix(c, fogCol(v), fg), 1.0) * C.a;\n'
    // The one to steer for burns white along the middle of the tube, and stands on a dark edge of its own.
    + '  float isNext = 1.0 - step(0.5, abs(aB.y - uT.y));\n  vC.rgb += vec3(1.0, 0.86, 0.50) * smoothstep(0.50, 0.95, -aA.w) * isNext * (1.0 - aB.x) * C.a * 0.75;\n'
    + '  vL = vec4(aB.x, aA.z, S.w, isNext * 0.62 * smoothstep(30.0, 110.0, length(p)));\n}\n';
  var fs = 'precision mediump float;\nvarying vec4 vC;\nvarying vec4 vL;\nvoid main() {\n'
    + '  if (vL.x > 0.5) { float g = 1.0 - abs(vL.y); gl_FragColor = vec4(vC.rgb * g * g * vL.z, smoothstep(0.0, 0.55, g) * vL.w * vC.a); }\n  else { gl_FragColor = vC; }\n}\n';
  ringProg = R3.program(vs, fs, ['aA', 'aB'], ['uVP', 'uP[0]', 'uQ[0]', 'uC[0]', 'uS[0]', 'uT'].concat(R3.FOG_U));
  var seg = 40;
  var tube = 6;
  var f = [];
  var idx = [];
  for (var k = 0; k < RINGS; k++) {
    for (var part = 0; part < 2; part++) {
      var rows = part ? 3 : tube + 1;
      var base = f.length / 7;
      // Ten pieces of four, each with ends of its own, or a broken ring would be drawn out like toffee.
      for (var n = 0; n < seg / 4 * 5; n++) {
        var i = Math.floor(n / 5) * 4 + n % 5;
        var a = i / seg * Math.PI * 2;
        for (var j = 0; j < rows; j++) {
          var b = j / tube * Math.PI * 2;
          f.push(Math.cos(a), Math.sin(a), part ? j - 1 : Math.cos(b), part ? 0 : Math.sin(b), part, k, Math.floor(n / 5) + 1);
        }
      }
      for (n = 0; n < seg / 4 * 5; n++) {
        if (n % 5 === 4) { continue; }
        for (j = 0; j < rows - 1; j++) {
          var p = base + n * rows + j;
          idx.push(p, p + rows, p + 1, p + 1, p + rows, p + rows + 1);
        }
      }
    }
  }
  ringMesh = meshOf(new Float32Array(f), new Uint16Array(idx));
  ringMesh.each = ringMesh.count / RINGS;
}

/* What happened at a ring stays with it until it is out of sight. */
var ringDone = [];               // { at, branch, t, kind, v } kind: 0 plain, 1 clean, 2 shave, 3 miss
/** A ring before a fork or after it is told of as branch -1 in the list and 0 in what happens: the same thing. */
function doneAt(at, branch) {
  for (var i = ringDone.length - 1; i >= 0; i--) {
    if (Math.abs(ringDone[i].at - at) < 0.06 && ringDone[i].branch === Math.max(0, branch)) { return ringDone[i]; }
  }
  return null;
}
function ringIs(at, branch, kind) {
  ringDone.push({ at: at, branch: Math.max(0, branch), t: now, kind: kind, v: fv.v * STRETCH });
  if (ringDone.length > 12) { ringDone.shift(); }
}

var GOLD = [1.0, 0.76, 0.16];
var PALE = [0.98, 0.90, 0.70];
var TEAL = [0.24, 0.86, 0.76];
var LOST = [0.92, 0.26, 0.20];
var GREY = [0.50, 0.47, 0.50];

/** The rings' uniforms for this frame. `rings` is the feed's own list. */
function ringDraw(cam, rings, x, now) {
  var n = 0;
  var nextN = -1;
  var nextI = -9;
  var next = 1e9;
  for (var i = 0; i < rings.length; i += 5) {
    if (rings[i + 4] === 0 && rings[i] > x - 0.2 && rings[i] < next) { next = rings[i]; }
  }
  for (i = rings.length - 5; i >= 0 && n < RINGS; i -= 5) {
    var at = rings[i];
    var z = at * STRETCH;
    if (z > cam.z + 1500) { continue; }
    var y = heightOf(rings[i + 1]);
    var d = doneAt(at, rings[i + 3]);
    // One you missed breaks. What is left of it is caught up in the plane's wake: it is thrown ahead, across the way you
    // fly, and goes by you in pieces. Far above or below, where it was, nobody would see it.
    if (d && d.kind === 3) { var tm = now - d.t; z = Math.max(me.z - me.surge + 78 * tm - 66 * tm * tm, cam.z - 9); y += (me.y + (y > me.y ? 9 : -9) - y) * (1 - Math.exp(-tm / 0.15)); }
    if (z < cam.z - 4) { continue; }
    var br = rings[i + 3];
    var st = rings[i + 4];
    var ry = br === 2 ? 5.3 : RING_R;
    var rx = RING_R;
    var px = pathX(z) - cam.x;
    if (!R3.sphereVisible(cam.planes, px, y - cam.y, z - cam.z, RING_R * 1.6)) { continue; }
    var sl = pathSlope(z, 24);
    var l = Math.sqrt(1 + sl * sl);
    var c = PALE;
    var al = 1;
    var tube = 0.62;
    var brk = 0;
    var runs = 0.35;
    var hot = 0.25;
    var halo = 0.14;
    var far = z - cam.z;
    if (st === 3) { c = GREY; al = 0.42; tube = 0.42; hot = 0; halo = 0; }
    else if (st === 0 && Math.abs(at - next) < 0.6) {
      c = GOLD;
      nextN = far < 900 ? n : -1;
      tube = Math.max(lerp(0.95, 1.45, smoothstep(25, 90, far)) + 0.12 * Math.sin(now * 5), far * 0.0050);
      runs = 1.4;
      hot = 1.1;
      halo = 0.80;
      nextI = n;
      // Far away it is drawn larger than it is, or it is a thread on the wall; it is its own size again well before you reach it.
      var least = far * 0.044;
      if (least > rx) { ry *= least / rx; rx = least; }
    } else if (d) {
      var t = now - d.t;
      if (d.kind === 3) { c = LOST; brk = 0.16 * smoothstep(0, 0.12, t) + 0.75 * t * t; al = clamp(3.4 - t * 2, 0, 1) * smoothstep(5, 19, far); tube = 1.3; halo = 0.7; hot = 0.6; }
      else {
        c = d.kind === 1 ? TEAL : GOLD;
        var grow = 1 + (d.kind === 1 ? 1.5 : 0.55) * (1 - Math.exp(-t * 4));
        rx *= grow;
        ry *= grow;
        al = clamp(1 - t * 1.7, 0, 1);
        tube = d.kind === 1 ? 1.0 : 0.7;
        hot = 1.4;
        halo = 0.9;
      }
    } else if (st !== 0) { c = st === 2 ? LOST : TEAL; al = 0.5; hot = 0; }
    // Far off it must not thin away to nothing.
    tube = Math.max(tube, far * 0.0021);
    var o = n * 4;
    ringP[o] = px; ringP[o + 1] = y - cam.y; ringP[o + 2] = z - cam.z; ringP[o + 3] = rx;
    ringQ[o] = sl / l; ringQ[o + 1] = 1 / l; ringQ[o + 2] = tube; ringQ[o + 3] = ry;
    ringC[o] = c[0]; ringC[o + 1] = c[1]; ringC[o + 2] = c[2]; ringC[o + 3] = al;
    ringS[o] = brk; ringS[o + 1] = runs; ringS[o + 2] = hot; ringS[o + 3] = halo * (0.7 + 0.6 * light.low);
    n++;
  }
  if (!n) { return; }
  var pr = R3.use(ringProg);
  var u = pr.u;
  gl.enable(gl.BLEND);
  gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
  gl.disable(gl.CULL_FACE);
  gl.uniformMatrix4fv(u.uVP, false, cam.vp);
  setFog(pr);
  gl.uniform4fv(u['uP[0]'], ringP);
  gl.uniform4fv(u['uQ[0]'], ringQ);
  gl.uniform4fv(u['uC[0]'], ringC);
  gl.uniform4fv(u['uS[0]'], ringS);
  gl.uniform4f(u.uT, now % 1000, nextI, 0, 0);
  gl.bindBuffer(gl.ARRAY_BUFFER, ringMesh.vbo);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ringMesh.ibo);
  gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 28, 0);
  gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 28, 16);
  gl.drawElements(gl.TRIANGLES, ringMesh.each * n, gl.UNSIGNED_SHORT, 0);
  if (nextN >= 0) {
    // Where rock hides part of the next one, a ghost of it shows through: it is what you steer by.
    ringC[nextN * 4 + 3] = 0.42;
    ringS[nextN * 4 + 3] = 0;
    gl.uniform4fv(u['uC[0]'], ringC);
    gl.uniform4fv(u['uS[0]'], ringS);
    gl.depthFunc(gl.GREATER);
    gl.drawElements(gl.TRIANGLES, ringMesh.each, gl.UNSIGNED_SHORT, ringMesh.each * nextN * 2);
    gl.depthFunc(gl.LEQUAL);
    frameStats.draws++;
  }
  gl.disable(gl.BLEND);
  frameStats.draws++;
  frameStats.tris += ringMesh.each * n / 3;
}

/* ---------------- what turns in them, and the checkpoints ---------------- */

var gem = [];
var pylon = null;
var gates = [];
var thing = null;                // one pose, used for each in turn
var TEAL8 = [38, 176, 164];
var CREAM8 = [240, 232, 212];

/** The strokes of the figures on the checkpoints: x 0..0.6, y 0..1. */
var GLYPH = {
  '0': [[0, 0.15, 0.15, 0], [0.15, 0, 0.45, 0], [0.45, 0, 0.6, 0.15], [0.6, 0.15, 0.6, 0.85], [0.6, 0.85, 0.45, 1], [0.45, 1, 0.15, 1], [0.15, 1, 0, 0.85], [0, 0.85, 0, 0.15]],
  '1': [[0.12, 0.78, 0.34, 1], [0.34, 1, 0.34, 0], [0.12, 0, 0.56, 0]],
  '2': [[0, 0.82, 0.15, 1], [0.15, 1, 0.45, 1], [0.45, 1, 0.6, 0.84], [0.6, 0.84, 0.6, 0.62], [0.6, 0.62, 0, 0], [0, 0, 0.6, 0]],
  '4': [[0.46, 0, 0.46, 1], [0.46, 1, 0, 0.32], [0, 0.32, 0.64, 0.32]],
  '6': [[0.52, 1, 0.12, 0.62], [0.12, 0.62, 0, 0.36], [0, 0.36, 0, 0.14], [0, 0.14, 0.15, 0], [0.15, 0, 0.45, 0], [0.45, 0, 0.6, 0.15], [0.6, 0.15, 0.6, 0.38], [0.6, 0.38, 0.45, 0.54], [0.45, 0.54, 0.08, 0.54]],
  '8': [[0.12, 0.53, 0, 0.66], [0, 0.66, 0, 0.87], [0, 0.87, 0.13, 1], [0.13, 1, 0.47, 1], [0.47, 1, 0.6, 0.87], [0.6, 0.87, 0.6, 0.66], [0.6, 0.66, 0.48, 0.53], [0.12, 0.53, 0.48, 0.53], [0.12, 0.53, 0, 0.38], [0, 0.38, 0, 0.13], [0, 0.13, 0.13, 0], [0.13, 0, 0.47, 0], [0.47, 0, 0.6, 0.13], [0.6, 0.13, 0.6, 0.38], [0.6, 0.38, 0.48, 0.53]]
};
var GATE_W = 27;                 // a checkpoint's towers stand this far to each side; the way out's stand wide
var EXIT_W = 58;
var figures = [];

function thingsInit() {
  ringInit();
  thing = Plane.pose();
  thing.paint = [0.10, 0.62, 0.57];
  // A cut stone.
  gem[0] = Plane.make(1, function (k) {
    var o = { col: [96, 240, 224], gloss: 1, glow: 0.30 };
    for (var i = 0; i < 8; i++) {
      var a = i / 8 * 6.2832;
      var b = (i + 1) / 8 * 6.2832;
      var c = (a + b) / 2;
      var A = [Math.cos(a), 0.18, Math.sin(a)];
      var D = [Math.cos(b), 0.18, Math.sin(b)];
      var T = [Math.cos(c) * 0.58, 0.62, Math.sin(c) * 0.58];
      var T2 = [Math.cos(c - 0.7854) * 0.58, 0.62, Math.sin(c - 0.7854) * 0.58];
      k.facet([A, D, T], [0, 0, 0], o);
      k.facet([A, T, T2], [0, 0, 0], o);
      k.facet([T, T2, [0, 0.62, 0]], [0, 0, 0], { col: [200, 255, 248], gloss: 1, glow: 0.35 });
      k.facet([A, D, [0, -1.05, 0]], [0, 0, 0], { col: i & 1 ? [40, 200, 190] : [84, 226, 212], gloss: 1, glow: 0.28 });
    }
  });
  function plate(outline, o, th) {
    // A cushion: the outline, a bevel in from it, and a face either side.
    return Plane.make(1, function (k) {
      var n = outline.length;
      for (var s = -1; s <= 1; s += 2) {
        for (var i = 0; i < n; i++) {
          var p = outline[i];
          var q = outline[(i + 1) % n];
          var pi = [p[0] * 0.72, p[1] * 0.72 + (o.lift || 0), s * th];
          var qi = [q[0] * 0.72, q[1] * 0.72 + (o.lift || 0), s * th];
          k.facet([[p[0], p[1], s * th * 0.2], [q[0], q[1], s * th * 0.2], qi, pi], [0, 0, 0], o);
          k.facet([[0, o.lift || 0, s * th * 1.25], pi, qi], [0, 0, 0], o.face || o);
        }
      }
      for (i = 0; i < n; i++) {
        p = outline[i];
        q = outline[(i + 1) % n];
        k.facet([[p[0], p[1], -th * 0.2], [q[0], q[1], -th * 0.2], [q[0], q[1], th * 0.2], [p[0], p[1], th * 0.2]], [0, 0, 0], o);
      }
    });
  }
  var heart = [];
  for (var i = 0; i < 26; i++) {
    var t = i / 26 * 6.2832;
    heart.push([Math.pow(Math.sin(t), 3), (13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t)) / 16.5]);
  }
  gem[1] = plate(heart, { col: [236, 62, 70], gloss: 1, glow: 0.30, lift: 0.05, face: { col: [255, 104, 100], gloss: 1, glow: 0.34 } }, 0.34);
  var star = [];
  for (i = 0; i < 10; i++) { var r = i & 1 ? 0.46 : 1.08; star.push([Math.sin(i / 10 * 6.2832) * r, Math.cos(i / 10 * 6.2832) * r]); }
  gem[2] = plate(star, { col: [250, 160, 34], gloss: 1, glow: 0.35, face: { col: [255, 206, 80], gloss: 1, glow: 0.40 } }, 0.30);

  // An air-race tower: canvas over a tapering frame, banded, with a lamp on top, standing on a stepped footing of
  // laid stone. 100 m tall as made; each is stretched to reach the ground it stands on.
  pylon = Plane.make(1, function (k) {
    var ys = [];
    for (var j = 0; j <= 14; j++) { ys.push(j / 14); }
    function at(u, v) {
      var rr = lerp(2.9, 1.15, u);
      var a = v * 6.2832;
      var sq = 1 / Math.pow(Math.pow(Math.abs(Math.cos(a)), 6) + Math.pow(Math.abs(Math.sin(a)), 6), 1 / 6);
      return [Math.cos(a) * rr * sq, -100 + 100 * u, Math.sin(a) * rr * sq];
    }
    for (j = 0; j < 14; j++) {
      (function (j) {
        k.sheet([ys[j], ys[j + 1]], k.steps(0, 1, 16), at, function (u) { return [0, -100 + 100 * u, 0]; }, { col: j & 1 ? CREAM8 : TEAL8, gloss: 0.3 });
      })(j);
    }
    k.box([0, 0.5, 0], [1.7, 0.5, 1.7], { col: [60, 52, 50], gloss: 0.3 });
    k.box([0, -101, 0], [6.6, 3.2, 6.6], { col: [150, 98, 72], gloss: 0.02 });
    k.box([0.3, -96.4, -0.2], [5.4, 1.7, 5.5], { col: [168, 112, 82], gloss: 0.02 });
    k.box([-0.2, -93.6, 0.1], [4.3, 1.3, 4.2], { col: [182, 126, 94], gloss: 0.02 });
    k.ball([0, 1.9, 0], [0.95, 1.15, 0.95], { col: [255, 214, 120], glow: 0.6, gloss: 1, n: 7 });
  });
  // The line between them: a cable with pennants, and the metres as great lamp-lit figures.
  [400, 800, 1200, 1600, 2000].forEach(function (m, g) {
    gates[g] = Plane.make(1, function (k) {
      var last = null;
      var N = g === 4 ? 44 : 22;
      var wide = g === 4 ? EXIT_W : GATE_W;
      function sag(u) { return -5.2 * (1 - (u * 2 - 1) * (u * 2 - 1)); }
      for (var i = 0; i <= N; i++) {
        var u = i / N;
        var p = [(u * 2 - 1) * wide, sag(u) - 0.5, 0];
        if (last) {
          k.stick(last, p, 0.26, 0.26, { col: [66, 58, 54], gloss: 0.2 });
          // Pennants, out from under the figures.
          var mid = [(last[0] + p[0]) / 2, (last[1] + p[1]) / 2 - 0.1, 0];
          if (Math.abs(mid[0]) > 10.5 || g === 4) {
            var c = g === 4 ? (i & 1 ? [250, 246, 236] : [30, 32, 38]) : i % 3 === 0 ? [240, 92, 72] : i % 3 === 1 ? CREAM8 : [245, 190, 50];
            k.facet([[mid[0] - 0.95, mid[1], 0], [mid[0] + 0.95, mid[1], 0], [mid[0] + 0.2, mid[1] - 3.4, -0.3]], [0, 0, 9], { col: c, gloss: 0.05, g: 5, k: [0, 0, 1], m: (i % 5) / 5 });
          }
        }
        last = p;
      }
    });
    figures[g] = Plane.make(1, function (k) {
      function sag(u) { return -5.2 * (1 - (u * 2 - 1) * (u * 2 - 1)); }
      var i;
      var s = String(m);
      var H = 7.6;
      var W = s.length * 0.86 * H - 0.26 * H;
      for (i = 0; i < s.length; i++) {
        GLYPH[s[i]].forEach(function (e) {
          // In the plane's metres x is to its right, so figures read the right way round from behind.
          var x0 = -W / 2 + i * 0.86 * H;
          k.stick([x0 + e[0] * H, sag(0.5) - 1.4 - H + e[1] * H, 0], [x0 + e[2] * H, sag(0.5) - 1.4 - H + e[3] * H, 0], 0.55, 1.15, { col: [255, 206, 96], gloss: 0.8, glow: 0.30 });
        });
      }
      k.stick([-W / 2 - 0.5, sag(0.5) - 0.9, 0], [W / 2 + 0.5, sag(0.5) - 0.9, 0], 0.4, 0.4, { col: [66, 58, 54] });
    });
  });
}

function gateTop(z) { return Math.min(116, z / STRETCH > 1290 && z < EXIT_Z - 5 ? roofY(z) - 3 : 116); }
var gateHit = -99;               // when the last one was crossed
var gateAt = -1;

/** The lowest ground under a tower's footing. Worked out when it is first wanted for these rules. */
var feet = { key: '', y: new Float32Array(10) };
function towerFoot(g, s, wide, z) {
  if (feet.key !== rule.key) { feet.key = rule.key; feet.y.fill(-999); }
  var i = g * 2 + (s > 0 ? 1 : 0);
  if (feet.y[i] < -900) {
    var a = wide * s;                                  // metres right of the line
    feet.y[i] = Math.min(groundAt(a - 5, z), groundAt(a + 5, z), groundAt(a, z - 5), groundAt(a, z + 5)) + 1.4;
  }
  return feet.y[i];
}

function stand(P, x, y, z, yaw) {
  P.at[0] = x;
  P.at[1] = y;
  P.at[2] = z;
  Plane.aim(P, yaw, 0, 0);
}

function thingsDraw(cam, rings, x, now) {
  thing.wave = now;
  thing.lamp = light.lamp;
  thing.sun = 1;
  thing.haze = 1;
  thing.lift = 0;
  for (var g = 0; g < 5; g++) {
    var z = (g + 1) * 400 * STRETCH;
    if (z < cam.z - 6 || z > cam.z + 1350) { continue; }
    var px = pathX(z);
    var top = gateTop(z);
    if (!R3.sphereVisible(cam.planes, px - cam.x, top - 40 - cam.y, z - cam.z, 75)) { continue; }
    var yaw = Math.atan(pathSlope(z, 24));
    var hot = g === gateAt ? Math.max(0, 1 - (now - gateHit) * 0.8) : 0;
    thing.lamp = Math.max(light.lamp, hot * 1.5);
    thing.sway = 0.6 + hot * 3 * Math.sin(now * 14);
    thing.sun = 0.85;
    var wide = g === 4 ? EXIT_W : GATE_W;
    for (var s = -1; s <= 1; s += 2) {
      stand(thing, px - cam.x - Math.cos(yaw) * wide * s, top - cam.y, z - cam.z + Math.sin(yaw) * wide * s, yaw);
      thing.U[1] = (top - Math.max(0, towerFoot(g, s, wide, z))) / 98;
      Plane.drawMesh(cam.vp, thing, pylon);
    }
    stand(thing, px - cam.x, top - cam.y, z - cam.z, yaw);
    Plane.drawMesh(cam.vp, thing, gates[g]);
    if (game.s !== 3) { Plane.drawMesh(cam.vp, thing, figures[g]); }     // seen from the side they are only in the way
  }
  thing.lamp = 1;
  thing.sway = 0;
  var n = 0;
  for (var i = 0; i < rings.length && n < 3; i += 5) {
    var kind = rings[i + 2];
    var st = rings[i + 4];
    if (kind < 0 || st === 4 || st === 3 || st === 2) { continue; }
    z = rings[i] * STRETCH;
    if (z < cam.z + 2 || z > cam.z + 620) { continue; }
    var size = (rings[i + 3] === 2 ? 1.9 : 2.7) * (1 + 0.55 * smoothstep(30, 110, z - cam.z) + Math.max(0, z - cam.z - 160) * 0.0045);
    px = pathX(z) - cam.x;
    var y = heightOf(rings[i + 1]) + 0.35 * Math.sin(now * 2.2 + i) - cam.y;
    if (!R3.sphereVisible(cam.planes, px, y, z - cam.z, 4)) { continue; }
    stand(thing, px, y, z - cam.z, now * 1.9 + i);
    for (var c = 0; c < 3; c++) { thing.R[c] *= size; thing.U[c] *= size; thing.F[c] *= size; }
    thing.sun = 0.9;
    Plane.drawMesh(cam.vp, thing, gem[kind]);
    n++;
  }
}

/* ---------------- sparks, dust, flame, vapour ---------------- */

var PN = 260;
var ps = { x: new Float64Array(PN), y: new Float64Array(PN), z: new Float64Array(PN), vx: new Float32Array(PN), vy: new Float32Array(PN), vz: new Float32Array(PN),
  t: new Float32Array(PN).fill(9), life: new Float32Array(PN).fill(1), size: new Float32Array(PN), grow: new Float32Array(PN), kind: new Uint8Array(PN), r: new Uint8Array(PN), g: new Uint8Array(PN), b: new Uint8Array(PN), a: new Uint8Array(PN), next: 0 };
var DUST = 0;                    // lit, soft, hangs
var SPARK = 1;                   // a hot streak that falls
var GLINT = 2;                   // a soft light that fades
var PAPER = 3;                   // confetti

function emit(kind, x, y, z, vx, vy, vz, life, size, grow, r, g, b, a) {
  var i = ps.next;
  ps.next = (i + 1) % PN;
  ps.kind[i] = kind;
  ps.x[i] = x; ps.y[i] = y; ps.z[i] = z;
  ps.vx[i] = vx; ps.vy[i] = vy; ps.vz[i] = vz;
  ps.t[i] = 0; ps.life[i] = life; ps.size[i] = size; ps.grow[i] = grow;
  ps.r[i] = r; ps.g[i] = g; ps.b[i] = b; ps.a[i] = a;
}

function partStep(dt) {
  for (var i = 0; i < PN; i++) {
    if (ps.t[i] >= ps.life[i]) { continue; }
    ps.t[i] += dt;
    var k = ps.kind[i];
    var drag = Math.exp(-dt * (k === DUST ? 2.2 : k === PAPER ? 2.0 : 0.6));
    ps.vx[i] *= drag; ps.vy[i] *= drag; ps.vz[i] *= drag;
    if (k === SPARK) { ps.vy[i] -= 16 * dt; } else if (k === PAPER) { ps.vy[i] -= 5 * dt; }
    ps.x[i] += ps.vx[i] * dt; ps.y[i] += ps.vy[i] * dt; ps.z[i] += ps.vz[i] * dt;
    ps.size[i] += ps.grow[i] * dt;
  }
}

/** A card stretched from a to b (from the camera), `w` wide. */
function streak(ax, ay, az, bx, by, bz, w, cell, kind, r, g, b, al) {
  var mb = cards.mb;
  var i = mb.nv;
  if (i + 6 > mb.maxVerts || al < 2) { return; }
  mb.nv = i + 6;
  var dx = bx - ax, dy = by - ay, dz = bz - az;
  // Across: square to both the streak and the look at it.
  var cx = dy * az - dz * ay, cy = dz * ax - dx * az, cz = dx * ay - dy * ax;
  var l = Math.sqrt(cx * cx + cy * cy + cz * cz) || 1;
  cx *= w / l; cy *= w / l; cz *= w / l;
  var C = CELL[cell];
  var ink = ((Math.round(al) << 24) | (clamp(b, 0, 255) << 16) | (clamp(g, 0, 255) << 8) | clamp(r, 0, 255)) >>> 0;
  var f = mb.f;
  var o = i * 5;
  for (var k = 0; k < 6; k++, o += 5) {
    var e = k === 0 || k === 3 || k === 5 ? 0 : 1;
    var s = k === 0 || k === 1 || k === 3 ? -1 : 1;
    f[o] = (e ? bx : ax) + cx * s;
    f[o + 1] = (e ? by : ay) + cy * s;
    f[o + 2] = (e ? bz : az) + cz * s;
    ink32[o + 3] = ((kind << 16) | ((s < 0 ? C[3] : C[1]) << 8) | (e ? C[2] : C[0])) >>> 0;
    ink32[o + 4] = ink;
  }
}

function partDraw(cam) {
  for (var i = 0; i < PN; i++) {
    if (ps.t[i] >= ps.life[i]) { continue; }
    var x = ps.x[i] - cam.x;
    var y = ps.y[i] - cam.y;
    var z = ps.z[i] - cam.z;
    if (x * cam.fwd[0] + y * cam.fwd[1] + z * cam.fwd[2] < 1.5) { continue; }
    var k = 1 - ps.t[i] / ps.life[i];
    var s = ps.size[i];
    if (ps.kind[i] === DUST) {
      face(x, y, z, s, s, PUFF, 0, ps.r[i], ps.g[i], ps.b[i], ps.a[i] * k * Math.min(1, ps.t[i] * 8), 0);
    } else if (ps.kind[i] === SPARK) {
      var q = 0.045;
      streak(x - ps.vx[i] * q, y - ps.vy[i] * q, z - ps.vz[i] * q, x, y, z, s, GLOW, 255, ps.r[i], ps.g[i] * (0.4 + 0.6 * k), ps.b[i] * k, ps.a[i] * Math.min(1, k * 2));
    } else if (ps.kind[i] === GLINT) {
      face(x, y, z, s, s, GLOW, 255, ps.r[i] * k, ps.g[i] * k, ps.b[i] * k, ps.a[i], 0);
    } else {
      // Paper turning over: now edge on, now flat.
      face(x, y, z, s * (0.25 + 0.75 * Math.abs(Math.sin(ps.t[i] * 9 + i))), s, GLOW, 0, ps.r[i], ps.g[i], ps.b[i], ps.a[i] * Math.min(1, k * 3), 0);
    }
  }
}
