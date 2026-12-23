'use strict';

/**
 * RACE's pictures, shaders and mesh builders (from river/art.js). The detail textures, clouds, ripples and
 * masonry are COAST FLIGHT's, the plants RIVER's; the crowd, flags and cloth are this game's own (texfolk.js, painted by
 * tools/scene/race/gen_folk.py). Everything is drawn relative to the camera.
 *
 * Every program that also draws into the mirror (the water's reflection) has `uFlat`: the height of the
 * water from the camera, under which a vertex is lifted, so nothing below the surface shows in it.
 */
var Tex = {};            // name -> texture, a flat stand-in until the picture has been decoded
var texLeft = 0;         // pictures still being decoded
var P = {};              // programs

/* ---------------- textures ---------------- */

function flatTex(r, g, b, a) {
  var t = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([r, g, b, a]));
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
  return t;
}

function wrapTex(s, t, min) {
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, min);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, s);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, t);
}

/** opt: chain (the picture holds its own mip levels), rgb, pack (four greys in one), clamp, s4 (4 bits a channel). */
function loadTex(name, src, opt) {
  var ctx = gl;
  texLeft++;
  var im = new Image();
  im.onload = function () {
    if (ctx !== gl || gl.isContextLost()) {
      return;
    }
    texLeft--;
    var old = Tex[name];
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
    gl.activeTexture(gl.TEXTURE0);
    if (opt.pack) {
      Tex[name] = packed(im);
    } else {
      var t = Tex[name] = gl.createTexture();
      var fmt = opt.rgb ? gl.RGB : gl.RGBA;
      gl.bindTexture(gl.TEXTURE_2D, t);
      if (opt.chain) {
        var n = im.height;
        for (var l = 0, s = n, y = 0; s >= 1; l++, s >>= 1) {
          var c = document.createElement('canvas');
          c.width = c.height = s;
          c.getContext('2d').drawImage(im, l ? n : 0, l ? y : 0, s, s, 0, 0, s, s);
          gl.texImage2D(gl.TEXTURE_2D, l, fmt, fmt, gl.UNSIGNED_BYTE, c);
          y += l ? s : 0;
        }
      } else {
        gl.texImage2D(gl.TEXTURE_2D, 0, fmt, fmt, opt.s4 ? gl.UNSIGNED_SHORT_4_4_4_4 : gl.UNSIGNED_BYTE, im);
        gl.generateMipmap(gl.TEXTURE_2D);
      }
      wrapTex(opt.clamp ? gl.CLAMP_TO_EDGE : gl.REPEAT, opt.clamp || opt.clampT ? gl.CLAMP_TO_EDGE : gl.REPEAT, opt.min || gl.LINEAR_MIPMAP_NEAREST);
    }
    if (old) {
      gl.deleteTexture(old);
    }
  };
  im.onerror = function () {
    texLeft--;
    report('texture', name + ' would not decode');
  };
  im.src = src;
}

/** Four grey quadrants into the four channels of one repeating texture, by the GPU (from land.js). */
function packed(im) {
  var n = im.width >> 1;
  var src = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, src);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.LUMINANCE, gl.LUMINANCE, gl.UNSIGNED_BYTE, im);
  wrapTex(gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  var t = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, t);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, n, n, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
  wrapTex(gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR);
  var fb = gl.createFramebuffer();
  gl.bindFramebuffer(gl.FRAMEBUFFER, fb);
  gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t, 0);
  var pr = R3.program('attribute vec2 aXZ;\nvarying vec2 vUV;\nvoid main() { vUV = aXZ * 0.25 + 0.25; gl_Position = vec4(aXZ, 0.0, 1.0); }\n',
    FS_HP + 'uniform sampler2D uTex;\nvarying HP vec2 vUV;\nvoid main() { gl_FragColor = vec4(texture2D(uTex, vUV).r, '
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
  wrapTex(gl.REPEAT, gl.REPEAT, gl.LINEAR_MIPMAP_NEAREST);
  return t;
}

/** Bring in a picture that only some months need. */
function needScript(file, then) {
  var s = document.createElement('script');
  s.src = file;
  s.onload = then;
  s.onerror = function () {
    texLeft--;
    report('texture', file + ' would not load');
  };
  texLeft++;
  document.head.appendChild(s);
}

