'use strict';

/**
 * Everything made of metal, wood and cloth (3.40): the buggies, the truck that hunts them, and what stands over the
 * road. One small kit of shapes (../canyon/plane.js), one painted sheet (TEXD_KIT), one shader, a draw apiece.
 *
 * A thing's own metres: x to its right, y up from the ground under it, z forward. Its right hand in the world is F x U,
 * which mirrors the mesh against the usual, so nothing here may rely on winding.
 *
 * Moving parts carry a group: 1-4 the wheels (front left, front right, rear left, rear right), 5-8 the arms and springs
 * that go up and down with them (aMat.y: how much), 9 the whip, 10 the driver, 11 cloth that flutters.
 */
var Kit = (function () {
  var STRIDE = 28;
  var RECT = { side: [0, 0, 256, 128], deck: [0, 128, 256, 256], rim: [256, 0, 384, 128], mesh: [384, 0, 512, 64], lamp: [384, 64, 448, 128], bare: [456, 72, 504, 120],
    wood: [256, 128, 512, 256], tail: [0, 256, 256, 320], steel: [256, 256, 512, 320], cloth: [0, 320, 128, 384], grille: [128, 320, 256, 384], stripe: [256, 320, 512, 384],
    SHORTCUT: [512, 0, 1024, 96], WIDE: [512, 96, 1024, 192], SLOT: [512, 192, 1024, 288], CHECK: [512, 288, 896, 384], EXIT: [512, 384, 768, 480],
    n1: [896, 288, 960, 384], n2: [960, 288, 1024, 384], n3: [768, 384, 832, 480], n4: [832, 384, 896, 480], arrow: [896, 384, 1024, 480], chk: [0, 384, 256, 512], seven: [256, 384, 384, 512], five: [384, 384, 512, 512] };
  var WHITE = [255, 255, 255];
  var prog = null;
  var tex = null;

  var VS = '#define HP highp\n'
    + 'attribute vec3 aPos;\nattribute vec4 aNor;\nattribute vec2 aUV;\nattribute vec4 aCol;\nattribute vec4 aMat;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uBX;\nuniform vec3 uBY;\nuniform vec3 uBZ;\nuniform vec3 uAt;\nuniform vec4 uH[5];\nuniform vec4 uT[5];\nuniform vec4 uWave;\n' + 'FOG'
    + 'varying vec3 vN;\nvarying vec3 vP;\nvarying vec4 vC;\nvarying vec2 vUV;\nvarying vec4 vF;\nvarying vec2 vM;\n'
    + 'void main() {\n'
    + '  int g = int(aNor.w * 127.0 + 0.5);\n  vec3 p = aPos;\n  vec3 n = aNor.xyz;\n'
    + '  if (g > 0) {\n'
    + '    if (g < 5) {\n      vec4 h = uH[g];\n      vec4 t = uT[g];\n      vec3 q = p - h.xyz;\n      float c = cos(h.w);\n      float s = sin(h.w);\n'
    + '      q.yz = vec2(q.y * c - q.z * s, q.y * s + q.z * c);\n      n.yz = vec2(n.y * c - n.z * s, n.y * s + n.z * c);\n'
    + '      q.xz = vec2(q.x * t.z + q.z * t.w, q.z * t.z - q.x * t.w);\n      n.xz = vec2(n.x * t.z + n.z * t.w, n.z * t.z - n.x * t.w);\n'
    + '      p = h.xyz + q;\n      p.y += t.x;\n    }\n'
    + '    else if (g < 9) {\n      p.y += uT[g - 4].x * aMat.y;\n    }\n'
    + '    else if (g == 9) {\n      float k = aMat.y * aMat.y;\n      p.x += uWave.z * k;\n      p.z += uWave.w * k;\n    }\n'
    + '    else if (g == 10) {\n      p.x += uWave.y * aMat.y;\n      p.z += uWave.w * 0.10 * aMat.y;\n    }\n'
    + '    else {\n      float k = aMat.y;\n      float a = uWave.x * 11.0 - k * 6.0 + aMat.z * 5.0;\n      p.x += sin(a) * 0.13 * k;\n      p.y += cos(a * 0.83 + 1.0) * 0.07 * k;\n      p.z += sin(a * 0.7) * 0.10 * k;\n      n.x += cos(a) * 0.6;\n      if (aMat.z > 0.9) {\n        p.x += uWave.z;\n        p.z += uWave.w;\n      }\n    }\n  }\n'
    + '  n = normalize(n);\n  vec3 w = uBX * p.x + uBY * p.y + uBZ * p.z;\n  vN = uBX * n.x + uBY * n.y + uBZ * n.z;\n  vP = w + uAt;\n'
    + '  gl_Position = uVP * vec4(vP, 1.0);\n  vC = aCol;\n  vUV = aUV;\n  vM = aMat.xw;\n'
    + '  vF = vec4(fogCol(vP / max(length(vP), 0.01)), fogAmt(vP));\n}\n';
  var FS = '#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n'
    + 'uniform sampler2D uTex;\nuniform vec3 fSun;\nuniform vec3 fSunCol;\nuniform vec3 fSky;\nuniform vec3 fGnd;\nuniform vec3 fBounce;\nuniform vec3 fPaint;\nuniform vec3 fHor;\nuniform vec4 fK;\nuniform vec4 fBk;\nuniform vec3 fBkC;\n'
    + 'varying vec3 vN;\nvarying vec3 vP;\nvarying vec4 vC;\nvarying vec2 vUV;\nvarying vec4 vF;\nvarying vec2 vM;\n'
    + 'void main() {\n'
    + '  vec4 t = texture2D(uTex, vUV, -0.7);\n  float q = clamp((1.0 - t.a) * 2.0, 0.0, 1.0);\n  vec3 c = t.rgb * mix(vC.rgb, fPaint, q);\n  c *= c;\n'
    + '  vec3 n = normalize(vN);\n  vec3 v = normalize(vP);\n'
    + '  float l = dot(n, fSun);\n  float lit = clamp(l * 0.96 + 0.04, 0.0, 1.0) * fK.x;\n'
    + '  vec3 a = mix(fGnd, fSky, n.y * 0.5 + 0.5) + fBounce * (0.35 + 0.65 * max(-dot(n.xz, normalize(fSun.xz)), 0.0));\n'
    + '  vec3 r = reflect(v, n);\n  float s = max(dot(r, fSun), 0.0);\n  float f = 1.0 - max(-dot(n, v), 0.0);\n  f *= f;\n  f *= f;\n'
    + '  float s8 = s * s;\n  s8 *= s8;\n  s8 *= s8;\n  float gl = vM.x;\n'
    + '  vec3 o = c * (a * (1.05 * vC.a) + fSunCol * lit * 1.15 * (0.4 + 0.6 * vC.a));\n'
    + '  o += fSunCol * (s8 * 0.10 + s8 * s8 * s8 * gl * 0.9) * fK.x * (0.2 + gl);\n'
    + '  o += mix(fGnd, fHor, smoothstep(-0.25, 0.35, r.y)) * (0.030 + 0.36 * f) * (0.15 + gl) * vC.a;\n'
    // A lamp somewhere near: behind it, the hunter's.
    + '  vec3 k = fBk.xyz - vP;\n  float kd = length(k);\n  k /= kd;\n  float ks = max(dot(r, k), 0.0);\n  ks *= ks;\n  ks *= ks;\n'
    + '  o += fBkC * (c * (0.15 + 0.85 * max(dot(n, k), 0.0)) + ks * ks * 0.35 * gl) / (1.0 + kd * kd * fBk.w);\n'
    + '  o += (c * 0.8 + vC.rgb * vC.rgb * t.rgb * 0.2) * vM.y * fK.y;\n'
    + '  o = sqrt(max(o, 0.0));\n  o = o * (1.0 - 0.10 * o * o);\n'
    + '  gl_FragColor = vec4(mix(o, vF.rgb, vF.a * fK.w), 1.0);\n}\n';

  /* ---------------- the kit ---------------- */

  var B = null;
  function put(p, n, uv, col, ao, g, gloss, k, m, glow) {
    B.f.push({ p: p, n: n, uv: uv, c: col, ao: ao, g: g, m: [gloss, k || 0, m || 0, glow || 0] });
    return B.f.length - 1;
  }
  function sub(a, b) { return [a[0] - b[0], a[1] - b[1], a[2] - b[2]]; }
  function cross(a, b) { return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]; }
  function dot(a, b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
  function unit(a) { var l = Math.sqrt(dot(a, a)) || 1; return [a[0] / l, a[1] / l, a[2] / l]; }
  function uvIn(A, u, v) { return [(A[0] + 1.5 + u * (A[2] - A[0] - 3)) / 1024, (A[1] + 1.5 + v * (A[3] - A[1] - 3)) / 512]; }

  /** A sheet P(u, v), smooth, its normals turned away from mid(u, v) so that every part is lit from outside. */
  function sheet(us, vs, P, mid, o) {
    var base = B.f.length;
    var e = 0.004;
    var A = RECT[o.paint || 'bare'];
    for (var i = 0; i < us.length; i++) {
      for (var j = 0; j < vs.length; j++) {
        var u = us[i], v = vs[j];
        var p = P(u, v);
        var du = sub(P(Math.min(us[us.length - 1], u + e), v), P(Math.max(us[0], u - e), v));
        var dv = sub(P(u, Math.min(vs[vs.length - 1], v + e)), P(u, Math.max(vs[0], v - e)));
        var n = unit(cross(du, dv));
        var m = sub(p, mid(u, v));
        if (dot(n, n) < 0.5) { n = unit(m); }
        if (dot(n, m) < 0) { n = [-n[0], -n[1], -n[2]]; }
        var t = o.uv ? o.uv(u, v) : [0.5, 0.5];
        put(p, n, uvIn(A, t[0], t[1]), typeof o.col === 'function' ? o.col(u, v) : o.col || WHITE,
          typeof o.ao === 'function' ? o.ao(u, v) : o.ao === undefined ? 1 : o.ao, o.g || 0, o.gloss === undefined ? 0.4 : o.gloss, typeof o.k === 'function' ? o.k(u, v) : o.k || 0, o.m || 0, o.glow || 0);
      }
    }
    var w = vs.length;
    for (i = 0; i < us.length - 1; i++) {
      for (j = 0; j < w - 1; j++) { var a = base + i * w + j; B.idx.push(a, a + w, a + 1, a + 1, a + w, a + w + 1); }
    }
  }
  function steps(a, b, n) {
    n = Math.max(2, Math.round(n * B.q));
    var r = [];
    for (var i = 0; i <= n; i++) { r.push(a + (b - a) * i / n); }
    return r;
  }
  function upTo(n) { var r = []; for (var i = 0; i < n; i++) { r.push(i); } return r; }

  /** Something turned on a line from c along z (axis 2), x (axis 0) or y (axis 1): prof is [along, radius] pairs. */
  function lathe(c, axis, prof, seg, o) {
    function at(u, v) {
      var i = Math.min(prof.length - 2, Math.floor(u));
      var f = u - i;
      var l = lerp(prof[i][0], prof[i + 1][0], f);
      var r = lerp(prof[i][1], prof[i + 1][1], f);
      var a = v * Math.PI * 2;
      var s = Math.sin(a) * r, k = Math.cos(a) * r;
      return axis === 2 ? [c[0] + s, c[1] + k, c[2] + l] : axis === 0 ? [c[0] + l, c[1] + k, c[2] + s] : [c[0] + s, c[1] + l, c[2] + k];
    }
    var lo = prof[0][0], hi = prof[prof.length - 1][0];
    sheet(upTo(prof.length), steps(0, 1, seg), at, function (u) {
      var l = lerp(lo, hi, 0.5 + 0.35 * (u / (prof.length - 1) - 0.5));
      return axis === 2 ? [c[0], c[1], c[2] + l] : axis === 0 ? [c[0] + l, c[1], c[2]] : [c[0], c[1] + l, c[2]];
    }, o);
  }
  function ball(c, r, o) {
    sheet(steps(0.001, 0.999, o.n || 7), steps(0, 1, (o.n || 7) * 1.5), function (u, v) {
      var a = v * Math.PI * 2;
      var s = Math.sin(u * Math.PI);
      return [c[0] + r[0] * s * Math.sin(a), c[1] + r[1] * Math.cos(u * Math.PI), c[2] + r[2] * s * Math.cos(a)];
    }, function () { return c; }, o);
  }
  /** A round stick from a to b, r0 thick at a and r1 at b. */
  function stick(a, b, r0, r1, o) {
    var d = unit(sub(b, a));
    var f = unit(cross(d, Math.abs(d[1]) > 0.9 ? [0, 0, 1] : [0, 1, 0]));
    var s = cross(d, f);
    sheet([0, 1], steps(0, 1, o.n || 6), function (u, v) {
      var t = v * Math.PI * 2;
      var r = lerp(r0, r1, u);
      var c = Math.cos(t) * r, q = Math.sin(t) * r;
      return [lerp(a[0], b[0], u) + f[0] * c + s[0] * q, lerp(a[1], b[1], u) + f[1] * c + s[1] * q, lerp(a[2], b[2], u) + f[2] * c + s[2] * q];
    }, function (u) { return [lerp(a[0], b[0], u), lerp(a[1], b[1], u), lerp(a[2], b[2], u)]; }, o);
  }
  function path(ps, r, o) { for (var i = 1; i < ps.length; i++) { stick(ps[i - 1], ps[i], r, r, o); } }
  /** Six flat faces. faces: which, as a string of x X y Y z Z, else all. */
  function box(c, r, o, faces) {
    for (var a = 0; a < 3; a++) {
      for (var s = -1; s <= 1; s += 2) {
        if (faces && faces.indexOf(s < 0 ? 'xyz'[a] : 'XYZ'[a]) < 0) { continue; }
        (function (a, s) {
          var b = a === 0 ? 2 : 0;               // along the face
          var d = a === 1 ? 2 : 1;               // and up it
          sheet([-1, 1], [-1, 1], function (u, v) { var p = [0, 0, 0]; p[a] = c[a] + s * r[a]; p[b] = c[b] + u * r[b]; p[d] = c[d] + v * r[d]; return p; },
            function (u, v) { var p = [c[0], c[1], c[2]]; p[b] += u * r[b]; p[d] += v * r[d]; return p; },
            Object.assign({ uv: function (u, v) { return r[d] > r[b] ? [0.5 + v * 0.5, 0.5 + u * 0.12 + (o.at || 0)] : [0.5 + u * 0.5, 0.5 - v * 0.12 + (o.at || 0)]; } }, o));
        })(a, s);
      }
    }
  }
  /** A painted board facing whoever comes up the road: its picture whole, the right way round. */
  function board(name, x, y, z, hw, hh, o) {
    o = o || {};
    var f = o.flip;
    sheet([0, 1], [0, 1], function (u, v) { return [x + (u * 2 - 1) * hw, y + (1 - v * 2) * hh, z + (o.tilt || 0) * (1 - v * 2) * hh]; }, function (u, v) { return [x + (u * 2 - 1) * hw, y + (1 - v * 2) * hh, z + 1]; },
      Object.assign({ paint: name, gloss: 0.12, glow: 0.42, uv: function (u, v) { return [f ? 1 - u : u, v]; } }, o));
    if (!o.bare) { box([x, y, z + 0.10], [hw + 0.06, hh + 0.06, 0.08], { paint: 'wood', col: [150, 130, 112], gloss: 0.05 }, 'xXyYZ'); }
  }
  /** One flat fan, its normal turned away from `mid`. */
  function flat(ps, mid, o) {
    var n = unit(cross(sub(ps[1], ps[0]), sub(ps[2], ps[0])));
    if (dot(n, sub(ps[0], mid)) < 0) { n = [-n[0], -n[1], -n[2]]; }
    var A = RECT[o.paint || 'bare'];
    var first = B.f.length;
    for (var i = 0; i < ps.length; i++) { put(ps[i], n, o.uvs ? uvIn(A, o.uvs[i][0], o.uvs[i][1]) : uvIn(A, 0.5, 0.5), o.col || WHITE, 1, o.g || 0, o.gloss === undefined ? 0.3 : o.gloss, o.k ? o.k[i] : 0, o.m || 0, o.glow || 0); }
    for (i = 1; i < ps.length - 1; i++) { B.idx.push(first, first + i, first + i + 1); }
  }

  function make(q, fn, hubs) {
    B = { q: q, f: [], idx: [] };
    fn({ q: q, sheet: sheet, steps: steps, upTo: upTo, lathe: lathe, ball: ball, stick: stick, path: path, box: box, board: board, facet: flat });
    var N = B.f.length;
    var buf = new ArrayBuffer(N * STRIDE);
    var F = new Float32Array(buf), I8 = new Int8Array(buf), U8 = new Uint8Array(buf), U16 = new Uint16Array(buf);
    for (var i = 0; i < N; i++) {
      var V = B.f[i];
      var o = i * STRIDE;
      F[o / 4] = V.p[0]; F[o / 4 + 1] = V.p[1]; F[o / 4 + 2] = V.p[2];
      I8[o + 12] = V.n[0] * 127; I8[o + 13] = V.n[1] * 127; I8[o + 14] = V.n[2] * 127; I8[o + 15] = V.g;
      U16[o / 2 + 8] = clamp(V.uv[0], 0, 1) * 65535; U16[o / 2 + 9] = clamp(V.uv[1], 0, 1) * 65535;
      U8[o + 20] = V.c[0]; U8[o + 21] = V.c[1]; U8[o + 22] = V.c[2]; U8[o + 23] = clamp(V.ao, 0, 1) * 255;
      for (var m = 0; m < 4; m++) { U8[o + 24 + m] = clamp(V.m[m], 0, 1) * 255; }
    }
    return { vbo: buffer(gl.ARRAY_BUFFER, new Uint8Array(buf)), ibo: buffer(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(B.idx)), count: B.idx.length, verts: N, hubs: hubs || null };
  }

  function init() {
    prog = R3.program(VS.replace('FOG', R3.FOG_GLSL), FS, ['aPos', 'aNor', 'aUV', 'aCol', 'aMat'],
      ['uVP', 'uBX', 'uBY', 'uBZ', 'uAt', 'uH[0]', 'uT[0]', 'uWave', 'uTex', 'fSun', 'fSunCol', 'fSky', 'fGnd', 'fBounce', 'fPaint', 'fHor', 'fK', 'fBk', 'fBkC'].concat(R3.FOG_U));
    tex = flatTex([200, 200, 200, 255]);
    picture(TEXD_KIT, function (im) { tex = uploadPlain(im, gl.RGBA, 0, gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_LINEAR); });
  }

  /** A pose: where it is, which way it points, what its wheels do. One object a thing, kept. */
  function pose() {
    return { at: [0, 0, 0], F: [0, 0, 1], U: [0, 1, 0], R: [-1, 0, 0], spin: 0, steer: 0, travel: [0, 0, 0, 0], wave: 0, lean: 0, whipX: 0, whipZ: 0, sun: 1, lamp: 0, haze: 1, paint: [1, 1, 1], back: [0, 0, 0, 1], backC: [0, 0, 0] };
  }
  /** Heading (radians left of +z), nose up, right side down, into F, U and R. */
  function aim(P, yaw, pitch, roll) {
    var cy = Math.cos(yaw), sy = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch), cr = Math.cos(roll), sr = Math.sin(roll);
    P.F[0] = sy * cp; P.F[1] = sp; P.F[2] = cy * cp;
    var rx = -cy, rz = sy;
    var ux = -sy * sp, uy = cp, uz = -cy * sp;
    P.R[0] = rx * cr - ux * sr; P.R[1] = -uy * sr; P.R[2] = rz * cr - uz * sr;
    P.U[0] = ux * cr + rx * sr; P.U[1] = uy * cr; P.U[2] = uz * cr + rz * sr;
  }

  var hub = new Float32Array(20);
  var trav = new Float32Array(20);
  /** P.at is from the camera here. */
  function draw(vp, P, M) {
    var pr = R3.use(prog);
    var u = pr.u;
    gl.disable(gl.CULL_FACE);
    gl.disable(gl.BLEND);
    gl.enable(gl.DEPTH_TEST);
    gl.depthMask(true);
    gl.uniformMatrix4fv(u.uVP, false, vp);
    setFog(pr);
    gl.uniform3fv(u.uBX, P.R);
    gl.uniform3fv(u.uBY, P.U);
    gl.uniform3fv(u.uBZ, P.F);
    gl.uniform3fv(u.uAt, P.at);
    if (M.hubs) {
      for (var g = 1; g < 5; g++) {
        var o = g * 4;
        for (var c = 0; c < 3; c++) { hub[o + c] = M.hubs[g - 1][c]; }
        hub[o + 3] = P.spin;
        trav[o] = P.travel[g - 1];
        trav[o + 2] = g < 3 ? Math.cos(P.steer) : 1;
        trav[o + 3] = g < 3 ? Math.sin(P.steer) : 0;
      }
      gl.uniform4fv(u['uH[0]'], hub);
      gl.uniform4fv(u['uT[0]'], trav);
    }
    gl.uniform4f(u.uWave, P.wave % 628.3185, P.lean, P.whipX, P.whipZ);
    gl.uniform3fv(u.fSun, light.key);
    gl.uniform3fv(u.fSunCol, light.sunCol);
    gl.uniform3fv(u.fSky, light.sky);
    gl.uniform3fv(u.fGnd, light.gnd);
    gl.uniform3fv(u.fBounce, light.bounce);
    gl.uniform3fv(u.fHor, light.fogB);
    gl.uniform3fv(u.fPaint, P.paint);
    gl.uniform4f(u.fK, P.sun, 0.25 + 1.6 * P.lamp, 0, P.haze);
    gl.uniform4fv(u.fBk, P.back);
    gl.uniform3fv(u.fBkC, P.backC);
    gl.uniform1i(u.uTex, 0);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.bindBuffer(gl.ARRAY_BUFFER, M.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, M.ibo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, STRIDE, 0);
    gl.vertexAttribPointer(1, 4, gl.BYTE, true, STRIDE, 12);
    gl.vertexAttribPointer(2, 2, gl.UNSIGNED_SHORT, true, STRIDE, 16);
    gl.vertexAttribPointer(3, 4, gl.UNSIGNED_BYTE, true, STRIDE, 20);
    gl.vertexAttribPointer(4, 4, gl.UNSIGNED_BYTE, true, STRIDE, 24);
    gl.drawElements(gl.TRIANGLES, M.count, gl.UNSIGNED_SHORT, 0);
    frameStats.draws++;
    frameStats.tris += M.count / 3;
  }

  return { make: make, init: init, pose: pose, aim: aim, draw: draw };
})();
