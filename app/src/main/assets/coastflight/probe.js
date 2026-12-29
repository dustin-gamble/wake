/*
 * Where does the time go? A self-test on the real tablet, because nothing else can tell: it is limited
 * by its graphics chip, and the emulator and the Mac are limited by other things. While the gull hovers
 * before the first stroke, one part of the picture at a time is left out for a second and the frame gap
 * is measured. The answer goes to the dashboard as one `probe` report. It runs once for each PROBE_ID
 * (change the id to run it again), and the first stroke ends it at once.
 *
 * Written for Chrome 70, like everything here.
 */
var CoastProbe = (function () {
  var PROBE_ID = '1';
  var SETTLE = 350;
  var HOLD = 1100;
  var steps = [
    ['all'], ['noland', { land: 1 }], ['noprops', { props: 1 }], ['nosea', { sea: 1 }], ['nosurf', { surf: 1 }], ['nodeck', { deck: 1 }],
    ['nocloud', { card: 1 }], ['nosky', { sky: 1 }], ['nobirds', { bird: 1 }], ['nomoving', { lit: 1, fx: 1 }], ['nohud', {}, 'nohud'],
    ['busyhud', {}, 'busy'], ['level0', {}, null, 0], ['level3', {}, null, 3], ['blank', { land: 1, props: 1, sea: 1, surf: 1, deck: 1, card: 1, sky: 1, bird: 1, lit: 1, fx: 1 }],
    ['blanknohud', { land: 1, props: 1, sea: 1, surf: 1, deck: 1, card: 1, sky: 1, bird: 1, lit: 1, fx: 1 }, 'nohud'], ['all2']
  ];
  var state0 = 'wait';
  var since = 0;
  var at = -1;
  var stepFrom = 0;
  var sum = 0;
  var n = 0;
  var js = 0;
  var out = [];
  var skip = null;
  var saved = null;
  var level = 2;
  var pill = null;
  var names = null;
  var cur = '';
  var ticks = 0;

  function done() {
    try {
      return window.localStorage.getItem('cf.probe') === PROBE_ID;
    } catch (e) {
      return true;
    }
  }

  function nameOf(p) {
    for (var i = 0; i < names.length; i++) {
      if (names[i][0] === p) {
        return names[i][1];
      }
    }
    return 'other';
  }

  function hook() {
    var gl = R3.gl;
    var k;
    names = [];
    for (k in R3.progs) {
      names.push([R3.progs[k].p, k]);
    }
    for (k in SkySea.progs) {
      names.push([SkySea.progs[k].p, k]);
    }
    names.push([Bird.program().p, 'bird']);
    saved = { use: gl.useProgram, de: gl.drawElements, da: gl.drawArrays };
    cur = nameOf(gl.getParameter(gl.CURRENT_PROGRAM));
    gl.useProgram = function (p) {
      cur = nameOf(p);
      saved.use.call(gl, p);
    };
    gl.drawElements = function (m, c, t, o) {
      if (!skip || !skip[cur]) {
        saved.de.call(gl, m, c, t, o);
      }
    };
    gl.drawArrays = function (m, s, c) {
      if (!skip || !skip[cur]) {
        saved.da.call(gl, m, s, c);
      }
    };
  }

  function begin(now) {
    state0 = 'run';
    level = quality.level;
    quality.fixed = true;
    setLevel(2);
    hook();
    pill = document.createElement('div');
    pill.style.cssText = 'position:absolute;left:50%;top:50%;width:560px;margin-left:-280px;padding:16px 0;text-align:center;'
      + 'font:700 24px sans-serif;color:white;background:rgb(11,22,34);border-radius:14px;z-index:99';
    document.body.appendChild(pill);
    at = -1;
    next(now);
  }

  function next(now) {
    at++;
    if (at >= steps.length) {
      end(true);
      return;
    }
    var s = steps[at];
    skip = s[1] || null;
    document.body.className = s[2] === 'nohud' ? 'nohud' : '';
    setLevel(s[3] === undefined || s[3] === null ? 2 : s[3]);
    pill.textContent = 'Speed check ' + (at + 1) + ' of ' + steps.length + ' \u2013 or just start rowing';
    stepFrom = now;
    sum = 0;
    n = 0;
    js = 0;
  }

  function end(whole) {
    var gl = R3.gl;
    state0 = 'over';
    skip = null;
    // The wrappers sit on the object, over the real ones on its prototype.
    delete gl.useProgram;
    delete gl.drawElements;
    delete gl.drawArrays;
    document.body.className = '';
    quality.fixed = false;
    setLevel(level);
    if (pill) {
      document.body.removeChild(pill);
      pill = null;
    }
    if (whole) {
      try {
        window.localStorage.setItem('cf.probe', PROBE_ID);
      } catch (e) { /* it will run again */ }
    }
    report('probe', (whole ? 'v' : 'cut short v') + PROBE_ID + ' at=' + Math.round(state.along / 1000) + 'km tris=' + Math.round(frameStats.tris)
      + ' ms(script): ' + out.join(' '));
  }

  function rowing() {
    return !state.hovering || state.strokes > state.strokesAtStart || state.drive > 0.5;
  }

  /** Every frame: the gap since the last one, and how long this one's script took, drawing included. */
  function tick(gap, now, script) {
    if (state0 === 'over') {
      return;
    }
    if (state0 === 'wait') {
      if (!worldReady || splashShown || !state.fresh || gap > 250) {
        since = 0;
        return;
      }
      if (rowing()) {
        state0 = 'over';
        return;
      }
      since = since || now;
      if (now - since > 6000) {
        if (done()) {
          state0 = 'over';
        } else {
          begin(now);
        }
      }
      return;
    }
    if (rowing()) {
      end(false);
      return;
    }
    if (steps[at][2] === 'busy') {
      // What flying does to the page: figures and bars that change many times a second.
      ticks++;
      if (ticks % 3 === 0) {
        el('landmark').textContent = 'Row on ' + (ticks % 97) + ' m';
        el('hint').textContent = (ticks % 89) + ' to go';
        el('legLine').textContent = 'Leg ' + (ticks % 83);
      }
      el('progressFill').style.width = (20 + (ticks % 60)) + '%';
    }
    if (now - stepFrom < SETTLE) {
      return;
    }
    sum += gap;
    js += script;
    n++;
    if (now - stepFrom > SETTLE + HOLD && n > 4) {
      out.push(steps[at][0] + '=' + (sum / n).toFixed(1) + '(' + (js / n).toFixed(0) + ')');
      next(now);
    }
  }

  return { tick: tick };
})();
