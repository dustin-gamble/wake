'use strict';

/**
 * Light, sky and the far country. The light follows the rowing clock and the weather exactly as the game
 * works them out (day minute, cloud, rain, mist): this file only says what each of them looks like.
 */

/* ---------------- light ---------------- */

// By day minute, the game's own keyframes. el: the sun's height (degrees; below 0 it is the moon's turn), az: how far it stands
// to the left (-) or right (+) of up-river. zen, mid, fogA and fogB are the sky overhead, half way, and at the horizon away from
// and toward the sun; hi: high cloud.
var MOODS = [
  { m: 0, el: 13, az: -48, sun: [1.02, 0.84, 0.62], sky: [0.38, 0.45, 0.58], gnd: [0.26, 0.24, 0.20], zen: [0.13, 0.32, 0.66], mid: [0.44, 0.63, 0.86], fogA: [0.66, 0.77, 0.88], fogB: [0.95, 0.84, 0.68], glow: [1.0, 0.78, 0.50], hi: [1.0, 0.96, 0.90] },
  { m: 14, el: 44, az: -26, sun: [1.02, 0.96, 0.84], sky: [0.40, 0.48, 0.60], gnd: [0.27, 0.27, 0.21], zen: [0.11, 0.31, 0.68], mid: [0.36, 0.60, 0.88], fogA: [0.70, 0.82, 0.92], fogB: [0.93, 0.93, 0.88], glow: [1.0, 0.92, 0.74], hi: [0.99, 0.99, 0.99] },
  { m: 28, el: 14, az: 30, sun: [1.08, 0.76, 0.44], sky: [0.36, 0.40, 0.54], gnd: [0.28, 0.22, 0.16], zen: [0.12, 0.26, 0.58], mid: [0.44, 0.54, 0.74], fogA: [0.74, 0.73, 0.77], fogB: [1.0, 0.78, 0.48], glow: [1.0, 0.64, 0.30], hi: [1.0, 0.84, 0.66] },
  { m: 38, el: 3.6, az: 24, sun: [1.06, 0.52, 0.27], sky: [0.34, 0.32, 0.47], gnd: [0.22, 0.17, 0.15], zen: [0.09, 0.16, 0.42], mid: [0.42, 0.36, 0.58], fogA: [0.66, 0.46, 0.58], fogB: [1.0, 0.62, 0.26], glow: [1.0, 0.44, 0.17], hi: [1.0, 0.52, 0.44] },
  { m: 44, el: -3, az: 20, sun: [0.30, 0.18, 0.20], sky: [0.24, 0.25, 0.41], gnd: [0.10, 0.10, 0.14], zen: [0.05, 0.08, 0.26], mid: [0.20, 0.20, 0.42], fogA: [0.33, 0.30, 0.48], fogB: [0.86, 0.42, 0.34], glow: [0.7, 0.30, 0.20], hi: [0.56, 0.32, 0.42] },
  { m: 50, el: 34, az: -20, sun: [0.33, 0.42, 0.58], sky: [0.160, 0.210, 0.345], gnd: [0.055, 0.068, 0.110], zen: [0.014, 0.026, 0.080], mid: [0.040, 0.070, 0.160], fogA: [0.075, 0.115, 0.205], fogB: [0.16, 0.21, 0.32], glow: [0.20, 0.25, 0.36], hi: [0.15, 0.20, 0.32] },
  { m: 55.5, el: 22, az: 4, sun: [0.20, 0.25, 0.38], sky: [0.16, 0.19, 0.31], gnd: [0.05, 0.06, 0.09], zen: [0.03, 0.055, 0.17], mid: [0.12, 0.14, 0.28], fogA: [0.22, 0.24, 0.36], fogB: [0.56, 0.36, 0.38], glow: [0.4, 0.26, 0.26], hi: [0.34, 0.28, 0.40] },
  { m: 57.6, el: 2.6, az: -54, sun: [0.98, 0.56, 0.42], sky: [0.34, 0.35, 0.50], gnd: [0.19, 0.17, 0.17], zen: [0.12, 0.21, 0.48], mid: [0.48, 0.48, 0.68], fogA: [0.70, 0.60, 0.70], fogB: [1.0, 0.68, 0.48], glow: [1.0, 0.54, 0.34], hi: [1.0, 0.68, 0.62] },
  { m: 60, el: 13, az: -48 }
];
MOODS[8] = Object.assign({}, MOODS[0], { m: 60 });
var LIGHTS = ['sun', 'sky', 'gnd', 'zen', 'mid', 'fogA', 'fogB', 'glow', 'hi'];
var GREY = [0.50, 0.55, 0.61];
var RAINY = [0.40, 0.45, 0.50];
var lum = { sun: [0, 0, 0], sky: [0, 0, 0], gnd: [0, 0, 0], zen: [0, 0, 0], mid: [0, 0, 0], fogA: [0, 0, 0], fogB: [0, 0, 0], glow: [0, 0, 0], hi: [0, 0, 0],
  dark: 0, night: 0, low: 0, el: 20, cover: 0, shade: [0, 0, 1 / 900, 0.6], cloudL: [0, 0, 0], cloudA: [0, 0, 0], midS: [0, 0, 0], hiA: [0, 0, 0], hiB: [0, 0, 0], bankL: [0, 0, 0], bankS: [0, 0, 0],
  foam: [0, 0, 0], wind: 1, valley: 0, sunAz: 0, disc: 1, moon: 0, wsky: [0, 0, 0] };

