'use strict';

/**
 * How the picture is put together (3.38). The world is drawn small into a buffer of its own, then
 * stretched over a much sharper canvas with its stair-steps smoothed, and the birds go on top at the
 * canvas's full sharpness - the hero through a patch of its own at up to twice that, so its feathers
 * have clean edges. Before this the whole page, bird included, was drawn at 0.42 size and stretched by
 * the browser.
 */
var Picture = (function () {
  var gl = null;
  var world = null;        // { fb, tex, rb, w, h }
  var patch = null;
  var quad = null;
  var plain = null;
  var smooth = null;
  var cvs = null;
  var PW = 1024;
  var PH = 512;
  var crop = new Float32Array(16);
  var rect = { x0: -1, y0: -1, x1: 1, y1: 1 };

  var VS =
    'attribute vec2 aP;\n' +
    'uniform vec4 uRect;\n' +      // NDC centre and half size
    'uniform vec4 uUV;\n' +        // texture size used, and three quarters of a source pixel
    'varying highp vec2 vC;\n' +
    'varying highp vec4 vA;\n' +
    'varying highp vec4 vB;\n' +
    'void main() {\n' +
    '  gl_Position = vec4(uRect.xy + aP * uRect.zw, 0.0, 1.0);\n' +
    '  vC = (aP * 0.5 + 0.5) * uUV.xy;\n' +
    '  vA = vec4(vC - uUV.zw, vC + uUV.zw);\n' +
    '  vB = vec4(vC.x + uUV.z, vC.y - uUV.w, vC.x - uUV.z, vC.y + uUV.w);\n' +
    '}\n';

  var PLAIN_FS =
    'precision mediump float;\n' +
    'uniform sampler2D uTex;\n' +
    'varying highp vec2 vC;\n' +
    'void main() { gl_FragColor = texture2D(uTex, vC); }\n';

  // Finds the direction of the edge under a pixel from its four corners and blurs along it, never
  // across it; where there is no edge, a touch of sharpening instead.
  var SMOOTH_FS =
    '#ifdef GL_FRAGMENT_PRECISION_HIGH\n' +
    'precision highp float;\n' +
    '#else\n' +
    'precision mediump float;\n' +
    '#endif\n' +
    'uniform sampler2D uTex;\n' +
    'uniform vec4 uPx;\n' +        // one source pixel; z,w = the largest v and u to read
    'varying highp vec2 vC;\n' +
    'varying highp vec4 vA;\n' +
    'varying highp vec4 vB;\n' +
    'void main() {\n' +
    '  vec3 a = texture2D(uTex, vA.xy).rgb;\n' +
    '  vec3 b = texture2D(uTex, vB.xy).rgb;\n' +
    '  vec3 c = texture2D(uTex, vB.zw).rgb;\n' +
    '  vec3 d = texture2D(uTex, vA.zw).rgb;\n' +
    '  vec3 m = texture2D(uTex, vC).rgb;\n' +
    '  vec3 k = vec3(0.30, 0.59, 0.11);\n' +
    '  float la = dot(a, k);\n' +
    '  float lb = dot(b, k);\n' +
    '  float lc = dot(c, k);\n' +
    '  float ld = dot(d, k);\n' +
    '  vec2 g = vec2((lc + ld) - (la + lb), (la + lc) - (lb + ld));\n' +
    '  float s = max(abs(g.x), abs(g.y));\n' +
    '  g = clamp(g / (min(abs(g.x), abs(g.y)) + 0.02), -4.0, 4.0) * uPx.xy;\n' +
    '  vec3 e = 0.5 * (texture2D(uTex, vC - g * 0.22).rgb + texture2D(uTex, vC + g * 0.22).rgb);\n' +
    '  vec3 sh = clamp(m + (m - 0.25 * (a + b + c + d)) * 0.55, min(min(a, b), min(c, d)) - 0.03, max(max(a, b), max(c, d)) + 0.03);\n' +
    '  gl_FragColor = vec4(mix(sh, e, smoothstep(0.04, 0.22, s)), 1.0);\n' +
    '}\n';

  function drop(t) {
    gl.deleteFramebuffer(t.fb);
    gl.deleteTexture(t.tex);
    gl.deleteRenderbuffer(t.rb);
  }

  function make(w, h, stencil) {
    var t = { fb: gl.createFramebuffer(), tex: gl.createTexture(), rb: gl.createRenderbuffer(), w: w, h: h, bad: 0 };
    for (var i = 0; i < 8 && gl.getError(); i++) { /* whatever went wrong before is not ours */ }
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, t.tex);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.bindRenderbuffer(gl.RENDERBUFFER, t.rb);
    gl.renderbufferStorage(gl.RENDERBUFFER, stencil ? gl.DEPTH_STENCIL : gl.DEPTH_COMPONENT16, w, h);
    gl.bindFramebuffer(gl.FRAMEBUFFER, t.fb);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t.tex, 0);
    gl.framebufferRenderbuffer(gl.FRAMEBUFFER, stencil ? gl.DEPTH_STENCIL_ATTACHMENT : gl.DEPTH_ATTACHMENT, gl.RENDERBUFFER, t.rb);
    t.bad = gl.getError() || (gl.checkFramebufferStatus(gl.FRAMEBUFFER) === gl.FRAMEBUFFER_COMPLETE ? 0 : 1);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    return t;
  }

  /**
   * A buffer to draw into, `w` by `h`; hand the last one back in as `old`. Always new objects, checked: once in
   * a while a resize fails without a word and leaves the old depth buffer behind, and then the sky, drawn last,
   * covers the whole country (seen once on the emulator, 3.40). A bad one is made again, at most once a second.
   */
  function target(w, h, old, noStencil) {
    if (old && old.w === w && old.h === h && !(old.bad && performance.now() > old.again)) {
      return old;
    }
    if (old) {
      drop(old);
    }
    var t = make(w, h, !noStencil);
    if (t.bad && !gl.isContextLost()) {
      report('picture', 'buffer ' + w + 'x' + h + ' failed (' + t.bad + '), trying again');
      drop(t);
      t = make(w, h, !noStencil);
    }
    t.again = performance.now() + 1000;
    return t;
  }

  function init(canvasEl) {
    gl = R3.gl;
    cvs = canvasEl;
    world = null;
    patch = null;
    plain = R3.program(VS, PLAIN_FS, ['aP'], ['uRect', 'uUV', 'uTex']);
    smooth = R3.program(VS, SMOOTH_FS, ['aP'], ['uRect', 'uUV', 'uTex', 'uPx']);
    quad = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, quad);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    patch = target(PW, PH, null);
  }

  /** Everything drawn until `endWorld` lands in the small buffer. */
  function beginWorld() {
    var w = Math.max(64, Math.round(window.innerWidth * quality.scale));
    var h = Math.max(64, Math.round(window.innerHeight * quality.scale));
    world = target(w, h, world);
    gl.bindFramebuffer(gl.FRAMEBUFFER, world.fb);
    gl.viewport(0, 0, w, h);
  }

  function blit(pr, t, cx, cy, hx, hy, u, v) {
    R3.use(pr);
    gl.uniform4f(pr.u.uRect, cx, cy, hx, hy);
    gl.uniform4f(pr.u.uUV, u, v, 0.75 / t.w, 0.75 / t.h);
    if (pr.u.uPx) {
      gl.uniform4f(pr.u.uPx, 1 / t.w, 1 / t.h, 1, 1);
    }
    gl.uniform1i(pr.u.uTex, 0);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, t.tex);
    gl.bindBuffer(gl.ARRAY_BUFFER, quad);
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 8, 0);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    frameStats.draws++;
  }

  /** Stretch the world over the canvas; what follows is drawn at the canvas's own size. */
  function endWorld() {
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, cvs.width, cvs.height);
    gl.depthMask(true);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.disable(gl.DEPTH_TEST);
    gl.disable(gl.BLEND);
    gl.disable(gl.CULL_FACE);
    blit(quality.smooth ? smooth : plain, world, 0, 0, 1, 1, 1, 1);
    gl.enable(gl.DEPTH_TEST);
  }

  /**
   * Draw one thing through the patch: `pts` is n points (x, y, z from the camera) that bound it, and
   * `draw(vp)` draws it with the matrix given. False if it is off screen.
   */
  function closeUp(vp, pts, n, draw) {
    rect.x0 = rect.y0 = 9;
    rect.x1 = rect.y1 = -9;
    for (var i = 0; i < n; i++) {
      var x = pts[i * 3];
      var y = pts[i * 3 + 1];
      var z = pts[i * 3 + 2];
      var w = vp[3] * x + vp[7] * y + vp[11] * z + vp[15];
      if (w < 0.3) {
        rect.x0 = rect.y0 = -1;
        rect.x1 = rect.y1 = 1;
        break;
      }
      var px = (vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w;
      var py = (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w;
      rect.x0 = Math.min(rect.x0, px);
      rect.x1 = Math.max(rect.x1, px);
      rect.y0 = Math.min(rect.y0, py);
      rect.y1 = Math.max(rect.y1, py);
    }
    var mx = (rect.x1 - rect.x0) * 0.05 + 0.01;
    var my = (rect.y1 - rect.y0) * 0.08 + 0.02;
    var x0 = Math.max(-1, rect.x0 - mx);
    var x1 = Math.min(1, rect.x1 + mx);
    var y0 = Math.max(-1, rect.y0 - my);
    var y1 = Math.min(1, rect.y1 + my);
    if (x1 - x0 < 0.002 || y1 - y0 < 0.002) {
      return false;
    }
    var pw = (x1 - x0) * 0.5 * cvs.width;
    var ph = (y1 - y0) * 0.5 * cvs.height;
    var ss = Math.min(quality.smooth ? 2 : 1.5, PW / pw, PH / ph);
    var vw = Math.max(8, Math.floor(pw * ss));
    var vh = Math.max(8, Math.floor(ph * ss));
    // The slice of the view inside the box, blown up to fill the patch.
    var cx = (x0 + x1) / 2;
    var cy = (y0 + y1) / 2;
    var kx = 2 / (x1 - x0);
    var ky = 2 / (y1 - y0);
    for (var c = 0; c < 4; c++) {
      crop[c * 4] = (vp[c * 4] - cx * vp[c * 4 + 3]) * kx;
      crop[c * 4 + 1] = (vp[c * 4 + 1] - cy * vp[c * 4 + 3]) * ky;
      crop[c * 4 + 2] = vp[c * 4 + 2];
      crop[c * 4 + 3] = vp[c * 4 + 3];
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, patch.fb);
    gl.viewport(0, 0, vw, vh);
    gl.clearColor(0, 0, 0, 0);
    gl.depthMask(true);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    draw(crop);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, cvs.width, cvs.height);
    gl.disable(gl.DEPTH_TEST);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    blit(plain, patch, cx, cy, 1 / kx, 1 / ky, vw / PW, vh / PH);
    gl.disable(gl.BLEND);
    gl.enable(gl.DEPTH_TEST);
    return true;
  }

  return { target: target, init: init, beginWorld: beginWorld, endWorld: endWorld, closeUp: closeUp };
})();