/* ---------------- shaders ---------------- */

var FS_HP = '#ifdef GL_FRAGMENT_PRECISION_HIGH\n#define HP highp\n#else\n#define HP mediump\n#endif\nprecision mediump float;\n';
var VS_HP = '#define HP highp\n';
var FLAT = 'uniform float uFlat;\n';
var LIGHT_U = 'uniform vec3 uSunCol;\nuniform vec3 uSky;\nuniform vec3 uGnd;\n';

/* The ground: grass, scrub, gravel, bare earth and rock from two tiling pictures, and snow lying on what faces up. */
function groundVS() {
  return VS_HP + 'attribute vec3 aPos;\nattribute vec4 aNor;\nattribute vec4 aCol;\nattribute vec4 aMat;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec4 uTile;\nuniform float uDet;\nuniform vec4 uSnow;\nuniform vec4 uShade;\nuniform vec2 uAlong;\n' + LIGHT_U + FLAT + R3.FOG_GLSL
    + 'varying HP vec4 vUV;\nvarying HP vec4 vSd;\nvarying vec4 vLit;\nvarying vec4 vCol;\nvarying vec4 vMat;\nvarying vec4 vFog;\nvarying vec2 vSn;\n'
    + 'void main() {\n  vec3 p = aPos + uOff;\n  p.y = max(p.y, uFlat);\n  gl_Position = uVP * vec4(p, 1.0);\n'
    + '  vec3 n = normalize(aNor.xyz);\n'
    + '  vUV = vec4(aPos.xz * uDet + uTile.xy, dot(aPos.xz, vec2(0.0113, 0.0048)) + uTile.z, dot(aPos.xz, vec2(-0.0048, 0.0113)) + uTile.w);\n'
    // A face is read from the side: along it, and up, the beds dipping a little.
    + '  vSd = vec4(dot(aPos.xz, vec2(-n.z, n.x) / max(length(n.xz), 0.05)) * uDet * 0.58, aPos.y * uDet * 0.74 + 0.05 * sin(aPos.x * 0.09 + aPos.z * 0.07), p.xz * uShade.z + uShade.xy);\n'
    + '  if (uAlong.x != 0.0 || uAlong.y != 0.0) { vSd.x = dot(aPos.xz, uAlong) * uDet * 0.58; }\n'
    // (A boulder has no one side to read along: its picture is laid across it aslant.)
    + '  if (uDet > 0.5) { vSd.xy = vec2(dot(aPos.xz, vec2(0.8, 0.6)), aPos.y * 1.2 + dot(aPos.xz, vec2(-0.45, 0.6))) * 0.42; }\n'
    + '  float lam = max((dot(n, uSun) + 0.34) / 1.34, 0.0);\n'
    + '  vLit = vec4(mix(uGnd, uSky, n.y * 0.5 + 0.5) * 1.22, lam);\n  vCol = aCol;\n  vMat = aMat;\n'
    + '  vSn = vec2(uSnow.x * smoothstep(0.42, 0.80, n.y), max(aNor.w, 0.0));\n'
    + '  vec3 v = p / max(length(p), 0.01);\n  vFog = vec4(fogCol(v), fogAmt(p));\n}\n';
}
var GROUND_FS = FS_HP
  + 'uniform sampler2D uDetT;\nuniform sampler2D uMac;\nuniform sampler2D uCld;\nuniform vec3 uSunF;\nuniform vec3 fRock;\nuniform vec3 fGrav;\nuniform vec4 fSn;\nuniform float fShade;\nuniform float fLump;\n'
  + 'varying HP vec4 vUV;\nvarying HP vec4 vSd;\nvarying vec4 vLit;\nvarying vec4 vCol;\nvarying vec4 vMat;\nvarying vec4 vFog;\nvarying vec2 vSn;\n'
  + 'void main() {\n  vec4 m = texture2D(uMac, vUV.zw);\n'
  + '  float edge = vMat.y + (0.5 - m.r) * 0.50;\n  bool side = edge > 0.5;\n'
  + '  vec4 d = texture2D(uDetT, side ? vSd.xy : vUV.xy, -0.5);\n  vec3 c;\n'
  + '  if (side) {\n    float rl = mix(d.b, d.a, m.b);\n'
  // A boulder is one lump, not beds: pitted all over, its cracks faint.
  + '    rl = mix(rl, 0.30 + 0.16 * (d.a + d.b) + 0.42 * (texture2D(uDetT, vSd.yx * 1.9 + 0.3).r - 0.25), fLump);\n    c = mix(fRock, vCol.rgb, 0.25) * (0.24 + 1.40 * rl) * (0.72 + 0.56 * m.b);\n'
  + '  } else {\n'
  + '    float sc = smoothstep(0.36, 0.64, vMat.z + (m.r - 0.5) * 0.95 + (d.g - 0.44) * 0.35);\n'
  + '    vec3 g = vCol.rgb * mix(vec3(0.90, 1.0, 0.92), vec3(1.10, 1.0, 0.86), m.b) * (0.50 + 0.98 * d.r);\n'
  + '    vec3 s = (vCol.rgb * vec3(0.60, 0.64, 0.56) + vec3(0.004, 0.008, 0.010)) * (0.28 + 1.55 * d.g);\n    c = mix(g, s, sc);\n'
  + '    float b = smoothstep(0.40, 0.70, vMat.w + m.g * 0.5 + (d.r - 0.5) * 0.3 - sc * 0.2);\n    c = mix(c, fRock * vec3(0.92, 0.80, 0.66) * (0.50 + 0.80 * d.r), b);\n'
  + '    c = mix(c, fGrav * (0.42 + 1.15 * d.a), smoothstep(0.34, 0.66, vMat.x + (d.r - 0.5) * 0.45 + (0.5 - m.r) * 0.4));\n  }\n'
  // Snow: whole on the flat, broken by stones and tussocks where it is thin.
  + '  float sn = clamp((vSn.x * 1.5 - 0.42 + (d.r - 0.45) * fSn.w + (m.r - 0.5) * 0.7 - vMat.x * 0.35) * 4.0, 0.0, 1.0);\n'
  + '  c = mix(c, fSn.rgb * (0.80 + 0.30 * d.r + 0.10 * m.b), sn);\n'
  + '  c *= 1.0 - 0.55 * vSn.y;\n'
  + '  float sh = mix(1.0, texture2D(uCld, vSd.zw).r, fShade);\n'
  + '  vec3 l = vLit.rgb * vCol.a + uSunF * (vLit.a * sh * vCol.a);\n'
  + '  gl_FragColor = vec4(mix(c * l, vFog.rgb, vFog.a), 1.0);\n}\n';