function mix3(o, a, b, t) {
  o[0] = a[0] + (b[0] - a[0]) * t;
  o[1] = a[1] + (b[1] - a[1]) * t;
  o[2] = a[2] + (b[2] - a[2]) * t;
}

/** m: day minute 0..60. valley: the way the river runs, radians, slow. */
function stepLight(m, cloud, rain, mist, valley) {
  var i = 0;
  while (i < MOODS.length - 2 && m >= MOODS[i + 1].m) {
    i++;
  }
  var a = MOODS[i];
  var b = MOODS[i + 1];
  var t = clamp((m - a.m) / (b.m - a.m), 0, 1);
  var e = smooth01(t);
  for (var k = 0; k < LIGHTS.length; k++) {
    mix3(lum[LIGHTS[k]], a[LIGHTS[k]], b[LIGHTS[k]], e);
  }
  // Sun and moon change over below the hills, when neither lights anything.
  var moon = m > 45 && m < 56.6;
  var el;
  var az;
  if (moon) {
    var q = clamp((m - 45) / 11.6, 0, 1);
    el = 6 + 13 * Math.sin(Math.PI * clamp(q * 0.86 + 0.10, 0, 1));
    az = -34 + 46 * q;
    var up = smoothstep(45, 47.5, m) * smoothstep(56.6, 55, m);
    for (k = 0; k < 3; k++) {
      lum.sun[k] *= up;
    }
  } else {
    el = lerp(a.el, b.el, t);
    az = lerp(a.az, b.az, t);
    if (m >= 56.6) {
      el = lerp(-3, 13, (m - 56.6) / 3.4);
      az = -56 + 8 * (m - 56.6) / 3.4;
    } else if (m > 44) {
      el = -3 - 3 * (m - 44);
      az = 20;
    }
  }
  if (season === 3 && !moon) {
    el = Math.min(el, el * 0.42 + 6);          // a winter sun never gets high
  }
  lum.moon = moon ? 1 : 0;
  lum.el = el;
  lum.night = smoothstep(43, 47, m) * smoothstep(57.4, 55.4, m);
  lum.dark = smoothstep(37, 46, m) * smoothstep(58.4, 55.8, m);
  lum.low = moon ? 0.3 : smooth01((26 - el) / 20) * (1 - lum.night);
  lum.valley = valley;
  var A = valley + az * Math.PI / 180;
  var er = Math.max(el, 1.2) * Math.PI / 180;
  light.sun[0] = Math.sin(A) * Math.cos(er);
  light.sun[1] = Math.sin(er);
  light.sun[2] = -Math.cos(A) * Math.cos(er);
  lum.disc = smoothstep(-3.5, -0.5, el);
  if (season === 3) {
    // Snow throws light back up.
    mix3(lum.gnd, lum.gnd, lum.sky, 0.62);
    for (k = 0; k < 3; k++) {
      lum.gnd[k] += lum.sun[k] * 0.10;
    }
  }
  // Cloud: past a third of the sky it closes to a lid.
  var lid = smoothstep(0.30, 0.95, cloud);
  lum.cover = cloud;
  var bright = 0.30 + 0.70 * (1 - lum.night) * (1 - 0.45 * lum.dark);
  for (k = 0; k < 3; k++) {
    var g = lerp(GREY[k], RAINY[k], rain) * bright * (lum.night > 0.5 ? 0.42 : 1);
    lum.zen[k] = lerp(lum.zen[k], g * 0.80, lid * 0.92);
    lum.mid[k] = lerp(lum.mid[k], g * 1.04, lid * 0.90);
    lum.fogA[k] = lerp(lum.fogA[k], g * 1.10, lid * 0.86);
    lum.fogB[k] = lerp(lum.fogB[k], g * 1.17, lid * 0.84);
    lum.hi[k] = lerp(lum.hi[k], g, lid);
    lum.glow[k] *= 1 - 0.88 * lid;
    lum.sky[k] = lerp(lum.sky[k], g * 1.05, lid * 0.65);
    lum.sun[k] *= 1 - 0.80 * lid - 0.10 * rain;
  }
  mix3(light.sunCol, lum.sun, lum.sun, 0);
  mix3(light.sky, lum.sky, lum.sky, 0);
  mix3(light.gnd, lum.gnd, lum.gnd, 0);
  mix3(light.zen, lum.zen, lum.zen, 0);
  mix3(light.fogA, lum.fogA, lum.fogA, 0);
  mix3(light.fogB, lum.fogB, lum.fogB, 0);
  light.glow = clamp(Math.max(smooth01((15 - (moon ? -5 : el)) / 14), lum.dark, lid * 0.5), 0, 1);
  light.fog[0] = lerp(50, 15, Math.max(rain * 0.7, lid * 0.2));
  light.fog[1] = 1 / lerp(lerp(4900, 3200, lid), 1250, rain);
  light.fog[2] = 0.97;
  for (k = 0; k < 3; k++) {
    var S = lum.sun[k];
    var K = lum.sky[k];
    lum.cloudL[k] = S * (0.80 + 0.12 * lum.low);
    lum.cloudA[k] = K * 0.50 + lum.mid[k] * 0.36 + 0.015 * bright;
    lum.midS[k] = lerp(lum.mid[k], lum.fogB[k] * [0.98, 0.72, 1.5][k], 0.62 * smooth01((9 - el) / 7) * (1 - lid) * (moon ? 0 : 1) * (1 - lum.night));
    lum.hiA[k] = lum.hi[k] * 0.94;
    lum.hiB[k] = Math.min(1, lum.hi[k] * 0.45 + lum.fogB[k] * 0.85);
    lum.bankL[k] = S * 0.55 + K * 0.62;
    lum.bankS[k] = K * 0.72 + lum.mid[k] * 0.20;
    lum.foam[k] = Math.min(1.05, S * 0.46 + K * 1.12 + 0.02);
    lum.wsky[k] = lerp(lum.mid[k], lum.zen[k], 0.35);
  }
  // Broken water scatters the whole sky, so it takes only a part of a low sun's colour.
  var pale = 0.30 * lum.foam[0] + 0.55 * lum.foam[1] + 0.15 * lum.foam[2];
  for (k = 0; k < 3; k++) {
    lum.foam[k] = lerp(lum.foam[k], pale * 1.04, 0.42);
  }
  lum.shade[3] = 0.62 * (1 - lid) * (1 - lum.night);
  lum.wind = 0.75 + 0.35 * cloud + 0.5 * rain;
  // Mist lies on the water: thick when the weather says so, a breath of it at dawn, at night and on winter mornings.
  var breath = Math.max(0.40 * smoothstep(55, 58, m), 0.40 * smoothstep(9, 0, m), 0.22 * lum.night) * (season === 3 ? 1.25 : season === 1 ? 0.7 : 1);
  var F = fogView;
  var am = Math.max(mist * 0.96, breath * (1 - rain));
  F.amount = am;
  F.top = lerp(2.2, 26, mist);
  F.density = lerp(0.0042, 0.0125, mist);
  for (k = 0; k < 3; k++) {
    F.up[k] = Math.min(1, lerp(lum.fogA[k], lum.fogB[k], 0.35) * 1.02 + lum.sun[k] * 0.05);
    F.dn[k] = lerp(lum.fogA[k], lum.fogB[k], 0.12) * 0.90;
  }
}

