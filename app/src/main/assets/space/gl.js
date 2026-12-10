'use strict';

/**
 * SPACE's renderer: raw WebGL 1, no libraries. Started as a copy of Coast Flight's gl.js (its
 * plumbing - program/use, MeshBuilder, DynBuffer, viewProj, frustum, camera-relative drawing - is
 * proven on the tablet) with the coast's shaders swapped for space ones. Coast Flight's copy is
 * untouched; the two are separate files on purpose.
 *
 * The tablet is Chrome 70 on a Mali-T860 and the GPU is the wall, so:
 *
 *   - Ships are static meshes drawn with a model matrix: no vertex is rewritten per frame, one
 *     draw per ship. Lighting (sun, cool fill, rim, specular, a passing point light) is per vertex;
 *     the fragment shader is one panel-texture lookup and an add.
 *   - Everything that does not move is baked once at load into textures (the nebula cube, the lava
 *     planet, the moon, the ring, the hull plating, the particle atlas) - see scene.js.
 *   - Two depth layers share one depth buffer through gl.depthRange: the far layer (planet, moon,
 *     ring) gets 0.7..1 with its own near/far, the near layer (station, ships, effects) 0..0.7. No
 *     mid-frame clear, and each layer keeps its depth precision.
 *   - Particles, bolts, trails and glows are one premultiplied-alpha buffer and one draw: additive
 *     sprites write alpha 0, smoke writes real alpha, both through blendFunc(ONE, ONE_MINUS_SRC_ALPHA).
 *   - The canvas is drawn at a reduced internal resolution set from measured frame times (space.js).
 *
 * Chrome 70: ES2017 at most, no optional chaining, no `??`, no class fields. WebGL 1 core only.
 */

