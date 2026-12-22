'use strict';

/**
 * The land of Coast Flight: how the ground, the cliffs, the trees and the houses look.
 *
 * world.js owns WHERE things are (heights, shoreline, seeds) and nothing here changes that; this file
 * owns what is drawn. Two programs, two draw calls a kilometre:
 *
 *   land   one skin of shared vertices. Its columns follow the coast - waterline, beach, cliff foot,
 *          ledges, cliff edge, road - so the lines of the mesh are the lines of the land. Vertices say
 *          what the ground is (sand, rock, scrub, bare) and the fragment shader finds the edges between
 *          them from two tiling textures, so nothing ends on a triangle's side. Cliffs, stacks and
 *          boulders take the rock textures side-on by height, so the beds run on along the coast.
 *   props  everything standing on it: trees as camera-facing cards, houses, roads, bridges, from one
 *          atlas. Trees are filed by how far away they may be seen and dissolve at that distance, so a
 *          kilometre draws a prefix of its trees and none of them pop.
 *
 * The visible surface may be lower than heightAt (gullies, a steeper cliff face), never much higher.
 */

var LAND_TILE = 1000 / 12;          // metres a detail tile: a whole number of them to the kilometre
var LAND_MACRO = 667;
var landTex = { det: null, mac: null, props: null, white: null };
var landReady = { det: false, mac: false, props: false };
var landImg = {};

/* ---------------- shaders ---------------- */

var LAND_HP = '#ifdef GL_FRAGMENT_PRECISION_HIGH\n#define HP highp\n#else\n#define HP mediump\n#endif\n';

function landShaders(FOG) {
  var vs = LAND_HP + 'attribute vec3 aPos;\nattribute vec4 aNor;\nattribute vec4 aCol;\nattribute vec4 aMat;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec3 uSunCol;\nuniform vec3 uSky;\nuniform vec3 uGnd;\n'
    + 'uniform vec4 uTile;\n'           // detail offset x,z | macro offset
    + 'uniform vec4 uRk0;\nuniform vec4 uRk1;\nuniform vec3 uSd0;\nuniform vec3 uSd1;\n'  // rock (a: massive) and sand at the ends of the kilometre
    + 'uniform vec4 uShade;\nuniform float uLen;\n' + FOG
    + 'varying vec4 vUV;\nvarying vec4 vRV;\nvarying vec4 vLit;\nvarying vec4 vCol;\nvarying vec4 vMat;\nvarying vec4 vRock;\nvarying HP vec4 vSand;\nvarying vec4 vFog;\n'
    + 'void main() {\n'
    + '  vec3 p = aPos + uOff;\n  gl_Position = uVP * vec4(p, 1.0);\n'
    + '  vec3 n = normalize(aNor.xyz);\n  float t = clamp(aPos.z * uLen, 0.0, 1.0);\n'
    + '  vUV = vec4(aPos.xz * ' + (1 / LAND_TILE).toFixed(8) + ' + uTile.xy, dot(aPos.xz, vec2(0.00138, 0.00058)) + uTile.z, dot(aPos.xz, vec2(-0.00058, 0.00138)) + uTile.w);\n'
    // A face is read from the side: along (aNor.w: how far the way along the face has got ahead of z, so
    // the walls of a ravine are not stretched; the big domes take a slanting plane) and up, the beds dipping.
    + '  float w = aPos.z * 0.0062832;\n  float hb = aPos.y + 5.0 * sin(w) + 2.5 * sin(w * 3.0 + 1.0);\n'
    + '  vRV = vec4(aPos.z * 0.011 + (aNor.w > -0.99 ? aNor.w * 2.794 : aPos.x * -0.0098), hb * 0.0165, p.xz * uShade.z + uShade.xy);\n'
    + '  float lam = max((dot(n, uSun) + 0.20) / 1.20, 0.0);\n'
    + '  vLit = vec4(mix(uGnd, uSky, n.y * 0.5 + 0.5), lam);\n'
    + '  vCol = aCol;\n  vMat = aMat;\n  vRock = mix(uRk0, uRk1, t);\n  vSand = vec4(mix(uSd0, uSd1, t), aPos.y);\n'
    + '  vRock.rgb *= 1.0 + 0.17 * sin(hb * 0.21) + 0.12 * sin(hb * 0.57 + 1.7);\n'
    + '  vec3 v = p / max(length(p), 0.01);\n  vFog = vec4(fogCol(v), fogAmt(p));\n}\n';
  var fs = LAND_HP + 'precision mediump float;\n'
    + 'uniform sampler2D uDet;\nuniform sampler2D uMac;\nuniform sampler2D uCld;\nuniform vec3 uSunF;\nuniform float uShadeK;\n'
    + 'varying HP vec4 vUV;\nvarying HP vec4 vRV;\nvarying vec4 vLit;\nvarying vec4 vCol;\nvarying vec4 vMat;\nvarying vec4 vRock;\nvarying HP vec4 vSand;\nvarying vec4 vFog;\n'
    + 'void main() {\n'
    + '  vec4 m = texture2D(uMac, vUV.zw, -0.4);\n'
    + '  float edge = vMat.y + (0.5 - m.r) * 0.55;\n  bool side = edge > 0.5;\n'
    + '  vec4 d = texture2D(uDet, side ? vRV.xy : vUV.xy, -0.6);\n'
    + '  float h = vSand.a;\n  vec3 c;\n  float rk = side ? 1.0 : 0.0;\n'
    + '  if (side) {\n'
    // Rock: the beds' own light and shade, water stains down the face, and birds' white on the tops of the stacks.
    + '    float rl = mix(d.a, d.b, vRock.a);\n'
    + '    c = vRock.rgb * (0.26 + 1.44 * rl) * (0.74 + 0.52 * m.b);\n'
    + '    c = mix(vCol.rgb * (0.4 + 0.9 * rl), c, clamp((edge - 0.5) * 9.0 + (rl - 0.4) * 2.0, 0.0, 1.0));\n'
    + '    c = mix(c, vec3(0.84, 0.83, 0.78) * (0.55 + 0.75 * rl), smoothstep(0.42, 0.72, vMat.x + (rl - 0.5) * 0.9));\n'
    + '  } else {\n'
    // Vegetation: grass, and scrub where the drainage map and the vertices agree; then earth, then sand.
    + '    float sc = smoothstep(0.36, 0.64, vMat.z + (m.r - 0.5) * 0.95 + (d.g - 0.44) * 0.35);\n'
    + '    vec3 g = vCol.rgb * mix(vec3(0.92, 1.0, 0.94), vec3(1.09, 1.0, 0.88), m.b) * (0.62 + 0.76 * d.r);\n'
    + '    vec3 s = (vCol.rgb * vec3(0.54, 0.60, 0.52) + vec3(0.004, 0.008, 0.012)) * (0.30 + 1.55 * d.g);\n'
    + '    c = mix(g, s, sc);\n'
    + '    float b = smoothstep(0.42, 0.72, vMat.w + m.g * 0.62 + (d.r - 0.5) * 0.25 - sc * 0.22);\n'
    + '    c = mix(c, mix(vSand.rgb, vRock.rgb, 0.55) * (0.70 + 0.52 * d.r), b);\n'
    + '    c = mix(c, vSand.rgb * (0.86 + 0.26 * d.r), smoothstep(0.30, 0.70, vMat.x + (m.r - 0.5) * -0.7 + (d.r - 0.5) * 0.30));\n'
    + '  }\n'
    // Spray keeps the foot of everything dark, to an uneven line; sand is darkest where the wave has just been.
    + '  float w = clamp(1.0 - (h - 1.2 - rk * (1.0 + 7.0 * m.b)) * 0.42, 0.0, 1.0);\n'
    + '  float wet = w * (1.0 - rk) * smoothstep(0.4, 0.8, vMat.x);\n'
    + '  c *= 1.0 - w * mix(0.30, 0.52, rk) - (1.0 - rk) * vMat.x * 0.20 * smoothstep(0.35, 0.0, abs(h - 1.75 - 0.9 * m.b)) * d.g;\n'
    + '  c = mix(c, vCol.rgb, smoothstep(-0.2, -0.9, h));\n'
    + '  float sh = mix(1.0, texture2D(uCld, vRV.zw).r, uShadeK);\n'
    + '  vec3 l = vLit.rgb * vCol.a + uSunF * (vLit.a * sh * (0.45 + 0.55 * vCol.a));\n'
    + '  gl_FragColor = vec4(mix(c * l + vFog.rgb * (0.20 * wet), vFog.rgb, vFog.a), 1.0);\n}\n';

  // aNor.w: 0 a solid thing with a normal; 1 a card (x: half width / 64 m, y: seen to / 8.9 km);
  // 0.5 a shadow lying on the ground (y as above); 0.16 falling water, a solid whose picture slides down it.
  var pvs = 'attribute vec3 aPos;\nattribute vec4 aNor;\nattribute vec4 aCol;\nattribute vec2 aUV;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec3 uSunCol;\nuniform vec3 uSky;\nuniform vec3 uGnd;\nuniform float uGlow;\nuniform float uFall;\n' + FOG
    + 'varying vec3 vLit;\nvarying vec4 vFog;\nvarying vec3 vUV;\n'
    + 'void main() {\n'
    + '  vec3 p = aPos + uOff;\n  float d = length(p);\n  float cut = 0.45;\n  vec3 l;\n'
    + '  if (aNor.w > 0.25) {\n'
    + '    vec2 f = p.xz / max(length(p.xz), 0.01);\n'
    + '    float D = aNor.y * 8890.0;\n'
    + '    cut = mix(0.50, 0.26, clamp(d * 0.0008, 0.0, 1.0)) + 0.75 * clamp((d - 0.86 * D) / (0.14 * D + 1.0), 0.0, 1.0);\n'
    + '    if (aNor.w > 0.75) {\n'
    // Seen from above a card leans away, so a crown keeps its height instead of closing to a slit.
    + '      float dn = clamp(-p.y / max(d, 1.0), 0.0, 0.8);\n      float H = aNor.z * 127.0;\n'
    + '      p.y -= H * dn * dn * 0.45;\n'
    + '      p.xz += vec2(-f.y, f.x) * (aNor.x * 64.0) + f * (H * dn * 0.75);\n'
    + '      l = aCol.rgb * (uSunCol * (0.66 - 0.28 * dot(f, uSun.xz)) * (1.0 - 0.38 * uGlow) + mix(uGnd, uSky, 0.8));\n'
    + '    } else {\n      l = aCol.rgb * (mix(uGnd, uSky, 0.9) + uSunCol * max(uSun.y, 0.0) * 0.12);\n    }\n'
    + '  } else {\n'
    + '    vec3 n = normalize(aNor.xyz);\n'
    + '    l = aCol.rgb * (uSunCol * max(dot(n, uSun), 0.0) + mix(uGnd, uSky, n.y * 0.5 + 0.5));\n'
    + '    float e = (1.0 - aCol.a) * (0.3 + 0.7 * uGlow);\n'
    + '    l = mix(l, aCol.rgb * (1.0 + 0.5 * uGlow), e);\n'
    + '  }\n'
    + '  gl_Position = uVP * vec4(p, 1.0);\n  vLit = l;\n  vUV = vec3(aUV.x, aUV.y + step(0.08, aNor.w) * step(aNor.w, 0.25) * uFall, cut);\n'
    + '  vFog = vec4(fogCol(p / max(d, 0.01)), fogAmt(p));\n}\n';
  var pfs = LAND_HP + 'precision mediump float;\nuniform sampler2D uTex;\n'
    + 'varying vec3 vLit;\nvarying vec4 vFog;\nvarying HP vec3 vUV;\n'
    + 'void main() {\n  vec4 t = texture2D(uTex, vUV.xy, -0.5);\n  if (t.a < vUV.z) discard;\n'
    + '  gl_FragColor = vec4(mix(t.rgb * vLit, vFog.rgb, vFog.a), 1.0);\n}\n';
  return [vs, fs, pvs, pfs];
}

/** Called by R3.init, and again after a lost context: programs, then the textures as they decode. */
function landInit(gl) {
  var S = landShaders(R3.FOG_GLSL);
  R3.progs.land = R3.program(S[0], S[1], ['aPos', 'aNor', 'aCol', 'aMat'], ['uVP', 'uOff', 'uSunCol', 'uSunF', 'uSky', 'uGnd',
    'uTile', 'uRk0', 'uRk1', 'uSd0', 'uSd1', 'uLen', 'uShade', 'uShadeK', 'uDet', 'uMac', 'uCld'].concat(R3.FOG_U));
  R3.progs.props = R3.program(S[2], S[3], ['aPos', 'aNor', 'aCol', 'aUV'], ['uVP', 'uOff', 'uSunCol', 'uSky', 'uGnd', 'uGlow', 'uFall', 'uTex'].concat(R3.FOG_U));
  landTex.white = landFlat(gl, [255, 255, 255, 255]);
  landTex.det = landFlat(gl, [128, 112, 120, 120]);
  landTex.mac = landFlat(gl, [128, 0, 128, 128]);
  landTex.props = landFlat(gl, [255, 255, 255, 255]);
  landReady.det = landReady.mac = landReady.props = false;
  landGroups = {};      // their buffers went with the old context
  landLoad(gl, 'det', TEX_LAND_DETAIL, landPacked);
  landLoad(gl, 'mac', TEX_LAND_MACRO, landPacked);
  landLoad(gl, 'props', TEX_PROPS, landAtlas);
}

function landFlat(gl, c) {
  var t = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(c));
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  return t;
}

/* Each picture is decoded once and kept: a restored context uploads it again without decoding. */
function landLoad(gl, key, src, up) {
  function go() {
    if (R3.gl !== gl && R3.gl) {
      return;
    }
    var old = landTex[key];
    landTex[key] = up(gl, landImg[key]);
    landReady[key] = true;
    gl.deleteTexture(old);
  }
  if (landImg[key]) {
    go();
    return;
  }
  var im = new Image();
  im.onload = function () {
    landImg[key] = im;
    go();
  };
  im.src = src;
}

function landParams(gl, wrap, min) {
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, min);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, wrap);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, wrap);
}

function landUnpack(gl) {
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
  gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
  gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
}

/** Four grey quadrants into the four channels of one texture, by the GPU: no pixel loop in script. */
function landPacked(gl, im) {
  landUnpack(gl);
  var n = im.width >> 1;
  var src = gl.createTexture();
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, src);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.LUMINANCE, gl.LUMINANCE, gl.UNSIGNED_BYTE, im);
  landParams(gl, gl.CLAMP_TO_EDGE, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  var t = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, n, n, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
  landParams(gl, gl.CLAMP_TO_EDGE, gl.LINEAR);
  var fb = gl.createFramebuffer();
  gl.bindFramebuffer(gl.FRAMEBUFFER, fb);
  gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t, 0);
  var pr = R3.program('attribute vec2 aXZ;\nvarying vec2 vUV;\nvoid main() { vUV = aXZ * 0.25 + 0.25; gl_Position = vec4(aXZ, 0.0, 1.0); }\n',
    LAND_HP + 'precision mediump float;\nuniform sampler2D uTex;\nvarying HP vec2 vUV;\nvoid main() { gl_FragColor = vec4(texture2D(uTex, vUV).r, '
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
  landParams(gl, gl.REPEAT, gl.LINEAR_MIPMAP_NEAREST);
  return t;
}

