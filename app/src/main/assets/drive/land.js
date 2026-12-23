'use strict';

/**
 * The canyon's rock, road and plants, drawn from the ground (3.40). A chunk is CH_ROWS rows of shape.js: wall, floor,
 * wall, and in a fork the fins between the roads, one vertex buffer and one draw; its plants are a second and its
 * water, near by, a third. Three sets of indices take every row, every second and every fourth, and share their end
 * rows, so chunks of different detail meet.
 *
 * Shadow is worked out once per vertex for where the sun will be as the buggy goes by: bands of light and shade lying
 * across the road are most of what makes it look like a canyon, and most of what makes it go past.
 */

var CH_ROWS = 48;
var CHUNK = CH_ROWS * DZ;        // 96 m, 19 m of run
var LAND_V = 28;                 // bytes a vertex
var WALL_W = 40;                 // metres a tile of the wall picture
var NEAR_W = 5;                  // of the same rock close to
var LANE_W = 13;                 // what a byte of lane offset reaches to

var HP_DEF = '#ifdef GL_FRAGMENT_PRECISION_HIGH\n#define HP highp\n#else\n#define HP mediump\n#endif\n';

function rockShaders(FOG) {
  var vs = HP_DEF + 'attribute vec3 aPos;\nattribute vec2 aU;\nattribute vec4 aNor;\nattribute vec4 aMat;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec3 uSky;\nuniform vec3 uGnd;\nuniform vec3 uBounce;\nuniform vec4 uAt;\nuniform vec3 uLit;\nuniform vec4 uPt[3];\nuniform vec3 uPc[3];\nuniform vec4 uPd[3];\n' + FOG
    + 'varying HP vec4 vUV;\nvarying HP vec4 vG;\nvarying vec4 vAmb;\nvarying vec4 vMat;\nvarying vec4 vFog;\nvarying HP vec4 vR;\n'
    + 'void main() {\n'
    + '  vec3 p = aPos + uOff;\n  gl_Position = uVP * vec4(p, 1.0);\n'
    + '  vec3 n = normalize(aNor.xyz);\n  float h = aPos.y;\n'
    + '  vUV = vec4(aU.x * ' + (1 / WALL_W).toFixed(6) + ', -aU.y * ' + (1 / WALL_W).toFixed(6) + ', aU.x * ' + (1 / NEAR_W).toFixed(6) + ', -aU.y * ' + (1 / NEAR_W).toFixed(6) + ');\n'
    + '  vG = vec4((aPos.xz + uAt.xy) * 0.25, (aPos.xz + uAt.xy) * 0.0104166667);\n'
    // On the ground: where across it is, how far from the water's edge, and where the roads' middles are.
    + '  vR = vec4(aU.x, aU.y, aNor.w * ' + LANE_W.toFixed(1) + ', aMat.w * ' + LANE_W.toFixed(1) + ');\n'
    + '  float lam = max((dot(n, uLit) + 0.10) / 1.10, 0.0);\n'
    // Shade in a canyon is not grey: blue from the sky above, and red off the lit wall across the way.
    + '  vec2 sh = uLit.xz / max(length(uLit.xz), 0.01);\n  float away = max(-dot(n.xz, sh), 0.0);\n'
    + '  vec3 a = mix(uGnd, uSky, n.y * 0.5 + 0.5) + uBounce * (away * 0.85 + max(-n.y, 0.0) * 0.95 + 0.15 + 0.55 * max(n.y, 0.0));\n'
    + '  a *= 0.34 + 0.66 * aMat.y;\n'
    + '  for (int i = 0; i < 3; i++) {\n    vec3 q = uPt[i].xyz - p;\n    float d2 = dot(q, q);\n    float e = d2 * uPt[i].w;\n    float il = inversesqrt(d2 + 0.6);\n'
    + '    float sp = mix(1.0, smoothstep(0.80, 0.97, -dot(q, uPd[i].xyz) * il), uPd[i].w);\n'
    + '    a += uPc[i] * (sp * (0.42 + 0.58 * max(dot(n, q) * il, 0.0)) / (1.0 + e + e * e));\n  }\n'
    + '  vAmb = vec4(a, lam);\n  vMat = vec4(aMat.x, aNor.w, aMat.z, aMat.z < 0.3 ? uAt.z : aMat.w);\n'
    + '  vec3 v = p / max(length(p), 0.01);\n  vFog = vec4(fogCol(v), fogAmt(p));\n}\n';
  // aMat: x how much sun gets here, y how open to the sky, z 0 ground (0.12 with a middle road) .. 0.5 flat rock .. 1 face.
  // w: on rock how dark with varnish; aNor.w: on rock its tone. On the ground the two are the roads' offsets.
  var fs = HP_DEF + 'precision mediump float;\n'
    + 'uniform sampler2D uWall;\nuniform sampler2D uNear;\nuniform sampler2D uStr;\nuniform vec3 uSunF;\nuniform vec3 uSoil;\nuniform vec3 uSand;\nuniform vec3 uPool;\n'
    + 'varying HP vec4 vUV;\nvarying HP vec4 vG;\nvarying vec4 vAmb;\nvarying vec4 vMat;\nvarying vec4 vFog;\nvarying HP vec4 vR;\n'
    + 'void main() {\n'
    + '  vec4 m = texture2D(uNear, vG.zw, 1.0);\n  vec3 c;\n  float r;\n  float wet = 0.0;\n'
    + '  if (vMat.z > 0.30) {\n'
    + '    float k = vMat.z + (m.b - 0.5) * 0.35;\n'
    + '    if (k > 0.72) {\n'
    + '      vec4 d = texture2D(uNear, vUV.zw, -0.4);\n      r = d.r;\n'
    + '      c = texture2D(uWall, vUV.xy, -0.5).rgb;\n'
    // The canyon's great beds, soft, under the grain of this one: no two stretches of wall are one colour.
    + '      vec3 b = texture2D(uStr, vec2(vUV.x * 0.21, 1.0 + vUV.y * 0.31), 0.4).rgb;\n'
    + '      c = mix(c, c * b * 2.05, 0.80) * (0.40 + 1.20 * r) * (1.0 + vMat.y * 0.30);\n'
    + '      c = mix(c, vec3(dot(c, vec3(0.34, 0.50, 0.16))) * vec3(1.12, 0.98, 0.88), 0.40);\n'
    + '      c *= mix(vec3(1.0), vec3(0.46, 0.40, 0.44), vMat.w * smoothstep(0.35, 0.65, m.r + (r - 0.5) * 0.4));\n'
    + '    } else {\n'
    + '      vec4 d = texture2D(uNear, vG.xy, -0.8);\n      r = mix(d.b, d.a, smoothstep(0.44, 0.56, m.a));\n'
    + '      c = mix(uSoil, uSand, smoothstep(0.42, 0.60, m.a + (d.a - 0.5) * 0.3) * 0.8) * (0.34 + 1.32 * r) * (0.88 + 0.24 * m.r);\n    }\n'
    + '  } else {\n'
    + '    HP float t = min(abs(vR.x - vR.z), abs(vR.x - vR.w));\n'
    + '    if (vMat.z > 0.06) { t = min(t, abs(vR.x)); }\n'
    + '    vec4 d = texture2D(uNear, vG.xy, -0.8);\n'
    + '    float way = 1.0 - smoothstep(2.0, 3.7, t + (m.b - 0.5) * 2.2 + (d.b - 0.5) * 0.9);\n'
    + '    float g = smoothstep(0.38, 0.62, m.r + (d.b - 0.5) * 0.35);\n'
    + '    r = mix(d.a, d.b, g);\n    vec3 e = mix(uSand, uSoil, g * 0.75 + 0.2) * (0.34 + 1.32 * r);\n'
    // The road: ground down pale and fine, two ruts, stones along its crown and its edges.
    + '    float w = texture2D(uNear, vec2(clamp(t, 0.0, 3.9) * 0.0625 + 0.5, 0.0) * vec2(2.0, 0.0) + vec2(-0.5, vR.y * 0.0 + vG.y * 0.5), -0.3).g;\n'
    + '    r = mix(r, w, way);\n    e *= 1.0 - 0.20 * (1.0 - smoothstep(3.0, 6.5, t));\n    c = mix(e, mix(uSoil, uSand, 0.92) * (0.48 + 1.34 * w), way);\n'
    + '    c *= 0.86 + 0.28 * m.a;\n'
    // A damp band along the water, dark and ragged, and under it, too far off to be drawn as water, it is only the sky in it.
    + '    wet = smoothstep(1.5, 0.0, vR.y + (m.b - 0.5) * 1.5 + (d.a - 0.5) * 0.7);\n    c *= 1.0 - 0.52 * wet;\n'
    + '  }\n'
    + '  float s = smoothstep(0.30, 0.70, vMat.x + (r - 0.5) * 0.35) * vAmb.a;\n'
    + '  vec3 l = vAmb.rgb + uSunF * s;\n'
    + '  c *= l;\n  c += uPool * (wet * wet * 0.10);\n'
    // What the sun strikes full on rolls off instead of clipping, all three colours together, so red rock stays red.
    + '  c /= 1.0 + max(max(c.r, c.g) - 0.52, 0.0) * 0.78;\n'
    + '  if (vMat.z < 0.30) { c = mix(c, uPool, smoothstep(-0.2, -1.1, vR.y) * 0.85 * vMat.w); }\n'
    + '  gl_FragColor = vec4(mix(c, vFog.rgb, vFog.a), 1.0);\n}\n';
  // (The road picture runs down the canyon: v is metres / 8, which is vG.y / 2.)
  fs = fs.replace("vec2(clamp(t, 0.0, 3.9) * 0.0625 + 0.5, 0.0) * vec2(2.0, 0.0) + vec2(-0.5, vR.y * 0.0 + vG.y * 0.5)", 'vec2(0.5 + clamp(t, 0.0, 3.9) * 0.125, vG.y * 0.5)');
  return [vs, fs];
}