/**
 * How sharp the picture is. Up to 3.37 the page dropped to its lowest resolution within seconds on the
 * tablet and stayed there, without ever checking that it helped - and the frame times it reported were
 * the same at 33k and 86k triangles, so something else was the limit. This one runs an experiment
 * instead: two and a half seconds as it is, the same at the next step, then back again. A sharper step
 * is kept when it costs next to nothing, a softer one only when it really buys speed. What it learned
 * is kept for the next flight.
 */
var LEVELS = [
  { scale: 0.36, out: 0.62, smooth: false, lod: 0.5 },
  { scale: 0.42, out: 0.70, smooth: false, lod: 0.5 },
  { scale: 0.42, out: 0.80, smooth: false, lod: 0.75 },
  { scale: 0.50, out: 0.80, smooth: true, lod: 1 },
  { scale: 0.60, out: 0.90, smooth: true, lod: 1 },
  { scale: 0.72, out: 1.00, smooth: true, lod: 1 },
  { scale: 0.88, out: 1.00, smooth: true, lod: 1 }
];
var quality = { scale: 0.5, smooth: true, out: 0.8, level: 3, fixed: false };
var tuner = { sum: 0, n: 0, from: 0, skipTo: 0, test: null, upAt: 0, downAt: 0, upWait: 45000, freeUp: false, told: 0, retries: 0 };
var TUNE_WINDOW = 2500;