/** The atlas, at 16 bits a pixel: leaves and plaster are noisy enough to hide it, and it is half the memory. */
function landAtlas(gl, im) {
  landUnpack(gl);
  var t = gl.createTexture();
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_SHORT_4_4_4_4, im);
  gl.generateMipmap(gl.TEXTURE_2D);
  landParams(gl, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_NEAREST);
  return t;
}

/* ---------------- builders: 24 bytes a vertex ---------------- */

/** Same calls as R3.MeshBuilder (vert, tri, face, room), so world.js's boxes and beams build into it too. */
function LandMesh(maxV, maxI) {
  this.buf = new ArrayBuffer(maxV * 24);
  this.f = new Float32Array(this.buf);
  this.b = new Int8Array(this.buf);
  this.u = new Uint8Array(this.buf);
  this.w = new Uint16Array(this.buf);
  this.idx = new Uint16Array(maxI);
  this.maxVerts = maxV;
  this.maxIdx = maxI;
  this.nv = 0;
  this.ni = 0;
  this.wu = 0;
  this.wv = 0;
  this.along = 0;
  this.flag = 0;
  this.skin = null;
}
LandMesh.prototype.reset = R3.MeshBuilder.prototype.reset;
LandMesh.prototype.room = R3.MeshBuilder.prototype.room;
LandMesh.prototype.tri = R3.MeshBuilder.prototype.tri;
LandMesh.prototype.face = R3.MeshBuilder.prototype.face;

/** A plain vertex: the props' white texel. */
LandMesh.prototype.vert = function (x, y, z, nx, ny, nz, c, a) {
  var i = this.nv++;
  var o = i * 6;
  var bo = i * 24 + 12;
  this.f[o] = x;
  this.f[o + 1] = y;
  this.f[o + 2] = z;
  var l = 127 / (Math.sqrt(nx * nx + ny * ny + nz * nz) || 1);
  this.b[bo] = Math.round(nx * l);
  this.b[bo + 1] = Math.round(ny * l);
  this.b[bo + 2] = Math.round(nz * l);
  this.b[bo + 3] = this.flag;
  this.u[bo + 4] = c[0];
  this.u[bo + 5] = c[1];
  this.u[bo + 6] = c[2];
  this.u[bo + 7] = a === undefined ? 255 : a;
  this.w[(bo + 8) >> 1] = this.wu;
  this.w[(bo + 10) >> 1] = this.wv;
  return i;
};

/** A ground vertex: colour and shade 0..1, and what it is made of. */
LandMesh.prototype.ground = function (x, y, z, nx, ny, nz, r, g, b, ao, sand, rock, scrub, bare) {
  var i = this.nv++;
  var o = i * 6;
  var k = i * 24 + 12;
  var u = this.u;
  this.f[o] = x;
  this.f[o + 1] = y;
  this.f[o + 2] = z;
  var l = 127 / (Math.sqrt(nx * nx + ny * ny + nz * nz) || 1);
  this.b[k] = nx * l;
  this.b[k + 1] = ny * l;
  this.b[k + 2] = nz * l;
  this.b[k + 3] = this.along;
  u[k + 4] = r <= 0 ? 0 : r >= 1 ? 255 : r * 255;
  u[k + 5] = g <= 0 ? 0 : g >= 1 ? 255 : g * 255;
  u[k + 6] = b <= 0 ? 0 : b >= 1 ? 255 : b * 255;
  u[k + 7] = ao <= 0 ? 0 : ao >= 1 ? 255 : ao * 255;
  u[k + 8] = sand <= 0 ? 0 : sand >= 1 ? 255 : sand * 255;
  u[k + 9] = rock <= 0 ? 0 : rock >= 1 ? 255 : rock * 255;
  u[k + 10] = scrub <= 0 ? 0 : scrub >= 1 ? 255 : scrub * 255;
  u[k + 11] = bare <= 0 ? 0 : bare >= 1 ? 255 : bare * 255;
  return i;
};

var LM = null;      // the ground of the kilometre being built
var PM = null;      // the props of the kilometre being built

function landUpload(gl, mb) {
  var vbo = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(mb.buf, 0, mb.nv * 24), gl.STATIC_DRAW);
  return { vbo: vbo, ibo: null, count: 0, bytes: mb.nv * 24 };
}

function landBind(gl, props) {
  gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 24, 0);
  gl.vertexAttribPointer(1, 4, gl.BYTE, true, 24, 12);
  gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 24, 16);
  if (props) {
    gl.vertexAttribPointer(3, 2, gl.UNSIGNED_SHORT, true, 24, 20);
  } else {
    gl.vertexAttribPointer(3, 4, gl.UNSIGNED_BYTE, true, 24, 20);
  }
}

/* ---------------- the rock of each region ---------------- */

// red, green, blue, massive (0 bedded .. 1 jointed blocks), and how much the cliffs are cut by gullies.
var LAND_ROCK = [
  [0.56, 0.46, 0.38, 0.35, 0.9], [0.62, 0.57, 0.50, 0.15, 1.0], [0.68, 0.59, 0.46, 0.1, 1.0],
  [0.40, 0.385, 0.38, 0.9, 0.8], [0.62, 0.55, 0.45, 0.2, 0.9], [0.54, 0.53, 0.51, 1.0, 0.8],
  [0.47, 0.44, 0.41, 0.75, 1.0], [0.57, 0.48, 0.39, 0.4, 1.0], [0.68, 0.58, 0.44, 0.0, 1.0],
  [0.65, 0.57, 0.47, 0.2, 0.8], [0.56, 0.49, 0.42, 0.5, 0.9], [0.66, 0.58, 0.47, 0.1, 1.0],
  [0.66, 0.58, 0.47, 0.1, 1.0], [0.69, 0.57, 0.45, 0.15, 0.9], [0.71, 0.61, 0.47, 0.0, 1.0],
  [0.57, 0.48, 0.40, 0.4, 1.0]
];

function landRockAt(z, out) {
  var i = regionAt(z);
  var R = REGIONS[i];
  var zr = wrapZ(z);
  var n = LAND_ROCK.length;
  var j = i;
  var t = 0;
  if (zr - R.start < REGION_BLEND) {
    j = (i + n - 1) % n;
    t = 0.5 - 0.5 * smooth01((zr - R.start) / REGION_BLEND);
  } else if (R.end - zr < REGION_BLEND) {
    j = (i + 1) % n;
    t = 0.5 - 0.5 * smooth01((R.end - zr) / REGION_BLEND);
  }
  for (var k = 0; k < 5; k++) {
    out[k] = lerp(LAND_ROCK[i][k], LAND_ROCK[j][k], t);
  }
  return out;
}

/* ---------------- the skin of the ground ----------------

   Columns that follow the coast. For every row: the sea bed, the waterline, the beach by shares of its
   width, the cliff by shares of its run, the plateau, the road and its verges, the country behind. */

var LSEA = [-9000, -6000, -4000, -2700, -1800, -1200, -800, -540, -370, -250, -165, -105, -62, -30, -12, -4, 0];
var LBEACH = [0.1, 0.28, 0.5, 0.75, 1.0];
var LTC = [0.10, 0.20, 0.29, 0.35, 0.42, 0.49, 0.56, 0.63, 0.71, 0.84, 1.0];     // where across the run
var LPF = [0.03, 0.08, 0.15, 0.34, 0.40, 0.60, 0.655, 0.85, 0.91, 0.975, 1.0];   // how high: talus, then ledges
var LPLAT = [0.12, 0.3, 0.55, 0.8];
var LROAD = [-24, -7, 7, 24, 60];
var LIN = 20;
var LC_SHORE = LSEA.length - 1;
var LC_BEACH = LC_SHORE + 1;
var LC_CLIFF = LC_BEACH + LBEACH.length;
var LC_EDGE = LC_CLIFF + LTC.length - 1;
var LC_ROAD = LC_EDGE + 1 + LPLAT.length;
var LC_IN = LC_ROAD + LROAD.length;
var LNC = LC_IN + LIN;
var LB0 = 12;                 // columns LB0..LB1 (the coast itself) have a row every 15.6 m, the rest every 31 m
var LB1 = LC_IN - 1;
var LNR = 64;
var LRS = CHUNK / LNR;
var LGEO = [];
(function () {
  var q = 1.16;
  for (var k = 1; k <= LIN; k++) {
    LGEO.push((Math.pow(q, k) - 1) / (Math.pow(q, LIN) - 1));
  }
})();

var lU = new Float64Array((LNR + 3) * LNC);
var lX = new Float64Array((LNR + 3) * LNC);
var lY = new Float64Array((LNR + 3) * LNC);
var lG = new Float32Array((LNR + 3) * LNC);      // how deep in a gully, 0..1
var lW = new Float32Array((LNR + 3) * LNC);      // how wooded, 0..1.3
var lV = new Int32Array((LNR + 3) * LNC);        // vertex number
var lN = new Float32Array((LNR + 3) * LNC * 3);
var lRow = [];                                   // per row: shore, beach, road, params
var lP = newParams();
var lRock = [0, 0, 0, 0, 0];
var lC = [0, 0, 0];

/** One row of the skin. i runs -1..LNR+1 (the ghosts give the end rows the same normals as next door's). */
function landRow(i, z0, full) {
  var z = z0 + i * LRS;
  var P = paramsAt(z, lP);
  var o = (i + 1) * LNC;
  var sx = shoreX(z);
  var pu = pathX(z) - sx;
  var R = lRow[i + 1] || (lRow[i + 1] = { sx: 0, bw: 0, edge: 0, ru: 0, kc: 0, run: 0, z: 0, cut: null });
  var zr = wrapZ(z);
  var C = carveAt(zr);
  var bw = P.beachW * (0.5 + 0.5 * (vnoise(z * 0.0011, 7.7) + 1));
  var run = Math.max(P.cliffRun, 1);
  var ch = P.cliffH * (0.6 + 0.4 * (vnoise(z * 0.0008, 3.3) * 0.5 + 0.5));
  var ru0 = roadU(z, P);
  var rh = roadH(z) - 0.4;
  var kc = smooth01((P.cliffH - 9) / 26);
  landRockAt(z, lRock);
  // Along a cliff sheer walls give way to slumped, half-green slopes. Ravines a hundred metres or two
  // apart cut the edge back and down; notches and buttresses come between.
  var sheer = smooth01(0.62 + 0.95 * vnoise(z * 0.0037, 23.7));
  var kf = kc * (0.30 + 0.70 * sheer);
  var g1 = smooth01(1 - Math.abs(vnoise(z * 0.0062, 50.3)) / 0.30) * smooth01(0.65 + 0.9 * vnoise(z * 0.0023, 12.9));
  var g2 = smooth01(1 - Math.abs(vnoise(z * 0.0165, 61.7)) / 0.36);
  g1 *= lRock[4] * kc;
  g2 *= lRock[4] * kc;
  var gul = clamp(g1 + g2 * 0.5, 0, 1);
  var back = Math.min(g1 * 1.3 * run + g2 * 0.42 * run, Math.max(4, ru0 - bw - run - 34));
  var edge = bw + run * 1.08 + back;
  var ru = Math.max(ru0, edge + 44);
  var dent = (0.52 * g1 + 0.10 * g2) * ch;
  R.sheer = sheer; R.g1 = g1;
  R.sx = sx; R.bw = bw; R.edge = edge; R.ru = ru; R.kc = kc; R.run = run; R.z = z; R.gul = gul; R.cut = C;
  R.dune = P.dune; R.beachW = P.beachW; R.cliffH = P.cliffH; R.hill = P.hill;
  var c0 = full ? 0 : LB0;
  var c1 = full ? LNC : LB1 + 1;
  var noise = P.rough;
  for (var c = c0; c < c1; c++) {
    var u;
    var h;
    var g = 0;
    var tc = 2;
    var space = 1;
    if (c <= LC_SHORE) {
      u = LSEA[c];
      if (u < 0) {
        h = -Math.min(P.maxDepth, 0.6 - u * P.shelf) + vnoise(u * 0.004, z * 0.004 + 3.1) * 1.5;
        if (u > -170 && P.cliffH > 30) {
          h += Math.max(0, vnoise(u * 0.05 + 11.3, z * 0.05) - 0.3) * 10 * (1 + u / 170);
        }
      } else {
        h = 0.5;
      }
    } else if (c < LC_CLIFF) {
      u = bw * LBEACH[c - LC_BEACH];
      h = 0.5 + 3.0 * LBEACH[c - LC_BEACH];
      if (P.dune > 0.05) {
        h += P.dune * Math.max(0, vnoise(u * 0.018 + 4.1, z * 0.018)) * 9 * smooth01(u / 40);
      }
    } else {
      if (c <= LC_EDGE) {
        var q = c - LC_CLIFF;
        tc = LTC[q];
        var pf = LPF[q];
        if (c < LC_EDGE) {
          // Ledges come and go along the coast, and dip.
          tc += 0.05 * vnoise(z * 0.034 + q * 3.7, q * 1.7);
          pf += 0.055 * vnoise(z * 0.0125 + 9.1, q * 5.3) * (q > 1 ? 1 : 0.3);
        }
        pf = lerp(smooth01(tc), pf, kf);
        u = bw + run * (tc * 1.0 + 0.08) + back * (0.18 + 0.82 * smooth01(tc * 1.15));
        g = gul * smooth01(tc * 2.2);
        h = 3.5 + ch * pf - dent * pf * smooth01(tc * 1.4);
        if (q === LTC.length - 1) {
          h -= kc * 3.5 * Math.abs(vnoise(z * 0.031, 5.5));
        }
        h += vnoise(u * 0.012 + 1.7, z * 0.012) * noise * smooth01(tc * 2);
        if (P.dune > 0.05) {
          h += P.dune * Math.max(0, vnoise(u * 0.012 + 9.1, z * 0.012)) * 14 * smooth01((u - bw) / 60);
        }
      } else {
        if (c < LC_ROAD) {
          u = edge + (ru - 24 - edge) * LPLAT[c - LC_EDGE - 1];
        } else if (c < LC_IN) {
          u = ru + LROAD[c - LC_ROAD];
        } else {
          var k = c - LC_IN;
          u = ru + 60 + (6940 - ru) * LGEO[k];
          space = k < 6 ? 1 : clamp(1 - (k - 6) / 7, 0, 1);
        }
        h = 3.5 + ch;
        if (c < LC_ROAD) {
          var tp = 1 - smooth01(LPLAT[c - LC_EDGE - 1] * 1.12);
          h -= dent * tp;
          g = g1 * tp;
        }
        if (P.dune > 0.05) {
          h += P.dune * Math.max(0, vnoise(u * 0.012 + 9.1, z * 0.012)) * 14 * smooth01((u - bw) / 60);
        }
        var hu = u - bw - P.cliffRun;
        if (hu > 0) {
          h += (fbm(u * 0.0017, z * 0.0017) * 0.5 + 0.5) * P.hill * Math.min(1, hu / 500);
          if (hu > 900) {
            h += P.range * smooth01((hu - 900) / 3500) * (0.55 + 0.45 * fbm(u * 0.0006 + 9.0, z * 0.0006));
          }
        }
        if (space > 0) {
          h += vnoise(u * 0.012 + 1.7, z * 0.012) * noise * space;
          // Drainage: gullies between spurs, only ever below the ground the bird knows.
          if (hu > 20 && P.hill > 75) {
            var rn = vnoise(u * 0.0043 + 7.7, z * 0.0043 + 3.1) + 0.3 * vnoise(u * 0.0125 + 2.2, z * 0.0125 + 9.4);
            g = Math.max(g, smooth01(1 - Math.abs(rn) / 0.24) * smooth01((hu - 20) / 140) * space * clamp((P.hill - 75) / 60, 0, 1));
          }
        }
      }
    }
    var carved = false;
    if (C) {
      hq.carved = false;
      if (C.kind === 'pad' && Math.abs(zr - C.L.z) < 250) {
        g = 0;
      }
      h = carveHeight(C, u, z, zr, h, hq);
      carved = hq.carved;
    }
    if (u > 0 && !carved) {
      var du = Math.abs(u - ru0);
      if (du < 95) {
        g *= smooth01((du - 26) / 60);
        if (du < 75) {
          h += (rh - h) * smooth01((75 - du) / 50);
        }
      }
    }
    if (c > LC_EDGE && g > 0 && h > 14) {
      h -= g * Math.min(18, 5 + P.hill * 0.05, (h - 8) * 0.5);
    }
    // Under the bird's own line nothing may stand above the ground it is flown by.
    var off = Math.abs(u - pu);
    if (off < 150 && h > 6) {
      var cap = heightU(u, z, P) + 1.2;
      if (h > cap) {
        h = lerp(cap, h, smooth01((off - 95) / 55));
      }
    }
    lU[o + c] = u;
    lX[o + c] = sx + u;
    lY[o + c] = h;
    lG[o + c] = g;
  }
}