/* ---------------- textures ---------------- */

var landTex = { wall: null, near: null, str: null };
var landLeft = 0;

function flatTex(c) {
  var t = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(c));
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  return t;
}

function texParams(wrapS, wrapT, min) {
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, min);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, wrapS);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, wrapT);
}

/* A picture is decoded once and kept: a restored context uploads it again without decoding. */
var pictures = {};
function picture(src, up) {
  landLeft++;
  function go() {
    up(pictures[src.slice(-40)]);
    landLeft--;
  }
  if (pictures[src.slice(-40)]) {
    go();
    return;
  }
  var im = new Image();
  var ctx = gl;
  im.onload = function () {
    pictures[src.slice(-40)] = im;
    if (ctx === gl && !gl.isContextLost()) { go(); }
  };
  im.onerror = function () { report('texture', 'failed ' + src.length); landLeft--; };
  im.src = src;
}

function uploadPlain(im, fmt, type, wrapS, wrapT, min) {
  var t = gl.createTexture();
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
  gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
  gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
  gl.texImage2D(gl.TEXTURE_2D, 0, fmt, fmt, type || gl.UNSIGNED_BYTE, im);
  gl.generateMipmap(gl.TEXTURE_2D);
  texParams(wrapS, wrapT, min || gl.LINEAR_MIPMAP_NEAREST);
  return t;
}

/** Four grey quadrants into the four channels of one texture, by the GPU (from land.js of Coast Flight). */
function uploadPacked(im) {
  var n = im.width >> 1;
  var src = gl.createTexture();
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, src);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
  gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.LUMINANCE, gl.LUMINANCE, gl.UNSIGNED_BYTE, im);
  texParams(gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  var t = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, n, n, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
  texParams(gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR);
  var fb = gl.createFramebuffer();
  gl.bindFramebuffer(gl.FRAMEBUFFER, fb);
  gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t, 0);
  var pr = R3.program('attribute vec2 aXZ;\nvarying vec2 vUV;\nvoid main() { vUV = aXZ * 0.25 + 0.25; gl_Position = vec4(aXZ, 0.0, 1.0); }\n',
    HP_DEF + 'precision mediump float;\nuniform sampler2D uTex;\nvarying HP vec2 vUV;\nvoid main() { gl_FragColor = vec4(texture2D(uTex, vUV).r, '
    + 'texture2D(uTex, vUV + vec2(0.5, 0.0)).r, texture2D(uTex, vUV + vec2(0.0, 0.5)).r, texture2D(uTex, vUV + vec2(0.5, 0.5)).r); }\n', ['aXZ'], ['uTex']);
  R3.use(pr);
  gl.uniform1i(pr.u.uTex, 0);
  var vb = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, vb);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
  gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 8, 0);
  gl.bindTexture(gl.TEXTURE_2D, src);
  gl.viewport(0, 0, n, n);
  gl.disable(gl.DEPTH_TEST);
  gl.disable(gl.CULL_FACE);
  gl.disable(gl.BLEND);
  gl.drawArrays(gl.TRIANGLES, 0, 3);
  gl.enable(gl.DEPTH_TEST);
  gl.bindFramebuffer(gl.FRAMEBUFFER, null);
  gl.deleteFramebuffer(fb);
  gl.deleteTexture(src);
  gl.deleteBuffer(vb);
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.generateMipmap(gl.TEXTURE_2D);
  texParams(gl.REPEAT, gl.REPEAT, gl.LINEAR_MIPMAP_LINEAR);
  return t;
}

var landProg = null;

/** (Not landInit: gl.js calls anything of that name itself, too early.) */
function driveLandInit() {
  var S = rockShaders(R3.FOG_GLSL);
  landProg = R3.program(S[0], S[1], ['aPos', 'aU', 'aNor', 'aMat'],
    ['uVP', 'uOff', 'uSky', 'uGnd', 'uBounce', 'uAt', 'uLit', 'uWall', 'uNear', 'uStr', 'uSunF', 'uSoil', 'uSand', 'uPool', 'uPt[0]', 'uPc[0]', 'uPd[0]'].concat(R3.FOG_U));
  landTex.wall = flatTex([190, 110, 70, 255]);
  landTex.str = flatTex([170, 100, 64, 255]);
  landTex.near = flatTex([128, 128, 128, 128]);
  picture(TEXD_WALL, function (im) { landTex.wall = uploadPlain(im, gl.RGB, 0, gl.REPEAT, gl.REPEAT, gl.LINEAR_MIPMAP_LINEAR); });
  picture(TEXC_STRATA, function (im) { landTex.str = uploadPlain(im, gl.RGB, 0, gl.REPEAT, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_LINEAR); });
  picture(TEXD_NEAR, function (im) { landTex.near = uploadPacked(im); });
  for (var i = 0; i < chunks.length; i++) { chunks[i].vbo = null; chunks[i].live = null; chunks[i].veg = null; chunks[i].state = 0; }
}

