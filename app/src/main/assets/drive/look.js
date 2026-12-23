'use strict';

/**
 * DRIVE's light, sky and water (3.40), adapted from the canyon's own (../canyon/look.js) and brought down to the ground:
 * finer water, thicker air near by, and lamps that point somewhere. The hour is the game's (Daylight.progress: 0 the
 * afternoon, 0.8 golden, 1 sunset, 1.3 dusk).
 */

/* ---------------- the hour ---------------- */

/*
 * t, sun's height (deg) and bearing (deg left of straight down the canyon), then colours: sun, sky light,
 * light off the ground, light off the lit wall, zenith, half-way up, haze away from and toward the sun,
 * glow round the sun, and how strong the high cloud, the stars and the lamps are.
 */
var HOURS = [
  { t: 0.00, el: 48, az: 76, sun: [1.74, 1.47, 1.12], sky: [0.38, 0.47, 0.62], gnd: [0.32, 0.23, 0.18], bnc: [0.42, 0.23, 0.13],
    zen: [0.13, 0.33, 0.66], mid: [0.36, 0.56, 0.80], fa: [0.68, 0.75, 0.84], fb: [0.90, 0.86, 0.78], glow: [0.60, 0.50, 0.34], star: 0, lamp: 0 },
  { t: 0.45, el: 43, az: 74, sun: [1.98, 1.44, 0.88], sky: [0.34, 0.43, 0.60], gnd: [0.34, 0.22, 0.15], bnc: [0.50, 0.245, 0.125],
    zen: [0.12, 0.28, 0.58], mid: [0.38, 0.52, 0.72], fa: [0.68, 0.70, 0.77], fb: [1.00, 0.86, 0.66], glow: [0.72, 0.52, 0.28], star: 0, lamp: 0 },
  { t: 0.66, el: 35, az: 68, sun: [2.12, 1.32, 0.66], sky: [0.32, 0.41, 0.59], gnd: [0.32, 0.20, 0.14], bnc: [0.52, 0.235, 0.11],
    zen: [0.12, 0.25, 0.53], mid: [0.44, 0.50, 0.67], fa: [0.68, 0.65, 0.70], fb: [1.04, 0.81, 0.53], glow: [0.86, 0.54, 0.24], star: 0, lamp: 0.05 },
  { t: 0.80, el: 24, az: 50, sun: [2.05, 1.14, 0.48], sky: [0.30, 0.38, 0.57], gnd: [0.28, 0.17, 0.13], bnc: [0.46, 0.20, 0.10],
    zen: [0.13, 0.22, 0.47], mid: [0.50, 0.48, 0.60], fa: [0.66, 0.58, 0.62], fb: [1.06, 0.76, 0.42], glow: [0.95, 0.55, 0.20], star: 0, lamp: 0.2 },
  { t: 0.97, el: 13, az: 28, sun: [2.05, 0.94, 0.34], sky: [0.27, 0.37, 0.60], gnd: [0.20, 0.15, 0.16], bnc: [0.32, 0.14, 0.09],
    zen: [0.12, 0.17, 0.42], mid: [0.50, 0.39, 0.54], fa: [0.46, 0.38, 0.54], fb: [1.10, 0.60, 0.28], glow: [1.05, 0.48, 0.15], star: 0, lamp: 0.7 },
  { t: 1.10, el: 7.2, az: 20, sun: [2.00, 0.74, 0.26], sky: [0.23, 0.33, 0.58], gnd: [0.14, 0.12, 0.18], bnc: [0.24, 0.10, 0.08],
    zen: [0.08, 0.11, 0.34], mid: [0.40, 0.27, 0.48], fa: [0.32, 0.27, 0.46], fb: [1.08, 0.46, 0.20], glow: [1.00, 0.36, 0.12], star: 0.2, lamp: 1 },
  { t: 1.17, el: 0.6, az: 19, sun: [0.16, 0.11, 0.14], sky: [0.18, 0.26, 0.50], gnd: [0.10, 0.10, 0.16], bnc: [0.06, 0.05, 0.075],
    zen: [0.045, 0.075, 0.25], mid: [0.22, 0.19, 0.40], fa: [0.19, 0.19, 0.37], fb: [0.72, 0.34, 0.25], glow: [0.62, 0.24, 0.12], star: 0.6, lamp: 1 },
  { t: 1.24, el: -4, az: 19, sun: [0.46, 0.58, 0.86], sky: [0.165, 0.245, 0.48], gnd: [0.095, 0.11, 0.18], bnc: [0.06, 0.07, 0.115],
    zen: [0.022, 0.042, 0.145], mid: [0.085, 0.11, 0.27], fa: [0.10, 0.125, 0.26], fb: [0.36, 0.23, 0.28], glow: [0.26, 0.13, 0.12], star: 0.95, lamp: 1 },
  { t: 1.32, el: -9, az: 19, sun: [0.60, 0.76, 1.08], sky: [0.145, 0.225, 0.46], gnd: [0.090, 0.11, 0.19], bnc: [0.06, 0.075, 0.13],
    zen: [0.014, 0.028, 0.105], mid: [0.050, 0.080, 0.205], fa: [0.070, 0.10, 0.215], fb: [0.20, 0.17, 0.27], glow: [0.13, 0.085, 0.11], star: 1, lamp: 1 }
];
/* When the sun has gone the moon is already up, high over the same wall: the light changes hands while there is least of it. */
var MOON_T = 1.17;
var MOON_EL = 29;
var MOON_AZ = 30;
var EL_LOW = 1.7;                // light never comes in flatter than this

