'use strict';

/**
 * What every 3D game page needs besides its world (3.39): the bridge to Java, the frame loop, the
 * quality control's bookkeeping, frame-time reports, a light and fog that gl.js's shaders understand,
 * and small maths. ScenePage.java is the other end.
 *
 * Load order: ../coastflight/gl.js, stage.js, ../coastflight/picture.js, then the game's own files,
 * the last of which calls Stage.run({...}). COAST FLIGHT and SPACE keep their own loops.
 *
 * Chrome 70: ES2017 at most, no optional chaining, no `??`, no class fields.
 */

/* ---------------- the bridge ---------------- */

var bridge = window.WakeNative || null;

function tell(method, a, b) {
  if (!bridge || !bridge[method]) {
    return;
  }
  try {
    if (b !== undefined) {
      bridge[method](String(a), String(b));
    } else if (a !== undefined) {
      bridge[method](String(a));
    } else {
      bridge[method]();
    }
  } catch (e) { /* the game matters more than the telemetry */ }
}

function report(stage, detail) {
  tell('report', stage, detail);
}

/* ---------------- small maths ---------------- */

function clamp(v, lo, hi) { return v < lo ? lo : v > hi ? hi : v; }
function lerp(a, b, t) { return a + (b - a) * t; }
function smooth01(t) { t = clamp(t, 0, 1); return t * t * (3 - 2 * t); }
function smoothstep(a, b, x) { return smooth01((x - a) / (b - a)); }
/** How much of the way to go this frame for a time constant of `tau` seconds. */
function ease(dt, tau) { return 1 - Math.exp(-dt / Math.max(1e-4, tau)); }