/** The skin's height at u metres inland, zl along the kilometre. */
function landY(u, zl) {
  var fr = clamp(zl / LRS, 0, LNR - 0.001);
  var lo = LB0;
  var step = 1;
  var r = Math.floor(fr);
  var R0 = (r + 1) * LNC;
  if (u < lU[R0 + LB0 + 1] || u > lU[R0 + LB1 - 1]) {
    step = 2;
    r = r & ~1;
    R0 = (r + 1) * LNC;
  }
  var f = (fr - r) / step;
  return lerp(landRowY(R0, u, step), landRowY(R0 + step * LNC, u, step), f);
}

function landRowY(o, u, step) {
  var a = step === 2 ? 0 : LB0;
  var b = step === 2 ? LNC - 1 : LB1;
  while (b - a > 1) {
    var m = (a + b) >> 1;
    if (lU[o + m] <= u) {
      a = m;
    } else {
      b = m;
    }
  }
  var w = lU[o + b] - lU[o + a];
  return lY[o + a] + (lY[o + b] - lY[o + a]) * clamp(w > 0 ? (u - lU[o + a]) / w : 0, 0, 1);
}

/** How far the drawn ground lies from the height grid world.js places things on: added to their feet. */
function landDrop(x, zl) {
  var u = x - rowXAt(zl);
  return u > 2 && zl >= 0 && zl <= CHUNK ? landY(u, zl) - gridAt(u, zl) : 0;
}

var lS = new Int8Array(LNR + 1);

/** The way along the cliff face, row by row, as metres ahead of z (halved, to fit a byte); a whole number of tiles by the end. */
function landAlong() {
  var c = LC_CLIFF + 5;
  var L = 0;
  var i;
  var at = [0];
  for (i = 1; i <= LNR; i++) {
    var dx = lX[(i + 1) * LNC + c] - lX[i * LNC + c];
    L += Math.sqrt(dx * dx + LRS * LRS);
    at.push(L);
  }
  var tile = 1000 / 11;
  var end = clamp(Math.round(L / tile), 11, 13) * tile;
  for (i = 0; i <= LNR; i++) {
    lS[i] = clamp(Math.round((at[i] * end / L - i * LRS) / 2), -120, 120);
  }
}

function landFlatten() {
  landAlong();
  // The seam between the fine columns and the coarse ones: a fine row that has no partner on the far
  // side lies on the line between its neighbours, so there is no crack.
  for (var r = 1; r < LNR; r += 2) {
    var o = (r + 1) * LNC;
    for (var e = 0; e < 2; e++) {
      var c = e ? LB1 : LB0;
      lX[o + c] = (lX[o - LNC + c] + lX[o + LNC + c]) / 2;
      lY[o + c] = (lY[o - LNC + c] + lY[o + LNC + c]) / 2;
    }
  }
}

/** Normals, colours and materials for one row, and its vertices. */
function landVerts(mb, i, z0) {
  var o = (i + 1) * LNC;
  var full = (i & 1) === 0;
  var c0 = full ? 0 : LB0;
  var c1 = full ? LNC : LB1 + 1;
  var R = lRow[i + 1];
  var z = R.z;
  var P = paramsAt(z, lP);
  var zl = i * LRS;
  var forest = P.conifer > 0.6 ? 1 : 0;
  var total = P.conifer + P.oak + P.cypress + P.palm;
  mb.along = lS[i];
  for (var c = c0; c < c1; c++) {
    var a = o + c;
    var fine = c > LB0 && c < LB1;
    var up = a + (fine ? LNC : 2 * LNC);
    var dn = a - (fine ? LNC : 2 * LNC);
    var dzz = fine ? 2 * LRS : 4 * LRS;
    if (!fine && i === 0) { dn = a - LNC * 0; dzz = 2 * LRS; }
    if (!fine && i === LNR) { up = a; dzz = 2 * LRS; }
    var lf = c > c0 ? a - 1 : a;
    var rt = c < c1 - 1 ? a + 1 : a;
    if (!full && !fine) { lf = a - (c === LB1 ? 1 : 0); rt = a + (c === LB0 ? 1 : 0); }
    var ux = lX[rt] - lX[lf];
    var uy = lY[rt] - lY[lf];
    var wx = lX[up] - lX[dn];
    var wy = lY[up] - lY[dn];
    // across x along: (ux, uy, 0) x (wx, wy, dzz), turned up
    var nx = -(uy * dzz);
    var ny = ux * dzz;
    var nz = uy * wx - ux * wy;
    var nl = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
    nx /= nl; ny /= nl; nz /= nl;
    if (ny < 0) { nx = -nx; ny = -ny; nz = -nz; }
    if (c > LC_CLIFF && c <= LC_EDGE) { nz *= 1 + 0.9 * R.kc; }
    lN[a * 3] = nx; lN[a * 3 + 1] = ny; lN[a * 3 + 2] = nz;
    var u = lU[a];
    var h = lY[a];
    var x = lX[a];
    lW[a] = 0;
    // A reef off the beach, standing clear of the bed's even slope, is dark wet rock and never dry sand.
    var reef = u < -4 ? smooth01((h + Math.min(P.maxDepth, 0.6 - u * P.shelf) - 0.7) / 0.9) : 0;
    if (h < -0.25) {
      groundColour(u, h, ny, P, x, z, lC);
      for (var k = 0; k < 3; k++) {
        lC[k] = lerp(lC[k], P.rock[k] * 110, reef);
      }
      lV[a] = mb.ground(x, h, zl, nx, ny, nz, lC[0] / 255, lC[1] / 255, lC[2] / 255, 1, 0, 0, 0, 0);
      continue;
    }
    var g = lG[a];
    // Colour of the grass: green low and near the sea, gold where it is dry and high, browner in patches.
    var dn1 = vnoise(x * 0.0029, z * 0.0029);
    var dry = clamp(P.dry * (0.30 + 0.70 * smooth01((h - 30) / 260)) + dn1 * 0.28, 0, 1) * (1 - 0.6 * g);
    var r = lerp(P.grass[0] * 0.92, 0.68, dry * 0.55);
    var gg = lerp(P.grass[1] * 0.84, 0.58, dry * 0.55);
    var b = lerp(P.grass[2] * 0.90, 0.36, dry * 0.55);
    var lum = r * 0.35 + gg * 0.5 + b * 0.15;
    var ds = 0.20 + 0.22 * P.dry;
    lum *= 1 + 0.10 * P.dry;
    r += (lum - r) * ds; gg += (lum - gg) * ds; b += (lum - b) * ds;
    var patch = vnoise(x * 0.0035 + 1.9, z * 0.0035) * 0.5 + 0.5;
    var sn = c < LC_IN + 13 ? vnoise(x * 0.0083 + 3.3, z * 0.0083) : dn1;
    var scrub = 0.36 + 0.34 * sn + 0.55 * g - 0.14 * P.dry - P.farms * 0.10;
    // Woods stand in the hollows and in a few big groves; the slopes between them are clean grass.
    var grove = forest ? 0 : smooth01((patch + 0.62 * g + 0.16 * sn - 0.60) / 0.17);
    if (!forest) {
      var gk = 0.45 + 0.45 * P.dry;
      scrub = lerp(scrub, grove > 0.5 ? 0.86 : 0.06 + 0.10 * sn, gk * Math.abs(grove * 2 - 1));
      var tone = lerp(1 + 0.13 * P.dry, 0.78, grove);
      r *= tone; gg *= tone * (1 + 0.05 * grove); b *= tone;
    }
    var bare = 0.06 + 0.10 * P.dry - 0.2 * g;
    var rock = smooth01((0.80 - ny) / 0.16);
    var sand = 0;
    var ao = 1 - 0.42 * g;
    if (c < LC_CLIFF) {
      sand = 1;
      rock *= 0.3;
      scrub = -0.2;
      bare = 0;
      if (R.dune > 0.2 && h > 3.2) {
        sand = 1 - 0.75 * R.dune * smooth01((vnoise(x * 0.021, z * 0.021) + 0.2) * 1.6);
        scrub = 0.42;
      }
      if (c === LC_CLIFF - 1) { sand *= 0.9; }
      sand *= 1 - reef;
      rock = Math.max(rock, reef);
      ao *= 1 - 0.45 * reef;
    } else if (c >= LC_CLIFF && c <= LC_EDGE) {
      var q = c - LC_CLIFF;
      // The face: rock from the talus up, green where water runs down it and along the broader ledges.
      var face = q < 2 ? 0.22 : q === 2 ? 0.55 : q < 9 ? 1.0 : q === 9 ? 0.82 : 0.26;
      var ledge = (q === 4 || q === 6 || q === 8) ? 0.20 * (0.5 + sn) : 0;
      rock = Math.max(rock * 0.8, face * R.kc * (0.52 + 0.48 * R.sheer) - g * 0.30 - ledge);
      if (R.kc < 0.35) { rock = Math.min(rock, smooth01((0.72 - ny) / 0.2)); }
      sand = q === 0 ? 0.70 : q === 1 ? 0.48 : q === 2 ? 0.30 * (1 - R.kc) : 0;
      sand = Math.max(sand, (1 - R.kc) * P.dune * 0.9 * smooth01((vnoise(x * 0.017 + 4, z * 0.017) + 0.35) * 1.4));
      if (rock > 0.5) { sand = 0; }
      bare = q < 4 ? 0.52 * R.kc : 0.30;
      scrub = 0.50 + 0.3 * sn + 0.4 * g;
      ao = (1 - 0.40 * g) * (q < 3 ? 0.86 : 1);
    } else {
      if (c <= LC_EDGE + 2) {
        bare += 0.24;      // the trodden, wind-burnt edge
      }
      if (c >= LC_ROAD && c < LC_IN - 1 && !(R.cut && R.cut.kind !== 'pad')) {
        scrub -= 0.35;
        bare += c === LC_ROAD + 1 || c === LC_ROAD + 2 ? 0.5 : 0.12;
      }
      sand = P.dune * 0.75 * smooth01((vnoise(x * 0.011 + 4, z * 0.011) + 0.15 - (u - R.edge) / 900) * 1.8);
    }
    // Wildflowers, in drifts near the sea.
    if (ny > 0.78 && u > R.edge && u < 1500) {
      var fl = vnoise(x * 0.0061 + 40.1, z * 0.0061 + 7.7) + sn * 0.25;
      var ice = (P.palm > 0.25 || P.town > 0.7) && u < R.edge + 150;
      var fk = clamp((fl - (ice ? 0.34 : 0.56)) * 1.5, 0, 0.34);
      if (fk > 0) {
        var fc = ice ? FLOWER_ICE : P.dry > 0.5 ? (dn1 > 0 ? FLOWER_POPPY : FLOWER_MUSTARD) : FLOWER_LUPINE;
        r = lerp(r, fc[0], fk); gg = lerp(gg, fc[1], fk); b = lerp(b, fc[2], fk);
        scrub -= fk * 0.6;
      }
    }
    if (h > 3 && rock < 0.75 && sand < 0.6 && c > LC_CLIFF + 1 && total > 0.01) {
      var w = clamp(total, 0, 1.2) * (forest ? clamp(1.9 * patch + 0.25 + 0.5 * sn, 0, 1.45) : 0.05 + (u < R.edge + 420 ? 0.10 * patch : 0) + 1.45 * grove);
      w *= 1 - rock;
      if (c >= LC_ROAD && c <= LC_ROAD + 3) { w = 0; }
      lW[a] = w > 0 ? w : 0;
      if (forest) {
        // Under the redwoods the ground is fern and shade.
        var fw = clamp(w * 1.1, 0, 1);
        r = lerp(r, 0.20, fw * 0.75); gg = lerp(gg, 0.30, fw * 0.75); b = lerp(b, 0.15, fw * 0.75);
        scrub = lerp(scrub, 0.95, fw);
        ao *= 1 - 0.35 * fw;
      }
    }
    if (R.cut && R.cut.kind === 'cove' && u > 150 && u < 430) {
      var df = (wrapZ(z) - R.cut.L.z) / 30;
      var dk = Math.exp(-df * df);
      ao *= 1 - 0.52 * dk;
      if (c > LC_CLIFF && c <= LC_EDGE) { rock = Math.max(rock, dk); }
    }
    lV[a] = mb.ground(x, h, zl, nx, ny, nz, r, gg, b, ao, sand, rock, scrub, bare);
  }
}

function landQuad(idx, n, a, b, c, d) {
  // a at (row, col), b next row, c next col, d both. Winding: up is out.
  idx[n] = a; idx[n + 1] = b; idx[n + 2] = c;
  idx[n + 3] = c; idx[n + 4] = b; idx[n + 5] = d;
  return n + 6;
}

var LAND_DEEP = -3;     // the sea is opaque from here down

function landSunk(a, b, c, d) {
  return lY[a] < LAND_DEEP && lY[b] < LAND_DEEP && lY[c] < LAND_DEEP && lY[d] < LAND_DEEP;
}