function mix3(out, a, b, t) {
  out[0] = a[0] + (b[0] - a[0]) * t;
  out[1] = a[1] + (b[1] - a[1]) * t;
  out[2] = a[2] + (b[2] - a[2]) * t;
}
function rgb() { return [0, 0, 0]; }

light.bounce = rgb();
light.key = [0.4, 0.6, 0.7];     // where light and shadow come from: the sun, and after it the moon
light.moon = [0, 1, 0];
light.night = 0;
light.mid = rgb();
light.midS = rgb();
light.glowC = rgb();
light.hiA = rgb();
light.hiB = rgb();
light.bankL = rgb();
light.bankS = rgb();
light.cloudL = rgb();
light.cloudA = rgb();
light.soil = [0.62, 0.37, 0.26];
light.sand = [0.80, 0.60, 0.44];
light.wall = rgb();              // what the river sees of the walls: lit, and not
light.wallS = rgb();
light.pool = rgb();               // standing water, looked down on
light.star = 0;
light.lamp = 0;
light.low = 0;
light.t = 0;

function hourAt(t) {
  var i = 0;
  while (i < HOURS.length - 2 && t > HOURS[i + 1].t) { i++; }
  return i;
}

function bearing(el, az, out) {
  var e = el * Math.PI / 180;
  var a = az * Math.PI / 180;
  out[0] = Math.sin(a) * Math.cos(e);       // left of the canyon is +x
  out[1] = Math.sin(e);
  out[2] = Math.cos(a) * Math.cos(e);
}

/** The game's clock, from the metres of a run: what the page is sent, and what a chunk is lit for. */
var dayOffset = 0;
function dayOf(m) { return clamp((m + dayOffset) / 1800, 0, 1.3); }

/**
 * How high the light that falls stands. Between golden hour and sunset it is higher than the sun that is seen (never both
 * in the picture until the way out, when they agree): else nothing would reach a canyon's floor for a third of the race.
 */
function keyEl(el, t) { return Math.max(EL_LOW, el + 17 * smoothstep(0.45, 0.70, t) * (1 - smoothstep(0.90, 1.08, t))); }

/** The direction light comes from at m metres of run. */
function lightFor(m, out) {
  var t = dayOf(Math.max(0, m));
  var i = hourAt(t);
  var A = HOURS[i];
  var B = HOURS[i + 1];
  var k = clamp((t - A.t) / (B.t - A.t), 0, 1);
  if (t > MOON_T) { bearing(MOON_EL, MOON_AZ, out); } else { bearing(keyEl(lerp(A.el, B.el, k), t), lerp(A.az, B.az, k), out); }
}

/** How much of the sun's or the moon's light reaches a place now. */
function litAt(x, y, z) { return sunAt(x, y, z, light.key); }

function setHour(t) {
  var i = hourAt(t);
  var A = HOURS[i];
  var B = HOURS[i + 1];
  var k = clamp((t - A.t) / (B.t - A.t), 0, 1);
  var L = light;
  L.t = t;
  var el = lerp(A.el, B.el, k);
  var az = lerp(A.az, B.az, k);
  bearing(el, az, L.sun);
  bearing(MOON_EL, MOON_AZ, L.moon);
  if (t > MOON_T) { bearing(MOON_EL, MOON_AZ, L.key); } else { bearing(keyEl(el, t), az, L.key); }
  L.night = smoothstep(MOON_T, 1.28, t);
  mix3(L.sunCol, A.sun, B.sun, k);
  mix3(L.sky, A.sky, B.sky, k);
  mix3(L.gnd, A.gnd, B.gnd, k);
  mix3(L.bounce, A.bnc, B.bnc, k);
  mix3(L.zen, A.zen, B.zen, k);
  mix3(L.mid, A.mid, B.mid, k);
  mix3(L.fogA, A.fa, B.fa, k);
  mix3(L.fogB, A.fb, B.fb, k);
  mix3(L.glowC, A.glow, B.glow, k);
  L.star = lerp(A.star, B.star, k);
  L.lamp = lerp(A.lamp, B.lamp, k);
  L.glow = L.lamp;
  L.low = smoothstep(26, 8, el);
  L.fog[0] = 26;
  L.fog[1] = 1 / lerp(1250, 900, L.low);
  L.fog[2] = 0.90;
  for (var c = 0; c < 3; c++) {
    var S = L.sunCol[c];
    L.midS[c] = lerp(L.mid[c], L.fogB[c] * [1.0, 0.84, 0.86][c], 0.75 * L.low);
    L.hiA[c] = Math.min(1, L.mid[c] * 0.55 + L.fogA[c] * 0.55);
    L.hiB[c] = Math.min(1.05, L.fogB[c] * [1.02, 0.86, 0.84][c]);
    L.bankL[c] = S * 0.42 + L.sky[c] * 0.6;
    L.bankS[c] = L.sky[c] * 0.72 + L.mid[c] * 0.2;
    L.cloudL[c] = S * 0.74;
    L.pool[c] = (L.zen[c] * 0.44 + L.mid[c] * 0.40) * (0.80 - 0.30 * L.low) + L.fogB[c] * 0.04;
    L.cloudA[c] = L.sky[c] * 0.62 + L.mid[c] * 0.30 + 0.02;
    L.wall[c] = [0.66, 0.38, 0.25][c] * (S * 0.62 + L.sky[c] * 0.6 + L.bounce[c]);
    L.wallS[c] = [0.52, 0.30, 0.22][c] * (L.sky[c] * 0.55 + L.bounce[c] * 0.8 + L.gnd[c] * 0.3);
  }
}

