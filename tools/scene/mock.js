// Runs before a scene page: repeatable chance, virtual time, and a stand-in for the app that plays a recorded feed.
(function () {
  var s = 7 >>> 0;
  Math.random = function () { s = (s + 0x6D2B79F5) >>> 0; var t = s; t = Math.imul(t ^ (t >>> 15), t | 1); t ^= t + Math.imul(t ^ (t >>> 7), t | 61); return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
  window.__rep = []; window.__booted = false; window.__ready = -1; window.__fail = '';
  window.__raf = null; window.requestAnimationFrame = function (f) { window.__raf = f; return 1; };
  var clock = 1000; var real = performance.now.bind(performance); window.__real = real;
  performance.now = function () { return clock; }; Date.now = function () { return 1796000000000 + clock; };
  window.WakeNative = {
    boot: function () { window.__booted = true; }, ready: function () { window.__ready = clock; }, progress: function () {},
    report: function (a, b) { window.__rep.push(a + ' ' + b); }, fail: function (w) { window.__fail = w; window.__rep.push('FAIL ' + w); } };
  window.__feed = []; window.__at = 0; window.__i = 0; window.__work = [];
  // Play the recording up to `to` seconds at `fps`. The page's own cost per frame (its script, not the GPU) lands in __work.
  window.__play = function (to, fps, hook) {
    fps = fps || 30; var n = 0;
    while (__at < to - 1e-6) {
      clock += 1000 / fps; __at += 1 / fps;
      while (__i < __feed.length && __feed[__i][0] <= __at) { (0, eval)(__feed[__i++][1]); }
      var f = __raf; __raf = null; var a = real(); if (f) f(clock); __work.push(real() - a); n++;
      if (hook) hook(__at);
    }
    return n;
  };
  // Start the recording from second `t`: everything before it is skipped except the last message, as if the page had just opened.
  window.__seek = function (t) { __i = 0; while (__i < __feed.length && __feed[__i][0] < t) __i++; if (__i > 0) __i--; __at = t; };
})();