/* ---------------- building a chunk ---------------- */

var NC0 = NW + NF + NW;          // the skin's columns: left wall foot to rim, floor, right wall foot to rim
var NCF = NC0 + 2 * NP;          // and with fins
var MAXV = 9000;
var MAXI = 34000;
var bBuf = new ArrayBuffer(MAXV * LAND_V);
var bF = new Float32Array(bBuf);
var bB = new Int8Array(bBuf);
var bU = new Uint8Array(bBuf);
var bI = [new Uint16Array(MAXI), new Uint16Array(MAXI), new Uint16Array(MAXI)];
var skX = new Float32Array((CH_ROWS + 3) * NCF);
var skY = new Float32Array((CH_ROWS + 3) * NCF);
var skQ = new Int32Array(CH_ROWS + 3);
var laneL = new Float32Array(CH_ROWS + 3);
var laneR = new Float32Array(CH_ROWS + 3);
var laneM = new Float32Array(CH_ROWS + 3);
var alongU = [new Float32Array(CH_ROWS + 3), new Float32Array(CH_ROWS + 3)];
var sunDir = [0, 1, 0];
var building = null;

function vertex(i, x, y, z, u, v, nx, ny, nz, nw, sun, sky, kind, w) {
  var o = i * 7;
  bF[o] = x; bF[o + 1] = y; bF[o + 2] = z; bF[o + 3] = u; bF[o + 4] = v;
  o = i * LAND_V + 20;
  var l = 127 / Math.max(1e-6, Math.sqrt(nx * nx + ny * ny + nz * nz));
  bB[o] = nx * l; bB[o + 1] = ny * l; bB[o + 2] = nz * l; bB[o + 3] = clamp(nw, -1, 1) * 127;
  bU[o + 4] = clamp(sun, 0, 1) * 255; bU[o + 5] = clamp(sky, 0, 1) * 255; bU[o + 6] = clamp(kind, 0, 1) * 255; bU[o + 7] = clamp(w, 0, 1) * 255;
}

function tri(C, lod, a, b, c) {
  for (var k = lod; k >= 0; k--) { if (C.n[k] + 3 <= MAXI) { var I = bI[k]; I[C.n[k]++] = a; I[C.n[k]++] = b; I[C.n[k]++] = c; } }
}

/** One chunk's build, a slice at a time. C.state: 0 nothing, 1 rows placed, 2 lit, 3 arches and loose rock, 4 water, 5 plants, 9 done. */
function buildSlice(C, until) {
  if (C.state === 0) {
    C.r = 0; C.nv = 0; C.n = [0, 0, 0]; C.fin = false;
    C.state = 1;
    lightFor(C.z0 / STRETCH - 6, sunDir);
    C.sun = sunDir.slice();
    // Its last row is the next one's first, and must be lit by the same sun: at the edge of a shadow a hair decides.
    lightFor((C.z0 + CHUNK) / STRETCH - 6, sunDir);
    C.sunE = sunDir.slice();
    C.vstep = -1;
  }
  while (C.state !== 9) {
    if (C.state === 1) {
      placeRow(C, C.r - 1);
      if (++C.r > CH_ROWS + 2) { C.nc = C.fin ? NCF : NC0; C.state = 2; C.r = 0; }
    } else if (C.state === 2) {
      lightRow(C, C.r);
      if (++C.r > CH_ROWS) { skinIndices(C); C.state = 3; C.r = 0; }
    } else if (C.state === 3) {
      if (!looseSlice(C)) { C.state = 4; }
    } else if (C.state === 4) {
      riverMesh(C);
      C.state = 5;
    } else if (C.state === 5) {
      if (!vegSlice(C)) { C.state = 6; }
    } else {
      finishChunk(C);
      C.state = 9;
      return true;
    }
    if (performance.now() > until) { return false; }
  }
  return true;
}

/** How far the roads have parted at m metres of run: 0 one road, 1 each in its own lane. */
function parted(f, m) { return smoothstep(f.start - 24, f.start + 1, m) * (1 - smoothstep(f.start + FORK_LEN - 1, f.start + FORK_LEN + 24, m)); }

function placeRow(C, r) {
  var i = C.i0 + r;
  var q = row(i);
  var j = r + 1;
  skQ[j] = q;
  var o = j * NCF;
  var px = pxAt(i);
  for (var c = 0; c < NW; c++) {
    skX[o + c] = px + rowWS[0][q * NW + c]; skY[o + c] = rowWH[0][q * NW + c];
    skX[o + NW + NF + c] = px - rowWS[1][q * NW + c]; skY[o + NW + NF + c] = rowWH[1][q * NW + c];
  }
  for (c = 0; c < NF; c++) { skX[o + NW + c] = px - rowFX[q * NF + c]; skY[o + NW + c] = rowFH[q * NF + c]; }
  for (var b = 0; b < rowPN[q]; b++) {
    C.fin = true;
    for (c = 0; c < NP; c++) { skX[o + NC0 + b * NP + c] = px - rowPS[b][q * NP + c]; skY[o + NC0 + b * NP + c] = rowPH[b][q * NP + c]; }
  }
  laneL[j] = laneR[j] = laneM[j] = 0;
  var m = i * DZ / STRETCH;
  for (var k = 0; k < rule.forks.length; k++) {
    var f = rule.forks[k];
    var p = parted(f, m);
    if (p > 0) { laneL[j] = laneOf(f, 0) * p; laneR[j] = laneOf(f, 1) * p; laneM[j] = f.slot ? 1 : 0; }
  }
  for (var s = 0; s < 2; s++) {
    // How far along its own foot a wall has run: in a bend the outside is longer, and the grain must not stretch.
    var dx = r < 0 ? 0 : (s ? pxAt(i) - pxAt(i - 1) : pxAt(i) - pxAt(i - 1));
    alongU[s][j] = r < 0 ? 0 : alongU[s][j - 1] + Math.sqrt(dx * dx + DZ * DZ);
  }
}