/** The three index lists of the skin: near (banded, for trimming behind the lens), mid and far. */
function landIndex(idx, bands) {
  var n = 0;
  var r;
  var c;
  var o;
  for (r = 0; r < LNR; r += 2) {
    bands[r >> 1] = n;
    o = (r + 1) * LNC;
    for (c = 0; c < LNC - 1; c++) {
      if (landSunk(o + c, o + c + 1, o + 2 * LNC + c, o + 2 * LNC + c + 1)) {
        continue;
      }
      if (c < LB0 || c >= LB1) {
        n = landQuad(idx, n, lV[o + c], lV[o + 2 * LNC + c], lV[o + c + 1], lV[o + 2 * LNC + c + 1]);
      } else {
        n = landQuad(idx, n, lV[o + c], lV[o + LNC + c], lV[o + c + 1], lV[o + LNC + c + 1]);
        n = landQuad(idx, n, lV[o + LNC + c], lV[o + 2 * LNC + c], lV[o + LNC + c + 1], lV[o + 2 * LNC + c + 1]);
      }
    }
  }
  bands[32] = n;
  return n;
}

var LMIDC = [];
var LFARC = [];
(function () {
  for (var c = 0; c < LNC; c++) {
    if (c < LB0 || c >= LC_CLIFF || c === LC_SHORE || c === LC_SHORE - 2 || c === LC_BEACH + 2) {
      LMIDC.push(c);
    }
    if (c < LB0 - 1 ? c % 2 === 0 : (c === LB0 || c === LC_SHORE || c === LC_BEACH + 4 || c === LC_CLIFF + 2 || c === LC_CLIFF + 5
      || c === LC_CLIFF + 7 || c === LC_EDGE || c === LC_ROAD || c === LC_ROAD + 3 || (c >= LC_IN && (c - LC_IN) % 2 === 1))) {
      LFARC.push(c);
    }
  }
})();

function landLod(idx, n, step, cols) {
  for (var r = 0; r < LNR; r += step) {
    var o = (r + 1) * LNC;
    var q = o + step * LNC;
    for (var k = 0; k < cols.length - 1; k++) {
      if (landSunk(o + cols[k], o + cols[k + 1], q + cols[k], q + cols[k + 1])) {
        continue;
      }
      n = landQuad(idx, n, lV[o + cols[k]], lV[q + cols[k]], lV[o + cols[k + 1]], lV[q + cols[k + 1]]);
    }
  }
  return n;
}

/* ---------------- rocks: stacks, arches, boulders - the land's own shader, so its own beds ---------------- */

var rfA = [];
var lBoul = [];         // small rocks: x, y, z, r, seed; near only


/**
 * A free-standing rock: rings from the sea bed up, each pushed in and out by the beds and by noise
 * round it. opt: { h, r, top (share of the radius left at the top), lean, cap (0 bare .. 1 grass),
 * guano, sides, rings, sx, sz (stretch) }.
 */
function rockForm(mb, x, y0, z, H, rad, seed, opt) {
  var sides = opt.sides || 11;
  var rings = opt.rings || 9;
  if (!mb.room((sides + 1) * (rings + 1) + 1, sides * rings * 6 + sides * 3)) {
    return;
  }
  var top = opt.top === undefined ? 0.62 : opt.top;
  var sxx = opt.sx || 1;
  var szz = opt.sz || 1;
  var lx = (hash2(seed, 3) - 0.5) * rad * (opt.lean === undefined ? 0.6 : opt.lean);
  var lz = (hash2(seed, 5) - 0.5) * rad * (opt.lean === undefined ? 0.6 : opt.lean);
  var n = 0;
  var r;
  var s;
  var jag = opt.jag === undefined ? 1 : opt.jag;
  for (r = 0; r <= rings; r++) {
    var t = r / rings;
    // Steep, undercut by the sea at the foot, stepped by the beds, flat or tilted at the top.
    var y = y0 + H * (1 - Math.pow(1 - t, 1.08));
    var pr = lerp(1.10, top, t) * (1 - 0.12 * Math.exp(-Math.pow((y - 2.5) / 3.5, 2)));
    pr *= 1 + 0.20 * jag * (hash2(seed * 3 + 1, Math.floor(y * 0.13 + seed)) - 0.5);
    if (r === rings) { pr *= 0.80; }
    for (s = 0; s <= sides; s++) {
      var a = ((s % sides) / sides) * Math.PI * 2;
      var ca = Math.cos(a);
      var sa = Math.sin(a);
      var rr = rad * pr * (1 + jag * (0.34 * vnoise(ca * 1.25 + seed * 2.1, sa * 1.25 + y * 0.011) + 0.20 * vnoise(ca * 2.7 + seed, sa * 2.7 + y * 0.06)
        - 0.30 * smooth01(1 - Math.abs(vnoise(ca * 1.9 + seed * 4.3, sa * 1.9 + y * 0.008)) * 4)));
      var ty = y + (t > 0.5 ? (t - 0.5) * H * 0.16 * (vnoise(ca * 1.1 + seed * 5.1, sa * 1.1) + ca * (hash2(seed, 8) - 0.5) * 1.2) : 0);
      rfA[n++] = x + lx * t * t + ca * rr * sxx;
      rfA[n++] = ty;
      rfA[n++] = z + lz * t * t + sa * rr * szz;
    }
  }
  var w = sides + 1;
  var base = mb.nv;
  var g = opt.col;
  var girth = rad * (sxx + szz) / 2;
  for (r = 0; r <= rings; r++) {
    for (s = 0; s <= sides; s++) {
      var i = (r * w + s) * 3;
      var iu = (Math.min(rings, r + 1) * w + s) * 3;
      var id = (Math.max(0, r - 1) * w + s) * 3;
      var il = (r * w + (s === 0 ? sides - 1 : s - 1)) * 3;
      var ir = (r * w + (s === sides ? 1 : s + 1)) * 3;
      var ux = rfA[iu] - rfA[id];
      var uy = rfA[iu + 1] - rfA[id + 1];
      var uz = rfA[iu + 2] - rfA[id + 2];
      var vx = rfA[ir] - rfA[il];
      var vy = rfA[ir + 1] - rfA[il + 1];
      var vz = rfA[ir + 2] - rfA[il + 2];
      var nx = uy * vz - uz * vy;
      var ny = uz * vx - ux * vz;
      var nz = ux * vy - uy * vx;
      var l = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
      var t2 = r / rings;
      var flat = ny / l;
      var cap = smooth01((t2 - 0.80) / 0.14) * (opt.cap || 0);
      mb.along = girth > 40 ? -127 : clamp(Math.round((z + s / sides * 6.28 * girth - rfA[i + 2]) / 2), -120, 120);
      // White tops: droppings on the ledges and down the sides under them.
      var gu = (opt.guano || 0) * smooth01((t2 - 0.45) / 0.6 + 0.35 * vnoise(s * 1.7 + seed, r * 0.5));
      var mot = 0.92 + 0.14 * vnoise(s * 0.9 + seed, r * 1.3);
      mb.ground(rfA[i], rfA[i + 1], rfA[i + 2], nx, ny + 0.15 * gu * l, nz, g[0] * mot, g[1] * mot, g[2] * mot,
        clamp(0.72 + t2 * 0.4 + flat * 0.1, 0.6, 1), gu * 0.85, 1 - cap, 0.5, 0.2);
    }
  }
  var idx = mb.idx;
  for (r = 0; r < rings; r++) {
    for (s = 0; s < sides; s++) {
      var p = base + r * w + s;
      idx[mb.ni++] = p; idx[mb.ni++] = p + w; idx[mb.ni++] = p + 1;
      idx[mb.ni++] = p + 1; idx[mb.ni++] = p + w; idx[mb.ni++] = p + w + 1;
    }
  }
  // The lid.
  var tx = 0;
  var tyy = 0;
  var tz = 0;
  for (s = 0; s < sides; s++) {
    var k = (rings * w + s) * 3;
    tx += rfA[k] / sides; tyy += rfA[k + 1] / sides; tz += rfA[k + 2] / sides;
  }
  mb.along = 0;
  var bare = !((opt.cap || 0) > 0.4);
  var ap = mb.ground(tx, tyy + rad * 0.06, tz, 0, 1, 0, g[0], g[1], g[2], 1, bare ? (opt.guano || 0) * 0.9 : 0, bare ? 1 : 0, 0.5, 0);
  for (s = 0; s < sides; s++) {
    idx[mb.ni++] = base + rings * w + s; idx[mb.ni++] = ap; idx[mb.ni++] = base + rings * w + s + 1;
  }
}

function landGrassAt(zl) {
  var P = rowPAt(zl);
  return [P.grass[0] * 0.9, P.grass[1] * 0.84, P.grass[2] * 0.86];
}

/** A sea stack (world.js decides where): some with a mane of grass, some white with birds. */
function landStack(x, z, H, R, seed) {
  var b = hash2(seed, 91);
  rockForm(LM, x, -9, z, H + 9, R * 1.12, seed, { col: landGrassAt(z), top: 0.42 + 0.3 * hash2(seed, 17), cap: b < 0.45 ? 1 : 0,
    guano: b >= 0.45 ? 0.9 : 0.25, sides: R > 14 ? 13 : 10, rings: H > 40 ? 11 : 8, sx: 0.85 + 0.35 * hash2(seed, 23), sz: 0.85 + 0.45 * hash2(seed, 29) });
  // The pieces that have come off it, awash at its foot.
  for (var k = 0; k < 2; k++) {
    var a = hash2(seed, 40 + k) * 6.28;
    landBoulder(x + Math.cos(a) * R * 1.35, -1.5, z + Math.sin(a) * R * 1.35, R * (0.22 + 0.2 * hash2(seed, 50 + k)), seed + k);
  }
}

function landBoulder(x, y, z, r, seed) {
  lBoul.push(x, y, z, r, seed);
}

/** The noted boulders, and the fallen blocks at the foot of every cliff. */
function landScree(z0) {
  var k;
  for (k = 0; k < LNR * 2; k++) {
    var zl = (k + hash2(k, z0 * 0.001)) * LRS * 0.5;
    var R = lRow[clamp(Math.round(zl / LRS) + 1, 1, LNR + 1)];
    var p = hash2(k * 7 + 1, z0 * 0.001);
    if (R.kc < 0.35 || R.cut || p > 0.10 + 0.42 * R.kc * (0.4 + R.g1 + R.sheer * 0.5)) {
      continue;
    }
    var u = R.bw + R.run * (0.02 + 0.30 * hash2(k, 77)) - 7 * hash2(k, 78);
    var r = 1.0 + 4.6 * Math.pow(hash2(k * 3, z0 * 0.001 + 5), 3.2);
    lBoul.push(rowXAt(zl) + u, landY(u, zl), clamp(zl, 5, CHUNK - 5), r, k * 13 + z0 % 9973);
  }
  // Driftwood along the last tide on the wider beaches.
  for (k = 0; k < 26; k++) {
    var dl = 12 + (CHUNK - 24) * hash2(k * 5 + 2, z0 * 0.001);
    var D = lRow[clamp(Math.round(dl / LRS) + 1, 1, LNR + 1)];
    if (D.bw < 14 || D.cut || hash2(k, z0 * 0.001 + 9) < 0.35) {
      continue;
    }
    var du = D.bw * (0.42 + 0.30 * hash2(k, 31));
    var dx = rowXAt(dl) + du;
    var ln = 1.5 + 4 * hash2(k, 37);
    var an = coastDir(dl) + 1.57 + 1.2 * (hash2(k, 41) - 0.5);
    var dy = landY(du, dl) + 0.25;
    beam(PM, dx - Math.cos(an) * ln, dy, dl - Math.sin(an) * ln, dx + Math.cos(an) * ln, dy + 0.3, dl + Math.sin(an) * ln, 0.7, 0.6, [150, 136, 118]);
  }
  for (k = 0; k < lBoul.length; k += 5) {
    boulderForm(lBoul[k], lBoul[k + 1], lBoul[k + 2], lBoul[k + 3], lBoul[k + 4]);
  }
  lBoul.length = 0;
}

/* Six broken blocks made once (a twenty-sided lump, its corners pushed about, one side sheared flat), then turned and scaled. */
var BLOCKS = [];
(function () {
  for (var q = 0; q < 6; q++) {
    var v = [];
    var n = [];
    var i;
    for (i = 0; i < 12; i++) {
      var j = 0.72 + 0.62 * hash2(q * 17 + 3, i);
      v.push(clamp(ICO_V[i][0] * j, -0.62 - 0.3 * hash2(q, 1), 0.9), clamp(ICO_V[i][1] * j * 0.85, -0.6, 0.45 + 0.35 * hash2(q, 2)), clamp(ICO_V[i][2] * j, -0.9, 0.6 + 0.3 * hash2(q, 3)));
      n.push(0, 0, 0);
    }
    for (var f = 0; f < 20; f++) {
      var A = ICO_F[f][0] * 3;
      var B = ICO_F[f][1] * 3;
      var C = ICO_F[f][2] * 3;
      var ux = v[B] - v[A];
      var uy = v[B + 1] - v[A + 1];
      var uz = v[B + 2] - v[A + 2];
      var wx = v[C] - v[A];
      var wy = v[C + 1] - v[A + 1];
      var wz = v[C + 2] - v[A + 2];
      var nn = [uy * wz - uz * wy, uz * wx - ux * wz, ux * wy - uy * wx];
      for (i = 0; i < 3; i++) {
        n[A + i] += nn[i]; n[B + i] += nn[i]; n[C + i] += nn[i];
      }
    }
    BLOCKS.push({ v: v, n: n });
  }
})();

function boulderForm(x, y, z, r, seed) {
  var mb = LM;
  if (!mb.room(12, 60)) {
    return;
  }
  var K = BLOCKS[Math.abs(Math.floor(seed)) % 6];
  var a = seed * 2.399;
  var cs = Math.cos(a);
  var sn = Math.sin(a);
  var base = mb.nv;
  mb.along = 0;
  for (var i = 0; i < 36; i += 3) {
    var px = K.v[i];
    var pz = K.v[i + 2];
    var nx = K.n[i];
    var nz = K.n[i + 2];
    mb.ground(x + (px * cs - pz * sn) * r, y + (K.v[i + 1] + 0.22) * r, z + (px * sn + pz * cs) * r, nx * cs - nz * sn, K.n[i + 1], nx * sn + nz * cs, 0.4, 0.4, 0.3, K.v[i + 1] < -0.2 ? 0.6 : 1, 0, 1, 0, 0);
  }
  for (i = 0; i < 20; i++) {
    mb.tri(base + ICO_F[i][0], base + ICO_F[i][1], base + ICO_F[i][2]);
  }
}

/** Tipped stone along both sides of a breakwater. */
function landRubble(xa, za, xb, zb, seed) {
  var len = Math.sqrt((xb - xa) * (xb - xa) + (zb - za) * (zb - za));
  var nx = (zb - za) / len;
  var nz = -(xb - xa) / len;
  for (var k = 0; k < len / 4.5; k++) {
    var t = hash2(k, seed);
    var s = k & 1 ? 1 : -1;
    var o = s * (4.5 + 5.5 * hash2(k * 3, seed + 1));
    lBoul.push(lerp(xa, xb, t) + nx * o, 2.2 - Math.abs(o) * 0.32, clamp(lerp(za, zb, t) + nz * o, 3, CHUNK - 3), 2.0 + 1.8 * hash2(k, seed + 2), k + seed);
  }
}

