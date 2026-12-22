'use strict';

/**
 * The canyon's rock and ground, drawn (3.39). A chunk is CH_ROWS rows of shape.js: one skin from rim to
 * rim, the slabs across it, then loose rock - spires, hoodoos, boulders - all one vertex buffer and one
 * draw. Two sets of indices share it: every row near by, every second row further off; the end rows are
 * whole in both, so chunks of different detail still meet.
 *
 * Shadow is worked out once per vertex, for where the sun will be as the plane goes by: the shadow of
 * one wall lying across the other is most of what makes this look like a canyon.
 */

var CH_ROWS = 40;
var CHUNK = CH_ROWS * DZ;        // 192 m, 24 m of run
var LAND_V = 24;                 // bytes a vertex
var STR_W = 192;                 // metres a tile of the strata picture along a wall; it is 256 m tall
var DET_W = 27;                  // and of the detail

var HP_DEF = '#ifdef GL_FRAGMENT_PRECISION_HIGH\n#define HP highp\n#else\n#define HP mediump\n#endif\n';

function rockShaders(FOG) {
  var vs = HP_DEF + 'attribute vec3 aPos;\nattribute float aU;\nattribute vec4 aNor;\nattribute vec4 aMat;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec3 uSky;\nuniform vec3 uGnd;\nuniform vec3 uBounce;\nuniform vec4 uAt;\nuniform vec3 uLit;\nuniform vec4 uPt[3];\nuniform vec3 uPc[3];\n' + FOG
    + 'varying vec4 vUV;\nvarying vec4 vG;\nvarying vec4 vAmb;\nvarying vec4 vMat;\nvarying vec4 vFog;\n'
    + 'void main() {\n'
    + '  vec3 p = aPos + uOff;\n  gl_Position = uVP * vec4(p, 1.0);\n'
    + '  vec3 n = normalize(aNor.xyz);\n'
    + '  float h = aPos.y - aNor.w * 24.0;\n'
    // Side on: along the face and up. A flat place takes the same two pictures from above.
    + '  vUV = vec4(aU * ' + (1 / STR_W).toFixed(8) + ', 1.0 - h * 0.00390625, aU * ' + (1 / DET_W).toFixed(8) + ', -h * ' + (1 / DET_W).toFixed(8) + ');\n'
    + '  vG = vec4((aPos.xz + uAt.xy) * ' + (1 / DET_W).toFixed(8) + ', (aPos.xz + uAt.xy) * 0.0046296296);\n'
    + '  float lam = max((dot(n, uLit) + 0.10) / 1.10, 0.0);\n'
    // Shade in a canyon is not grey: blue from the sky above, and red off the lit wall across the way.
    + '  vec2 sh = uLit.xz / max(length(uLit.xz), 0.01);\n'
    + '  float away = max(-dot(n.xz, sh), 0.0);\n'
    + '  float deep = clamp(1.0 - h * 0.0042, 0.25, 1.0);\n'
    + '  vec3 a = mix(uGnd, uSky, n.y * 0.5 + 0.5) + (uBounce * (away * 0.85 + max(-n.y, 0.0) * 0.95 + 0.15) + uSky * (max(-n.y, 0.0) * 0.16)) * deep;\n'
    + '  a *= 0.30 + 0.70 * aMat.y;\n'
    // Lamps and fires: each a pool on what faces it.
    + '  for (int i = 0; i < 3; i++) {\n    vec3 q = uPt[i].xyz - p;\n    float d2 = dot(q, q);\n    float e = d2 * uPt[i].w;\n    a += uPc[i] * ((0.25 + 0.75 * max(dot(n, q) * inversesqrt(d2 + 1.0), 0.0)) / (1.0 + e + e * e));\n  }\n'
    + '  vAmb = vec4(a, lam);\n'
    + '  vMat = vec4(aMat.x, max(-n.y - 0.3, 0.0) * 1.4 * aMat.y * aMat.y, aMat.z, aMat.w);\n'
    + '  vec3 v = p / max(length(p), 0.01);\n  vFog = vec4(fogCol(v), fogAmt(p));\n}\n';
  // aMat: x how much sun gets here, y how open to the sky, z 0 ground .. 0.5 flat rock .. 1 face, w ground: 0 sand 0.5 scree 1 green; face: ledgy
  var fs = HP_DEF + 'precision mediump float;\n'
    + 'uniform sampler2D uStr;\nuniform sampler2D uDet;\nuniform vec3 uSunF;\nuniform vec3 uSoil;\nuniform vec3 uSand;\nuniform sampler2D uSea;\nuniform vec3 uCau;\nuniform vec3 uPool;\nuniform vec4 uWav;\n'
    + 'varying HP vec4 vUV;\nvarying HP vec4 vG;\nvarying vec4 vAmb;\nvarying vec4 vMat;\nvarying vec4 vFog;\n'
    + 'void main() {\n'
    + '  vec4 m = texture2D(uDet, vG.zw, 1.0);\n'
    + '  float k = vMat.z + (m.b - 0.5) * 0.30;\n'
    + '  bool face = k > 0.72;\n'
    + '  vec4 d = texture2D(uDet, face ? vUV.zw : vG.xy, -0.5);\n'
    + '  vec3 c;\n  float r;\n'
    + '  if (k > 0.30) {\n'
    + '    r = face ? mix(d.r, d.g, vMat.w) : mix(d.r, d.b, 0.88);\n'
    // From above a bed is one colour, not the stripes of its edge: the picture's soft copy.
    + '    c = texture2D(uStr, face ? vUV.xy : vec2(m.b * 0.5 + m.r * 0.3, vUV.y), face ? -0.4 : 5.0).rgb * (face ? 0.54 + 0.92 * r : vMat.y > 0.02 ? 0.80 + 0.40 * r : 0.64 + 0.72 * r) * (0.86 + 0.28 * m.r);\n'
    // Dust and broken rock lie on whatever is flat.
    + '    if (!face && vMat.y > 0.02) {\n      c = mix(c, uSoil * (0.60 + 0.6 * r), 0.35);\n    }\n'
    + '    if (!face && vMat.y <= 0.02) {\n      c = mix(c, uSoil * (0.55 + 0.9 * r), 0.45);\n'
    // Sand lies in drifts on bare rock, and where it does not the rock is dark with varnish and lichen.
    + '      c *= 0.70 + 0.34 * smoothstep(0.40, 0.55, m.g + (d.g - 0.5) * 0.5);\n'
    + '      c = mix(c, uSand * (0.5 + 1.0 * d.a), smoothstep(0.49, 0.60, m.a + (d.a - 0.5) * 0.4) * 0.75);\n    }\n'
    + '  } else {\n'
    + '    float sc = smoothstep(0.30, 0.62, vMat.w + (m.b - 0.5) * 1.3);\n'
    + '    r = mix(d.a, d.b, sc);\n'
    + '    c = mix(uSand, uSoil, clamp(sc * 0.8 + (m.a - 0.5) * 2.4, 0.0, 1.0)) * (0.42 + 1.16 * r);\n'
    + '    c = mix(c, vec3(0.33, 0.37, 0.17) * (0.35 + 1.3 * d.b), smoothstep(0.72, 0.95, vMat.w + (m.r - 0.5) * 0.35));\n'
    + '  }\n'
    // A few pools lie along the dry gulch, dark and wet round the edge.
    + '  float po = 0.0;\n  if (vMat.z < 0.055) {\n    float dip = 1.0 - vMat.z * 18.0 + (m.r - 0.5) * 1.3 + (d.b - 0.5) * 0.08;\n    po = smoothstep(0.50, 0.53, dip);\n    c *= 1.0 - 0.50 * smoothstep(0.18, 0.46, dip);\n  }\n'
    // The edge of a shadow follows the rock it falls on.
    + '  float s = smoothstep(0.30, 0.70, vMat.x + (r - 0.5) * 0.35) * vAmb.a;\n'
    + '  vec3 l = vAmb.rgb + uSunF * s;\n'
    + '  if (vMat.y > 0.02) {\n    float w = texture2D(uSea, vG.zw * 3.1 + uWav.xy).b - texture2D(uSea, vG.wz * 2.3 + uWav.zw).b;\n    w = max(1.0 - abs(w) * 4.0, 0.0);\n    l += uCau * (w * w * vMat.y * 0.36);\n  }\n'
    // What the sun strikes full on rolls off instead of clipping, all three colours together, so red rock stays red.
    + '  c *= l;\n  c /= 1.0 + max(max(c.r, c.g) - 0.52, 0.0) * 0.78;\n'
    + '  gl_FragColor = vec4(mix(mix(c, mix(uPool, vFog.rgb, 0.12) * (0.90 + 0.20 * d.r), po * 0.90), vFog.rgb, vFog.a), 1.0);\n}\n';
  return [vs, fs];
}