/* ---------------- shaders ---------------- */

var skyProg = null;
var cardProg = null;
var riverProg = null;
var starProg = null;
var dome = null;
var stars = null;
var cards = null;
var ink32 = null;
var skyTex = {};

function lookShaders() {
  var FS = 'precision mediump float;\n' + HP_DEF;
  var VS = '#define HP highp\n';
  var S = {};
  S.skyV = VS + 'attribute vec3 aDir;\nattribute vec3 aUV;\nuniform mat4 uVP;\nuniform vec3 uZen;\nuniform vec3 uMid;\nuniform vec3 uMidS;\nuniform vec3 uGlowC;\n'
    + 'uniform vec3 uHiC;\nuniform vec3 uHiS;\nuniform vec3 uBankL;\nuniform vec3 uBankS;\nuniform float uDrift;\n' + R3.FOG_GLSL
    + 'varying vec3 vCol;\nvarying vec3 vHi;\nvarying vec3 vBl;\nvarying vec3 vBs;\nvarying HP vec2 vUV;\nvarying float vBank;\nvoid main() {\n'
    + '  vec3 d = aDir;\n  vBank = aUV.z;\n  gl_Position = (uVP * vec4(d * 50.0, 1.0)).xyww;\n'
    + '  float up = max(d.y, 0.0);\n  float s = max(dot(d, uSun), 0.0);\n  float s2 = s * s;\n  float s6 = s2 * s2 * s2;\n'
    + '  vec3 h = fogClear(d);\n  float w = 0.5 + 0.5 * dot(d, uSun);\n  float w2 = w * w;\n'
    + '  vec3 c = mix(h, mix(uMid, uMidS, w2 * w), 1.0 - exp(-up * 7.0));\n  c = mix(c, uZen, 1.0 - exp(-up * 1.9));\n'
    + '  c += uGlowC * (s6 * s6 * 0.40 + s2 * s2 * 0.17) * (1.0 - up * 0.5);\n'
    + '  vCol = c;\n  vHi = mix(uHiC, uHiS, w2 * (0.8 + 0.2 * s6));\n  vBl = mix(uBankL, h, 0.30) + uGlowC * s6 * 0.2;\n  vBs = mix(uBankS, h, 0.45);\n'
    + '  vUV = vec2(aUV.x + uDrift, aUV.y);\n}\n';
  S.skyF = FS + 'uniform sampler2D uTex;\nuniform vec4 fA;\nvarying vec3 vCol;\nvarying vec3 vHi;\nvarying vec3 vBl;\nvarying vec3 vBs;\nvarying HP vec2 vUV;\nvarying float vBank;\nvoid main() {\n'
    + '  vec3 t = texture2D(uTex, vUV).rgb;\n  vec3 c = mix(vCol, vHi, clamp(dot(t, fA.xyz), 0.0, 1.0) * (1.0 - vBank));\n'
    + '  c = mix(c, mix(vBs, vBl, t.r), t.g * fA.w * vBank);\n  gl_FragColor = vec4(c, 1.0);\n}\n';
  // Cards: clouds lit three ways, or (aT.z) a glow that only adds.
  S.cardV = VS + 'attribute vec3 aPos;\nattribute vec4 aT;\nattribute vec4 aCol;\nuniform mat4 uVP;\nuniform vec3 uLit;\nuniform vec3 uAmb;\nuniform vec3 uGlowC;\n' + R3.FOG_GLSL
    + 'varying HP vec2 vUV;\nvarying vec4 vLit;\nvarying vec3 vAmb;\nvarying vec4 vFog;\nvarying vec4 vRim;\nvoid main() {\n'
    + '  gl_Position = uVP * vec4(aPos, 1.0);\n'
    + '  if (aT.w > 0.0) {\n    vec4 q = uVP * vec4(aPos * (1.0 - min(aT.w * 510.0 / max(length(aPos), 1.0), 0.75)), 1.0);\n    gl_Position.z = q.z / q.w * gl_Position.w;\n  }\n'
    + '  vUV = aT.xy * 0.99609375;\n  vec3 v = normalize(aPos);\n  float s = max(dot(v, uSun), 0.0);\n  float s4 = s * s * s * s;\n'
    + '  if (aT.z > 0.5) {\n    vLit = vec4(0.0, 0.0, 0.0, aCol.a);\n    vAmb = aCol.rgb;\n    vRim = vec4(0.0);\n    vFog = vec4(0.0);\n  } else {\n'
    + '    vLit = vec4(uLit * aCol.rgb, aCol.a);\n    vAmb = uAmb * aCol.rgb;\n    vRim = vec4(uGlowC * (s4 * s4 * 0.9 + s4 * 0.25), 1.0);\n'
    + '    vFog = vec4(fogCol(v), clamp(length(aPos) * 0.000075, 0.0, 0.72));\n  }\n}\n';
  S.cardF = FS + 'uniform sampler2D uTex;\nuniform float fLow;\nvarying HP vec2 vUV;\nvarying vec4 vLit;\nvarying vec3 vAmb;\nvarying vec4 vFog;\nvarying vec4 vRim;\nvoid main() {\n'
    + '  vec4 t = texture2D(uTex, vUV);\n  vec3 c = vLit.rgb * (0.08 + 0.92 * mix(t.r, t.g, fLow)) + vAmb * t.b;\n  c += vRim.rgb * (0.10 + 0.25 * (1.0 - t.a));\n'
    + '  c = mix(c, vFog.rgb, vFog.a);\n  float a = t.a * vLit.a;\n  gl_FragColor = vec4(c * a, a * vRim.a);\n}\n';
  // The river: aPos.y is its depth, aV how far to its edge, aS is sun and width; the mirror sees wall or sky by how high it looks across.
  S.rivV = VS + 'attribute vec3 aPos;\nattribute float aV;\nattribute vec4 aS;\nuniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec4 uFlow;\n' + R3.FOG_GLSL
    + 'varying HP vec4 vUV;\nvarying HP vec3 vP;\nvarying vec4 vD;\nvarying vec4 vFog;\nvarying vec2 vAx;\nvoid main() {\n'
    + '  vAx = aS.zw * 2.0 - 1.0;\n  vec3 p = vec3(aPos.x, 0.0, aPos.z) + uOff;\n  gl_Position = uVP * vec4(p, 1.0);\n'
    // It is laid over the ground, not cut by it: the ground is too coarse a knife. Its own fade is the edge.
    + '  vec4 q = uVP * vec4(p * 0.93, 1.0);\n  gl_Position.z = q.z / q.w * gl_Position.w;\n'
    + '  vUV = vec4(p.x * 0.115 + uFlow.x, p.z * 0.080 + uFlow.y, (p.x + p.z * 0.4) * 0.031 + uFlow.z, (p.z - p.x * 0.4) * 0.023 + uFlow.w);\n'
    + '  vP = p * 0.001;\n  vD = vec4(aPos.y, aS.x, aV, aS.y);\n  vec3 v = p / max(length(p), 0.01);\n  vFog = vec4(fogCol(v), fogAmt(p));\n}\n';
  S.rivF = FS + 'uniform sampler2D uTex;\nuniform vec3 fSun;\nuniform vec3 fSunCol;\nuniform vec3 fHor;\nuniform vec3 fHorS;\nuniform vec3 fZen;\nuniform vec3 fWall;\nuniform vec3 fWallS;\nuniform vec3 fBody;\nuniform vec3 fBed;\nuniform float fGlit;\n'
    + 'varying HP vec4 vUV;\nvarying HP vec3 vP;\nvarying vec4 vD;\nvarying vec4 vFog;\nvarying vec2 vAx;\nvoid main() {\n'
    + '  vec3 a = texture2D(uTex, vUV.xy).rgb - 0.5;\n  vec3 b = texture2D(uTex, vUV.zw).rgb - 0.5;\n'
    + '  HP float d = length(vP);\n  vec3 v = vP / d;\n'
    + '  float near = clamp(1.4 - d * 2.2, 0.35, 1.0);\n'
    + '  vec2 sl = (a.xy * 0.34 + b.xy * 0.24) * near;\n'
    + '  float c = clamp(-v.y + dot(v.xz, sl) * 0.6, 0.02, 1.0);\n  float x = 1.0 - c;\n  float x2 = x * x;\n'
    + '  float fr = clamp(0.16 + 0.84 * x2 * x2 + 0.10 * x, 0.0, 1.0);\n'
    // The reflected ray: how steeply it climbs, and how much of it goes across the canyon.
    + '  vec3 r = normalize(vec3(v.x - sl.x * 1.6, c, v.z - sl.y * 1.6));\n'
    + '  float across = r.x * vAx.x - r.z * vAx.y;\n'          // + toward the left wall
    + '  float climb = r.y / (abs(across) + 0.10);\n'
    + '  float sky = smoothstep(vD.w * 0.75, vD.w * 1.35, climb + (a.z + b.z) * 0.9);\n'
    + '  float t = 0.5 + 0.5 * dot(r, fSun);\n  t *= t * t;\n'
    + '  vec3 up = mix(mix(fHor, fHorS, t), fZen, clamp(r.y * 1.5, 0.0, 0.85));\n'
    // The right wall stands in the sun, its top most of all; the left one has its back to it.
    + '  vec3 wall = mix(fWallS, fWall, clamp(0.35 - across * 1.6, 0.0, 1.0) * smoothstep(0.1, 0.8, climb));\n'
    + '  vec3 ref = mix(mix(wall, up, 0.22), up, sky);\n'
    + '  float dep = max(vD.x, 0.0) * (1.0 + 0.4 * b.z);\n'
    + '  float sun = smoothstep(0.3, 0.7, vD.y);\n'
    + '  vec3 body = mix(fBed, fBody, clamp(dep * 0.75, 0.0, 1.0)) * (fWallS * 1.2 + fHor * 0.30 + fSunCol * (0.42 * sun));\n'
    + '  vec3 col = mix(body, ref, fr);\n'
    + '  vec3 h = fSun - v;\n  vec2 q = h.xz / h.y + sl * 2.6;\n  float g = clamp(1.0 - dot(q, q) * (fGlit > 1.0 ? 2.6 : 9.0), 0.0, 1.0);\n'
  + '  col += fSunCol * (g * g * sun * fGlit * (0.35 + 1.4 * clamp((a.z + b.z) * 2.4, 0.0, 1.0)));\n'
    // Riffles where it runs thin.
    + '  float w = clamp((0.50 - dep) * 1.3 + (a.z + b.z) * 2.6 - 0.42, 0.0, 1.0) * 0.6;\n'
    + '  col = mix(col, mix(fHor, fHorS, 0.3) * (0.55 + 0.45 * sun), w);\n'
    // Thin over the sand it lets the sand through, and it ends where the ripples say.
    + '  float al = smoothstep(0.12, -0.75, vD.z + (a.z + b.z) * 0.8);\n'
    + '  gl_FragColor = vec4(mix(col, vFog.rgb, vFog.a) * al, al);\n}\n';
  S.starV = VS + 'attribute vec4 aD;\nuniform mat4 uVP;\nuniform vec2 uK;\nvarying float vA;\nvoid main() {\n  gl_Position = (uVP * vec4(aD.xyz * 50.0, 1.0)).xyww;\n'
    + '  float b = fract(aD.w * 7.0);\n  gl_PointSize = 1.0 + step(0.75, b) + step(0.95, b);\n  vA = uK.x * (0.35 + 0.65 * b) * (0.72 + 0.28 * sin(uK.y * (2.0 + 3.0 * b) + aD.w * 40.0)) * smoothstep(0.03, 0.3, aD.y);\n}\n';
  S.starF = 'precision mediump float;\nvarying float vA;\nvoid main() { gl_FragColor = vec4(vec3(0.92, 0.94, 1.0) * vA, 0.0); }\n';
  return S;
}