var R3 = (function () {
  var gl = null;
  var canvas = null;
  var info = { renderer: '?', vendor: '?', maxTex: 0, error: '', depthBits: 0, fragHigh: false,
    pointMax: 0 };

  /* ---------------- shaders ---------------- */

  // Highp where the GPU has it (the Mali does): panel UVs on a 900 m station are large numbers,
  // and fp16 would quantise them into blocks.
  var FS_PREC =
    '#ifdef GL_FRAGMENT_PRECISION_HIGH\n' +
    'precision highp float;\n' +
    '#else\n' +
    'precision mediump float;\n' +
    '#endif\n';

  // Ships and the station. Model matrix as uRot (orientation x scale) + uOff (origin relative to
  // the camera). Vertex alpha carries emission: 255 plain, 128..254 a steady glow (windows, lights),
  // 0..127 engine glow scaled by uEng. Normal w is the material: +1 plated hull (panel texture),
  // 0 plain paint, -1 glass (sharp, bright specular).
  var SHIP_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec4 aNor;\n' +
    'attribute vec4 aCol;\n' +
    'uniform mat4 uVP;\n' +
    'uniform mat3 uRot;\n' +
    'uniform vec3 uOff;\n' +
    'uniform vec3 uSun;\n' +
    'uniform vec3 uSunCol;\n' +
    'uniform vec3 uFill;\n' +
    'uniform vec3 uFillCol;\n' +
    'uniform vec3 uAmb;\n' +
    'uniform vec3 uRimCol;\n' +
    'uniform vec4 uPt;\n' +        // a passing light: xyz camera-relative, w radius
    'uniform vec3 uPtCol;\n' +
    'uniform float uEng;\n' +
    'uniform vec3 uFlash;\n' +
    'uniform float uPanel;\n' +
    'varying vec3 vCol;\n' +
    'varying vec3 vEm;\n' +
    'varying vec2 vUV;\n' +
    'varying float vMat;\n' +
    'void main() {\n' +
    '  vec3 p = uRot * aPos + uOff;\n' +
    '  gl_Position = uVP * vec4(p, 1.0);\n' +
    '  vec3 n = normalize(uRot * aNor.xyz);\n' +
    '  vec3 v = normalize(-p);\n' +
    '  float a = aCol.a;\n' +
    '  float ns = dot(n, uSun);\n' +
    '  float lam = max(ns, 0.0);\n' +
    '  float fill = max(dot(n, uFill), 0.0);\n' +
    '  vec3 h = normalize(uSun + v);\n' +
    '  float glass = step(aNor.w, -0.5);\n' +
    '  float sp = pow(max(dot(n, h), 0.0), mix(16.0, 70.0, glass)) * (0.3 + glass * 1.6) * step(0.0, ns);\n' +
    '  float rim = 1.0 - max(dot(n, v), 0.0);\n' +
    '  rim = rim * rim * rim;\n' +
    '  vec3 lp = uPt.xyz - p;\n' +
    '  float ld = length(lp);\n' +
    '  float pl = max(dot(n, lp / max(ld, 0.001)), 0.0) / (1.0 + ld * ld / (uPt.w * uPt.w));\n' +
    '  vec3 lit = aCol.rgb * (uSunCol * lam + uFillCol * fill + uAmb + uPtCol * pl)\n' +
    '    + uSunCol * sp + uRimCol * rim;\n' +
    '  float steady = step(0.5, a) * (1.0 - step(0.995, a)) * (1.0 - a) * 2.0;\n' +
    '  float eng = (1.0 - step(0.5, a)) * (0.5 - a) * 2.0;\n' +
    '  float e = clamp(steady + eng, 0.0, 1.0);\n' +
    '  vCol = lit * (1.0 - e);\n' +
    '  vEm = aCol.rgb * (steady * 1.5 + eng * uEng) + uFlash;\n' +
    '  vec3 an = abs(aNor.xyz);\n' +
    '  vec3 q = aPos * uPanel;\n' +
    '  vUV = an.x > an.y && an.x > an.z ? q.zy : (an.y > an.z ? q.xz : q.xy);\n' +
    '  vMat = step(0.5, aNor.w);\n' +
    '}\n';

  var SHIP_FS = FS_PREC +
    'uniform sampler2D uTex;\n' +
    'varying vec3 vCol;\n' +
    'varying vec3 vEm;\n' +
    'varying vec2 vUV;\n' +
    'varying float vMat;\n' +
    'void main() {\n' +
    '  vec3 t = texture2D(uTex, vUV).rgb;\n' +
    '  gl_FragColor = vec4(vCol * mix(vec3(1.0), t * 2.0, vMat) + vEm, 1.0);\n' +
    '}\n';

  // The sky: a cube at infinity, one cube-map lookup per pixel. The nebula is baked into the map.
  var SKY_VS =
    'attribute vec3 aPos;\n' +
    'uniform mat4 uVP;\n' +
    'varying vec3 vDir;\n' +
    'void main() {\n' +
    '  vDir = aPos;\n' +
    '  vec4 c = uVP * vec4(aPos, 0.0);\n' +
    '  gl_Position = c.xyww;\n' +
    '}\n';

  var SKY_FS =
    'precision mediump float;\n' +
    'uniform samplerCube uSky;\n' +
    'varying vec3 vDir;\n' +
    'void main() { gl_FragColor = vec4(textureCube(uSky, vDir).rgb, 1.0); }\n';

  // Stars: points at infinity. aUV.x size (px at full resolution, /32), aUV.y twinkle phase, aUV.z
  // sprite (0 dot, 1 flare); colour alpha is brightness.
  var STAR_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec4 aUV;\n' +
    'attribute vec4 aCol;\n' +
    'uniform mat4 uVP;\n' +
    'uniform float uPx;\n' +       // canvas pixels per CSS pixel (the resolution scale)
    'uniform float uT;\n' +        // twinkle clock, wrapped by the page
    'varying vec4 vCol;\n' +
    'varying float vFlare;\n' +
    'void main() {\n' +
    '  vec4 c = uVP * vec4(aPos, 0.0);\n' +
    '  gl_Position = c.xyww;\n' +
    '  float tw = 0.82 + 0.18 * sin(uT * (2.0 + aUV.y * 5.0) + aUV.y * 40.0);\n' +
    '  float s = aUV.x * 32.0 * uPx;\n' +
    '  gl_PointSize = max(1.0, s * (0.9 + 0.1 * tw));\n' +
    // A star smaller than a pixel keeps its light by dimming instead of shrinking.
    '  float fade = clamp(s, 0.35, 1.0);\n' +
    '  vCol = vec4(aCol.rgb * aCol.a * tw * fade, 1.0);\n' +
    '  vFlare = aUV.z;\n' +
    '}\n';

  var STAR_FS =
    'precision mediump float;\n' +
    'uniform sampler2D uTex;\n' +
    'uniform vec4 uCell;\n' +     // the flare sprite's cell in the atlas: u0, v0, du, dv
    'varying vec4 vCol;\n' +
    'varying float vFlare;\n' +
    'void main() {\n' +
    '  vec2 pc = gl_PointCoord;\n' +
    '  vec2 d = pc * 2.0 - 1.0;\n' +
    '  float dot0 = clamp(1.0 - dot(d, d), 0.0, 1.0);\n' +
    '  float fl = texture2D(uTex, uCell.xy + pc * uCell.zw).a;\n' +
    '  float a = mix(dot0 * dot0, fl, vFlare);\n' +
    '  gl_FragColor = vec4(vCol.rgb * a, 1.0);\n' +
    '}\n';

  // Planets and the moon: a smooth sphere with an equirectangular texture. rgb is the ground, alpha
  // the lava (emission). Light, night glow and the atmosphere rim are per vertex.
  var PLANET_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec2 aUV;\n' +
    'uniform mat4 uVP;\n' +
    'uniform mat3 uRot;\n' +
    'uniform vec3 uOff;\n' +
    'uniform vec3 uSun;\n' +
    'uniform vec3 uSunCol;\n' +
    'uniform vec3 uAmb;\n' +
    'uniform vec3 uAtmDay;\n' +
    'uniform vec3 uAtmNight;\n' +
    'uniform float uLavaGain;\n' +
    'varying vec2 vUV;\n' +
    'varying vec3 vLit;\n' +
    'varying vec3 vAtm;\n' +
    'varying float vNight;\n' +
    'void main() {\n' +
    '  vec3 p = uRot * aPos + uOff;\n' +
    '  gl_Position = uVP * vec4(p, 1.0);\n' +
    '  vec3 n = normalize(uRot * aPos);\n' +
    '  vec3 v = normalize(-p);\n' +
    '  float ns = dot(n, uSun);\n' +
    // A soft terminator: the atmosphere carries a little light past the edge of the day side.
    '  float lam = clamp(ns * 1.1 + 0.06, 0.0, 1.0);\n' +
    '  vLit = uSunCol * lam + uAmb;\n' +
    '  vNight = (0.22 + 1.5 * smoothstep(0.12, -0.3, ns)) * uLavaGain;\n' +
    '  float rim = 1.0 - max(dot(n, v), 0.0);\n' +
    '  float r2 = rim * rim;\n' +
    '  vAtm = mix(uAtmNight, uAtmDay, smoothstep(-0.25, 0.35, ns)) * (r2 * r2 * 1.4 + r2 * 0.25);\n' +
    '  vUV = aUV;\n' +
    '}\n';

  var PLANET_FS =
    'precision mediump float;\n' +
    'uniform sampler2D uTex;\n' +
    'uniform vec3 uLava;\n' +
    'varying vec2 vUV;\n' +
    'varying vec3 vLit;\n' +
    'varying vec3 vAtm;\n' +
    'varying float vNight;\n' +
    'void main() {\n' +
    '  vec4 t = texture2D(uTex, vUV);\n' +
    '  gl_FragColor = vec4(t.rgb * (vLit + uLava * (t.a * vNight)) + vAtm, 1.0);\n' +
    '}\n';

  // A planetary ring: radial texture coordinate, lit by the sun on both faces, brighter when the
  // light comes through it, and dark where the planet's shadow falls (per pixel: a cylinder test).
  var RING_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec4 aUV;\n' +
    'uniform mat4 uVP;\n' +
    'uniform mat3 uRot;\n' +
    'uniform vec3 uOff;\n' +
    'uniform vec3 uSun;\n' +
    'varying float vR;\n' +
    'varying vec3 vW;\n' +
    'varying float vFwd;\n' +
    'void main() {\n' +
    '  vec3 w = uRot * aPos;\n' +
    '  vec3 p = w + uOff;\n' +
    '  gl_Position = uVP * vec4(p, 1.0);\n' +
    '  vR = aUV.x;\n' +
    '  vW = w;\n' +
    '  float f = max(dot(normalize(p), uSun), 0.0);\n' +
    '  vFwd = 0.75 + 1.6 * f * f * f * f;\n' +
    '}\n';

  // The fragment side takes the sun as its own uniform (uSunF): a uniform shared by both stages must
  // have the same precision in each, and the vertex stage is highp while this one may not be.
  var RING_FS =
    'precision mediump float;\n' +
    'uniform sampler2D uTex;\n' +
    'uniform vec3 uSunF;\n' +
    'uniform vec3 uSunCol;\n' +
    'uniform float uR2;\n' +      // planet radius squared, in the ring's units
    'varying float vR;\n' +
    'varying vec3 vW;\n' +
    'varying float vFwd;\n' +
    'void main() {\n' +
    '  vec4 t = texture2D(uTex, vec2(vR, 0.5));\n' +
    '  float along = dot(vW, uSunF);\n' +
    '  vec3 perp = vW - uSunF * along;\n' +
    '  float sh = along < 0.0 ? smoothstep(uR2 * 0.94, uR2 * 1.04, dot(perp, perp)) : 1.0;\n' +
    '  float a = t.a * (0.25 + 0.75 * sh);\n' +
    '  vec3 c = t.rgb * uSunCol * vFwd * (0.12 + 0.88 * sh);\n' +
    '  gl_FragColor = vec4(c * a, a);\n' +
    '}\n';

  // Vertex-coloured, unlit, premultiplied: the planet's halo of atmosphere outside its limb.
  var GLOW_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec4 aUV;\n' +
    'attribute vec4 aCol;\n' +
    'uniform mat4 uVP;\n' +
    'uniform vec3 uOff;\n' +
    'varying vec4 vCol;\n' +
    'void main() {\n' +
    '  gl_Position = uVP * vec4(aPos + uOff, 1.0);\n' +
    '  vCol = vec4(aCol.rgb * aCol.a, 0.0);\n' +
    '}\n';

  var GLOW_FS =
    'precision mediump float;\n' +
    'varying vec4 vCol;\n' +
    'void main() { gl_FragColor = vCol; }\n';

  // Particles, bolts, trails, glows, smoke: premultiplied. aUV.xy texture, aUV.z blend (0 add, 1 over).
  var FX_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec4 aUV;\n' +
    'attribute vec4 aCol;\n' +
    'uniform mat4 uVP;\n' +
    'varying vec2 vUV;\n' +
    'varying vec4 vCol;\n' +
    'void main() {\n' +
    '  gl_Position = uVP * vec4(aPos, 1.0);\n' +
    '  vUV = aUV.xy;\n' +
    '  vCol = vec4(aCol.rgb * aCol.a, aCol.a * aUV.z);\n' +
    '}\n';

  var FX_FS =
    'precision mediump float;\n' +
    'uniform sampler2D uTex;\n' +
    'varying vec2 vUV;\n' +
    'varying vec4 vCol;\n' +
    'void main() {\n' +
    '  vec4 t = texture2D(uTex, vUV);\n' +
    '  gl_FragColor = vec4(vCol.rgb * t.rgb * t.a, vCol.a * t.a);\n' +
    '}\n';

  // A shield bubble: a unit sphere scaled to the ship. Up to three impacts ripple out from where
  // they struck (directions in the bubble's own space; w = 0..1 age, >1 unused). Additive.
  var SHIELD_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec2 aUV;\n' +
    'uniform mat4 uVP;\n' +
    'uniform mat3 uRot;\n' +
    'uniform vec3 uOff;\n' +
    'uniform vec4 uH0;\n' +
    'uniform vec4 uH1;\n' +
    'uniform vec4 uH2;\n' +
    'uniform float uBase;\n' +     // a resting shimmer (the gunship's bubble is always faintly there)
    'uniform float uT;\n' +
    'varying float vA;\n' +
    'varying vec2 vUV;\n' +
    'float hit(vec4 h, vec3 d) {\n' +
    '  if (h.w > 1.0) { return 0.0; }\n' +
    '  float c = dot(d, h.xyz);\n' +
    '  float ang = acos(clamp(c, -1.0, 1.0));\n' +
    '  float front = h.w * 2.4;\n' +
    '  float ring = exp(-(ang - front) * (ang - front) * 22.0);\n' +
    '  float core = exp(-ang * ang * 9.0) * (1.0 - h.w);\n' +
    '  return (ring * 0.9 + core * 1.3) * (1.0 - h.w) * (1.0 - h.w);\n' +
    '}\n' +
    'void main() {\n' +
    '  vec3 p = uRot * aPos + uOff;\n' +
    '  gl_Position = uVP * vec4(p, 1.0);\n' +
    '  vec3 n = normalize(uRot * aPos);\n' +
    '  float rim = 1.0 - abs(dot(n, normalize(-p)));\n' +
    '  vec3 d = normalize(aPos);\n' +
    '  float h = hit(uH0, d) + hit(uH1, d) + hit(uH2, d);\n' +
    '  vA = h * (0.35 + rim) + uBase * (rim * rim * 1.2 + 0.08) * (0.8 + 0.2 * sin(uT * 3.0 + aPos.y * 6.0));\n' +
    '  vUV = aUV * vec2(12.0, 6.0);\n' +
    '}\n';

  var SHIELD_FS =
    'precision mediump float;\n' +
    'uniform sampler2D uTex;\n' +
    'uniform vec4 uCell;\n' +
    'uniform vec3 uCol;\n' +
    'varying float vA;\n' +
    'varying vec2 vUV;\n' +
    'void main() {\n' +
    '  float hx = texture2D(uTex, uCell.xy + fract(vUV) * uCell.zw).a;\n' +
    '  float a = vA * (0.45 + 0.75 * hx);\n' +
    '  gl_FragColor = vec4(uCol * a, 0.0);\n' +
    '}\n';

  /* ---------------- plumbing ---------------- */

  function compile(type, src) {
    var s = gl.createShader(type);
    gl.shaderSource(s, src);
    gl.compileShader(s);
    if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) {
      throw new Error('shader: ' + gl.getShaderInfoLog(s));
    }
    return s;
  }

  function program(vs, fs, attribs, uniforms) {
    var p = gl.createProgram();
    gl.attachShader(p, compile(gl.VERTEX_SHADER, vs));
    gl.attachShader(p, compile(gl.FRAGMENT_SHADER, fs));
    for (var i = 0; i < attribs.length; i++) {
      gl.bindAttribLocation(p, i, attribs[i]);
    }
    gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) {
      throw new Error('link: ' + gl.getProgramInfoLog(p));
    }
    var u = {};
    for (var k = 0; k < uniforms.length; k++) {
      u[uniforms[k]] = gl.getUniformLocation(p, uniforms[k]);
    }
    return { p: p, u: u, n: attribs.length };
  }

  var progs = {};
  var current = null;
  var enabledAttribs = 0;

  function use(pr) {
    if (current === pr) {
      return pr;
    }
    current = pr;
    gl.useProgram(pr.p);
    // Attribute arrays 0..n-1 on, the rest off.
    while (enabledAttribs < pr.n) {
      gl.enableVertexAttribArray(enabledAttribs++);
    }
    while (enabledAttribs > pr.n) {
      gl.disableVertexAttribArray(--enabledAttribs);
    }
    return pr;
  }

  /* ---------------- textures ---------------- */

  /**
   * A texture from raw RGBA bytes. Bytes, not a canvas, on purpose: a 2D canvas stores
   * premultiplied colour, so wherever alpha is low (the lava mask is 0 on most of the planet) the
   * colour would be thrown away on the way to the GPU.
   */
  function dataTexture(w, h, bytes, opts) {
    opts = opts || {};
    var t = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, bytes);
    var mip = !!opts.mip;
    if (mip) {
      gl.generateMipmap(gl.TEXTURE_2D);
    }
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, mip ? gl.LINEAR_MIPMAP_LINEAR : gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, opts.repeatS ? gl.REPEAT : gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, opts.repeatT ? gl.REPEAT : gl.CLAMP_TO_EDGE);
    return t;
  }

  /** Replace a texture's contents (same size), e.g. the full-detail bake over the quick one. */
  function updateTexture(t, w, h, bytes, mip) {
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, bytes);
    if (mip) {
      gl.generateMipmap(gl.TEXTURE_2D);
    }
  }

  /** A cube map from six faces of raw RGBA bytes (+X, -X, +Y, -Y, +Z, -Z). */
  function cubeTexture(size, faces, old) {
    var t = old || gl.createTexture();
    gl.bindTexture(gl.TEXTURE_CUBE_MAP, t);
    gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
    for (var i = 0; i < 6; i++) {
      gl.texImage2D(gl.TEXTURE_CUBE_MAP_POSITIVE_X + i, 0, gl.RGBA, size, size, 0, gl.RGBA,
        gl.UNSIGNED_BYTE, faces[i]);
    }
    gl.texParameteri(gl.TEXTURE_CUBE_MAP, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_CUBE_MAP, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_CUBE_MAP, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_CUBE_MAP, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    return t;
  }

  /* ---------------- matrices ---------------- */

  /** Projection x view-rotation. The camera sits at the origin: everything is drawn relative to it. */
  function viewProj(out, fovY, aspect, near, far, fwd, up) {
    // Camera basis: z points backwards (OpenGL convention), x right, y up.
    var zx = -fwd[0];
    var zy = -fwd[1];
    var zz = -fwd[2];
    var xx = up[1] * zz - up[2] * zy;
    var xy = up[2] * zx - up[0] * zz;
    var xz = up[0] * zy - up[1] * zx;
    var xl = Math.sqrt(xx * xx + xy * xy + xz * xz) || 1;
    xx /= xl; xy /= xl; xz /= xl;
    var yx = zy * xz - zz * xy;
    var yy = zz * xx - zx * xz;
    var yz = zx * xy - zy * xx;
    var f = 1 / Math.tan(fovY / 2);
    var nf = 1 / (near - far);
    var a = f / aspect;
    var b = f;
    var c = (far + near) * nf;
    var d = 2 * far * near * nf;
    // P * V, written out (V has rows x, y, z of the basis and no translation).
    out[0] = a * xx; out[4] = a * xy; out[8] = a * xz; out[12] = 0;
    out[1] = b * yx; out[5] = b * yy; out[9] = b * yz; out[13] = 0;
    out[2] = c * zx; out[6] = c * zy; out[10] = c * zz; out[14] = d;
    out[3] = -zx; out[7] = -zy; out[11] = -zz; out[15] = 0;
    return out;
  }

  /** Frustum planes from a view-projection, for sphere tests. 6 planes x 4 floats. */
  var FR_ROWS = [[3, 0, 1], [3, 0, -1], [3, 1, 1], [3, 1, -1], [3, 2, 1], [3, 2, -1]];
  function frustum(planes, m) {
    for (var i = 0; i < 6; i++) {
      var r = FR_ROWS[i][1];
      var s = FR_ROWS[i][2];
      var a = m[3] + s * m[r];
      var b = m[7] + s * m[4 + r];
      var c = m[11] + s * m[8 + r];
      var d = m[15] + s * m[12 + r];
      var l = Math.sqrt(a * a + b * b + c * c) || 1;
      planes[i * 4] = a / l;
      planes[i * 4 + 1] = b / l;
      planes[i * 4 + 2] = c / l;
      planes[i * 4 + 3] = d / l;
    }
  }

  function sphereVisible(planes, x, y, z, r) {
    for (var i = 0; i < 6; i++) {
      if (planes[i * 4] * x + planes[i * 4 + 1] * y + planes[i * 4 + 2] * z + planes[i * 4 + 3] < -r) {
        return false;
      }
    }
    return true;
  }

  /**
   * A 3x3 rotation-and-scale from a basis, column-major for uniformMatrix3fv: model x goes to
   * `l` (the ship's left), y to `u`, z to `f` (its nose). (l, u, f) must be right-handed:
   * l = u x f.
   */
  function basisMat3(out, l, u, f, s) {
    out[0] = l[0] * s; out[1] = l[1] * s; out[2] = l[2] * s;
    out[3] = u[0] * s; out[4] = u[1] * s; out[5] = u[2] * s;
    out[6] = f[0] * s; out[7] = f[1] * s; out[8] = f[2] * s;
    return out;
  }

  /* ---------------- meshes ---------------- */

  /**
   * A CPU-side mesh in the lit format: 20 bytes a vertex -
   *   position float32 x3 | normal int8 x3 + material int8 | colour uint8 x4 (alpha < 255 = glow).
   */
  function MeshBuilder(maxVerts, maxIdx) {
    this.buf = new ArrayBuffer(maxVerts * 20);
    this.f = new Float32Array(this.buf);
    this.b = new Int8Array(this.buf);
    this.u = new Uint8Array(this.buf);
    this.idx = maxIdx ? new Uint16Array(maxIdx) : null;
    this.maxVerts = maxVerts;
    this.maxIdx = maxIdx;
    this.nv = 0;
    this.ni = 0;
    this.mat = 0;
  }

  MeshBuilder.prototype.reset = function () {
    this.nv = 0;
    this.ni = 0;
  };

  /** Room for `v` more vertices and `i` more indices? */
  MeshBuilder.prototype.room = function (v, i) {
    return this.nv + v < this.maxVerts && (!this.idx || this.ni + i < this.maxIdx);
  };

  MeshBuilder.prototype.vert = function (x, y, z, nx, ny, nz, c, a) {
    var i = this.nv++;
    var o = i * 5;
    this.f[o] = x;
    this.f[o + 1] = y;
    this.f[o + 2] = z;
    var l = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
    var bo = i * 20 + 12;
    this.b[bo] = Math.round((nx / l) * 127);
    this.b[bo + 1] = Math.round((ny / l) * 127);
    this.b[bo + 2] = Math.round((nz / l) * 127);
    this.b[bo + 3] = this.mat;
    var co = i * 20 + 16;
    this.u[co] = c[0];
    this.u[co + 1] = c[1];
    this.u[co + 2] = c[2];
    this.u[co + 3] = a === undefined ? 255 : a;
    return i;
  };

  MeshBuilder.prototype.tri = function (a, b, c) {
    this.idx[this.ni++] = a;
    this.idx[this.ni++] = b;
    this.idx[this.ni++] = c;
  };

  /**
   * One flat-shaded triangle. With (cx, cy, cz) given it is turned to face away from that point,
   * so a closed object built around its centre is always wound outward and survives back-face
   * culling whichever order its corners were listed in.
   */
  MeshBuilder.prototype.face = function (ax, ay, az, bx, by, bz, qx, qy, qz, c, a, cx, cy, cz) {
    var ux = bx - ax;
    var uy = by - ay;
    var uz = bz - az;
    var vx = qx - ax;
    var vy = qy - ay;
    var vz = qz - az;
    var nx = uy * vz - uz * vy;
    var ny = uz * vx - ux * vz;
    var nz = ux * vy - uy * vx;
    if (cx !== undefined) {
      var dx = (ax + bx + qx) / 3 - cx;
      var dy = (ay + by + qy) / 3 - cy;
      var dz = (az + bz + qz) / 3 - cz;
      if (nx * dx + ny * dy + nz * dz < 0) {
        var t;
        t = bx; bx = qx; qx = t;
        t = by; by = qy; qy = t;
        t = bz; bz = qz; qz = t;
        nx = -nx; ny = -ny; nz = -nz;
      }
    }
    var i0 = this.vert(ax, ay, az, nx, ny, nz, c, a);
    var i1 = this.vert(bx, by, bz, nx, ny, nz, c, a);
    var i2 = this.vert(qx, qy, qz, nx, ny, nz, c, a);
    if (this.idx) {
      this.tri(i0, i1, i2);
    }
  };

  /** A flat quad a-b-c-d (in order around it), facing away from (cx, cy, cz) when given. */
  MeshBuilder.prototype.quad = function (ax, ay, az, bx, by, bz, qx, qy, qz, dx, dy, dz, c, a, cx, cy, cz) {
    var ux = qx - ax;
    var uy = qy - ay;
    var uz = qz - az;
    var vx = dx - bx;
    var vy = dy - by;
    var vz = dz - bz;
    // Normal from the diagonals: robust for slightly non-planar quads.
    var nx = uy * vz - uz * vy;
    var ny = uz * vx - ux * vz;
    var nz = ux * vy - uy * vx;
    var flip = false;
    if (cx !== undefined) {
      var mx = (ax + bx + qx + dx) / 4 - cx;
      var my = (ay + by + qy + dy) / 4 - cy;
      var mz = (az + bz + qz + dz) / 4 - cz;
      if (nx * mx + ny * my + nz * mz < 0) {
        flip = true;
        nx = -nx; ny = -ny; nz = -nz;
      }
    }
    var i0 = this.vert(ax, ay, az, nx, ny, nz, c, a);
    var i1 = this.vert(bx, by, bz, nx, ny, nz, c, a);
    var i2 = this.vert(qx, qy, qz, nx, ny, nz, c, a);
    var i3 = this.vert(dx, dy, dz, nx, ny, nz, c, a);
    if (flip) {
      this.tri(i0, i3, i2);
      this.tri(i0, i2, i1);
    } else {
      this.tri(i0, i1, i2);
      this.tri(i0, i2, i3);
    }
  };

  /** Upload a builder's contents as a static mesh. */
  function upload(mb) {
    var vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(mb.buf, 0, mb.nv * 20), gl.STATIC_DRAW);
    var ibo = null;
    if (mb.idx) {
      ibo = gl.createBuffer();
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
      gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, mb.idx.subarray(0, mb.ni), gl.STATIC_DRAW);
    }
    return { vbo: vbo, ibo: ibo, count: mb.idx ? mb.ni : mb.nv, bytes: mb.nv * 20 + mb.ni * 2 };
  }

  /** Raw float/index arrays as a static mesh (spheres, rings, the sky cube). */
  function uploadRaw(verts, idx) {
    var vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, verts, gl.STATIC_DRAW);
    var ibo = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, idx, gl.STATIC_DRAW);
    return { vbo: vbo, ibo: ibo, count: idx.length };
  }

  function bindLit() {
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 4, gl.BYTE, true, 20, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
  }

  function bindFx() {
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 20, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
  }

  /** Sphere and ring vertices: position float32 x3 | uv float32 x2. */
  function bindPosUV() {
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 2, gl.FLOAT, false, 20, 12);
  }

  /* ---------------- dynamic buffers ---------------- */

  /**
   * A buffer of camera-facing quads rewritten every frame: 4 vertices a quad, drawn through one
   * shared index list, so a sprite costs two thirds of what six unindexed vertices would.
   */
  function DynBuffer(maxQuads) {
    var maxVerts = maxQuads * 4;
    this.maxQuads = maxQuads;
    this.mb = new MeshBuilder(maxVerts, 0);
    this.vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, this.vbo);
    gl.bufferData(gl.ARRAY_BUFFER, maxVerts * 20, gl.DYNAMIC_DRAW);
    this.ibo = quadIndex(maxQuads);
  }

  var quadIdxCache = null;
  var quadIdxQuads = 0;

  function quadIndex(maxQuads) {
    if (quadIdxCache && quadIdxQuads >= maxQuads) {
      return quadIdxCache;
    }
    var idx = new Uint16Array(maxQuads * 6);
    for (var q = 0; q < maxQuads; q++) {
      var v = q * 4;
      idx[q * 6] = v;
      idx[q * 6 + 1] = v + 1;
      idx[q * 6 + 2] = v + 2;
      idx[q * 6 + 3] = v;
      idx[q * 6 + 4] = v + 2;
      idx[q * 6 + 5] = v + 3;
    }
    var ibo = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, idx, gl.STATIC_DRAW);
    quadIdxCache = ibo;
    quadIdxQuads = maxQuads;
    return ibo;
  }

  DynBuffer.prototype.full = function () {
    return this.mb.nv + 4 > this.mb.maxVerts;
  };

  DynBuffer.prototype.quads = function () {
    return this.mb.nv >> 2;
  };

  DynBuffer.prototype.flush = function () {
    gl.bindBuffer(gl.ARRAY_BUFFER, this.vbo);
    if (this.mb.nv > 0) {
      gl.bufferSubData(gl.ARRAY_BUFFER, 0, new Uint8Array(this.mb.buf, 0, this.mb.nv * 20));
    }
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, this.ibo);
  };

  /** Particle vertex: position float32 x3 | uv uint8 x2, blend, spare | colour uint8 x4. */
  DynBuffer.prototype.fxVert = function (x, y, z, u, v, m, r, g, b, a) {
    var mb = this.mb;
    var i = mb.nv++;
    var o = i * 5;
    mb.f[o] = x;
    mb.f[o + 1] = y;
    mb.f[o + 2] = z;
    var uo = i * 20 + 12;
    mb.u[uo] = u;
    mb.u[uo + 1] = v;
    mb.u[uo + 2] = m;
    var co = i * 20 + 16;
    mb.u[co] = r;
    mb.u[co + 1] = g;
    mb.u[co + 2] = b;
    mb.u[co + 3] = a;
  };

  /* ---------------- set-up ---------------- */

  function init(c) {
    canvas = c;
    var opts = { antialias: false, alpha: false, depth: true, stencil: false,
      preserveDrawingBuffer: false, powerPreference: 'high-performance' };
    gl = c.getContext('webgl', opts) || c.getContext('experimental-webgl', opts);
    if (!gl) {
      info.error = 'WebGL is not available';
      return false;
    }
    var dbg = gl.getExtension('WEBGL_debug_renderer_info');
    try {
      info.renderer = dbg ? gl.getParameter(dbg.UNMASKED_RENDERER_WEBGL) : gl.getParameter(gl.RENDERER);
      info.vendor = dbg ? gl.getParameter(dbg.UNMASKED_VENDOR_WEBGL) : gl.getParameter(gl.VENDOR);
      info.maxTex = gl.getParameter(gl.MAX_TEXTURE_SIZE);
      info.depthBits = gl.getParameter(gl.DEPTH_BITS);
      info.fragHigh = !!(gl.getShaderPrecisionFormat(gl.FRAGMENT_SHADER, gl.HIGH_FLOAT) || {}).precision;
      var pr = gl.getParameter(gl.ALIASED_POINT_SIZE_RANGE);
      info.pointMax = pr ? pr[1] : 0;
    } catch (e) { /* only telemetry */ }
    current = null;
    enabledAttribs = 0;
    quadIdxCache = null;
    quadIdxQuads = 0;
    progs.ship = program(SHIP_VS, SHIP_FS, ['aPos', 'aNor', 'aCol'],
      ['uVP', 'uRot', 'uOff', 'uSun', 'uSunCol', 'uFill', 'uFillCol', 'uAmb', 'uRimCol', 'uPt', 'uPtCol',
        'uEng', 'uFlash', 'uPanel', 'uTex']);
    progs.sky = program(SKY_VS, SKY_FS, ['aPos'], ['uVP', 'uSky']);
    progs.star = program(STAR_VS, STAR_FS, ['aPos', 'aUV', 'aCol'], ['uVP', 'uPx', 'uT', 'uTex', 'uCell']);
    progs.planet = program(PLANET_VS, PLANET_FS, ['aPos', 'aUV'],
      ['uVP', 'uRot', 'uOff', 'uSun', 'uSunCol', 'uAmb', 'uAtmDay', 'uAtmNight', 'uLavaGain', 'uTex', 'uLava']);
    progs.ring = program(RING_VS, RING_FS, ['aPos', 'aUV'],
      ['uVP', 'uRot', 'uOff', 'uSun', 'uSunF', 'uSunCol', 'uR2', 'uTex']);
    progs.glow = program(GLOW_VS, GLOW_FS, ['aPos', 'aUV', 'aCol'], ['uVP', 'uOff']);
    progs.fx = program(FX_VS, FX_FS, ['aPos', 'aUV', 'aCol'], ['uVP', 'uTex']);
    progs.shield = program(SHIELD_VS, SHIELD_FS, ['aPos', 'aUV'],
      ['uVP', 'uRot', 'uOff', 'uH0', 'uH1', 'uH2', 'uBase', 'uT', 'uTex', 'uCell', 'uCol']);
    gl.clearColor(0, 0, 0, 1);
    gl.enable(gl.DEPTH_TEST);
    gl.depthFunc(gl.LEQUAL);
    gl.frontFace(gl.CCW);
    gl.cullFace(gl.BACK);
    R3.gl = gl;
    return true;
  }

  return {
    init: init,
    info: info,
    progs: progs,
    use: use,
    upload: upload,
    uploadRaw: uploadRaw,
    bindLit: bindLit,
    bindFx: bindFx,
    bindPosUV: bindPosUV,
    dataTexture: dataTexture,
    updateTexture: updateTexture,
    cubeTexture: cubeTexture,
    viewProj: viewProj,
    frustum: frustum,
    sphereVisible: sphereVisible,
    basisMat3: basisMat3,
    MeshBuilder: MeshBuilder,
    DynBuffer: DynBuffer,
    gl: null,
    canvas: function () { return canvas; }
  };
})();