/*
 * Plants: painted cards. aS = half width and height of the corner (1/128 m); aE = sway, how far it is seen
 * (8 m steps), 0 turns to the camera / 1 stands as built (then aS.x runs along aE.w's direction), direction.
 * The leaf picture is grey where the page may colour it and brown where it is wood.
 */
function plantVS() {
  return VS_HP + 'attribute vec3 aPos;\nattribute vec2 aS;\nattribute vec4 aCol;\nattribute vec2 aUV;\nattribute vec4 aE;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec4 uWind;\nuniform float uSeen;\nuniform vec3 uBack;\n' + LIGHT_U + FLAT + R3.FOG_GLSL
    + 'varying HP vec3 vUV;\nvarying vec3 vLit;\nvarying vec3 vTint;\nvarying vec4 vFog;\nvarying vec4 vRim;\n'
    + 'void main() {\n  vec3 p = aPos + uOff;\n  float d = length(p);\n  vec2 f = p.xz / max(length(p.xz), 0.01);\n'
    + '  float hw = aS.x * 0.0078125;\n  float h = aS.y * 0.0078125;\n  float D = aE.y * 8.0 * uSeen;\n'
    + '  vec2 r = vec2(-f.y, f.x);\n  if (aE.z > 0.5) { float a = aE.w * 0.024639942; r = vec2(cos(a), sin(a)); }\n'
    + '  float sw = sin(uWind.x + aPos.x * 0.31 + aPos.z * 0.23) + 0.5 * sin(uWind.y + aPos.x * 0.7);\n'
    + '  p.xz += r * (hw + sw * aE.x * 0.0039 * uWind.z * max(h, 0.0));\n  p.y += h;\n  p.y = max(p.y, uFlat);\n'
    + '  float sd = dot(r, uSun.xz) * sign(hw);\n  float back = dot(f, uSun.xz);\n'
    // Full light from in front, a warm rim of light through the leaves from behind, the sunny side brighter.
    + '  vec3 l = uSunCol * (0.60 - 0.22 * back + 0.24 * sd + 0.10 * uSun.y) + mix(uGnd, uSky, 0.72);\n'
    + '  l *= 0.62 + 0.38 * clamp(h * 0.30 + 0.12, 0.0, 1.0);\n'
    + '  vLit = l;\n  vTint = aCol.rgb * 2.0;\n'
    + '  float cut = mix(0.52, 0.22, clamp(d * 0.007, 0.0, 1.0)) + 0.8 * clamp((d - 0.84 * D) / (0.16 * D + 0.5), 0.0, 1.0);\n'
    + '  vUV = vec3(aUV, cut);\n  gl_Position = uVP * vec4(p, 1.0);\n'
    + '  vFog = vec4(fogCol(p / max(d, 0.01)), fogAmt(p));\n'
    // What stands behind a tree above the skyline is sky: its outermost leaves take on some of that, which does for a soft edge.
    + '  float up = p.y / max(d, 0.01);\n  vRim = vec4(mix(vFog.rgb, uBack, smoothstep(0.03, 0.40, up)), smoothstep(0.03, 0.10, up));\n}\n';
}
var PLANT_FS = '#extension GL_OES_standard_derivatives : enable\n' + FS_HP + 'uniform sampler2D uTex;\nvarying HP vec3 vUV;\nvarying vec3 vLit;\nvarying vec3 vTint;\nvarying vec4 vFog;\nvarying vec4 vRim;\n'
  + 'void main() {\n  vec4 t = texture2D(uTex, vUV.xy, -0.6);\n  float in1 = t.a - vUV.z;\n'
  + '#ifdef GL_OES_standard_derivatives\n  float cov = clamp(in1 / max(fwidth(t.a), 0.03) + 0.5, 0.0, 1.0);\n#else\n  float cov = clamp(in1 * 5.0 + 0.5, 0.0, 1.0);\n#endif\n'
  + '  if (cov < mix(0.5, 0.15, vRim.a)) discard;\n'
  + '  float wood = clamp((abs(t.r - t.b) - 0.05) * 10.0, 0.0, 1.0);\n'
  + '  vec3 c = t.rgb * (1.62 - 0.62 * t.rgb) * mix(vTint, vec3(1.0), wood) * vLit;\n'
  // Close to, a trunk has plates of bark on it.
  + '#ifdef GL_OES_standard_derivatives\n  HP vec2 q = vUV.xy;\n  float near = clamp(1.5 - fwidth(q.x) * 1500.0, 0.0, 1.0) * wood;\n'
  + '  c *= 1.0 + near * (0.15 * sin(q.x * 1500.0 + 2.4 * sin(q.y * 170.0) + 1.3 * sin(q.y * 460.0)) + 0.11 * sin(q.y * 690.0 + 3.1 * sin(q.x * 810.0 + q.y * 90.0)) - 0.08);\n#endif\n'
  + '  c = mix(c, vFog.rgb, vFog.a);\n  gl_FragColor = vec4(mix(c, vRim.rgb, vRim.a * (1.0 - cov)), 1.0);\n}\n';