/* ---------------- lamps ---------------- */

/*
 * Three lights that fall on the ground and the rock: your own headlamps, the hunter's, and the nearest gate's or the
 * rival's. Each is a place (from the camera), one over its reach squared, a colour, and which way it points: `tight` 0
 * shines all round, 1 is a beam.
 */
var LAMPS = 3;
var lampP = new Float32Array(LAMPS * 4);
var lampC = new Float32Array(LAMPS * 3);
var lampD = new Float32Array(LAMPS * 4);
function lamp(i, x, y, z, reach, r, g, b, dx, dy, dz, tight) {
  lampP[i * 4] = x - cam.x; lampP[i * 4 + 1] = y - cam.y; lampP[i * 4 + 2] = z - cam.z; lampP[i * 4 + 3] = 1 / (reach * reach);
  lampC[i * 3] = r; lampC[i * 3 + 1] = g; lampC[i * 3 + 2] = b;
  lampD[i * 4] = dx; lampD[i * 4 + 1] = dy; lampD[i * 4 + 2] = dz; lampD[i * 4 + 3] = tight;
}
function lampOff(i) { lampC[i * 3] = lampC[i * 3 + 1] = lampC[i * 3 + 2] = 0; }

function meshOf(floats, idx) {
  return { vbo: buffer(gl.ARRAY_BUFFER, floats), ibo: idx ? buffer(gl.ELEMENT_ARRAY_BUFFER, idx) : null, count: idx ? idx.length : 0 };
}