/* ---------------- textures ---------------- */

var landTex = { str: null, det: null };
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

function landInit2() {
  var S = rockShaders(R3.FOG_GLSL);
  landProg = R3.program(S[0], S[1], ['aPos', 'aU', 'aNor', 'aMat'],
    ['uVP', 'uOff', 'uSky', 'uGnd', 'uBounce', 'uAt', 'uLit', 'uStr', 'uDet', 'uSunF', 'uSoil', 'uSand', 'uSea', 'uCau', 'uPool', 'uWav', 'uPt[0]', 'uPc[0]'].concat(R3.FOG_U));
  landTex.str = flatTex([170, 100, 64, 255]);
  landTex.det = flatTex([128, 128, 128, 128]);
  picture(TEXC_STRATA, function (im) { landTex.str = uploadPlain(im, gl.RGB, 0, gl.REPEAT, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_LINEAR); });
  picture(TEXC_DETAIL, function (im) { landTex.det = uploadPacked(im); });
  for (var i = 0; i < chunks.length; i++) { chunks[i].vbo = null; chunks[i].state = 0; }
}

/* ---------------- building a chunk ---------------- */

var NC = 2 * (NW + NR) + NF - 2;           // the skin's columns: rim, wall, floor (its ends are the walls' feet), wall, rim
var MAXV = 12000;
var MAXI = 60000;
var bBuf = new ArrayBuffer(MAXV * LAND_V);
var bF = new Float32Array(bBuf);
var bB = new Int8Array(bBuf);
var bU = new Uint8Array(bBuf);
var bI = new Uint16Array(MAXI);
var bFar = new Uint16Array(MAXI);
// While building: place across, and up, of every skin vertex.
var skinX = new Float32Array((CH_ROWS + 3) * NC);
var skinY = new Float32Array((CH_ROWS + 3) * NC);
var skinQ = new Int32Array(CH_ROWS + 3);
var skinK = new Uint8Array(NC);            // where a column comes from: 0 left wall, 1 floor, 2 right wall
var skinC = new Uint8Array(NC);
(function () {
  var n = NW + NR;
  for (var c = 0; c < NC; c++) {
    if (c < n) { skinK[c] = 0; skinC[c] = n - 1 - c; }
    else if (c < n + NF - 2) { skinK[c] = 1; skinC[c] = c - n + 1; }
    else { skinK[c] = 2; skinC[c] = c - (n + NF - 2); }
  }
})();

/* The bed's own height for the next vertices, against the height it stands at (m). */
var vShift = 0;

function vertex(i, x, y, z, u, nx, ny, nz, sun, sky, kind, w) {
  var o = i * 6;
  bF[o] = x;
  bF[o + 1] = y;
  bF[o + 2] = z;
  bF[o + 3] = u;
  o = i * LAND_V + 16;
  var l = 127 / Math.max(1e-6, Math.sqrt(nx * nx + ny * ny + nz * nz));
  bB[o] = nx * l;
  bB[o + 1] = ny * l;
  bB[o + 2] = nz * l;
  bB[o + 3] = clamp(vShift * 127 / 24, -127, 127);
  bU[o + 4] = clamp(sun, 0, 1) * 255;
  bU[o + 5] = clamp(sky, 0, 1) * 255;
  bU[o + 6] = clamp(kind, 0, 1) * 255;
  bU[o + 7] = clamp(w, 0, 1) * 255;
}

/** Does the sun reach (x, y, z), along `d`? Steps grow: near rock must be exact, a rim across the way need not. */
function sunAt(x, y, z, d) {
  if (d[1] < 0.02) { return 0; }
  var t = 5;
  var lit = 1;
  for (var i = 0; i < 26 && t < 620; i++) {
    var yy = y + d[1] * t;
    if (yy > 246) { break; }
    // The sun is wide: an edge far away throws a soft shadow, one near by a hard one.
    var a = airAt(x + d[0] * t, yy, z + d[2] * t);
    var l = 0.5 + a / (2.5 + t * 0.10);
    if (l < lit) { lit = l; }
    if (lit <= 0) { return i < 1 ? 0.3 : 0; }
    t += Math.max(4 + t * 0.10, Math.min(a * 0.7, 40));
  }
  return lit;
}

var sunDir = [0, 1, 0];

/** One chunk's build, a slice at a time. C.state: 0 nothing, 1.. rows placed, then lit, then slabs and loose rock, 9 done. */
function buildSlice(C, until) {
  if (C.state === 0) {
    C.r = 0;
    C.nv = 0;
    C.ni = 0;
    C.nf = 0;
    C.state = 1;
    lightFor(C.z0 / STRETCH - 28, sunDir);
    C.sun = sunDir.slice();
    C.vstep = -1;
  }
  while (C.state !== 9) {
    if (C.state === 1) {
      placeRow(C, C.r - 1);
      if (++C.r > CH_ROWS + 2) { C.state = 2; C.r = 0; }
    } else if (C.state === 2) {
      lightRow(C, C.r);
      if (++C.r > CH_ROWS) { skinIndices(C); C.state = 3; C.r = 0; }
    } else if (C.state === 3) {
      if (!slabSlice(C)) { C.state = 4; C.r = 0; }
    } else if (C.state === 4) {
      if (!looseSlice(C)) { C.state = 5; C.r = 0; }
    } else if (C.state === 5) {
      riverMesh(C);
      C.state = 6;
    } else if (C.state === 6) {
      if (!lifeSlice(C)) { C.state = 7; }
    } else {
      finishChunk(C);
      C.state = 9;
      return true;
    }
    if (performance.now() > until) { return false; }
  }
  return true;
}

function placeRow(C, r) {
  var i = C.i0 + r;
  var q = row(i);
  var n = NW + NR;
  skinQ[r + 1] = q;
  var o = (r + 1) * NC;
  var px = PX[clamp(i - PX0, 0, PXN - 1)];
  for (var c = 0; c < NC; c++) {
    var k = skinK[c];
    var cc = skinC[c];
    if (k === 1) {
      skinX[o + c] = px - rowFS[q * NF + cc];
      skinY[o + c] = rowFH[q * NF + cc];
    } else {
      var s = rowS[k >> 1][q * n + cc];
      skinX[o + c] = k === 0 ? px + s : px - s;
      skinY[o + c] = rowH[k >> 1][q * n + cc];
    }
  }
}