/* Things built of planks, stone, cloth and paint; also the shells and their crews.
 * aNor.w: 0 dull; up to 0.5 how much it shines; 1 a thing painted on a card that keeps its own light. */
function solidVS() {
  return VS_HP + 'attribute vec3 aPos;\nattribute vec4 aNor;\nattribute vec4 aCol;\nattribute vec2 aUV;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform float uGlow;\n' + LIGHT_U + FLAT + R3.FOG_GLSL
    + 'varying vec3 vLit;\nvarying vec4 vFog;\nvarying HP vec3 vUV;\n'
    + 'void main() {\n  vec3 p = aPos + uOff;\n  float d = length(p);\n  vec3 n = normalize(aNor.xyz + vec3(0.0, 0.0001, 0.0));\n'
    + '  vec3 l = aCol.rgb * (uSunCol * max((dot(n, uSun) + 0.10) / 1.10, 0.0) + mix(uGnd, uSky, n.y * 0.5 + 0.5) * 1.3);\n'
    + '  if (aNor.w > 0.75) { l = aCol.rgb * (uSunCol * (0.62 - 0.20 * dot(p.xz, uSun.xz) / max(d, 0.1)) + mix(uGnd, uSky, 0.75)); }\n'
    // A thing that glows (alpha under 1): dark glass by day, its own light after dusk.
    + '  l = mix(l, aCol.rgb * (0.22 + 1.28 * uGlow), 1.0 - aCol.a);\n'
    + '  vLit = l;\n  vUV = vec3(aUV, p.y - uFlat);\n'
    + '  gl_Position = uVP * vec4(p, 1.0);\n  vFog = vec4(fogCol(p / max(d, 0.01)), fogAmt(p));\n'
    // Varnish: the sky in it at a low angle, and the sun.
    + '  if (aNor.w > 0.04 && aNor.w < 0.7) {\n    float gls = aNor.w * 2.0;\n    vec3 v = p / max(d, 0.01);\n    float e = 1.0 - max(-dot(v, n), 0.0);\n    float s = max(dot(reflect(v, n), uSun), 0.0);\n    s *= s;\n    s *= s;\n    s *= s * s;\n'
    + '    vec4 sh = vec4(mix(uSky * 1.25, uSunCol * 1.3 + 0.1, s), clamp(gls * (0.05 + 0.55 * e * e * e * e + 0.75 * s), 0.0, 0.8));\n    vFog = vec4(mix(sh.rgb, vFog.rgb, vFog.a), sh.a + vFog.a * (1.0 - sh.a));\n  }\n}\n';
}
var SOLID_FS = FS_HP + 'uniform sampler2D uTex;\nuniform float uCut;\nvarying vec3 vLit;\nvarying vec4 vFog;\nvarying HP vec3 vUV;\n'
  + 'void main() {\n  vec4 t = texture2D(uTex, vUV.xy, -0.5);\n  if (t.a < uCut || vUV.z < 0.0) discard;\n  gl_FragColor = vec4(mix(t.rgb * vLit, vFog.rgb, vFog.a), 1.0);\n}\n';