function lightRow(C, r) {
  var j = r + 1;
  var o = j * NCF;
  var q = skQ[j];
  var i = C.i0 + r;
  var z = i * DZ;
  var m = z / STRETCH;
  var d = r === CH_ROWS ? C.sunE : C.sun;
  var nc = C.nc;
  var fin = rowPN[q];
  var f = forkAt(m);
  var shut = f ? 1 - 0.22 * rampAt(f, m) : 1;
  var tight = 1 - 0.18 * (1 - rowBK[0][q]) - 0.12 * (1 - rowBK[1][q]);
  var rise = 0;
  for (var c = 0; c < nc; c++) {
    var at = r * nc + c;
    var part = c < NW ? 0 : c < NW + NF ? 1 : c < NC0 ? 2 : c < NC0 + NP ? 3 : 4;
    if (part > 2 && part - 2 > fin) { vertex(at, 0, -9, r * DZ, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0); continue; }
    var lo = part === 0 ? 0 : part === 1 ? NW : part === 2 ? NW + NF : part === 3 ? NC0 : NC0 + NP;
    var hi = part === 0 ? NW - 1 : part === 1 ? NW + NF - 1 : part === 2 ? NC0 - 1 : part === 3 ? NC0 + NP - 1 : NCF - 1;
    var x = skX[o + c];
    var y = skY[o + c];
    var jn = part > 2 && rowPN[skQ[j + 1]] < part - 2 ? j : j + 1;
    var jp = part > 2 && rowPN[skQ[j - 1]] < part - 2 ? j : j - 1;
    var ax = skX[jn * NCF + c] - skX[jp * NCF + c];
    var ay = skY[jn * NCF + c] - skY[jp * NCF + c];
    var az = (jn - jp) * DZ || DZ;
    var ca = o + Math.max(lo, c - 1);
    var cb = o + Math.min(hi, c + 1);
    var bx = skX[cb] - skX[ca];
    var by = skY[cb] - skY[ca];
    var nx = by * az;
    var ny = -bx * az;
    var nz = bx * ay - by * ax;
    var l = (part === 0 ? -1 : 1) * (Math.sqrt(nx * nx + ny * ny + nz * nz) || 1);
    nx /= l; ny /= l; nz /= l;
    var kind, w, tone, u, sky;
    var up = y;                                  // how far up the rock's own face: over a lip that is not its height
    if (part === 1) {
      var s = rowFX[q * NF + c - NW];
      kind = laneM[j] ? 0.12 : 0;
      tone = laneL[j] / LANE_W;
      w = laneR[j] / LANE_W;
      u = s;
      sky = (0.62 + 0.38 * smoothstep(1, 6, HARD - Math.abs(s))) * tight * shut;
      if (f && !(f.slot && Math.abs(s) < 5)) { sky *= 0.75 + 0.25 * smoothstep(0.4, 3.5, Math.abs(Math.abs(s) - (f.slot ? 6.5 : 0)) - (f.slot ? 1.5 : 3)); }
      sky = Math.min(1, sky * 1.12 + 0.08);
    } else if (part === 0 || part === 2) {
      var side = part >> 1;
      var k = c - lo;
      kind = lerp(1, 0.46, smoothstep(0.52, 0.74, ny));
      if (k > 4 && k < 8) { rise = up = (k === 5 ? skY[ca] : rise) + Math.sqrt((x - skX[ca]) * (x - skX[ca]) + (y - skY[ca]) * (y - skY[ca])); }
      // Faces are faces right up to their edge and flats begin beyond it: half-way kinds smear down a steep.
      if (k < 5 || k === 8 || k === 14 || k === 16) { kind = 1; } else if (k < 8 && rowBK[side][q] > 0.4 && ny > 0.4) { kind = Math.min(kind, 0.5); }
      u = alongU[side][j] + (x - skX[o + lo]) * (side ? -0.35 : 0.35) + (side ? 17 : 0) + C.z0 % 4000;
      // The rock grows darker into its corners and under its brows, and with height it opens.
      sky = (0.50 + 0.50 * smoothstep(0, 46, y)) * (0.62 + 0.38 * smoothstep(-0.6, 0.35, ny));
      if (k < 4) { sky *= 0.86; }
      tone = (vnoise(z / 31, y / 14 + side * 40) - 0.5) * 1.5;
      w = smoothstep(0.50, 0.86, vnoise(z / 13 + 90 * side, y / 60 + 7)) * smoothstep(1.2, 7, y) * smoothstep(0.5, 0.1, ny);
    } else {
      kind = lerp(1, 0.5, smoothstep(0.60, 0.80, ny));
      u = z % 4000 + (part === 3 ? 0 : 23) + (c - lo > 5 ? 11 : 0);
      sky = 0.55 + 0.45 * smoothstep(0, 14, y);
      tone = 0.25 + (vnoise(z / 11, y / 5 + part * 9) - 0.5);
      w = 0.35 * smoothstep(0.5, 0.8, vnoise(z / 5, 60 + part));
    }
    var lam = nx * d[0] + ny * d[1] + nz * d[2];
    var sun = lam <= 0 ? 0.35 : sunAt(x + nx * 0.5, y + ny * 0.5 + 0.15, z + nz * 0.5, d);
    vertex(at, x - C.x0, y, r * DZ, u, part === 1 ? shoreNow(q, s) : up, nx, ny, nz, tone, sun, sky, kind, w);
  }
  C.nv = (r + 1) * nc;
}

function skinIndices(C) {
  var nc = C.nc;
  for (var lod = 0; lod < 3; lod++) {
    var I = bI[lod];
    var n = 0;
    var e = 1 << lod;
    for (var r = 0; r < CH_ROWS; r += e) {
      for (var c = 0; c < nc - 1; c++) {
        if (c === NW - 1 || c === NW + NF - 1 || c === NC0 - 1 || c === NC0 + NP - 1) { continue; }
        if (c >= NC0) {
          var b = c >= NC0 + NP ? 2 : 1;
          // A fin has no picture where it is not: rows without it are left out, however coarse.
          if (rowPN[skQ[r + 1]] < b || rowPN[skQ[r + 1 + e]] < b) { continue; }
        }
        // Far off the rim's back and the foot under the ground are not missed.
        if (lod === 2 && (c === 0 || c === NW + NF)) { continue; }
        var a0 = r * nc + c;
        var a1 = (r + e) * nc + c;
        I[n++] = a0; I[n++] = a1; I[n++] = a0 + 1;
        I[n++] = a0 + 1; I[n++] = a1; I[n++] = a1 + 1;
      }
    }
    C.n[lod] = n;
  }
}

/* ---- arches and loose rock ---- */

var spA = [0, 0, 0];
var spB = [0, 0, 0];
var spC = [0, 0, 0];