/* ---------------- the sky ---------------- */

var Sky = (function () {
  var dome = null;
  var stars = null;
  var disc = null;
  var moon6 = null;
  var cards = null;
  var ink32 = null;
  var bank = [];
  var drift = 0;
  var CELL = [
    [6, 20, 124, 123, 2.29, 0.94, 0.92], [137, 33, 251, 122, 2.56, 0.89, 0.90], [0, 143, 64, 251, 1.19, 0.90, 0.92], [64, 135, 128, 250, 1.11, 0.91, 0.93],
    [133, 154, 189, 189, 3.20, 0.92, 0.87], [197, 159, 253, 189, 3.73, 0.89, 0.85], [133, 199, 188, 252, 2.08, 0.75, 0.84], [194, 202, 223, 253, 1.14, 0.69, 0.76],
    [224, 192, 255, 255, 1, 1, 1]
  ];
  var WISP = 6;
  var PUFF = 7;
  var GLOW = 8;

  var SKY_VS = VS_HP + 'attribute vec3 aDir;\nattribute vec3 aUV;\nuniform mat4 uVP;\nuniform vec3 uZen;\nuniform vec3 uMid;\nuniform vec3 uMidS;\nuniform vec3 uGlowC;\n'
    + 'uniform vec3 uHiC;\nuniform vec3 uHiS;\nuniform vec3 uBankL;\nuniform vec3 uBankS;\nuniform float uDrift;\n' + 'FOG_HERE'
    + 'varying vec3 vCol;\nvarying vec3 vHi;\nvarying vec3 vBl;\nvarying vec3 vBs;\nvarying vec4 vMurk;\nvarying HP vec2 vUV;\nvarying float vBank;\n'
    + 'void main() {\n  vec3 d = aDir;\n  vBank = aUV.z;\n  gl_Position = (uVP * vec4(d * 50.0, 1.0)).xyww;\n  float up = max(d.y, 0.0);\n'
    + '  float s = max(dot(d, uSun), 0.0);\n  float s2 = s * s;\n  float s6 = s2 * s2 * s2;\n  vec3 h = fogClear(d);\n  float w = 0.5 + 0.5 * dot(d, uSun);\n  float w2 = w * w;\n'
    + '  vec3 c = mix(h, mix(uMid, uMidS, w2 * w), 1.0 - exp(-up * 7.0));\n  c = mix(c, uZen, 1.0 - exp(-up * 1.9));\n'
    + '  c += uGlowC * (s6 * s6 * 0.20 + s2 * s2 * 0.07) * (1.0 - up * 0.5);\n  vCol = c;\n  vHi = mix(uHiC, uHiS, w2 * (0.8 + 0.2 * s6));\n'
    + '  vBl = mix(uBankL, h, 0.40) + uGlowC * s6 * 0.2;\n  vBs = mix(uBankS, h, 0.55);\n  vUV = vec2(aUV.x + uDrift, aUV.y);\n  vMurk = vec4(0.0);\n'
    + '  if (uFogL.z > 0.001) {\n    float t = d.y > 0.004 ? exp(-uFogL.y * max(uFogL.x, 0.0) / d.y) : 0.0;\n    vMurk = vec4(fogIn(d), (1.0 - t) * uFogL.z);\n  }\n}\n';
  var SKY_FS = FS_HP + 'uniform sampler2D uTex;\nuniform vec4 fA;\nvarying vec3 vCol;\nvarying vec3 vHi;\nvarying vec3 vBl;\nvarying vec3 vBs;\nvarying vec4 vMurk;\nvarying HP vec2 vUV;\nvarying float vBank;\n'
    + 'void main() {\n  vec3 t = texture2D(uTex, vUV).rgb;\n  vec3 c = mix(vCol, vHi, clamp(dot(t, fA.xyz), 0.0, 1.0) * (1.0 - vBank));\n'
    + '  c = mix(c, mix(vBs, vBl, t.r), t.g * fA.w * vBank);\n  gl_FragColor = vec4(mix(c, vMurk.rgb, vMurk.a), 1.0);\n}\n';

  var CARD_VS = VS_HP + 'attribute vec3 aPos;\nattribute vec4 aT;\nattribute vec4 aCol;\nuniform mat4 uVP;\nuniform vec3 uLit;\nuniform vec3 uAmb;\nuniform vec3 uGlowC;\nFOG_HERE'
    + 'varying HP vec2 vUV;\nvarying vec4 vLit;\nvarying vec3 vAmb;\nvarying vec4 vFog;\nvarying vec4 vRim;\n'
    + 'void main() {\n  gl_Position = uVP * vec4(aPos, 1.0);\n  vUV = aT.xy * 0.99609375;\n  vec3 v = normalize(aPos);\n  float s = max(dot(v, uSun), 0.0);\n  float s4 = s * s * s * s;\n'
    + '  if (aT.z > 0.5) {\n    vLit = vec4(0.0, 0.0, 0.0, aCol.a);\n    vAmb = aCol.rgb;\n    vRim = vec4(0.0);\n    vFog = vec4(0.0);\n  } else {\n'
    + '    vLit = vec4(uLit * aCol.rgb, aCol.a);\n    vAmb = uAmb * aCol.rgb;\n    vRim = vec4(uGlowC * (s4 * s4 * 0.9 + s4 * 0.25), 1.0);\n    vFog = vec4(fogClear(v), aT.w);\n  }\n}\n';
  var CARD_FS = FS_HP + 'uniform sampler2D uTex;\nuniform float fLow;\nvarying HP vec2 vUV;\nvarying vec4 vLit;\nvarying vec3 vAmb;\nvarying vec4 vFog;\nvarying vec4 vRim;\n'
    + 'void main() {\n  vec4 t = texture2D(uTex, vUV);\n  vec3 c = vLit.rgb * (0.08 + 0.92 * mix(t.r, t.g, fLow)) + vAmb * t.b;\n  c += vRim.rgb * (0.10 + 0.25 * (1.0 - t.a));\n'
    + '  c = mix(c, vFog.rgb, vFog.a);\n  float a = t.a * vLit.a;\n  gl_FragColor = vec4(c * a, a * vRim.a);\n}\n';

  function buildDome() {
    var LOW = 0.081;
    var ys = [-0.25, -0.03, 0, 0.02, 0.05, LOW, LOW, 0.11, 0.15, 0.20, 0.27, 0.36, 0.47, 0.60, 0.78, 0.93, 1.0];
    var seg = 48;
    var f = [];
    var idx = [];
    for (var r = 0; r < ys.length; r++) {
      var rad = Math.sqrt(Math.max(0, 1 - ys[r] * ys[r]));
      var strip = r <= 5;
      var v = strip ? (0.5 + 39 * clamp(ys[r] / LOW, 0, 1)) / 256 : (44 + 212 * clamp((ys[r] / 0.6 - LOW / 0.6) / (1 - LOW / 0.6), 0.002, 0.996)) / 256;
      for (var s = 0; s <= seg; s++) {
        var a = (s / seg) * Math.PI * 2;
        f.push(Math.cos(a) * rad, ys[r], Math.sin(a) * rad, (s / seg) * 2, v, strip ? 1 : 0);
      }
    }
    for (r = 0; r < ys.length - 1; r++) {
      if (r === 5) {
        continue;
      }
      for (s = 0; s < seg; s++) {
        var i0 = r * (seg + 1) + s;
        var i1 = i0 + seg + 1;
        idx.push(i0, i1, i0 + 1, i0 + 1, i1, i1 + 1);
      }
    }
    var m = { vbo: gl.createBuffer(), ibo: gl.createBuffer(), n: idx.length };
    gl.bindBuffer(gl.ARRAY_BUFFER, m.vbo);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(f), gl.STATIC_DRAW);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, m.ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(idx), gl.STATIC_DRAW);
    return m;
  }

  /** The clouds of a day: where they stand and how thick the sky must be before each one shows. */
  function planClouds() {
    var rng = seeded(4711);
    bank = [];
    for (var i = 0; i < 34; i++) {
      var far = rng();
      var low = i % 3 === 0;
      bank.push({ az: (i + 0.8 * rng()) / 34 * Math.PI * 2, el: low ? 0.045 + 0.05 * rng() : 0.10 + 0.40 * Math.pow(rng(), 1.4), w: low ? 0.24 + 0.30 * rng() : 0.16 + 0.30 * rng(), cell: low ? (rng() < 0.6 ? 4 : 5) : [0, 1, 0, 1, 2, 3, 4, 5][Math.floor(rng() * 8)],
        need: i % 4 === 0 ? 0 : i % 4 === 1 ? 0.02 + 0.10 * rng() : 0.25 + 0.5 * rng(), a: 0.80 + 0.2 * rng(), v: 0.6 + 0.8 * rng(), far: far });
      // The two towers are as tall as they are wide: at the others' width one would fill the sky.
      if (bank[i].cell === 2 || bank[i].cell === 3) {
        bank[i].w *= 0.45;
      }
    }
  }

  function init() {
    var F = R3.FOG_U;
    var put = function (s) { return s.replace('FOG_HERE', R3.FOG_GLSL); };
    P.sky = R3.program(put(SKY_VS), SKY_FS, ['aDir', 'aUV'], ['uVP', 'uZen', 'uMid', 'uMidS', 'uGlowC', 'uHiC', 'uHiS', 'uBankL', 'uBankS', 'uDrift', 'uTex', 'fA'].concat(F));
    P.cloud = R3.program(put(CARD_VS), CARD_FS, ['aPos', 'aT', 'aCol'], ['uVP', 'uLit', 'uAmb', 'uGlowC', 'uTex', 'fLow'].concat(F));
    dome = buildDome();
    cards = new R3.DynBuffer(420);
    disc = new R3.DynBuffer(6);
    ink32 = new Uint32Array(cards.mb.buf);
    planClouds();
    buildStars();
  }

  var starN = 0;
  function buildStars() {
    var rng = seeded(99);
    var b = new R3.DynBuffer(2400);
    var mb = b.mb;
    for (var i = 0; i < 330; i++) {
      var y = 0.03 + 0.95 * Math.pow(rng(), 0.8);
      var a = rng() * Math.PI * 2;
      // A band of them thick across the sky.
      if (i > 190) {
        var q = (rng() - 0.5) * 0.24 + (rng() - 0.5) * 0.24;
        var t = rng() * Math.PI;
        y = Math.abs(Math.sin(t) * 0.86 + q * 0.4);
        a = Math.atan2(Math.sin(t) * 0.5 + q, Math.cos(t)) + 0.7;
      }
      var r = Math.sqrt(Math.max(0, 1 - y * y));
      var D = 5000;
      var x = Math.cos(a) * r * D;
      var z = Math.sin(a) * r * D;
      var big = Math.pow(rng(), 5);
      var s = 7 + 17 * big;
      var al = 90 + 165 * Math.pow(rng(), 1.6);
      var warm = rng();
      var c = warm < 0.2 ? [255, 214, 176] : warm < 0.5 ? [190, 212, 255] : [255, 255, 255];
      var rx = -z / D / (r || 1) * s;
      var rz = x / D / (r || 1) * s;
      var P4 = [[-1, -1], [1, -1], [1, 1], [-1, -1], [1, 1], [-1, 1]];
      for (var k = 0; k < 6; k++) {
        b.fxVert(x + rx * P4[k][0], y * D + s * P4[k][1], z + rz * P4[k][0], (P4[k][0] > 0 ? THINGS.spark[2] : THINGS.spark[0]) * 255, (P4[k][1] > 0 ? THINGS.spark[1] : THINGS.spark[3]) * 255, c[0], c[1], c[2], al);
      }
    }
    starN = mb.nv;
    stars = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, stars);
    // Room for the moon after them: the two are one draw.
    gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(mb.buf, 0, (mb.nv + 6) * 20), gl.DYNAMIC_DRAW);
    moon6 = new Uint8Array(disc.mb.buf, 0, 120);
  }

  /** One card facing the camera, upright; the last five are bytes (haze 0..255 in fog). */
  function face(x, y, z, hw, hh, cell, kind, r, gg, bb, al, haze) {
    var mb = cards.mb;
    var i = mb.nv;
    if (i + 6 > mb.maxVerts) {
      return;
    }
    mb.nv = i + 6;
    var f = mb.f;
    var h2 = x * x + z * z;
    var fl = Math.sqrt(h2) || 1;
    var d = Math.sqrt(h2 + y * y) || 1;
    var rx = -z / fl * hw;
    var rz = x / fl * hw;
    var lean = y / d * hh / fl;
    var C = CELL[cell];
    var ink = ((al << 24) | (bb << 16) | (gg << 8) | r) >>> 0;
    var tail = ((haze << 24) | (kind << 16)) >>> 0;
    var o = i * 5;
    for (var k = 0; k < 6; k++, o += 5) {
      var sx = k === 0 || k === 3 || k === 5 ? -1 : 1;
      var sy = k === 0 || k === 1 || k === 3 ? -1 : 1;
      f[o] = x + rx * sx - x * lean * sy;
      f[o + 1] = y + fl / d * hh * sy;
      f[o + 2] = z + rz * sx - z * lean * sy;
      ink32[o + 3] = (tail | ((sy < 0 ? C[3] : C[1]) << 8) | (sx < 0 ? C[0] : C[2])) >>> 0;
      ink32[o + 4] = ink;
    }
  }

  /** The moon's own face, for the pass that draws the stars. */
  function layMoon() {
    var mb = disc.mb;
    var s = light.sun;
    var D = 5000;
    var l0 = Math.sqrt(s[0] * s[0] + s[2] * s[2]) || 1;
    var R = 122;
    var Q = R * l0 * 0.88;           // (the lens draws things out toward the top of the picture)
    var l = l0;
    var C = THINGS.moon;
    mb.nv = 0;
    for (var k = 0; k < 6; k++) {
      var sx = k === 0 || k === 3 || k === 5 ? -1 : 1;
      var sy = k === 0 || k === 1 || k === 3 ? -1 : 1;
      disc.fxVert(s[0] * D - s[2] / l * R * sx - s[0] * s[1] / l * R * sy, s[1] * D + Q * sy, s[2] * D + s[0] / l * R * sx - s[2] * s[1] / l * R * sy, sx < 0 ? C[0] * 255 + 1.5 : C[2] * 255 - 0.5, sy < 0 ? C[3] * 255 - 0.5 : C[1] * 255 + 1, 218, 216, 204, 255);
    }
    gl.bindBuffer(gl.ARRAY_BUFFER, stars);
    gl.bufferSubData(gl.ARRAY_BUFFER, starN * 20, moon6);
  }

  function step(dt) {
    drift += dt * lum.wind;
    lum.shade[0] = (cam.x / 900 - drift * 0.0035) % 1;
    lum.shade[1] = (cam.z / 900 - drift * 0.0016) % 1;
  }

  /** Clouds and the sun's glow for this frame, once for the view and its mirror. */
  function lay() {
    cards.mb.nv = 0;
    var s = light.sun;
    var D = 7000;
    var lid = smoothstep(0.30, 0.95, lum.cover);
    var clear = (1 - lid) * (1 - fogView.amount * smoothstep(3, 20, fogView.top) * 0.85) * lum.disc;
    var g = lum.glow;
    if (!lum.moon && clear > 0.02) {
      face(s[0] * D, s[1] * D, s[2] * D, 2500, 2500, GLOW, 255, g[0] * 255, g[1] * 255, g[2] * 235, Math.round(70 * clear), 0);
      face(s[0] * D, s[1] * D, s[2] * D, 430, 430, GLOW, 255, 255, 238, 208, Math.round(255 * clear), 0);
    } else if (lum.moon) {
      face(s[0] * D, s[1] * D, s[2] * D, 1500, 1500, GLOW, 255, 74, 92, 130, Math.round(120 * (1 - 0.8 * lid)), 0);
    }
    for (var i = 0; i < bank.length; i++) {
      var K = bank[i];
      var show = smoothstep(K.need - 0.06, K.need + 0.10, lum.cover + 0.04) * K.a;
      if (show < 0.02) {
        continue;
      }
      var az = K.az + drift * 0.00055 * K.v;
      var R = lerp(6800, 4200, K.el / 0.5);
      var w = K.w * R * (1 + 0.7 * lid);
      var h = Math.max(w / CELL[K.cell][4] * CELL[K.cell][5] / CELL[K.cell][6], 1);
      var y = K.el * R;
      var tone = 255 - 60 * lid;
      face(Math.sin(az) * R, y, -Math.cos(az) * R, w * 0.5, h * 0.5, K.cell, 0, tone, tone, tone, Math.round(255 * show * (lum.night > 0.5 ? 0.8 : 1)), Math.round(255 * clamp(0.62 - K.el * 2.2, 0.06, 0.55)));
    }
    cards.flush();
  }

  /** mirror: the river's picture of it, upside down. */
  function draw(vp) {
    gl.disable(gl.CULL_FACE);
    gl.depthFunc(gl.LEQUAL);
    var pr = R3.use(P.sky);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    setFog(pr);
    gl.uniform3fv(u.uZen, lum.zen);
    gl.uniform3fv(u.uMid, lum.mid);
    gl.uniform3fv(u.uMidS, lum.midS);
    gl.uniform3fv(u.uGlowC, lum.glow);
    gl.uniform3fv(u.uHiC, lum.hiA);
    gl.uniform3fv(u.uHiS, lum.hiB);
    gl.uniform3fv(u.uBankL, lum.bankL);
    gl.uniform3fv(u.uBankS, lum.bankS);
    gl.uniform1f(u.uDrift, (drift * 0.0001) % 1);
    var lid = smoothstep(0.30, 0.95, lum.cover);
    gl.uniform4f(u.fA, 0.55 * (1 - lid), 0.22 * (1 - lid), 0.10 + 0.55 * lid, 0.72 * (1 - 0.6 * lid));
    bindTex(0, Tex.sky, u.uTex);
    gl.bindBuffer(gl.ARRAY_BUFFER, dome.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, dome.ibo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 24, 0);
    gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 24, 12);
    drawIdx(0, dome.n);
  }

  /** After everything solid: stars, moon, clouds. Hidden by the hills, so the depth test stays on. */
  function drawClouds(vp, mirror) {
    gl.disable(gl.CULL_FACE);
    gl.enable(gl.BLEND);
    gl.depthMask(false);
    var lid = smoothstep(0.30, 0.95, lum.cover);
    var st = lum.night * (1 - lid);
    if (st > 0.03 && !mirror) {
      gl.blendFunc(gl.SRC_ALPHA, gl.ONE);
      var fx = R3.use(R3.progs.fx);
      gl.uniformMatrix4fv(fx.u.uVP, false, vp);
      setFog(fx);
      gl.uniform3f(fx.u.uFog, 0, 0, 1 - st);
      gl.uniform4f(fx.u.uFogL, 0, 0, 0, 0);
      bindTex(0, Tex.things, fx.u.uTex);
      if (lum.moon) {
        layMoon();
      }
      gl.bindBuffer(gl.ARRAY_BUFFER, stars);
      R3.bindFx();
      gl.drawArrays(gl.TRIANGLES, 0, starN + (lum.moon ? 6 : 0));
      frameStats.draws++;
    }
    if (cards.mb.nv) {
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      var pr = R3.use(P.cloud);
      var u = pr.u;
      gl.uniformMatrix4fv(u.uVP, false, vp);
      setFog(pr);
      gl.uniform3fv(u.uLit, lum.cloudL);
      gl.uniform3fv(u.uAmb, lum.cloudA);
      gl.uniform3fv(u.uGlowC, lum.glow);
      gl.uniform1f(u.fLow, lum.low);
      bindTex(0, Tex.clouds, u.uTex);
      gl.bindBuffer(gl.ARRAY_BUFFER, cards.vbo);
      gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
      gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 20, 12);
      gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
      gl.drawArrays(gl.TRIANGLES, 0, cards.mb.nv);
      frameStats.draws++;
      frameStats.tris += cards.mb.nv / 3;
    }
    gl.disable(gl.BLEND);
    gl.depthMask(true);
  }

  return { init: init, step: step, lay: lay, draw: draw, drawClouds: drawClouds, face: face };
})();