/** A repeatable stream of numbers in 0..1. The same seed always builds the same world. */
function seeded(seed) {
  var s = (seed | 0) >>> 0;
  return function () {
    s = (s + 0x6D2B79F5) >>> 0;
    var t = s;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** One number in 0..1 from two whole numbers. */
function hash2(i, j) {
  var h = Math.imul(i | 0, 374761393) + Math.imul(j | 0, 668265263);
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  return ((h ^ (h >>> 16)) >>> 0) / 4294967296;
}

/** Smooth value noise, 0..1, one wave per unit. */
function vnoise(x, z) {
  var xi = Math.floor(x);
  var zi = Math.floor(z);
  var ux = smooth01(x - xi);
  var uz = smooth01(z - zi);
  var a = hash2(xi, zi);
  var b = hash2(xi + 1, zi);
  var c = hash2(xi, zi + 1);
  var d = hash2(xi + 1, zi + 1);
  return a + (b - a) * ux + (c - a) * uz + (a - b - c + d) * ux * uz;
}

/**
 * A number the game sends twenty times a second, shown every frame. It runs on at the rate it was
 * sent with and slides off any error, so nothing on screen steps or stops between messages.
 */
function Follow(tau, jump) {
  this.tau = tau || 0.15;
  this.jump = jump || Infinity;   // an error bigger than this is a new place, not a correction
  this.base = 0;
  this.rate = 0;
  this.err = 0;
  this.v = 0;
  this.age = 0;
  this.fresh = false;
}

Follow.prototype.set = function (value, rate) {
  var e = this.v - value;
  this.err = !this.fresh || Math.abs(e) > this.jump ? 0 : e;
  this.fresh = true;
  this.base = value;
  this.rate = rate || 0;
  this.age = 0;
  this.v = this.base + this.err;
};

Follow.prototype.step = function (dt) {
  this.age += dt;
  if (this.age < 0.4) {           // the feed stopped: do not run off the map
    this.base += this.rate * dt;
  }
  this.err *= Math.exp(-dt / this.tau);
  this.v = this.base + this.err;
  return this.v;
};

/* ---------------- light and fog, as gl.js's shaders want them ---------------- */

var light = { sun: [0.4, 0.6, 0.7], sunCol: [1, 0.95, 0.85], sky: [0.5, 0.6, 0.75], gnd: [0.3, 0.28, 0.25], zen: [0.3, 0.5, 0.8],
  fogA: [0.7, 0.78, 0.86], fogB: [0.9, 0.85, 0.75], fog: [400, 1 / 4000, 0.96], glow: 0 };
var fogView = { amount: 0, depth: -1000, top: 0, density: 0, n: [0, 0, 0], up: [0.9, 0.92, 0.94], dn: [0.47, 0.55, 0.63] };

/** For any program that includes R3.FOG_GLSL and asked for R3.FOG_U. */
function setFog(pr) {
  var u = pr.u;
  var g = R3.gl;
  g.uniform3fv(u.uFogA, light.fogA);
  g.uniform3fv(u.uFogB, light.fogB);
  g.uniform3fv(u.uFog, light.fog);
  g.uniform3fv(u.uSun, light.sun);
  g.uniform4f(u.uFogL, fogView.top, fogView.density, fogView.amount, 0);
  g.uniform3fv(u.uFogN, fogView.n);
  g.uniform3fv(u.uFogUp, fogView.up);
  g.uniform3fv(u.uFogDn, fogView.dn);
}

/* ---------------- what picture.js reads ---------------- */

var gl = null;
var canvas = null;
var state = { started: false };          // true once the game has sent anything
var splashShown = true;                  // true until the scene has been drawn
var lodBias = 1;                         // 0.5..1, the quality level's say in how far detail reaches
var frameStats = { draws: 0, tris: 0 };  // the game's render() adds to these

var canvasDue = false;

function sizeCanvas() {
  // Resizing a canvas wipes it. Done after the picture was drawn, that put a black frame on the glass at every
  // change of quality (until 3.41), so the size only changes just before drawing: see fitCanvas.
  canvasDue = true;
}

function fitCanvas() {
  if (!canvasDue) {
    return;
  }
  canvasDue = false;
  // Device pixels are ignored on purpose: the tablet is the bottleneck, not the eye.
  var w = Math.max(64, Math.round(Math.max(1, window.innerWidth) * quality.out));
  var h = Math.max(64, Math.round(Math.max(1, window.innerHeight) * quality.out));
  if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
  }
}

/* ---------------- the loop ---------------- */

var Stage = (function () {
  var game = null;
  var last = 0;
  var failed = false;
  var stopped = false;
  var errors = 0;
  var seconds = 0;
  var drawn = 0;
  var note = '';
  var slow = { sum: 0, n: 0 };
  var perf = { hist: new Uint32Array(101), work: new Uint32Array(41), frames: 0, jank: 0, at: 0, first: true };

  function pct(hist, total, q) {
    var want = total * q;
    var run = 0;
    for (var i = 0; i < hist.length; i++) {
      run += hist[i];
      if (run >= want) {
        return i;
      }
    }
    return hist.length - 1;
  }

  function perfLine() {
    var n = Math.max(1, perf.frames);
    return 'frames=' + perf.frames + ' p50=' + pct(perf.hist, n, 0.5) + 'ms p90=' + pct(perf.hist, n, 0.9)
      + 'ms jank=' + Math.round((perf.jank / n) * 100) + '% js50=' + pct(perf.work, n, 0.5) + 'ms js90=' + pct(perf.work, n, 0.9)
      + 'ms scale=' + quality.scale.toFixed(2) + ' level=' + quality.level + ' draws=' + frameStats.draws
      + ' tris=' + Math.round(frameStats.tris) + (game.note ? ' ' + game.note() : '');
  }

  function reportPerf() {
    if (perf.frames > 60) {
      report('perf', perfLine());
    }
    perf.hist = new Uint32Array(101);
    perf.work = new Uint32Array(41);
    perf.frames = 0;
    perf.jank = 0;
  }

  function measure(dtMs, workMs, now) {
    if (splashShown || !state.started || dtMs > 250) {
      return;
    }
    perf.frames++;
    perf.hist[Math.min(100, Math.round(dtMs))]++;
    perf.work[Math.min(40, Math.round(workMs))]++;
    if (dtMs > 25) {
      perf.jank++;
    }
    if (now > perf.at && perf.frames > 300) {
      reportPerf();
      perf.at = now + (perf.first ? 120000 : 300000);
      perf.first = false;
    }
    // At the softest setting and still a slide show: hand back to the old picture (tablet only,
    // ScenePage ignores this on an emulator).
    if (quality.level === 0 && !quality.fixed) {
      slow.sum += dtMs;
      slow.n++;
      if (slow.sum > 12000) {
        if (slow.sum / slow.n > 90) {
          tell('fail', 'slow: ' + Math.round(slow.sum / slow.n) + ' ms a frame at level 0');
        }
        slow.sum = slow.n = 0;
      }
    } else {
      slow.sum = slow.n = 0;
    }
  }

  function step(now) {
    var dtMs = last ? now - last : 16.7;
    last = now;
    var dt = Math.min(0.1, dtMs / 1000);
    var t0 = performance.now();
    seconds = seconds > 1e6 ? 0 : seconds + dt;
    Stage.seconds = seconds;
    if (!state.started) {
      return;                       // nothing is known yet, not even where in the world we are
    }
    game.step(dt, now);
    if (splashShown && !game.ready()) {
      var say = game.progress ? game.progress() : '';
      if (say !== note) {
        note = say;
        tell('progress', say);
      }
      return;
    }
    var work = performance.now() - t0;
    frameStats.draws = 0;
    frameStats.tris = 0;
    fitCanvas();
    game.render();
    if (splashShown && ++drawn >= 2) {
      splashShown = false;
      tell('ready');
    }
    adaptQuality(dtMs, now);
    measure(dtMs, work, now);
  }

  function frame(now) {
    if (failed || stopped) {
      return;
    }
    window.requestAnimationFrame(frame);
    if (gl.isContextLost()) {
      return;
    }
    try {
      step(now);
    } catch (e) {
      if (++errors <= 5) {
        report('frame-error', ((e && e.message) || e) + ' ' + ((e && e.stack) || '').split('\n').slice(0, 3).join(' | '));
      }
      if (errors === 120) {
        failed = true;
        tell('fail', 'errors: ' + ((e && e.message) || e));
      }
    }
  }

  function glUp() {
    if (!R3.init(canvas)) {
      throw new Error(R3.info.error || 'no WebGL');
    }
    gl = R3.gl;
    Picture.init(canvas);
    game.init(gl);
  }

  /**
   * game = {
   *   level: 'canyon.level',        where the learned quality level is kept
   *   init(gl),                     programs, textures, buffers. Runs again if the context is lost.
   *   feed(s, events),              the game's state and what happened since the last one
   *   step(dt, now),                every frame, from the first feed on; build the world in here, in slices
   *   ready(),                      true once there is something to show
   *   render(),                     draw one frame: Picture.beginWorld() ... Picture.endWorld() ... close-ups
   *   progress(), note()            optional: the splash's line; extra text for the frame-time report
   * }
   */
  function run(g) {
    game = g;
    window.LEVEL_KEY = g.level || 'scene.level';
    try {
      canvas = document.getElementById('gl');
      canvas.addEventListener('webglcontextlost', function (ev) {
        ev.preventDefault();
        report('context-lost', perfLine());
      }, false);
      canvas.addEventListener('webglcontextrestored', function () {
        try {
          glUp();
          report('context-restored', R3.info.renderer);
        } catch (e) {
          tell('fail', 'context: ' + (e && e.message));
        }
      }, false);
      glUp();
      loadLevel();
      fitCanvas();
      window.addEventListener('resize', sizeCanvas);
      perf.at = performance.now() + 60000;
      report('engine', 'chrome=' + (window.__WAKE_CHROME__ || '?') + ' gl=' + R3.info.renderer + ' depth=' + R3.info.depthBits
        + ' maxTex=' + R3.info.maxTex + ' high=' + R3.info.fragHigh + ' css=' + window.innerWidth + 'x' + window.innerHeight);
    } catch (e) {
      failed = true;
      report('boot-failed', ((e && e.message) || e) + ' gl=' + (window.R3 ? R3.info.renderer : '?'));
      tell('fail', 'boot: ' + ((e && e.message) || e));
      return;
    }
    tell('boot');
    window.requestAnimationFrame(frame);
  }

  window.wakeFeed = function (s, events) {
    if (failed || !game) {
      return;
    }
    try {
      game.feed(s, events || []);
      state.started = true;
    } catch (e) {
      if (++errors <= 5) {
        report('feed-error', ((e && e.message) || e) + ' ' + ((e && e.stack) || '').split('\n').slice(0, 2).join(' | '));
      }
    }
  };

  window.wakeStop = function () {
    reportPerf();
    stopped = true;
  };

  /* For the bench and DevTools only. */
  window.wakeDebug = {
    stats: function () { return perfLine(); },
    quality: function (s) {
      quality.fixed = true;
      quality.scale = s;
      quality.smooth = true;
      quality.out = Math.min(1, Math.max(0.8, s));
      lodBias = 1;
      sizeCanvas();
    },
    level: function (n) { quality.fixed = true; setLevel(n); },
    shown: function () { return !splashShown; },
    game: function () { return game; }
  };

  return { run: run, seconds: 0, perfLine: perfLine };
})();