/** A bow of rock across the road: a ring of ten points round each of BOW places from wall to wall. */
var BOW = 18;
var bwP = new Float32Array((BOW + 1) * 11 * 3);
function arch(C, A) {
  if (C.nv + (BOW + 1) * 11 > MAXV) { return; }
  var i, k, p;
  for (i = 0; i <= BOW; i++) {
    var s = (i / BOW * 2 - 1) * 23;
    bowAt(A, s);
    for (k = 0; k <= 10; k++) {
      var t = (k % 10) / 10 * 6.2832;
      var ct = Math.cos(t), st = Math.sin(t);
      // Not a pipe: flat under, broken over, no two courses alike.
      var sq = 1 / Math.pow(Math.pow(Math.abs(ct), 3) + Math.pow(Math.abs(st), 3), 1 / 3);
      var ro = 0.84 + 0.36 * vnoise(s / 4.2 + k * 3.7, A.m + k);
      p = (i * 11 + k) * 3;
      bwP[p] = pathX(bowZ) - s;
      bwP[p + 1] = bowY + st * sq * bowT * (st > 0 ? ro * 1.1 : 0.96 + 0.1 * vnoise(s / 3, k));
      bwP[p + 2] = bowZ + ct * sq * bowW * ro;
    }
  }
  var base = C.nv;
  var d = C.sun;
  for (i = 0; i <= BOW; i++) {
    for (k = 0; k <= 10; k++) {
      p = (i * 11 + k) * 3;
      var a = (Math.max(0, i - 1) * 11 + k) * 3, b = (Math.min(BOW, i + 1) * 11 + k) * 3;
      var e = (i * 11 + (k === 0 ? 9 : k - 1)) * 3, g = (i * 11 + (k === 10 ? 1 : k + 1)) * 3;
      var ax = bwP[b] - bwP[a], ay = bwP[b + 1] - bwP[a + 1], az = bwP[b + 2] - bwP[a + 2];
      var bx = bwP[g] - bwP[e], by = bwP[g + 1] - bwP[e + 1], bz = bwP[g + 2] - bwP[e + 2];
      var nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
      var l = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
      if (ny * Math.sin((k % 10) / 10 * 6.2832) + nz * Math.cos((k % 10) / 10 * 6.2832) < 0) { l = -l; }
      nx /= l; ny /= l; nz /= l;
      var lam = nx * d[0] + ny * d[1] + nz * d[2];
      var sun = lam <= 0 ? 0.35 : sunAt(bwP[p] + nx * 1.4, bwP[p + 1] + ny * 1.4 + 0.3, bwP[p + 2] + nz * 1.4, d);
      vertex(C.nv++, bwP[p] - C.x0, bwP[p + 1], bwP[p + 2] - C.z0, -bwP[p] + 40 + (k > 2 && k < 8 ? 13 : 0), bwP[p + 1] + bwP[p + 2] * 0.5, nx, ny, nz, 0.1, sun, ny < -0.3 ? 0.42 : 0.9, lerp(1, 0.5, smoothstep(0.6, 0.8, ny)), ny < -0.2 ? 0.5 : 0.2);
    }
  }
  for (i = 0; i < BOW; i++) { for (k = 0; k < 10; k++) { p = base + i * 11 + k; tri(C, 2, p, p + 11, p + 1); tri(C, 2, p + 1, p + 11, p + 12); } }
}

/** A fallen block: a squashed, lopsided dozen-sided stone, half sunk. */
var STONE = [[0, 1, 0], [0.9, 0.35, 0.1], [0.3, 0.45, 0.85], [-0.75, 0.4, 0.5], [-0.7, 0.5, -0.6], [0.35, 0.35, -0.95],
  [0.8, -0.5, 0.5], [-0.3, -0.5, 0.95], [-1, -0.5, -0.1], [-0.1, -0.5, -1], [0.85, -0.5, -0.55]];
var STONE_T = [0, 2, 1, 0, 3, 2, 0, 4, 3, 0, 5, 4, 0, 1, 5, 1, 2, 6, 2, 7, 6, 2, 3, 7, 3, 8, 7, 3, 4, 8, 4, 9, 8, 4, 5, 9, 5, 10, 9, 5, 1, 10, 1, 6, 10];
function boulder(C, s, z, y, r, seed, lod) {
  if (C.nv + STONE_T.length > MAXV) { return; }
  var x = pathX(z) - s;
  var t = hash2(seed, 1) * 6.28;
  var ct = Math.cos(t), st = Math.sin(t);
  var sx = r * (0.8 + 0.6 * hash2(seed, 2)), sy = r * (0.55 + 0.6 * hash2(seed, 3)), sz = r * (0.8 + 0.5 * hash2(seed, 4));
  var sun = sunAt(x, y + sy + 0.3, z, C.sun);
  var tone = hash2(seed, 5) * 0.9 - 0.35;
  for (var i = 0; i < STONE_T.length; i += 3) {
    for (var k = 0; k < 3; k++) {
      var P = STONE[STONE_T[i + k]];
      var j = 0.8 + 0.4 * hash2(seed, STONE_T[i + k] + 20);
      var a = P[0] * sx * j, b = P[2] * sz * j;
      var o = k === 0 ? spA : k === 1 ? spB : spC;
      o[0] = x + a * ct - b * st; o[1] = y + P[1] * sy * j; o[2] = z + a * st + b * ct;
    }
    var ux = spB[0] - spA[0], uy = spB[1] - spA[1], uz = spB[2] - spA[2];
    var vx = spC[0] - spA[0], vy = spC[1] - spA[1], vz = spC[2] - spA[2];
    var nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
    for (k = 0; k < 3; k++) {
      o = k === 0 ? spA : k === 1 ? spB : spC;
      vertex(C.nv + k, o[0] - C.x0, o[1], o[2] - C.z0, o[0] * 0.7 + o[2] * 0.7 - C.z0 * 0.7 + seed % 40, o[1] + seed % 31, nx, ny, nz, tone, sun, o[1] > y + sy * 0.2 ? 0.95 : 0.45, 1, 0.1);
    }
    tri(C, lod, C.nv, C.nv + 1, C.nv + 2);
    C.nv += 3;
  }
}

/** Loose rock, a few pieces a call. In the road nothing is taller than a tyre will take. */
function looseSlice(C) {
  var step = C.r++;
  var r = seeded(C.i0 * 131 + step * 977 + 5);
  var b, z, q, s, side, br;
  if (step === 0) {
    for (b = 0; b < ARCHES.length; b++) { z = ARCHES[b].m * STRETCH; if (z >= C.z0 && z < C.z0 + CHUNK) { arch(C, ARCHES[b]); } }
    return true;
  }
  if (step < 8) {
    // What has come down: on the benches in heaps, a big one and its children, and along their lips.
    var fam = seeded(C.i0 * 37 + step * 11);
    side = fam() < 0.5 ? 0 : 1;
    z = C.z0 + CHUNK * fam();
    q = row(Math.round(z / DZ));
    if (rowBK[side][q] < 0.45) { return true; }
    var far = HARD + 1.6 + (rowBD[side][q] * 0.5 - 3) * fam() * fam();
    var big = 0.8 + 2.6 * fam() * fam();
    for (b = 0; b < 5; b++) {
      br = b === 0 ? big : big * (0.18 + 0.5 * r() * r());
      s = Math.max(HARD + 0.9 + br, far + (b ? (r() - 0.5) * big * 5 : 0));
      var bz = z + (b ? (r() - 0.5) * big * 6 : 0);
      var sg = side ? s : -s;
      boulder(C, sg, bz, benchNow(row(Math.round(bz / DZ)), sg) - br * 0.15, br, Math.floor(r() * 99999), br > 1.1 ? 1 : 0);
    }
    return true;
  }
  if (step < 12) {
    // Along the foot of the walls, and cobbles where the stream has left them.
    for (b = 0; b < 4; b++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      var foot = r() < 0.6;
      s = foot ? (r() < 0.5 ? -1 : 1) * (12.6 + 1.2 * r()) : rowSW[q] + (r() < 0.5 ? -1 : 1) * (rowSH[q] + 0.8 + 2.5 * r());
      if (forkAt(z / STRETCH) || Math.abs(s) > 14) { continue; }
      br = foot ? 0.28 + 0.4 * r() * r() : 0.14 + 0.16 * r();
      boulder(C, s, z, groundAt(s, z) - br * 0.1, br, Math.floor(r() * 99999), 0);
    }
    return true;
  }
  return false;
}

