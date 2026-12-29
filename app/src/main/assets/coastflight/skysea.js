'use strict';

/**
 * Coast Flight's sky and sea: the water, the surf, the clouds, the top of the fog and the sky dome,
 * with their own shaders and the textures painted by tools/coast/bake_sky.py (texsky.js).
 *
 * How it is put together, for the tablet's sake:
 *   - The sea is ONE opaque layer: every chunk carries a grid of its own water with the real depth
 *     in it, so the sea bed is never drawn and never blended over. Ripples, reflection, glitter and
 *     colour are worked out per pixel from positions relative to the camera, so there is nothing for
 *     a seam to show in: neighbouring chunks agree to the last bit.
 *   - The body of the fog deck is opaque too and drawn before the sea it hides; only its ragged rim
 *     is blended. The sky comes last, at the far plane, behind everything.
 *   - Clouds are lit cards from a painted atlas in one buffer, one draw. The atlas holds light, not
 *     colour: how bright each part is under a high sun, under a low one, and from the sky. The sun's
 *     colour of the moment is multiplied in, so the same cloud is white at three and copper at dusk.
 *
 * Chrome 70: ES2017 at most. WebGL 1 core only. Fragment shaders are mediump, with texture
 * coordinates in highp varyings where the GPU has them.
 */