function lightRow(C, r) {
  var o = (r + 1) * NC;
  var i = C.i0 + r;
  var q = skinQ[r + 1];
  var z = i * DZ;
  var zl = r * DZ;
  var dip = rowDip[q];
  var d = C.sun;
  var low = d[1] < 0.02;
  for (var c = 0; c < NC; c++) {
    var x = skinX[o + c];
    var y = skinY[o + c];
    var ca = c > 0 ? c - 1 : c;
    var cb = c < NC - 1 ? c + 1 : c;
    while (ca > 0 && skinX[o + ca] === x) { ca--; }
    while (cb < NC - 1 && skinX[o + cb] === x) { cb++; }
    // Along the canyon, and across it from left to right: their cross points into the air.
    var ax = skinX[o + NC + c] - skinX[o - NC + c];
    var ay = skinY[o + NC + c] - skinY[o - NC + c];
    var az = 2 * DZ;
    var bx = skinX[o + cb] - skinX[o + ca];
    var by = skinY[o + cb] - skinY[o + ca];
    var nx = ay * 0 - az * by;
    var ny = az * bx - ax * 0;
    var nz = ax * by - ay * bx;
    // (a x b), with b.z = 0; b runs toward -x, so turn it to face up and inward.
    var L = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
    nx = -nx / L * -1;
    ny = -ny / L;
    nz = -nz / L;
    nx = -nx;
    var k = skinK[c];
    var cc = skinC[c];
    var kind;
    var w;
    var u;
    vShift = k === 1 ? dip : rowV[k >> 1][q * (NW + NR) + cc];
    var sky = 0.55 + 0.45 * smoothstep(-0.2, 0.9, ny);
    if (k === 1) {
      kind = 0.10;
      var f = cc;
      w = f <= 2 ? 0.52 : f === 3 || f === 9 ? 0.86 : f < 9 ? 0.1 : f < 13 ? 0.40 : 0.34;
      sky *= 0.62 + 0.38 * smoothstep(-60, 60, y);
      if (rowBK[q] > 0.3 && f >= FIN_L) {
        // The fin is bare rock with a skin of sand in its hollows; the gulch a dry wash with blocks along its sides.
        var up = smoothstep(0.48, 0.70, ny);
        w = 0.42;
        if (f === FIN_L || f === FIN_R + 1) { kind = lerp(0.9, 0.12, up); w = 0.5; }
        else if (f < FIN_TOP || f === FIN_R) { kind = lerp(1, 0.44, up); w = 0.35; }
        else if (f <= 16) { kind = f === 15 ? 0.36 : 0.46; }
        else if (rowGul[q] > y - 3 && rowGul[q] < floorY(z) - 3) { kind = 0.10; w = 0.10 + 0.5 * vnoise(z / 26, 118.5); if (f === 19 && vnoise(z / 34, 119.5) > 0.74) { kind = 0; } }
        else { kind = 0.40; }
        if (f < FIN_TOP || f > 16) { sky *= 0.72 + 0.28 * smoothstep(-34, -2, y - floorY(z)); }
      }
      u = z + (x - skinX[o + NW]) * 0.8;
    } else {
      var s1 = k >> 1;
      if (cc >= NW) {
        // Where the rim steps up to a higher bed, the ground behind it is a cliff too, and is drawn as one.
        kind = lerp(1, 0.18, smoothstep(0.42, 0.66, ny));
        w = 0.45;
      } else {
        var bk = BEDS[WCOL[cc].b].k;
        kind = bk === 1 ? 0.12 + 0.9 * smoothstep(0.30, 0.08, ny) : lerp(1, 0.46, smoothstep(0.48, 0.66, ny));
        w = bk === 0 ? 0.12 : bk === 2 ? 0.95 : 0.56;
        // Inside a cleft or an alcove the sky is a strip.
        var lean = skinX[o + c] - 0.5 * (skinX[o + NC + c] + skinX[o - NC + c]);
        sky *= clamp(1 - (k === 0 ? 1 : -1) * lean * 0.10, 0.45, 1.1);
        if (bk === 0 && WCOL[cc].f < 0.12) { sky *= 0.82; }
        // The floor of an alcove is ground, whatever the cliff over it is.
        if (bk === 0 && WCOL[cc].f === 0 && cc > 0) { var p1 = q * (NW + NR) + cc; if (rowS[s1][p1] - rowS[s1][p1 - 1] > 3.2) { kind = 0.40; } }
      }
      u = ARC[s1 * 3 + (cc >= NW ? 2 : ARC_BED[WCOL[cc].b])][clamp(i - PX0, 0, PXN - 1)] + (s1 ? 71 : 0);
      u += (cc >= NW ? RIM_OUT[cc - NW] : WCOL[cc].f * BEDS[WCOL[cc].b].run * (BEDS[WCOL[cc].b].k ? 0.5 : 0));
    }
    u -= C.u0;
    var lam = nx * d[0] + ny * d[1] + nz * d[2];
    var sun = lam <= 0 ? 0.4 : sunAt(x + nx * 1.5, y + ny * 1.5 + 0.3, z + nz * 1.5, d);
    vertex(r * NC + c, x - C.x0, y, zl, u, nx, ny, nz, sun, sky, kind, w);
  }
  C.nv = (r + 1) * NC;
}

/* For the far mesh: how many columns on the next one it uses is, 0 for a column it skips. */
var farNext = (function () {
  var keep = [];
  for (var c = 0; c < NC; c++) {
    var k = skinK[c];
    var cc = skinC[c];
    var W = k === 1 || cc >= NW ? null : WCOL[cc];
    keep.push(!W ? !(k === 1 && (cc === 5 || cc === 11 || cc === 13 || cc === 18)) : W.f === 0 || W.f === 0.965 || (W.f > 0.25 && W.f < 0.6));
  }
  var a = new Uint8Array(NC);
  for (c = 0; c < NC - 1; c++) {
    if (!keep[c]) { continue; }
    var n = c + 1;
    while (!keep[n]) { n++; }
    a[c] = n - c;
  }
  return a;
})();

function skinIndices(C) {
  C.ni = C.nf = 0;
  function near(a, b, c) { if (!same(a, b) && !same(b, c) && !same(a, c)) { bI[C.ni++] = a; bI[C.ni++] = b; bI[C.ni++] = c; } }
  function far(a, b, c) { if (!same(a, b) && !same(b, c) && !same(a, c)) { bFar[C.nf++] = a; bFar[C.nf++] = b; bFar[C.nf++] = c; } }
  for (var r = 0; r < CH_ROWS; r++) {
    for (var c = 0; c < NC - 1; c++) {
      var i0 = r * NC + c;
      var i1 = i0 + NC;
      near(i0, i1, i0 + 1);
      near(i0 + 1, i1, i1 + 1);
      // Far off: every second row, and the columns that only round an edge are stepped over - except along
      // the chunk's two ends, which keep every one, so that a near neighbour fits.
      if (!(r & 1) && farNext[c]) {
        i1 = i0 + 2 * NC;
        var w = farNext[c];
        if (r === 0) {
          for (var f = 0; f < w; f++) { far(i0 + f, i1, i0 + f + 1); }
        } else {
          far(i0, i1, i0 + w);
        }
        if (r === CH_ROWS - 2) {
          for (f = 0; f < w; f++) { far(i0 + w, i1 + f, i1 + f + 1); }
        } else {
          far(i0 + w, i1, i1 + w);
        }
      }
    }
  }
}

/** Two corners in one place: the triangle between them is nothing. */
function same(a, b) {
  a *= 6;
  b *= 6;
  return bF[a] === bF[b] && bF[a + 1] === bF[b + 1] && bF[a + 2] === bF[b + 2];
}

/* ---- the slabs: a closed loop of NSC points a row, one row of strips after another ---- */

function slabPoint(k, r, c, C, out) {
  var i = C.i0 + clamp(r, -1, CH_ROWS + 1);
  var q = row(i);
  if (!rowSN[q * NSL + k]) { return false; }
  var p = (q * NSL + k) * NSC + c;
  out[0] = PX[clamp(i - PX0, 0, PXN - 1)] - rowSS[p];
  out[1] = rowSH[p];
  out[2] = i * DZ;
  return true;
}

function slabRowAt(C, r) { return row(C.i0 + r); }

var spA = [0, 0, 0];
var spB = [0, 0, 0];
var spC = [0, 0, 0];
var spD = [0, 0, 0];
var spE = [0, 0, 0];
var slabBase = new Int32Array(CH_ROWS + 1);
var slabRun = new Float32Array((CH_ROWS + 1) * 3);

/**
 * How much further the two faces of a slab run than the canyon does, row by row: where a leg swings out
 * from the wall the rock's grain has to be laid along the leg, or it is drawn out into a washboard. It comes
 * back to nothing at both ends of the piece, so neighbours meet.
 */