/** Any lump of rock that world.js used to draw as a blob: centre, three radii, grass on top or not. */
function landLump(x, y, z, rx, ry, rz, seed, cap, floorY) {
  var y0 = floorY === undefined ? y - ry * 0.8 : Math.max(floorY, y - ry);
  var big = Math.max(rx, rz) > 40;
  rockForm(LM, x, y0, z, y + ry - y0, 1, seed, { col: landGrassAt(z), top: big ? 0.52 : 0.6, cap: cap, guano: 0, sides: big ? 22 : 9, rings: big ? 14 : 4,
    sx: rx, sz: rz, lean: 0.2, jag: big ? 0.75 : 0.9 });
}

/* ---------------- props: cards, shadows, textured boxes ---------------- */

function au(v) { return Math.round(v * 65535); }

/** A tree card standing at (x, y, z), H tall; w scales its natural width; D is how far it is seen from. */
function landCard(mb, name, x, y, z, H, w, D, r, g, b) {
  var A = ATLAS[name];
  var hw = clamp(Math.round((A[4] / A[5]) * H * w * 0.5 / 64 * 127), 1, 127);
  var dd = clamp(Math.round(D / 70), 1, 127);
  var i = mb.nv;
  var f = mb.f;
  var B = mb.b;
  var U = mb.u;
  var W = mb.w;
  var u0 = au(A[0] + 0.0006);
  var u1 = au(A[2] - 0.0006);
  var v0 = au(A[1] + 0.0006);
  var v1 = au(A[3] - 0.0004);
  for (var k = 0; k < 4; k++) {
    var o = (i + k) * 6;
    var q = (i + k) * 24 + 12;
    f[o] = x;
    f[o + 1] = k < 2 ? y : y + H;
    f[o + 2] = z;
    B[q] = k & 1 ? hw : -hw;
    B[q + 1] = dd;
    B[q + 2] = k < 2 ? 0 : Math.min(127, Math.round(H));
    B[q + 3] = 127;
    // Darker at the foot, where the light does not reach.
    var s = k < 2 ? 0.78 : 1.04;
    U[q + 4] = Math.min(255, r * s);
    U[q + 5] = Math.min(255, g * s);
    U[q + 6] = Math.min(255, b * s);
    U[q + 7] = 255;
    W[(q + 8) >> 1] = k & 1 ? u1 : u0;
    W[(q + 10) >> 1] = k < 2 ? v1 : v0;
  }
  mb.nv += 4;
  var n = mb.ni;
  mb.idx[n] = i; mb.idx[n + 1] = i + 1; mb.idx[n + 2] = i + 2;
  mb.idx[n + 3] = i + 2; mb.idx[n + 4] = i + 1; mb.idx[n + 5] = i + 3;
  mb.ni = n + 6;
}

/** A ragged shadow on the ground under a thing: away from the sea, longer as the sun goes down. */
function landShadow(mb, x, y, z, gx, gz, rx, rz, D, r, g, b, seed) {
  var A = ATLAS[seed & 1 ? 'shade0' : 'shade1'];
  var i = mb.nv;
  var dd = clamp(Math.round(D / 70), 1, 127);
  for (var k = 0; k < 4; k++) {
    var dx = k & 1 ? rx : -rx;
    var dz = k & 2 ? rz : -rz;
    var o = (i + k) * 6;
    var q = (i + k) * 24 + 12;
    mb.f[o] = x + dx;
    mb.f[o + 1] = y + gx * dx + gz * dz + 0.6;
    mb.f[o + 2] = z + dz;
    mb.b[q] = 0;
    mb.b[q + 1] = dd;
    mb.b[q + 2] = 0;
    mb.b[q + 3] = 64;
    mb.u[q + 4] = r; mb.u[q + 5] = g; mb.u[q + 6] = b; mb.u[q + 7] = 255;
    mb.w[(q + 8) >> 1] = au(k & 1 ? A[2] : A[0]);
    mb.w[(q + 10) >> 1] = au(k & 2 ? A[3] : A[1]);
  }
  mb.nv += 4;
  mb.tri(i, i + 2, i + 1);
  mb.tri(i + 1, i + 2, i + 3);
}

/* Trees are noted first and written afterwards by how far they are seen, farthest first. */
var LT_MAX = 6000;
var LT_BANDS = 14;
var ltF = new Float32Array(LT_MAX * 8);    // x, y, z, H, w, D, tint, spare
var ltK = new Uint8Array(LT_MAX);          // atlas cell
var ltB = new Uint8Array(LT_MAX);          // distance band
var ltN = 0;
var LT_NAMES = [];
var LT_ID = {};
(function () {
  for (var k in ATLAS) {
    if (Object.prototype.hasOwnProperty.call(ATLAS, k) && ATLAS[k].length > 4) {
      LT_ID[k] = LT_NAMES.length;
      LT_NAMES.push(k);
    }
  }
})();

function noteTree(id, x, y, z, H, w, D, tint) {
  if (ltN >= LT_MAX) {
    return;
  }
  var o = ltN * 8;
  ltF[o] = x; ltF[o + 1] = y; ltF[o + 2] = z; ltF[o + 3] = H; ltF[o + 4] = w; ltF[o + 5] = D; ltF[o + 6] = tint;
  ltK[ltN] = id;
  ltB[ltN] = clamp(Math.floor(D / 640), 0, LT_BANDS - 1);
  ltN++;
}

/** world.js's trees by the piece (yards, groves, promenades) come through here. */
function landTree(kind, x, y, z, H, v) {
  y += landDrop(x, z);
  if (kind === 'conifer') {
    noteTree(LT_ID[H > 40 ? 'redwood' + (v & 3) : 'fir' + (v & 1)], x, y - 0.5, z, H, 1, 7600, 1);
  } else if (kind === 'oak') {
    noteTree(LT_ID['oak' + (v % 3)], x, y - 0.3, z, H * 0.95, 1, 3800, 1);
    landTreeShadow(x, y, z, H * 0.8);
  } else if (kind === 'cypress') {
    noteTree(LT_ID['cypress' + (v & 1)], x, y - 0.3, z, H, 1, 4200, 1);
    landTreeShadow(x, y, z, H * 0.8);
  } else {
    noteTree(LT_ID[v % 5 < 2 ? 'fan' + (v & 1) : 'palm' + (v % 3)], x, y - 0.3, z, H * (v % 5 < 2 ? 1.05 : 0.72), 1, 3200, 1);
    landTreeShadow(x, y, z, H * 0.22);
  }
}

var lShadows = [];
function landTreeShadow(x, y, z, r) {
  lShadows.push(x, y, z, r);
}

/** The wild trees: every cell of the skin gets the trees its ground can carry, placed on its own triangles. */
function landWood(z0, rng, r0, r1) {
  for (var r = r0; r < r1; r += 2) {
    var o = (r + 1) * LNC;
    var q = o + 2 * LNC;
    var P = paramsAt(z0 + (r + 1) * LRS, lP);
    var total = P.conifer + P.oak + P.cypress + P.palm;
    if (total < 0.02) {
      continue;
    }
    var forest = P.conifer > 0.6;
    var R = lRow[r + 1];
    for (var c = LC_CLIFF + 1; c < LNC - 1; c++) {
      var w = (lW[o + c] + lW[q + c] + lW[o + c + 1] + lW[q + c + 1]) * 0.25;
      if (w <= 0.03) {
        continue;
      }
      var u = lU[o + c];
      var area = (lU[o + c + 1] - u) * 2 * LRS;
      var far = u - R.edge;
      // Trees per square metre: thick near the coast, thinning inland where stands take over.
      var rho = forest ? (far < 110 ? 0.0021 : far < 420 ? 0.0010 : far < 1500 ? 0.00016 : 0) : (far < 700 ? 0.00105 : far < 1900 ? 0.00042 : 0.00012);
      var n = w * area * rho * P.trees;
      var k;
      if (!forest && far > 260) {
        // One throw for a whole clump, so a hill carries groves and gaps, never one tree to a square.
        var size = 2 + Math.floor(rng.next() * rng.next() * 9);
        var cu = rng.next();
        var cz = rng.next();
        var sp = (9 + 4.5 * size);
        for (var gn = n / size; gn > 0; gn--) {
          if (rng.next() < gn) {
            for (k = 0; k < size; k++) {
              landWild(o + c, q + c, r * LRS, rng, P, total, forest, far, false,
                clamp(cu + (rng.next() + rng.next() - 1) * sp / (lU[o + c + 1] - u), 0, 1), clamp(cz + (rng.next() + rng.next() - 1) * sp / (2 * LRS), 0, 1));
            }
          }
          cu = rng.next();
          cz = rng.next();
        }
      } else {
        n = Math.floor(n + rng.next());
        for (k = 0; k < n; k++) {
          landWild(o + c, q + c, r * LRS, rng, P, total, forest, far, false, rng.next(), rng.next());
        }
      }
      if (forest || P.conifer > 0.25 || far > 600) {
        var rs = forest ? (far > 120 ? (far < 1800 ? 0.00034 : 0.00008) : 0) : far > 500 ? 0.00011 : 0;
        n = Math.min(8, Math.floor(w * w * area * rs + rng.next()));
        for (k = 0; k < n; k++) {
          landWild(o + c, q + c, r * LRS, rng, P, total, forest, far, true, rng.next(), rng.next());
        }
      }
    }
  }
}

function landWild(a, b, zr, rng, P, total, forest, far, stand, fu, fz) {
  var x = lerp(lerp(lX[a], lX[a + 1], fu), lerp(lX[b], lX[b + 1], fu), fz);
  var y;
  if (fu + fz <= 1) {
    y = lY[a] + (lY[b] - lY[a]) * fz + (lY[a + 1] - lY[a]) * fu;
  } else {
    y = lY[b + 1] + (lY[b] - lY[b + 1]) * (1 - fu) + (lY[a + 1] - lY[b + 1]) * (1 - fz);
  }
  var z = zr + fz * 2 * LRS;
  if (y < 3.5) {
    return;
  }
  if (lClear.length && landIsClear(x - rowXAt(z), z)) {
    return;
  }
  var v = Math.floor(rng.next() * 12);
  var s = rng.next();
  var tint = 0.80 + 0.34 * rng.next();
  var D = 1300 + (far < 260 ? 4600 : 2900) * Math.pow(rng.next(), forest ? 2.7 : 2.1);
  if (stand) {
    if (forest || (P.conifer > 0.25 && rng.next() < P.conifer / total)) {
      noteTree(LT_ID['stand' + (v & 1)], x, y - 5, z, (forest ? 47 : 32) * (0.85 + 0.45 * s), 1.0 + 0.35 * rng.next(), far < 900 ? 4200 + 4400 * rng.next() : 8600, tint * 0.9);
    } else {
      noteTree(LT_ID['belt' + (v & 1)], x, y - 1.2, z, 15 * (0.8 + 0.5 * s), 1, 7600, tint * 0.95);
    }
    return;
  }
  var pick = rng.next() * total;
  if ((pick -= P.conifer) < 0) {
    if (P.conifer > 0.8) {
      var H = 40 * (0.62 + 0.55 * s + (s > 0.86 ? 0.55 : 0));
      noteTree(LT_ID[v < 9 ? 'redwood' + (v & 3) : 'fir' + (v & 1)], x, y - 1.5, z, v < 9 ? H : H * 0.75, 1.05 + 0.3 * rng.next(), D + (far < 260 ? 700 : 100), tint);
    } else {
      noteTree(LT_ID[v < 5 ? 'pine' + (v & 1) : v < 10 ? 'fir' + (v & 1) : 'redwood' + (v & 3)], x, y - 1, z, 20 + 17 * s, 0.95 + 0.25 * rng.next(), D, tint);
    }
  } else if ((pick -= P.oak) < 0) {
    if (v < 9) {
      noteTree(LT_ID['oak' + (v % 3)], x, y - 0.4, z, 9.5 + 7 * s, 1, D, tint);
      if (far < 1300) { landTreeShadow(x, y, z, 7.5 + 5 * s); }
    } else {
      noteTree(LT_ID['shrub' + (v % 3)], x, y - 0.4, z, 3.2 + 2.6 * s, 1, Math.min(D, 1500), tint);
    }
  } else if ((pick -= P.cypress) < 0) {
    if (far > 420 && rng.next() < 0.7) {
      noteTree(LT_ID[v & 1 ? 'pine0' : 'shrub' + (v % 3)], x, y - 0.5, z, v & 1 ? 17 + 7 * s : 4, 1, D, tint);
      return;
    }
    noteTree(LT_ID['cypress' + (v & 1)], x, y - 0.4, z, 10 + 7 * s, 1, D, tint);
    if (far < 1300) { landTreeShadow(x, y, z, 7 + 5 * s); }
  } else if (v < 5) {
    noteTree(LT_ID[v < 2 ? 'fan' + (v & 1) : 'palm' + (v % 3)], x, y - 0.4, z, v < 2 ? 17 + 7 * s : 11 + 5 * s, 1, D * 0.8, tint);
    if (far < 1000) { landTreeShadow(x, y, z, 4); }
  } else {
    noteTree(LT_ID[v < 9 ? 'shrub' + (v % 3) : 'broad' + (v & 1)], x, y - 0.4, z, v < 9 ? 3.5 + 2 * s : 9 + 3 * s, 1, v < 9 ? 1500 : D, tint);
  }
}

/** Writes the noted trees, farthest-seen first; cut[k] is how many indices reach band k and beyond. */
function landTreesOut(mb, cut, z0) {
  var el = sunAt(z0 + 500, SUN_TMP);
  var stretch = clamp(0.42 / Math.tan(Math.max(3, el) * Math.PI / 180), 0.35, 1.5);
  var start = mb.ni;
  var count = new Int32Array(LT_BANDS);
  var i;
  for (i = 0; i < ltN; i++) {
    count[ltB[i]]++;
  }
  var order = new Uint16Array(ltN);
  var at = new Int32Array(LT_BANDS);
  var sum = 0;
  for (var b = LT_BANDS - 1; b >= 0; b--) {
    at[b] = sum;
    sum += count[b];
  }
  for (i = 0; i < ltN; i++) {
    order[at[ltB[i]]++] = i;
  }
  var done = 0;
  for (b = LT_BANDS - 1; b >= 0; b--) {
    for (var k = 0; k < count[b]; k++) {
      if (!mb.room(4, 6)) {
        break;
      }
      var o = order[done + k] * 8;
      var t = ltF[o + 6] * 235;
      landCard(mb, LT_NAMES[ltK[order[done + k]]], ltF[o], ltF[o + 1], ltF[o + 2], ltF[o + 3], ltF[o + 4], ltF[o + 5], t * (0.94 + 0.1 * ltF[o + 6]), t, t * 0.94);
    }
    done += count[b];
    // Shadows are for the near kilometres: they follow the last band that is only drawn there.
    if (b === 2) {
      landShadowsOut(mb, stretch);
    }
    cut[b] = mb.ni - start;
  }
  ltN = 0;
}