function setLevel(n) {
  var L = LEVELS[clamp(n, 0, LEVELS.length - 1)];
  quality.level = clamp(n, 0, LEVELS.length - 1);
  quality.scale = L.scale;
  quality.smooth = L.smooth;
  quality.out = L.out;
  lodBias = L.lod;
  sizeCanvas();
}

function loadLevel() {
  var n = 3;
  try {
    var s = window.localStorage.getItem(window.LEVEL_KEY || 'cf.level');
    if (s !== null && s !== undefined && s !== '') {
      n = parseInt(s, 10) || 0;
    }
  } catch (e) { /* no storage: start in the middle */ }
  setLevel(n);
}

function keepLevel() {
  try {
    window.localStorage.setItem(window.LEVEL_KEY || 'cf.level', String(quality.level));
  } catch (e) { /* it will be learned again */ }
}

function tuneSkip(now, ms) {
  tuner.sum = 0;
  tuner.n = 0;
  tuner.skipTo = now + ms;
}

function adaptQuality(dtMs, now) {
  var T = tuner;
  if (quality.fixed) {
    return;
  }
  if (splashShown || !state.started || dtMs > 250) {
    if (T.test) {
      setLevel(T.test.a);
      T.test = null;
    }
    T.upAt = Math.max(T.upAt, now + 12000);     // the first seconds build the coast and prove nothing
    T.downAt = Math.max(T.downAt, now + 5000);
    tuneSkip(now, 3000);
    return;
  }
  if (now < T.skipTo) {
    return;
  }
  T.sum += dtMs;
  T.n++;
  if (T.sum < TUNE_WINDOW) {
    return;
  }
  var mean = T.sum / T.n;
  T.sum = 0;
  T.n = 0;
  var X = T.test;
  if (!X) {
    if (mean > 21.5 && quality.level > 0 && now > T.downAt) {
      X = { a: quality.level, b: quality.level - 1 };
    } else if (quality.level < LEVELS.length - 1 && now > T.upAt && (mean < 20 || T.freeUp)) {
      X = { a: quality.level, b: quality.level + 1 };
    }
    if (X) {
      X.m1 = mean;
      T.test = X;
      setLevel(X.b);
      tuneSkip(now, 500);
    }
    return;
  }
  if (X.m2 === undefined) {
    X.m2 = mean;
    setLevel(X.a);
    tuneSkip(now, 500);
    return;
  }
  T.test = null;
  var base = (X.m1 + mean) / 2;
  var ratio = X.m2 / base;
  var up = X.b > X.a;
  var verdict;
  if (Math.abs(X.m1 - mean) > base * 0.12 && T.retries < 2) {
    T.retries++;
    verdict = 'unclear';                        // the scenery changed under the test: do it again
    T.upAt = T.downAt = now + 4000;
  } else {
    T.retries = 0;
    if (up ? (X.m2 < 18.5 || ratio < 1.045) : ratio < 0.93) {
      verdict = 'keep';
      setLevel(X.b);
      keepLevel();
      T.upAt = now + (up ? 5000 : 90000);
      T.downAt = now + (up ? 20000 : 4000);
      T.upWait = 45000;
    } else {
      verdict = 'back';
      if (up) {
        T.freeUp = false;
        T.upWait = Math.min(480000, T.upWait * 2);
        T.upAt = now + T.upWait;
      } else {
        // Softer did not help, so sharpness is not what costs: see how much of it is free.
        T.freeUp = true;
        T.downAt = now + 180000;
        T.upAt = now + 1000;
      }
    }
    tuneSkip(now, verdict === 'keep' ? 500 : 0);
  }
  if (T.told++ < 14) {
    report('quality', X.a + '>' + X.b + ' ' + X.m1.toFixed(1) + '/' + X.m2.toFixed(1) + '/' + mean.toFixed(1) + 'ms ' + verdict);
  }
}