function slabMeasure(C, k) {
  for (var f = 0; f < 3; f++) {
    // One measure for the lip, one for the leg and one for the root: lines measured each for itself would shear the grain between them.
    var c = f === 2 ? 19 : f ? 12 : 9;
    var sum = 0;
    slabRun[f] = 0;
    for (var r = 1; r <= CH_ROWS; r++) {
      if (slabPoint(k, r, c, C, spA) && slabPoint(k, r - 1, c, C, spB)) {
        var dx = spA[0] - spB[0];
        var dz = spA[2] - spB[2];
        sum += Math.sqrt(dx * dx + dz * dz) - Math.abs(dz);
      }
      slabRun[r * 3 + f] = sum;
    }
    for (r = 1; r <= CH_ROWS; r++) { slabRun[r * 3 + f] -= sum * r / CH_ROWS; }
  }
}
/** One slab's rows for one step of the build. */
function slabSlice(C) {
  var k = Math.floor(C.r / (CH_ROWS + 1));
  if (k >= NSL) { return false; }
  var r = C.r - k * (CH_ROWS + 1);
  C.r++;
  if (r === 0) { slabMeasure(C, k); }
  slabBase[r] = -1;
  if (!slabPoint(k, r, 0, C, spE)) { return true; }
  if (C.nv + NSC > MAXV) { return true; }
  slabBase[r] = C.nv;
  var d = C.sun;
  var low = d[1] < 0.02;
  var along = 0;
  // Where it runs out to nothing its edge is the same worn rock as its back, not a stripe of cliff.
  var th = smoothstep(1.5, 7, rowST[slabRowAt(C, r) * NSL + k] - rowSB[slabRowAt(C, r) * NSL + k]);
  var thin = lerp(0.5, 1, th);
  // The upper rock of a slot sees nothing but the lower one.
  var shut = k === 1 ? 0.5 : 1;
  vShift = dipAt(C.z0);
  for (var c = 0; c < NSC; c++) {
    slabPoint(k, r, c, C, spE);
    if (!slabPoint(k, r - 1, c, C, spA)) { slabPoint(k, r, c, C, spA); }
    if (!slabPoint(k, r + 1, c, C, spB)) { slabPoint(k, r, c, C, spB); }
    slabPoint(k, r, Math.max(0, c - 1), C, spC);
    slabPoint(k, r, Math.min(NSC - 1, c + 1), C, spD);
    var ax = spB[0] - spA[0];
    var ay = spB[1] - spA[1];
    var az = spB[2] - spA[2] || DZ;
    var bx = spD[0] - spC[0];
    var by = spD[1] - spC[1];
    // Going round top, lip, underside: out of the rock is b x a.
    var nx = by * az;
    var ny = -bx * az;
    var nz = bx * ay - by * ax;
    var L = -(Math.sqrt(nx * nx + ny * ny + nz * nz) || 1) * SLAB_SIDE[k];
    nx /= L; ny /= L; nz /= L;
    if (c > 0) { along += Math.sqrt((spE[0] - spC[0]) * (spE[0] - spC[0]) + (spE[1] - spC[1]) * (spE[1] - spC[1])); }
    var lam = nx * d[0] + ny * d[1] + nz * d[2];
    var sun = lam <= 0 ? 0.4 : sunAt(spE[0] + nx * 2, spE[1] + ny * 2, spE[2] + nz * 2, d);
    var face = Math.abs(ny) < 0.62;
    var sky = ny > 0.4 ? 0.95 : ny < -0.3 ? (0.98 - 0.085 * Math.max(0, c - 12)) * (0.70 + 0.55 * vnoise(spE[2] / 14, c * 1.3)) * shut : 0.80;
    if (c > 6) { sky *= 0.35 + 0.65 * th; }
    var u = face ? spE[2] + slabRun[r * 3 + (c < 2 || c > 16 ? 2 : c > 10 && c < 15 ? 1 : 0)] : spE[2] * 0.9 + (spE[0] - C.x0) * 0.6;
    vertex(C.nv + c, spE[0] - C.x0, spE[1], spE[2] - C.z0, u - C.z0, nx, ny, nz, sun, sky, face ? thin : 0.5, 0.35);
  }
  C.nv += NSC;
  // The end of a slab is a cliff of its own, not an open sheet.
  var ends = !slabPoint(k, r - 1, 0, C, spA) ? -1 : !slabPoint(k, r + 1, 0, C, spA) ? 1 : 0;
  if (ends && C.nv + NSC + 1 <= MAXV) {
    var b0 = C.nv;
    var mx = 0;
    var my = 0;
    for (c = 0; c < NSC; c++) {
      slabPoint(k, r, c, C, spE);
      mx += spE[0] / NSC;
      my += spE[1] / NSC;
      sun = ends * d[2] <= 0 ? 0.4 : sunAt(spE[0], spE[1], spE[2] + ends * 4, d);
      vertex(C.nv++, spE[0] - C.x0, spE[1], spE[2] - C.z0, spE[0] - C.x0, 0, 0.1, ends, sun, 0.8, 1, 0.3);
    }
    if (rowSL[slabRowAt(C, r) * NSL + k] < -16) {
      // An arch: from its middle the fan would cross the opening.
      slabPoint(k, r, 14, C, spE);
      mx = spE[0] + 4;
      my = spE[1] + 6;
    }
    vertex(C.nv++, mx - C.x0, my, spE[2] - C.z0 + ends * 5, mx - C.x0, 0, 0.1, ends, sun, 0.85, 1, 0.3);
    for (c = 0; c < NSC; c++) { pushBoth(C, b0 + c, b0 + (c + 1) % NSC, C.nv - 1); }
  }
  var j;
  if (r > 0 && slabBase[r - 1] >= 0) {
    for (j = 0; j < NSC - 1; j++) {
      var i0 = slabBase[r - 1] + j;
      var i1 = slabBase[r] + j;
      pushNear(C, i0, i0 + 1, i1);
      pushNear(C, i0 + 1, i1 + 1, i1);
    }
  }
  // Far off every second row will do, but where it begins or ends on an odd one.
  var from = r & 1 ? (r > 0 && slabBase[r - 1] >= 0 && !slabPoint(k, r + 1, 0, C, spA) ? r - 1 : -1) : r > 1 && slabBase[r - 2] >= 0 && slabBase[r - 1] >= 0 ? r - 2 : r > 0 && slabBase[r - 1] >= 0 ? r - 1 : -1;
  if (from >= 0) {
    for (j = 0; j < NSC - 1; j++) {
      i0 = slabBase[from] + j;
      i1 = slabBase[r] + j;
      pushFar(C, i0, i0 + 1, i1);
      pushFar(C, i0 + 1, i1 + 1, i1);
    }
  }
  return true;
}

function pushBoth(C, a, b, c) {
  if (C.ni + 3 > MAXI || C.nf + 3 > MAXI) { return; }
  bI[C.ni++] = a; bI[C.ni++] = b; bI[C.ni++] = c;
  bFar[C.nf++] = a; bFar[C.nf++] = b; bFar[C.nf++] = c;
}
function pushFar(C, a, b, c) {
  if (C.nf + 3 > MAXI) { return; }
  bFar[C.nf++] = a; bFar[C.nf++] = b; bFar[C.nf++] = c;
}
function pushNear(C, a, b, c) {
  if (C.ni + 3 > MAXI) { return; }
  bI[C.ni++] = a; bI[C.ni++] = b; bI[C.ni++] = c;
}

/* ---- loose rock ---- */

/**
 * A standing rock: rings of `seg` points from y0 up to y1, its girth set by the beds it was cut from so
 * its ledges line up with the walls', its plan a lopsided polygon that turns a little as it rises.
 */