/* ---------------- the far country ---------------- */

/**
 * Hills in layers. A fan of land about the camera, its height read from the same noise wherever the boat
 * goes, so ridges slide past one another as they should; how high they may stand depends only on how
 * far off they are, so a hill is never in the river's way when the river gets there.
 */
var Hills = (function () {
  var RAD = [88, 124, 165, 215, 280, 360, 460, 590, 760, 980, 1260, 1620, 2100, 2750, 3600, 4700];
  var NR = RAD.length;
  var NA = 84;                       // steps round the compass
  var RM = null;
  var mesh = null;
  var X = new Float32Array(NR * (NA + 1) * 3);
  var Y = new Float32Array(NR * (NA + 1)).fill(NaN);
  var KIND = new Float32Array(NR * (NA + 1) * 2);
  var job = -1;
  var at = { x: 0, z: 0, y: 0 };
  var now = { x: 0, z: 0, y: 0 };
  var line = new Float64Array(400);
  var nl = 0;
  var stamp = 0;
  var TOP = [470, 900, 520, 330];    // where the snow line is, by season
  var CAP = [0.75, 0, 0.6, 1];

  function init() {
    RM = RM || new RMesh(NR * (NA + 1), NA * (NR - 1) * 9);
    mesh = null;
    job = -1;
    stamp = 0;
  }

  function ridge(x, z) {
    var a = vnoise(x, z);
    var b = vnoise(x * 2.1 + 7, z * 2.1 + 3);
    var c = vnoise(x * 4.7 + 1, z * 4.7 + 9);
    return a * 0.60 + b * 0.27 + c * 0.13;
  }
  function crag(x, z) {
    var a = 1 - Math.abs(vnoise(x, z) * 2 - 1);
    var b = 1 - Math.abs(vnoise(x * 2.3 + 4, z * 2.3 + 8) * 2 - 1);
    var c = 1 - Math.abs(vnoise(x * 5.1 + 2, z * 5.1 + 5) * 2 - 1);
    return a * a * 0.60 + a * b * 0.28 + b * c * 0.14;
  }

  function height(k, x, z, az) {
    var R = RAD[k];
    // How far from any water we know of.
    var best = 1e12;
    for (var i = 0; i < nl; i += 2) {
      var dx = line[i] - x;
      var dz = line[i + 1] - z;
      var d2 = dx * dx + dz * dz;
      if (d2 < best) {
        best = d2;
      }
    }
    var off = Math.sqrt(best);
    var side = Math.abs(Math.sin(az - lum.valley));
    side = 0.34 + 0.66 * side * side;
    var y = 1.4 + 7 * (vnoise(x / 120, z / 120) - 0.25) * smoothstep(110, 320, off);
    var a = 46 * smoothstep(170, 620, R) * ridge(x / 330, z / 330) * side;
    var b = 165 * smoothstep(560, 1500, R) * Math.pow(ridge(x / 900 + 3, z / 900), 1.25) * side;
    var c = 760 * smoothstep(1700, 3600, R) * crag(x / 2300, z / 2300 + 5) * (0.45 + 0.55 * side);
    y += (a + b + c) * smoothstep(105, 330, off);
    KIND[at.o * 2] = clamp((vnoise(x / 95 + 5, z / 95) - 0.38) * 5 + smoothstep(12, 50, a + b) * 0.8, 0, 1) * smoothstep(620, 380, c);
    KIND[at.o * 2 + 1] = c;
    return lerp(-2.6, y, smoothstep(92, 150, off));
  }

  function begin(x, z, y) {
    now.x = x;
    now.z = z;
    now.y = y;
    nl = 0;
    var all = Chain.all();
    for (var id in all) {
      var r = all[id];
      if (!r.placed) {
        continue;
      }
      for (var i = 0; i <= ROWS; i += 10) {
        if (nl < 398) {
          line[nl++] = r.x[i];
          line[nl++] = r.z[i];
        }
      }
    }
    job = 0;
  }

  var N3 = [0, 0, 0];
  /** A slice of the fan. `all`: the whole of it at once, before the first picture. */
  function step(x, z, y, dt, all) {
    stamp += dt;
    if (job < 0 && (all || stamp > 1.2 || Math.abs(x - at.x) + Math.abs(z - at.z) > 5)) {
      begin(x, z, y);
      stamp = 0;
    }
    if (job < 0) {
      return;
    }
    var todo = all ? 1e9 : 7;
    for (; todo-- > 0 && job <= NA; job++) {
      var az = job / NA * Math.PI * 2;
      var sn = Math.sin(az);
      var cs = Math.cos(az);
      for (var k = 0; k < NR; k++) {
        var o = at.o = job * NR + k;
        X[o * 3] = sn * RAD[k];
        X[o * 3 + 2] = -cs * RAD[k];
        var h = height(k, now.x + X[o * 3], now.z + X[o * 3 + 2], az) + now.y;
        // New water ahead pushes the hills aside slowly, never in a jump.
        Y[o] = isNaN(Y[o]) || all ? h : Y[o] + clamp((h - Y[o]) * 0.5, -1.5 - RAD[k] * 0.004, 1.5 + RAD[k] * 0.004);
        X[o * 3 + 1] = Y[o];
      }
    }
    if (job <= NA) {
      return;
    }
    job = -1;
    RM.reset();
    var A = SE.grass[0];
    var G = SE.grass[1];
    var F = SE.far;
    // Under a lid of cloud no hill, snow or not, is as light as the sky behind it.
    var dull = 1 - 0.38 * smoothstep(0.30, 0.95, lum.cover);
    for (var i = 0; i <= NA; i++) {
      for (k = 0; k < NR; k++) {
        o = i * NR + k;
        var l = ((i + NA - 1) % NA) * NR + k;
        var q = ((i + 1) % NA) * NR + k;
        var n = i * NR + Math.max(0, k - 1);
        var f = i * NR + Math.min(NR - 1, k + 1);
        var ux = X[q * 3] - X[l * 3];
        var uy = Y[q] - Y[l];
        var uz = X[q * 3 + 2] - X[l * 3 + 2];
        var vx = X[f * 3] - X[n * 3];
        var vy = Y[f] - Y[n];
        var vz = X[f * 3 + 2] - X[n * 3 + 2];
        var nx = uy * vz - uz * vy;
        var ny = uz * vx - ux * vz;
        var nz = ux * vy - uy * vx;
        var len = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
        if (ny < 0) {
          len = -len;
        }
        // Lit a little steeper than it is, so that the folds of the hills show through the haze.
        nx *= 1.9;
        nz *= 1.9;
        len = Math.sqrt(nx * nx + ny * ny + nz * nz) * (len < 0 ? -1 : 1) || 1;
        nx /= len;
        ny /= len;
        nz /= len;
        var wood = KIND[o * 2];
        var peak = KIND[o * 2 + 1];
        var wx = now.x + X[o * 3];
        var wz = now.z + X[o * 3 + 2];
        var m = vnoise(wx / 60, wz / 60);
        var cr = lerp(lerp(A[0], G[0], m), F[0], wood);
        var cg = lerp(lerp(A[1], G[1], m), F[1], wood);
        var cb = lerp(lerp(A[2], G[2], m), F[2], wood);
        var rk = smoothstep(130, 330, peak);
        var cap = smoothstep(TOP[season], TOP[season] + 120, peak + 130 * (vnoise(wx / 160, wz / 160) - 0.5));
        // Bare rock and heather, blue with distance; snow on all of it in winter, on the very tops in spring and autumn.
        cap *= CAP[season];
        cr = lerp(lerp(cr, SE.snow ? 0.34 : 0.17, rk), 0.90, cap) * dull;
        cg = lerp(lerp(cg, SE.snow ? 0.37 : 0.23, rk), 0.94, cap) * dull;
        cb = lerp(lerp(cb, SE.snow ? 0.43 : 0.25, rk), 1.0, cap) * dull;
        // Woods are dark even under snow: the trees stand out of it.
        var sn2 = SE.snow ? 1 - 0.62 * wood : 1;
        RM.ground(X[o * 3], Y[o], X[o * 3 + 2], nx * sn2, ny * sn2, nz * sn2, 0, cr, cg, cb, 1 - 0.30 * wood, 0, 0, wood * 0.95, 0);
      }
    }
    for (i = 0; i < NA; i++) {
      for (k = 0; k < NR - 1; k++) {
        o = i * NR + k;
        RM.quad(o, o + NR, o + NR + 1, o + 1);
      }
    }
    // The first half again after the last, so a view across north is still one run.
    RM.idx.copyWithin(RM.ni, 0, RM.ni / 2);
    RM.ni += RM.ni / 2;
    mesh = RM.upload(mesh, gl.DYNAMIC_DRAW);
    at.x = now.x;
    at.z = now.z;
  }

  /** The sectors in view, one draw. */
  function draw(pr, yaw, half) {
    if (!mesh) {
      return;
    }
    bindMesh(mesh, 'ground');
    var i0 = Math.floor(((yaw - half) / (Math.PI * 2)) * NA);
    var n = Math.min(NA / 2, Math.ceil(half * 2 / (Math.PI * 2) * NA) + 2);
    i0 = ((i0 % NA) + NA) % NA;
    var per = (NR - 1) * 6;
    drawIdx(i0 * per, n * per);
  }

  return { init: init, step: step, draw: draw, at: at, ready: function () { return !!mesh; } };
})();