function landShadowsOut(mb, stretch) {
  for (var s = 0; s < lShadows.length && mb.room(4, 6); s += 4) {
    var r = lShadows[s + 3];
    var zl = lShadows[s + 2];
    var x = lShadows[s] + r * stretch * 0.75;
    var u = x - rowXAt(zl);
    if (zl < r + 1 || zl > CHUNK - r - 1 || u < 5) {
      continue;
    }
    var y = landY(u, zl);
    var gx = clamp((landY(u + 6, zl) - landY(u - 6, zl)) / 12, -0.6, 0.6);
    var gz = clamp((landY(u, zl + 6) - landY(u, zl - 6)) / 12, -0.6, 0.6);
    var G = rowPAt(zl).grass;
    landShadow(mb, x, y, zl, gx, gz, r * (0.75 + stretch * 0.5), r * 0.72, 1700, G[0] * 190, G[1] * 178, G[2] * 190, s);
  }
  lShadows.length = 0;
}

/** A four-cornered face with a piece of the atlas on it: a, b along the foot, c, d along the top (a-d one side). */
function landFace(mb, a, b, c, d, cell, fu0, fu1, fv0, fv1, col, alpha) {
  if (!mb.room(4, 6)) {
    return;
  }
  var A = ATLAS[cell];
  var ux = b[0] - a[0];
  var uy = b[1] - a[1];
  var uz = b[2] - a[2];
  var vx = d[0] - a[0];
  var vy = d[1] - a[1];
  var vz = d[2] - a[2];
  var nx = uy * vz - uz * vy;
  var ny = uz * vx - ux * vz;
  var nz = ux * vy - uy * vx;
  var su = mb.wu;
  var sv = mb.wv;
  var u0 = au(lerp(A[0], A[2], fu0) + (fu0 < fu1 ? 0.0007 : -0.0007));
  var u1 = au(lerp(A[0], A[2], fu1) - (fu0 < fu1 ? 0.0007 : -0.0007));
  var v0 = au(lerp(A[1], A[3], fv0) + 0.0007);
  var v1 = au(lerp(A[1], A[3], fv1) - 0.0007);
  mb.wu = u0; mb.wv = v1;
  var i = mb.vert(a[0], a[1], a[2], nx, ny, nz, col, alpha);
  mb.wu = u1;
  mb.vert(b[0], b[1], b[2], nx, ny, nz, col, alpha);
  mb.wv = v0;
  mb.vert(c[0], c[1], c[2], nx, ny, nz, col, alpha);
  mb.wu = u0;
  mb.vert(d[0], d[1], d[2], nx, ny, nz, col, alpha);
  mb.tri(i, i + 1, i + 2);
  mb.tri(i, i + 2, i + 3);
  mb.wu = su;
  mb.wv = sv;
}

/**
 * world.js's boxes, beams and decks with a picture on them: while a mesh has a skin ({ cell, w, h }: metres a
 * picture), each flat face is cut into that many pieces, upright faces the right way up.
 */
function landSkin(mb, P, i0, i1, i2, i3, c, a, cx, cy, cz) {
  var K = mb.skin;
  var p = [P.slice(i0 * 3, i0 * 3 + 3), P.slice(i1 * 3, i1 * 3 + 3), P.slice(i2 * 3, i2 * 3 + 3), P.slice(i3 * 3, i3 * 3 + 3)];
  var e0 = Math.abs(p[1][1] - p[0][1]) + Math.abs(p[2][1] - p[3][1]);
  var e1 = Math.abs(p[3][1] - p[0][1]) + Math.abs(p[2][1] - p[1][1]);
  if (e0 > e1) {
    p = [p[1], p[2], p[3], p[0]];
  }
  if (p[0][1] + p[1][1] > p[2][1] + p[3][1]) {
    p = [p[2], p[3], p[0], p[1]];
  }
  // Facing away from the middle of the thing.
  var ux = p[1][0] - p[0][0];
  var uy = p[1][1] - p[0][1];
  var uz = p[1][2] - p[0][2];
  var vx = p[3][0] - p[0][0];
  var vy = p[3][1] - p[0][1];
  var vz = p[3][2] - p[0][2];
  var nx = uy * vz - uz * vy;
  var ny = uz * vx - ux * vz;
  var nz = ux * vy - uy * vx;
  var mx = (p[0][0] + p[2][0]) / 2 - cx;
  var my = (p[0][1] + p[2][1]) / 2 - cy;
  var mz = (p[0][2] + p[2][2]) / 2 - cz;
  if (nx * mx + ny * my + nz * mz < 0) {
    p = [p[1], p[0], p[3], p[2]];
  }
  var lu = Math.sqrt(ux * ux + uy * uy + uz * uz);
  var lv = Math.sqrt(vx * vx + vy * vy + vz * vz);
  var flat = Math.abs(ny) > 0.7 * Math.sqrt(nx * nx + ny * ny + nz * nz);
  var cell = flat && K.top ? K.top : K.cell;
  var nu = clamp(Math.round(lu / K.w), 1, 24);
  var nv = clamp(Math.round(lv / K.h), 1, 24);
  for (var i = 0; i < nu; i++) {
    for (var j = 0; j < nv; j++) {
      var b0 = lerp3(p[0], p[1], i / nu);
      var b1 = lerp3(p[0], p[1], (i + 1) / nu);
      var t0 = lerp3(p[3], p[2], i / nu);
      var t1 = lerp3(p[3], p[2], (i + 1) / nu);
      landFace(mb, lerp3(b0, t0, j / nv), lerp3(b1, t1, j / nv), lerp3(b1, t1, (j + 1) / nv), lerp3(b0, t0, (j + 1) / nv), cell, 0, 1, 0, 1, c, a);
    }
  }
}

/** A house: plaster and windows from the atlas, a roof with eaves, a chimney, its shadow. */
function landHouse(mb, x, y, z, w, d, h, rot, wall, roof, lit, shop) {
  y += landDrop(x, z);
  var cs = Math.cos(rot);
  var sn = Math.sin(rot);
  if (d > w) {
    // Always built with the ridge along its own length.
    var t = w; w = d; d = t;
    t = cs; cs = -sn; sn = t;
  }
  var pick = Math.floor(hash2(Math.floor(x * 7), Math.floor(z * 7)) * 97);
  var barn = wall[0] > 120 && wall[1] < wall[0] * 0.5;
  var front = w > 44 && h > 10 ? 'arches' : barn ? 'barn' : h > 9 ? 'wallC' : pick % 3 ? 'wallA' : 'wallB';
  var side = barn ? 'boards' : 'wallS';
  var rf = roof[0] > roof[2] * 1.35 ? 'tile' : pick & 1 ? 'slate' : 'shake';
  var k = rf === 'tile' ? 1.12 : 1.5;
  var rl = (roof[0] + roof[1] + roof[2]) / 3 * (0.86 + 0.28 * hash2(pick, 5));
  var rc = [Math.min(255, lerp(roof[0], rl, 0.30) * k), Math.min(255, lerp(roof[1], rl, 0.30) * k), Math.min(255, lerp(roof[2], rl, 0.30) * k)];
  var base = y - 2.5;
  var top = y + h;
  var rh = d * (0.30 + 0.12 * (pick % 5) / 4);
  function pt(lx, py, lz) {
    return [x + lx * cs - lz * sn, py, z + lx * sn + lz * cs];
  }
  var hw = w / 2;
  var hd = d / 2;
  var g = y;            // the picture starts at the ground; a plinth goes on down
  var a = [pt(-hw, g, -hd), pt(hw, g, -hd), pt(hw, g, hd), pt(-hw, g, hd)];
  var b = [pt(-hw, top, -hd), pt(hw, top, -hd), pt(hw, top, hd), pt(-hw, top, hd)];
  var e = [pt(-hw, base, -hd), pt(hw, base, -hd), pt(hw, base, hd), pt(-hw, base, hd)];
  for (var f = 0; f < 4; f++) {
    var n = (f + 1) & 3;
    var c = f & 1 ? side : front;
    if (shop && !(f & 1)) {
      // A shop under the flat above it.
      var m0 = lerp3(a[n], b[n], 0.45);
      var m1 = lerp3(a[f], b[f], 0.45);
      landFace(mb, a[n], a[f], m1, m0, 'shop', 0, 1, 0, 1, [250, 246, 238]);
      landFace(mb, m0, m1, b[f], b[n], 'wallB', 0, 1, 0, 1, wall);
    } else {
      var bays = f & 1 ? 1 : Math.max(1, Math.round(w / (barn ? 40 : 16)));
      for (var bay = 0; bay < bays; bay++) {
        landFace(mb, lerp3(a[n], a[f], bay / bays), lerp3(a[n], a[f], (bay + 1) / bays), lerp3(b[n], b[f], (bay + 1) / bays), lerp3(b[n], b[f], bay / bays), c, 0, 1, 0, 1, wall);
      }
    }
    landFace(mb, e[n], e[f], a[f], a[n], 'concrete', 0, 1, 0, 0.5, [170, 164, 152]);
  }
  var ov = 0.7;
  var r0 = pt(-hw - 0.4, top + rh, 0);
  var r1 = pt(hw + 0.4, top + rh, 0);
  var dy = -ov * rh / hd;
  var reps = Math.max(1, Math.round(w / 7));
  for (var q = 0; q < 2; q++) {
    var sg = q ? 1 : -1;
    var p0 = pt(-hw - 0.4, top + dy, sg * (hd + ov));
    var p1 = pt(hw + 0.4, top + dy, sg * (hd + ov));
    for (var m = 0; m < reps; m++) {
      var t0 = m / reps;
      var t1 = (m + 1) / reps;
      var A0 = lerp3(p0, p1, t0);
      var A1 = lerp3(p0, p1, t1);
      var B0 = lerp3(r0, r1, t0);
      var B1 = lerp3(r0, r1, t1);
      if (q) {
        landFace(mb, A0, A1, B1, B0, rf, 0, 1, 0, 1, rc);
      } else {
        landFace(mb, A1, A0, B0, B1, rf, 0, 1, 0, 1, rc);
      }
    }
    // gable
    var gb = q ? [b[2], b[1]] : [b[0], b[3]];
    var gt = pt(q ? hw : -hw, top + rh, 0);
    if (q) {
      tri3(mb, gb[0], gb[1], gt, wall, x, top, z);
    } else {
      tri3(mb, gb[0], gb[1], gt, wall, x, top, z);
    }
  }
  if (!barn && pick % 4) {
    box(mb, x + cs * w * 0.27, top + rh * 0.35, z + sn * w * 0.27, 1.1, 1.1, rh * 0.65 + 1.5, rot, [150, 112, 92]);
  }
  if (lit) {
    var wz = -hd - 0.08;
    var l0 = pt(-w * 0.36, y + h * 0.38, wz);
    var l1 = pt(-w * 0.27, y + h * 0.38, wz);
    var l2 = pt(-w * 0.27, y + h * 0.68, wz);
    var l3 = pt(-w * 0.36, y + h * 0.68, wz);
    landFace(mb, l1, l0, l3, l2, 'white', 0, 1, 0, 1, WINDOW, 40);
  }
  lShadows.push(x, y, z, Math.max(w, d) * 0.62);
}

function lerp3(a, b, t) {
  return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t];
}

/** A strip or a field laid on the ground: quads of one atlas cell each. nu, nz pieces; turn swaps the picture round. */
function landDrape(mb, u0, z0l, du, dz, nu, nz, cell, col, turn, lift, skew) {
  if (!mb.room(nu * nz * 4, nu * nz * 6)) {
    return;
  }
  var A = ATLAS[cell];
  var w = nu + 1;
  var i;
  var j;
  for (i = 0; i <= nz; i++) {
    var fz = i / nz;
    var zl = z0l + dz * fz;
    var rx = rowXAt(zl);
    for (j = 0; j <= nu; j++) {
      var u = u0 + du * (j / nu) * (1 + (skew || 0) * fz) + (skew || 0) * 30 * fz;
      ldX[i * w + j] = rx + u;
      ldY[i * w + j] = landY(u, zl) + lift;
    }
  }
  for (i = 0; i < nz; i++) {
    for (j = 0; j < nu; j++) {
      var at = mb.nv;
      var o = i * w + j;
      var sx = (ldY[o] - ldY[o + 1]) / (ldX[o + 1] - ldX[o]);
      var sz = (ldY[o] - ldY[o + w]) / (dz / nz);
      for (var k = 0; k < 4; k++) {
        var a = k & 1;
        var b = k >> 1;
        mb.wu = au(lerp(A[0] + 0.0008, A[2] - 0.0008, turn ? b : a));
        mb.wv = au(lerp(A[1] + 0.0008, A[3] - 0.0008, turn ? a : b));
        mb.vert(ldX[o + a + b * w], ldY[o + a + b * w], z0l + dz * (i + b) / nz, sx, 1, sz, col);
      }
      mb.tri(at, at + 2, at + 1);
      mb.tri(at + 1, at + 2, at + 3);
    }
  }
  mb.wu = au((ATLAS.white[0] + ATLAS.white[2]) / 2);
  mb.wv = au((ATLAS.white[1] + ATLAS.white[3]) / 2);
}
var ldX = new Float64Array(400);
var ldY = new Float64Array(400);

/** A hedge or a row of vines: noted, and written with the things only drawn near. */
var lHedges = [];
function landHedge(mb, ua, za, ub, zb, H, cell, col) {
  lHedges.push([ua, za, ub, zb, H, cell, col]);
}

function landHedgesOut(mb) {
  for (var i = 0; i < lHedges.length; i++) {
    var h = lHedges[i];
    hedgeForm(mb, h[0], h[1], h[2], h[3], h[4], h[5], h[6]);
  }
  lHedges.length = 0;
}

/** Along the ground, seen from both sides. */
function hedgeForm(mb, ua, za, ub, zb, H, cell, col) {
  var len = Math.sqrt((ub - ua) * (ub - ua) + (zb - za) * (zb - za));
  var n = Math.max(1, Math.round(len / 18));
  for (var i = 0; i < n; i++) {
    var t0 = i / n;
    var t1 = (i + 1) / n;
    var z0 = lerp(za, zb, t0);
    var z1 = lerp(za, zb, t1);
    var u0 = lerp(ua, ub, t0);
    var u1 = lerp(ua, ub, t1);
    var x0 = rowXAt(z0) + u0;
    var x1 = rowXAt(z1) + u1;
    var y0 = landY(u0, z0) - 0.3;
    var y1 = landY(u1, z1) - 0.3;
    var a = [x0, y0, z0];
    var b = [x1, y1, z1];
    var c = [x1, y1 + H, z1];
    var d = [x0, y0 + H, z0];
    landFace(mb, a, b, c, d, cell, 0, 1, 0, 1, col);
    landFace(mb, b, a, d, c, cell, 0, 1, 0, 1, col);
  }
}