/** Rings crowded near the horizon, where the colours turn (skysea.js, buildDome). */
function buildDome() {
  var BANK = 0.081;
  var ys = [-0.25, -0.03, 0, 0.02, 0.05, BANK, BANK, 0.11, 0.15, 0.20, 0.27, 0.36, 0.47, 0.60, 0.78, 0.93, 1.0];
  var seg = 48;
  var f = [];
  var idx = [];
  for (var r = 0; r < ys.length; r++) {
    var rad = Math.sqrt(Math.max(0, 1 - ys[r] * ys[r]));
    var strip = r <= 5;
    var v = strip ? (0.5 + 39 * clamp(ys[r] / BANK, 0, 1)) / 256 : (44 + 212 * clamp((ys[r] / 0.6 - BANK / 0.6) / (1 - BANK / 0.6), 0.002, 0.996)) / 256;
    for (var s = 0; s <= seg; s++) {
      var a = s / seg * Math.PI * 2;
      f.push(Math.cos(a) * rad, ys[r], Math.sin(a) * rad, s / seg * 2, v, strip ? 1 : 0);
    }
  }
  for (r = 0; r < ys.length - 1; r++) {
    if (r === 5) { continue; }
    for (s = 0; s < seg; s++) {
      var i0 = r * (seg + 1) + s;
      var i1 = i0 + seg + 1;
      idx.push(i0, i1, i0 + 1, i0 + 1, i1, i1 + 1);
    }
  }
  return meshOf(new Float32Array(f), new Uint16Array(idx));
}