/* ---- the stream ---- */

var RIV_V = 20;
var rvBuf = new ArrayBuffer((CH_ROWS / 2 + 1) * 6 * RIV_V);
var rvF = new Float32Array(rvBuf);
var rvB = new Uint8Array(rvBuf);
var RIV_E = [0.25, -0.9, -99, -99, -0.9, 0.25];   // the sheet's columns, from the water's edge; -99 the middle

function riverMesh(C) {
  var nv = 0;
  var idx = [];
  for (var r = 0; r <= CH_ROWS; r += 2) {
    var i = C.i0 + r;
    var q = row(i);
    var px = pxAt(i);
    var az = pathSlope(i * DZ, 20) - (streamAt(i * DZ + 4) - streamAt(i * DZ - 4)) / 8;
    var ax = 1 / Math.sqrt(1 + az * az);
    az *= ax;
    var deep = -bedOf(rowSH[q]);
    for (var c = 0; c < 6; c++) {
      var edge = rowSE[c < 3 ? 0 : 1][q];
      var d = Math.max(0, RIV_E[c] < -9 ? (edge - 0.9) * 0.35 : edge + RIV_E[c]);
      var s = clamp(rowSW[q] + (c < 3 ? -d : d), -HARD - 0.3, HARD + 0.3);
      rvF[nv * 5] = px - s - C.x0;
      rvF[nv * 5 + 1] = deep * smoothstep(0, 1.9, -shoreNow(q, s));
      rvF[nv * 5 + 2] = r * DZ;
      rvF[nv * 5 + 3] = shoreNow(q, s);
      rvB[nv * RIV_V + 16] = sunAt(px - s, 0.2, i * DZ, r === CH_ROWS ? C.sunE : C.sun) * 255;
      rvB[nv * RIV_V + 17] = lerp(0.62, 0.05, rowOut[q]) * 255;
      rvB[nv * RIV_V + 18] = (ax + 1) * 127.5;
      rvB[nv * RIV_V + 19] = (az + 1) * 127.5;
      if (r < CH_ROWS && c < 5 && (Math.max(rowSE[0][q], rowSE[1][q]) > 0 || Math.max(rowSE[0][row(i + 2)], rowSE[1][row(i + 2)]) > 0)) { idx.push(nv, nv + 6, nv + 1, nv + 1, nv + 6, nv + 7); }
      nv++;
    }
  }
  C.riv = idx.length ? { vbo: buffer(gl.ARRAY_BUFFER, new Uint8Array(rvBuf, 0, nv * RIV_V)), ibo: buffer(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(idx)), count: idx.length } : null;
}

function buffer(kind, data) {
  var b = gl.createBuffer();
  gl.bindBuffer(kind, b);
  gl.bufferData(kind, data, gl.STATIC_DRAW);
  return b;
}

/* ---------------- plants: cards, a buffer and a draw a chunk (../canyon/life.js) ---------------- */

var VEG_V = 28;
var VEG_N = 420;
var vgBuf = new ArrayBuffer(VEG_N * 4 * VEG_V);
var vgF = new Float32Array(vgBuf);
var vgU = new Uint8Array(vgBuf);
var vg16 = new Uint16Array(vgBuf);
var vegProg = null;
var vegIbo = null;
var vegTex = null;
var P_TREE = ['cotton0', 'cotton1', 'cotton2'];
var P_JUN = ['juniper0', 'juniper1', 'juniper2'];
var P_LOW = ['sage0', 'sage1', 'sage2', 'grass0', 'grass1', 'yucca0'];
var P_TUFT = ['grass0', 'grass1', 'grass0', 'sage2'];

function vegInit() {
  vegProg = R3.program('#define HP highp\nattribute vec3 aPos;\nattribute vec2 aOff;\nattribute vec2 aUV;\nattribute vec4 aLit;\nuniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec3 uRt;\nuniform vec3 uSunC;\nuniform vec3 uAmb;\nuniform vec3 uGl;\nuniform float uT;\n' + R3.FOG_GLSL
    + 'varying vec2 vUV;\nvarying vec3 vL;\nvarying vec4 vF;\nvoid main() {\n  vec3 p = aPos + uOff;\n  float s = sin(uT * 1.7 + aPos.x * 0.7 + aPos.z) * aOff.y * 0.018;\n  p += uRt * (aOff.x + s);\n  p.y += aOff.y;\n  gl_Position = uVP * vec4(p, 1.0);\n  vUV = aUV;\n'
    + '  vec3 v = p / max(length(p), 0.01);\n  float b = max(dot(v, uSun), 0.0);\n  b *= b;\n'
    + '  vL = (uAmb * (0.62 + 0.70 * aLit.y) + uSunC * aLit.x * (0.78 + 0.62 * b * b)) * (0.80 + 0.40 * aLit.z);\n  vF = vec4(fogCol(v), fogAmt(p));\n}\n',
  'precision mediump float;\nuniform sampler2D uTex;\nvarying vec2 vUV;\nvarying vec3 vL;\nvarying vec4 vF;\nvoid main() {\n  vec4 t = texture2D(uTex, vUV, -0.6);\n  if (t.a < 0.42) { discard; }\n  vec3 c = t.rgb * vL;\n  c /= 1.0 + max(max(c.r, c.g) - 0.36, 0.0) * 1.1;\n  gl_FragColor = vec4(mix(c, vF.rgb, vF.a), 1.0);\n}\n',
  ['aPos', 'aOff', 'aUV', 'aLit'], ['uVP', 'uOff', 'uRt', 'uSunC', 'uAmb', 'uGl', 'uT', 'uTex'].concat(R3.FOG_U));
  var idx = new Uint16Array(VEG_N * 6);
  for (var i = 0; i < VEG_N; i++) { idx.set([i * 4, i * 4 + 1, i * 4 + 2, i * 4, i * 4 + 2, i * 4 + 3], i * 6); }
  vegIbo = buffer(gl.ELEMENT_ARRAY_BUFFER, idx);
  vegTex = flatTex([0, 0, 0, 0]);
  picture(TEXC_PLANTS, function (im) { vegTex = uploadPlain(im, gl.RGBA, 0, gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_NEAREST); });
}

function pick(list, r) { return list[Math.floor(r() * list.length)]; }

