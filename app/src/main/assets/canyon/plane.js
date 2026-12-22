'use strict';

/**
 * The aeroplane (3.39): a small open-cockpit biplane with a fat round engine, made here once and posed
 * on the GPU. The rower's is teal and cream; the rival's is the same mesh in the red the panels use.
 *
 * Its own metres: x to its right, y up, z forward, 9.2 m across. Its right hand in the world is F x U,
 * which mirrors the mesh against the usual, so nothing here may rely on winding.
 *
 * Moving parts carry a group number: 1, 2 ailerons, 3 elevators, 4 rudder, 5 scarf and pennants, 6 wings that beat.
 */
var Plane = (function () {
  var STRIDE = 28;
  var PAINT = { upper: [0, 0, 512, 112], lower: [0, 112, 512, 200], under: [0, 200, 512, 256], body: [0, 256, 384, 384],
    tail: [384, 256, 512, 320], fin: [384, 320, 512, 448], bare: [20, 410, 100, 490], engine: [256, 384, 384, 512] };
  var CREAM = [236, 228, 206];
  var STEEL = [150, 152, 156];
  var DARK = [40, 42, 46];
  var RUBBER = [34, 33, 34];
  var LEATHER = [108, 62, 36];
  var WOOD = [150, 98, 52];
  var SKIN = [214, 158, 122];

  var prog = null;
  var tex = null;
  var texStar = null;
  var near = null;
  var far = null;
  var prop = null;
  var hinge = new Float32Array(7 * 4);
  var turn = new Float32Array(7);

  var VS = '#define HP highp\n'
    + 'attribute vec3 aPos;\nattribute vec4 aNor;\nattribute vec2 aUV;\nattribute vec4 aCol;\nattribute vec4 aMat;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uBX;\nuniform vec3 uBY;\nuniform vec3 uBZ;\nuniform vec3 uAt;\nuniform vec4 uH[7];\nuniform vec4 uWave;\n' + 'FOG'
    + 'varying vec3 vN;\nvarying vec3 vP;\nvarying vec4 vC;\nvarying vec2 vUV;\nvarying vec4 vF;\nvarying vec2 vM;\n'
    + 'void main() {\n'
    + '  int g = int(aNor.w * 127.0 + 0.5);\n  vec3 p = aPos;\n  vec3 n = aNor.xyz;\n'
    + '  if (g > 0) {\n    vec4 h = uH[g];\n    float c = cos(h.w);\n    float s = sin(h.w);\n    vec3 q = p - h.xyz;\n'
    + '    if (g < 4) {\n      p.yz = h.yz + vec2(q.y * c - q.z * s, q.y * s + q.z * c);\n      n.yz = vec2(n.y * c - n.z * s, n.y * s + n.z * c);\n    }\n'
    + '    else if (g == 4) {\n      p.xz = h.xz + vec2(q.x * c - q.z * s, q.x * s + q.z * c);\n      n.xz = vec2(n.x * c - n.z * s, n.x * s + n.z * c);\n    }\n'
    // The scarf streams, whips and never lies still: more of it the further from the neck (aMat.y).
    + '    else if (g == 5) {\n      float k = aMat.y;\n      float a = uWave.x * 11.0 - k * 7.5 + aMat.z * 2.4;\n      p.x += sin(a) * 0.17 * k + uWave.z * k * k;\n      p.y += cos(a * 0.83 + 1.0) * 0.13 * k + sin(a * 1.9) * 0.05 * k - uWave.y * k * k;\n      n.x += cos(a) * 0.9;\n      n.z += sin(a) * 0.6;\n    }\n    else if (g == 6) {\n      float a = uWave.x * 8.5 + aMat.z * 6.2832;\n      p.y += (sin(a - aMat.y * 0.9) * 0.62 + 0.12) * aMat.y;\n      p.x *= 1.0 - 0.10 * aMat.y * abs(sin(a));\n    }\n  }\n'
    + '  n = normalize(n);\n  vec3 w = uBX * p.x + uBY * p.y + uBZ * p.z;\n  vN = uBX * n.x + uBY * n.y + uBZ * n.z;\n  vP = w + uAt;\n'
    + '  gl_Position = uVP * vec4(vP, 1.0);\n  vC = vec4(aCol.rgb, aCol.a);\n  vUV = aUV;\n  vM = aMat.xw;\n'
    + '  vF = vec4(fogCol(vP / max(length(vP), 0.01)), fogAmt(vP));\n}\n';
  var FS = '#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n'
    + 'uniform sampler2D uTex;\nuniform vec3 fSun;\nuniform vec3 fSunCol;\nuniform vec3 fSky;\nuniform vec3 fGnd;\nuniform vec3 fBounce;\nuniform vec3 fPaint;\nuniform vec3 fHor;\nuniform vec4 fK;\n'
    + 'varying vec3 vN;\nvarying vec3 vP;\nvarying vec4 vC;\nvarying vec2 vUV;\nvarying vec4 vF;\nvarying vec2 vM;\n'
    + 'void main() {\n'
    + '  vec3 t = texture2D(uTex, vUV).rgb;\n  vec3 c = mix(mix(vC.rgb, fPaint, t.g), vec3(0.045, 0.075, 0.10), t.b);\n  c *= c * t.r * 1.12;\n'
    + '  vec3 n = normalize(vN);\n  vec3 v = normalize(vP);\n'
    + '  float l = dot(n, fSun);\n  float lit = clamp(l * 0.96 + 0.04, 0.0, 1.0) * fK.x;\n'
    + '  vec3 a = mix(fGnd, fSky, n.y * 0.5 + 0.5) + fBounce * (0.35 + 0.65 * max(-dot(n.xz, normalize(fSun.xz)), 0.0));\n'
    // Doped cloth and enamel: a broad sheen, a tight glint, and the sky along every edge.
    + '  vec3 r = reflect(v, n);\n  float s = max(dot(r, fSun), 0.0);\n  float f = 1.0 - max(-dot(n, v), 0.0);\n  f *= f;\n  f *= f;\n'
    + '  float s8 = s * s;\n  s8 *= s8;\n  s8 *= s8;\n  float gl = vM.x;\n'
    + '  vec3 o = c * (a * (0.95 * vC.a) + fSunCol * lit * 1.15);\n'
    + '  o += fSunCol * (s8 * 0.10 + s8 * s8 * s8 * gl * 0.9) * fK.x * (0.3 + gl);\n'
    + '  o += mix(fGnd, fHor, smoothstep(-0.25, 0.35, r.y)) * (0.035 + 0.40 * f) * (0.25 + gl) * vC.a;\n'
    + '  o += vC.rgb * vM.y * fK.y;\n'
    + '  o = mix(o, vec3(1.0, 0.42, 0.10), fK.z * 0.16);\n'
    // Squared in, so rooted out: soft shoulders where the sun is strong.
    + '  o = sqrt(max(o, 0.0));\n  o = o * (1.0 - 0.10 * o * o);\n'
    + '  gl_FragColor = vec4(mix(o, vF.rgb, vF.a * fK.w), 1.0);\n}\n';
  var PVS = 'attribute vec3 aPos;\nuniform mat4 uVP;\nuniform vec3 uBX;\nuniform vec3 uBY;\nuniform vec3 uBZ;\nuniform vec3 uAt;\nvarying vec2 vD;\n'
    + 'void main() {\n  vD = aPos.xy;\n  vec2 p = aPos.xy * 1.36;\n  gl_Position = uVP * vec4(uBX * p.x + uBY * p.y + uBZ * aPos.z + uAt, 1.0);\n}\n';
  // The propeller: a disc of blur with two ghost blades that never quite agree with the last frame.
  var PFS = 'precision mediump float;\nuniform vec4 fP;\nuniform vec3 fL;\nvarying vec2 vD;\nvoid main() {\n  float r = length(vD);\n  if (r > 1.0) { discard; }\n'
    + '  vec2 d = vD / max(r, 0.02);\n  float b = d.x * fP.x + d.y * fP.y;\n  b *= b;\n  b *= b;\n  b *= b;\n  b *= b;\n'
    + '  float a = (0.15 + 0.10 * r + b * fP.z) * smoothstep(1.0, 0.95, r) * smoothstep(0.10, 0.24, r);\n  float tip = smoothstep(0.86, 0.90, r) * smoothstep(0.985, 0.95, r);\n'
    + '  vec3 c = mix(vec3(0.20, 0.13, 0.08), vec3(0.80, 0.62, 0.26), tip) * fL;\n  a *= 1.0 + tip * 0.15;\n  gl_FragColor = vec4(c * a, a);\n}\n';

  /* ---------------- building ---------------- */

  var B = null;
  function begin(q) { B = { q: q, f: [], n: [], idx: [] }; }

  function put(p, n, uv, col, ao, g, gloss, k, m, glow) {
    B.f.push({ p: p, n: n, uv: uv, c: col, ao: ao, g: g, m: [gloss, k || 0, m || 0, glow || 0] });
    return B.f.length - 1;
  }

  function sub(a, b) { return [a[0] - b[0], a[1] - b[1], a[2] - b[2]]; }
  function cross(a, b) { return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]; }
  function dot(a, b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
  function unit(a) { var l = Math.sqrt(dot(a, a)) || 1; return [a[0] / l, a[1] / l, a[2] / l]; }

  /** A sheet P(u, v), smooth, its normals turned away from mid(u, v) so that every part is lit from outside. */
  function sheet(us, vs, P, mid, o) {
    var base = B.f.length;
    var e = 0.004;
    var A = PAINT[o.paint || 'bare'];
    for (var i = 0; i < us.length; i++) {
      for (var j = 0; j < vs.length; j++) {
        var u = us[i];
        var v = vs[j];
        var p = P(u, v);
        var du = sub(P(Math.min(us[us.length - 1], u + e), v), P(Math.max(us[0], u - e), v));
        var dv = sub(P(u, Math.min(vs[vs.length - 1], v + e)), P(u, Math.max(vs[0], v - e)));
        var n = unit(cross(du, dv));
        var m = sub(p, mid(u, v));
        if (dot(n, n) < 0.5) { n = unit(m); }
        if (dot(n, m) < 0) { n = [-n[0], -n[1], -n[2]]; }
        var t = o.uv ? o.uv(u, v) : [0.5, 0.5];
        put(p, n, [(A[0] + 1 + t[0] * (A[2] - A[0] - 2)) / 512, (A[1] + 1 + t[1] * (A[3] - A[1] - 2)) / 512], typeof o.col === 'function' ? o.col(u, v) : o.col || CREAM,
          o.ao ? o.ao(u, v) : 1, o.g ? (typeof o.g === 'function' ? o.g(u, v) : o.g) : 0, o.gloss === undefined ? 0.5 : o.gloss, o.k ? o.k(u, v) : 0, o.m || 0, o.glow || 0);
      }
    }
    var w = vs.length;
    for (i = 0; i < us.length - 1; i++) {
      for (j = 0; j < w - 1; j++) {
        var a = base + i * w + j;
        B.idx.push(a, a + w, a + 1, a + 1, a + w, a + w + 1);
      }
    }
  }
  function steps(a, b, n) {
    n = Math.max(2, Math.round(n * B.q));
    var r = [];
    for (var i = 0; i <= n; i++) { r.push(a + (b - a) * i / n); }
    return r;
  }

  /** Something turned on a line from p along z (axis 2) or x (axis 0): prof is [along, radius] pairs. */
  function lathe(c, axis, prof, seg, o) {
    var us = [];
    for (var i = 0; i < prof.length; i++) { us.push(i); }
    function at(u, v) {
      var i = Math.min(prof.length - 2, Math.floor(u));
      var f = u - i;
      var l = lerp(prof[i][0], prof[i + 1][0], f);
      var r = lerp(prof[i][1], prof[i + 1][1], f);
      var a = v * Math.PI * 2;
      return axis === 2 ? [c[0] + Math.sin(a) * r, c[1] + Math.cos(a) * r, c[2] + l] : [c[0] + l, c[1] + Math.cos(a) * r, c[2] + Math.sin(a) * r];
    }
    var lo = prof[0][0];
    var hi = prof[prof.length - 1][0];
    sheet(us, steps(0, 1, seg), at, function (u) {
      var l = lerp(lo, hi, 0.5 + 0.35 * (u / (prof.length - 1) - 0.5));
      return axis === 2 ? [c[0], c[1], c[2] + l] : [c[0] + l, c[1], c[2]];
    }, o);
  }

  function ball(c, r, o) {
    sheet(steps(0.001, 0.999, o.n || 7), steps(0, 1, (o.n || 7) * 1.5), function (u, v) {
      var a = v * Math.PI * 2;
      var s = Math.sin(u * Math.PI);
      return [c[0] + r[0] * s * Math.sin(a), c[1] + r[1] * Math.cos(u * Math.PI), c[2] + r[2] * s * Math.cos(a)];
    }, function () { return c; }, o);
  }

  /** A streamlined stick from a to b: `ch` along the wind, `th` across it. */
  function stick(a, b, ch, th, o) {
    var d = unit(sub(b, a));
    var f = unit(sub([0, 0, 1], [d[0] * d[2], d[1] * d[2], d[2] * d[2]]));
    var s = cross(d, f);
    sheet([0, 1], steps(0, 1, 7), function (u, v) {
      var t = v * Math.PI * 2;
      var c = Math.cos(t) * ch / 2;
      var q = Math.sin(t) * th / 2;
      return [lerp(a[0], b[0], u) + f[0] * c + s[0] * q, lerp(a[1], b[1], u) + f[1] * c + s[1] * q, lerp(a[2], b[2], u) + f[2] * c + s[2] * q];
    }, function (u) { return [lerp(a[0], b[0], u), lerp(a[1], b[1], u), lerp(a[2], b[2], u)]; }, o);
  }

  /*
   * A wing right across: half span b, chord c, leading edge at (y, z), dihedral di, rounded tips.
   * v runs round the section: 0 the trailing edge, over the top to the nose at 0.5, back under to 1.
   */
  function wing(w) {
    var cuts = [0.045, 0.29, 0.71, 0.955];
    var us = [0.002, 0.012, 0.03];
    var n = Math.round(14 * B.q);
    for (var i = 0; i <= n; i++) { us.push(0.05 + 0.90 * i / n); }
    us.push(0.97, 0.988, 0.998);
    if (w.flap) { for (i = 0; i < 4; i++) { us.push(cuts[i] - 0.0015, cuts[i] + 0.0015); } }
    us.sort(function (a, b) { return a - b; });
    var vs = B.q > 0.7 ? [0, 0.09, 0.139, 0.142, 0.22, 0.32, 0.41, 0.465, 0.5, 0.535, 0.60, 0.72, 0.858, 0.861, 1] : [0, 0.139, 0.142, 0.30, 0.44, 0.5, 0.56, 0.858, 0.861, 1];
    function chord(u) {
      var t = Math.abs(u * 2 - 1);
      return t < 0.86 ? 1 : Math.sqrt(Math.max(0.01, 1 - Math.pow((t - 0.86) / 0.14, 2)));
    }
    function P(u, v) {
      var s = u * 2 - 1;
      var k = chord(u);
      var x = v < 0.5 ? 1 - v * 2 : v * 2 - 1;          // 1 trailing .. 0 leading
      // Aerofoil: x crowds to the nose on its own.
      var xc = x * x * 0.35 + x * 0.65;
      var th = 0.5 * w.t * (2.97 * Math.sqrt(xc) - 1.26 * xc - 3.52 * xc * xc + 2.84 * xc * xc * xc - 1.01 * xc * xc * xc * xc) * 0.62;
      var camber = 0.045 * w.c * 4 * xc * (1 - xc);
      var y = camber + (v < 0.5 ? th : -th * 0.55);
      return [s * w.b, w.y + Math.abs(s) * w.b * w.di + y * k, w.z - Math.abs(s) * w.b * (w.sw || 0) - (0.5 - 0.5 * k) * w.c * 0.8 - xc * k * w.c];
    }
    var top = { paint: w.top, gloss: 0.55,
      uv: function (u, v) { var x = 1 - v * 2; return [u, x * x * 0.35 + x * 0.65]; },
      ao: function (u, v) { var s = Math.abs(u * 2 - 1) * w.b; return (w.over ? 1 : 0.70 + 0.30 * smoothstep(0, 0.35, v)) * (0.72 + 0.28 * smoothstep(0.25, 0.85, s)); },
      g: !w.flap ? 0 : function (u, v) { return v < 0.1405 && (u > cuts[0] && u < cuts[1]) ? 1 : v < 0.1405 && (u > cuts[2] && u < cuts[3]) ? 2 : 0; } };
    var bot = { paint: 'under', gloss: 0.35,
      uv: function (u, v) { var x = v * 2 - 1; return [u, x]; },
      ao: function (u) { var s = Math.abs(u * 2 - 1) * w.b; return 0.86 * (0.62 + 0.38 * smoothstep(0.25, 1.0, s)); },
      g: !w.flap ? 0 : function (u, v) { return v > 0.8595 && (u > cuts[0] && u < cuts[1]) ? 1 : v > 0.8595 && (u > cuts[2] && u < cuts[3]) ? 2 : 0; } };
    function mid(u) { var q = P(u, 0.36); var r = P(u, 0.64); return [q[0], (q[1] + r[1]) / 2, (q[2] + r[2]) / 2]; }
    var h = (vs.length - 1) / 2;
    var cut = vs.indexOf(0.5);
    sheet(us, vs.slice(0, cut + 1), P, function (u, v) { var m = mid(u); var p = P(u, v); return [p[0], m[1] - 0.2, p[2]]; }, top);
    sheet(us, vs.slice(cut), P, function (u, v) { var m = mid(u); var p = P(u, v); return [p[0], m[1] + 0.2, p[2]]; }, bot);
    return h;
  }

  /** Flat surfaces with round outlines: out(t) gives [front, back] at t 0..1 along; hinged at `cut` of the way back. */
  function blade(n, out, cut, th, place, o, g) {
    [0, 1].forEach(function (part) {
      [1, -1].forEach(function (side) {
        var a = part ? cut : 0;
        var b = part ? 1 : cut;
        sheet(steps(0, 1, n), part ? [a, a + (b - a) * 0.15, a + (b - a) * 0.6, b] : [a, a + (b - a) * 0.08, a + (b - a) * 0.3, b], function (u, v) {
          var e = out(u);
          var thick = th * Math.min(1, Math.sqrt(v * 7)) * Math.min(1, (1 - v) * 1.7 + 0.12) * Math.min(1, (e[0] - e[1]) * 1.5);
          return place(u, lerp(e[0], e[1], v), side * thick / 2);
        }, function (u, v) { var e = out(u); return place(u, lerp(e[0], e[1], v), -side); },
        { paint: o.paint, gloss: 0.5, uv: function (u, v) { return o.uv(u, v); }, ao: o.ao, g: part ? g : 0 });
      });
    });
  }

  function build(q) {
    begin(q);
    var full = q > 0.7;
    // ---- body: [z, half width, up, down, middle, squareness]
    var BODY = [[2.32, 0.60, 0.60, 0.62, 0.00, 2.1], [1.75, 0.60, 0.61, 0.66, 0.01, 2.3], [1.0, 0.565, 0.62, 0.68, 0.02, 2.5], [0.2, 0.53, 0.60, 0.66, 0.04, 2.6], [-0.6, 0.50, 0.59, 0.62, 0.05, 2.6],
      [-1.35, 0.44, 0.62, 0.54, 0.08, 2.4], [-2.2, 0.34, 0.45, 0.42, 0.14, 2.2], [-3.2, 0.215, 0.29, 0.28, 0.22, 2.0], [-4.1, 0.11, 0.18, 0.17, 0.29, 2.0], [-4.75, 0.03, 0.09, 0.08, 0.34, 2.0]];
    function bodyAt(u) {
      var f = u * (BODY.length - 1);
      var i = Math.min(BODY.length - 2, Math.floor(f));
      f -= i;
      var r = [];
      for (var k = 0; k < 6; k++) {
        var a = BODY[Math.max(0, i - 1)][k], b = BODY[i][k], c = BODY[i + 1][k], d = BODY[Math.min(BODY.length - 1, i + 2)][k];
        r.push(b + 0.5 * f * (c - a + f * (2 * a - 5 * b + 4 * c - d + f * (3 * (b - c) + d - a))));
      }
      return r;
    }
    sheet(steps(0, 1, 20), steps(0, 1, 24), function (u, v) {
      var S = bodyAt(u);
      var a = v * Math.PI * 2;
      var s = Math.sin(a);
      var c = Math.cos(a);
      return [Math.sign(s) * Math.pow(Math.abs(s), 2 / S[5]) * S[1], S[4] + Math.sign(c) * Math.pow(Math.abs(c), 2 / S[5]) * (c > 0 ? S[2] : S[3]), S[0]];
    }, function (u) { var S = bodyAt(u); return [0, S[4], S[0]]; },
    { paint: 'body', gloss: 0.6, uv: function (u, v) { var S = bodyAt(u); return [(2.32 - S[0]) / 7.07, v < 0.5 ? v * 2 : 2 - v * 2]; }, ao: function (u, v) { return 0.78 + 0.22 * Math.cos(v * Math.PI * 2) * 0.8 + 0.04; } });
    // ---- engine: cowl ring, cylinders, crankcase, spinner
    lathe([0, 0, 2.30], 2, [[0, 0.63], [0.10, 0.695], [0.45, 0.725], [0.80, 0.70], [0.95, 0.63], [0.985, 0.56]], 26, { paint: 'upper', gloss: 1, uv: function (u, v) { return [0.5 + 0.03 * Math.cos(v * 6.28), 0.55]; } });
    lathe([0, 0, 2.30], 2, [[0.985, 0.56], [0.93, 0.545], [0.55, 0.55]], 26, { col: DARK, gloss: 0.4, ao: function () { return 0.35; } });
    lathe([0, 0, 2.30], 2, [[-0.02, 0.70], [-0.05, 0.60]], 26, { col: DARK, gloss: 0.1, ao: function () { return 0.3; } });
    sheet([0.02, 0.5, 1], steps(0, 1, 18), function (u, v) { return [Math.sin(v * 6.2832) * u * 0.55, Math.cos(v * 6.2832) * u * 0.55, 2.98]; }, function () { return [0, 0, 1]; },
      { paint: 'engine', gloss: 0.5, col: [225, 225, 228], uv: function (u, v) { return [0.5 + Math.sin(v * 6.2832) * u * 0.5, 0.5 - Math.cos(v * 6.2832) * u * 0.5]; } });
    lathe([0, 0, 3.05], 2, [[0, 0.20], [0.16, 0.19], [0.32, 0.13], [0.42, 0.05], [0.44, 0.005]], 14, { paint: 'upper', gloss: 1, uv: function () { return [0.5, 0.5]; } });
    // ---- wings
    wing({ b: 4.6, c: 1.46, y: 1.36, z: 1.55, di: 0.028, sw: 0.03, t: 0.20, top: 'upper', over: true, flap: true });
    wing({ b: 4.15, c: 1.28, y: -0.36, z: 0.78, di: 0.050, sw: 0, t: 0.17, top: 'lower', over: false, flap: false });
    // ---- struts
    [-1, 1].forEach(function (s) {
      var g = { col: CREAM, gloss: 0.6, ao: function () { return 0.9; } };
      stick([s * 3.05, -0.16, 0.50], [s * 3.05, 1.47, 1.18], 0.13, 0.05, g);
      stick([s * 3.05, -0.17, -0.22], [s * 3.05, 1.45, 0.46], 0.12, 0.05, g);
      stick([s * 3.05, -0.10, -0.18], [s * 3.05, 1.42, 1.12], 0.08, 0.035, g);
      stick([s * 0.50, 0.50, 1.35], [s * 0.72, 1.42, 1.16], 0.10, 0.045, g);
      stick([s * 0.48, 0.50, 0.35], [s * 0.72, 1.40, 0.48], 0.10, 0.045, g);
      // ---- wheels
      stick([s * 0.42, -0.55, 1.65], [s * 0.86, -1.42, 1.72], 0.15, 0.06, g);
      stick([s * 0.42, -0.58, 0.75], [s * 0.86, -1.42, 1.62], 0.10, 0.05, g);
      lathe([s * 0.98, -1.46, 1.70], 0, [[-0.10, 0.22], [-0.115, 0.31], [-0.06, 0.385], [0, 0.40], [0.06, 0.385], [0.115, 0.31], [0.10, 0.22]], 18, { col: RUBBER, gloss: 0.15 });
      lathe([s * 0.98, -1.46, 1.70], 0, [[-0.10, 0.001], [-0.112, 0.24]], 14, { paint: 'upper', gloss: 0.7, uv: function () { return [0.5, 0.5]; } });
      lathe([s * 0.98, -1.46, 1.70], 0, [[0.14, 0.001], [0.112, 0.24]], 14, { paint: 'upper', gloss: 0.7, uv: function () { return [0.5, 0.5]; } });
      // ---- tail braces, lamps, exhausts
      stick([s * 0.12, 0.10, -4.02], [s * 1.05, 0.50, -4.10], 0.05, 0.03, g);
      ball([s * 4.60, 1.49, 0.78], [0.06, 0.055, 0.11], { col: s > 0 ? [80, 230, 120] : [255, 70, 60], glow: 1, n: 5, gloss: 1 });
      if (full) {
        lathe([s * 0.60, -0.36, 0.30], 2, [[1.95, 0.05], [1.2, 0.062], [0.3, 0.062], [0, 0.066]], 9, { col: [96, 78, 66], gloss: 0.6 });
        lathe([s * 0.60, -0.36, 0.30], 2, [[0, 0.066], [0.01, 0.045], [0.16, 0.04]], 9, { col: [16, 14, 14], gloss: 0, ao: function () { return 0.2; } });
      }
    });
    stick([-0.98, -1.44, 1.70], [0.98, -1.44, 1.70], 0.09, 0.05, { col: DARK });
    // ---- tail
    blade(12, function (u) {
      var s = Math.abs(u * 2 - 1);
      var r = Math.sqrt(Math.max(0.004, 1 - Math.pow(s, 3.2)));
      return [-4.32 + 0.62 * r - 0.10 * s, -4.36 - 0.56 * r];
    }, 0.54, 0.075, function (u, z, y) { return [(u * 2 - 1) * 1.62, 0.52 + y, z]; }, { paint: 'tail', uv: function (u, v) { return [u, v]; }, ao: function (u) { return 0.75 + 0.25 * smoothstep(0, 0.3, Math.abs(u * 2 - 1)); } }, 3);
    blade(10, function (u) {
      var t = 1 - u;                                       // u from the foot up
      var top = Math.sqrt(Math.max(0.01, 1 - Math.pow(u, 3)));
      return [-4.40 + 0.98 * Math.pow(t, 1.15) * 0.8 + 0.10 * top, -4.46 - 0.62 * top * (0.80 + 0.2 * Math.sin(u * 3.1))];
    }, 0.54, 0.075, function (u, z, x) { return [x, 0.20 + 1.36 * u, z]; }, { paint: 'fin', uv: function (u, v) { return [v, 1 - u]; }, ao: function (u) { return 0.72 + 0.28 * smoothstep(0, 0.35, u); } }, 4);
    lathe([0, 0.0, -4.35], 0, [[-0.04, 0.04], [-0.045, 0.11], [0, 0.13], [0.045, 0.11], [0.04, 0.04]], 10, { col: RUBBER, gloss: 0.1 });
    // ---- cockpit: a dark well with a leather rim, a screen, and somebody in it
    sheet([0, 0.6, 1], steps(0, 1, 16), function (u, v) {
      var a = v * 6.2832;
      return [Math.sin(a) * 0.30 * u, 0.655 + 0.02 * (1 - u) - Math.pow(Math.sin(a) * 0.30 * u, 2) * 0.55, -0.92 + Math.cos(a) * 0.40 * u];
    }, function () { return [0, 0, -0.9]; }, { col: [20, 17, 16], gloss: 0, ao: function () { return 0.15; } });
    sheet(steps(0, 1, 18), steps(0, 1, 6), function (u, v) {
      var a = u * 6.2832;
      var b = v * 6.2832;
      var r = 1 + Math.cos(b) * 0.13;
      return [Math.sin(a) * 0.31 * r, 0.665 - Math.pow(Math.sin(a) * 0.31, 2) * 0.6 + Math.sin(b) * 0.045, -0.92 + Math.cos(a) * 0.42 * r];
    }, function (u) { var a = u * 6.2832; return [Math.sin(a) * 0.31, 0.665 - Math.pow(Math.sin(a) * 0.31, 2) * 0.6, -0.92 + Math.cos(a) * 0.42]; }, { col: LEATHER, gloss: 0.3 });
    sheet(steps(-1, 1, 8), [0, 0.5, 1], function (u, v) { return [Math.sin(u * 1.1) * 0.30 * (1 - v * 0.18), 0.66 + v * 0.27 - u * u * 0.07, -0.44 + 0.16 * Math.cos(u * 1.1) - v * 0.13 - 0.05]; },
      function () { return [0, 0.7, -1.2]; }, { col: [150, 180, 188], gloss: 1, ao: function () { return 0.8; } });
    ball([0, 0.72, -1.02], [0.27, 0.20, 0.20], { col: LEATHER, gloss: 0.2, n: 7, ao: function (u) { return 1 - 0.6 * u; } });
    ball([0, 1.05, -0.98], [0.145, 0.175, 0.165], { col: [122, 74, 42], gloss: 0.45, n: 9 });
    ball([0, 1.02, -0.88], [0.105, 0.125, 0.10], { col: SKIN, gloss: 0.2, n: 6 });
    ball([-0.055, 1.07, -0.80], [0.055, 0.045, 0.045], { col: DARK, gloss: 1, n: 5 });
    ball([0.055, 1.07, -0.80], [0.055, 0.045, 0.045], { col: DARK, gloss: 1, n: 5 });
    lathe([0, 1.075, -0.98], 0, [[-0.150, 0.115], [-0.152, 0.150]], 12, { col: DARK });
    sheet(steps(0, 1, 14), [0, 0.5, 1], function (u, v) { var a = u * 6.2832; return [Math.sin(a) * 0.158, 1.075 + (v - 0.5) * 0.05, -0.98 + Math.cos(a) * 0.178]; }, function () { return [0, 1.07, -0.98]; }, { col: [30, 26, 26], gloss: 0.2 });
    sheet(steps(0, 1, 14), steps(0, 1, 6), function (u, v) {
      var a = u * 6.2832;
      var b = v * 6.2832;
      return [Math.sin(a) * (0.135 + 0.05 * Math.cos(b)), 0.895 + 0.055 * Math.sin(b), -0.99 + Math.cos(a) * (0.135 + 0.05 * Math.cos(b))];
    }, function (u) { var a = u * 6.2832; return [Math.sin(a) * 0.135, 0.895, -0.99 + Math.cos(a) * 0.135]; }, { col: [250, 246, 236], gloss: 0.1 });
    for (var k = 0; k < 2; k++) {
      (function (k) {
        sheet(steps(0, 1, 13), [0, 0.5, 1], function (u, v) { return [(k ? 0.05 : -0.04) + (v - 0.5) * (0.15 + 0.10 * u) * (k ? 0.8 : 1), 0.92 + 0.04 * k + 0.10 * u, -1.12 - u * (k ? 1.25 : 1.75)]; },
          function (u, v) { return [0, -5, -1.5]; }, { col: function (u) { return Math.floor(u * 11) % 11 > 8 ? [206, 60, 60] : [250, 246, 236]; }, gloss: 0.05, g: 5, k: function (u) { return u; }, m: k });
      })(k);
    }
    return pack();
  }

  function box(c, r, o) {
    // Six flat faces.
    for (var a = 0; a < 3; a++) {
      for (var s = -1; s <= 1; s += 2) {
        (function (a, s) {
          var b = (a + 1) % 3;
          var d = (a + 2) % 3;
          sheet([-1, 1], [-1, 1], function (u, v) { var p = [0, 0, 0]; p[a] = c[a] + s * r[a]; p[b] = c[b] + u * r[b]; p[d] = c[d] + v * r[d]; return p; }, function (u, v) { var p = [c[0], c[1], c[2]]; p[b] += u * r[b]; p[d] += v * r[d]; return p; }, o);
        })(a, s);
      }
    }
  }
  /** One flat triangle or fan, its normal turned away from `mid`. */
  function flat(ps, mid, o) {
    var n = unit(cross(sub(ps[1], ps[0]), sub(ps[2], ps[0])));
    if (dot(n, sub(ps[0], mid)) < 0) { n = [-n[0], -n[1], -n[2]]; }
    var A = PAINT[o.paint || 'bare'];
    var first = B.f.length;
    for (var i = 0; i < ps.length; i++) { put(ps[i], n, [(A[0] + A[2]) / 1024, (A[1] + A[3]) / 1024], o.col || CREAM, 1, o.g || 0, o.gloss === undefined ? 0.5 : o.gloss, o.k ? o.k[i] : 0, o.m || 0, o.glow || 0); }
    for (i = 1; i < ps.length - 1; i++) { B.idx.push(first, first + i, first + i + 1); }
  }

  /** Anything else made of the same stuff: fn builds it with the kit. */
  function make(q, fn) {
    begin(q);
    fn({ sheet: sheet, steps: steps, lathe: lathe, ball: ball, stick: stick, box: box, facet: flat });
    return pack();
  }

  function pack() {
    var N = B.f.length;
    var buf = new ArrayBuffer(N * STRIDE);
    var F = new Float32Array(buf);
    var I8 = new Int8Array(buf);
    var U8 = new Uint8Array(buf);
    var U16 = new Uint16Array(buf);
    for (var i = 0; i < N; i++) {
      var V = B.f[i];
      var o = i * STRIDE;
      F[o / 4] = V.p[0]; F[o / 4 + 1] = V.p[1]; F[o / 4 + 2] = V.p[2];
      I8[o + 12] = V.n[0] * 127; I8[o + 13] = V.n[1] * 127; I8[o + 14] = V.n[2] * 127; I8[o + 15] = V.g;
      U16[o / 2 + 8] = clamp(V.uv[0], 0, 1) * 65535; U16[o / 2 + 9] = clamp(V.uv[1], 0, 1) * 65535;
      U8[o + 20] = V.c[0]; U8[o + 21] = V.c[1]; U8[o + 22] = V.c[2]; U8[o + 23] = clamp(V.ao, 0, 1) * 255;
      for (var m = 0; m < 4; m++) { U8[o + 24 + m] = clamp(V.m[m], 0, 1) * 255; }
    }
    return { vbo: buffer(gl.ARRAY_BUFFER, new Uint8Array(buf)), ibo: buffer(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(B.idx)), count: B.idx.length, verts: N };
  }

  /** The same livery with a star in the disc where the 8 is: the other plane is somebody else's. */
  function starred(im) {
    var c = document.createElement('canvas');
    c.width = im.width;
    c.height = im.height;
    var g = c.getContext('2d');
    g.drawImage(im, 0, 0);
    // Red is how light, green the plane's colour, blue the dark trim.
    g.fillStyle = 'rgb(226,0,0)';
    g.beginPath();
    g.ellipse(217, 312.3, 21.5, 18.5, 0, 0, 6.2832);
    g.fill();
    g.fillStyle = 'rgb(226,0,255)';
    g.beginPath();
    for (var i = 0; i < 10; i++) {
      var a = i * Math.PI / 5;
      var r = i & 1 ? 7.4 : 18;
      g.lineTo(217 + Math.sin(a) * r, 312.8 - Math.cos(a) * r * 0.9);
    }
    g.fill();
    return c;
  }

  function init() {
    var F = R3.FOG_U;
    prog = R3.program(VS.replace('FOG', R3.FOG_GLSL), FS, ['aPos', 'aNor', 'aUV', 'aCol', 'aMat'],
      ['uVP', 'uBX', 'uBY', 'uBZ', 'uAt', 'uH[0]', 'uWave', 'uTex', 'fSun', 'fSunCol', 'fSky', 'fGnd', 'fBounce', 'fPaint', 'fHor', 'fK'].concat(F));
    prop = R3.program(PVS, PFS, ['aPos'], ['uVP', 'uBX', 'uBY', 'uBZ', 'uAt', 'fP', 'fL']);
    near = build(1);
    far = build(0.5);
    near.disc = buffer(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3.16, 1, -1, 3.16, 1, 1, 3.16, -1, -1, 3.16, 1, 1, 3.16, -1, 1, 3.16]));
    tex = flatTex([230, 128, 0, 255]);
    texStar = tex;
    picture(TEXC_PLANE, function (im) {
      tex = uploadPlain(im, gl.RGB, 0, gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_LINEAR);
      texStar = uploadPlain(starred(im), gl.RGB, 0, gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_LINEAR);
    });
    function h(g, x, y, z) { hinge[g * 4] = x; hinge[g * 4 + 1] = y; hinge[g * 4 + 2] = z; }
    h(1, 0, 1.46, 0.47);
    h(2, 0, 1.46, 0.47);
    h(3, 0, 0.52, -4.36);
    h(4, 0, 0, -4.48);
  }

  /** A pose: where it is from the camera, which way it points, what its controls do. One object a plane, kept. */
  function pose() {
    return { disc: false, star: false, at: [0, 0, 0], F: [0, 0, 1], U: [0, 1, 0], R: [-1, 0, 0], ail: 0, ele: 0, rud: 0, wave: 0, lift: 0, sway: 0, spin: 0, blur: 0.45, sun: 1, lamp: 0, heat: 0, paint: null, haze: 1 };
  }

  /** Heading (radians left of +z), climb, bank (right wing down is +), into F, U and R. */
  function aim(P, yaw, pitch, roll) {
    var cy = Math.cos(yaw), sy = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch), cr = Math.cos(roll), sr = Math.sin(roll);
    P.F[0] = sy * cp; P.F[1] = sp; P.F[2] = cy * cp;
    // Level right and up for that heading, then rolled.
    var rx = -cy, rz = sy;
    var ux = -sy * sp, uy = cp, uz = -cy * sp;
    P.R[0] = rx * cr - ux * sr; P.R[1] = -uy * sr; P.R[2] = rz * cr - uz * sr;
    P.U[0] = ux * cr + rx * sr; P.U[1] = uy * cr; P.U[2] = uz * cr + rz * sr;
  }

  function drawMesh(vp, P, M) {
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
    hinge[7] = P.ail;
    hinge[11] = -P.ail;
    hinge[15] = P.ele;
    hinge[19] = P.rud;
    gl.uniform4fv(u['uH[0]'], hinge);
    gl.uniform4f(u.uWave, P.wave % 628.3185, P.lift, P.sway, 0);
    gl.uniform3fv(u.fSun, light.key);
    gl.uniform3fv(u.fSunCol, light.sunCol);
    gl.uniform3fv(u.fSky, light.sky);
    gl.uniform3fv(u.fGnd, light.gnd);
    gl.uniform3fv(u.fBounce, light.bounce);
    gl.uniform3fv(u.fHor, light.fogB);
    gl.uniform3fv(u.fPaint, P.paint);
    gl.uniform4f(u.fK, P.sun, 0.6 + 2.5 * P.lamp, P.heat, P.haze);
    gl.uniform1i(u.uTex, 0);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, P.star ? texStar : tex);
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

  function draw(vp, P, detail) {
    drawMesh(vp, P, detail ? near : far);
    if (detail || P.disc) { drawProp(vp, P); }
  }

  function drawProp(vp, P) {
    var pr = R3.use(prop);
    var u = pr.u;
    frameStats.draws++;
    frameStats.tris += 2;
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.depthMask(false);
    gl.uniformMatrix4fv(u.uVP, false, vp);
    gl.uniform3fv(u.uBX, P.R);
    gl.uniform3fv(u.uBY, P.U);
    gl.uniform3fv(u.uBZ, P.F);
    gl.uniform3fv(u.uAt, P.at);
    gl.uniform4f(u.fP, Math.cos(P.spin), Math.sin(P.spin), P.blur, 0);
    gl.uniform3f(u.fL, light.sky[0] + light.sunCol[0] * 0.6 * P.sun, light.sky[1] + light.sunCol[1] * 0.6 * P.sun, light.sky[2] + light.sunCol[2] * 0.6 * P.sun);
    gl.bindBuffer(gl.ARRAY_BUFFER, near.disc);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 12, 0);
    gl.drawArrays(gl.TRIANGLES, 0, 6);
    gl.disable(gl.BLEND);
    gl.depthMask(true);
  }

  var CORNERS = [-4.7, -1.95, -5.2, 4.7, -1.95, -5.2, -4.7, 1.75, -5.2, 4.7, 1.75, -5.2, -4.7, -1.95, 3.6, 4.7, -1.95, 3.6, -4.7, 1.75, 3.6, 4.7, 1.75, 3.6];
  /** Eight points round it, for the close-up. */
  function bounds(out, P) {
    for (var i = 0; i < 8; i++) {
      var x = CORNERS[i * 3], y = CORNERS[i * 3 + 1], z = CORNERS[i * 3 + 2];
      for (var c = 0; c < 3; c++) { out[i * 3 + c] = P.at[c] + P.R[c] * x + P.U[c] * y + P.F[c] * z; }
    }
    return 8;
  }

  return { make: make, drawMesh: drawMesh, init: init, pose: pose, aim: aim, draw: draw, bounds: bounds, stats: function () { return near.verts + ' v ' + near.count / 3 + ' t, far ' + far.count / 3; } };
})();