var STARS = 420;
function lookInit() {
  var S = lookShaders();
  var F = R3.FOG_U;
  skyProg = R3.program(S.skyV, S.skyF, ['aDir', 'aUV'], ['uVP', 'uZen', 'uMid', 'uMidS', 'uGlowC', 'uHiC', 'uHiS', 'uBankL', 'uBankS', 'uDrift', 'uTex', 'fA'].concat(F));
  cardProg = R3.program(S.cardV, S.cardF, ['aPos', 'aT', 'aCol'], ['uVP', 'uLit', 'uAmb', 'uGlowC', 'uTex', 'fLow'].concat(F));
  riverProg = R3.program(S.rivV, S.rivF, ['aPos', 'aV', 'aS'], ['uVP', 'uOff', 'uFlow', 'uTex', 'fSun', 'fSunCol', 'fHor', 'fHorS', 'fZen', 'fWall', 'fWallS', 'fBody', 'fBed', 'fGlit'].concat(F));
  starProg = R3.program(S.starV, S.starF, ['aD'], ['uVP', 'uK']);
  skyTex = { sea: flatTex([128, 128, 128, 255]), clouds: flatTex([0, 0, 0, 0]), sky: flatTex([0, 0, 0, 255]) };
  picture(TEXSKY_SEA, function (im) {
    // The left square of a painted mip chain; the GPU can make the rest for a river.
    var n = im.height;
    var c = document.createElement('canvas');
    c.width = c.height = n;
    c.getContext('2d').drawImage(im, 0, 0, n, n, 0, 0, n, n);
    skyTex.sea = uploadPlain(c, gl.RGB, 0, gl.REPEAT, gl.REPEAT);
  });
  picture(TEXSKY_CLOUDS, function (im) { skyTex.clouds = uploadPlain(im, gl.RGBA, 0, gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_LINEAR); });
  picture(TEXSKY_SKY, function (im) { skyTex.sky = uploadPlain(im, gl.RGB, 0, gl.REPEAT, gl.CLAMP_TO_EDGE); });
  dome = buildDome();
  var r = seeded(5150);
  var f = new Float32Array(STARS * 4);
  for (var i = 0; i < STARS; i++) {
    var y = 0.02 + 0.95 * r() * r();
    var a = r() * Math.PI * 2;
    var h = Math.sqrt(1 - y * y);
    f[i * 4] = Math.cos(a) * h;
    f[i * 4 + 1] = y;
    f[i * 4 + 2] = Math.sin(a) * h;
    f[i * 4 + 3] = r();
  }
  stars = { vbo: buffer(gl.ARRAY_BUFFER, f) };
  cards = new R3.DynBuffer(3000);
  ink32 = new Uint32Array(cards.mb.buf);
}

/* ---------------- drawing ---------------- */

