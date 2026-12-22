'use strict';

/**
 * Coast Flight's renderer: raw WebGL 1, no libraries, written for the tablet.
 *
 * The tablet is Chrome 70 on an old mobile GPU, and the GPU is the bottleneck (3.28 measured
 * render time near zero while frames took 46 ms). So everything here is built around fill rate:
 *
 *   - Lighting and fog are computed PER VERTEX. Every opaque fragment shader is one line: write
 *     the interpolated colour. The low-poly style hides the difference and the tablet's fragment
 *     units get the easiest job they can have.
 *   - Static scenery is merged into one indexed mesh per kilometre chunk (terrain, trees, houses,
 *     clouds - one draw call), stored relative to the chunk so 840 km of coast never loses float
 *     precision: the camera is always at the origin and each chunk is drawn at (origin - camera).
 *   - Only two shaders touch textures (the water's sparkle and the soft particles), each with one
 *     64x64 lookup.
 *   - The canvas is drawn at a reduced internal resolution, set by the page from measured frame
 *     times (see fly.js), and the browser scales it up.
 *
 * Chrome 70: ES2017 at most, no optional chaining, no `??`, no class fields. WebGL 1 core only.
 */

var R3 = (function () {
  var gl = null;
  var canvas = null;
  var info = { renderer: '?', vendor: '?', maxTex: 0, error: '' };

  /* ---------------- shaders ---------------- */

  // Shared fog: linear between start and end, eased, coloured toward the sun so the horizon glows
  // where the sky does. The sky shader uses exactly the same formula, so the far terrain melts into
  // the sky with no seam.
  //
  // Inside the marine layer (or a cloud) a second, real depth fog takes over (3.32): exponential
  // with distance, so things come out of the murk gradually instead of a white wall at 170 m; only
  // the part of the line of sight that lies under the layer's top counts, so looking up and out
  // thins it; and its density breathes in patches a few hundred metres across that drift, so the
  // murk moves past as you fly. All per vertex - the fragment shaders stay one line. The branch is
  // on a uniform (uFogL.z), so in clear air it costs one compare.
  var FOG_GLSL =
    'uniform vec3 uFogA;\n' +      // fog colour away from the sun
    'uniform vec3 uFogB;\n' +      // fog colour toward the sun
    'uniform vec3 uFog;\n' +       // start, 1/(end-start), maximum
    'uniform vec3 uSun;\n' +
    // x: the layer's top above the camera (m, negative once above it), y: density (1/m),
    // z: how far inside, 0..1 (0 = clear air), w: unused.
    'uniform vec4 uFogL;\n' +
    'uniform vec3 uFogN;\n' +      // wrapped phases of the density patches (the page drifts them)
    'uniform vec3 uFogUp;\n' +     // the murk overhead, lit from above
    'uniform vec3 uFogDn;\n' +     // the murk below, over the sea
    'float murkAmt(vec3 p) {\n' +
    '    float d = length(p);\n' +
    // The share of the sight line under the top: all of it level or down, less looking up.
    '    float span = abs(p.y);\n' +
    '    float under = span > 1.0 ? clamp((uFogL.x - min(p.y, 0.0)) / span, 0.0, 1.0) : step(0.0, uFogL.x);\n' +
    '    float n = sin(p.x * 0.0093 + p.z * 0.0041 + uFogN.x) * sin(p.z * 0.0062 - p.x * 0.0029 + uFogN.y)\n' +
    '      + 0.45 * sin(p.x * 0.021 - p.z * 0.017 + p.y * 0.03 + uFogN.z);\n' +
    '    float g = 1.0 - exp(-uFogL.y * d * under * (1.0 + 0.42 * n));\n' +
    '    return g * uFogL.z;\n' +
    '}\n' +
    'float fogAmt(vec3 p) {\n' +
    '  float f = clamp((length(p) - uFog.x) * uFog.y, 0.0, 1.0);\n' +
    '  f = f * f * (3.0 - 2.0 * f) * uFog.z;\n' +
    '  if (uFogL.z > 0.001) {\n' +
    '    f = 1.0 - (1.0 - f) * (1.0 - murkAmt(p));\n' +
    '  }\n' +
    '  return f;\n' +
    '}\n' +
    'vec3 fogClear(vec3 v) {\n' +
    // A wide lobe: the glow of a low sun reaches a third of the way round the horizon.
    '  float s = 0.5 + 0.5 * dot(v, uSun);\n' +
    '  return mix(uFogA, uFogB, s * s * s);\n' +
    '}\n' +
    // The murk from inside: bright overhead, a warm patch where the sun is, grey-blue below.
    'vec3 fogIn(vec3 v) {\n' +
    '  float s = max(dot(v, uSun), 0.0);\n' +
    '  vec3 c = mix(uFogDn, uFogUp, smoothstep(-0.45, 0.55, v.y));\n' +
    '  return c + uFogB * (s * s * s * s) * 0.2;\n' +
    '}\n' +
    'vec3 fogCol(vec3 v) {\n' +
    '  vec3 c = fogClear(v);\n' +
    '  if (uFogL.z > 0.001) {\n' +
    '    c = mix(c, fogIn(v), uFogL.z);\n' +
    '  }\n' +
    '  return c;\n' +
    '}\n';

  var LIT_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec3 aNor;\n' +
    'attribute vec4 aCol;\n' +
    'uniform mat4 uVP;\n' +
    'uniform vec3 uOff;\n' +
    'uniform vec3 uSunCol;\n' +
    'uniform vec3 uSky;\n' +
    'uniform vec3 uGnd;\n' +
    'uniform float uGlow;\n' +
    'uniform vec3 uZen;\n' +
    FOG_GLSL +
    'varying vec3 vCol;\n' +
    'void main() {\n' +
    '  vec3 p = aPos + uOff;\n' +
    '  gl_Position = uVP * vec4(p, 1.0);\n' +
    '  vec3 n = normalize(aNor);\n' +
    '  float d = length(p);\n' +
    '  vec3 v = p / max(d, 0.01);\n' +
    '  float a = aCol.a;\n' +
    '  vec3 lit;\n' +
    '  if (a > 0.745 && a < 0.999) {\n' +
    // A cloud, or the marine layer: alpha 191..254 carries the height through the cloud (0 at the
    // flat base, 1 at the top). Clouds scatter: a soft terminator, far more sky light than rock
    // gets, a belly in the cloud's own shade, thin edges that take the colour of the sky behind
    // them, and a silver lining where the sun is behind.
    '    float k = (a * 255.0 - 191.0) / 63.0;\n' +
    '    float wrap = clamp((dot(n, uSun) + 0.6) / 1.6, 0.0, 1.0);\n' +
    '    float thin = 1.0 - abs(dot(n, v));\n' +
    '    thin *= thin;\n' +
    '    float back = max(dot(v, uSun), 0.0);\n' +
    '    vec3 amb = (uSky * 0.7 + vec3(0.21)) * mix(0.76, 1.0, k);\n' +
    '    lit = aCol.rgb * (uSunCol * wrap * mix(0.32, 0.56, k) + amb);\n' +
    '    vec3 behind = mix(fogClear(v), uZen, sqrt(max(v.y, 0.0)));\n' +
    '    lit = mix(lit, behind * 1.06 + vec3(0.04), thin * 0.5);\n' +
    '    lit += uSunCol * thin * back * back * back * 0.85;\n' +
    '  } else {\n' +
    '    float lam = max(dot(n, uSun), 0.0);\n' +
    '    lit = aCol.rgb * (uSunCol * lam + mix(uGnd, uSky, n.y * 0.5 + 0.5));\n' +
    // Alpha below 0.75 marks a lamp: lighthouse lanterns, windows, headlights. They show their own
    // colour, faintly by day and fully once the sun is low.
    '    float e = (1.0 - a) * (0.3 + 0.7 * uGlow);\n' +
    '    lit = mix(lit, aCol.rgb * (1.0 + 0.5 * uGlow), e);\n' +
    '  }\n' +
    '  vCol = mix(lit, fogCol(v), fogAmt(p));\n' +
    '}\n';

  var LIT_FS =
    'precision mediump float;\n' +
    'uniform float uAlpha;\n' +
    'varying vec3 vCol;\n' +
    'void main() { gl_FragColor = vec4(vCol, uAlpha); }\n';

  // Soft particles and glows: spray, wakes, whale splashes, the ghost's halo, rain shafts.
  var FX_VS =
    'attribute vec3 aPos;\n' +
    'attribute vec2 aUV;\n' +
    'attribute vec4 aCol;\n' +
    'uniform mat4 uVP;\n' +
    FOG_GLSL +
    'varying vec2 vUV;\n' +
    'varying vec4 vCol;\n' +
    'void main() {\n' +
    '  gl_Position = uVP * vec4(aPos, 1.0);\n' +
    '  vUV = aUV;\n' +
    '  vCol = vec4(aCol.rgb, aCol.a * (1.0 - fogAmt(aPos)));\n' +
    '}\n';

  var FX_FS =
    'precision mediump float;\n' +
    'uniform sampler2D uTex;\n' +
    'varying vec2 vUV;\n' +
    'varying vec4 vCol;\n' +
    'void main() {\n' +
    '  vec4 t = texture2D(uTex, vUV);\n' +
    '  gl_FragColor = vec4(vCol.rgb * t.rgb, vCol.a * t.a);\n' +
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

  var FOG_U = ['uFogA', 'uFogB', 'uFog', 'uSun', 'uFogL', 'uFogN', 'uFogUp', 'uFogDn'];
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

  /* ---------------- textures, drawn once on a 2D canvas ---------------- */

  function canvasTexture(c, repeat) {
    var t = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, c);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    var wrap = repeat ? gl.REPEAT : gl.CLAMP_TO_EDGE;
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, wrap);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, wrap);
    return t;
  }

  /**
   * The particle atlas, 128x128 in four quadrants:
   *   top-left: a soft round blob (spray, puffs, glows)     top-right: a soft vertical streak (rain)
   *   bottom-left: a ring (splash rings, the ghost's halo)   bottom-right: a feathered wedge (wakes)
   */
  function atlasTexture() {
    var c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    var g = c.getContext('2d');
    var grad = g.createRadialGradient(32, 32, 0, 32, 32, 31);
    grad.addColorStop(0, 'rgba(255,255,255,1)');
    grad.addColorStop(0.45, 'rgba(255,255,255,0.6)');
    grad.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = grad;
    g.fillRect(0, 0, 64, 64);
    var sg = g.createLinearGradient(64, 0, 128, 0);
    sg.addColorStop(0, 'rgba(255,255,255,0)');
    sg.addColorStop(0.5, 'rgba(255,255,255,0.9)');
    sg.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = sg;
    g.fillRect(64, 0, 64, 64);
    var rg = g.createRadialGradient(32, 96, 14, 32, 96, 31);
    rg.addColorStop(0, 'rgba(255,255,255,0)');
    rg.addColorStop(0.55, 'rgba(255,255,255,0.95)');
    rg.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = rg;
    g.fillRect(0, 64, 64, 64);
    var wg = g.createLinearGradient(64, 64, 128, 64);
    wg.addColorStop(0, 'rgba(255,255,255,0)');
    wg.addColorStop(0.3, 'rgba(255,255,255,0.75)');
    wg.addColorStop(0.5, 'rgba(255,255,255,1)');
    wg.addColorStop(0.7, 'rgba(255,255,255,0.75)');
    wg.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = wg;
    g.fillRect(64, 64, 64, 64);
    // Feather the wake along its length too, so the end of a wake fades rather than cuts off.
    var fade = g.createLinearGradient(0, 64, 0, 128);
    fade.addColorStop(0, 'rgba(0,0,0,0)');
    fade.addColorStop(1, 'rgba(0,0,0,1)');
    g.globalCompositeOperation = 'destination-out';
    g.fillStyle = fade;
    g.fillRect(64, 64, 64, 64);
    g.globalCompositeOperation = 'source-over';
    return canvasTexture(c, false);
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
  function frustum(planes, m) {
    var rows = [[3, 0, 1], [3, 0, -1], [3, 1, 1], [3, 1, -1], [3, 2, 1], [3, 2, -1]];
    for (var i = 0; i < 6; i++) {
      var r = rows[i][1];
      var s = rows[i][2];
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

  /* ---------------- meshes ---------------- */

  /**
   * A CPU-side mesh in the lit format: 20 bytes a vertex -
   *   position float32 x3 | normal int8 x3 + pad | colour uint8 x4 (alpha < 255 = lamp).
   * One scratch builder is reused for every chunk, so building a kilometre allocates nothing big.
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

  /**
   * A chunk's vertices alone. Its index lists (near, mid and far detail, see world.js) are uploaded
   * separately with uploadIdx and all draw from this one buffer.
   */
  function uploadVerts(mb) {
    var vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(mb.buf, 0, mb.nv * 20), gl.STATIC_DRAW);
    return { vbo: vbo, ibo: null, count: 0, bytes: mb.nv * 20 };
  }

  function uploadIdx(arr) {
    var ibo = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, arr, gl.STATIC_DRAW);
    return { vbo: null, ibo: ibo, count: arr.length, bytes: arr.length * 2 };
  }

  function free(mesh) {
    if (!mesh) {
      return;
    }
    if (mesh.vbo) {
      gl.deleteBuffer(mesh.vbo);
    }
    if (mesh.ibo) {
      gl.deleteBuffer(mesh.ibo);
    }
    mesh.vbo = null;
    mesh.ibo = null;
  }

  function bindLit() {
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 3, gl.BYTE, true, 20, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
  }

  function bindFx() {
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 2, gl.UNSIGNED_BYTE, true, 20, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
  }

  /* ---------------- dynamic buffers ---------------- */

  /** A buffer rewritten every frame: actors (lit, unindexed) or particles (fx). */
  function DynBuffer(maxVerts) {
    this.mb = new MeshBuilder(maxVerts, 0);
    this.vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, this.vbo);
    gl.bufferData(gl.ARRAY_BUFFER, maxVerts * 20, gl.DYNAMIC_DRAW);
  }

  DynBuffer.prototype.flush = function () {
    gl.bindBuffer(gl.ARRAY_BUFFER, this.vbo);
    if (this.mb.nv > 0) {
      gl.bufferSubData(gl.ARRAY_BUFFER, 0, new Uint8Array(this.mb.buf, 0, this.mb.nv * 20));
    }
  };

  /** Particle vertex: position float32 x3 | uv uint8 x2 + pad | colour uint8 x4. */
  DynBuffer.prototype.fxVert = function (x, y, z, u, v, r, g, b, a) {
    var mb = this.mb;
    var i = mb.nv++;
    var o = i * 5;
    mb.f[o] = x;
    mb.f[o + 1] = y;
    mb.f[o + 2] = z;
    var uo = i * 20 + 12;
    mb.u[uo] = u;
    mb.u[uo + 1] = v;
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
    } catch (e) { /* only telemetry */ }
    current = null;
    enabledAttribs = 0;
    progs.lit = program(LIT_VS, LIT_FS, ['aPos', 'aNor', 'aCol'],
      ['uVP', 'uOff', 'uSunCol', 'uSky', 'uGnd', 'uGlow', 'uAlpha', 'uZen'].concat(FOG_U));
    progs.fx = program(FX_VS, FX_FS, ['aPos', 'aUV', 'aCol'], ['uVP', 'uTex'].concat(FOG_U));
    R3.tex = { atlas: atlasTexture() };
    if (typeof SkySea !== 'undefined') {       // CANYON and RIVER borrow this file without the coast (3.39)
      SkySea.init(gl);
    }
    gl.clearColor(0.7, 0.8, 0.9, 1);
    gl.enable(gl.DEPTH_TEST);
    gl.depthFunc(gl.LEQUAL);
    gl.frontFace(gl.CCW);
    gl.cullFace(gl.BACK);
    R3.gl = gl;
    if (typeof landInit === 'function') {
      landInit(gl);
    }
    return true;
  }

  return {
    init: init,
    FOG_GLSL: FOG_GLSL,
    FOG_U: FOG_U,
    info: info,
    progs: progs,
    use: use,
    program: program,
    fogGlsl: FOG_GLSL,
    fogUniforms: FOG_U,
    upload: upload,
    uploadVerts: uploadVerts,
    uploadIdx: uploadIdx,
    free: free,
    bindLit: bindLit,
    bindFx: bindFx,
    viewProj: viewProj,
    frustum: frustum,
    sphereVisible: sphereVisible,
    MeshBuilder: MeshBuilder,
    DynBuffer: DynBuffer,
    gl: null,
    tex: null,
    canvas: function () { return canvas; }
  };
})();