function spire(C, s, z, y0, y1, r0, r1, seg, seed, cap, big) {
  var i = clamp(Math.round(z / DZ) - PX0, 0, PXN - 1);
  var x = PX[i] - s;
  var tall = y1 - y0;
  var rings = clamp(Math.round(tall / (big ? 5 : 2.6)), 5, big ? 20 : 11);
  if (C.nv + (rings + 1) * (seg + 1) + 1 > MAXV) { return; }
  var base = C.nv;
  var d = C.sun;
  var low = d[1] < 0.02;
  var ex = 1 + 0.5 * hash2(seed, 1);
  var tw = hash2(seed, 2) * 6.28;
  var lx = (hash2(seed, 3) - 0.5) * tall * 0.12;
  var lz = (hash2(seed, 4) - 0.5) * tall * 0.12;
  var dip = dipAt(z);
  vShift = dip;
  for (var g = 0; g <= rings; g++) {
    // Big ones go up in courses, two rings to a course: a sheer face, then a step.
    var course = g >> 1;
    var f = big ? Math.min(1, ((g + 1) >> 1) / ((rings + 1) >> 1) + ((g & 1) ? 0 : 0.004) + 0.05 * (hash2(seed, 40 + ((g + 1) >> 1)) - 0.5) * (g > 0 && g < rings - 1 ? 1 : 0)) : g / rings;
    if (g === 0) { f = 0; }
    var y = y0 + tall * f;
    var r = lerp(r0, r1, Math.pow(f, 0.8));
    // Hard and soft beds: out, in, out; a hoodoo keeps a cap of the hard one.
    var hard = vnoise((y - dip) / (big ? 11 : 3.1), big ? 3.3 : seed * 0.37);
    r *= big ? (course === 0 ? 1.5 - 0.35 * (g & 1) : 0.80 + 0.38 * hash2(seed, 60 + course) - 0.03 * (g & 1)) : 0.74 + 0.52 * hard;
    if (cap && f > 0.80) { r = r1 * (f > 0.97 ? 1.0 : 1.75) * (0.85 + 0.3 * hash2(seed, 9)); }
    else if (cap && f > 0.62) { r = Math.min(r, r1 * 0.95); }
    if (f === 1) { r *= 0.86; }
    for (var a = 0; a <= seg; a++) {
      var t = a / seg * Math.PI * 2;
      var w = 0.66 + 0.68 * vnoise((a % seg) * 1.37 + seed * 3.1, big ? seed + course * 0.22 : y / 9 + seed);
      var yb = f > 0.86 ? y - tall * (big ? 0.13 : 0.07) * vnoise((a % seg) * 0.9 + seed * 7.7, 3.3) * (f > 0.95 ? 1 : 0.4) : y;
      var cx = Math.cos(t + tw) * r * w * ex;
      var cz = Math.sin(t + tw) * r * w / ex;
      var nx = Math.cos(t + tw) / ex;
      var nz = Math.sin(t + tw) * ex;
      var ny = f > 0.95 ? 0.8 : f > 0.3 && hard < 0.35 ? -0.15 : 0.22;
      var px = x + cx + lx * f;
      var pz = z + cz + lz * f;
      var lam = nx * d[0] + ny * d[1] + nz * d[2];
      var sun = lam <= -0.05 ? 0.2 : sunAt(px + nx * 3, y + 1, pz + nz * 3, d);
      vertex(C.nv++, px - C.x0, yb, pz - C.z0, a / seg * Math.max(1, Math.round(r0 * 6.28 / DET_W)) * DET_W + seed * 13 % 90, nx, ny, nz, sun,
        0.62 + 0.38 * f, 1, big ? 0.3 + 0.4 * hard : 0.6);
    }
  }
  vertex(C.nv, x + lx - C.x0, y1 - tall * 0.04, z + lz - C.z0, seed * 13 % 90, 0, 1, 0, sunAt(x + lx, y1 + 3, z + lz, d), 1, 0.5, 0.4);
  var push = big ? pushBoth : pushNear;
  for (g = 0; g < rings; g++) {
    for (a = 0; a < seg; a++) {
      var p0 = base + g * (seg + 1) + a;
      push(C, p0, p0 + seg + 1, p0 + 1);
      push(C, p0 + 1, p0 + seg + 1, p0 + seg + 2);
    }
  }
  for (a = 0; a < seg; a++) { push(C, base + rings * (seg + 1) + a, C.nv, base + rings * (seg + 1) + a + 1); }
  C.nv++;
}

/**
 * A needle: what is left when a fin of bedded rock has been eaten away from both sides. Round about it is a lopsided
 * polygon with a joint or two worn in; going up, the soft beds are eaten back and the hard ones stand out. No two in a
 * row are of one kind: 0 a neck with a cap of harder rock on it, 1 a stump broken off aslant, 2 a leaning spike, 3 (under
 * a roof) a pillar that widens to the rock it carries. It leans away from the line, never toward it, and is never
 * further than twice r0 from where it stands.
 */