/*
 * People, cloth and flags, all from the folk sheet, moving by themselves. aNor.w: 0 cloth (aNor.xyz its normal); 0.25 someone who
 * turns to the camera (aNor.xy the corner, aNor.z a number of their own); 0.5 a row in a stand; 0.75 a flag (aCol.a: how far from its pole).
 * uJoy: 0 watching .. 1 on their feet, arms up. In the sheet each of them is there three times side by side: watching, clapping, arms up.
 */
function folkVS() {
  return VS_HP + 'attribute vec3 aPos;\nattribute vec4 aNor;\nattribute vec4 aCol;\nattribute vec2 aUV;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec4 uJoy;\n' + LIGHT_U + FLAT + R3.FOG_GLSL
    + 'varying vec3 vLit;\nvarying vec4 vFog;\nvarying HP vec3 vUV;\n'
    + 'void main() {\n  vec3 p = aPos + uOff;\n  float k = aNor.w;\n  vec2 uv = aUV;\n  vec3 l;\n  vec3 amb = mix(uGnd, uSky, 0.72);\n'
    + '  if (k < 0.1) {\n    vec3 n = normalize(aNor.xyz);\n    float s = dot(n, uSun);\n'
    // Cloth lets the sun through.
    + '    l = aCol.rgb * (uSunCol * max(max(s, 0.0), 0.42 * max(-s, 0.0) + 0.10) + mix(uGnd, uSky, n.y * 0.5 + 0.5) * 1.15);\n'
    + '  } else if (k > 0.65) {\n    float a = aCol.a;\n    float w = sin(uJoy.y * 6.2 - a * 7.0 + aPos.x * 0.7 + aPos.z);\n'
    + '    p.xz += aNor.xz * w * a * 0.30;\n    p.y -= a * a * (0.22 + 0.10 * w);\n    float s = abs(dot(normalize(aNor.xyz + vec3(aNor.z, 0.0, -aNor.x) * cos(uJoy.y * 6.2 - a * 7.0) * 0.5), uSun));\n'
    + '    l = aCol.rgb * (uSunCol * (0.30 + 0.62 * s) + amb);\n'
    + '  } else {\n    float ph = aNor.z * 0.5 + 0.5;\n'
    // Each has a moment of their own at which they join in; then they clap or jump, in their own time.
    + '    float e = clamp((uJoy.x * 1.35 - ph * 0.9 + 0.12) * 4.0, 0.0, 1.0);\n    float t = uJoy.y * (1.5 + 0.7 * ph) + ph * 37.0;\n    float beat = fract(t);\n'
    + '    float up = step(0.35, fract(t * 0.19 + ph * 5.0)) * step(0.55, e);\n    float clap = step(0.10 + 0.0 * beat, e) * step(0.5, fract(t * 1.35));\n'
    + '    float d0 = length(p);\n    vec2 f = p.xz / max(length(p.xz), 0.01);\n'
    + '    if (k < 0.35) {\n      p.xz += vec2(-f.y, f.x) * (aNor.x * 1.2 + (aNor.y > 0.1 ? 0.03 * sin(t * 2.1) : 0.0));\n      p.y += aNor.y * 2.4 + up * abs(sin(t * 5.2)) * 0.17;\n      uv.x += (up > 0.5 ? 2.0 : clap) * 0.046875;\n'
    + '    } else {\n      p.y += up * 0.10 * abs(sin(t * 4.6));\n      uv.x += up * 0.498046875;\n    }\n'
    // A white shirt in low sun is still a white shirt to the eye: some of the sun's colour is left out.
    + '    vec3 sc = mix(uSunCol, vec3(dot(uSunCol, vec3(0.36, 0.44, 0.20))), 0.55);\n    l = aCol.rgb * (sc * (0.66 - 0.26 * dot(f, uSun.xz)) + amb * 1.05);\n  }\n'
    + '  vLit = l;\n  vUV = vec3(uv, p.y - uFlat);\n  gl_Position = uVP * vec4(p, 1.0);\n  vFog = vec4(fogCol(p / max(length(p), 0.01)), fogAmt(p));\n}\n';
}

