'use strict';

/**
 * The gull (3.38). One mesh, built once at boot and posed on the GPU, in place of a dozen triangles.
 *
 * Every flight feather is its own bent, shaded strip: ten primaries, thirteen secondaries and two rows
 * of coverts a wing, twelve in the tail. They hang off a skeleton of STATIONS - ten along the leading
 * edge of each wing, then tail, body, head and feet - that `pose` works out from the wingbeat each
 * frame. The shader needs only those (three vec4 each), so a bird costs one draw and no upload.
 *
 * Its own metres, as before: x to its right, y up, z forward, wingspan about 3.2. A wing is modelled
 * once as the right wing; the left one's stations are mirrored, so nothing here may rely on winding.
 */
var Bird = (function () {
  var gl = null;
  var prog = null;
  var tex = null;
  var meshes = [];
  var TAIL = 20;
  var BODY = 21;
  var HEAD = 22;
  var FEET = 23;
  var STATIONS = 24;

  var GREY = [128, 138, 150];
  var WHITE = [240, 241, 238];
  var BLACK = [26, 27, 31];

  /* ---------------- shaders ---------------- */

  var VS =
    'attribute vec4 aL;\n' +       // feather-local: across, up, along from its base; w = station
    'attribute vec4 aB;\n' +       // the base in its station's frame; w = angle in the wing's plane
    'attribute vec4 aN;\n' +       // normal (across, up, along); w = how far it swings as the wing folds
    'attribute vec4 aT;\n' +       // u, v, bend weight, group (0 right wing, 1 left, 2 tail, 3 the rest)
    'attribute vec4 aC;\n' +       // colour; alpha = ambient occlusion
    'uniform vec4 uM[72];\n' +
    'uniform vec4 uS[4];\n' +      // per group: swing, bend, flutter, underside paleness
    'uniform vec4 uBX;\n' +        // the bird's right, up and forward, scaled; w = position
    'uniform vec4 uBY;\n' +
    'uniform vec4 uBZ;\n' +
    'uniform mat4 uVP;\n' +
    'FOG' +
    'varying vec3 vN;\n' +
    'varying vec3 vP;\n' +
    'varying vec4 vC;\n' +
    'varying vec3 vUV;\n' +
    'varying vec4 vF;\n' +
    'void main() {\n' +
    '  vec4 g = uS[int(aT.w + 0.5)];\n' +
    '  float ang = aB.w + aN.w * g.x;\n' +
    '  float ca = cos(ang);\n' +
    '  float sa = sin(ang);\n' +
    '  float bend = g.y + g.z * sin(aB.w * 9.0 + g.z * 900.0);\n' +
    '  vec3 p = aB.xyz + vec3(ca, 0.0, sa) * aL.x + vec3(sa, 0.0, -ca) * aL.z;\n' +
    '  p.y += aL.y + aT.z * bend;\n' +
    '  float slope = 2.0 * aT.z * bend / max(aL.z, 0.02);\n' +
    '  vec3 n = vec3(ca, 0.0, sa) * aN.x + vec3(sa, 0.0, -ca) * (aN.z - slope * aN.y);\n' +
    '  n.y += aN.y;\n' +
    '  float si = floor(aL.w + 0.001);\n' +
    '  float k = aL.w - si;\n' +
    '  int i = int(si + 0.5) * 3;\n' +
    '  vec4 r0 = uM[i];\n' +
    '  vec4 r1 = uM[i + 1];\n' +
    '  vec4 r2 = uM[i + 2];\n' +
    '  if (k > 0.002) {\n' +
    '    r0 = mix(r0, uM[i + 3], k);\n' +
    '    r1 = mix(r1, uM[i + 4], k);\n' +
    '    r2 = mix(r2, uM[i + 5], k);\n' +
    '  }\n' +
    '  vec4 q = vec4(p, 1.0);\n' +
    '  vec3 l = vec3(dot(r0, q), dot(r1, q), dot(r2, q));\n' +
    '  vec3 m = vec3(dot(r0.xyz, n), dot(r1.xyz, n), dot(r2.xyz, n));\n' +
    '  vec3 w = uBX.xyz * l.x + uBY.xyz * l.y + uBZ.xyz * l.z + vec3(uBX.w, uBY.w, uBZ.w);\n' +
    '  vN = uBX.xyz * m.x + uBY.xyz * m.y + uBZ.xyz * m.z;\n' +
    '  gl_Position = uVP * vec4(w, 1.0);\n' +
    '  vP = w;\n' +
    '  vC = aC;\n' +
    '  vUV = vec3(aT.xy, aT.w < 2.5 ? g.w : 0.0);\n' +
    '  vF = vec4(fogCol(w / max(length(w), 0.01)), fogAmt(w));\n' +
    '}\n';

  var FS =
    'precision mediump float;\n' +
    'uniform sampler2D uTex;\n' +
    'uniform vec3 uSunD;\n' +
    'uniform vec3 uSunCol;\n' +
    'uniform vec3 uSky;\n' +
    'uniform vec3 uGnd;\n' +
    'uniform vec4 uTint;\n' +      // plumage colour multiplier; w = mottle (a young bird)
    'uniform vec4 uGhost;\n' +     // a flat colour laid over; w = how much
    'uniform float uAlpha;\n' +
    'varying vec3 vN;\n' +
    'varying vec3 vP;\n' +
    'varying vec4 vC;\n' +
    'varying vec3 vUV;\n' +
    'varying vec4 vF;\n' +
    'void main() {\n' +
    '  vec3 n = normalize(vN);\n' +
    '  vec3 v = normalize(vP);\n' +
    '  float nv = dot(n, v);\n' +
    '  float up = nv > 0.0 ? 0.0 : 1.0;\n' +   // 1 = looking at the upper side
    '  n *= up * 2.0 - 1.0;\n' +
    '  vec4 t = texture2D(uTex, vUV.xy);\n' +
    '  vec3 c = vC.rgb * vC.rgb * uTint.rgb * mix(1.0, 0.45 + 1.1 * fract(t.r * 9.0), uTint.w);\n' +
    // The underside of a flight feather is paler and silkier than the top.
    '  c = mix(c, c * 0.60 + vec3(0.27, 0.28, 0.29) * min(1.0, c.g * 3.2), vUV.z * (1.0 - up));\n' +
    '  c *= t.r * t.r * 2.54;\n' +
    '  float d = dot(n, uSunD);\n' +
    '  float lam = clamp((d + 0.18) * 0.848, 0.0, 1.0);\n' +
    // Sun on the far side of a feather glows through it.
    '  float thru = clamp(-d, 0.0, 1.0) * t.g * step(0.01, vUV.z);\n' +
    '  vec3 lit = uSunCol * (lam * vC.a) + mix(uGnd, uSky, n.y * 0.5 + 0.5) * (0.35 + 0.65 * vC.a);\n' +
    '  vec3 col = c * lit + (c + vec3(0.02, 0.015, 0.01)) * uSunCol * vec3(0.92, 0.84, 0.70) * thru;\n' +
    '  float rim = 1.0 - abs(nv);\n' +
    '  rim *= rim * rim;\n' +
    '  col += (uSky * 0.22 + uSunCol * 0.16 * lam) * rim * (0.25 + c.g);\n' +
    '  col = sqrt(max(col, 0.0));\n' +
    '  col = mix(col, uGhost.rgb, uGhost.w * (0.55 + 0.45 * rim));\n' +
    '  gl_FragColor = vec4(mix(col, vF.rgb, vF.a), uAlpha);\n' +
    '}\n';

  /* ---------------- the mesh ---------------- */

  function mixc(a, b, k) {
    return [a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k];
  }

  function Builder() {
    this.v = [];
    this.i = [];
    this.n = 0;
  }

  Builder.prototype.vert = function (L, st, B, ang, N, swing, u, v, w, grp, c, ao) {
    this.v.push(L[0], L[1], L[2], st, B[0], B[1], B[2], ang, N[0], N[1], N[2], swing, u, v, w, grp,
      c[0] / 255, c[1] / 255, c[2] / 255, ao);
    return this.n++;
  };

  /**
   * One feather: a strip that swells from its quill, rounds off at the tip and arches across.
   * `o`: st, base, ang, swing, len, half, flex, grp, seg, lift (how strongly it is arched), tip
   * (0 pointed .. 1 square), col(t) -> colour, ao.
   */
  function feather(b, o) {
    var cols = [-1, 0, 1];
    var first = b.n;
    for (var s = 0; s <= o.seg; s++) {
      var t = 1 - Math.pow(1 - s / o.seg, 1.75);
      var body = Math.min(1, 0.55 + t * 1.6);
      var end = clamp((1 - t) / (0.30 * (1.25 - o.tip) * (o.tip > 0.5 ? Math.min(1, 0.36 / o.len) : 1)), 0, 1);
      var half = o.half * body * Math.sqrt(1 - (1 - end) * (1 - end)) + 0.001;
      var c = o.col(t);
      for (var k = 0; k < 3; k++) {
        var x = cols[k] * half + (o.curve || 0) * t * t;
        b.vert([x, o.lift * half * (1 - cols[k] * cols[k]), t * o.len], o.st, o.base, o.ang,
          [cols[k] * o.lift * 1.5, 1, 0], o.swing, o.soft ? 0.40 + x * 1.1 + o.soft * 0.09 : 0.004 + 0.242 * (cols[k] * 0.5 + 0.5), o.soft ? 0.55 + 0.40 * t : 0.01 + 0.98 * t,
          o.flex * t * t, o.grp, c, (o.ao === undefined ? 1 : o.ao) * (o.soft ? 0.94 + 0.06 * t : 0.72 + 0.28 * Math.min(1, t * 2.2)));
      }
    }
    for (var r = 0; r < o.seg; r++) {
      for (var q = 0; q < 2; q++) {
        var a = first + r * 3 + q;
        b.i.push(a, a + 1, a + 3, a + 1, a + 4, a + 3);
      }
    }
  }

  function wing(b, off, grp, detail) {
    var seg = detail ? 2 : 7;
    var step = detail ? 2 : 1;
    var i;
    var t;
    // The secondaries: grey with the broad white trailing edge every gull has.
    for (i = 0; i < 13; i += step) {
      t = i / 12;                                    // 0 at the body, 1 at the wrist
      (function (t) {
        feather(b, { st: off + 0.1 + t * 4.75, base: [0, -0.006 - 0.0012 * i, -0.17], ang: 0.02 + 0.16 * t * t, swing: 0,
          len: 0.415 - 0.05 * Math.sin(t * 3.1) + (t < 0.2 ? 0.03 : 0), half: 0.068 * (detail ? 1.6 : 1), flex: 0.10, grp: grp, seg: seg, lift: 0.10, tip: 0.8,
          col: function (k) { return mixc(GREY, WHITE, smooth01((k - 0.80) / 0.07)); } });
      })(t);
    }
    // The primaries: they fan from straight back to almost straight out and make the whole wing tip.
    for (i = 0; i < 10; i += (detail && i < 7 ? 2 : 1)) {
      t = i / 9;
      (function (t, i) {
        var dark = smooth01((i - 2.2) / 3.5);
        var from = 0.80 - 0.62 * dark;               // the black reaches further up the outer ones
        feather(b, { st: off + 5.05 + 3.9 * Math.pow(t, 0.9), base: [0, -0.004 - 0.002 * (9 - i), -0.055 - 0.05 * (1 - t)],
          ang: 0.20 + 1.06 * Math.pow(t, 1.15), swing: 0.12 + 0.86 * t, len: 0.475 + 0.235 * Math.pow(t, 1.1) - (i === 9 ? 0.015 : 0),
          half: (0.064 - 0.028 * t) * (detail && i < 7 ? 1.5 : 1), flex: 0.17 + 0.16 * t, grp: grp, seg: seg + (detail ? 1 : 1), lift: 0.12, tip: 0.55 - 0.45 * t,
          curve: -0.030 * t,
          col: function (k) {
            var c = mixc(GREY, BLACK, dark * smooth01((k - from) / 0.055) + (1 - dark) * 0.75 * smooth01((k - 0.80) / 0.05) * smooth01((i + 0.5) / 2));
            if (i >= 8) {                            // the white "mirror" near the tip of the two longest
              c = mixc(c, WHITE, smooth01((k - 0.76) / 0.03) * (1 - smooth01((k - 0.87) / 0.03)));
            }
            return mixc(c, WHITE, smooth01((k - (i < 7 ? 0.92 : 0.965)) / 0.02) * (i < 8 ? 1 : 0.7));
          } });
      })(t, i);
    }
    // Greater coverts over the bases of both.
    for (i = 0; i < 14; i += step) {
      t = i / 13;
      (function (t) {
        feather(b, { st: off + 0.05 + t * 4.95, base: [0, 0.016, -0.105], ang: 0.02 + 0.18 * t * t, swing: 0, len: 0.235 - 0.03 * t,
          half: 0.052 * (detail ? 1.7 : 1), flex: 0.02, grp: grp, seg: detail ? 1 : 4, lift: 0.14, tip: 0.75, ao: 0.97,
          col: function (k) { return mixc(mixc(GREY, WHITE, 0.10), WHITE, 0.55 * smooth01((k - 0.90) / 0.07)); } });
      })(t);
    }
    for (i = 0; i < 9; i += step) {
      t = i / 8;
      (function (t) {
        feather(b, { st: off + 5.1 + 3.7 * t, base: [0, 0.011, -0.035], ang: 0.22 + 0.98 * Math.pow(t, 1.15), swing: 0.12 + 0.80 * t,
          len: 0.20 + 0.04 * t, half: 0.040 * (detail ? 1.6 : 1), flex: 0.02, grp: grp, seg: detail ? 1 : 4, lift: 0.14, tip: 0.6, ao: 0.97,
          col: function (k) { return mixc(mixc(GREY, BLACK, 0.55 * t * t), WHITE, 0.25 * smooth01((k - 0.9) / 0.07)); } });
      })(t);
    }
    // The arm itself: a cambered aerofoil of small coverts, grey above and white below.
    var ns = detail ? 7 : 19;
    var nc = detail ? 4 : 7;
    for (var side = 1; side >= -1; side -= 2) {
      var first = b.n;
      for (var s = 0; s < ns; s++) {
        var fs = (s / (ns - 1)) * 8.95;
        var out = fs / 9;
        var chord = (side > 0 ? 0.255 : 0.33) - (side > 0 ? 0.15 : 0.19) * smooth01((out - 0.5) / 0.5);
        chord *= 1 - 0.8 * smooth01((out - 0.86) / 0.14);
        var th = 0.052 * (1 - 0.72 * out);
        for (var c = 0; c < nc; c++) {
          var x = c / (nc - 1);
          var xx = x * x;
          var y = th * (side > 0 ? 1.9 * Math.sqrt(x) - 1.35 * x : -(0.8 * Math.sqrt(x) - 0.8 * x)) + (side > 0 ? 0.006 : -0.040 * x);
          var ny = side > 0 ? 0.35 + 0.65 * Math.min(1, x * 3) : -(0.35 + 0.65 * Math.min(1, x * 3));
          var nz = 1 - Math.min(1, x * 3.2);
          var col = side > 0 ? mixc(mixc(WHITE, GREY, Math.min(1, 0.25 + x * 5)), BLACK, 0.25 * smooth01((out - 0.75) / 0.25)) : WHITE;
          b.vert([0, y, -(0.028 - x * chord)], off + fs, [0, 0, 0], 0, [0, ny, -nz], 0, 0.255 + 0.74 * out, 0.004 + 0.36 * xx * 0.5 + 0.18 * x, 0,
            grp + 0, col, side > 0 ? 1 : 0.82);
        }
      }
      for (var s2 = 0; s2 < ns - 1; s2++) {
        for (var c2 = 0; c2 < nc - 1; c2++) {
          var a = first + s2 * nc + c2;
          b.i.push(a, a + 1, a + nc, a + 1, a + nc + 1, a + nc);
        }
      }
    }
  }

  // z, half width, top, bottom. Tail to bill.
  var RINGS = [[-0.64, 0.030, 0.058, 0.012], [-0.54, 0.072, 0.082, -0.022], [-0.40, 0.112, 0.112, -0.068], [-0.24, 0.142, 0.138, -0.112],
    [-0.08, 0.160, 0.152, -0.142], [0.08, 0.166, 0.156, -0.152], [0.21, 0.160, 0.152, -0.142], [0.32, 0.142, 0.144, -0.114], [0.41, 0.118, 0.138, -0.076],
    [0.49, 0.097, 0.140, -0.038], [0.56, 0.088, 0.149, -0.010], [0.62, 0.089, 0.158, 0.002], [0.68, 0.085, 0.160, 0.012], [0.735, 0.073, 0.150, 0.022],
    [0.78, 0.054, 0.130, 0.032], [0.815, 0.033, 0.110, 0.042], [0.832, 0.023, 0.101, 0.048]];
  var BILL = [[0.826, 0.023, 0.100, 0.048], [0.865, 0.020, 0.095, 0.044], [0.905, 0.016, 0.091, 0.035], [0.938, 0.012, 0.083, 0.030], [0.962, 0.005, 0.060, 0.030]];

  function bodyStation(z) {
    return z > 0.3 ? BODY + 0.999 * smooth01((z - 0.36) / 0.24) : BODY - 0.999 * smooth01((-0.38 - z) / 0.24);
  }

  /** Points on the body are kept in the bird's own frame, so its stations are rest-relative. */
  function loft(b, rings, sides, colour, bill) {
    var first = b.n;
    for (var r = 0; r < rings.length; r++) {
      var R = rings[r];
      var P = rings[Math.max(0, r - 1)];
      var Q = rings[Math.min(rings.length - 1, r + 1)];
      var dz = Q[0] - P[0];
      for (var k = 0; k <= sides; k++) {
        var a = (k / sides) * Math.PI * 2;
        var ca = Math.cos(a);
        var sa = Math.sin(a);
        var cy = (R[2] + R[3]) / 2;
        var ry = (R[2] - R[3]) / 2;
        var grow = (Q[1] - P[1]) / dz;
        var growY = sa > 0 ? (Q[2] - P[2]) / dz : (P[3] - Q[3]) / dz;
        var nx = ca / R[1];
        var ny = sa / ry;
        var nl = Math.sqrt(nx * nx + ny * ny) || 1;
        var c = colour(R[0], sa, ca);
        b.vert([ca * R[1], cy + sa * ry, -R[0]], bill ? HEAD : bodyStation(R[0]), [0, 0, 0], 0,
          [nx / nl, ny / nl, Math.abs(ca) * grow + Math.abs(sa) * growY], 0,
          bill ? 0.6 : 0.26 + 0.73 * (k / sides), bill ? 0.75 : 0.51 + 0.48 * (r / (rings.length - 1)), 0, 3, c, 0.80 + 0.20 * clamp(sa * 1.2 + 0.7, 0, 1));
      }
    }
    for (var r2 = 0; r2 < rings.length - 1; r2++) {
      for (var k2 = 0; k2 < sides; k2++) {
        var i0 = first + r2 * (sides + 1) + k2;
        b.i.push(i0, i0 + 1, i0 + sides + 1, i0 + 1, i0 + sides + 2, i0 + sides + 1);
      }
    }
  }

  function disc(b, x, y, z, r, c, s) {
    var o = b.vert([x, y, -z], HEAD, [0, 0, 0], 0, [s, 0.1, -0.15], 0, 0.6, 0.75, 0, 3, c, 1);
    for (var k = 0; k <= 8; k++) {
      var a = (k / 8) * Math.PI * 2;
      b.vert([x - s * 0.25 * r * Math.abs(Math.cos(a)), y + Math.sin(a) * r, -(z + Math.cos(a) * r)], HEAD, [0, 0, 0], 0, [s, 0.1, -0.15], 0, 0.6, 0.75, 0, 3, c, 1);
      if (k) {
        b.i.push(o, o + k, o + k + 1);
      }
    }
  }

  function build(detail) {
    var b = new Builder();
    // The back carries the wings' grey; head, breast, rump and tail are white.
    loft(b, RINGS, detail ? 8 : 18, function (z, up) {
      var k = smooth01((up - 0.05) / 0.45) * smooth01((z + 0.40) / 0.14) * (1 - smooth01((z - 0.22) / 0.22));
      return mixc(WHITE, GREY, k);
    }, false);
    loft(b, BILL, detail ? 5 : 8, function (z, up) {
      var spot = smooth01((z - 0.885) / 0.02) * (1 - smooth01((z - 0.935) / 0.02)) * smooth01((-up - 0.1) / 0.3);
      return mixc([246, 192, 70], [206, 52, 36], spot);
    }, true);
    if (!detail) {
      for (var e = -1; e <= 1; e += 2) {
        disc(b, e * 0.0835, 0.108, 0.708, 0.0185, [232, 176, 60], e);
        disc(b, e * 0.0855, 0.108, 0.708, 0.0135, [244, 236, 190], e);
        disc(b, e * 0.0875, 0.108, 0.709, 0.0088, [16, 14, 14], e);
      }
    }
    wing(b, 0, 0, detail);
    wing(b, 10, 1, detail);
    // Scapulars: soft grey feathers that close the join between back and wing.
    for (var s = -1; s <= 1; s += 2) {
      for (var i = 0; i < 6; i += detail ? 2 : 1) {
        feather(b, { st: BODY, base: [s * (0.045 + 0.015 * i), 0.145 - 0.0065 * i, 0.25 - 0.026 * i], ang: s * (0.05 + 0.045 * i), swing: 0, len: 0.44 - 0.018 * i, soft: s * (i + 1),
          half: 0.052 * (detail ? 1.4 : 1), flex: -0.055, grp: 3, seg: detail ? 2 : 6, lift: 0.22, tip: 0.8,
          col: function (k) { return mixc(GREY, WHITE, 0.75 * smooth01((k - 0.91) / 0.06)); } });
      }
    }
    // The tail: twelve white feathers, the middle pair on top.
    for (var t = 11; t >= 0; t -= detail ? 2 : 1) {
      var idx = t - 5.5;
      var sg = idx < 0 ? -1 : 1;
      var m = Math.abs(idx);
      feather(b, { st: TAIL, base: [sg * m * 0.0085, 0.056 - 0.0030 * m, -0.52], ang: idx * 0.022, swing: idx * 0.105, len: 0.40 - 0.006 * m, half: 0.046 * (detail ? 1.5 : 1),
        flex: 0.05, grp: 2, seg: detail ? 2 : 5, lift: 0.08, tip: 0.85, col: function () { return WHITE; }, ao: 0.98 });
    }
    // Feet, folded back under the tail in cruise.
    for (var f = -1; f <= 1; f += 2) {
      feather(b, { st: FEET, base: [f * 0.045, -0.060, -0.34], ang: f * 0.03, swing: 0, len: 0.17, half: 0.011, flex: 0, grp: 3, seg: 1, lift: 0.8, tip: 1, col: function () { return [222, 150, 138]; } });
      feather(b, { st: FEET, base: [f * 0.050, -0.046, -0.49], ang: f * 0.05, swing: 0, len: 0.13, half: 0.036, flex: 0, grp: 3, seg: detail ? 1 : 3, lift: 0.1, tip: 1, col: function () { return [226, 150, 136]; } });
    }
    var vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(b.v), gl.STATIC_DRAW);
    var ibo = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(b.i), gl.STATIC_DRAW);
    return { vbo: vbo, ibo: ibo, count: b.i.length, verts: b.n };
  }

  /* ---------------- the pose ---------------- */

  var M = new Float32Array(STATIONS * 12);
  var S = new Float32Array(16);

  function put(i, X, Y, Z, px, py, pz) {
    var o = i * 12;
    for (var r = 0; r < 3; r++) {
      M[o + r * 4] = X[r];
      M[o + r * 4 + 1] = Y[r];
      M[o + r * 4 + 2] = Z[r];
    }
    M[o + 3] = px;
    M[o + 7] = py;
    M[o + 11] = pz;
  }

  var vx = [0, 0, 0];
  var vy = [0, 0, 0];
  var vz = [0, 0, 0];

  /** Rotation for pitch (nose up), yaw (nose right) and roll (right side down), about (0, cy, cz), then a move. */
  function putBody(i, pitch, yaw, roll, cy, cz, my, mz) {
    var cp = Math.cos(pitch);
    var sp = Math.sin(pitch);
    var ca = Math.cos(yaw);
    var sa = Math.sin(yaw);
    var cr = Math.cos(roll);
    var sr = Math.sin(roll);
    vz[0] = sa * cp; vz[1] = sp; vz[2] = ca * cp;
    var rx = ca;
    var rz = -sa;
    var ux = -sa * sp;
    var uy = cp;
    var uz = -ca * sp;
    vx[0] = rx * cr - ux * sr; vx[1] = -uy * sr; vx[2] = rz * cr - uz * sr;
    vy[0] = ux * cr + rx * sr; vy[1] = uy * cr; vy[2] = uz * cr + rz * sr;
    put(i, vx, vy, vz, -(vy[0] * cy + vz[0] * cz), cy + my - (vy[1] * cy + vz[1] * cz), cz + mz - (vy[2] * cy + vz[2] * cz));
  }

  /**
   * One wing. `w`: sh (whole wing up), el (extra along the arm), wr (extra at the hand), fold (0 spread
   * .. 1 drawn in), ta / th (twist of arm and hand, leading edge up).
   */
  function putWing(first, mirror, w, pitch, dy) {
    var cp = Math.cos(pitch);
    var sp = Math.sin(pitch);
    var x = 0.095;
    var y = 0.072;
    var z = 0.285;
    for (var i = 0; i < 10; i++) {
      var f = i <= 5 ? i / 5 : 1 + (i - 5) / 4;
      var hand = smooth01((f - 0.80) / 0.42);
      var phi = w.sh + w.el * smooth01(f) + w.wr * smooth01((f - 0.72) / 0.85);
      var psi = (-0.20 - 0.42 * w.fold) * (1 - hand) + (0.30 + 0.16 * Math.max(0, f - 1) + 0.95 * w.fold) * hand;
      var chi = (0.26 + 0.75 * w.fold) * hand;
      var tau = w.ta * (1 - hand) + w.th * hand;
      var cf = Math.cos(phi);
      var sf = Math.sin(phi);
      var cx = Math.cos(chi);
      var sx = Math.sin(chi);
      var ct = Math.cos(tau);
      var st = Math.sin(tau);
      vx[0] = cx * cf; vx[1] = cx * sf; vx[2] = -sx;
      var zx = sx * cf;
      var zy = sx * sf;
      var zz = cx;
      vz[0] = zx * ct - sf * st; vz[1] = zy * ct + cf * st; vz[2] = zz * ct;
      vy[0] = -sf * ct - zx * st; vy[1] = cf * ct - zy * st; vy[2] = -zz * st;
      if (i > 0) {
        var ds = i <= 5 ? 0.122 * (1 - 0.34 * w.fold) : 0.090 * (1 - 0.12 * w.fold);
        x += Math.cos(psi) * cf * ds;
        y += Math.cos(psi) * sf * ds;
        z -= Math.sin(psi) * ds;
      }
      // The body's own pitch and bob carry the wings with them.
      turn(vx, cp, sp);
      turn(vy, cp, sp);
      turn(vz, cp, sp);
      var py = y * cp + z * sp + dy;
      var pz = z * cp - y * sp;
      if (mirror) {
        vx[0] = -vx[0];
        vy[0] = -vy[0];
        vz[0] = -vz[0];
      }
      put(first + i, vx, vy, vz, mirror ? -x : x, py, pz);
    }
  }

  function turn(v, cp, sp) {
    var y = v[1] * cp + v[2] * sp;
    v[2] = v[2] * cp - v[1] * sp;
    v[1] = y;
  }

  var wR = { sh: 0, el: 0, wr: 0, fold: 0, ta: 0, th: 0 };
  var wL = { sh: 0, el: 0, wr: 0, fold: 0, ta: 0, th: 0 };

  /**
   * Work out every station from how the bird is flying. `p`: phase (0 = wings at the top), beat (0
   * gliding .. 1 beating), amp, bank, roll (rate of roll), fast (0..1), climb (-1..1), hover (0..1),
   * look / nod (head turn, radians), t (seconds), seed.
   */
  function pose(p) {
    var b = p.beat;
    var c = Math.cos(p.phase);
    var s = Math.sin(p.phase);
    var down = Math.max(0, s);
    var up = Math.max(0, -s);
    var A = p.amp;
    var t = p.t + p.seed * 7.3;
    // Air is never still: slow, uneven trims, each wing its own, stilled while beating hard.
    var g1 = Math.sin(t * 1.31) * 0.6 + Math.sin(t * 2.17 + 1.1) * 0.4;
    var g2 = Math.sin(t * 1.57 + 2.0) * 0.6 + Math.sin(t * 2.63 + 0.4) * 0.4;
    var calm = 1 - 0.7 * b;
    for (var k = 0; k < 2; k++) {
      var w = k ? wL : wR;
      var g = k ? g2 : g1;
      var out = (k ? 1 : -1) * p.roll;               // + on the wing that is rising
      w.sh = (0.17 - 0.05 * p.fast) * (1 - b) + b * (A * (c * 1.02 + 0.06)) + g * 0.022 * calm + out * 0.05;
      w.el = -0.05 * (1 - b) + b * A * (0.10 * c + 0.10 * s);
      w.wr = (-0.36 - 0.06 * p.fast) * (1 - b) + b * A * (0.42 * down - 0.98 * up) + g * 0.03 * calm;
      w.fold = (0.06 + 0.26 * p.fast - 0.05 * p.climb) * (1 - b) + b * (0.03 + 0.62 * Math.pow(up, 1.3)) - out * 0.06;
      w.ta = (0.055 + g * 0.018) * (1 - b) + b * (-0.10 * down + 0.16 * up) + out * 0.05 + 0.12 * p.hover;
      w.th = (0.02 + g * 0.03) * (1 - b) + b * (-0.30 * down + 0.36 * up) + out * 0.13 + 0.10 * p.hover;
    }
    // The body rides up as the wings go down, a little behind them.
    var bob = -0.075 * A * b * Math.cos(p.phase - 0.45) * 1.5 + 0.008 * g1 * calm;
    var pitch = 0.05 * A * b * s + 0.035 * p.climb + 0.38 * p.hover;
    putWing(0, false, wR, pitch, bob);
    putWing(10, true, wL, pitch, bob);
    putBody(BODY, pitch, 0, 0, 0.03, 0, bob, 0);
    // The head holds still in space while the body moves under it, and stays level through a bank.
    putBody(HEAD, pitch * 0.12 + p.nod, p.look, -p.bank * 0.72, 0.055, 0.44, bob * 0.18 + 0.44 * Math.sin(pitch) * 0.55, -0.02 * p.hover);
    // The tail trims the turn: twisted against the bank, fanned when slow, climbing or turning.
    putBody(TAIL, pitch * 1.05 + 0.03 - 0.10 * p.climb - 0.42 * p.hover + 0.05 * A * b * c, 0, -p.bank * 0.42 - p.roll * 0.22 + 0.03 * g2 * calm, 0.05, -0.46,
      bob - 0.46 * Math.sin(pitch), 0);
    putBody(FEET, pitch + 0.80 * p.hover + 0.02, 0, 0, -0.055, -0.34, bob - 0.34 * Math.sin(pitch) + 0.02 * p.hover, 0);
    // Swing (the hand's feathers close up as it folds), bend under load, flutter, pale underside.
    var load = 0.16 * (1 - b) + b * A * (0.95 * down - 0.42 * up);
    for (var q = 0; q < 2; q++) {
      var W = q ? wL : wR;
      S[q * 4] = -0.86 * clamp(W.fold, 0, 1);
      S[q * 4 + 1] = load + (q ? 1 : -1) * p.roll * 0.10;
      S[q * 4 + 2] = 0.010 * (0.4 + 0.6 * p.fast + 0.6 * b) * Math.sin(t * 31 + q * 2);
      S[q * 4 + 3] = 1;
    }
    S[8] = clamp(0.22 + 0.55 * p.hover + 0.45 * Math.max(0, p.climb) + 0.5 * Math.abs(p.bank) - 0.12 * p.fast + 0.12 * b, 0.05, 1.0);
    S[9] = 0.2;
    S[10] = 0.006 * Math.sin(t * 23);
    S[11] = 0.6;
    S[12] = 0; S[13] = 1; S[14] = 0; S[15] = 0;
  }

  /* ---------------- drawing ---------------- */

  function loadTex() {
    tex = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([160, 90, 128, 255]));
    var img = new Image();
    var mine = tex;
    img.onload = function () {
      gl.bindTexture(gl.TEXTURE_2D, mine);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, img);
      gl.generateMipmap(gl.TEXTURE_2D);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    };
    img.src = TEX_BIRD;
  }

  function init() {
    gl = R3.gl;
    prog = R3.program(VS.replace('FOG', R3.fogGlsl), FS, ['aL', 'aB', 'aN', 'aT', 'aC'],
      ['uM[0]', 'uS[0]', 'uBX', 'uBY', 'uBZ', 'uVP', 'uTex', 'uSunD', 'uSunCol', 'uSky', 'uGnd', 'uTint', 'uGhost', 'uAlpha'].concat(R3.fogUniforms));
    meshes = [build(0), build(1)];
    loadTex();
  }

  /** Once a frame, before the first draw. */
  function begin(vp, setFog) {
    R3.use(prog);
    var u = prog.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    gl.uniform3f(u.uSunCol, light.sunCol[0] * light.sunCol[0] * 1.05, light.sunCol[1] * light.sunCol[1] * 1.05, light.sunCol[2] * light.sunCol[2] * 1.05);
    gl.uniform3f(u.uSky, light.sky[0] * light.sky[0] * 1.9, light.sky[1] * light.sky[1] * 1.9, light.sky[2] * light.sky[2] * 1.9);
    // White feathers over a brown hillside still read white, so the bounce keeps only half its colour.
    var ge = (light.gnd[0] * light.gnd[0] + light.gnd[1] * light.gnd[1] + light.gnd[2] * light.gnd[2]) / 3 + 0.05;
    gl.uniform3f(u.uGnd, light.gnd[0] * light.gnd[0] * 0.5 + ge * 1.72, light.gnd[1] * light.gnd[1] * 0.5 + ge * 1.75, light.gnd[2] * light.gnd[2] * 0.5 + ge * 1.80);
    gl.uniform3fv(u.uSunD, light.sun);
    gl.uniform1i(u.uTex, 0);
    setFog(prog);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.enable(gl.DEPTH_TEST);
    gl.depthMask(true);
    gl.disable(gl.CULL_FACE);
    gl.disable(gl.BLEND);
  }

  var PLAIN = { tint: [1, 1, 1, 0], ghost: [0, 0, 0, 0], alpha: 1 };

  /** The bird last posed, at (x, y, z) from the camera. */
  function draw(x, y, z, F, U, R, sc, detail, look) {
    var u = prog.u;
    var k = look || PLAIN;
    var m = meshes[detail];
    gl.uniform4fv(u['uM[0]'], M);
    gl.uniform4fv(u['uS[0]'], S);
    gl.uniform4f(u.uBX, R[0] * sc, R[1] * sc, R[2] * sc, x);
    gl.uniform4f(u.uBY, U[0] * sc, U[1] * sc, U[2] * sc, y);
    gl.uniform4f(u.uBZ, F[0] * sc, F[1] * sc, F[2] * sc, z);
    gl.uniform4fv(u.uTint, k.tint);
    gl.uniform4fv(u.uGhost, k.ghost);
    gl.uniform1f(u.uAlpha, k.alpha);
    gl.bindBuffer(gl.ARRAY_BUFFER, m.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, m.ibo);
    for (var i = 0; i < 5; i++) {
      gl.vertexAttribPointer(i, 4, gl.FLOAT, false, 80, i * 16);
    }
    gl.drawElements(gl.TRIANGLES, m.count, gl.UNSIGNED_SHORT, 0);
    return m.count / 3;
  }

  var REACH = [[4, 0, 0.40], [4, 0, -0.62], [9, 0.55, -0.42], [9, 0.15, -0.74], [6, 0.2, 0.15]];
  var FIXED = [[0, 0.12, 1.06], [0.30, 0.10, -1.0], [-0.30, 0.10, -1.0], [0, -0.32, -0.45], [0, 0.34, 0.2], [0, -0.26, 0.1], [0, 0.0, -1.05]];

  /** Points that box in the bird as posed, from the camera, into `out`; returns how many. */
  function bounds(out, x, y, z, F, U, R, sc) {
    var n = 0;
    for (var i = 0; i < 17; i++) {
      var lx;
      var ly;
      var lz;
      if (i < 10) {
        var r = REACH[i % 5];
        var o = (r[0] + (i < 5 ? 0 : 10)) * 12;
        lx = M[o] * r[1] + M[o + 2] * r[2] + M[o + 3];
        ly = M[o + 4] * r[1] + M[o + 6] * r[2] + M[o + 7];
        lz = M[o + 8] * r[1] + M[o + 10] * r[2] + M[o + 11];
        ly += S[i < 5 ? 1 : 5] * 0.33 * (r[0] > 7 ? 1 : 0.3);
      } else {
        lx = FIXED[i - 10][0];
        ly = FIXED[i - 10][1];
        lz = FIXED[i - 10][2];
      }
      out[n * 3] = x + (R[0] * lx + U[0] * ly + F[0] * lz) * sc;
      out[n * 3 + 1] = y + (R[1] * lx + U[1] * ly + F[1] * lz) * sc;
      out[n * 3 + 2] = z + (R[2] * lx + U[2] * ly + F[2] * lz) * sc;
      n++;
    }
    return n;
  }

  return { init: init, begin: begin, pose: pose, draw: draw, bounds: bounds, meshes: function () { return meshes; }, program: function () { return prog; } };
})();