function skyDraw(cam, t) {
  gl.depthMask(false);
  gl.disable(gl.CULL_FACE);
  var pr = R3.use(skyProg);
  var u = pr.u;
  gl.uniformMatrix4fv(u.uVP, false, cam.vp);
  setFog(pr);
  gl.uniform3fv(u.uZen, light.zen);
  gl.uniform3fv(u.uMid, light.mid);
  gl.uniform3fv(u.uMidS, light.midS);
  gl.uniform3fv(u.uGlowC, light.glowC);
  gl.uniform3fv(u.uHiC, light.hiA);
  gl.uniform3fv(u.uHiS, light.hiB);
  gl.uniform3fv(u.uBankL, light.bankL);
  gl.uniform3fv(u.uBankS, light.bankS);
  gl.uniform1f(u.uDrift, (t * 0.00016 + cam.z * 6e-6) % 1);
  gl.uniform4f(u.fA, 0.55, 0.45 * light.low, 0.25, 0.5);
  gl.uniform1i(u.uTex, 0);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, skyTex.sky);
  gl.bindBuffer(gl.ARRAY_BUFFER, dome.vbo);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, dome.ibo);
  gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 24, 0);
  gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 24, 12);
  gl.drawElements(gl.TRIANGLES, dome.count, gl.UNSIGNED_SHORT, 0);
  frameStats.draws++;
  frameStats.tris += dome.count / 3;
  if (light.star > 0.02) {
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE);
    pr = R3.use(starProg);
    gl.uniformMatrix4fv(pr.u.uVP, false, cam.vp);
    gl.uniform2f(pr.u.uK, light.star, t % 1000);
    gl.bindBuffer(gl.ARRAY_BUFFER, stars.vbo);
    gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 16, 0);
    gl.drawArrays(gl.POINTS, 0, STARS);
    gl.disable(gl.BLEND);
    frameStats.draws++;
  }
  gl.depthMask(true);
}

var WET_MAX = 4;                 // chunks of water drawn as water; further off the ground is only coloured like it
function riverDraw(cam, t) {
  var pr = null;
  var u;
  var n = 0;
  for (var i = 0; i < chunks.length && n < WET_MAX; i++) {
    var C = chunks[i];
    if (!C.seen || !C.live) { continue; }
    n++;
    if (!pr) {
      pr = R3.use(riverProg);
      gl.enable(gl.BLEND);
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      u = pr.u;
      gl.uniformMatrix4fv(u.uVP, false, cam.vp);
      setFog(pr);
      // Ripples run down the canyon with the water, at a walking pace; the camera's own way is taken out in doubles.
      var a = cam.x * 0.115;
      var b = cam.z * 0.080 - t * 0.16;
      var c = (cam.x + cam.z * 0.4) * 0.031 - t * 0.035;
      var e = (cam.z - cam.x * 0.4) * 0.023 - t * 0.055;
      gl.uniform4f(u.uFlow, a - Math.floor(a), b - Math.floor(b), c - Math.floor(c), e - Math.floor(e));
      gl.uniform3fv(u.fSun, light.key);
      gl.uniform3fv(u.fSunCol, light.sunCol);
      gl.uniform3fv(u.fHor, light.fogA);
      gl.uniform3fv(u.fHorS, light.fogB);
      gl.uniform3fv(u.fZen, light.zen);
      gl.uniform3fv(u.fWall, light.wall);
      gl.uniform3fv(u.fWallS, light.wallS);
      gl.uniform3f(u.fBody, 0.13, 0.42, 0.38);
      gl.uniform3f(u.fBed, 0.62, 0.45, 0.32);
      gl.uniform1f(u.fGlit, 1 + 1.2 * light.night);
      gl.uniform1i(u.uTex, 0);
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, skyTex.sea);
    }
    gl.uniform3f(u.uOff, C.x0 - cam.x, -cam.y, C.z0 - cam.z);
    gl.bindBuffer(gl.ARRAY_BUFFER, C.live.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, C.live.ibo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, RIV_V, 0);
    gl.vertexAttribPointer(1, 1, gl.FLOAT, false, RIV_V, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, RIV_V, 16);
    gl.drawElements(gl.TRIANGLES, C.live.count, gl.UNSIGNED_SHORT, 0);
    frameStats.draws++;
    frameStats.tris += C.live.count / 3;
  }
  if (pr) { gl.disable(gl.BLEND); }
}

/* ---- clouds, glows and mist: cards that face the camera, all in one draw ---- */

// Cells of the coast's cloud sheet (skysea.js, CELL): u0, v0, u1, v1 in 256ths, width over height, how much of the cell is cloud.
var CELL = [
  [6, 20, 124, 123, 2.29, 0.94, 0.92], [137, 33, 251, 122, 2.56, 0.89, 0.90],
  [0, 143, 64, 251, 1.19, 0.90, 0.92], [64, 135, 128, 250, 1.11, 0.91, 0.93],
  [133, 154, 189, 189, 3.20, 0.92, 0.87], [197, 159, 253, 189, 3.73, 0.89, 0.85],
  [133, 199, 188, 252, 2.08, 0.75, 0.84], [194, 202, 223, 253, 1.14, 0.69, 0.76],
  [224, 192, 255, 255, 1, 1, 1]
];
var WISP = 6;
var PUFF = 7;
var GLOW = 8;