/* ---------------- builders ---------------- */

/** 28 bytes: position, then sixteen bytes that `ground`, `plant` and `solid` each lay out their own way. */
function RMesh(maxV, maxI) {
  this.buf = new ArrayBuffer(maxV * 28);
  this.f = new Float32Array(this.buf);
  this.b = new Int8Array(this.buf);
  this.u = new Uint8Array(this.buf);
  this.h = new Int16Array(this.buf);
  this.w = new Uint16Array(this.buf);
  this.idx = new Uint16Array(maxI);
  this.maxV = maxV;
  this.maxI = maxI;
  this.nv = 0;
  this.ni = 0;
}
RMesh.prototype.reset = function () { this.nv = this.ni = 0; };
RMesh.prototype.room = function (v, i) { return this.nv + v <= this.maxV && this.ni + i <= this.maxI; };
RMesh.prototype.quad = function (a, b, c, d) {
  var x = this.idx;
  var n = this.ni;
  x[n] = a; x[n + 1] = b; x[n + 2] = c; x[n + 3] = a; x[n + 4] = c; x[n + 5] = d;
  this.ni = n + 6;
};
RMesh.prototype.tri = function (a, b, c) {
  var x = this.idx;
  x[this.ni++] = a; x[this.ni++] = b; x[this.ni++] = c;
};
function b8(v) { return v <= 0 ? 0 : v >= 1 ? 255 : v * 255; }
/** normal, wet; colour, light; gravel, rock, scrub, bare. */
RMesh.prototype.ground = function (x, y, z, nx, ny, nz, wet, r, g, b, ao, grav, rock, scrub, bare) {
  var i = this.nv++;
  var o = i * 7;
  var k = i * 28 + 12;
  this.f[o] = x; this.f[o + 1] = y; this.f[o + 2] = z;
  this.b[k] = nx * 127; this.b[k + 1] = ny * 127; this.b[k + 2] = nz * 127; this.b[k + 3] = wet * 127;
  this.u[k + 4] = b8(r); this.u[k + 5] = b8(g); this.u[k + 6] = b8(b); this.u[k + 7] = b8(ao);
  this.u[k + 8] = b8(grav); this.u[k + 9] = b8(rock); this.u[k + 10] = b8(scrub); this.u[k + 11] = b8(bare);
  return i;
};
RMesh.prototype.plant = function (x, y, z, sx, sy, r, g, b, u, v, sway, seen, kind, turn) {
  var i = this.nv++;
  var o = i * 7;
  var k = i * 28 + 12;
  this.f[o] = x; this.f[o + 1] = y; this.f[o + 2] = z;
  this.h[k >> 1] = sx * 128; this.h[(k >> 1) + 1] = sy * 128;
  this.u[k + 4] = b8(r * 0.5); this.u[k + 5] = b8(g * 0.5); this.u[k + 6] = b8(b * 0.5); this.u[k + 7] = 255;
  this.w[(k + 8) >> 1] = u * 65535; this.w[(k + 10) >> 1] = v * 65535;
  this.u[k + 12] = b8(sway); this.u[k + 13] = Math.min(255, seen / 8); this.u[k + 14] = kind; this.u[k + 15] = turn;
  return i;
};
RMesh.prototype.solid = function (x, y, z, nx, ny, nz, kind, r, g, b, a, u, v) {
  var i = this.nv++;
  var o = i * 7;
  var k = i * 28 + 12;
  this.f[o] = x; this.f[o + 1] = y; this.f[o + 2] = z;
  this.b[k] = nx * 127; this.b[k + 1] = ny * 127; this.b[k + 2] = nz * 127; this.b[k + 3] = kind * 127;
  this.u[k + 4] = r; this.u[k + 5] = g; this.u[k + 6] = b; this.u[k + 7] = a;
  this.w[(k + 8) >> 1] = u * 65535; this.w[(k + 10) >> 1] = v * 65535;
  return i;
};
/** On the card. The arrays stay for the next user. */
RMesh.prototype.upload = function (old, how) {
  var m = old || { vbo: gl.createBuffer(), ibo: gl.createBuffer(), n: 0 };
  gl.bindBuffer(gl.ARRAY_BUFFER, m.vbo);
  gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(this.buf, 0, this.nv * 28), how || gl.STATIC_DRAW);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, m.ibo);
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(this.idx.buffer, 0, this.ni), how || gl.STATIC_DRAW);
  m.n = this.ni;
  return m;
};
/** The ball round everything in it: [x, y, z, radius]. */
RMesh.prototype.ball = function () {
  var f = this.f;
  var lo = [1e9, 1e9, 1e9];
  var hi = [-1e9, -1e9, -1e9];
  for (var i = 0; i < this.nv; i++) {
    for (var k = 0; k < 3; k++) {
      var v = f[i * 7 + k];
      lo[k] = v < lo[k] ? v : lo[k];
      hi[k] = v > hi[k] ? v : hi[k];
    }
  }
  return [(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2, Math.sqrt(Math.pow(hi[0] - lo[0], 2) + Math.pow(hi[1] - lo[1], 2) + Math.pow(hi[2] - lo[2], 2)) / 2];
};
function freeMesh(m) {
  if (m) {
    gl.deleteBuffer(m.vbo);
    gl.deleteBuffer(m.ibo);
  }
  return null;
}
function bindMesh(m, kind) {
  gl.bindBuffer(gl.ARRAY_BUFFER, m.vbo);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, m.ibo);
  gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 28, 0);
  if (kind === 'plant') {
    gl.vertexAttribPointer(1, 2, gl.SHORT, false, 28, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 28, 16);
    gl.vertexAttribPointer(3, 2, gl.UNSIGNED_SHORT, true, 28, 20);
    gl.vertexAttribPointer(4, 4, gl.UNSIGNED_BYTE, false, 28, 24);
  } else if (kind === 'water') {
    gl.vertexAttribPointer(1, 4, gl.BYTE, true, 28, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 28, 16);
    gl.vertexAttribPointer(3, 2, gl.SHORT, false, 28, 20);
  } else {
    gl.vertexAttribPointer(1, 4, gl.BYTE, true, 28, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 28, 16);
    gl.vertexAttribPointer(3, kind === 'ground' ? 4 : 2, kind === 'ground' ? gl.UNSIGNED_BYTE : gl.UNSIGNED_SHORT, true, 28, 20);
  }
}
function drawIdx(from, n) {
  gl.drawElements(gl.TRIANGLES, n, gl.UNSIGNED_SHORT, from * 2);
  frameStats.draws++;
  frameStats.tris += n / 3;
}