var CROPS = ['crop0', 'crop1', 'crop2', 'crop2', 'crop0', 'crop3'];
var HEDGE_COL = [205, 205, 190];

/** The farm quilt: fields between hedges on the gentler ground, their rows turned this way and that. */
function landFarms(mb, z0) {
  var P = rowP[ROWS >> 1];
  var share = P.farms > 0.2 ? 0.66 * P.farms : (P.hill < 170 && P.dry < 0.8 && P.conifer < 0.6 && P.dune < 0.5 ? 0.13 : 0);
  if (share <= 0) {
    return;
  }
  var rng = new Rng(Math.floor(wrapZ(z0) / CHUNK) * 613 + 5);
  var zl = rng.range(10, 60);
  while (zl < CHUNK - 110) {
    var dz = Math.min(rng.range(95, 190), CHUNK - 8 - zl);
    var u = 150 + rng.range(0, 60);
    while (u < 1500) {
      var du = rng.range(85, 170);
      var go = rng.next() < share;
      var cell = CROPS[Math.floor(rng.next() * CROPS.length)];
      var turn = rng.next() < 0.5;
      var skew = rng.range(-0.12, 0.12);
      var t = 205 + rng.next() * 45;
      var hedge = rng.next();
      if (go && okGround(z0, u, zl, 5, 0.30) > -1e8 && okGround(z0, u + du, zl, 5, 0.30) > -1e8 && okGround(z0, u, zl + dz, 5, 0.30) > -1e8
        && okGround(z0, u + du, zl + dz, 5, 0.30) > -1e8 && okGround(z0, u + du / 2, zl + dz / 2, 5, 0.30) > -1e8) {
        landDrape(mb, u, zl, du, dz, Math.round(du / (u < 700 ? 30 : 42)), Math.round(dz / (u < 700 ? 30 : 42)), cell, [t, t, t * 0.97], turn, 0.3, skew);
        landClear(u - 6, u + du + 6, zl, zl + dz);
        if (hedge < 0.75) {
          landHedge(mb, u - 3, zl, u - 3 + skew * 30, zl + dz, 2.6, 'hedge', HEDGE_COL);
        }
        if (hedge > 0.35) {
          landHedge(mb, u, zl - 2, u + du, zl - 2, 2.4, 'hedge', HEDGE_COL);
        }
        for (var k = 0; k < 3; k++) {
          var tz = clamp(zl + dz * rng.next(), 4, CHUNK - 4);
          noteTree(LT_ID[hedge < 0.5 ? 'oak' + k : k ? 'broad' + (k & 1) : 'slim0'], rowXAt(tz) + u - 4, landY(u - 4, tz) - 0.3, tz, 9 + 4 * rng.next(), 1, 3600, 0.95);
        }
      }
      u += du + rng.range(8, 16);
    }
    zl += dz + rng.range(9, 18);
  }
}

/** No wild trees where something has been laid out. */
var lClear = [];
function landClear(u0, u1, za, zb) {
  lClear.push(u0, u1, za, zb);
}

function landIsClear(u, zl) {
  for (var i = 0; i < lClear.length; i += 4) {
    if (u > lClear[i] && u < lClear[i + 1] && zl > lClear[i + 2] && zl < lClear[i + 3]) {
      return true;
    }
  }
  return false;
}

/** A vineyard: striped ground, and the nearer rows standing up. */
function landVines(mb, u0, zl0, w, len, rows) {
  landDrape(mb, u0, zl0, w, len, Math.max(2, Math.round(w / 21)), Math.round(len / 21), 'crop3', [240, 238, 230], false, 0.3, 0);
  for (var i = 0; i < rows; i += 2) {
    landHedge(mb, u0 + (i + 0.5) * w / rows, zl0, u0 + (i + 0.5) * w / rows, zl0 + len, 1.9, 'vine', [225, 225, 205]);
  }
  landClear(u0 - 4, u0 + w + 4, zl0, zl0 + len);
}

var PASTEL = [[1, 1, 1], [1, 0.95, 0.86], [1, 0.90, 0.80], [0.98, 0.86, 0.80], [0.88, 0.94, 0.97], [0.97, 0.95, 0.80], [0.92, 0.96, 0.88]];

/** A town: streets along the coast and across it, houses facing them, shops on the front street, gardens and street trees. */
function landTown(mb, z0, uc, zc, count, radius) {
  var P = rowPAt(zc);
  var rng = new Rng(Math.floor(wrapZ(z0 + zc)) * 31 + 7);
  var wall = col255(P.wall);
  var roof = col255(P.roof);
  var want = Math.min(62, Math.round(count * 2.1));
  var GAP = 64;
  var half = Math.ceil(radius / GAP);
  var riviera = P.palm > 0.3;
  var k;
  var zl;
  var u;
  var made = 0;
  var homes = [];
  function good(uu, zz, slope) {
    return zz > 6 && zz < CHUNK - 6 && okGround(z0, uu, zz, 3, slope) > -1e8;
  }
  // Houses, from the middle outward, each side of the long streets.
  for (var ring = 0; ring <= half && made < want; ring++) {
    for (var sd = -1; sd <= 1; sd += 2) {
      if (ring === 0 && sd > 0) {
        continue;
      }
      u = uc + sd * ring * GAP;
      var far = Math.sqrt(Math.max(0, radius * radius - ring * ring * GAP * GAP)) * 0.92;
      for (var side = -1; side <= 1; side += 2) {
        for (zl = zc - far + rng.range(0, 14); zl < zc + far && made < want; zl += rng.range(16, 27)) {
          if (Math.abs(((zl - zc) % (GAP * 1.9) + GAP * 1.9) % (GAP * 1.9)) < 10) {
            continue;
          }
          if (rng.next() < 0.12 + 0.60 * Math.abs(zl - zc) / radius) {
            // A garden, with a tree.
            var gu = u + side * rng.range(12, 26);
            if (good(gu, zl, 0.45) && rng.next() < 0.8) {
              noteTree(LT_ID[riviera ? (rng.next() < 0.5 ? 'fan0' : 'palm' + (Math.floor(rng.next() * 3))) : rng.next() < 0.6 ? 'broad' + (made & 1) : 'slim' + (made & 1)],
                rowXAt(zl) + gu, landY(gu, zl) - 0.3, zl, riviera ? 12 + 7 * rng.next() : 8 + 4 * rng.next(), 1, 3000, 1);
              landTreeShadow(rowXAt(zl) + gu, 0, zl, 4.5);
            }
            continue;
          }
          var shop = ring === 0 && Math.abs(zl - zc) < 70;
          var d = rng.range(8, 11.5);
          var w = shop ? 15 : rng.range(9, 16);
          var hh = shop ? 9.6 : rng.next() < 0.3 ? rng.range(9.1, 10.4) : rng.range(4.8, 6.4);
          var hu = u + side * (6.5 + d / 2 + (shop ? 0 : rng.range(0.5, 9)));
          if (!good(hu, zl, 0.42)) {
            continue;
          }
          var pc = PASTEL[Math.floor(rng.next() * (P.town > 0.5 ? 7 : 3))];
          var tn = 0.84 + 0.18 * rng.next();
          var wc = [Math.min(255, wall[0] * pc[0] * tn), Math.min(255, wall[1] * pc[1] * tn), Math.min(255, wall[2] * pc[2] * tn)];
          var rk = rng.next();
          var rc = rk < 0.62 ? roof : rk < 0.8 ? [128, 104, 88] : [112, 114, 118];
          var x = rowXAt(zl) + hu;
          var facing = coastDir(zl) + Math.PI / 2 + rng.range(-0.09, 0.09) + (!shop && rng.next() < 0.28 ? Math.PI / 2 : 0);
          landHouse(mb, x, gridAt(hu, zl), zl, w, d, hh, facing, wc, rc, rng.next() < 0.6, shop);
          homes.push(hu, zl);
          made++;
          if (!shop && rng.next() < 0.5) {
            var bu = hu + side * (d / 2 + 7);
            if (good(bu, zl, 0.45)) {
              landHedge(mb, bu, clamp(zl - 8, 2, CHUNK - 2), bu, clamp(zl + 8, 2, CHUNK - 2), 1.8, 'hedge', HEDGE_COL);
            }
          }
        }
      }
    }
  }
  // Streets: lengths of tarmac where someone lives on them and the ground lets them.
  function lived(uu, zz) {
    for (var q = 0; q < homes.length; q += 2) {
      if (Math.abs(homes[q] - uu) < 30 && Math.abs(homes[q + 1] - zz) < 26) {
        return true;
      }
    }
    return false;
  }
  for (var a = -half; a <= half; a++) {
    u = uc + a * GAP;
    for (zl = zc - radius; zl < zc + radius; zl += 20) {
      if (lived(u, zl + 10) && good(u, zl, 0.34) && good(u, zl + 20, 0.34)) {
        landDrape(mb, u - 3.6, zl, 7.2, 20, 1, 1, 'street', [205, 203, 200], false, 0.32, 0);
      }
    }
    var cz = zc + a * GAP * 1.9;
    for (k = -radius; k < radius; k += 20) {
      if (lived(uc + k + 10, cz) && good(uc + k, cz, 0.34) && good(uc + k + 20, cz, 0.34)) {
        landDrape(mb, uc + k, cz - 3.4, 20, 6.8, 1, 1, 'street', [205, 203, 200], true, 0.28, 0);
      }
    }
  }
  landClear(uc - radius, uc + radius, zc - radius * 0.9, zc + radius * 0.9);
}

/** The coast road: tarmac, lines and gravel verges on a low bank, following the skin's own rows. */
function landRoad(mb, z0) {
  var A = ATLAS.road;
  var prev = -1;
  var W = [-6.6, -5.0, 5.0, 6.6];
  for (var r = 0; r <= LNR; r++) {
    var zl = r * LRS;
    var z = z0 + zl;
    var P = paramsAt(z, lP);
    if (P.road <= 0.5 || !mb.room(8, 36)) {
      prev = -1;
      continue;
    }
    var ru = roadU(z, P);
    var x = shoreX(z) + ru;
    var y = roadH(z);
    var dx = (shoreX(z + 5) + roadU(z + 5, P) - x) / 5;
    var l = Math.sqrt(dx * dx + 1);
    var first = -1;
    // One piece of the picture is two rows; its other half comes with the next row.
    var two = r & 1;
    for (var pass = 0; pass < (two || r === 0 || r === LNR ? 1 : 2); pass++) {
      var v = two ? 0.5 : (pass === 0 && r > 0 ? 1 : 0);
      mb.wv = au(lerp(A[1] + 0.0007, A[3] - 0.0007, v));
      var at = mb.nv;
      for (var k = 0; k < 4; k++) {
        mb.wu = au(lerp(A[0] + 0.0007, A[2] - 0.0007, (k === 0 ? 0 : k === 1 ? 0.13 : k === 2 ? 0.87 : 1)));
        mb.vert(x + W[k] / l, y + (k === 1 || k === 2 ? 0.45 : -0.55), zl - W[k] * dx / l, 0, 1, 0, ROAD_TINT);
      }
      if (pass === 0 && prev >= 0) {
        for (k = 0; k < 3; k++) {
          mb.tri(prev + k, at + k, prev + k + 1);
          mb.tri(prev + k + 1, at + k, at + k + 1);
        }
      }
      first = at;
    }
    prev = first;
  }
  mb.wu = au((ATLAS.white[0] + ATLAS.white[2]) / 2);
  mb.wv = au((ATLAS.white[1] + ATLAS.white[3]) / 2);
}
var ROAD_TINT = [232, 226, 218];

/** The sea arch: one band of rock swept over the hole, thick at the feet and flat on top. */
function landArch(x, zl, H, seed) {
  var nu = 18;
  var nv = 10;
  var mb = LM;
  var pts = [];
  var i;
  var j;
  for (i = 0; i <= nu; i++) {
    var t = (i / nu) * 1.24 - 0.12;
    var th = clamp(t, 0, 1) * Math.PI;
    var ex = t < 0 ? -t : t > 1 ? t - 1 : 0;
    var ct = Math.cos(th);
    var st = Math.sin(th);
    var iz = ct * 19;
    var iy = st * 25 - ex * 110;
    var oz = (ct < 0 ? -1 : 1) * Math.pow(Math.abs(ct), 0.55) * 50;
    var oy = Math.pow(st, 0.42) * (H + 3) - ex * 110;
    for (j = 0; j <= nv; j++) {
      var a = ((j % nv) / nv) * Math.PI * 2;
      var q = 0.5 + 0.5 * clamp(Math.cos(a) * 1.35, -1, 1);      // 0 inner .. 1 outer
      var py = lerp(iy, oy, q);
      var pz = lerp(iz, oz, q);
      var wd = Math.sin(a) * (15 + 4 * vnoise(py * 0.13 + seed, seed * 1.7)) * (1 + 0.28 * vnoise(pz * 0.06 + seed, py * 0.07));
      var pn = 1 + 0.10 * vnoise(pz * 0.09 + seed * 3.1, py * 0.12 + a);
      pts.push(x + wd + 3 * vnoise(pz * 0.04, seed), py + (q > 0.6 ? 2.5 * vnoise(pz * 0.09, a + seed) : 0), zl + pz * pn);
    }
  }
  landSweep(mb, pts, nu, nv, landGrassAt(zl), H);
}

/** Skin for a closed band of points: smooth normals, grass where it lies flat and high. */
function landSweep(mb, pts, nu, nv, g, H) {
  var w = nv + 1;
  if (!mb.room((nu + 1) * w, nu * nv * 6)) {
    return;
  }
  var base = mb.nv;
  var i;
  var j;
  for (i = 0; i <= nu; i++) {
    for (j = 0; j <= nv; j++) {
      var o = (i * w + j) * 3;
      var p = (Math.min(nu, i + 1) * w + j) * 3;
      var m = (Math.max(0, i - 1) * w + j) * 3;
      var l = (i * w + (j === 0 ? nv - 1 : j - 1)) * 3;
      var r = (i * w + (j === nv ? 1 : j + 1)) * 3;
      var ux = pts[p] - pts[m];
      var uy = pts[p + 1] - pts[m + 1];
      var uz = pts[p + 2] - pts[m + 2];
      var vx = pts[r] - pts[l];
      var vy = pts[r + 1] - pts[l + 1];
      var vz = pts[r + 2] - pts[l + 2];
      var nx = uy * vz - uz * vy;
      var ny = uz * vx - ux * vz;
      var nz = ux * vy - uy * vx;
      var ln = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
      var top = smooth01((ny / ln - 0.55) / 0.3) * smooth01((pts[o + 1] - H * 0.8) / 5);
      mb.along = clamp(Math.round((pts[o] - pts[0]) * 0.8 / 2), -120, 120);
      mb.ground(pts[o], pts[o + 1], pts[o + 2], nx, ny, nz, g[0], g[1], g[2], ny / ln < -0.3 ? 0.62 : 0.95, 0, 1 - top, 0.4, 0.1);
    }
  }
  for (i = 0; i < nu; i++) {
    for (j = 0; j < nv; j++) {
      var a = base + i * w + j;
      mb.tri(a, a + w, a + 1);
      mb.tri(a + 1, a + w, a + w + 1);
    }
  }
}

