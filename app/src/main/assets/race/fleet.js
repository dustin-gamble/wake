'use strict';

/**
 * Everything on the water: your boat and the other crews with their strokes, what their hulls and blades do to the water, the
 * buoys, the umpire's launch, swans, confetti. Where each boat is and how it is rowing comes from the game; between its messages the
 * boats run on at the speed they were sent with.
 */
var Fleet = (function () {
  var D = new Dyn(30000, 120000);
  var cut = { hero: 0, near: 0, solid: 0, all: 0 };          // where in the mesh your boat ends, then the buoys close by, the rest, the ghosts
  var boats = [];
  var BM = null;                                             // the buoys further off: a mesh built again every 40 m
  var buoyMesh = null;
  var buoyAt = 1e9;
  var tips = [[0, 0, 0], [0, 0, 0]];
  var pt = [0, 0, 0];
  var t = 0;
  var cheer = 0;
  var o = { p: 0, lift: 0, square: 0, look: 0, seats: 1, lod: 0, K: null };

  /* puddles the blades leave: x, z, heading, age, size, red (0) */
  var NQ = 44;
  var QV = new Float32Array(NQ * 5);
  var qn = 0;
  /* confetti: x, y, z, spin, fall, colour, drift */
  var NC = 150;
  var CV = new Float32Array(NC * 7);
  var cn = 0;
  var PARTY = [[52, 200, 182], [250, 204, 72], [240, 96, 84], [250, 250, 246], [110, 150, 250]];

  function boat(i) {
    return { i: i, on: false, fresh: true, d: new Follow(0.22, 25), lat: new Follow(0.35, 30), v: 0, vs: 0, p: 0, lift: 0.3, square: 0, wet: false, cyc: 0, rate: 0, seats: 1, kit: null, rgb: 0, flags: 0, surge: 0, sv: 0, look: 0,
      told: 0, pull: 0, was: 0, since: 0, back: 1.5, from: 0, name: '', x: 0, z: 0, h: 0, gone: 0, wash: 0, s: 0, n: 0, py: 0, dip: 0 };
  }
  for (var i = 0; i < 4; i++) {
    boats.push(boat(i));
  }
  var me = boats[0];

  /* ---------------- colours ---------------- */

  var SKINS = [[222, 170, 138], [150, 102, 74], [232, 184, 154], [188, 134, 100], [108, 72, 54]];
  var HAIRS = [[64, 42, 28], [24, 18, 16], [176, 128, 70], [44, 30, 24], [120, 60, 34]];
  function mixC(a, b, k) { return [a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k]; }
  /** A boat and its sculler in one colour. */
  function kit(c, who, tail) {
    var W = [246, 248, 250];
    var K = [18, 22, 30];
    return { hull: mixC(c, K, 0.16), stripe: W, deck: mixC(c, W, 0.12), inside: [70, 78, 88], skin: SKINS[who % 5], top: mixC(c, K, 0.05), hoop: W, shorts: [28, 34, 46], sock: [240, 240, 240], shoe: [230, 234, 238],
      hair: HAIRS[who % 5], cap: who % 2 ? c : W, lens: [22, 26, 34], grip: mixC(c, K, 0.3), shaft: [34, 38, 46], blade: mixC(c, W, 0.08), tip: W, tail: tail ? 1 : 0 };
  }
  /** The same colour with the milk taken out of it: PACK's are pastels, and two of them all but the same in low sun. */
  function deep(c) {
    var m = Math.min(c[0], c[1], c[2]);
    return [c[0] - m * 0.62, c[1] - m * 0.62, c[2] - m * 0.42];
  }
  /** Someone rowing in another boat's colours: you, taken on as a mate, or a boat that is not there. */
  function ghostly(c) {
    var W = [255, 255, 255];
    var a = mixC(c, W, 0.18);
    var k = kit(a, 0, 0);
    for (var n in k) {
      if (n !== 'tail') {
        k[n] = mixC(mixC(k[n], a, 0.8), W, n === 'stripe' || n === 'tip' || n === 'hoop' ? 0.75 : 0);
      }
    }
    return k;
  }
  var MINE = [kit([30, 168, 152], 0, 1), kit([30, 168, 152], 3, 0), kit([30, 168, 152], 2, 1), kit([30, 168, 152], 1, 0)];

  function init() {
    D.lost();
    BM = BM || new RMesh(9000, 24000);
    buoyMesh = null;
    buoyAt = 1e9;
  }

  /* ---------------- what the game says ---------------- */

  function feed(s) {
    var y = s.y;
    var b = me;
    b.on = true;
    b.d.set(y[0], y[1]);
    b.v = y[1];
    b.lat.set(across(y[2]), 0);
    // Whoever joins your crew at the finish sits in the boat from the next race on, not out of thin air on the line.
    if (s.st !== 2 || !b.known) {
      b.seats = 1 + y[6];
      b.known = true;
    }
    b.pull = y[4];
    b.ratio = y[5];
    b.told = y[3];
    b.kit = MINE;
    for (var i = 0; i < 3; i++) {
      b = boats[i + 1];
      var c = s.c && s.c[i];
      if (!c) {
        b.on = false;
        b.fresh = true;
        continue;
      }
      if (!b.on) {
        b.d.fresh = b.lat.fresh = false;
        b.cyc = c[3];
      }
      b.on = true;
      b.d.set(s.m ? apart(c[0], y[0]) : c[0], c[1]);
      b.v = c[1];
      b.lat.set(across(c[2]), 0);
      var e = c[3] - b.cyc;
      e -= Math.round(e);
      b.cyc += e * 0.2;
      b.rate = c[4];
      b.flags = c[6];
      if (b.rgb !== c[5] || !b.kit || b.ghost !== (c[6] & 1)) {
        b.rgb = c[5];
        b.ghost = c[6] & 1;
        b.col = [(c[5] >> 16) & 255, (c[5] >> 8) & 255, c[5] & 255];
        b.kit = [b.ghost ? ghostly(b.col) : kit(s.m ? deep(b.col) : b.col, i * 2 + 1, i === 1)];
      }
    }
    if (s.n) {
      var q = String(s.n[1]).split('·')[0].trim();
      q = q.indexOf(' - ') > 0 ? q.split(' - ')[1] : q;
      if (boats[s.n[0] + 1]) {
        boats[s.n[0] + 1].name = q;
      }
    }
  }

  /** From the game's lanes to metres right of the middle. */
  function across(l) { return RaceView.m ? (l - 0.5) * 30 : (l - 1.5) * 9; }
  /** In PACK the rules hold a boat 6.3 m off the one in front; a hull is 8.2 m long. So the last few metres are drawn out a little. */
  function apart(d, mine) {
    var q = d - mine;
    return mine + (q < 0 ? -1 : 1) * (Math.abs(q) + 2.6 * smoothstep(0, 6.3, Math.abs(q)));
  }

  /* ---------------- the stroke ---------------- */

  function stroke(b, dt) {
    if (b === me) {
      mine(b, dt);
    } else {
      theirs(b, dt);
    }
    // The hull leaps on the pull and settles back through the run; a spring, so that it never steps.
    var drive = b.wet ? 1 : 0;
    var push = drive * (b === me ? clamp(0.55 + 0.5 * (b.ratio || 1), 0.6, 1.5) : 1) * clamp(b.v / 2.5, 0.25, 1.1);
    b.sv += (push * 4.4 - b.surge * 6.5 - b.sv * 3.1) * dt;
    b.surge += b.sv * dt;
    b.dip += ((drive ? 0.022 : -0.012) - b.dip) * ease(dt, 0.16);
  }

  /**
   * Your own. The pull is the phase of the stroke the game reads off the paddle, at once and exactly. Coming forward again there is
   * nothing to read, and the game's figure is back at nought well before the next catch: here the slide takes the time your last
   * few took, so that the body arrives when you do instead of sitting there waiting.
   */
  function mine(b, dt) {
    var still = b.v < 0.35 && !b.pull;
    b.idle = still ? (b.idle || 0) + dt : 0;
    if (b.pull) {
      if (!b.was) {
        if (b.since > 0.4 && b.since < 4) {
          b.back += (b.since - b.back) * 0.4;
        }
        b.from = b.p;
      }
      b.since = 0;
    } else {
      if (b.was) {
        b.from = b.p;
      }
      b.since += dt;
    }
    b.was = b.pull;
    var want;
    var most = 5.5 * dt;
    if (b.pull) {
      want = b.told;
    } else {
      // Hands away and body over quickly, then the slide, slower and slower into the catch.
      var u = clamp(b.since / (b.back * 0.98), 0, 1);
      u = u * (1.45 - 0.45 * u);
      want = b.from * (1 - u * u * (3 - 2 * u));
    }
    if (RaceView.st === 0 && b.idle > 0.1) {
      want = 0;                      // on the start: forward, blades in, waiting
      most = 1.2 * dt;
    } else if (b.idle > 2.5 || b.since > b.back + 2.2) {
      want = 0.82;                   // resting: sat up, blades flat on the water
      most = 1.2 * dt;
    }
    var rest = want === 0.82;
    b.p += clamp((want - b.p) * ease(dt, b.pull ? 0.045 : 0.07), -most, most);
    var wet = b.pull || (RaceView.st === 0 && b.idle > 0.1 && b.p < 0.1);
    blades(b, dt, !!wet, rest, b.p < 0.16 || !!wet);
  }

  function theirs(b, dt) {
    b.cyc = (b.cyc + dt * b.rate / 60) % 1;
    if (b.cyc < 0) {
      b.cyc += 1;
    }
    var want;
    if (b.rate > 0) {
      var c = b.cyc;
      var u = c * 3;
      want = u < 1 ? 0.45 * u + 0.55 * u * u * (3 - 2 * u) : 1 - smooth01((c - 0.3333) * 1.5);
      b.p += (want - b.p) * ease(dt, 0.03);
      blades(b, dt, c < 0.325, false, c < 0.36 || c > 0.86);
    } else {
      want = RaceView.st === 0 ? 0 : 0.82;
      b.p += (want - b.p) * ease(dt, 0.3);
      blades(b, dt, RaceView.st === 0, RaceView.st !== 0, RaceView.st === 0);
    }
  }

  function blades(b, dt, wet, rest, square) {
    if (wet !== b.wet) {
      b.wet = wet;
      if (b.on && b.gone < 90 && b.v > 0.4) {
        mark(b, wet);
      }
    }
    b.lift += ((wet ? 0 : rest ? 0.20 : 1) - b.lift) * ease(dt, wet ? 0.045 : 0.07);
    b.square += ((square ? 1 : 0) - b.square) * ease(dt, 0.07);
  }

  /** The blades go in, or come out: drops, and at the finish the two puddles that stay behind. */
  function mark(b, wet) {
    var c = Math.cos(b.h);
    var s = Math.sin(b.h);
    for (var k = 0; k < 2; k++) {
      var T = b.tip ? b.tip[k] : null;
      if (!T) {
        continue;
      }
      var x = b.x + T[0] * c + T[2] * s;
      var z = b.z + T[0] * s - T[2] * c;
      var near = b.gone < 26;
      if (wet) {
        if (near) {
          Air.splash(x, 0, z, b === me ? 9 : 4, 1.5, 0.35, 0.028);
        }
      } else {
        QV[qn * 5] = x;
        QV[qn * 5 + 1] = z;
        QV[qn * 5 + 2] = b.h;
        QV[qn * 5 + 3] = 0.01;
        QV[qn * 5 + 4] = b === me ? clamp(b.ratio || 1, 0.7, 1.5) : b.ghost ? 0.4 : 0.95;
        qn = (qn + 1) % NQ;
        if (near) {
          for (var i = 0; i < (b === me ? 12 : 5); i++) {
            Air.spawn(x + (Math.random() - 0.5) * 0.5, 0.06, z + (Math.random() - 0.5) * 0.5, -s * (0.4 + 1.6 * Math.random()) + (Math.random() - 0.5), 0.9 + 1.6 * Math.random(), c * (0.4 + 1.6 * Math.random()) + (Math.random() - 0.5), 0.6, 0.02 + 0.03 * Math.random(), 0);
          }
        }
      }
    }
  }

  /* ---------------- every frame ---------------- */

  /** Moves the boats on; the lens is placed from where they are, and only then are they drawn. */
  function move(dt) {
    t = Stage.seconds;
    for (var i = 0; i < 4; i++) {
      var b = boats[i];
      if (!b.on) {
        continue;
      }
      b.d.step(dt);
      b.lat.step(dt);
      b.vs += (b.v - b.vs) * ease(dt, 0.4);
      stroke(b, dt);
      b.s = b.d.v - Crew.NOSE - (b.seats - 1) * Crew.STEP + b.surge * (b === me ? 1 : 0.8);
      world.on(b.s, b.lat.v, pt);
      b.x = pt[0];
      b.z = pt[1];
      b.h = pt[2] + clamp((across1(b) - b.lat.v) * 0.05, -0.12, 0.12);
    }
  }
  /** Where a boat that is changing lanes is heading. */
  function across1(b) { return b.lat.base; }

  function lay(dt) {
    D.begin();
    var hero = null;
    for (var i = 0; i < 4; i++) {
      var b = boats[i];
      if (b.on) {
        var dx = b.x - cam.x;
        var dz = b.z - cam.z;
        b.gone = Math.sqrt(dx * dx + dz * dz);
        b.seen = b.gone < 9 || (b.gone < 420 && R3.sphereVisible(cam.planes, dx, 0.5 - cam.y, dz, 5.5 + b.seats));
        wake(b, dt);
      }
    }
    sculpt(me);
    cut.hero = D.m.ni;
    nearBuoys();
    cut.near = D.m.ni;
    for (var g = 0; g < 2; g++) {
      for (i = 1; i < 4; i++) {
        b = boats[i];
        if (b.on && b.seen && !!b.ghost === !!g) {
          sculpt(b);
        }
      }
      if (!g) {
        launch(dt);
        birds();
        confetti(dt);
        leaves(dt);
        cut.solid = D.m.ni;
      }
    }
    cut.all = D.m.ni;
    D.upload();
    puddles(dt);
    if (Math.abs(me.d.v - buoyAt) > 40 && !RaceView.m) {
      buoys();
    }
  }

  function sculpt(b) {
    var far = b.gone;
    D.pin(b.x - cam.x, -cam.y - 0.02 + b.dip * 0.5 + 0.012 * Math.sin(t * 1.9 + b.i * 2), b.z - cam.z, b.h, 0.012 * Math.sin(t * 1.3 + b.i));
    // Far off, a little larger than life, or a boat 60 m ahead is a scratch on the water.
    // (PACK's crews are the thing you are chasing, often 40 m off in mist.)
    D.q = 1 + (RaceView.m ? 0.8 * smoothstep(20, 75, far) : 0.35 * smoothstep(35, 120, far)) + 0.5 * smoothstep(120, 300, far);
    o.p = clamp(b.p, 0, 1);
    o.lift = b.lift;
    o.square = b.square;
    o.look = b.look;
    o.seats = b.seats;
    o.lod = b === me ? (me.seats > 2 ? 3 : 0) : far < (me.seats > 2 ? 9 : 34) * lodBias ? 1 : 2;
    o.K = b.kit;
    b.tip = b.tip || [[0, 0, 0], [0, 0, 0]];
    Crew.draw(D, o, b.tip);
  }

  function wake(b, dt) {
    var v = b.vs;
    if (!b.seen && b.gone > 60 || b.gone > 260 || v < 0.3) {
      return;
    }
    var s = Math.sin(b.h);
    var c = Math.cos(b.h);
    var x = b.x - cam.x;
    var z = b.z - cam.z;
    var k = clamp(v / 4, 0, 1.25) * (b.ghost ? 0.4 : 1);
    var y = 0.012 - cam.y;
    var bow = Crew.NOSE + (b.seats - 1) * Crew.STEP;
    var spin = (t * 0.02 * v + b.i * 0.3) % 1;
    var hot = b.flags & 4 ? 1.7 : 1;
    // The two clean arms of the bow wave, the line of bubbles astern: thinner the further off, or they are chalk lines.
    var L = 4.6;
    var dim = 1 - 0.82 * smoothstep(6, 36, b.gone);
    Water.patch(x + s * (bow - L - 0.05), y, z - c * (bow - L - 0.05), c * 1.5, s * 1.5, -s * L, c * L, 1, 0.34 * k * hot, 0.8 * k * dim, 0, spin);
    if (b.gone < 45) {
      Water.patch(x - s * (Crew.TAIL + 2.6), y, z + c * (Crew.TAIL + 2.6), c * 0.36, s * 0.36, -s * 3.2, c * 3.2, 3, 0.30 * k * hot, 0.44 * k * dim * dim, 0, spin + 0.4);
    }
    if (b.gone < 24 && v > 1.5) {
      // Water peels off the stem.
      var n = k * hot * (b.wet ? 1.6 : 0.8);
      if (Math.random() < n * dt * 40) {
        var sd = Math.random() < 0.5 ? -1 : 1;
        Air.spawn(b.x + s * (bow - 0.4) + c * sd * 0.1, 0.05, b.z - c * (bow - 0.4) + s * sd * 0.1, c * sd * (0.5 + 0.8 * Math.random()) + s * v * 0.8, 0.5 + 0.8 * Math.random(), s * sd * (0.5 + 0.8 * Math.random()) - c * v * 0.8, 0.4, 0.014 + 0.02 * Math.random(), 0);
      }
      // Drops run off the blades all the way forward.
      if (!b.wet && b.lift > 0.6 && b.tip && Math.random() < dt * (b === me ? 26 : 10)) {
        var T = b.tip[Math.random() < 0.5 ? 0 : 1];
        Air.spawn(b.x + T[0] * c + T[2] * s, Math.max(0.05, T[1] - 0.05), b.z + T[0] * s - T[2] * c, s * v * 0.6, -0.1, -c * v * 0.6, 0.5, 0.017 + 0.012 * Math.random(), 0);
      }
    }
  }

  function puddles(dt) {
    for (var i = 0; i < NQ; i++) {
      var k = i * 5;
      var a = QV[k + 3];
      if (!a) {
        continue;
      }
      a = QV[k + 3] = a + dt;
      if (a > 6) {
        QV[k + 3] = 0;
        continue;
      }
      var x = QV[k] - cam.x;
      var z = QV[k + 1] - cam.z;
      if (x * cam.fwd[0] + z * cam.fwd[2] < -2) {
        continue;
      }
      var q = QV[k + 4];
      var y = 0.010 - cam.y;
      var r = (0.34 + 0.20 * a) * q;
      var f = 1 - a / 6;
      Water.patch(x, y, z, r, 0, 0, r, 0, 0.60 * f * q, 0.62 * f, 0, i * 0.37);
      r = (0.5 + 0.55 * a) * q;
      if (a < 3.5) {
        Water.patch(x, y + 0.002, z, r, 0, 0, r, 2, 0.5 * (1 - a / 3.5), 0.55 * (1 - a / 3.5), 0, i * 0.21);
      }
    }
  }

  /* ---------------- buoys ---------------- */

  var LINES = [-27, -18, -9, 0, 9, 18, 27];
  function paint(s, R) {
    return s % 100 === 0 && s > 0 && s < R ? 2 : s > R - 250 || s < 100 ? 1 : 0;
  }
  var BC = [[252, 246, 232], [226, 66, 52], [246, 186, 40]];

  function eachBuoy(from, to, fn) {
    var R = world.R;
    for (var s = Math.ceil(from / 10) * 10; s <= to; s += 10) {
      for (var i = 0; i < 7; i++) {
        fn(s, LINES[i], paint(s, R));
      }
    }
    // The line itself is a string of them, close together, open where the boats go through.
    if (R >= from && R <= to) {
      for (var l = -26; l <= 26; l += 1) {
        var g = Math.abs(((l + 45) % 9) - 4.5);
        if (l < -18 || l > 18 || g > 3.2) {
          fn(R, l, l & 1);
        }
      }
    }
  }

  function buoys() {
    buoyAt = me.d.v;
    BM.reset();
    BM.from = BM.to = 0;
    world.on(buoyAt, 0, pt);
    var ox = pt[0];
    var oz = pt[1];
    var C = FOLK.white;
    var u = (C[0] + C[2]) / 2;
    var v = (C[1] + C[3]) / 2;
    eachBuoy(Math.max(-60, buoyAt - 230), Math.min(world.R + 60, buoyAt + 460), function (s, lat, k) {
      var near = Math.abs(s - buoyAt) < 80;
      var N = near ? 7 : Math.abs(s - buoyAt) < 220 ? 4 : 3;
      if (s <= buoyAt - 60) {
        BM.from = BM.ni;
      }
      if (s <= buoyAt + 110) {
        BM.to = BM.ni;
      }
      var r = (k === 2 ? 0.34 : 0.20) * (near ? 1 : 1.25);
      if (!BM.room(N * 2 + 2, N * 9)) {
        return;
      }
      world.on(s, lat, pt);
      var x = pt[0] - ox;
      var z = pt[1] - oz;
      var c = BC[k];
      var b = BM.nv;
      for (var i = 0; i < N; i++) {
        var a = i / N * 6.2832;
        var ca = Math.cos(a);
        var sa = Math.sin(a);
        BM.solid(x + ca * r, 0, z + sa * r, ca, 0.05, sa, 0.2, c[0], c[1], c[2], 255, u, v);
        BM.solid(x + ca * r * 0.70, r * 0.76, z + sa * r * 0.70, ca * 0.7, 0.7, sa * 0.7, 0.2, c[0], c[1], c[2], 255, u, v);
      }
      BM.solid(x, r * 1.06, z, 0, 1, 0, 0.2, c[0], c[1], c[2], 255, u, v);
      for (i = 0; i < N; i++) {
        var j = (i + 1) % N;
        BM.quad(b + i * 2, b + j * 2, b + j * 2 + 1, b + i * 2 + 1);
        BM.tri(b + i * 2 + 1, b + j * 2 + 1, b + N * 2);
      }
    });
    buoyMesh = BM.upload(buoyMesh, gl.DYNAMIC_DRAW);
    buoyMesh.ox = ox;
    buoyMesh.oz = oz;
  }
  /** The ones between the lens and your boat are drawn with your boat, or it would be painted over them. */
  function nearBuoys() {
    if (RaceView.m) {
      return;
    }
    var fx = me.x - cam.x;
    var fz = me.z - cam.z;
    var L = Math.sqrt(fx * fx + fz * fz) || 1;
    eachBuoy(me.d.v - 16, me.d.v + 14, function (s, lat, k) {
      world.on(s, lat, pt);
      var x = pt[0] - cam.x;
      var z = pt[1] - cam.z;
      var w = (x * fx + z * fz) / L;
      if (w > 0.4 && w < L + 3 && Math.abs(x * fz - z * fx) / L < 7) {
        var c = BC[k];
        var r = k === 2 ? 0.345 : 0.205;
        D.pin(x, -cam.y, z, 0, 0);
        D.ball(0, 0, 0, r, r * 1.05, r, c[0], c[1], c[2], true);
      }
    });
  }

  /* ---------------- the umpire's launch, birds, confetti ---------------- */

  var ump = { s: -60, on: false };
  function launch(dt) {
    if (RaceView.m) {
      return;
    }
    var last = 1e9;
    for (var i = 0; i < 4; i++) {
      if (boats[i].on && !boats[i].ghost) {
        last = Math.min(last, boats[i].d.v);
      }
    }
    var want = Math.min(last - 34, me.d.v - 26);
    if (Math.abs(want - ump.s) > 90) {
      ump.s = want;
    }
    ump.s += (want - ump.s) * ease(dt, 2.5);
    world.on(ump.s, 0, pt);
    var x = pt[0] - cam.x;
    var z = pt[1] - cam.z;
    if (!R3.sphereVisible(cam.planes, x, -cam.y, z, 5) || x * x + z * z > 300 * 300) {
      return;
    }
    D.pin(x, -cam.y + 0.03 * Math.sin(t * 1.7), z, pt[2], 0);
    var W = [246, 244, 236];
    var N = [32, 62, 92];
    // Hull: five stations, a side at a time.
    var S = [[-3.4, 0.95, 0.75], [-1.5, 1.05, 0.78], [0.8, 1.05, 0.86], [2.6, 0.70, 0.98], [3.7, 0.04, 1.14]];
    for (var k = -1; k <= 1; k += 2) {
      for (i = 0; i < 4; i++) {
        var a = S[i];
        var b = S[i + 1];
        D.quad(k * a[1] * 0.8, -0.1, a[0], k * b[1] * 0.8, -0.1, b[0], k * b[1], b[2] * 0.6, b[0], k * a[1], a[2] * 0.6, a[0], k * 0.95, -0.15, 0.2, N[0], N[1], N[2], 255);
        D.quad(k * a[1], a[2] * 0.6, a[0], k * b[1], b[2] * 0.6, b[0], k * b[1], b[2], b[0], k * a[1], a[2], a[0], k * 0.95, 0.1, 0.2, W[0], W[1], W[2], 255);
        D.quad(k * a[1], a[2], a[0], k * b[1], b[2], b[0], k * b[1] * 0.78, b[2] - 0.02, b[0], k * a[1] * 0.78, a[2] - 0.02, a[0], 0, 1, 0, 176, 134, 92, 255);
      }
    }
    D.quad(-0.95, 0, -3.4, 0.95, 0, -3.4, 0.95, 0.75, -3.4, -0.95, 0.75, -3.4, 0, 0, -1, W[0], W[1], W[2], 255);
    D.quad(-0.8, 0.42, -3.3, 0.8, 0.42, -3.3, 0.8, 0.42, 2.4, -0.8, 0.42, 2.4, 0, 1, 0, 150, 112, 76, 255);
    D.box(0, 0.42, 1.2, 1.3, 0.8, 0.5, 176, 134, 92, 255);
    D.quad(-0.62, 1.22, 1.35, 0.62, 1.22, 1.35, 0.54, 1.66, 1.1, -0.54, 1.66, 1.1, 0, 0.4, 1, 150, 190, 204, 255);
    var c = Math.cos(pt[2]);
    var s = Math.sin(pt[2]);
    var p = FOLK.p021;
    D.card(x + c * 0.36 + s * 0.4, -cam.y + 0.42, z + s * 0.36 - c * 0.4, 1.136, 2.272, FOLK.p030, false, 235, 235, 235);
    D.card(x - c * 0.34 - s * 1.2, -cam.y + 0.42, z - s * 0.34 + c * 1.2, 1.136, 2.272, RaceView.st === 1 ? p : FOLK.p022, false, 240, 240, 240);
    D.tube(-0.7, 0.7, -3.3, -0.7, 2.2, -3.5, 0.02, 0.02, 4, 230, 230, 226);
    D.quad(-0.7, 1.75, -3.45, -0.7, 1.75, -4.3, -0.7, 2.2, -4.35, -0.7, 2.2, -3.5, 1, 0, 0, 220, 60, 52, 255);
    var v = clamp(me.vs / 4, 0, 1);
    Water.patch(x - s * 4.6, 0.012 - cam.y, z + c * 4.6, c * 3.0, s * 3.0, -s * 6.6, c * 6.6, 1, 0.6 * v, 0.9 * v, 0, 0.2);
  }

  function birds() {
    if (RaceView.m) {
      Pack.life(D);
      return;
    }
    // Swans and ducks by the reeds; gulls over the course.
    var at = Math.floor(me.d.v / 70);
    for (var i = -2; i < 6; i++) {
      var h = hash2(at + i, 77);
      if (h < 0.45) {
        continue;
      }
      var s = (at + i) * 70 + 60 * hash2(at + i, 3);
      var n = h > 0.8 ? 2 : 3;
      for (var k = 0; k < n; k++) {
        world.on(s + k * 1.7 + 0.8 * Math.sin(t * 0.21 + k), -28.4 + 0.7 * Math.sin(t * 0.13 + k * 2 + i), pt);
        var x = pt[0] - cam.x;
        var z = pt[1] - cam.z;
        if (x * x + z * z > 160 * 160 || x * cam.fwd[0] + z * cam.fwd[2] < 2) {
          continue;
        }
        if (h > 0.8) {
          D.card(x, -cam.y - 0.06, z, FOLK.swan[4] * 1.15, FOLK.swan[5] * 1.15, FOLK.swan, (k + i) & 1, 250, 250, 250);
        } else {
          D.card(x, -cam.y - 0.04, z, FOLK.duck[4] * 1.2, FOLK.duck[5] * 1.2, k ? FOLK.duck : FOLK.drake, i & 1, 236, 236, 236);
        }
      }
    }
    for (i = 0; i < 3; i++) {
      var a = t * 0.16 + i * 2.1;
      world.on(me.d.v + 46 + 26 * Math.sin(a * 0.7 + i), 24 * Math.cos(a), pt);
      D.card(pt[0] - cam.x, 9 + 3 * i + Math.sin(t + i) - cam.y, pt[1] - cam.z, 1.3, 0.42 * (0.55 + 0.45 * Math.sin(t * 5 + i * 2)), FOLK.gull, i & 1, 246, 246, 246);
    }
  }

  /* Petals and leaves on the water: they lie still in still water, and slide past the buoys where a current runs. */
  var NL = 64;
  var LV = new Float32Array(NL * 4);
  var strewn = false;
  function leaves(dt) {
    if (RaceView.m) {
      return;
    }
    var s0 = me.d.v;
    for (var i = 0; i < NL; i++) {
      var k = i * 4;
      if (!strewn || Math.abs(LV[k] - s0) > 34) {
        // In knots of three or four, never evenly.
        var back = !strewn || LV[k] > s0 ? -1 : 1;
        var knot = i % 4 && strewn;
        LV[k] = knot ? LV[k - 4] + (Math.random() - 0.5) * 2.2 : strewn ? s0 + back * (8 + 25 * Math.random()) : s0 + 64 * (Math.random() - 0.5);
        LV[k + 1] = clamp(knot ? LV[k - 3] + (Math.random() - 0.5) * 1.6 : 40 * (Math.random() - 0.5), -20, 20);
        LV[k + 2] = Math.random() * 6.28;
        LV[k + 3] = 0.7 + 0.7 * Math.random();
      }
      var l = clamp(LV[k + 1] / 9 + 1.5, 0, 3);
      var a = Math.floor(l + 0.5);
      LV[k] += lanes[a] * 2.6 * dt;
      LV[k + 2] += lanes[a] * 0.3 * dt;
      world.on(LV[k], LV[k + 1], pt);
      var x = pt[0] - cam.x;
      var z = pt[1] - cam.z;
      var fr = x * x + z * z;
      if (x * cam.fwd[0] + z * cam.fwd[2] < 1.5 || fr < 9 || fr > 1100) {
        continue;
      }
      D.pin(x, 0.012 - cam.y, z, LV[k + 2], 0);
      var w = 0.034 * LV[k + 3];
      var h = 0.055 * LV[k + 3];
      var c = i % 7 === 0 ? 1 : 0;
      D.quad(-w, 0, 0, 0, 0.006, -h, w, 0, 0, 0, 0.014, h, 0, 1, 0, c ? 196 : 226, c ? 150 : 206, c ? 66 : 196, 255);
    }
    strewn = true;
  }

  /** Paper in the air: ahead of a winner, all round her; for anyone else what comes down off the banner. */
  function party(won) {
    for (var i = 0; i < NC; i++) {
      var k = cn * 7;
      cn = (cn + 1) % NC;
      // Ahead of the boat, and the further ahead the higher: she runs through it as it comes down.
      var q = won && i % 3 ? 1 + 25 * Math.random() : 1.5 * Math.random();
      var e = 13 * (Math.random() - 0.5);
      CV[k] = me.x + Math.sin(me.h) * q + Math.cos(me.h) * e;
      CV[k + 1] = (q > 1.5 ? 1.5 + q * 0.22 : 2.2) + 3 * Math.random();
      CV[k + 2] = me.z - Math.cos(me.h) * q + Math.sin(me.h) * e;
      CV[k + 3] = Math.random() * 6;
      CV[k + 4] = 0.8 + 0.9 * Math.random();
      CV[k + 5] = Math.floor(Math.random() * 5);
      CV[k + 6] = 26 + 14 * Math.random();
    }
  }
  function confetti(dt) {
    for (var i = 0; i < NC; i++) {
      var k = i * 7;
      if (CV[k + 6] <= 0) {
        continue;
      }
      CV[k + 6] -= dt;
      var y = CV[k + 1];
      var x = CV[k] - cam.x;
      var z = CV[k + 2] - cam.z;
      var fly = y > 0.03;
      if (fly) {
        CV[k + 1] = Math.max(0.025, y - CV[k + 4] * dt);
        CV[k + 3] += dt * 6;
        CV[k] += Math.sin(CV[k + 3] * 0.7) * 0.5 * dt;
      }
      if (x * cam.fwd[0] + z * cam.fwd[2] < 2.6) {
        continue;
      }
      var e = CV[k + 3];
      var c = PARTY[CV[k + 5]];
      var n = fly ? Math.sin(e) : 0;
      D.pin(x, CV[k + 1] - cam.y, z, e * 0.3, 0);
      var w = 0.07 * Math.min(1, CV[k + 6]);
      D.quad(-w, -w * n, -w, w, -w * n, -w, w, w * n, w, -w, w * n, w, 0, 1, 0.3, c[0], c[1], c[2], 255);
    }
  }

  /* ---------------- drawing ---------------- */

  function use(vp, flat) {
    var pr = useSolid(vp, flat, Tex.folk);
    gl.uniform3f(pr.u.uOff, 0, 0, 0);
    gl.uniform1f(pr.u.uCut, 0.4);
    return pr;
  }
  function range(from, to) {
    if (to > from) {
      bindMesh(D.mesh, 'solid');
      drawIdx(from, to - from);
    }
  }
  function drawBuoys(pr, few) {
    if (buoyMesh && buoyMesh.n && !RaceView.m) {
      gl.uniform3f(pr.u.uOff, buoyMesh.ox - cam.x, -cam.y, buoyMesh.oz - cam.z);
      bindMesh(buoyMesh, 'solid');
      if (few) {
        drawIdx(BM.from, BM.to - BM.from);
      } else {
        drawIdx(0, buoyMesh.n);
      }
      gl.uniform3f(pr.u.uOff, 0, 0, 0);
    }
  }
  /** Everyone but you. */
  function draw(vp) {
    var pr = use(vp, -cam.y);
    range(cut.near, cut.solid);
    drawBuoys(pr);
  }
  function drawMirror(vp, flat) {
    // Not cut off at the water: the dark underneath of a hull is what the ripples beside it pick up.
    // A boat that is only a memory leaves the water as it is: no reflection.
    var pr = use(vp, flat - 0.12);
    range(0, cut.solid);
    drawBuoys(pr, true);
  }
  /** Boats that are only a memory: first where they are, then once over it in a thin colour, so nothing of them shows through itself. */
  function drawGhosts(vp) {
    if (cut.all <= cut.solid) {
      return;
    }
    var pr = use(vp, -cam.y);
    // They shine a little by themselves and cast no shade: there and not there.
    gl.uniform3f(pr.u.uSunCol, 0.24, 0.25, 0.26);
    gl.uniform3f(pr.u.uSky, 1.02, 1.05, 1.10);
    gl.uniform3f(pr.u.uGnd, 0.52, 0.56, 0.66);
    gl.colorMask(false, false, false, false);
    gl.depthMask(true);
    range(cut.solid, cut.all);
    gl.colorMask(true, true, true, true);
    gl.depthMask(false);
    gl.enable(gl.BLEND);
    gl.blendColor(0, 0, 0, 0.54 + 0.07 * Math.sin(t * 2.2));
    gl.blendFunc(gl.CONSTANT_ALPHA, gl.ONE_MINUS_CONSTANT_ALPHA);
    range(cut.solid, cut.all);
    gl.disable(gl.BLEND);
    gl.depthMask(true);
  }
  var box = new Float32Array(3 * 14);
  function drawMe(vp) {
    use(vp, -cam.y);
    range(0, cut.near);
  }
  /** Your own boat, sharper than the world round it. */
  function closeUp(vp) {
    var c = Math.cos(me.h);
    var s = Math.sin(me.h);
    var n = 0;
    function add(x, y, z) {
      box[n++] = me.x - cam.x + x * c + z * s;
      box[n++] = y - cam.y;
      box[n++] = me.z - cam.z + x * s - z * c;
    }
    var bow = Crew.NOSE + (me.seats - 1) * Crew.STEP + 0.1;
    var top = 1.22;
    var last = (me.seats - 1) * Crew.STEP;
    for (var k = -1; k <= 1; k += 2) {
      add(k * 2.95, 0.55, -1.9);
      add(k * 2.95, 0.55, last + 1.9);
      add(k * 2.95, -0.1, -1.9);
      add(k * 2.95, -0.1, last + 1.9);
      add(k * 0.32, top, -0.75);
      add(k * 0.32, top, last + 1.15);
    }
    add(0, 0, bow);
    add(0, 0, -Crew.TAIL - 0.1);
    Picture.closeUp(vp, box, n / 3, drawMe);
  }

  return { init: init, feed: feed, move: move, lay: lay, draw: draw, drawMirror: drawMirror, drawGhosts: drawGhosts, closeUp: closeUp, party: party, boats: boats, me: me, D: D,
    again: function () { buoyAt = 1e9; } };
})();
