(function () {
  var s = 7 >>> 0;
  Math.random = function () { s = (s + 0x6D2B79F5) >>> 0; var t = s; t = Math.imul(t ^ (t >>> 15), t | 1); t ^= t + Math.imul(t ^ (t >>> 7), t | 61); return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
  window.__rep = [];
  window.WakeNative = { report: function (a, b) { window.__rep.push(a + ' ' + b); }, ready: function () {}, trip: function () { return '0'; }, saveTrip: function () {} };
  // Virtual time: the page's own frame loop is off; __go(secs) steps it at 30 fps with a rower at 25 spm.
  window.__raf = null; window.requestAnimationFrame = function (f) { window.__raf = f; return 1; };
  var clock = 1000; performance.now = (function (r) { window.__real = r; return function () { return clock; }; })(performance.now.bind(performance));
  Date.now = function () { return 1796000000000 + clock; };
  window.__sim = { t: 0, n: 0, last: -1, off: false, period: 2.4, watts: 125, feedAt: -1, fps: 30 };
  window.__go = function (secs, hook) {
    var S = window.__sim, N = Math.round(secs * S.fps);
    for (var i = 0; i < N; i++) {
      clock += 1000 / S.fps; S.t += 1 / S.fps;
      var u = S.t % S.period, idx = Math.floor(S.t / S.period);
      if (idx !== S.last && !S.off) { S.last = idx; S.n++; }
      if (S.t - S.feedAt >= 0.05) {
        S.feedAt = S.t;
        var sp = u < 0.9 ? 3.4 + 1.2 * (u / 0.9) : 4.6 - 1.2 * ((u - 0.9) / (S.period - 0.9));
        wakeFeed({ w: S.off ? 0 : S.watts, r: 25, s: S.off ? 0.2 : sp, t: S.t, m: S.t * 3.9, k: S.n, p: 125, d: S.off ? 0 : (u < 0.9 ? 1 : 0), q: 3.85, h: 160 });
      }
      var f = window.__raf; window.__raf = null; if (f) f(clock);
      if (hook) hook(i);
    }
  };
})();
