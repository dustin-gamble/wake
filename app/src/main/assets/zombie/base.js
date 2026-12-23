'use strict';

/**
 * ZOMBIE RUN in 3D (3.40): what every part of the street shares. Pictures, the night air, the way
 * colours reach the screen, and the road itself.
 *
 * The world: x to the right of the way you run, y up, z = -metres run. The road bends, but gently, so
 * everything is placed by metres along it and metres to the side. All shading is worked out in light
 * (squared colours) and squeezed for the screen at the very end, in show().
 *
 * Chrome 70, WebGL 1: no optional chaining, no `??`; a uniform used in both shaders has one precision.
 */

/* ---------------- the road: the same lines as in ZombieRunGame.java ---------------- */

function roadX(s) { return 5.5 * Math.sin(s / 71 + 0.6) + 1.3 * Math.sin(s / 31 + 2.1); }
function roadY(s) { return 0.8 * Math.sin(s / 43 + 0.9); }
/** Which way it heads at s: 0 is straight on, positive to the right. */
function roadTurn(s) { return 5.5 / 71 * Math.cos(s / 71 + 0.6) + 1.3 / 31 * Math.cos(s / 31 + 2.1); }
function yourLat(s) { return 0.55 + 0.4 * Math.sin(s / 23); }

/* ---------------- the eye ---------------- */

/** World place of the lens, and what the matrices need. Everything is drawn relative to it. */
var cam = { x: 0, y: 2, z: 0, yaw: 0, pitch: 0, tanV: 0.2, tanH: 0.45, fwd: [0, 0, -1], vp: new Float32Array(16), planes: null };

/* ---------------- the night ---------------- */

/** Colours in light. Worked out every frame by sky.js from the district, the NIGHT button and the lightning. */
var night = {
  moon: [-0.125, 0.088, 0.988],         // towards the moon you see
  key: [-0.36, 0.36, 0.86],          // towards the light it gives: higher, so that shapes are lit
  keyCol: [0.62, 0.78, 1.10],
  sky: [0.10, 0.14, 0.24],          // light from above
  gnd: [0.035, 0.040, 0.055],       // and thrown up from the road
  fog: [0.030, 0.048, 0.085],
  fogMoon: [0.16, 0.20, 0.27],
  air: [0.0048, 2.2, 0.020],        // haze a metre, how high the ground mist stands, how thick it is
  clear: 0,                         // metres in front of the lens with none of it
  dark: 0,                          // NIGHT, 0..1
  flash: 0,
  gain: 1
};

var AIR_VS =
  'uniform vec3 uMoon;\n' +
  'uniform vec3 uFogC;\n' +
  'uniform vec3 uFogM;\n' +
  'uniform float uClear;\n' +
  'uniform vec4 uAir;\n' +          // haze, 1/height of the mist, mist, the road's height below the lens
  'varying vec4 vAir;\n' +
  'void air(vec3 p) {\n' +
  '  float d = length(p);\n' +
  '  float t = max(d - uClear, 0.0);\n' +
  '  float m = max(dot(p, uMoon) / max(d, 0.01), 0.0);\n' +
  '  float h = max(p.y - uAir.w, 0.0) * uAir.y;\n' +
  '  float a = 1.0 - exp(-t * (uAir.x + uAir.z * (0.42 * exp(-h) + 0.18 * exp(uAir.w * uAir.y))));\n' +
  '  m *= m; m *= m;\n' +
  '  vAir = vec4(mix(uFogC, uFogM, m * m) * a, 1.0 - a);\n' +
  '}\n';
var AIR_U = ['uMoon', 'uFogC', 'uFogM', 'uAir', 'uClear'];

/** The last thing any shader does. */
var SHOW_FS =
  'varying vec4 vAir;\n' +
  'vec3 show(vec3 c) {\n' +
  '  c = c * vAir.a + vAir.rgb;\n' +
  '  c = c * (1.0 + c * 0.12) / (1.0 + c * 0.62);\n' +
  '  return sqrt(c);\n' +
  '}\n';

function setAir(pr) {
  var u = pr.u;
  gl.uniform3fv(u.uMoon, night.moon);
  gl.uniform3fv(u.uFogC, night.fog);
  gl.uniform3fv(u.uFogM, night.fogMoon);
  gl.uniform1f(u.uClear, night.clear);
  gl.uniform4f(u.uAir, night.air[0], 1 / night.air[1], night.air[2], cam.ground - cam.y);
}

/* ---------------- pictures ---------------- */

var picsLeft = 0;
var picKeep = {};

/** Decodes a picture once and hands it over; a restored context gets the same one again. */
function picture(src, up) {
  var key = src.length + src.slice(-48);
  var ctx = gl;
  picsLeft++;
  function go() {
    up(picKeep[key]);
    picsLeft--;
  }
  if (picKeep[key]) {
    go();
    return;
  }
  var im = new Image();
  im.onload = function () {
    picKeep[key] = im;
    if (ctx === gl && !gl.isContextLost()) { go(); } else { picsLeft--; }
  };
  im.onerror = function () { report('texture', 'failed ' + src.length); picsLeft--; };
  im.src = src;
}

function texFrom(im, repeat, sharp) {
  var t = gl.createTexture();
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
  gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
  gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, im);
  gl.generateMipmap(gl.TEXTURE_2D);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, sharp ? gl.LINEAR_MIPMAP_LINEAR : gl.LINEAR_MIPMAP_NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, repeat ? gl.REPEAT : gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, repeat ? gl.REPEAT : gl.CLAMP_TO_EDGE);
  return t;
}

/** A dot of one colour, to stand in until the real picture is up. */
function dotTex(r, g, b, a) {
  var t = gl.createTexture();
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([r, g, b, a]));
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
  return t;
}

function bindTex(unit, t) {
  gl.activeTexture(gl.TEXTURE0 + unit);
  gl.bindTexture(gl.TEXTURE_2D, t);
}

function drew(tris) {
  frameStats.draws++;
  frameStats.tris += tris;
}