var SkySea = (function () {
  var gl = null;
  var progs = {};
  var tex = {};
  var bound = {};
  var dome = null;
  var skirt = null;
  var cards = null;

  /* ---------------- numbers shared by script and shaders ---------------- */

  // The two layers of waves: metres a tile, and which way each one's crests run.
  var W1 = wave(59, 0.42);
  var W2 = wave(331, 0.16);
  var SHADE_M = 5200;           // metres a tile of cloud shadow, gusts and kelp
  var DECK_M1 = 1150;           // metres a tile of fog-top billows, large and small
  var DECK_M2 = 370;
  var SEA_FAR = 4700;           // past this the far ring stands in for each kilometre's own water
  var FOAM_M = 25;              // metres a tile of foam; divides a chunk, so chunks join

  function wave(m, turn) {
    var c = Math.cos(turn) / m;
    var s = Math.sin(turn) / m;
    return { ax: c, az: s, bx: -s, bz: c, m: m };
  }
  function g(n) {
    var t = String(n);
    return /[.e]/.test(t) ? t : t + '.0';
  }
  function wrap1(v) {
    return v - Math.floor(v);
  }

  /* ---------------- shaders ---------------- */

  var HI =
    '#ifdef GL_FRAGMENT_PRECISION_HIGH\n' +
    '#define HP highp\n' +
    '#else\n' +
    '#define HP mediump\n' +
    '#endif\n';
  var FS_HEAD = 'precision mediump float;\n' + HI;
  var VS_HEAD = '#define HP highp\n';

  /*
   * The sea. aPos is (x, depth, z): the surface is flat, so y carries the depth. aS.x = rocky bottom
   * (kelp and reefs), aS.w = 1 on the outer ring, which is lifted to eye level: the true horizon.
   */
  function seaVS() {
    return VS_HEAD +
    'attribute vec3 aPos;\n' +
    'attribute vec4 aS;\n' +
    'uniform mat4 uVP;\n' +
    'uniform vec3 uOff;\n' +
    'uniform vec4 uW;\n' +          // scroll of the two wave layers, wrapped by the page
    'uniform vec4 uShade;\n' +
    R3.fogGlsl +
    'varying HP vec4 vUV;\n' +
    'varying HP vec2 vSh;\n' +
    'varying HP vec3 vP;\n' +          // from the camera, in km
    'varying vec2 vD;\n' +
    'varying vec4 vMurk;\n' +
    'void main() {\n' +
    '  vec3 p = vec3(aPos.x + uOff.x, uOff.y * (1.0 - aS.w), aPos.z + uOff.z);\n' +
    '  gl_Position = uVP * vec4(p, 1.0);\n' +
    '  vUV.x = p.x * ' + g(W1.ax) + ' + p.z * ' + g(W1.az) + ' + uW.x;\n' +
    '  vUV.y = p.x * ' + g(W1.bx) + ' + p.z * ' + g(W1.bz) + ' + uW.y;\n' +
    '  vUV.z = p.x * ' + g(W2.ax) + ' + p.z * ' + g(W2.az) + ' + uW.z;\n' +
    '  vUV.w = p.x * ' + g(W2.bx) + ' + p.z * ' + g(W2.bz) + ' + uW.w;\n' +
    '  vSh = p.xz * uShade.z + uShade.xy;\n' +
    '  vP = p * 0.001;\n' +
    '  vD = vec2(aPos.y, aS.x);\n' +
    '  vMurk = vec4(0.0);\n' +
    '  if (uFogL.z > 0.001) {\n' +
    '    vMurk = vec4(fogIn(p / max(length(p), 0.01)), murkAmt(p));\n' +
    '  }\n' +
    '}\n';
  }

  var SEA_FS = FS_HEAD +
    'uniform sampler2D uTex;\n' +
    'uniform sampler2D uSh;\n' +
    'uniform vec3 fSun;\n' +
    'uniform vec3 fSunCol;\n' +
    'uniform vec3 fDeep;\n' +
    'uniform vec3 fSand;\n' +
    'uniform vec3 fHor;\n' +        // the sky low down, away from the sun and toward it
    'uniform vec3 fHorS;\n' +
    'uniform vec3 fZen;\n' +
    'uniform vec4 fK;\n' +          // wind, whitecaps, shadow strength, surge of the wash on rocks
    'uniform vec4 fFog;\n' +        // haze: start km, 1 / (end - start); mirror gain; how low the sun is
    'varying HP vec4 vUV;\n' +
    'varying HP vec2 vSh;\n' +
    'varying HP vec3 vP;\n' +
    'varying vec2 vD;\n' +
    'varying vec4 vMurk;\n' +
    'void main() {\n' +
    '  vec3 a = texture2D(uTex, vUV.xy).rgb - 0.5;\n' +
    '  vec3 b = texture2D(uTex, vUV.zw).rgb - 0.5;\n' +
    '  vec3 s = texture2D(uSh, vSh).rgb;\n' +
    '  HP float d = length(vP);\n' +
    '  vec3 v = vP / d;\n' +
    '  float gust = s.g - 0.5;\n' +
    '  float wind = fK.x * (1.0 + 1.1 * gust);\n' +
    // Slopes of the two layers, turned back to the world\'s axes.
    '  vec2 sl = vec2(a.x * ' + g(W1.ax * W1.m) + ' + a.y * ' + g(W1.bx * W1.m) + ', a.x * ' + g(W1.az * W1.m) + ' + a.y * ' + g(W1.bz * W1.m) + ')\n' +
    '    + vec2(b.x * ' + g(W2.ax * W2.m) + ' + b.y * ' + g(W2.bx * W2.m) + ', b.x * ' + g(W2.az * W2.m) + ' + b.y * ' + g(W2.bz * W2.m) + ');\n' +
    '  sl *= wind;\n' +
    '  float down = -v.y;\n' +
    '  float c = clamp(down + v.x * sl.x * 0.62 + v.z * sl.y * 0.62, 0.0, 1.0);\n' +
    '  float x = 1.0 - c;\n' +
    '  float x2 = x * x;\n' +
    '  float fr = (0.028 + 0.72 * x2 * x2 * x) * fFog.z;\n' +
    // What it mirrors: low sky for a flat ray, higher sky off the faces turned to us.
    '  float e = clamp(c * 1.7 + 0.10, 0.0, 1.0);\n' +
    '  float t = 0.5 + 0.5 * dot(v, fSun);\n' +
    '  t *= t * t;\n' +
    '  vec3 hor = mix(fHor, fHorS, t);\n' +
    // Under a low sun the whole side of the sea toward it carries the glow, disc in sight or not.
    '  float warm = t * fFog.w;\n' +
    '  vec3 sky = mix(hor, mix(fZen, fHorS, warm), e * (2.0 - e));\n' +
    '  fr = min(fr * (1.0 + 0.9 * warm) + 0.10 * warm, 1.0);\n' +
    '  float sunlit = 1.0 - (1.0 - s.r) * fK.z;\n' +
    // The water itself: light that went down to the bottom and came back, red first to go.
    '  float dep = max(vD.x, 0.0);\n' +
    '  dep *= 1.0 + 0.5 * (s.b - 0.5) + 0.25 * b.z;\n' +
    '  vec3 k = dep * vec3(0.30, 0.066, 0.056);\n' +
    '  vec3 tr = 1.0 / (1.0 + k + k * k * 0.8);\n' +
    '  float weed = clamp((s.b + b.z * 0.55 + a.z * 0.25 - 0.60) * 5.0, 0.0, 1.0) * vD.y * clamp(dep * 0.4 - 0.4, 0.0, 1.0) * clamp(2.1 - dep * 0.07, 0.0, 1.0);\n' +
    '  vec3 bed = fSand * (0.92 + (a.z + b.z) * 0.35);\n' +
    '  bed = mix(bed, vec3(0.045, 0.060, 0.030), weed * 0.92);\n' +
    '  vec3 deep = fDeep * (1.0 + 0.30 * b.z + 0.20 * a.z + gust * 0.22);\n' +
    '  vec3 body = mix(deep, bed, tr * (1.0 - weed * 0.35)) * (0.55 + 0.45 * sunlit);\n' +
    '  vec3 col = mix(body, sky, fr);\n' +
    // The sun on it: each facet flashes when its slope is the one that mirrors the sun to us.
    '  vec3 h = fSun - v;\n' +
    '  vec2 need = h.xz / h.y;\n' +
    '  vec2 q = need + sl * 1.15;\n' +
    '  float m = dot(need, need);\n' +
    '  float gl = clamp(1.0 - dot(q, q) * 22.0, 0.0, 1.0);\n' +
    '  float broad = 1.0 / (1.0 + 4.5 * m * m);\n' +
    // Close by, the ripples show and nothing flashes; the glitter gathers into a path further out.
    '  float out1 = clamp((d - 0.17) * 2.4, 0.0, 1.0);\n' +
    '  float crest = clamp((a.z + b.z) * 2.2 - 0.10, 0.0, 1.0);\n' +
    '  col += fSunCol * (sunlit * (1.0 - vMurk.a) * out1) * (gl * gl * 1.7 * broad * crest + broad * broad * (0.07 + 0.45 * crest * out1));\n' +
    // White water: caps where a crest meets a gust, and the wash round everything that breaks the surface.
    '  float cap = clamp((b.z * 0.62 + a.z * 1.15 + gust * 0.42 - fK.y) * 7.0, 0.0, 1.0);\n' +
    '  float wash = clamp((0.35 - vD.x * 0.50 + fK.w * 0.8 + (a.z + b.z) * 2.4) * 1.5, 0.0, 1.0) * vD.y;\n' +
    '  col = mix(col, mix(fHor, fHorS, 0.2) * (0.72 + 0.26 * sunlit), max(cap * (0.25 + 0.5 * out1), wash * 0.9));\n' +
    // Haze. Over water it is a shade darker than the sky behind it, so the horizon is a line, not a blur.
    '  float f = clamp((d - fFog.x) * fFog.y, 0.0, 1.0);\n' +
    '  f = f * f * (3.0 - 2.0 * f);\n' +
    '  col = mix(col, hor * vec3(0.925, 0.955, 0.98), f);\n' +
    '  col = mix(col, vMurk.rgb, vMurk.a);\n' +
    '  gl_FragColor = vec4(col, 1.0);\n' +
    '}\n';

  /*
   * Surf: a ribbon along the waterline. V is metres from the still waterline, up the beach positive
   * (rock coast squeezes it). Waves march up it: a face that darkens as it stands up, a bright edge
   * where it breaks, torn foam left behind, and a sheet that runs up the sand and drains away.
   */
  function surfVS() {
    return VS_HEAD +
    'attribute vec4 aPos;\n' +       // x, y, z, metres along
    'attribute vec4 aV;\n' +         // V, rockiness, strength, phase wobble
    'uniform mat4 uVP;\n' +
    'uniform vec3 uOff;\n' +
    'uniform float uT;\n' +
    R3.fogGlsl +
    'varying HP vec4 vUV;\n' +
    'varying vec4 vS;\n' +           // V, rock, strength, wobble
    'varying vec4 vFog;\n' +
    'varying vec2 vFar;\n' +         // 0 near, 1 where a breaker is a pixel or two: its edges widen; how far up the sheet runs here
    'void main() {\n' +
    '  vec3 p = aPos.xyz + uOff;\n' +
    '  float d = max(length(p), 0.01);\n' +
    '  vFar = vec2(clamp(d * 0.0016 - 0.06, 0.0, 1.0), 0.6 * sin(aPos.w * 0.05027 + aV.w * 5.0) + 0.4 * sin(aPos.w * 0.11938 + 1.0));\n' +
    '  gl_Position = uVP * vec4(p, 1.0);\n' +
    '  float V = aV.x * 212.5 - 180.0;\n' +
    // Short bends on top of the long ones (whole numbers of them to a kilometre), so no crest is ruled.
    '  vS = vec4(V, aV.y, aV.z, aV.w * 2.0 + 0.060 * sin(aPos.w * 0.04398) + 0.045 * sin(aPos.w * 0.08168 + 2.0));\n' +
    '  vUV = vec4(aPos.w * ' + g(1 / FOAM_M) + ', V * ' + g(1 / FOAM_M) + ', aPos.w * 0.008, V * 0.004);\n' +
    '  vFog = vec4(fogCol(p / d), fogAmt(p));\n' +
    '}\n';
  }

  var SURF_FS = FS_HEAD +
    'uniform sampler2D uTex;\n' +
    'uniform vec3 fFoam;\n' +
    'uniform vec3 fDark;\n' +
    'uniform HP vec2 fT;\n' +         // the breakers\' phase and the swash\'s, both wrapped at whole waves
    'varying HP vec4 vUV;\n' +
    'varying vec4 vS;\n' +
    'varying vec4 vFog;\n' +
    'varying vec2 vFar;\n' +
    'void main() {\n' +
    '  float V = vS.x;\n' +
    '  HP float ph = fT.x - vS.w - V * 0.0263;\n' +       // a wave every 38 m
    '  HP float n = floor(ph + 0.36);\n' +
    '  float x = ph - n;\n' +                          // 0 at the crest, growing seaward behind it, to 0.64; below 0 ahead of it
    '  vec3 w = texture2D(uTex, vUV.zw + vec2(n * 0.381, n * 0.217), 3.5).rgb;\n' +
    '  vec3 t = texture2D(uTex, vUV.xy + vec2(0.0, -x * 0.35)).rgb;\n' +
    // The breaking edge: one line along the whole beach, now thick, now thin. Far out it swells from nothing.
    '  float zone = clamp((V + 78.0 + (w.g - 0.5) * 60.0) * 0.026, 0.0, 1.0);\n' +
    '  float inWater = clamp(1.0 - V * 0.25, 0.0, 1.0);\n' +
    '  float off = x < 0.0 ? x * (20.0 * vFar.x - 34.0) : x / ((0.03 + 0.13 * w.g * zone) * (1.0 + 0.9 * vFar.x));\n' +
    '  float line = clamp((1.0 - off) * 1.8, 0.0, 1.0) * zone * inWater * (1.0 - 0.45 * vS.y);\n' +
    // Behind it the foam tears: lengths of it with gaps, thinning to lace, gone before the next wave.
    '  float tail = clamp(1.0 - x * 1.75, 0.0, 1.0) * step(0.0, x);\n' +
    '  float dens = tail * (0.46 + 0.46 * clamp(V * 0.014 + 1.0, 0.0, 1.0)) * zone * clamp((w.r - 0.10) * 5.0, 0.0, 1.0) * inWater;\n' +
    // The water just ahead of a crest stands up a little darker, with no edge to it.
    '  float face = clamp(1.0 + x * 4.5, 0.0, 1.0) * clamp(1.0 - x * 9.0, 0.0, 1.0) * clamp((V + 150.0) * 0.012, 0.0, 1.0) * inWater;\n' +
    // The sheet that runs up the sand: its edge is the brightest line, the lace behind it thins as it drains.
    '  float run = 11.0 * (0.5 + 0.5 * sin(fT.y + vS.w * 9.0)) - 1.0 + vFar.y * 3.2;\n' +
    '  float up = clamp((V + 14.0) * 0.12, 0.0, 1.0) * clamp((run - V) * 1.3, 0.0, 1.0);\n' +
    '  dens = max(dens, up * (0.36 + 0.55 * clamp(1.0 - (run - V) * 0.22, 0.0, 1.0)));\n' +
    // Rock coast: no lines, only churned water heaving against the foot of the cliff.
    '  float rk = clamp((V + 62.0) * 0.019, 0.0, 1.0) * (0.55 + 0.30 * sin(fT.y * 2.0 + vS.w * 14.0 + vFar.y * 2.0)) * (1.0 + 0.45 * vFar.y);\n' +
    '  dens = mix(dens, rk, vS.y);\n' +
    '  float lace = mix(t.r, t.g, clamp(dens * 1.2 - 0.3, 0.0, 1.0));\n' +
    '  lace = mix(lace, 0.5, vFar.x * 0.6);\n' +
    '  float foam = clamp((lace - 1.0 + dens * 1.36) * (2.0 - 0.8 * vFar.x), 0.0, 1.0);\n' +
    '  float rim = clamp(1.0 - abs(run - V - 0.9) * (0.75 - 0.4 * vFar.x), 0.0, 1.0) * clamp((V + 14.0) * 0.12, 0.0, 1.0) * (1.0 - vS.y);\n' +
    '  foam = max(foam, max(line * (0.72 + 0.4 * t.g), rim * (0.45 + 0.5 * t.g)));\n' +
    '  foam = min(foam, 1.0);\n' +
    // Wet sand up to the highest the sheet has reached.
    '  float wet = clamp((13.0 + vFar.y * 3.2 - V) * 0.4, 0.0, 1.0) * clamp((V + 3.0) * 0.3, 0.0, 1.0) * 0.34 * (1.0 - vS.y);\n' +
    '  float dk = max(face * 0.20 * (1.0 - vS.y), wet);\n' +
    '  float al = max(foam * 0.96, dk) * vS.z;\n' +
    '  vec3 c = mix(fDark, fFoam * (0.80 + 0.26 * t.g), foam);\n' +
    '  gl_FragColor = vec4(mix(c, vFog.rgb, vFog.a), al * (1.0 - vFog.a * 0.8));\n' +
    '}\n';

  /* The top of the marine layer: two layers of billows, lit softly, torn to nothing along its rim. */
  function deckVS() {
    return VS_HEAD +
    'attribute vec3 aPos;\n' +
    'attribute vec4 aS;\n' +         // cover (0..2), the light on this slope, the slope itself across and along
    'uniform mat4 uVP;\n' +
    'uniform vec3 uOff;\n' +
    'uniform vec4 uD;\n' +           // scroll of the two layers
    // x: 1 = the lens is close to the top, so it thins out right in front; y: 1 = the lens is in the very
    // surface; z: 1 = the body further off is drawn solid, so the thin part must have closed by then.
    'uniform vec3 uNear;\n' +
    R3.fogGlsl +
    'varying HP vec4 vUV;\n' +
    'varying vec4 vS;\n' +
    'varying vec4 vFog;\n' +
    'varying vec3 vRim;\n' +
    'varying vec2 vN;\n' +          // how much of the large billows and of the small ones shows: none underfoot
    'void main() {\n' +
    '  vec3 p = aPos + uOff;\n' +
    '  gl_Position = uVP * vec4(p, 1.0);\n' +
    '  float d = length(p);\n' +
    '  vec3 v = p / max(d, 0.01);\n' +
    '  vUV = vec4(p.xz * ' + g(1 / DECK_M1) + ' + uD.xy, vec2(p.x * 0.94 + p.z * 0.34, p.z * 0.94 - p.x * 0.34) * ' + g(1 / DECK_M2) + ' + uD.zw);\n' +
    '  float close = clamp(d * 0.011 - 0.2, 0.0, 1.0);\n' +
    '  vN = clamp(vec2(d * 0.0075 - 0.45, d * 0.0024 - 0.36), 0.0, 1.0);\n' +
    // Seen edge-on it is thin: close by, a slope that turns away fades into what lies behind it instead
    // of ending in a line.
    '  vec2 g = (aS.zw - 0.5) * 1.6;\n' +
    '  float turn = clamp((-v.y - g.x * v.x - g.y * v.z) * mix(9.0 + d * 0.06, 5.0 + max(d - 250.0, 0.0) * 0.08, uNear.y) + 0.6 - 0.6 * uNear.y, 0.0, 1.0);\n' +
    '  turn = max(turn, uNear.z * clamp(d * 0.022 - 1.5, 0.0, 1.0));\n' +
    // It thins away into the haze before the last kilometres, which are not drawn.
    '  vS = vec4(aS.x * 2.0 * mix(1.0, close, uNear.x) * clamp((6100.0 - d) * 0.0012, 0.0, 1.0), aS.y, turn, clamp(1.0 - abs(v.y) * 2.5, 0.0, 1.0));\n' +
    // From underneath there is no surface to see, only murk: what is left of it lies along the horizon.
    '  vS.x *= clamp(1.25 - p.y / (abs(p.z) + 150.0) * 22.0, 0.0, 1.0);\n' +
    '  float s = max(dot(v, uSun), 0.0);\n' +
    '  vRim = uFogB * s * s * s;\n' +
    '  vFog = vec4(fogCol(v), fogAmt(p));\n' +
    '}\n';
  }

  var DECK_FS = FS_HEAD +
    '#define MEAN vec3(0.688, 0.429, 0.500)\n' +
    'uniform sampler2D uTex;\n' +
    'uniform vec3 fLit;\n' +
    'uniform vec3 fAmb;\n' +
    'uniform float fLow;\n' +
    'uniform float fNear;\n' +
    'varying HP vec4 vUV;\n' +
    'varying vec4 vS;\n' +
    'varying vec4 vFog;\n' +
    'varying vec3 vRim;\n' +
    'varying vec2 vN;\n' +
    'void main() {\n' +
    '  vec3 a = mix(MEAN, texture2D(uTex, vUV.xy).rgb, vN.x);\n' +
    '  vec3 b = mix(MEAN, texture2D(uTex, vUV.zw).rgb, vN.y);\n' +
    '  float l = mix(a.r * 0.62 + b.r * 0.38, a.g * 0.62 + b.g * 0.38, fLow);\n' +
    '  float hi = a.b * 0.6 + b.b * 0.4;\n' +
    '  l = (0.22 + 0.78 * l) * (0.62 + 0.52 * vS.y);\n' +
    '  vec3 c = fLit * l + fAmb * (0.74 + 0.30 * hi);\n' +
    '  c += vRim * (0.10 + 0.34 * hi * vS.w);\n' +
    '  float al = clamp((vS.x * 1.28 + (hi - 0.5) * 1.5 - 0.62) * 1.55, 0.0, 1.0);\n' +
    '  al *= mix(1.0, vS.z, fNear);\n' +
    '  c = mix(c, vFog.rgb, vFog.a);\n' +
    '  gl_FragColor = vec4(c, al);\n' +
    '}\n';

  /* Clouds, shreds of mist and the sun\'s glow: cards, premultiplied, so one draw does both kinds. */
  function cardVS() {
    return VS_HEAD +
    'attribute vec3 aPos;\n' +
    'attribute vec4 aT;\n' +         // u, v (of 256), kind (0 cloud, 1 glow), how far forward its depth is pulled
    'attribute vec4 aCol;\n' +       // tint, alpha
    'uniform mat4 uVP;\n' +
    'uniform vec3 uLit;\n' +
    'uniform vec3 uAmb;\n' +
    'uniform vec3 uGlowC;\n' +
    R3.fogGlsl +
    'varying HP vec2 vUV;\n' +
    'varying vec4 vLit;\n' +
    'varying vec3 vAmb;\n' +
    'varying vec4 vFog;\n' +
    'varying vec4 vRim;\n' +
    'void main() {\n' +
    '  gl_Position = uVP * vec4(aPos, 1.0);\n' +
    // Mist lies on the fog and the water: tested as if it hung nearer, it never ends in a cut line.
    '  if (aT.w > 0.0) {\n' +
    '    vec4 q = uVP * vec4(aPos * (1.0 - min(aT.w * 510.0 / max(length(aPos), 1.0), 0.75)), 1.0);\n' +
    '    gl_Position.z = q.z / q.w * gl_Position.w;\n' +
    '  }\n' +
    '  vUV = aT.xy * 0.99609375;\n' +
    '  vec3 v = normalize(aPos);\n' +
    '  float s = max(dot(v, uSun), 0.0);\n' +
    '  float s4 = s * s * s * s;\n' +
    '  float f = fogAmt(aPos);\n' +
    '  if (aT.z > 0.5) {\n' +
    '    vLit = vec4(0.0, 0.0, 0.0, aCol.a);\n' +
    '    vAmb = aCol.rgb;\n' +
    '    vRim = vec4(0.0);\n' +
    '    vFog = vec4(0.0);\n' +
    '  } else {\n' +
    '    vLit = vec4(uLit * aCol.rgb, aCol.a);\n' +
    '    vAmb = uAmb * aCol.rgb;\n' +
    '    vRim = vec4(uGlowC * (s4 * s4 * 0.9 + s4 * 0.25), 1.0);\n' +
    '    vFog = vec4(fogCol(v), f);\n' +
    // A cloud above the fog is behind it for anyone inside.
    '    if (aT.w <= 0.0) {\n' +
    '      vLit.a *= 1.0 - uFogL.z * step(0.0, uFogL.x) * 0.92;\n' +
    '    }\n' +
    '  }\n' +
    '}\n';
  }

  var CARD_FS = FS_HEAD +
    'uniform sampler2D uTex;\n' +
    'uniform float fLow;\n' +
    'varying HP vec2 vUV;\n' +
    'varying vec4 vLit;\n' +
    'varying vec3 vAmb;\n' +
    'varying vec4 vFog;\n' +
    'varying vec4 vRim;\n' +
    'void main() {\n' +
    '  vec4 t = texture2D(uTex, vUV);\n' +
    '  vec3 c = vLit.rgb * (0.08 + 0.92 * mix(t.r, t.g, fLow)) + vAmb * t.b;\n' +
    '  c += vRim.rgb * (0.10 + 0.25 * (1.0 - t.a));\n' +
    '  c = mix(c, vFog.rgb, vFog.a);\n' +
    '  float a = t.a * vLit.a;\n' +
    '  gl_FragColor = vec4(c * a, a * vRim.a);\n' +
    '}\n';

  /* The sky: three stops of colour by height, per vertex, and one look at the painted high cloud. */
  function skyVS() {
    return VS_HEAD +
    'attribute vec3 aDir;\n' +
    'attribute vec3 aUV;\n' +       // z: 1 in the strip of banks along the horizon
    'uniform mat4 uVP;\n' +
    'uniform vec3 uZen;\n' +
    'uniform vec3 uMid;\n' +         // half-way up, away from the sun and toward it
    'uniform vec3 uMidS;\n' +
    'uniform vec3 uGlowC;\n' +
    'uniform vec3 uHiC;\n' +         // high cloud away from the sun, and toward it
    'uniform vec3 uHiS;\n' +
    'uniform vec3 uBankL;\n' +
    'uniform vec3 uBankS;\n' +
    'uniform float uDrift;\n' +
    R3.fogGlsl +
    'varying vec3 vCol;\n' +
    'varying vec3 vHi;\n' +
    'varying vec3 vBl;\n' +
    'varying vec3 vBs;\n' +
    'varying vec4 vMurk;\n' +
    'varying HP vec2 vUV;\n' +
    'varying float vBank;\n' +
    'void main() {\n' +
    '  vec3 d = aDir;\n' +
    '  vBank = aUV.z;\n' +
    '  gl_Position = (uVP * vec4(d * 50.0, 1.0)).xyww;\n' +
    '  float up = max(d.y, 0.0);\n' +
    '  float s = max(dot(d, uSun), 0.0);\n' +
    '  float s2 = s * s;\n' +
    '  float s6 = s2 * s2 * s2;\n' +
    '  vec3 h = fogClear(d);\n' +
    '  float w = 0.5 + 0.5 * dot(d, uSun);\n' +
    '  float w2 = w * w;\n' +
    '  vec3 c = mix(h, mix(uMid, uMidS, w2 * w), 1.0 - exp(-up * 9.0));\n' +
    '  c = mix(c, uZen, 1.0 - exp(-up * 2.1));\n' +
    '  c += uGlowC * (s6 * s6 * 0.34 + s2 * s2 * 0.15) * (1.0 - up * 0.5);\n' +
    '  vCol = c;\n' +
    '  vHi = mix(uHiC, uHiS, w2 * (0.8 + 0.2 * s6));\n' +
    '  vBl = mix(uBankL, h, 0.30) + uGlowC * s6 * 0.2;\n' +
    '  vBs = mix(uBankS, h, 0.45);\n' +
    '  vUV = vec2(aUV.x + uDrift, aUV.y);\n' +
    '  vMurk = vec4(0.0);\n' +
    '  if (uFogL.z > 0.001) {\n' +
    '    float t = d.y > 0.01 ? exp(-uFogL.y * max(uFogL.x, 0.0) / d.y) : 0.0;\n' +
    '    vMurk = vec4(fogIn(d), (1.0 - t * (1.0 - 0.75 * uFogL.z * step(0.0, uFogL.x))) * uFogL.z);\n' +
    '  }\n' +
    '}\n';
  }

  var SKY_FS = FS_HEAD +
    'uniform sampler2D uTex;\n' +
    'uniform vec4 fA;\n' +           // how much of each of the three high skies, how much bank
    'varying vec3 vCol;\n' +
    'varying vec3 vHi;\n' +
    'varying vec3 vBl;\n' +
    'varying vec3 vBs;\n' +
    'varying vec4 vMurk;\n' +
    'varying HP vec2 vUV;\n' +
    'varying float vBank;\n' +
    'void main() {\n' +
    '  vec3 t = texture2D(uTex, vUV).rgb;\n' +
    '  vec3 c = mix(vCol, vHi, clamp(dot(t, fA.xyz), 0.0, 1.0) * (1.0 - vBank));\n' +
    '  c = mix(c, mix(vBs, vBl, t.r), t.g * fA.w * vBank);\n' +
    '  gl_FragColor = vec4(mix(c, vMurk.rgb, vMurk.a), 1.0);\n' +
    '}\n';

  /* ---------------- textures ---------------- */

  function flat(r, gg, b, a) {
    var t = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([r, gg, b, a]));
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
    return t;
  }

  /**
   * Decodes one painted texture and swaps it in when it is there; until then a flat stand-in is bound.
   * chain: the picture holds a whole mip chain (level 0 on the left, the rest down the right).
   */
  function load(name, src, opt) {
    var ctx = gl;
    var img = new Image();
    img.onload = function () {
      if (ctx !== gl || gl.isContextLost()) {
        return;
      }
      var t = gl.createTexture();
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, t);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
      gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
      var fmt = opt.alpha ? gl.RGBA : gl.RGB;
      if (opt.chain) {
        var n = img.height;
        var y = 0;
        for (var l = 0, s = n; s >= 1; l++, s >>= 1) {
          var c = document.createElement('canvas');
          c.width = s;
          c.height = s;
          c.getContext('2d').drawImage(img, l ? n : 0, l ? y : 0, s, s, 0, 0, s, s);
          gl.texImage2D(gl.TEXTURE_2D, l, fmt, fmt, gl.UNSIGNED_BYTE, c);
          if (l) {
            y += s;
          }
        }
      } else {
        gl.texImage2D(gl.TEXTURE_2D, 0, fmt, fmt, gl.UNSIGNED_BYTE, img);
        gl.generateMipmap(gl.TEXTURE_2D);
      }
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, opt.min || gl.LINEAR_MIPMAP_NEAREST);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, opt.clampS ? gl.CLAMP_TO_EDGE : gl.REPEAT);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, opt.clampT ? gl.CLAMP_TO_EDGE : gl.REPEAT);
      var old = tex[name];
      tex[name] = t;
      if (name === 'shade') {
        R3.tex.cloudShade = t;
      }
      if (old) {
        gl.deleteTexture(old);
      }
      api.loaded++;
    };
    img.onerror = function () {
      api.failed.push(name);
    };
    img.src = src;
  }

  /* ---------------- fixed geometry ---------------- */

  function mesh(floats, idx) {
    var vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, floats, gl.STATIC_DRAW);
    var ibo = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, idx, gl.STATIC_DRAW);
    return { vbo: vbo, ibo: ibo, count: idx.length };
  }

  /**
   * Dome: rings crowded near the horizon, where the colours turn. u runs twice round the sky. The
   * lowest rings look at the strip of cloud banks (rows 0-39 of the picture), the rest at the high cloud.
   */
  function buildDome() {
    var BANK = 0.081;              // sin(elevation) where the strip ends: BANK_V * 0.6 in bake_sky.py
    var ys = [-0.25, -0.03, 0, 0.02, 0.05, BANK, BANK, 0.11, 0.15, 0.20, 0.27, 0.36, 0.47, 0.60, 0.78, 0.93, 1.0];
    var seg = 48;
    var f = [];
    var idx = [];
    for (var r = 0; r < ys.length; r++) {
      var rad = Math.sqrt(Math.max(0, 1 - ys[r] * ys[r]));
      var strip = r <= 5;
      var v = strip ? (0.5 + 39 * clamp(ys[r] / BANK, 0, 1)) / 256
        : (44 + 212 * clamp((ys[r] / 0.6 - BANK / 0.6) / (1 - BANK / 0.6), 0.002, 0.996)) / 256;
      for (var s = 0; s <= seg; s++) {
        var a = (s / seg) * Math.PI * 2;
        f.push(Math.cos(a) * rad, ys[r], Math.sin(a) * rad, (s / seg) * 2, v, strip ? 1 : 0);
      }
    }
    for (var r2 = 0; r2 < ys.length - 1; r2++) {
      if (r2 === 5) {
        continue;
      }
      for (var s2 = 0; s2 < seg; s2++) {
        var i0 = r2 * (seg + 1) + s2;
        var i1 = i0 + seg + 1;
        idx.push(i0, i1, i0 + 1, i0 + 1, i1, i1 + 1);
      }
    }
    return mesh(new Float32Array(f), new Uint16Array(idx));
  }

  /**
   * The far sea: a flat ring that takes over from the kilometres' own water where the haze has eaten
   * its colour, then one whose outer edge is at eye level - the real horizon.
   */
  function buildSkirt() {
    var seg = 60;
    var RAD = [SEA_FAR - 100, 8600, 10700];
    var buf = new ArrayBuffer((seg + 1) * 3 * 16);
    var f = new Float32Array(buf);
    var b = new Uint8Array(buf);
    var idx = [];
    for (var s = 0; s <= seg; s++) {
      var a = (s / seg) * Math.PI * 2;
      for (var k = 0; k < 3; k++) {
        var i = s * 3 + k;
        var r = RAD[k];
        f[i * 4] = Math.cos(a) * r;
        f[i * 4 + 1] = 60;
        f[i * 4 + 2] = Math.sin(a) * r;
        b[i * 16 + 12] = 0;
        b[i * 16 + 15] = k === 2 ? 255 : 0;
      }
      if (s < seg) {
        for (var j = s * 3; j < s * 3 + 2; j++) {
          idx.push(j, j + 3, j + 1, j + 1, j + 3, j + 4);
        }
      }
    }
    return mesh(new Uint8Array(buf), new Uint16Array(idx));
  }

  /* ---------------- set-up ---------------- */

  function init(context) {
    gl = context;
    api.loaded = 0;
    api.failed = [];
    var F = R3.fogUniforms;
    progs.sea = R3.program(seaVS(), SEA_FS, ['aPos', 'aS'],
      ['uVP', 'uOff', 'uW', 'uShade', 'uTex', 'uSh', 'fSun', 'fSunCol', 'fDeep', 'fSand', 'fHor', 'fHorS', 'fZen', 'fK', 'fFog'].concat(F));
    progs.surf = R3.program(surfVS(), SURF_FS, ['aPos', 'aV'], ['uVP', 'uOff', 'uTex', 'fFoam', 'fDark', 'fT'].concat(F));
    progs.deck = R3.program(deckVS(), DECK_FS, ['aPos', 'aS'], ['uVP', 'uOff', 'uD', 'uNear', 'uTex', 'fLit', 'fAmb', 'fLow', 'fNear'].concat(F));
    progs.card = R3.program(cardVS(), CARD_FS, ['aPos', 'aT', 'aCol'], ['uVP', 'uLit', 'uAmb', 'uGlowC', 'uTex', 'fLow'].concat(F));
    progs.sky = R3.program(skyVS(), SKY_FS, ['aDir', 'aUV'],
      ['uVP', 'uZen', 'uMid', 'uMidS', 'uGlowC', 'uHiC', 'uHiS', 'uBankL', 'uBankS', 'uDrift', 'uTex', 'fA'].concat(F));
    tex = { sea: flat(128, 128, 128, 255), shade: flat(255, 128, 100, 255), foam: flat(128, 128, 128, 255),
      deck: flat(170, 140, 128, 255), clouds: flat(0, 0, 0, 0), sky: flat(0, 0, 0, 255) };
    R3.tex.cloudShade = tex.shade;
    load('sea', TEXSKY_SEA, { chain: true });
    load('shade', TEXSKY_SHADE, {});
    load('foam', TEXSKY_FOAM, {});
    load('deck', TEXSKY_DECK, {});
    load('clouds', TEXSKY_CLOUDS, { alpha: true, clampS: true, clampT: true, min: gl.LINEAR_MIPMAP_LINEAR });
    load('sky', TEXSKY_SKY, { clampT: true });
    dome = buildDome();
    skirt = buildSkirt();
    cards = new R3.DynBuffer(3000);
    ink32 = new Uint32Array(cards.mb.buf);
  }

  /* ---------------- building a kilometre: water, surf, fog deck ---------------- */

  var MAXV = 2600;
  var sBuf = new ArrayBuffer(MAXV * 20);
  var sF = new Float32Array(sBuf);
  var sB = new Uint8Array(sBuf);
  var sI = new Uint16Array(MAXV * 6);
  var vMap = null;

  function put(nv, nf, bytes, ni) {
    var vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(sBuf, 0, nv * bytes), gl.STATIC_DRAW);
    var ibo = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, sI.subarray(0, ni), gl.STATIC_DRAW);
    return { vbo: vbo, ibo: ibo, count: ni };
  }

  /** Water wherever the ground dips under the sea, on the terrain\'s own grid, so both agree on the shore. */
  function buildSea(ch) {
    var NCc = UCOLS.length;
    if (!vMap) {
      vMap = new Int16Array((ROWS + 1) * NCc);
    }
    vMap.fill(-1);
    var nv = 0;
    var ni = 0;
    for (var r = 0; r < ROWS; r++) {
      for (var c = 0; c < NCc - 1; c++) {
        var i0 = r * NCc + c;
        var i1 = i0 + NCc;
        if (gridH[i0] > 0.02 && gridH[i0 + 1] > 0.02 && gridH[i1] > 0.02 && gridH[i1 + 1] > 0.02) {
          continue;
        }
        if (nv + 4 >= MAXV || ni + 6 >= sI.length) {
          break;
        }
        for (var k = 0; k < 4; k++) {
          var q = k < 2 ? i0 + k : i1 + k - 2;
          if (vMap[q] < 0) {
            var qr = k < 2 ? r : r + 1;
            var qc = c + (k & 1);
            var P = rowP[qr];
            vMap[q] = nv;
            sF[nv * 4] = rowShore[qr] + UCOLS[qc];
            sF[nv * 4 + 1] = -gridH[q];
            sF[nv * 4 + 2] = qr * RSTEP;
            var rocky = Math.max(clamp((P.cliffH - 24) / 22, 0, 1), P.whales > 0.6 ? 0.8 : 0);
            sB[nv * 16 + 12] = Math.round(rocky * 255);
            sB[nv * 16 + 13] = 0;
            sB[nv * 16 + 14] = 0;
            sB[nv * 16 + 15] = 0;
            nv++;
          }
        }
        // The same diagonal the terrain uses.
        sI[ni++] = vMap[i0]; sI[ni++] = vMap[i1]; sI[ni++] = vMap[i0 + 1];
        sI[ni++] = vMap[i0 + 1]; sI[ni++] = vMap[i1]; sI[ni++] = vMap[i1 + 1];
      }
    }
    ch.sea = ni ? put(nv, 4, 16, ni) : null;
  }

  /*
   * The surf ribbon and the rings round rocks, in surfScratch (world.js), 20 bytes a vertex.
   * V is stored in a byte as (V + 180) / 212.5.
   */
  function surfV(sb, x, y, zl, along, V, rock, strength, wob) {
    var i = sb.nv++;
    var o = i * 5;
    sb.f[o] = x;
    sb.f[o + 1] = y;
    sb.f[o + 2] = zl;
    sb.f[o + 3] = along;
    var co = i * 20 + 16;
    sb.u[co] = clamp(Math.round((V + 180) / 212.5 * 255), 0, 255);
    sb.u[co + 1] = clamp(Math.round(rock * 255), 0, 255);
    sb.u[co + 2] = clamp(Math.round(strength * 255), 0, 255);
    sb.u[co + 3] = clamp(Math.round(wob * 127.5), 0, 255);
    return i;
  }

  var SURF_FAR = 3200;
  // Across the ribbon, metres from the waterline.
  var SURF_V = [-178, -135, -95, -62, -34, -14, 0, 8, 16, 26];

  /** How far ahead or behind its neighbours the wave is here: long bends with short ones on top. */
  function surfWob(z) {
    return 1 + 0.52 * Math.sin(z * 0.0047) + 0.27 * Math.sin(z * 0.0131 + 1.3) + 0.07 * Math.sin(z * 0.031 + 0.4);
  }

  var surfU = new Float32Array(33);

  function buildSurf(sb, z0) {
    var n = SURF_V.length;
    var prev = -1;
    for (var r = 0; r <= ROWS; r++) {
      surfU[r] = NaN;
      var u0 = null;
      for (var c = COL0 - 6; c < COL0 + 7; c++) {
        var ha = gridH[r * NC + c];
        var hb = gridH[r * NC + c + 1];
        if (ha <= 0 && hb > 0) {
          u0 = UCOLS[c] + (UCOLS[c + 1] - UCOLS[c]) * (-ha / (hb - ha));
          break;
        }
      }
      if (u0 !== null) {
        surfU[r] = u0;
      }
    }
    for (r = 0; r <= ROWS; r++) {
      u0 = surfU[r];
      if (u0 !== u0 || !sb.room(n, n * 6)) {
        prev = -1;
        continue;
      }
      // Offshore the waves know nothing of every notch in the shoreline: they follow it smoothed. The
      // two ends of the kilometre stay on the shore itself, so neighbours meet.
      var sum = 0;
      var cnt = 0;
      var reach = Math.min(3, r, ROWS - r);
      for (var m = -reach; m <= reach; m++) {
        if (surfU[r + m] === surfU[r + m]) {
          sum += surfU[r + m];
          cnt++;
        }
      }
      var us = sum / cnt;
      var deep = -heightU(u0 - 70, rowZ[r], rowP[r]);
      var rock = clamp((deep - 5) / 8, 0, 1);
      var squeeze = lerp(1, 0.42, rock);
      var zl = rowZ[r] - z0;
      var wob = surfWob(rowZ[r]);
      var base = sb.nv;
      for (var k = 0; k < n; k++) {
        var V = SURF_V[k];
        var du = V * squeeze + (us - u0) * clamp(0.8 - V / 100, 0, 1);
        var y = 0.4;
        if (V > -30) {
          y = Math.max(0.4, gridAt(u0 + du, zl) + 0.45);
        }
        surfV(sb, rowShore[r] + u0 + du, y, zl, zl, V, rock, k === 0 || (k === n - 1) ? 0 : 1, wob);
      }
      if (prev >= 0) {
        for (var j = 0; j < n - 1; j++) {
          sb.tri(prev + j, base + j, prev + j + 1);
          sb.tri(prev + j + 1, base + j, base + j + 1);
        }
      }
      prev = base;
    }
  }

  /** White water working round something that stands in the sea. */
  function surfRing(sb, x, zl, r, width) {
    var seg = 14;
    if (!sb.room((seg + 1) * 3, seg * 12)) {
      return;
    }
    var base = sb.nv;
    var tiles = Math.max(1, Math.round((r + width) * Math.PI * 2 / FOAM_M)) * FOAM_M;
    var w = width * 1.7;
    for (var s = 0; s <= seg; s++) {
      var a = (s / seg) * Math.PI * 2;
      var ca = Math.cos(a);
      var sa = Math.sin(a);
      // Longer on the lee side, so the wash trails off a rock instead of circling it like a plate.
      var wid = w * (1 + 0.55 * ca) * (0.8 + 0.4 * hash2(Math.floor(x) + (s % seg), Math.floor(zl)));
      var al = (s / seg) * tiles;
      var wb = 1 + 0.3 * Math.sin(a * 2 + x);
      surfV(sb, x + ca * (r + wid), 0.42, zl + sa * (r + wid), al, -58, 1, 0, wb);
      surfV(sb, x + ca * (r + wid * 0.45), 0.45, zl + sa * (r + wid * 0.45), al, -26, 1, 0.9, wb);
      surfV(sb, x + ca * r * 0.92, 0.5, zl + sa * r * 0.92, al, 0, 1, 1, wb);
    }
    for (var q = 0; q < seg; q++) {
      for (var j = 0; j < 2; j++) {
        var i0 = base + q * 3 + j;
        sb.tri(i0, i0 + 3, i0 + 1);
        sb.tri(i0 + 1, i0 + 3, i0 + 4);
      }
    }
  }

  /* The fog deck. */

  var DU = [-7000, -5600, -4400, -3450, -2700, -2100, -1650, -1300, -1020, -800, -620, -480, -370, -280, -200, -130,
    -70, -15, 45, 110, 180, 260, 350, 460];
  var DROWS = 20;
  // Past this the body is a sliver of the screen: drawn once, blended, with its rim.
  var DECK_SPLIT = 1500;
  var DECK_FAR = 6100;

  /** How far in over the land the layer reaches at z: tongues in the low places, bare bluffs between. */
  function tongue(z) {
    return 70 + 300 * smooth01(vnoise(z * 0.0019, 9.7) * 0.9 + 0.42);
  }

  /** How much of a bank there is at z: 0 at its ends, 1 in its body. fogTopAt is this times the height. */
  function bankBody(z, top) {
    return clamp(top / (215 + 45 * Math.sin(z * 0.00011)), 0, 1);
  }

  /** The fog's top at u metres inland, before the land has its say; -40 in clear air. */
  function deckH(u, z) {
    var top = fogTopAt(z);
    if (top <= 0) {
      return -40;
    }
    var body = bankBody(z, top);
    // Long waves in the top of the layer: rollers across the route, wandering, and broad heaps.
    var bend = vnoise(u * 0.0009 + 1.7, z * 0.0012) * 5;
    var roll = Math.sin(z * 0.0212 + u * 0.0031 + bend) * 6.5 * (0.6 + vnoise(u * 0.0011 - 4.0, z * 0.0014))
      + vnoise(u * 0.0013 + 3.1, z * 0.0031) * 17 + vnoise(u * 0.0046 + 8.3, z * 0.0083) * 10;
    var far = u < -600 ? 1 + 0.2 * vnoise(u * 0.0011 + 5.3, z * 0.0017) : 1;
    var land = u > -60 ? 1 - 0.40 * smooth01((u + 60) / 420) : 1;
    return top * (1.25 - 0.25 * body) * land * far - 6 + roll * body;
  }

  function deckAt(x, z) {
    if (fogTopAt(z) <= 0) {
      return -40;
    }
    return deckH(x - shoreX(z), z);
  }

  /** The deck's cover: 0 nothing, 1 thick. Torn where the bank begins and ends and where it meets the land. */
  function deckCover(u, z, h, ground) {
    var a = smooth01((bankBody(z, fogTopAt(z)) - 0.05) / 0.80);
    if (u > -160) {
      a *= 1 - smooth01((u - tongue(z)) / 260 + 0.5);
      a *= smooth01((h - Math.max(0, ground) - 6) / 165);
    }
    if (u < -6000) {
      a *= 1 - (-6000 - u) / 1000;
    }
    return a;
  }

  /** The same over a world point, for the page: how much of the murk is there to be in. */
  function coverAt(x, z) {
    var top = fogTopAt(z);
    return top > 0 ? smooth01((bankBody(z, top) - 0.02) / 0.5) : 0;
  }

  var dH = new Float32Array((DROWS + 3) * DU.length);

  function buildDeck(ch, z0) {
    ch.deck = null;
    var any = false;
    for (var r = 0; r <= 10 && !any; r++) {
      any = fogTopAt(z0 + r * 100) > 0;
    }
    if (!any) {
      return 0;
    }
    var n = DU.length;
    var step = CHUNK / DROWS;
    // One row more at each end, so slopes agree across the join.
    for (var a = 0; a < DROWS + 3; a++) {
      var za = z0 + (a - 1) * step;
      for (var c = 0; c < n; c++) {
        dH[a * n + c] = deckH(DU[c], za);
      }
    }
    var sun = SUN_TMP;
    sunAt(z0 + CHUNK / 2, sun);
    // A low sun would leave every far slope black: a cloud scatters, so the light wraps round.
    var sl = Math.max(0.25, sun[1]);
    var nv = 0;
    var tops = 0;
    var rowLow = new Float32Array(DROWS + 1).fill(999);
    var rowHigh = new Float32Array(DROWS + 1).fill(-99);
    var topN = 0;
    var high = 0;
    for (var r1 = 0; r1 <= DROWS; r1++) {
      var zl = r1 * step;
      var z = z0 + zl;
      var sx = shoreX(z);
      for (var c1 = 0; c1 < n; c1++) {
        var i = (r1 + 1) * n + c1;
        var h = dH[i];
        var ca = Math.max(0, c1 - 1);
        var cb = Math.min(n - 1, c1 + 1);
        var gx = (dH[i - c1 + cb] - dH[i - c1 + ca]) / (DU[cb] - DU[ca]);
        var gz = (dH[i + n] - dH[i - n]) / (2 * step);
        var ground = DU[c1] > -160 ? gridAt(DU[c1], zl) : -50;
        var cover = deckCover(DU[c1], z, h, ground);
        var lit = (-gx * 2.4 * sun[0] + sl - gz * 2.4 * sun[2]) / Math.sqrt(1 + 6 * (gx * gx + gz * gz));
        sF[nv * 4] = sx + DU[c1];
        sF[nv * 4 + 1] = Math.max(-3, h);
        sF[nv * 4 + 2] = zl;
        sB[nv * 16 + 12] = Math.round(clamp(cover, 0, 1) * 255);
        if (cover > 0.2) {
          rowLow[r1] = Math.min(rowLow[r1], h);
          rowHigh[r1] = Math.max(rowHigh[r1], h);
        }
        if (cover > 0.5) {
          tops += h;
          topN++;
          high = Math.max(high, h);
        }
        sB[nv * 16 + 13] = Math.round(clamp(0.16 + 0.62 * lit / Math.max(0.35, sl + 0.12), 0, 1) * 255);
        sB[nv * 16 + 14] = Math.round(clamp(0.5 - gx / 1.6, 0, 1) * 255);
        sB[nv * 16 + 15] = Math.round(clamp(0.5 - gz / 1.6, 0, 1) * 255);
        nv++;
      }
    }
    // The solid body first, then the rim that needs blending.
    var rowsAt = new Uint16Array(DROWS + 1);
    var rimAt = new Uint16Array(DROWS + 1);
    var ni = 0;
    var solid = 0;
    for (var pass = 0; pass < 2; pass++) {
      // Far rows first: the rim is blended back to front.
      for (var r2 = DROWS - 1; r2 >= 0; r2--) {
        (pass === 0 ? rowsAt : rimAt)[r2 + 1] = ni;       // where the indices nearer than this row begin
        for (var c2 = 0; c2 < n - 1; c2++) {
          var i0 = r2 * n + c2;
          var q0 = sB[i0 * 16 + 12];
          var q1 = sB[(i0 + 1) * 16 + 12];
          var q2 = sB[(i0 + n) * 16 + 12];
          var q3 = sB[(i0 + n + 1) * 16 + 12];
          var lo = Math.min(q0, q1, q2, q3);
          if (Math.max(q0, q1, q2, q3) < 28 || (lo >= 202) !== (pass === 0)) {
            continue;
          }
          sI[ni++] = i0; sI[ni++] = i0 + n; sI[ni++] = i0 + 1;
          sI[ni++] = i0 + 1; sI[ni++] = i0 + n; sI[ni++] = i0 + n + 1;
        }
      }
      if (pass === 0) {
        solid = ni;
        rowsAt[0] = ni;
      }
      rimAt[0] = ni;
    }
    if (ni) {
      ch.deck = put(nv, 4, 16, ni);
      ch.deck.solid = solid;
      ch.deck.top = tops / Math.max(1, topN);
      ch.deck.high = high;            // the highest hump: from any lower its underside would show
      // Does it roof over the whole surf line? Then the surf need not be drawn from above. And if it lies
      // over all the water but the outermost column, which the far ring fills, nor need the sea.
      var roof = true;
      var lid = true;
      for (var r3 = 0; r3 <= DROWS; r3++) {
        for (var c3 = 1; c3 <= 18; c3++) {
          if (sB[(r3 * n + c3) * 16 + 12] < 202) {
            lid = false;
            roof = roof && c3 < 13;
          }
        }
      }
      ch.deck.roof = roof;
      ch.deck.lid = lid;
      ch.deck.rows = rowsAt;
      ch.deck.rim = rimAt;
      ch.deck.rowLow = rowLow;
      ch.deck.rowHigh = rowHigh;
      planShreds(ch, z0);
      planFront(ch, z0);
    }
    return 300;
  }

  /* ---------------- clouds and shreds of fog: planned per kilometre, drawn as cards ---------------- */

  // Cells of the atlas, cropped to the cloud painted in each: u0, v0, u1, v1 in 256ths, width over height, and how much of the cell the
  // cloud fills (across, and its top), so a card can be laid exactly over the lumps it stands for.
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

  /** One cumulus, from the lumps the page tests against: its main card and two smaller ones off its shoulder. */
  function planCloud(ch, L, storm, seed) {
    var x0 = 1e9;
    var x1 = -1e9;
    var y0 = 1e9;
    var y1 = -1e9;
    var zc = 0;
    for (var i = 0; i < L.length; i += 4) {
      x0 = Math.min(x0, L[i] - L[i + 3]);
      x1 = Math.max(x1, L[i] + L[i + 3]);
      y0 = Math.min(y0, L[i + 1] - L[i + 3] * 0.6);
      y1 = Math.max(y1, L[i + 1] + L[i + 3]);
      zc += L[i + 2];
    }
    zc /= L.length / 4;
    var w = (x1 - x0) * 1.10;
    var h = (y1 - y0) * 1.05;
    var cx = (x0 + x1) / 2;
    var k = hash2(seed, 5);
    var k2 = hash2(seed, 6);
    var side = k2 > 0.5 ? 1 : -1;
    var away = Math.abs(cx - pathX(zc));
    if (storm) {
      addCard(ch, cx, y0, zc, w * 1.25, h * 0.95, k > 0.5 ? 1 : 0, 1, 1);
      addCard(ch, cx + side * w * 0.45, y0 + h * 0.02, zc - w * 0.3, w * 0.8, h * 0.4, k > 0.3 ? 1 : 0, 1, 0.95);
    } else if (k < 0.20 && away > 1300) {
      // One in five heaps up: a tower with a broad shoulder of cloud at its foot, and a smaller neighbour.
      var tall = 1.5 + 0.9 * k2;
      addCard(ch, cx, y0, zc, w * tall, h * tall * 1.15, k > 0.1 ? 2 : 3, 0, 1);
      addCard(ch, cx + side * w * tall * 0.52, y0 - 4, zc - w * 0.4, w * tall * 1.15, h * tall * 0.52, k > 0.1 ? 0 : 1, 0, 1);
      addCard(ch, cx - side * w * tall * 0.95, y0 + 6, zc + w * 0.5, w * 0.9, h * 0.5, 5, 0, 0.95);
    } else if (k < 0.48 || away < 800) {
      addCard(ch, cx, y0, zc, w * 1.15, h * 0.88, k2 > 0.5 ? 1 : 0, 0, 1);
      addCard(ch, cx + side * w * 0.72, y0 + 3, zc - w * 0.35, w * 0.7, h * 0.36, k > 0.3 ? 4 : 5, 0, 0.95);
    } else {
      addCard(ch, cx, y0, zc, w * 0.95, w * 0.30, k2 > 0.5 ? 4 : 5, 0, 0.97);
    }
  }

  /** Fair-weather scraps between the clouds that count: small, flat, in loose flocks with clear sky between. */
  function planScraps(ch) {
    var rng = new Rng(Math.floor(ch.z0 / 100) + 4411);
    var many = Math.round(1 + 6 * smooth01(vnoise(ch.z0 * 0.00041, 3.3) * 0.9 + 0.45));
    for (var i = 0; i < many; i++) {
      var z = ch.z0 + rng.range(0, CHUNK);
      var x = pathX(z) + (rng.next() < 0.6 ? -1 : 1) * (700 + 5200 * rng.next());
      var u = rng.next();
      var w = 90 + 230 * u * u;
      addCard(ch, x, rng.range(560, 900), z, w, w * rng.range(0.20, 0.32), rng.next() < 0.5 ? 4 : 5, 0, 0.72 + 0.25 * u);
    }
  }

  function addCard(ch, x, y, z, w, h, cell, storm, a) {
    var C = CELL[cell];
    // Stretch the cell so that the cloud painted in it, not its margins, is w by h.
    var cw = w / C[5];
    // Never far from the shape it was painted in: squeezed narrow, a heap turns into a spire.
    var chh = clamp(h / C[6], cw / C[4] * 0.72, cw / C[4] * 1.15);
    ch.cards.push({ x: x, y: y + chh * 0.46, z: z, hw: cw * 0.5, hh: chh * 0.5, cell: cell, storm: storm ? 1 : 0,
      a: a, near: Math.max(60, w * 0.35), drift: 0, far: 1e9, fog: 0 });
  }

  /** Torn mist along the rim of the deck and lying on its top. */
  function planShreds(ch, z0) {
    var rng = new Rng(Math.floor(z0 / 100) + 171);
    for (var i = 0; i < 12; i++) {
      var zl = rng.range(0, CHUNK);
      var u = i < 5 ? rng.range(-1100, 60) : rng.range(-2600, -300);
      var z = z0 + zl;
      var top = fogTopAt(z);
      // Over the thin ends of a bank a shred would be a smudge on the sea.
      if (top < 75) {
        continue;
      }
      var thin = 1 - smooth01((top - 80) / 120);
      var h = deckH(u, z);
      var w = rng.range(170, 380) * (1 + 0.8 * thin);
      ch.cards.push({ x: shoreX(z) + u, y: h + rng.range(-8, 8), z: z, hw: w * 0.5, hh: w * rng.range(0.10, 0.17) * (1 - 0.35 * thin),
        cell: WISP, odd: i & 1, storm: 0, a: 0.55 - 0.15 * thin, near: 130, drift: rng.range(3, 9),
        far: 4200, fog: 1 });
    }
  }

  /** The two ends of a bank are fronts: heaped billows stand along them instead of a bare slope. */
  function planFront(ch, z0) {
    var rng = new Rng(Math.floor(z0 / 100) + 977);
    for (var i = 0; i < 15; i++) {
      var zl = rng.range(0, CHUNK);
      var z = z0 + zl;
      var top = fogTopAt(z);
      var body = bankBody(z, top);
      var slope = Math.abs(fogTopAt(z + 60) - fogTopAt(z - 60)) / 120;
      var u = i % 3 ? rng.range(-2200, 20) : rng.range(-4600, -1800);
      var w = rng.range(170, 380) * (u < -1800 ? 1.25 : 1);
      if (slope < 0.10 || body < 0.10 || body > 0.93) {
        continue;
      }
      var h = deckH(u, z);
      var k = rng.next();
      addCard(ch, shoreX(z) + u, h - w * 0.20, z, w, w * rng.range(0.30, 0.42), k < 0.4 ? 4 : k < 0.8 ? 5 : 1, 0, 0.55 + 0.35 * body);
      var C = ch.cards[ch.cards.length - 1];
      C.near = 540;
      C.fog = 1;
      C.far = 6500;
    }
  }

  function sortCards(ch) {
    planScraps(ch);
    ch.cards.sort(function (p, q) { return q.z - p.z; });
  }

  /* ---------------- drawing ---------------- */

  function bind16(n) {
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 16, 0);
    gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 16, 12);
  }

  function bindTex(unit, t) {
    gl.activeTexture(gl.TEXTURE0 + unit);
    gl.bindTexture(gl.TEXTURE_2D, t);
  }

  var tm = { w: [0, 0, 0, 0], d: [0, 0, 0, 0], surf: 0, swash: 0, drift: 0 };

  /** Every scrolling phase, in doubles, wrapped before a shader sees it. */
  function step(cam, light, t) {
    // Waves run in from the sea: phase falls along each layer\'s own direction.
    tm.w[0] = wrap1(cam.x * W1.ax + cam.z * W1.az - t * 0.045);
    tm.w[1] = wrap1(cam.x * W1.bx + cam.z * W1.bz + t * 0.011);
    tm.w[2] = wrap1(cam.x * W2.ax + cam.z * W2.az - t * 0.023);
    tm.w[3] = wrap1(cam.x * W2.bx + cam.z * W2.bz - t * 0.004);
    var wx = t * 5.5;                // the wind, metres since the start
    var wz = t * 2.2;
    light.shade[0] = wrap1((cam.x - wx) / SHADE_M);
    light.shade[1] = wrap1((cam.z - wz) / SHADE_M);
    light.shade[2] = 1 / SHADE_M;
    tm.d[0] = wrap1((cam.x - wx * 0.8) / DECK_M1);
    tm.d[1] = wrap1((cam.z - wz * 0.8) / DECK_M1);
    tm.d[2] = wrap1(((cam.x - wx) * 0.94 + (cam.z - wz) * 0.34) / DECK_M2);
    tm.d[3] = wrap1(((cam.z - wz) * 0.94 - (cam.x - wx) * 0.34) / DECK_M2);
    // floor() of the breakers\' phase picks each wave\'s own pattern, whose steps (0.381, 0.217) close after 1000.
    tm.surf = (t * 0.135) % 1000;
    tm.swash = (t * 0.135 * Math.PI) % (Math.PI * 2);
    tm.drift = wrap1(t * 0.00012 + cam.z * 3.1e-6);
  }

  /**
   * In view, and not wholly behind the lens: a tall kilometre passes the box test for a while after that.
   * Only while the view points up the coast (cam.forward): turned to the side, it sees behind its own z.
   */
  function ahead(c, cam) {
    return c.visible && (!cam.forward || c.z0 + CHUNK > cam.z);
  }

  /** The solid layers after the land: the fog\'s body, the sea, the far sea and the sky. */
  function drawOpaque(E) {
    var cam = E.cam;
    var light = E.light;
    var list = E.chunks;
    var st = E.stats;
    var pr;
    gl.disable(gl.CULL_FACE);
    var top = topHere(E);
    var close = Math.abs(cam.y - top) < 50;
    if (cam.y > top) {
      pr = deckProg(E, 0);
      for (var i = 0; i < list.length; i++) {
        var D = list[i].deck;
        if (D && D.solid && ahead(list[i], cam)) {
          var body = deckBody(D, list[i].z0 - cam.z, close, cam.y);
          if (body) {
            drawDeck(pr, list[i], cam, 0, body, st);
          }
        }
      }
    }
    // ---- the sea ----
    pr = R3.use(progs.sea);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, cam.vp);
    E.setFog(pr);
    gl.uniform4fv(u.uW, tm.w);
    gl.uniform4fv(u.uShade, light.shade);
    gl.uniform1i(u.uTex, 0);
    gl.uniform1i(u.uSh, 1);
    bindTex(1, tex.shade);
    bindTex(0, tex.sea);
    gl.uniform3fv(u.fSun, light.sun);
    var lit = 1 - 0.85 * E.murk;
    gl.uniform3f(u.fSunCol, light.glint[0] * lit, light.glint[1] * lit, light.glint[2] * lit);
    gl.uniform3fv(u.fDeep, light.deep);
    gl.uniform3fv(u.fSand, light.bed);
    gl.uniform3fv(u.fHor, light.fogA);
    gl.uniform3fv(u.fHorS, light.fogB);
    gl.uniform3fv(u.fZen, light.wsky);
    gl.uniform4f(u.fK, light.wind, light.caps, light.shade[3], 0.30 * Math.sin(tm.swash * 2));
    gl.uniform4f(u.fFog, light.fog[0] * 0.001, light.fog[1] * 1000, light.mirror, light.low * (1 - light.storm));
    for (var s = 0; s < list.length; s++) {
      var c = list[s];
      if (!ahead(c, cam) || !c.sea || c.z0 - cam.z > SEA_FAR || (c.deck && c.deck.lid && cam.y > Math.max(top, c.deck.high) && c.z0 - cam.z > (close ? 130 : -1e9) && c.z0 - cam.z < DECK_FAR - 1900)) {
        continue;
      }
      gl.uniform3f(u.uOff, -cam.x, -cam.y, c.z0 - cam.z);
      gl.bindBuffer(gl.ARRAY_BUFFER, c.sea.vbo);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, c.sea.ibo);
      bind16();
      gl.drawElements(gl.TRIANGLES, c.sea.count, gl.UNSIGNED_SHORT, 0);
      st.draws++;
      st.tris += c.sea.count / 3;
    }
    gl.uniform3f(u.uOff, 0, -cam.y - 1, 0);
    gl.bindBuffer(gl.ARRAY_BUFFER, skirt.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, skirt.ibo);
    bind16();
    gl.drawElements(gl.TRIANGLES, skirt.count, gl.UNSIGNED_SHORT, 0);
    st.draws++;
    st.tris += skirt.count / 3;

    // ---- the sky ----
    gl.depthMask(false);
    pr = R3.use(progs.sky);
    u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, cam.vp);
    E.setFog(pr);
    gl.uniform3fv(u.uZen, light.zen);
    gl.uniform3fv(u.uMid, light.mid);
    gl.uniform3fv(u.uMidS, light.midS);
    gl.uniform3fv(u.uGlowC, light.glowC);
    gl.uniform3fv(u.uHiC, light.hiA);
    gl.uniform3fv(u.uHiS, light.hiB);
    gl.uniform3fv(u.uBankL, light.bankL);
    gl.uniform3fv(u.uBankS, light.bankS);
    gl.uniform1f(u.uDrift, tm.drift);
    gl.uniform4f(u.fA, light.high3[0], light.high3[1], light.high3[2], light.banks);
    gl.uniform1i(u.uTex, 0);
    bindTex(0, tex.sky);
    gl.bindBuffer(gl.ARRAY_BUFFER, dome.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, dome.ibo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 24, 0);
    gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 24, 12);
    gl.drawElements(gl.TRIANGLES, dome.count, gl.UNSIGNED_SHORT, 0);
    st.draws++;
  }

  /**
   * How many of a kilometre's fog indices are drawn solid, before the sea. dz: how far ahead it starts.
   * Skimming the top, the strip nearest the lens is blended, so that it can thin out there; so is
   * everything up to the last hump that stands clear above the lens, whose underside would show.
   */
  function deckBody(D, dz, close, y) {
    if (dz >= DECK_SPLIT + (close ? 400 : 0)) {
      return 0;
    }
    var step = CHUNK / DROWS;
    var row = close ? Math.max(0, Math.ceil((130 - dz) / step)) : 0;
    for (var r = DROWS; r >= row; r--) {
      if (D.rowHigh[r] > y + Math.max(0, dz + r * step - 150) * 0.02) {
        row = r + 1;
        break;
      }
    }
    return row > DROWS ? 0 : D.rows[row];
  }

  /** From below: the first row of a kilometre's fog that lies low enough toward the horizon to be seen. */
  function deckFirst(D, dz, y) {
    var step = CHUNK / DROWS;
    for (var r = 0; r < DROWS; r++) {
      if ((Math.min(D.rowLow[r], D.rowLow[r + 1]) - y) * 22 < 1.25 * (Math.max(Math.abs(dz + r * step), Math.abs(dz + (r + 1) * step)) + 150)) {
        return r;
      }
    }
    return DROWS;
  }

  /** The height of the fog's top where the camera is or, outside it, of the nearest bank ahead. */
  function topHere(E) {
    if (E.deckY > 0) {
      return E.deckY;
    }
    for (var i = 0; i < E.byZ.length; i++) {
      var c = E.byZ[i];
      if (c.deck && c.z0 + CHUNK > E.cam.z) {
        return c.deck.top;
      }
    }
    return -40;
  }

  function deckProg(E, near) {
    var pr = R3.use(progs.deck);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, E.cam.vp);
    E.setFog(pr);
    gl.uniform4fv(u.uD, tm.d);
    gl.uniform3f(u.uNear, near, 0, 0);
    gl.uniform1f(u.fNear, near > 0 ? 1 : 0);
    gl.uniform3fv(u.fLit, E.light.deckL);
    gl.uniform3fv(u.fAmb, E.light.deckA);
    gl.uniform1f(u.fLow, E.light.low);
    gl.uniform1i(u.uTex, 0);
    bindTex(0, tex.deck);
    return pr;
  }

  function drawDeck(pr, c, cam, start, count, st) {
    gl.uniform3f(pr.u.uOff, -cam.x, -cam.y, c.z0 - cam.z);
    gl.bindBuffer(gl.ARRAY_BUFFER, c.deck.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, c.deck.ibo);
    bind16();
    gl.drawElements(gl.TRIANGLES, count, gl.UNSIGNED_SHORT, start * 2);
    st.draws++;
    st.tris += count / 3;
  }

  /** The blended layers: surf, the deck\'s ragged rim, then every cloud card, far to near. */
  function drawBlended(E) {
    var cam = E.cam;
    var light = E.light;
    var list = E.chunks;
    var st = E.stats;
    var top = topHere(E);
    topNow = top;
    gl.disable(gl.CULL_FACE);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
    gl.depthMask(false);
    var pr = R3.use(progs.surf);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, cam.vp);
    E.setFog(pr);
    gl.uniform3fv(u.fFoam, light.foam);
    gl.uniform3fv(u.fDark, light.wet);
    gl.uniform2f(u.fT, tm.surf, tm.swash);
    gl.uniform1i(u.uTex, 0);
    bindTex(0, tex.foam);
    for (var s = 0; s < list.length; s++) {
      var c = list[s];
      var dz = c.z0 - cam.z;
      if (!ahead(c, cam) || !c.surf || dz > (cam.y > 120 ? SURF_FAR - 900 : SURF_FAR) || (c.deck && c.deck.roof && cam.y > Math.max(top, c.deck.high))) {
        continue;
      }
      gl.uniform3f(u.uOff, -cam.x, -cam.y, dz);
      gl.bindBuffer(gl.ARRAY_BUFFER, c.surf.vbo);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, c.surf.ibo);
      gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 20, 0);
      gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 20, 16);
      gl.drawElements(gl.TRIANGLES, c.surf.count, gl.UNSIGNED_SHORT, 0);
      st.draws++;
      st.tris += c.surf.count / 3;
    }
    // Inside the fog and well under its top there is no deck to see: the murk itself is the picture.
    if (cam.y > E.deckY - 6) {
      var close = Math.abs(cam.y - top) < 50;
      var near = close ? clamp((50 - Math.abs(cam.y - top)) / 28, 0.01, 1) : 0;
      var skim = clamp(1.4 - Math.abs(cam.y - top) / 14, 0, 1);
      pr = deckProg(E, near);
      for (var i = E.byZ.length - 1; i >= 0; i--) {
        var D = E.byZ[i].deck;
        var dd = E.byZ[i].z0 - cam.z;
        // From outside and below only what lies low along the horizon is left (see the vertex shader).
        if (!D || !ahead(E.byZ[i], cam) || dd >= DECK_FAR) {
          continue;
        }
        var from = cam.y > top ? deckBody(D, dd, close, cam.y) : 0;
        var first = from ? 0 : deckFirst(D, dd, cam.y);
        if (first === DROWS) {
          continue;
        }
        gl.uniform3f(pr.u.uNear, near, from ? 0 : skim, from ? 1 : 0);
        if (first > 0) {
          // The body and the rim, each without the rows overhead.
          if (D.rows[first] > 0) {
            drawDeck(pr, E.byZ[i], cam, 0, D.rows[first], st);
          }
          if (D.rim[first] > D.solid) {
            drawDeck(pr, E.byZ[i], cam, D.solid, D.rim[first] - D.solid, st);
          }
        } else if (D.count > from) {
          drawDeck(pr, E.byZ[i], cam, from, D.count - from, st);
        }
      }
    }
    // ---- cards ----
    var mb = cards.mb;
    mb.reset();
    sunGlow(E);
    for (var k = list.length - 1; k >= 0; k--) {
      var ch = E.byZ[k];
      if (ch && ch.cards && ch.cards.length) {
        for (var q = 0; q < ch.cards.length; q++) {
          card(E, ch.cards[q]);
        }
      }
    }
    mist(E);
    if (mb.nv > 0) {
      pr = R3.use(progs.card);
      u = pr.u;
      gl.uniformMatrix4fv(u.uVP, false, cam.vp);
      E.setFog(pr);
      gl.uniform3fv(u.uLit, light.cloudL);
      gl.uniform3fv(u.uAmb, light.cloudA);
      gl.uniform3fv(u.uGlowC, light.glowC);
      gl.uniform1f(u.fLow, light.low);
      gl.uniform1i(u.uTex, 0);
      bindTex(0, tex.clouds);
      cards.flush();
      gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
      gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 20, 12);
      gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      gl.drawArrays(gl.TRIANGLES, 0, mb.nv);
      gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
      st.draws++;
      st.tris += mb.nv / 3;
      st.cards = mb.nv / 6;
    }
  }

  var pull = 0;
  var ink32 = null;                 // the card buffer again, as whole words

  /** One card facing the camera, upright. (x, y, z) from the camera; the last four are bytes. */
  function face(x, y, z, hw, hh, cell, kind, r, gg, bb, al) {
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
    // Right on the screen for a line of sight (x, z) is (-z, x); up leans back with the sight line.
    var rx = -z / fl * hw;
    var rz = x / fl * hw;
    var lean = y / d * hh / fl;
    var ux = -x * lean;
    var uy = fl / d * hh;
    var uz = -z * lean;
    var C = CELL[cell];
    // Four bytes at a time (every WebGL machine is little-endian).
    var ink = ((al << 24) | (bb << 16) | (gg << 8) | r) >>> 0;
    var tail = ((pull << 24) | (kind << 16)) >>> 0;
    var o = i * 5;
    for (var k = 0; k < 6; k++, o += 5) {
      // Corners in the order left-low, right-low, right-high, left-low, right-high, left-high.
      var sx = k === 0 || k === 3 || k === 5 ? -1 : 1;
      var sy = k === 0 || k === 1 || k === 3 ? -1 : 1;
      f[o] = x + rx * sx + ux * sy;
      f[o + 1] = y + uy * sy;
      f[o + 2] = z + rz * sx + uz * sy;
      ink32[o + 3] = (tail | ((sy < 0 ? C[3] : C[1]) << 8) | (sx < 0 ? C[0] : C[2])) >>> 0;
      ink32[o + 4] = ink;
    }
  }

  var topNow = -40;

  function card(E, K) {
    var cam = E.cam;
    var x = K.x - cam.x;
    var y = K.y - cam.y;
    var z = K.z - cam.z;
    if (K.drift) {
      x += Math.sin(E.t * 0.05 + K.z) * K.drift * 3;
    }
    var R = K.hw > K.hh ? K.hw : K.hh;
    if (!R3.sphereVisible(cam.planes, x, y, z, R * 1.2)) {
      return;
    }
    var d = Math.sqrt(x * x + y * y + z * z);
    if (d > K.far || d > 9200) {
      return;
    }
    // Close to the lens a card is seen for what it is: let it go before that. Skimming the fog, where
    // the whole deck is blended, the big near ones go sooner still: they are what costs.
    var skim = K.fog && Math.abs(cam.y - topNow) < 90;
    if (skim && K.odd) {
      return;
    }
    var near = skim ? K.near * 2.4 : K.near;
    var a = K.a * clamp((d - near * 0.45) / (near * 1.3), 0, 1) * clamp((9200 - d) / 1200, 0, 1);
    if (K.fog) {
      a *= clamp((K.far - d) / 1400, 0, 1) * clamp((cam.y - E.deckY + 6) / 50, 0, 1);
    } else if (E.murk > 0 && E.deckY > cam.y && a * (1 - 0.92 * E.murk) < 0.03) {
      return;                      // above the fog, and we are in it
    }
    if (a < 0.01) {
      return;
    }
    var s = K.storm ? 0.62 : 1;
    pull = K.fog ? 110 : 0;
    face(x, y, z, K.hw, K.hh, K.cell, 0, 255 * s, 255 * s, 255 * (s + (1 - s) * 0.12), Math.round(a * 255));
    pull = 0;
  }

  /*
   * Mist that hangs in the air and is flown through: shreds fixed to the world, one to a cell along the
   * route, so they stream past at the bird's true speed and nothing has to be animated. Low over the
   * water it is spray haze; inside the fog, whole banks with depth between them; and when the rower
   * pulls hard, faint wisps at the bird's own height.
   */
  function mist(E) {
    var cam = E.cam;
    var fog = E.murk;
    var thick = clamp((fog - 0.6) * 2.5, 0, 1);
    var hard = clamp(E.effort, 0, 1.3) * (1 - fog);
    if (thick <= 0.02 && hard <= 0.05) {
      return;
    }
    var S = 85;
    var reach = thick > 0.02 ? 980 : 340;
    for (var k = Math.floor((cam.z + reach) / S); k * S > cam.z - 20; k--) {
      var h1 = hash2(k, 71);
      var h2 = hash2(k, 72);
      var h3 = hash2(k, 73);
      var z = (k + h3) * S - cam.z;
      var line = lineAt(k, S);
      // One veil to every third cell: long, thin and faint, and going by on the wind.
      if (thick > 0.02 && k % 3 === 0) {
        shred(E, line - 460 + (h1 * 800 + E.t * 11) % 800 - cam.x, 30 + h2 * h2 * 170 - cam.y, z, 130 + h3 * 130, 0.09 + 0.06 * h2, 150, 0.40 * thick, 900, 90);
      }
      if (hard > 0.05 && z < 330) {
        var side = h1 > 0.5 ? 1 : -1;
        shred(E, E.bx + side * (9 + h2 * 34) - cam.x, E.by - 9 + h3 * 20 - cam.y, z, 14 + h2 * 20, 0.05, 40, 0.20 * hard, 330, 0);
      }
    }
  }

  // The flight line at each cell, worked out once as the cell comes into reach.
  var lineK = new Int32Array(32).fill(-1);
  var lineX = new Float64Array(32);
  function lineAt(k, S) {
    var i = k & 31;
    if (lineK[i] !== k) {
      lineK[i] = k;
      lineX[i] = pathX(k * S);
    }
    return lineX[i];
  }

  function shred(E, x, y, z, hw, flat, near, a, far, pl) {
    if (!R3.sphereVisible(E.cam.planes, x, y, z, hw * 1.1)) {
      return;
    }
    var d = Math.sqrt(x * x + y * y + z * z);
    a *= clamp((d - near * 0.4) / near, 0, 1) * clamp((far - d) / (far * 0.35), 0, 1);
    if (a < 0.012) {
      return;
    }
    pull = pl >> 1;
    face(x, y, z, hw, hw * flat * 1.6, WISP, 0, 255, 255, 255, Math.round(a * 255));
    pull = 0;
  }

  function sunGlow(E) {
    var L = E.light;
    var clear = (1 - E.murk) * (1 - L.storm);
    if (clear < 0.02) {
      return;
    }
    var s = L.sun;
    var D = 9000;
    if (!R3.sphereVisible(E.cam.planes, s[0] * D, s[1] * D, s[2] * D, 4200)) {
      return;
    }
    var g8 = L.glowC;
    face(s[0] * D, s[1] * D, s[2] * D, 4200, 4200, GLOW, 255, g8[0] * 255, g8[1] * 255, g8[2] * 235, Math.round(110 * clear));
    face(s[0] * D, s[1] * D, s[2] * D, 620, 620, GLOW, 255, 255, 236, 205, Math.round(255 * clear));
  }

  var api = {
    init: init, loaded: 0, failed: [], progs: progs,
    buildSea: buildSea, buildSurf: buildSurf, surfRing: surfRing, buildDeck: buildDeck, deckAt: deckAt, coverAt: coverAt,
    planCloud: planCloud, sortCards: sortCards,
    step: step, drawOpaque: drawOpaque, drawBlended: drawBlended,
    tex: function () { return tex; }
  };
  return api;
})();