/** The light every program shares, and the fog. */
function setLight(pr) {
  var u = pr.u;
  gl.uniform3fv(u.uSunCol, light.sunCol);
  gl.uniform3fv(u.uSky, light.sky);
  gl.uniform3fv(u.uGnd, light.gnd);
  setFog(pr);
}
function bindTex(unit, t, loc) {
  gl.activeTexture(gl.TEXTURE0 + unit);
  gl.bindTexture(gl.TEXTURE_2D, t);
  if (loc) {
    gl.uniform1i(loc, unit);
  }
}

function initArt() {
  var F = R3.FOG_U;
  texLeft = 0;
  plantsFor = -1;
  P.ground = R3.program(groundVS(), GROUND_FS, ['aPos', 'aNor', 'aCol', 'aMat'],
    ['uVP', 'uOff', 'uAlong', 'uTile', 'uDet', 'uSnow', 'uShade', 'uSunCol', 'uSky', 'uGnd', 'uFlat', 'uDetT', 'uMac', 'uCld', 'uSunF', 'fRock', 'fGrav', 'fSn', 'fShade', 'fLump'].concat(F));
  gl.getExtension('OES_standard_derivatives');
  P.plant = R3.program(plantVS(), PLANT_FS, ['aPos', 'aS', 'aCol', 'aUV', 'aE'], ['uVP', 'uOff', 'uWind', 'uSeen', 'uBack', 'uSunCol', 'uSky', 'uGnd', 'uFlat', 'uTex'].concat(F));
  P.solid = R3.program(solidVS(), SOLID_FS, ['aPos', 'aNor', 'aCol', 'aUV'], ['uVP', 'uOff', 'uGlow', 'uSunCol', 'uSky', 'uGnd', 'uFlat', 'uTex', 'uCut'].concat(F));
  P.folk = R3.program(folkVS(), SOLID_FS, ['aPos', 'aNor', 'aCol', 'aUV'], ['uVP', 'uOff', 'uJoy', 'uSunCol', 'uSky', 'uGnd', 'uFlat', 'uTex', 'uCut'].concat(F));
  Tex = { det: flatTex(128, 112, 120, 120), mac: flatTex(128, 0, 128, 128), props: flatTex(200, 200, 200, 255), plants: flatTex(0, 0, 0, 0), folk: flatTex(200, 200, 200, 255),
    sea: flatTex(128, 128, 128, 255), foam: flatTex(128, 128, 128, 255), shade: flatTex(255, 128, 100, 255), clouds: flatTex(0, 0, 0, 0), sky: flatTex(0, 0, 0, 255) };
  loadTex('det', TEX_LAND_DETAIL, { pack: true });
  loadTex('mac', TEX_LAND_MACRO, { pack: true });
  loadTex('props', TEX_PROPS, { clamp: true, s4: true });
  loadTex('folk', TEX_FOLK, { clamp: true, min: gl.LINEAR_MIPMAP_LINEAR });
  loadTex('sea', TEXSKY_SEA, { chain: true, rgb: true });
  loadTex('foam', TEXSKY_FOAM, { rgb: true });
  loadTex('shade', TEXSKY_SHADE, { rgb: true });
  loadTex('clouds', TEXSKY_CLOUDS, { clamp: true, min: gl.LINEAR_MIPMAP_LINEAR });
  loadTex('sky', TEXSKY_SKY, { clampT: true, rgb: true });
}

var plantsFor = -1;        // the plants last asked for: 1 winter's, 0 the rest of the year's

/** RIVER's plants: bare and snowed on in winter, in leaf for the rest of the year. */
function loadPlants(season) {
  var winter = season === 3 ? 1 : 0;
  if (plantsFor === winter) {
    return;
  }
  plantsFor = winter;
  var go = function () {
    if (plantsFor === winter) {    // or the game has named another season since
      loadTex('plants', winter ? TEX_WINTER : TEX_LEAF, { clamp: true });
    }
  };
  if (winter ? window.TEX_WINTER : window.TEX_LEAF) {
    go();
  } else {
    needScript(winter ? '../river/texwinter.js' : '../river/texleaf.js', function () {
      texLeft--;
      go();
    });
  }
}