var NDA = 11;
var NDR = 24;
var ndR = new Float32Array(NDA + 1);
var ndA = new Float32Array(NDA + 1);
var ndP = new Float32Array((NDR + 1) * (NDA + 1) * 3);
var ndY = new Float32Array(NDR + 1);
var ndG = new Float32Array(NDR + 1);
var ndH = new Float32Array(NDR + 1);
function needle(C, s, z, y0, y1, r0, seed, type) {
  var tall = y1 - y0;
  var sides = r0 > 5 ? NDA : 9;
  var n = clamp(Math.round(tall / 7.6) * 2, 6, NDR);
  var row1 = sides + 1;
  if (C.nv + (n + 1) * row1 + 1 > MAXV) { return; }
  var x = PX[clamp(Math.round(z / DZ) - PX0, 0, PXN - 1)] - s;
  var d = C.sun;
  var i;
  var g;
  var h = function (k) { return hash2(seed, k); };
  var ex = 0.95 + (type === 2 ? 0.55 : 0.35) * h(1);
  var joint = Math.floor(h(2) * sides);
  for (i = 0; i <= sides; i++) {
    var i2 = i % sides;
    ndA[i] = (i + 0.75 * (h(10 + i2) - 0.5) * (i2 ? 1 : 0)) / sides * 6.2832;
    ndR[i] = (0.78 + 0.40 * h(30 + i2)) * (i2 === joint ? 0.70 : i2 === (joint + 4) % sides ? 0.80 : 1);
  }
  var away = s > 0 ? -1 : 1;                       // -x is right: away from the line
  var lx = away * tall * (type === 3 ? 0.02 : 0.02 + 0.09 * h(3));
  var lz = (h(4) - 0.5) * tall * (type === 2 ? 0.26 : 0.14);
  var neck = 0.52 + 0.16 * h(5);
  var cap = neck + 0.13 + 0.05 * h(6);
  var slope = h(7) * 6.2832;
  var slant = type === 1 ? Math.min(tall * 0.24, r0 * 1.5) * (0.6 + 0.4 * h(8)) : r0 * 0.35;
  var dip = dipAt(z);
  // Other beds than its neighbour's: they were cut at another height.
  var own = clamp(dip + (h(9) - 0.5) * 34, -23, 23);
  for (g = 0; g <= n; g++) {
    var f = g / n;
    if (g > 1 && g < n) { f += 0.5 * (h(50 + g) - 0.5) / n; }
    if (g === 1) { f = Math.min(f, (3 + r0 * 0.55) / tall); }
    var y = y0 + tall * f;
    var hard = smoothstep(0.34, 0.62, vnoise((y - dip) / 6.6, seed * 0.37));
    var r = type === 0 ? lerp(1.0, 0.62, f) : type === 1 ? lerp(1.0, 0.78, f) : type === 2 ? lerp(1.0, 0.20, Math.pow(f, 1.15)) : 0.80 + 0.12 * (1 - f);
    r *= 0.80 + 0.34 * hard + 0.14 * (vnoise(y / 2.7, seed + 5.5) - 0.5);
    if (type === 0) {
      // Eaten to a neck, and over it a lid that the rain runs off.
      var e = (f - neck) / 0.13;
      r *= 1 - 0.46 * Math.exp(-e * e);
      if (f > cap) { r = (0.74 + 0.22 * h(20)) * (g === n ? 0.72 : 0.92 + 0.12 * hard); hard = 1; }
    } else if (type === 3) {
      e = (f - neck) / 0.30;
      r *= 1 - 0.24 * Math.exp(-e * e);
      r += 0.42 * smoothstep(0.80, 1, f);
    } else if (g === n) { r *= 0.62; }
    // Its foot stands in what has fallen off it.
    if (g === 0) { r = 1.62; } else if (g === 1) { r = Math.max(r, 1.06); }
    ndY[g] = y;
    ndG[g] = r * r0;
    ndH[g] = hard;
    var turn = 0.35 * (vnoise(y / 21, seed + 9.5) - 0.5);
    var bow = Math.pow(f, 1.4);
    for (i = 0; i <= sides; i++) {
      i2 = i % sides;
      var own2 = 0.86 + 0.28 * vnoise(i2 * 1.71 + seed, y / 10 + seed * 1.3);
      var k = ndG[g] * (g === 0 ? 0.85 + 0.3 * h(70 + i2) : ndR[i] * own2);
      var t = ndA[i] + turn;
      var p = (g * row1 + i) * 3;
      ndP[p] = x + Math.cos(t) * k + lx * bow;
      ndP[p + 1] = y - (type !== 3 && f > 0.70 ? slant * (f - 0.70) / 0.30 * (0.5 + 0.5 * Math.cos(ndA[i] - slope)) : 0) + (g > 0 && g < n ? (h(90 + i2 + g * 13) - 0.5) * 1.1 : 0);
      ndP[p + 2] = z + Math.sin(t) * k * ex + lz * bow;
    }
  }
  var base = C.nv;
  var laps = Math.max(1, Math.round(r0 * 5.2 / DET_W)) * DET_W;
  for (g = 0; g <= n; g++) {
    vShift = own;
    for (i = 0; i <= sides; i++) {
      p = (g * row1 + i) * 3;
      var a = (g * row1 + (i === 0 ? sides - 1 : i - 1)) * 3;
      var b = (g * row1 + (i === sides ? 1 : i + 1)) * 3;
      var lo = (Math.max(0, g - 1) * row1 + i) * 3;
      var up = (Math.min(n, g + 1) * row1 + i) * 3;
      var ax = ndP[b] - ndP[a], ay = ndP[b + 1] - ndP[a + 1], az = ndP[b + 2] - ndP[a + 2];
      var bx = ndP[up] - ndP[lo], by = ndP[up + 1] - ndP[lo + 1], bz = ndP[up + 2] - ndP[lo + 2];
      var nx = by * az - bz * ay, ny = bz * ax - bx * az, nz = bx * ay - by * ax;
      var l = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
      nx /= l; ny /= l; nz /= l;
      if (g === n) { ny = Math.max(ny, 0.75); }
      var lam = nx * d[0] + ny * d[1] + nz * d[2];
      var sun = lam <= -0.05 ? 0.2 : sunAt(ndP[p] + nx * 3, ndP[p + 1] + 1, ndP[p + 2] + nz * 3, d);
      var under = type === 0 && g < n && ndG[g + 1] > ndG[g] * 1.25 ? 0.62 : 1;
      vertex(C.nv++, ndP[p] - C.x0, ndP[p + 1], ndP[p + 2] - C.z0, i / sides * laps + seed * 13 % 90, nx, ny, nz, sun,
        (0.60 + 0.40 * g / n) * under, g === 0 ? 0.14 : ny > 0.62 ? 0.5 : 1, g === 0 ? 0.55 : 0.20 + 0.62 * (1 - ndH[g]));
    }
  }
  function strip(push, lo2, hi2) {
    for (var q = 0; q < sides; q++) {
      var a0 = base + lo2 * row1 + q;
      var a1 = base + hi2 * row1 + q;
      push(C, a0, a1, a0 + 1);
      push(C, a0 + 1, a1, a1 + 1);
    }
  }
  for (g = 0; g < n; g++) { strip(pushNear, g, g + 1); }
  for (g = 0; g < n; g += 2) { strip(pushFar, g, g + 2); }
  if (type !== 3) {
    p = n * row1 * 3;
    var cx = 0, cy = 0, cz = 0;
    for (i = 0; i < sides; i++) { cx += ndP[p + i * 3] / sides; cy += ndP[p + i * 3 + 1] / sides; cz += ndP[p + i * 3 + 2] / sides; }
    vertex(C.nv, cx - C.x0, cy + r0 * 0.10, cz - C.z0, seed * 13 % 90, 0, 1, 0, sunAt(cx, cy + 3, cz, d), 1, 0.5, 0.4);
    for (i = 0; i < sides; i++) { pushBoth(C, base + n * row1 + i, C.nv, base + n * row1 + i + 1); }
    C.nv++;
  }
}

/** A fallen block: a squashed, lopsided dozen-sided stone, half sunk. */
var STONE = [[0, 1, 0], [0.9, 0.35, 0.1], [0.3, 0.45, 0.85], [-0.75, 0.4, 0.5], [-0.7, 0.5, -0.6], [0.35, 0.35, -0.95],
  [0.8, -0.5, 0.5], [-0.3, -0.5, 0.95], [-1, -0.5, -0.1], [-0.1, -0.5, -1], [0.85, -0.5, -0.55]];
var STONE_T = [0, 2, 1, 0, 3, 2, 0, 4, 3, 0, 5, 4, 0, 1, 5, 1, 2, 6, 2, 7, 6, 2, 3, 7, 3, 8, 7, 3, 4, 8, 4, 9, 8, 4, 5, 9, 5, 10, 9, 5, 1, 10, 1, 6, 10];
function boulder(C, s, z, y, r, seed) {
  if (C.nv + STONE_T.length > MAXV) { return; }
  var x = PX[clamp(Math.round(z / DZ) - PX0, 0, PXN - 1)] - s;
  var t = hash2(seed, 1) * 6.28;
  var ct = Math.cos(t);
  var st = Math.sin(t);
  var sx = r * (0.8 + 0.6 * hash2(seed, 2));
  var sy = r * (0.55 + 0.5 * hash2(seed, 3));
  var sz = r * (0.8 + 0.5 * hash2(seed, 4));
  var sun = C.sun[1] < 0.02 ? 1 : sunAt(x, y + sy + 1, z, C.sun);
  vShift = 0;
  // Flat faces: a stone with smooth normals is a potato.
  for (var i = 0; i < STONE_T.length; i += 3) {
    for (var k = 0; k < 3; k++) {
      var P = STONE[STONE_T[i + k]];
      var j = 0.8 + 0.4 * hash2(seed, STONE_T[i + k] + 20);
      var a = P[0] * sx * j;
      var b = P[2] * sz * j;
      var o = k === 0 ? spA : k === 1 ? spB : spC;
      o[0] = x + a * ct - b * st;
      o[1] = y + P[1] * sy * j;
      o[2] = z + a * st + b * ct;
    }
    var ux = spB[0] - spA[0], uy = spB[1] - spA[1], uz = spB[2] - spA[2];
    var vx = spC[0] - spA[0], vy = spC[1] - spA[1], vz = spC[2] - spA[2];
    var nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
    for (k = 0; k < 3; k++) {
      o = k === 0 ? spA : k === 1 ? spB : spC;
      vertex(C.nv + k, o[0] - C.x0, o[1], o[2] - C.z0, o[0] * 0.7 + o[2] * 0.7 - C.z0 * 0.7, nx, ny, nz, sun, o[1] > y + sy * 0.2 ? 0.95 : 0.55, 1, 0.1);
    }
    pushNear(C, C.nv, C.nv + 1, C.nv + 2);
    C.nv += 3;
  }
}

/** The height of a wall's surface at s metres out: the ground something on it stands on. */
function wallTopAt(side, q, s) {
  var o = q * (NW + NR);
  for (var c = NW + NR - 2; c >= 0; c--) {
    if (rowS[side][o + c] <= s) {
      var w = rowS[side][o + c + 1] - rowS[side][o + c];
      return rowH[side][o + c] + (rowH[side][o + c + 1] - rowH[side][o + c]) * (w > 0.01 ? clamp((s - rowS[side][o + c]) / w, 0, 1) : 0);
    }
  }
  return rowH[side][o];
}