/** (x, y, z) from the camera. pull: how many metres nearer it is tested for depth, in twos. */
function face(x, y, z, hw, hh, cell, kind, r, gg, bb, al, pull) {
  var mb = cards.mb;
  var i = mb.nv;
  if (i + 6 > mb.maxVerts || al < 2) { return; }
  mb.nv = i + 6;
  var f = mb.f;
  var h2 = x * x + z * z;
  var fl = Math.sqrt(h2) || 1;
  var d = Math.sqrt(h2 + y * y) || 1;
  var rx = -z / fl * hw;
  var rz = x / fl * hw;
  var lean = y / d * hh / fl;
  var ux = -x * lean;
  var uy = fl / d * hh;
  var uz = -z * lean;
  var C = CELL[cell];
  var ink = ((Math.round(al) << 24) | (clamp(bb, 0, 255) << 16) | (clamp(gg, 0, 255) << 8) | clamp(r, 0, 255)) >>> 0;
  var tail = (((pull || 0) << 24) | (kind << 16)) >>> 0;
  var o = i * 5;
  for (var k = 0; k < 6; k++, o += 5) {
    var sx = k === 0 || k === 3 || k === 5 ? -1 : 1;
    var sy = k === 0 || k === 1 || k === 3 ? -1 : 1;
    f[o] = x + rx * sx + ux * sy;
    f[o + 1] = y + uy * sy;
    f[o + 2] = z + rz * sx + uz * sy;
    ink32[o + 3] = (tail | ((sy < 0 ? C[3] : C[1]) << 8) | (sx < 0 ? C[0] : C[2])) >>> 0;
    ink32[o + 4] = ink;
  }
}

/* Cumulus over the rims: heaps and flats at fixed places round the sky, going by slowly. */
var clouds = [];
(function () {
  var r = seeded(2718);
  for (var i = 0; i < 26; i++) {
    var k = r();
    var far = 0.35 + 0.65 * r();
    clouds.push({ a: (i + 0.7 * r()) / 26 * Math.PI * 2, d: 4200 + 4600 * far, y: 700 + 900 * far * r() + 260, w: 900 + 1500 * r(), cell: k < 0.28 ? 0 : k < 0.56 ? 1 : k < 0.7 ? 2 : k < 0.8 ? 3 : k < 0.9 ? 4 : 5 });
  }
  clouds.sort(function (p, q) { return q.d - p.d; });
})();

function cloudCards(cam, t) {
  for (var i = 0; i < clouds.length; i++) {
    var K = clouds[i];
    // They go round with the canyon's miles, so the sky changes on the way without any of them jumping.
    var a = K.a + cam.z * 0.000022 * (9000 / K.d) + t * 0.0006;
    var x = Math.sin(a) * K.d;
    var z = Math.cos(a) * K.d;
    var C = CELL[K.cell];
    var hw = K.w * 0.5 / C[5];
    if (!R3.sphereVisible(cam.planes, x, K.y - cam.y, z, hw * 1.1)) { continue; }
    face(x, K.y - cam.y, z, hw, hw / C[4], K.cell, 0, 255, 255, 255, 245, 0);
  }
}

function sunCards(cam) {
  var s = light.sun;
  var D = 9000;
  if (light.night > 0.02) {
    var m = light.moon;
    if (R3.sphereVisible(cam.planes, m[0] * D, m[1] * D, m[2] * D, 2600)) {
      face(m[0] * D, m[1] * D, m[2] * D, 2600, 2600, GLOW, 255, 60, 80, 130, 150 * light.night, 0);
      face(m[0] * D, m[1] * D, m[2] * D, 330, 330, GLOW, 255, 235, 240, 255, 255 * light.night, 0);
      face(m[0] * D, m[1] * D, m[2] * D, 210, 210, GLOW, 255, 235, 240, 255, 255 * light.night, 0);
    }
  }
  if (s[1] < -0.10 || !R3.sphereVisible(cam.planes, s[0] * D, s[1] * D, s[2] * D, 4200)) { return; }
  var g = light.glowC;
  var up = smoothstep(-0.10, 0.02, s[1]);
  face(s[0] * D, s[1] * D, s[2] * D, 4200, 4200, GLOW, 255, g[0] * 235, g[1] * 235, g[2] * 220, 120 * up, 0);
  face(s[0] * D, s[1] * D, s[2] * D, 680, 680, GLOW, 255, 255, lerp(240, 190, light.low), lerp(215, 120, light.low), 255 * up, 0);
}

function cardsFlush(vp) {
  var mb = cards.mb;
  if (!mb.nv) { return; }
  var pr = R3.use(cardProg);
  var u = pr.u;
  gl.enable(gl.BLEND);
  gl.depthMask(false);
  gl.disable(gl.CULL_FACE);
  gl.uniformMatrix4fv(u.uVP, false, vp);
  setFog(pr);
  gl.uniform3fv(u.uLit, light.cloudL);
  gl.uniform3fv(u.uAmb, light.cloudA);
  gl.uniform3fv(u.uGlowC, light.glowC);
  gl.uniform1f(u.fLow, light.low);
  gl.uniform1i(u.uTex, 0);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, skyTex.clouds);
  cards.flush();
  gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
  gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 20, 12);
  gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
  gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
  gl.drawArrays(gl.TRIANGLES, 0, mb.nv);
  gl.disable(gl.BLEND);
  gl.depthMask(true);
  frameStats.draws++;
  frameStats.tris += mb.nv / 3;
  mb.reset();
}