function plant(C, name, s, z, y, k, r) {
  if (C.vn >= VEG_N) { return; }
  var A = PLANTS[name];
  var x = pathX(z) - s;
  var w = A[4] * k / 2;
  var h = A[5] * k;
  var sun = sunAt(x, y + h * 0.6, z, C.sun);
  var flip = r() < 0.25 ? -1 : 1;              // mostly the way it was lit
  var tint = r();
  for (var i = 0; i < 4; i++) {
    var o = (C.vn * 4 + i) * VEG_V;
    var e = i === 0 || i === 3 ? -1 : 1;
    var t = i > 1 ? 1 : 0;
    vgF[o / 4] = x - C.x0; vgF[o / 4 + 1] = y - 0.08 * k; vgF[o / 4 + 2] = z - C.z0;
    vgF[o / 4 + 3] = e * w; vgF[o / 4 + 4] = t * h;
    vg16[o / 2 + 10] = (A[0] + (e * flip < 0 ? 0.5 : A[2] - 0.5)) * 128; vg16[o / 2 + 11] = (A[1] + (t ? 0.5 : A[3] - 0.5)) * 128;
    vgU[o + 24] = sun * 255; vgU[o + 25] = (t ? 1 : 0.35) * 255; vgU[o + 26] = tint * 255; vgU[o + 27] = 0;
  }
  C.vn++;
}

/** Plants for a chunk, big ones first so that far away only they are drawn. */
function vegSlice(C) {
  if (C.vstep < 0) { C.vstep = 0; C.vn = 0; C.vbig = 0; }
  var step = C.vstep++;
  var r = seeded(C.k * 7919 + step * 101 + 17);
  var i, q, z, s, side, sg;
  if (step < 3) {
    // Cottonwoods, in groves on the benches: near enough the road to throw their shade over it.
    for (i = 0; i < 7; i++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      side = r() < 0.55 ? 0 : 1;
      if (rowBK[side][q] < 0.5 || rowOut[q] > 0.3 || vnoise(z / 60, side ? 401.5 : 431.5) < 0.46) { continue; }
      s = HARD + 3.6 + 15 * r() * r();
      sg = side ? s : -s;
      plant(C, r() < 0.2 ? 'cotton2' : pick(P_TREE, r), sg, z, benchNow(q, sg), 0.42 + 0.40 * r(), r);
    }
    return true;
  }
  if (step < 6) {
    // Junipers, cactus and dead wood over the lip and up the slope; a few on the shelf far above.
    for (i = 0; i < 9; i++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      side = r() < 0.5 ? 0 : 1;
      var high = r() < 0.3;
      if (high) {
        var o = q * NW;
        var f = r();
        if (rowWS[side][o + 15] - rowWS[side][o + 14] < 5 || rowOut[q] > 0.1) { continue; }
        s = lerp(rowWS[side][o + 14], rowWS[side][o + 15], f);
        plant(C, pick(P_JUN, r), side ? s : -s, z, lerp(rowWH[side][o + 14], rowWH[side][o + 15], f), 0.8 + 0.7 * r(), r);
        continue;
      }
      if (rowBK[side][q] < 0.45) { continue; }
      s = HARD + 2.2 + (rowBD[side][q] * 0.55) * r();
      sg = side ? s : -s;
      plant(C, r() < 0.13 ? 'snag0' : r() < 0.35 ? pick(['cactus0', 'cactus1', 'ocotillo0'], r) : pick(P_JUN, r), sg, z, benchNow(q, sg), 0.55 + 0.6 * r(), r);
    }
    return true;
  }
  if (step === 6) { C.vbig = C.vn; }
  if (step < 11) {
    // Along the lips and the walls' feet: what goes by closest.
    for (i = 0; i < 16; i++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      side = r() < 0.5 ? 0 : 1;
      if (r() < 0.55) {
        if (rowBK[side][q] < 0.45 || vnoise(z / 17, side * 40 + 480) < 0.36) { continue; }
        s = HARD + 1.3 + 6 * r() * r();
        sg = side ? s : -s;
        plant(C, pick(P_LOW, r), sg, z, benchNow(q, sg), 0.7 + 0.7 * r(), r);
      } else {
        s = 11.6 + 2.2 * r();
        if (forkAt(z / STRETCH) || vnoise(z / 13, side * 40 + 510) < 0.40) { continue; }
        sg = side ? s : -s;
        var wet = Math.abs(sg - rowSW[q]) < rowSH[q] + 3.4 && rowSH[q] > 0.5;
        if (Math.abs(sg - rowSW[q]) < rowSH[q] + 0.6) { continue; }
        plant(C, wet && r() < 0.6 ? pick(['willow0', 'willow1'], r) : pick(P_LOW, r), sg, z, groundNow(q, sg), wet ? 0.30 + 0.25 * r() : 0.45 + 0.5 * r(), r);
      }
    }
    return true;
  }
  if (step < 15) {
    // Tufts on the floor, off the wheel tracks: small enough to drive over.
    for (i = 0; i < 18; i++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      s = (r() < 0.5 ? -1 : 1) * (3.6 + 8.6 * r());
      if (forkAt(z / STRETCH) || nearFork(z / STRETCH, 24) > 0.2 || Math.abs(s - rowSW[q]) < rowSH[q] + 0.8 || vnoise(z / 15 + s / 9, s / 11 + 450) < 0.50) { continue; }
      plant(C, pick(P_TUFT, r), s, z, groundNow(q, s), 0.22 + 0.26 * r(), r);
    }
    return true;
  }
  C.vstep = -1;
  return false;
}

function finishChunk(C) {
  freeChunk(C);
  C.vbo = buffer(gl.ARRAY_BUFFER, new Uint8Array(bBuf, 0, C.nv * LAND_V));
  C.ibo = gl.createBuffer();
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, C.ibo);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, (C.n[0] + C.n[1] + C.n[2]) * 2, gl.STATIC_DRAW);
  C.at = [0, C.n[0], C.n[0] + C.n[1]];
  C.count = C.n.slice();
  for (var k = 0; k < 3; k++) { gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, C.at[k] * 2, bI[k].subarray(0, C.n[k])); }
  C.live = C.riv;
  C.veg = C.vn ? { vbo: buffer(gl.ARRAY_BUFFER, new Uint8Array(vgBuf, 0, C.vn * 4 * VEG_V)), n: C.vn, big: C.vbig } : null;
}

function freeChunk(C) {
  if (C.vbo) { gl.deleteBuffer(C.vbo); gl.deleteBuffer(C.ibo); C.vbo = null; }
  if (C.live) { gl.deleteBuffer(C.live.vbo); gl.deleteBuffer(C.live.ibo); C.live = null; }
  if (C.veg) { gl.deleteBuffer(C.veg.vbo); C.veg = null; }
}

/* ---------------- which chunks there are ---------------- */

var AHEAD = 8;                              // chunks in front of the one the camera is in
var BEHIND = 3;                             // and kept at its back: the last picture of a run looks the way she came
var chunks = [];                            // in order of z

/** What would make a chunk look different: the forks over it and the hour. */
function chunkKey(k) {
  var z0 = k * CHUNK;
  var key = '' + dayOffset;
  for (var i = 0; i < rule.forks.length; i++) {
    var f = rule.forks[i];
    if ((f.start - 32) * STRETCH < z0 + CHUNK && (f.start + FORK_LEN + 32) * STRETCH > z0) { key += '|' + f.start + ',' + (f.slot ? 1 : 0); }
  }
  return key;
}