/** Loose rock, a few pieces a call. */
function looseSlice(C) {
  var step = C.r++;
  var r = seeded(C.i0 * 131 + step * 977 + 5);
  if (step >= 13 && step < 19) {
    // Needles close by the line, a wingspan or two off it: what makes the canyon go past. Under a roof they are its pillars.
    // They stand in families, a big one and what is left of its brothers, and then for a while there are none.
    var fam = seeded(C.i0 * 37 + 11);
    if (C.z0 < 300 || C.z0 > EXIT_Z - 200 || fam() < 0.30 || step - 13 >= 2 + 3 * fam()) { return true; }
    var big = step === 13;
    var nz = C.z0 + CHUNK * (0.15 + 0.55 * fam()) + (big ? 0 : (0.2 + 0.8 * r()) * (r() < 0.5 ? -1 : 1) * 62);
    var fs = fam() < 0.5 ? -1 : 1;
    if (forkAt(nz / STRETCH) || forkAt(nz / STRETCH + LEAD) || forkAt(nz / STRETCH - LEAD) || nearCast(nz)) { return true; }
    var nq = row(Math.round(nz / DZ));
    var ns = r() < 0.22 ? -fs : fs;
    var g0 = big ? 6.2 + 3.4 * r() : 2.8 + 3.6 * r();
    // This far off, nothing of it comes within eleven metres of the line.
    var at = ns * (11.4 + g0 * 1.75 + 6 * r() * r());
    var y0 = groundAt(at, nz);
    if (rowBK[nq] > 0.4 && y0 > floorY(nz) - 6) { return true; }
    roofAt(nz);
    var ceil = roofOn > 0.8 ? roofY(nz) : 0;
    var over = ceil && (ns > 0 ? roofR > 0.9 : roofL > 0.9) && roofSky < 0.2;
    var top = over ? ceil + 7 : Math.min(ceil ? ceil - 8 : 200, y0 + (big ? 58 + 42 * r() : 12 + 46 * r() * r()));
    var sort = over ? 3 : (Math.floor(fam() * 3) + step) % 3;
    if (sort === 1 && !big) { top = Math.min(top, y0 + 34); }
    needle(C, at, nz, y0 - 4, top, g0, Math.floor(r() * 9999), sort);
    // And the blocks that came off it.
    for (var fb = big ? 5 : 2; fb > 0; fb--) {
      var ba = r() * 6.2832;
      var bo = g0 * (1.25 + 0.9 * r());
      var bx2 = at + Math.cos(ba) * bo;
      var bz2 = nz + Math.sin(ba) * bo;
      var bb2 = 0.7 + 1.9 * r() * r();
      if (Math.abs(bx2) > 13 + bb2) { boulder(C, bx2, bz2, groundAt(bx2, bz2) - bb2 * 0.2, bb2, Math.floor(r() * 99999)); }
    }
    return true;
  }
  if (step === 0 || step === 1) {
    // A butte or a spire standing clear of the walls, left of the river or right of the line.
    if (r() < (step === 0 ? 0.36 : 0.30) && C.z0 > 60 && C.z0 < 15500) {
      var z = C.z0 + CHUNK * (0.2 + 0.6 * r());
      var side = step;
      var q = row(Math.round(z / DZ));
      var wall = rowG[side][q * NG + 5];
      var rr = 7 + 8 * r();
      var s = side ? Math.max(38 + rr, wall - rr * (0.4 + r())) : -Math.max(-rowRC[q] + rowRW[q] + rr + 4, wall - rr * (0.4 + r()));
      if (Math.abs(s) > 30 + rr && !(side && (forkAt(z / STRETCH) || z > 1200 * STRETCH))) {
        var y = groundAt(s, z);
        spire(C, s, z, y - 5, Math.min(BEDS[3 + Math.floor(3.5 * r())].b + dipAt(z), y + 120), rr, rr * (0.45 + 0.3 * r()), 11, Math.floor(r() * 9999), false, true);
      }
    }
    return true;
  }
  if (step < 5) {
    // Hoodoos, in a huddle of different heights on a terrace or a bench.
    if (r() < 0.34) {
      var zc = C.z0 + CHUNK * r();
      var sd = r() < 0.5 ? 0 : 1;
      var n = 4 + Math.floor(r() * 6);
      var up = r() < 0.55 ? 2 : 4;
      for (var h = 0; h < n; h++) {
        var hz = zc + (r() - 0.5) * 34;
        var hq = row(Math.round(hz / DZ));
        var base = (NW + NR) * hq;
        var col = up === 2 ? 12 : 21;       // a ledge column
        var hs = rowS[sd][base + col] + (r() - 0.35) * 9;
        var tall = (7 + 17 * r() * r()) * (up === 4 ? 1.4 : 1);
        var g = tall * (0.11 + 0.07 * r());
        // It stands on the shelf it was cut from: its foot goes down past the lowest ground under it.
        var hy = wallTopAt(sd, hq, hs);
        var hl = Math.min(hy, wallTopAt(sd, hq, hs - g * 1.9), wallTopAt(sd, row(Math.round(hz / DZ) - 1), hs - g), wallTopAt(sd, row(Math.round(hz / DZ) + 1), hs - g));
        if ((hy > rowRim[sd][hq] - 4 && up === 4) || hy - hl > 6) { continue; }
        spire(C, sd ? hs : -hs, hz, hl - 2, hy + tall, g * 1.5, g * 0.62, 7, Math.floor(r() * 9999), r() < 0.7, false);
      }
    }
    return true;
  }
  if (step < 9) {
    // Fallen blocks: at the foot of the walls, along the water, on the ledge. Fewer under a fork, which has its own on its back.
    var few = forkAt((C.z0 + CHUNK / 2) / STRETCH) ? 2 : 4;
    for (var b = 0; b < few; b++) {
      var bz = C.z0 + CHUNK * r();
      var bq = row(Math.round(bz / DZ));
      var t = r();
      var bs = t < 0.35 ? lerp(rowFS[bq * NF], rowFS[bq * NF + 3], r() * r()) : t < 0.55 ? rowFS[bq * NF + 9] - 4 + 9 * r() : t < 0.72 ? lerp(rowFS[bq * NF + 10], rowFS[bq * NF + 16], r()) : lerp(rowFS[bq * NF + 17], rowFS[bq * NF + 20], 1 - r() * r());
      var br = 1.2 + 4.6 * r() * r() * r();
      if (Math.abs(bs) < 14 + br && rowBK[bq] > 0.3) { br = Math.min(br, 0.9); }
      boulder(C, bs, bz, groundAt(bs, bz) - br * 0.15, br, Math.floor(r() * 99999));
    }
    return true;
  }
  if (step < 13) {
    // And on a fork's back, where the high road goes.
    for (b = 0; b < 4; b++) {
      bz = C.z0 + CHUNK * r();
      var fk = forkAt(bz / STRETCH);
      bq = row(Math.round(bz / DZ));
      var top = fk && fk.slot ? 1 : 0;
      if (!fk || !rowSN[bq * NSL + top]) { continue; }
      bs = lerp(rowSL[bq * NSL + top] + 3, Math.min(54, slabRoot(bq, top, bz) - 4), r());
      br = Math.abs(bs) < 15 ? 0.4 + 0.5 * r() : 0.8 + 3.0 * r() * r();
      boulder(C, bs, bz, slabTopAt(bq, top, bs) - br * 0.2, br, Math.floor(r() * 99999));
    }
    return true;
  }
  return false;
}

/* ---- the river ---- */

var RIV_V = 20;
var rvBuf = new ArrayBuffer((CH_ROWS / 2 + 1) * 6 * RIV_V);
var rvF = new Float32Array(rvBuf);
var rvB = new Uint8Array(rvBuf);
var RIV_C = [-1.22, -0.8, -0.3, 0.3, 0.8, 1.22];