/* ---------------- drawing ---------------- */

var landU = { shade: [0, 0, 0.0004, 0], sun: [0, 0, 0], sky: [0, 0, 0], gnd: [0, 0, 0] };
var landR0 = [0, 0, 0, 0, 0];

/**
 * Both programs over the visible kilometres, nearest first. `vis` is filled by the page: chunk, its z
 * offset and its distance. Cards first: in a forest they hide most of the ground, and the ground is the
 * dearer pixel.
 */
function landDraw(gl, list, cam, light, fog, trim, stats, near, mid, bias) {
  var i;
  var ch;
  var L;
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, landTex.props);
  // Low sun: the sky's share is lifted and the lit side let go orange, or the hills turn to one brown.
  var dusk = smooth01((16 - light.el) / 13);
  for (i = 0; i < 3; i++) {
    landU.sun[i] = light.sunCol[i] * (1 + 0.42 * dusk);
    landU.sky[i] = light.sky[i] * (1 + 0.42 * dusk);
    landU.gnd[i] = light.gnd[i] * (1 + 0.70 * dusk);
  }
  var pr = R3.use(R3.progs.props);
  gl.uniformMatrix4fv(pr.u.uVP, false, cam.vp);
  gl.uniform3fv(pr.u.uSunCol, landU.sun);
  gl.uniform3fv(pr.u.uSky, landU.sky);
  gl.uniform3fv(pr.u.uGnd, landU.gnd);
  gl.uniform1f(pr.u.uGlow, light.glow);
  gl.uniform1i(pr.u.uTex, 0);
  var fall = performance.now() * 0.00075;
  gl.uniform1f(pr.u.uFall, (1 - (fall - Math.floor(fall))) * 0.0625);
  fog(pr);
  // What lies on the ground stays above it when the ground is drawn coarsely.
  gl.enable(gl.POLYGON_OFFSET_FILL);
  gl.polygonOffset(-1, -3);
  var G;
  var last = null;
  for (i = 0; i < list.length; i++) {
    ch = list[i];
    L = ch.land;
    if (!ch.visible || !L || !landReady.props) {
      continue;
    }
    G = landGroupOf(ch, cam.z, mid);
    if (G && G === last) {
      continue;
    }
    last = G;
    var d = G ? G.z0 - cam.z : ch.dist;
    var band = clamp(Math.floor(d / (640 * bias)), 0, LT_BANDS - 1);
    var s;
    var e;
    if (G) {
      s = d + 1000 > 5600 * bias ? G.big : 0;
      e = G.cut[band];
    } else {
      // Laid out: small things | houses and road | landmarks | trees, farthest-seen first.
      s = d > 5600 * bias ? L.pBig : d > 1500 * bias ? L.pMid : 0;
      e = L.pTree + L.cut[band];
    }
    if (e <= s) {
      continue;
    }
    gl.uniform3f(pr.u.uOff, -cam.x, -cam.y, G ? d : ch.oz);
    gl.bindBuffer(gl.ARRAY_BUFFER, G ? G.props.vbo : L.props.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, G ? G.props.ibo : L.pidx.ibo);
    landBind(gl, true);
    gl.drawElements(gl.TRIANGLES, e - s, gl.UNSIGNED_SHORT, s * 2);
    stats.draws++;
    stats.tris += (e - s) / 3;
  }
  last = null;
  gl.disable(gl.POLYGON_OFFSET_FILL);
  pr = R3.use(R3.progs.land);
  gl.activeTexture(gl.TEXTURE2);
  gl.bindTexture(gl.TEXTURE_2D, (R3.tex && R3.tex.cloudShade) || landTex.white);
  gl.activeTexture(gl.TEXTURE1);
  gl.bindTexture(gl.TEXTURE_2D, landTex.mac);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, landTex.det);
  gl.uniformMatrix4fv(pr.u.uVP, false, cam.vp);
  gl.uniform3fv(pr.u.uSunCol, landU.sun);
  gl.uniform3fv(pr.u.uSunF, landU.sun);
  gl.uniform3fv(pr.u.uSky, landU.sky);
  gl.uniform3fv(pr.u.uGnd, landU.gnd);
  gl.uniform1i(pr.u.uDet, 0);
  gl.uniform1i(pr.u.uMac, 1);
  gl.uniform1i(pr.u.uCld, 2);
  var sh = light.shade || landU.shade;
  gl.uniform4f(pr.u.uShade, sh[0], sh[1], sh[2], 0);
  gl.uniform1f(pr.u.uShadeK, sh[3]);
  fog(pr);
  for (i = 0; i < list.length; i++) {
    ch = list[i];
    L = ch.land;
    if (!ch.visible || !L) {
      continue;
    }
    G = landGroupOf(ch, cam.z, mid);
    if (G && G === last) {
      continue;
    }
    last = G;
    var st = 0;
    var n;
    if (G) {
      n = G.gn;
    } else if (ch.dist < near) {
      st = trim && ch.oz < 0 ? L.bands[clamp(Math.floor(-ch.oz / 31.25) - 1, 0, 32)] : 0;
      n = L.near - st;
    } else if (ch.dist < mid) {
      st = L.midAt;
      n = L.farAt - st;
    } else {
      st = L.farAt;
      n = L.end - st;
    }
    var S = G || L;
    gl.uniform3f(pr.u.uOff, -cam.x, -cam.y, G ? G.z0 - cam.z : ch.oz);
    gl.uniform1f(pr.u.uLen, G ? 1 / (LGN * CHUNK) : 1 / CHUNK);
    gl.uniform4fv(pr.u.uTile, S.tile);
    gl.uniform4fv(pr.u.uRk0, S.rk0);
    gl.uniform4fv(pr.u.uRk1, S.rk1);
    gl.uniform3fv(pr.u.uSd0, S.sd0);
    gl.uniform3fv(pr.u.uSd1, S.sd1);
    gl.bindBuffer(gl.ARRAY_BUFFER, G ? G.ground.vbo : L.mesh.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, G ? G.ground.ibo : L.gidx.ibo);
    landBind(gl, false);
    gl.drawElements(gl.TRIANGLES, n, gl.UNSIGNED_SHORT, st * 2);
    stats.draws++;
    stats.tris += n / 3;
  }
}

/* ---------------- building a kilometre: called in slices by chunkJob ---------------- */

function landBegin(ch) {
  if (!LM) {
    LM = new LandMesh(30000, 120000);
    PM = new LandMesh(60000, 150000);
    PM.wu = au((ATLAS.white[0] + ATLAS.white[2]) / 2);
    PM.wv = au((ATLAS.white[1] + ATLAS.white[3]) / 2);
  }
  LM.reset();
  PM.reset();
  ltN = 0;
  lShadows.length = 0;
  lBoul.length = 0;
  lClear.length = 0;
  lHedges.length = 0;
  ch.land = null;
}

/** Rock, sand and the texture offsets for the kilometre's two ends. */
function landEnds(z0) {
  var a = landRockAt(z0, landR0).slice(0, 4);
  var b = landRockAt(z0 + CHUNK, landR0).slice(0, 4);
  var s0 = paramsAt(z0, lP).sand.slice();
  var s1 = paramsAt(z0 + CHUNK, lP).sand.slice();
  var f = function (v) { return v - Math.floor(v); };
  return { rk0: a, rk1: b, sd0: s0, sd1: s1, tile: [0, 0, f(z0 * 0.00058), f(z0 * 0.00138)] };
}

var lIdx = null;

/** near: the banded fine skin, boulders, stacks; mid: the same stacks, then every other row; far: coarse, and the stacks again. */
function landGroundIdx(L) {
  if (!lIdx) {
    lIdx = new Uint16Array(100000);
  }
  L.bands = new Int32Array(33);
  var n = landIndex(lIdx, L.bands);
  var big = LM.idx.subarray(0, LM.big);
  lIdx.set(LM.idx.subarray(LM.big, LM.ni), n);
  n += LM.ni - LM.big;
  L.midAt = n;
  lIdx.set(big, n);
  n += LM.big;
  L.near = n;
  n = landLod(lIdx, n, 2, LMIDC);
  L.farAt = n;
  n = landLod(lIdx, n, 4, LFARC);
  lIdx.set(big, n);
  n += LM.big;
  L.end = n;
  L.gidx = R3.uploadIdx(lIdx.subarray(0, n));
}

/** hedges and the small things of the beach | houses | landmarks, fields and the road | trees. */
function landPropIdx(L, roadEnd, markEnd, countryEnd, lifeEnd) {
  var s = PM.idx;
  var out = new Uint16Array(PM.ni);
  out.set(s.subarray(countryEnd, lifeEnd), 0);
  var n = lifeEnd - countryEnd;
  L.pMid = n;
  out.set(s.subarray(markEnd, countryEnd), n);
  n += countryEnd - markEnd;
  L.pBig = n;
  out.set(s.subarray(0, markEnd), n);
  n += markEnd;
  L.pTree = n;
  out.set(s.subarray(lifeEnd, PM.ni), n);
  L.pidx = R3.uploadIdx(out);
  L.list = out;
}

/* ---------------- far off, three kilometres go in one draw ---------------- */

var LGN = 3;
var landGroups = {};      // by number: { parts } until all three are built, then the buffers
var lgMap = null;
var lgStamp = 0;

/** The vertices an index list uses, and the list renumbered to them. */
function landPack(mesh, idx, from, to, dz) {
  if (!lgMap) {
    lgMap = { at: new Int32Array(65536), by: new Int32Array(65536) };
  }
  lgStamp++;
  var src = new Int32Array(mesh.f.buffer, 0, mesh.nv * 6);
  var out = new Int32Array(Math.min(mesh.nv, to - from) * 6);
  var ix = new Uint16Array(to - from);
  var n = 0;
  for (var i = from; i < to; i++) {
    var v = idx[i];
    if (lgMap.by[v] !== lgStamp) {
      lgMap.by[v] = lgStamp;
      lgMap.at[v] = n;
      var a = v * 6;
      var b = n * 6;
      out[b] = src[a]; out[b + 1] = src[a + 1]; out[b + 2] = src[a + 2];
      out[b + 3] = src[a + 3]; out[b + 4] = src[a + 4]; out[b + 5] = src[a + 5];
      n++;
    }
    ix[i - from] = lgMap.at[v];
  }
  var f = new Float32Array(out.buffer, 0, n * 6);
  for (i = 2; i < f.length; i += 6) {
    f[i] += dz;
  }
  return { v: out.subarray(0, n * 6), i: ix, n: n };
}

/** Called while the builders still hold this kilometre: keeps what a far view of it needs. */
function landGroupAdd(ch, L) {
  var km = Math.round(ch.z0 / CHUNK);
  var no = Math.floor(km / LGN);
  var k = km - no * LGN;
  var G = landGroups[no];
  if (!G || G.vbo) {
    if (G) {
      landGroupFree(no);
    }
    G = landGroups[no] = { parts: [], z0: no * LGN * CHUNK };
  }
  G.parts[k] = {
    L: L,
    g: landPack(LM, lIdx, L.farAt, L.end, k * CHUNK),
    p: landPack(PM, L.list, L.pMid, L.pTree + L.cut[3], k * CHUNK)
  };
  L.list = null;
  return G.parts[0] && G.parts[1] && G.parts[2] ? G : null;
}

function landJoin(gl, G, key, idx, n) {
  var len = 0;
  var k;
  for (k = 0; k < LGN; k++) {
    len += G.parts[k][key].v.length;
  }
  var all = new Int32Array(len);
  len = 0;
  for (k = 0; k < LGN; k++) {
    all.set(G.parts[k][key].v, len);
    len += G.parts[k][key].v.length;
  }
  var vbo = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, all, gl.STATIC_DRAW);
  return { vbo: vbo, ibo: R3.uploadIdx(idx.subarray(0, n)).ibo };
}

/** Ground of the three; then houses | landmarks and road | trees, farthest-seen first, of the three. */
function landGroupBuild(G) {
  var gl = R3.gl;
  var n = 0;
  var k;
  var base = [0, 0, 0];
  var P = G.parts;
  var add = function (part, from, to, off) {
    for (var i = from; i < to; i++) {
      lIdx[n++] = part.i[i] + off;
    }
  };
  for (k = 0; k < LGN; k++) {
    base[k] = k ? base[k - 1] + P[k - 1].g.n : 0;
    add(P[k].g, 0, P[k].g.i.length, base[k]);
  }
  G.ground = landJoin(gl, G, 'g', lIdx, n);
  G.gn = n;
  n = 0;
  var most = 0;
  for (k = 0; k < LGN; k++) {
    base[k] = k ? base[k - 1] + P[k - 1].p.n : 0;
    most += P[k].p.n;
  }
  if (most > 65000) {
    G.parts = [];
    return;
  }
  for (k = 0; k < LGN; k++) {
    add(P[k].p, 0, P[k].L.pBig - P[k].L.pMid, base[k]);
  }
  G.big = n;
  for (k = 0; k < LGN; k++) {
    add(P[k].p, P[k].L.pBig - P[k].L.pMid, P[k].L.pTree - P[k].L.pMid, base[k]);
  }
  G.cut = new Int32Array(LT_BANDS);
  var had = [0, 0, 0];
  for (var b = LT_BANDS - 1; b >= 3; b--) {
    for (k = 0; k < LGN; k++) {
      var L = P[k].L;
      var to = L.cut[Math.min(LT_BANDS - 1, Math.floor(b + k * CHUNK / 640))];
      add(P[k].p, L.pTree - L.pMid + had[k], L.pTree - L.pMid + to, base[k]);
      had[k] = to;
    }
    G.cut[b] = n;
  }
  for (b = 2; b >= 0; b--) {
    G.cut[b] = n;
  }
  G.props = landJoin(gl, G, 'p', lIdx, n);
  var A = P[0].L;
  var B = P[2].L;
  G.tile = A.tile;
  G.rk0 = A.rk0;
  G.rk1 = B.rk1;
  G.sd0 = A.sd0;
  G.sd1 = B.sd1;
  G.vbo = true;
  G.parts = [];
}

function landGroupFree(no) {
  var G = landGroups[no];
  if (G) {
    if (G.ground) {
      R3.free(G.ground);
    }
    if (G.props) {
      R3.free(G.props);
    }
    delete landGroups[no];
  }
}

/** The group that stands in for this kilometre from here, if there is one and its first is far enough for the coarse skin. */
function landGroupOf(ch, camZ, mid) {
  var G = landGroups[Math.floor(Math.round(ch.z0 / CHUNK) / LGN)];
  return G && G.vbo && G.z0 - camZ >= Math.max(2000, mid * 0.7) ? G : null;
}

function landFree(c) {
  landGroupFree(Math.floor(Math.round(c.z0 / CHUNK) / LGN));
  if (c.land) {
    R3.free(c.land.mesh);
    R3.free(c.land.gidx);
    R3.free(c.land.props);
    R3.free(c.land.pidx);
    c.land = null;
  }
}