/** Keeps the right chunks alive around camera z and builds what is missing, nearest first. */
function landStep(z, budget) {
  var first = Math.floor((z - 6) / CHUNK);
  var last = Math.min(first + AHEAD, Math.floor((EXIT_Z + 1500) / CHUNK));
  for (var i = chunks.length - 1; i >= 0; i--) {
    if (chunks[i].k < first - BEHIND || chunks[i].k > last + 1) {
      if (chunks[i] === building) { building = null; }
      freeChunk(chunks[i]);
      chunks.splice(i, 1);
    }
  }
  var until = performance.now() + budget;
  for (var k = Math.max(-1, first - (game.s > 1 ? BEHIND : 0)); k <= last; k++) {
    var C = null;
    for (i = 0; i < chunks.length; i++) { if (chunks[i].k === k) { C = chunks[i]; } }
    var key = chunkKey(k);
    if (!C) {
      C = { k: k, z0: k * CHUNK, i0: k * CH_ROWS, x0: Math.round(pathX(k * CHUNK + CHUNK / 2)), state: 0, key: key, vbo: null, live: null, veg: null, seen: false };
      chunks.push(C);
      chunks.sort(function (a, b) { return a.k - b.k; });
    } else if (C.key !== key) {
      C.key = key;
      C.state = 0;
      dropRows(C);
    }
    if (C.state !== 9) {
      if (building && building !== C && building.state !== 9) { building.state = 0; }   // the scratch is one chunk's at a time
      building = C;
      buildSlice(C, until);
      return false;
    }
  }
  return true;
}

/** Rows are kept by number: when the rules change over a chunk its rows must be made again. */
function dropRows(C) {
  for (var r = -2; r <= CH_ROWS + 2; r++) {
    var i = C.i0 + r;
    var q = ((i % RING) + RING) % RING;
    if (rowKey[q] === i) { rowKey[q] = -99999; }
  }
}

var thrift = 1;                   // 0.4..1, what the last picture cost has to say in how far detail reaches (drive.js)
var LOD_1 = 100;                  // metres to a chunk's near end within which every row is drawn
var LOD_2 = 300;                  // and every second one
var VEG_FAR = 560;
var VEG_NEAR = 170;               // the low scrub, within this

function landDraw(cam) {
  var pr = R3.use(landProg);
  var u = pr.u;
  gl.disable(gl.CULL_FACE);
  gl.uniformMatrix4fv(u.uVP, false, cam.vp);
  setFog(pr);
  gl.uniform3fv(u.uSky, light.sky);
  gl.uniform3fv(u.uGnd, light.gnd);
  gl.uniform3fv(u.uBounce, light.bounce);
  gl.uniform3fv(u.uLit, light.key);
  gl.uniform3fv(u.uSunF, light.sunCol);
  gl.uniform4fv(u['uPt[0]'], lampP);
  gl.uniform3fv(u['uPc[0]'], lampC);
  gl.uniform4fv(u['uPd[0]'], lampD);
  gl.uniform3fv(u.uSoil, light.soil);
  gl.uniform3fv(u.uSand, light.sand);
  gl.uniform3fv(u.uPool, light.pool);
  gl.uniform1i(u.uWall, 0);
  gl.uniform1i(u.uNear, 1);
  gl.uniform1i(u.uStr, 2);
  gl.activeTexture(gl.TEXTURE2);
  gl.bindTexture(gl.TEXTURE_2D, landTex.str);
  gl.activeTexture(gl.TEXTURE1);
  gl.bindTexture(gl.TEXTURE_2D, landTex.near);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, landTex.wall);
  var wet = 0;
  for (var i = 0; i < chunks.length; i++) {
    var C = chunks[i];
    C.seen = false;
    if (!C.vbo) { continue; }
    var x = C.x0 - cam.x;
    var z = C.z0 - cam.z;
    if (!R3.sphereVisible(cam.planes, x, 40 - cam.y, z + CHUNK / 2, 175)) { continue; }
    if (cam.fwd[0] * x + cam.fwd[2] * (z + CHUNK / 2) + Math.abs(cam.fwd[0]) * 130 + Math.abs(cam.fwd[2]) * CHUNK / 2 < 0) { continue; }
    C.seen = true;
    gl.uniform3f(u.uOff, x, -cam.y, z);
    gl.uniform4f(u.uAt, ((C.x0 % 960) + 960) % 960, C.z0 % 960, C.live && ++wet <= WET_MAX ? 0 : 1, 0);
    gl.bindBuffer(gl.ARRAY_BUFFER, C.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, C.ibo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, LAND_V, 0);
    gl.vertexAttribPointer(1, 2, gl.FLOAT, false, LAND_V, 12);
    gl.vertexAttribPointer(2, 4, gl.BYTE, true, LAND_V, 20);
    gl.vertexAttribPointer(3, 4, gl.UNSIGNED_BYTE, true, LAND_V, 24);
    var off = Math.max(z, -z - CHUNK);
    var k = off > LOD_2 * lodBias * thrift ? 2 : off > LOD_1 * lodBias * thrift ? 1 : 0;
    gl.drawElements(gl.TRIANGLES, C.count[k], gl.UNSIGNED_SHORT, C.at[k] * 2);
    frameStats.draws++;
    frameStats.tris += C.count[k] / 3;
  }
}

function vegDraw(cam, t) {
  var pr = R3.use(vegProg);
  var u = pr.u;
  gl.disable(gl.CULL_FACE);
  gl.uniformMatrix4fv(u.uVP, false, cam.vp);
  setFog(pr);
  var fl = Math.sqrt(cam.fwd[0] * cam.fwd[0] + cam.fwd[2] * cam.fwd[2]) || 1;
  gl.uniform3f(u.uRt, -cam.fwd[2] / fl, 0, cam.fwd[0] / fl);
  // A leaf is pale: by the moon it would glow.
  var k = lerp(1, 0.55, light.night);
  gl.uniform3f(u.uSunC, light.sunCol[0] * k, light.sunCol[1] * k, light.sunCol[2] * k);
  gl.uniform3f(u.uAmb, light.sky[0] + light.bounce[0] * 0.5, light.sky[1] + light.bounce[1] * 0.5, light.sky[2] + light.bounce[2] * 0.5);
  gl.uniform1f(u.uT, t % 628.3185);
  gl.uniform1i(u.uTex, 0);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, vegTex);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, vegIbo);
  for (var i = 0; i < chunks.length; i++) {
    var C = chunks[i];
    if (!C.seen || !C.veg) { continue; }
    var z = C.z0 - cam.z;
    var off = Math.max(z, -z - CHUNK);
    if (off > VEG_FAR * lodBias * thrift) { continue; }
    gl.uniform3f(u.uOff, C.x0 - cam.x, -cam.y, z);
    gl.bindBuffer(gl.ARRAY_BUFFER, C.veg.vbo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, VEG_V, 0);
    gl.vertexAttribPointer(1, 2, gl.FLOAT, false, VEG_V, 12);
    gl.vertexAttribPointer(2, 2, gl.UNSIGNED_SHORT, true, VEG_V, 20);
    gl.vertexAttribPointer(3, 4, gl.UNSIGNED_BYTE, true, VEG_V, 24);
    var n = off > VEG_NEAR * lodBias * thrift ? C.veg.big : C.veg.n;
    gl.drawElements(gl.TRIANGLES, n * 6, gl.UNSIGNED_SHORT, 0);
    frameStats.draws++;
    frameStats.tris += n * 2;
  }
}