function riverMesh(C) {
  var nv = 0;
  var idx = [];
  C.wet = false;
  for (var r = 0; r <= CH_ROWS; r += 2) {
    var i = C.i0 + r;
    var q = row(i);
    var px = PX[clamp(i - PX0, 0, PXN - 1)];
    var az = pathSlope(i * DZ, 60);
    var ax = 1 / Math.sqrt(1 + az * az);
    az *= ax;
    for (var c = 0; c < 6; c++) {
      var s = rowRC[q] + rowRW[q] * RIV_C[c];
      rvF[nv * 5] = px - s - C.x0;
      rvF[nv * 5 + 1] = Math.max(0, -groundAt2(q, s));
      rvF[nv * 5 + 2] = r * DZ;
      rvF[nv * 5 + 3] = s - rowRC[q];
      var sun = C.sun[1] < 0.02 ? 1 : sunAt(px - s, 1, i * DZ, C.sun);
      rvB[nv * RIV_V + 16] = sun * 255;
      // How steep a look has to be to clear the walls; past the exit there are none.
      rvB[nv * RIV_V + 17] = lerp(0.95, 0.05, smoothstep(EXIT_Z - 120, EXIT_Z + 260, i * DZ)) * 255;
      rvB[nv * RIV_V + 18] = (ax + 1) * 127.5;
      rvB[nv * RIV_V + 19] = (az + 1) * 127.5;
      // Past the way out the lake takes over; two waters in one place would flicker.
      if (r < CH_ROWS && c < 5 && i * DZ < EXIT_Z + 146) { idx.push(nv, nv + 6, nv + 1, nv + 1, nv + 6, nv + 7); }
      nv++;
    }
  }
  C.riv = { vbo: buffer(gl.ARRAY_BUFFER, new Uint8Array(rvBuf, 0, nv * RIV_V)), ibo: buffer(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(idx)), count: idx.length };
}

function buffer(kind, data) {
  var b = gl.createBuffer();
  gl.bindBuffer(kind, b);
  gl.bufferData(kind, data, gl.STATIC_DRAW);
  return b;
}

function finishChunk(C) {
  freeChunk(C);
  C.vbo = buffer(gl.ARRAY_BUFFER, new Uint8Array(bBuf, 0, C.nv * LAND_V));
  // Near indices, then far ones.
  C.ibo = gl.createBuffer();
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, C.ibo);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, (C.ni + C.nf) * 2, gl.STATIC_DRAW);
  gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, 0, bI.subarray(0, C.ni));
  gl.bufferSubData(gl.ELEMENT_ARRAY_BUFFER, C.ni * 2, bFar.subarray(0, C.nf));
  C.live = C.riv;
  lifeDone(C);
  C.shown = true;
}

function freeChunk(C) {
  if (C.vbo) { gl.deleteBuffer(C.vbo); gl.deleteBuffer(C.ibo); C.vbo = null; }
  if (C.live) { gl.deleteBuffer(C.live.vbo); gl.deleteBuffer(C.live.ibo); C.live = null; }
  freeLife(C);
}

/* ---------------- which chunks there are ---------------- */

var AHEAD = 8;                              // chunks in front of the one the camera is in
var chunks = [];                            // in order of z

function chunkKey(k) {
  // What would make a chunk look different: the forks over it, the corridor, the light it was lit for.
  var z0 = k * CHUNK;
  var key = rule.key;
  for (var i = 0; i < rule.forks.length; i++) {
    var f = rule.forks[i];
    if (f.start * STRETCH < z0 + CHUNK + 30 && (f.start + FORK_LEN) * STRETCH > z0 - 30) { key += '|' + f.start + ',' + (f.slot ? 1 : 0); }
  }
  return key;
}

/** Keeps the right chunks alive around camera z and builds what is missing, nearest first. */
function landStep(z, budget) {
  var first = Math.floor(z / CHUNK) - (game.s === 3 || game.s === 0 ? 1 : 0);
  var last = Math.min(first + AHEAD, Math.floor((EXIT_Z + 900) / CHUNK));
  for (var i = chunks.length - 1; i >= 0; i--) {
    if (chunks[i].k < first - 1 || chunks[i].k > last + 1) {
      freeChunk(chunks[i]);
      chunks.splice(i, 1);
    }
  }
  var until = performance.now() + budget;
  for (var k = first; k <= last; k++) {
    var C = null;
    for (i = 0; i < chunks.length; i++) { if (chunks[i].k === k) { C = chunks[i]; } }
    var key = chunkKey(k);
    if (!C) {
      C = { k: k, z0: k * CHUNK, i0: k * CH_ROWS, x0: Math.round(pathX(k * CHUNK + CHUNK / 2)), state: 0, key: key, vbo: null, live: null, shown: false };
      C.u0 = Math.floor(ARC[0][clamp(C.i0 - PX0, 0, PXN - 1)] / 1728) * 1728;
      chunks.push(C);
      chunks.sort(function (a, b) { return a.k - b.k; });
    } else if (C.key !== key) {
      C.key = key;
      C.state = 0;
      dropRows(C);
    }
    if (C.state !== 9) {
      if (building && building !== C && building.state !== 9 && chunks.indexOf(building) >= 0) { building.state = 0; }   // the scratch is one chunk's at a time
      building = C;
      buildSlice(C, until);
      return false;
    }
  }
  return true;
}
var building = null;

/** Rows are kept by number: when the rules change over a chunk its rows must be made again. */
function dropRows(C) {
  for (var r = -2; r <= CH_ROWS + 2; r++) {
    var i = C.i0 + r;
    var q = ((i % RING) + RING) % RING;
    if (rowKey[q] === i) { rowKey[q] = -99999; }
  }
}

function landDrop() {
  for (var i = 0; i < chunks.length; i++) { freeChunk(chunks[i]); }
  chunks = [];
  building = null;
  clearRows();
}

var thrift = 1;                   // 0.36..1, what the last picture cost has to say in how far detail reaches (canyon.js)
var NEAR_LOD = 270;               // metres within which a chunk is drawn row by row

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
  gl.uniform3fv(u.uSoil, light.soil);
  gl.uniform3fv(u.uSand, light.sand);
  gl.uniform1i(u.uStr, 0);
  gl.uniform1i(u.uDet, 1);
  gl.uniform1i(u.uSea, 2);
  gl.uniform3fv(u.uCau, light.caustic);
  gl.uniform3fv(u.uPool, light.pool);
  gl.uniform4f(u.uWav, (now * 0.031) % 1, (now * 0.017) % 1, (now * -0.023) % 1, (now * 0.027) % 1);
  gl.activeTexture(gl.TEXTURE2);
  gl.bindTexture(gl.TEXTURE_2D, skyTex.sea);
  gl.activeTexture(gl.TEXTURE1);
  gl.bindTexture(gl.TEXTURE_2D, landTex.det);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, landTex.str);
  for (var i = 0; i < chunks.length; i++) {
    var C = chunks[i];
    C.seen = false;
    if (!C.vbo) { continue; }
    var x = C.x0 - cam.x;
    var z = C.z0 - cam.z;
    if (!R3.sphereVisible(cam.planes, x, 90 - cam.y, z + CHUNK / 2, 330)) { continue; }
    // The ball round it is far bigger than it is: one that lies wholly behind the camera goes here.
    if (cam.fwd[0] * x + cam.fwd[2] * (z + CHUNK / 2) + Math.abs(cam.fwd[0]) * 280 + Math.abs(cam.fwd[2]) * CHUNK / 2 < 0) { continue; }
    C.seen = true;
    gl.uniform3f(u.uOff, x, -cam.y, z);
    gl.uniform4f(u.uAt, ((C.x0 % 5400) + 5400) % 5400, C.z0 % 5400, 0, 0);
    gl.bindBuffer(gl.ARRAY_BUFFER, C.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, C.ibo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, LAND_V, 0);
    gl.vertexAttribPointer(1, 1, gl.FLOAT, false, LAND_V, 12);
    gl.vertexAttribPointer(2, 4, gl.BYTE, true, LAND_V, 16);
    gl.vertexAttribPointer(3, 4, gl.UNSIGNED_BYTE, true, LAND_V, 20);
    var far = z > NEAR_LOD * lodBias * thrift;
    gl.drawElements(gl.TRIANGLES, far ? C.nf : C.ni, gl.UNSIGNED_SHORT, far ? C.ni * 2 : 0);
    frameStats.draws++;
    frameStats.tris += (far ? C.nf : C.ni) / 3;
  }
}
