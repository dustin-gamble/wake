'use strict';

/**
 * SPACE's rules: the flight path, the raiders, the gunship, shots and shields. No drawing here -
 * space.js reads the state and turns Game.events into effects.
 *
 * Rowing is the only input:
 *   - Every drive acts (its moment and its k come from Java, STARSHIP / FIRE BRIGADE's detector):
 *     with an enemy in gun range it fires, with nothing in reach it lights the afterburner instead.
 *     k is that stroke's power over the rower's typical; k >= 1.25 is a heavy shot.
 *   - The space between waves is a distance, not a wait: boosting brings the next wave sooner.
 *   - The coasted boat speed is your speed. The target flees at a fraction of the rower's typical
 *     speed, so steady rowing closes the gap, harder rowing closes it fast, and resting lets it go.
 *   - The guns only fire inside gun range. Damage counts when the bolt arrives, never when an animation
 *     ends.
 *   - Shields recharge while you keep rowing. If they fail you limp (slower, smoking, streak lost)
 *     until rowing brings them back. Nobody game-overs.
 *   - Every fourth wave a gunship: its shield only drops after ten seconds of surge, and then every
 *     shot hurts it double for twelve seconds.
 */

var Game = (function () {
  /* ---------------- tuning ---------------- */

  var G = 40;                 // space metres per boat metre: 3.85 m/s rowing is 154 m/s here
  // The fight happens at 60-160 m, where a raider is 110-300 px across: further out it is a speck.
  var RANGE = 160;            // guns reach this far
  var MIN_GAP = 60;           // never closer than this to a raider
  var GUNSHIP_GAP = 150;      // nor this to the gunship, which would fill the screen
  var START_GAP = 180;
  var debugGap = 0;
  var LOSE_GAP = 700;         // a target this far ahead turns and comes at you instead
  // Player bolts take 0.25-0.4 s whatever the range, so every shot is seen to fly (8-12 frames).
  var BOLT_T0 = 0.25;
  var BOLT_T1 = 0.4;
  var FOE_BOLT_V = 260;       // slow enough to see coming
  var HEAVY_K = 1.25;
  var SURGE_K = 1.12;         // a stroke this far over typical counts toward the gunship's surge
  var SURGE_SECONDS = 10;
  var SHIELD_DOWN_SECONDS = 12;
  var REST_AFTER = 8;         // seconds without a stroke before the raiders back off
  var LAUNCH_STROKES = 3;
  // The afterburner: extra speed on top of the boat's own, bleeding off over BOOST_TAU seconds, so
  // one boost is worth about (speed added x BOOST_TAU) metres.
  var BOOST_TAU = 1.0;
  var BOOST_V = 150;          // m/s a typical pull adds: it doubles the fighter's speed for a moment
  var BOOST_MAX = 280;
  var BOOST_STAND_OFF = 115;  // chasing, a boost carries you to here and no closer
  var NEXT_WAVE_M = 800;      // open space to cross between waves: ~5.5 s of rowing, ~3.5 s boosted
  var DRIFT_V = 90;           // ...and the least it closes at, so a rest is never a dead end

  /* ---------------- the path: a loop round the station, arc-length parametrised ---------------- */

  var PATH_STEP = 8;
  var path = null;            // Float32Array of x,y,z every PATH_STEP metres
  var pathN = 0;
  var LEN = 0;

  // A long loop laid along the planet's bearing, 8 km end to end. The outbound leg flies straight at
  // the planet's lava limb and its ring; the far turn swings the ring across the screen; the inbound
  // leg runs at the station, passes it about 700 m off its flank, and turns tight behind its stern.
  // Modelled from the chase camera over the whole loop: something big sits behind the fight about
  // 75% of the way round (the old figure of eight, whose lobes ran across the planet's bearing: 60%).
  // Tightest turn 410 m, nearest the station's centre 700 m.
  var AZ = Math.atan2(0.34, 0.87);
  var UX = Math.sin(AZ);
  var UZ = Math.cos(AZ);
  function rawPath(t, out) {
    var c = Math.cos(t);
    var u = 3000 + 4000 * c;
    var w = 800 * Math.sin(t) * (1 + 0.6 * c * c);
    out[0] = UX * u + UZ * w;
    out[1] = 120 + 100 * Math.cos(2 * t) + 45 * Math.sin(3 * t + 0.5);
    out[2] = UZ * u - UX * w;
  }
  var START_T = 1.7;          // on the inbound leg, the station 2.5 km ahead

  function buildPath() {
    var N = 6000;
    var pts = new Float64Array((N + 1) * 3);
    var cum = new Float64Array(N + 1);
    var p = [0, 0, 0];
    for (var i = 0; i <= N; i++) {
      rawPath((i / N) * Math.PI * 2, p);
      pts[i * 3] = p[0];
      pts[i * 3 + 1] = p[1];
      pts[i * 3 + 2] = p[2];
      if (i > 0) {
        var dx = p[0] - pts[i * 3 - 3];
        var dy = p[1] - pts[i * 3 - 2];
        var dz = p[2] - pts[i * 3 - 1];
        cum[i] = cum[i - 1] + Math.sqrt(dx * dx + dy * dy + dz * dz);
      }
    }
    LEN = cum[N];
    pathN = Math.floor(LEN / PATH_STEP);
    path = new Float32Array(pathN * 3);
    var j = 0;
    for (var k = 0; k < pathN; k++) {
      var s = k * PATH_STEP;
      while (j < N - 1 && cum[j + 1] < s) {
        j++;
      }
      var f = (s - cum[j]) / Math.max(1e-6, cum[j + 1] - cum[j]);
      path[k * 3] = pts[j * 3] + (pts[j * 3 + 3] - pts[j * 3]) * f;
      path[k * 3 + 1] = pts[j * 3 + 1] + (pts[j * 3 + 4] - pts[j * 3 + 1]) * f;
      path[k * 3 + 2] = pts[j * 3 + 2] + (pts[j * 3 + 5] - pts[j * 3 + 2]) * f;
    }
  }

  /** Arc length of the path sample nearest rawPath(t). */
  function nearestS(t) {
    var p = [0, 0, 0];
    rawPath(t, p);
    var best = 0;
    var bd = 1e18;
    for (var k = 0; k < pathN; k++) {
      var dx = path[k * 3] - p[0];
      var dy = path[k * 3 + 1] - p[1];
      var dz = path[k * 3 + 2] - p[2];
      var d = dx * dx + dy * dy + dz * dz;
      if (d < bd) {
        bd = d;
        best = k;
      }
    }
    return best * PATH_STEP;
  }

  function pathAt(s, out) {
    var u = s / PATH_STEP;
    u = ((u % pathN) + pathN) % pathN;
    var i = Math.floor(u);
    var f = u - i;
    var i2 = (i + 1) % pathN;
    out[0] = path[i * 3] + (path[i2 * 3] - path[i * 3]) * f;
    out[1] = path[i * 3 + 1] + (path[i2 * 3 + 1] - path[i * 3 + 1]) * f;
    out[2] = path[i * 3 + 2] + (path[i2 * 3 + 2] - path[i * 3 + 2]) * f;
    return out;
  }

  var ta = [0, 0, 0];
  var tb = [0, 0, 0];

  /** The path's frame at s: tangent T, left L, up U (U kept near world up). */
  function frameAt(s, fr) {
    pathAt(s - 12, ta);
    pathAt(s + 12, tb);
    var tx = tb[0] - ta[0];
    var ty = tb[1] - ta[1];
    var tz = tb[2] - ta[2];
    var tl = Math.sqrt(tx * tx + ty * ty + tz * tz) || 1;
    tx /= tl; ty /= tl; tz /= tl;
    // left = up x forward, with world up
    var lx = tz;
    var ly = 0;
    var lz = -tx;
    var ll = Math.sqrt(lx * lx + lz * lz) || 1;
    lx /= ll; lz /= ll;
    // up = forward x left
    var ux = ty * lz - tz * ly;
    var uy = tz * lx - tx * lz;
    var uz = tx * ly - ty * lx;
    fr.T[0] = tx; fr.T[1] = ty; fr.T[2] = tz;
    fr.L[0] = lx; fr.L[1] = ly; fr.L[2] = lz;
    fr.U[0] = ux; fr.U[1] = uy; fr.U[2] = uz;
    return fr;
  }

  function newFrame() {
    return { T: [0, 0, 1], L: [1, 0, 0], U: [0, 1, 0] };
  }

  /** Turn of the path at s, signed (+ = turning left), radians per metre. */
  function turnAt(s) {
    var f0 = frameAt(s - 60, frA);
    var tx0 = f0.T[0];
    var tz0 = f0.T[2];
    var f1 = frameAt(s + 60, frA);
    var cr = tz0 * f1.T[0] - tx0 * f1.T[2];
    return -cr / 120;
  }

  var frA = newFrame();

  /* ---------------- state ---------------- */

  var input = {
    speed: 0,        // coasted boat speed, m/s
    typS: 3.85,
    typW: 129,
    strokes: 0,      // strokes since the screen opened
    lastStrokeT: -100,
    k: 1,            // the last shot's k
    lastShotT: -100,
    fresh: false
  };

  var player = {
    s: 0, lx: 0, ly: 0, vlx: 0, vly: 0,
    pos: [0, 0, 0], F: [0, 0, 1], U: [0, 1, 0], L: [1, 0, 0], bank: 0, v: 0,
    shield: 100, down: false, flash: 0, hits: [], limp: 0, recoil: 0, gunSide: 0, eng: 1,
    boost: 0,      // m/s the afterburner is adding right now
    burn: 0        // 0..1.3, the afterburner as it looks (plume, camera, streaks)
  };
  for (var ph = 0; ph < 3; ph++) {
    player.hits.push({ x: 0, y: 0, z: 1, age: 9 });
  }

  var MAXF = 8;
  var foes = [];
  for (var fi = 0; fi < MAXF; fi++) {
    foes.push({
      on: false, id: fi, kind: 'raider', mode: 'form', d: 0, lx: 0, ly: 0, tlx: 0, tly: 0, vlx: 0, vly: 0,
      pos: [0, 0, 0], F: [0, 0, 1], U: [0, 1, 0], L: [1, 0, 0], bank: 0, hp: 1, hpMax: 1, flash: 0,
      fireAt: 0, strafeT: 0, slot: 0, phase: 0, dying: 0, warp: 0, shieldUp: false, hits: [],
      v: 0, side: 1, burst: 0, burstAt: 0
    });
    for (var fh = 0; fh < 3; fh++) {
      foes[fi].hits.push({ x: 0, y: 0, z: 1, age: 9 });
    }
  }

  var MAXB = 48;
  var bolts = [];
  for (var bi = 0; bi < MAXB; bi++) {
    bolts.push({ on: false, mine: true, heavy: false, k: 1, t: 0, T: 1, sx: 0, sy: 0, sz: 0, foe: null, hit: false,
      ox: 0, oy: 0, oz: 0, x: 0, y: 0, z: 0, dx: 0, dy: 0, dz: 1, over: 0, dmg: 0, shielded: false, gun: 0,
      twin: false, ex: 0, ey: 0, ez: 0 });
  }
  var boltNext = 0;

  // Events for the renderer: a ring of small records, reused.
  var MAXE = 64;
  var events = [];
  for (var ei = 0; ei < MAXE; ei++) {
    events.push({ type: '', x: 0, y: 0, z: 0, a: 0, b: 0, ref: null, text: '' });
  }
  var evHead = 0;
  var evTail = 0;

  function emit(type, x, y, z, a, b, ref, text) {
    var e = events[evHead];
    evHead = (evHead + 1) % MAXE;
    if (evHead === evTail) {
      evTail = (evTail + 1) % MAXE;   // drop the oldest rather than grow
    }
    e.type = type;
    e.x = x;
    e.y = y;
    e.z = z;
    e.a = a || 0;
    e.b = b || 0;
    e.ref = ref || null;
    e.text = text || '';
  }

  /** The next event, or null. The record is reused: copy what you need. */
  function nextEvent() {
    if (evTail === evHead) {
      return null;
    }
    var e = events[evTail];
    evTail = (evTail + 1) % MAXE;
    return e;
  }

  var hud = {
    wave: 0, best: 0, kills: 0, lifeKills: 0, streak: 0, bestStreak: 0, left: 0, total: 0,
    gap: 0, gapRate: 0, inRange: false, target: null, surge: 0, gunship: false, shieldDownT: 0,
    phase: 'launch', launchLeft: LAUNCH_STROKES, resting: false, ahead: 0, lastMiss: '', missT: -100,
    shots: 0, hitsLanded: 0, boosts: 0
  };

  var game = {
    t: 0, wave: 0, phase: 'launch', ahead: 0, target: null, gap: START_GAP, gapRate: 0,
    startStrokes: -1, surge: 0, shieldDownT: 0, waveKills: 0, waveTotal: 0, gunshipDeathT: -1,
    gunshipBooms: 0, lastFoeFire: 0
  };

  var rng = new Bake.Rand(Date.now() & 0x7fffffff);

  function rand() {
    return rng.next();
  }

  /* ---------------- helpers ---------------- */

  var frP = newFrame();
  var frE = newFrame();
  var tp = [0, 0, 0];

  function setBasis(o, fx, fy, fz, upx, upy, upz, bank) {
    var fl = Math.sqrt(fx * fx + fy * fy + fz * fz) || 1;
    fx /= fl; fy /= fl; fz /= fl;
    // left = up x forward
    var lx = upy * fz - upz * fy;
    var ly = upz * fx - upx * fz;
    var lz = upx * fy - upy * fx;
    var ll = Math.sqrt(lx * lx + ly * ly + lz * lz) || 1;
    lx /= ll; ly /= ll; lz /= ll;
    // up = forward x left
    var ux = fy * lz - fz * ly;
    var uy = fz * lx - fx * lz;
    var uz = fx * ly - fy * lx;
    // bank: roll about forward (positive rolls the left wing up)
    var c = Math.cos(bank);
    var s = Math.sin(bank);
    o.F[0] = fx; o.F[1] = fy; o.F[2] = fz;
    o.U[0] = ux * c + lx * s; o.U[1] = uy * c + ly * s; o.U[2] = uz * c + lz * s;
    o.L[0] = lx * c - ux * s; o.L[1] = ly * c - uy * s; o.L[2] = lz * c - uz * s;
  }

  function placeOnPath(o, s, lx, ly, fr) {
    frameAt(s, fr);
    pathAt(s, tp);
    o.pos[0] = tp[0] + fr.L[0] * lx + fr.U[0] * ly;
    o.pos[1] = tp[1] + fr.L[1] * lx + fr.U[1] * ly;
    o.pos[2] = tp[2] + fr.L[2] * lx + fr.U[2] * ly;
  }

  function dist(a, b) {
    var dx = a[0] - b[0];
    var dy = a[1] - b[1];
    var dz = a[2] - b[2];
    return Math.sqrt(dx * dx + dy * dy + dz * dz);
  }

  /* ---------------- waves ---------------- */

  // Typical rowing closes on a wave-1 raider at ~20 m/s (the coasted boat speed averages below the
  // peak), so the fight comes in to 60-150 m; by wave 10 it takes a hard pull to gain.
  function fleeFactor(w) {
    return Math.min(1.0, 0.77 + 0.025 * (w - 1));
  }

  function raiderHp(w) {
    return Math.min(3.0, 0.9 + 0.22 * (w - 1));
  }

  function isGunshipWave(w) {
    return w > 0 && w % 4 === 0;
  }

  function startWave(w) {
    game.wave = w;
    game.phase = 'fight';
    game.waveKills = 0;
    game.surge = 0;
    game.shieldDownT = 0;
    game.gunshipDeathT = -1;
    var n;
    var gs = isGunshipWave(w);
    var slot = 0;
    for (var i = 0; i < MAXF; i++) {
      foes[i].on = false;
    }
    if (gs) {
      spawn(0, 'gunship', START_GAP + 120, 0, 18, 'target');
      n = Math.min(1 + Math.floor(w / 4), 3);
      for (var e = 0; e < n; e++) {
        spawn(1 + e, 'raider', START_GAP + 200 + e * 90, (e % 2 ? -1 : 1) * (70 + e * 25), (e % 2 ? 22 : -14), 'form');
      }
      game.waveTotal = 1 + n;
      game.target = foes[0];
      game.gap = foes[0].d;
      emit('banner', 0, 0, 0, 3.2, 0, null, 'WAVE ' + w + ' · GUNSHIP');
      emit('say', 0, 0, 0, 4.5, 0, null, 'SURGE FOR 10 SECONDS TO BREAK ITS SHIELD');
    } else {
      n = Math.min(2 + Math.floor(w / 2), 6);
      for (var r = 0; r < n; r++) {
        spawn(r, 'raider', START_GAP + r * 85, r === 0 ? 0 : (r % 2 ? -1 : 1) * (45 + r * 22), r === 0 ? 0 : ((r % 3) - 1) * 18,
          r === 0 ? 'target' : 'form');
        slot++;
      }
      game.waveTotal = n;
      game.target = foes[0];
      game.gap = foes[0].d;
      emit('banner', 0, 0, 0, 2.6, 0, null, 'WAVE ' + w);
    }
    hud.wave = w;
    if (w > hud.best) {
      hud.best = w;
    }
    emit('wave', 0, 0, 0, w, 0, null, '');
  }

  function spawn(i, kind, d, lx, ly, mode) {
    var f = foes[i];
    f.on = true;
    f.kind = kind;
    f.mode = mode;
    f.d = d;
    f.lx = lx;
    f.ly = ly;
    f.tlx = lx;
    f.tly = ly;
    f.vlx = 0;
    f.vly = 0;
    f.slot = i;
    f.phase = rand() * 10;
    f.side = rand() < 0.5 ? -1 : 1;
    f.hpMax = kind === 'gunship' ? 9 + 3 * (game.wave / 4 - 1) : raiderHp(game.wave);
    f.hp = f.hpMax;
    f.flash = 0;
    f.dying = 0;
    f.warp = 1;
    f.shieldUp = kind === 'gunship';
    f.fireAt = game.t + 2.5 + rand() * 3;
    f.strafeT = 0;
    f.burst = 0;
    for (var h = 0; h < 3; h++) {
      f.hits[h].age = 9;
    }
    placeFoe(f, 0);
    emit('warp', f.pos[0], f.pos[1], f.pos[2], kind === 'gunship' ? 3 : 1, 0, f, '');
  }

  function liveFoes() {
    var n = 0;
    for (var i = 0; i < MAXF; i++) {
      if (foes[i].on && foes[i].dying === 0) {
        n++;
      }
    }
    return n;
  }

  /**
   * The next target: the gunship while it lives, else the nearest raider flying ahead in the
   * formation. One making a pass at you is left alone until it has rejoined, so nothing ever jumps.
   */
  function minGap(f) {
    return f.kind === 'gunship' ? GUNSHIP_GAP : MIN_GAP;
  }

  function pickTarget() {
    var best = null;
    for (var i = 0; i < MAXF; i++) {
      var f = foes[i];
      if (!f.on || f.dying > 0) {
        continue;
      }
      if (f.kind === 'gunship') {
        best = f;
        break;
      }
      if (f.mode !== 'form' && f.mode !== 'target') {
        continue;
      }
      if (f.d > MIN_GAP && (!best || f.d < best.d)) {
        best = f;
      }
    }
    if (!best) {
      // Only stragglers left: a raider overtaking to rejoin becomes the target where it is (its
      // distance carries over, so nothing jumps). A strafer mid-pass is left to finish it.
      for (i = 0; i < MAXF; i++) {
        f = foes[i];
        if (f.on && !(f.dying > 0) && f.mode === 'rejoin' && f.d > MIN_GAP && (!best || f.d < best.d)) {
          best = f;
        }
      }
    }
    game.target = best;
    if (best) {
      best.mode = 'target';
      if (best.d < minGap(best)) {
        best.d = minGap(best);
      }
      game.gap = best.d;
      game.gapRate = 0;
    }
  }

  /* ---------------- the shot ---------------- */

  /** Flight time for a bolt to a target this far away: 0.25 s close, 0.4 s at the edge of range. */
  function boltTime(range) {
    return BOLT_T0 + (BOLT_T1 - BOLT_T0) * Math.max(0, Math.min(1, (range - MIN_GAP) / (RANGE - MIN_GAP)));
  }

  /**
   * A drive landed in Java with power k (over typical). Called from the feed. An enemy in reach gets
   * the guns; otherwise the stroke goes to the engines (the rower: "rather than shooting if no
   * enemies, have it boost in propulsion").
   */
  function fire(k) {
    input.k = k;
    input.lastShotT = game.t;
    var heavy = k >= HEAVY_K;
    var tgt = game.phase === 'fight' ? game.target : null;
    if (tgt && (!tgt.on || tgt.dying > 0)) {
      tgt = null;
    }
    var P = player;
    var range = tgt ? dist(P.pos, tgt.pos) : 0;
    if (!tgt || range > RANGE + (heavy ? 30 : 0)) {
      boost(k, range);
      return;
    }
    hud.shots++;
    var evade = tgt.kind === 'raider' && !heavy ? Math.min(0.28, 0.04 * (game.wave - 1)) * (range < 110 ? 0.5 : 1) : 0;
    var hit = rand() >= evade;
    var T = boltTime(range);
    var ox = (rand() - 0.5) * 2;
    var oy = (rand() - 0.5) * 2;
    // Both wing guns fire together. The left bolt carries the shot (damage, score, callout); the
    // right one is its twin and only makes light. They arrive together.
    for (var g = 0; g < 2; g++) {
      var b = bolts[boltNext];
      boltNext = (boltNext + 1) % MAXB;
      b.on = true;
      b.mine = true;
      b.twin = g === 1;
      b.heavy = heavy;
      b.k = k;
      b.t = 0;
      b.gun = g;
      b.foe = tgt;
      b.shielded = false;
      var gx = g ? -6.15 : 6.15;
      b.sx = P.pos[0] + P.L[0] * gx + P.U[0] * -0.34 + P.F[0] * 1.2;
      b.sy = P.pos[1] + P.L[1] * gx + P.U[1] * -0.34 + P.F[1] * 1.2;
      b.sz = P.pos[2] + P.L[2] * gx + P.U[2] * -0.34 + P.F[2] * 1.2;
      b.hit = hit;
      b.dmg = b.twin ? 0 : k * (heavy ? 1.5 : 1);
      b.over = 0;
      b.T = T;
      // a miss passes beside the target
      b.ox = ox + (g ? -0.15 : 0.15);
      b.oy = oy;
      b.oz = 0;
      emit('muzzle', b.sx, b.sy, b.sz, g, heavy ? 1 : 0, null, '');
    }
    if (!hit) {
      hud.lastMiss = 'jink';
      hud.missT = game.t;
    }
    player.recoil = 1;
  }

  /**
   * The afterburner. range: metres to a target out of gun range, or 0 with nothing to chase. Chasing,
   * the added speed is trimmed to arrive in gun range rather than shoot past it.
   */
  function boost(k, range) {
    var P = player;
    var add = BOOST_V * k;
    if (range > 0) {
      add = Math.min(add, Math.max(50, (range - BOOST_STAND_OFF) / BOOST_TAU - P.boost));
    }
    P.boost = Math.min(BOOST_MAX, P.boost + add);
    P.burn = Math.min(1.3, Math.max(P.burn, 0.5 + 0.5 * k));
    hud.boosts++;
    emit('boost', P.pos[0], P.pos[1], P.pos[2], k, range > 0 ? 1 : 0, null, '');
  }

  function stepBolts(dt) {
    for (var i = 0; i < MAXB; i++) {
      var b = bolts[i];
      if (!b.on) {
        continue;
      }
      b.t += dt;
      var u = Math.min(1, b.t / b.T);
      var f = b.foe;
      var tx;
      var ty;
      var tz;
      if (b.mine) {
        var P = player;
        if (f && f.on) {
          // aim point: the target, or beside it for a miss, or short of it out of range
          var sc = b.hit ? 0 : (f.kind === 'gunship' ? 30 : 9);
          tx = f.pos[0] + (f.L[0] * b.ox + f.U[0] * b.oy) * sc;
          ty = f.pos[1] + (f.L[1] * b.ox + f.U[1] * b.oy) * sc;
          tz = f.pos[2] + (f.L[2] * b.ox + f.U[2] * b.oy) * sc;
          var range = dist(P.pos, f.pos);
          if (range > RANGE + 30 && !b.hit) {
            var k = (RANGE + 30) / range;
            tx = b.sx + (tx - b.sx) * k;
            ty = b.sy + (ty - b.sy) * k;
            tz = b.sz + (tz - b.sz) * k;
          }
        } else {
          tx = b.sx + P.F[0] * (RANGE + 30);
          ty = b.sy + P.F[1] * (RANGE + 30);
          tz = b.sz + P.F[2] * (RANGE + 30);
        }
        // the start rides with the ship so the bolt leaves the gun, not the empty space behind it
        var nx = b.sx + P.F[0] * P.v * b.t;
        var ny = b.sy + P.F[1] * P.v * b.t;
        var nz = b.sz + P.F[2] * P.v * b.t;
        b.x = nx + (tx - nx) * u;
        b.y = ny + (ty - ny) * u;
        b.z = nz + (tz - nz) * u;
        var dx = tx - nx;
        var dy = ty - ny;
        var dz = tz - nz;
        var dl = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
        b.dx = dx / dl;
        b.dy = dy / dl;
        b.dz = dz / dl;
        if (b.t >= b.T && b.over === 0) {
          b.over = 1;
          land(b);
        }
        if (b.t > b.T + (b.hit ? 0 : 0.25)) {
          b.on = false;
        }
      } else {
        // a raider's bolt at the player
        var Q = player;
        tx = Q.pos[0] + (Q.L[0] * b.ox + Q.U[0] * b.oy) * (b.hit ? 0 : 14);
        ty = Q.pos[1] + (Q.L[1] * b.ox + Q.U[1] * b.oy) * (b.hit ? 0 : 14);
        tz = Q.pos[2] + (Q.L[2] * b.ox + Q.U[2] * b.oy) * (b.hit ? 0 : 14);
        // the start rides along the path with the shooter, so the bolt comes from the raider at you
        var ex = b.sx + b.ex * b.t;
        var ey = b.sy + b.ey * b.t;
        var ez = b.sz + b.ez * b.t;
        b.x = ex + (tx - ex) * u;
        b.y = ey + (ty - ey) * u;
        b.z = ez + (tz - ez) * u;
        var ddx = tx - ex;
        var ddy = ty - ey;
        var ddz = tz - ez;
        var ddl = Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz) || 1;
        b.dx = ddx / ddl;
        b.dy = ddy / ddl;
        b.dz = ddz / ddl;
        if (b.t >= b.T && b.over === 0) {
          b.over = 1;
          landOnPlayer(b);
        }
        if (b.t > b.T + (b.hit ? 0 : 0.5)) {
          b.on = false;
        }
      }
    }
  }

  /** The player's bolt arrives: this is where the score is decided. */
  function land(b) {
    var f = b.foe;
    if (b.twin) {
      if (b.hit && f && f.on && !(f.dying > 0)) {
        emit('spark', b.x, b.y, b.z, b.heavy ? 1 : 0, f.kind === 'gunship' && f.shieldUp ? 1 : 0, f, '');
      }
      return;
    }
    if (!f || !f.on || f.dying > 0) {
      emit('fizzle', b.x, b.y, b.z, 0, 0, null, '');
      return;
    }
    if (!b.hit) {
      emit('whiff', b.x, b.y, b.z, 0, 0, f, '');
      return;
    }
    hud.hitsLanded++;
    if (f.kind === 'gunship' && f.shieldUp) {
      shieldHit(f, b.x, b.y, b.z);
      emit('deflect', b.x, b.y, b.z, b.heavy ? 1 : 0, 0, f, '');
      return;
    }
    var dmg = b.dmg * (f.kind === 'gunship' ? 2 : 1);
    f.hp -= dmg;
    f.flash = 1;
    emit('hit', b.x, b.y, b.z, b.heavy ? 1 : 0, b.k, f, '');
    if (f.hp <= 0) {
      kill(f);
    }
  }

  function shieldHit(f, x, y, z) {
    var dx = x - f.pos[0];
    var dy = y - f.pos[1];
    var dz = z - f.pos[2];
    // into the bubble's own frame (x left, y up, z forward)
    var lx = dx * f.L[0] + dy * f.L[1] + dz * f.L[2];
    var ly = dx * f.U[0] + dy * f.U[1] + dz * f.U[2];
    var lz = dx * f.F[0] + dy * f.F[1] + dz * f.F[2];
    var h = oldestHit(f.hits);
    var l = Math.sqrt(lx * lx + ly * ly + lz * lz) || 1;
    h.x = lx / l;
    h.y = ly / l;
    h.z = lz / l;
    h.age = 0;
  }

  function oldestHit(hits) {
    var o = hits[0];
    for (var i = 1; i < hits.length; i++) {
      if (hits[i].age > o.age) {
        o = hits[i];
      }
    }
    return o;
  }

  function kill(f) {
    f.dying = f.kind === 'gunship' ? 1.8 : 0.001;
    game.waveKills++;
    hud.kills++;
    hud.lifeKills++;
    hud.streak++;
    if (hud.streak > hud.bestStreak) {
      hud.bestStreak = hud.streak;
    }
    if (f.kind === 'gunship') {
      game.gunshipDeathT = game.t;
      game.gunshipBooms = 0;
      emit('banner', 0, 0, 0, 3, 0, null, 'GUNSHIP DESTROYED');
    } else {
      emit('boom', f.pos[0], f.pos[1], f.pos[2], 1, 0, f, '');
      f.on = false;
    }
    emit('kill', f.pos[0], f.pos[1], f.pos[2], f.kind === 'gunship' ? 1 : 0, hud.streak, f, '');
    if (game.target === f) {
      game.target = null;
    }
  }

  /* ---------------- the raiders shoot back ---------------- */

  function foeFire(f, gunship) {
    var b = bolts[boltNext];
    boltNext = (boltNext + 1) % MAXB;
    b.on = true;
    b.mine = false;
    b.heavy = gunship;
    b.t = 0;
    b.foe = f;
    b.over = 0;
    var gun = gunship ? (Math.floor(rand() * 4)) : (rand() < 0.5 ? 0 : 1);
    var m = Ships.get(f.kind);
    var g = m.guns[gun % m.guns.length];
    b.sx = f.pos[0] + f.L[0] * g[0] + f.U[0] * g[1] + f.F[0] * g[2];
    b.sy = f.pos[1] + f.L[1] * g[0] + f.U[1] * g[1] + f.F[1] * g[2];
    b.sz = f.pos[2] + f.L[2] * g[0] + f.U[2] * g[1] + f.F[2] * g[2];
    var rx = player.pos[0] - b.sx;
    var ry = player.pos[1] - b.sy;
    var rz = player.pos[2] - b.sz;
    b.T = Math.max(0.45, Math.sqrt(rx * rx + ry * ry + rz * rz) / FOE_BOLT_V);
    b.ex = f.F[0] * f.v;
    b.ey = f.F[1] * f.v;
    b.ez = f.F[2] * f.v;
    b.twin = false;
    var acc = Math.min(0.8, 0.45 + 0.035 * game.wave) * (input.resting ? 0.6 : 1);
    b.hit = rand() < acc;
    b.dmg = Math.min(18, (gunship ? 8 : 6) + 1.2 * game.wave);
    b.ox = (rand() - 0.5) * 2;
    b.oy = (rand() - 0.5) * 2;
    emit('foeMuzzle', b.sx, b.sy, b.sz, gunship ? 1 : 0, 0, f, '');
  }

  function landOnPlayer(b) {
    if (!b.hit) {
      emit('whizz', b.x, b.y, b.z, 0, 0, null, '');
      return;
    }
    var P = player;
    var dx = b.x - P.pos[0];
    var dy = b.y - P.pos[1];
    var dz = b.z - P.pos[2];
    // where it struck, in the fighter's own frame, from the direction it came
    var ix = -(b.dx * P.L[0] + b.dy * P.L[1] + b.dz * P.L[2]);
    var iy = -(b.dx * P.U[0] + b.dy * P.U[1] + b.dz * P.U[2]);
    var iz = -(b.dx * P.F[0] + b.dy * P.F[1] + b.dz * P.F[2]);
    void dx; void dy; void dz;
    var h = oldestHit(P.hits);
    var l = Math.sqrt(ix * ix + iy * iy + iz * iz) || 1;
    h.x = ix / l;
    h.y = iy / l;
    h.z = iz / l;
    h.age = 0;
    P.flash = 1;
    if (!P.down) {
      P.shield = Math.max(0, P.shield - b.dmg);
      if (P.shield <= 0) {
        P.down = true;
        hud.streak = 0;
        emit('banner', 0, 0, 0, 2.6, 1, null, 'SHIELDS DOWN');
        emit('say', 0, 0, 0, 4, 0, null, 'KEEP ROWING TO RECHARGE');
      }
    }
    emit('ouch', b.x, b.y, b.z, P.down ? 1 : 0, 0, null, '');
  }

  /* ---------------- motion ---------------- */

  /* Landmarks the chase leans toward: the planet (a direction) and the station (a place). */
  var landPlanet = [0.34, -0.36, 0.87];
  var landStation = [0, 0, 0];
  var frLook = newFrame();
  var lookP = [0, 0, 0];

  function setLandmarks(planetDir, stationPos) {
    landPlanet = planetDir;
    landStation = stationPos;
  }

  /**
   * Metres to slide the target sideways so a landmark a little off the nose sits behind it: the
   * fighter follows the target and the camera frames both, so the fight swings in front of the
   * station or the planet's limb instead of empty nebula. Visual only - the gap is untouched.
   */
  function lookBias(s, gap) {
    frameAt(s, frLook);
    pathAt(s, lookP);
    var T = frLook.T;
    var L = frLook.L;
    var dx = landStation[0] - lookP[0];
    var dy = landStation[1] - lookP[1];
    var dz = landStation[2] - lookP[2];
    var ds = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
    var hT = (dx * T[0] + dy * T[1] + dz * T[2]) / ds;
    var hL = (dx * L[0] + dy * L[1] + dz * L[2]) / ds;
    if (ds > 4500 || hT < 0.26) {
      // the station is far or behind: the planet, if it is ahead at all
      hT = landPlanet[0] * T[0] + landPlanet[1] * T[1] + landPlanet[2] * T[2];
      hL = landPlanet[0] * L[0] + landPlanet[1] * L[1] + landPlanet[2] * L[2];
      if (hT < 0.26) {
        return 0;
      }
    }
    var ang = Math.atan2(hL, hT);
    return Math.max(-1, Math.min(1, ang / 0.5)) * Math.min(40, gap * 0.27);
  }

  function placeFoe(f, dt) {
    var s = player.s + f.d;
    var t = game.t;
    if (f.mode === 'target') {
      // weave: wider and quicker in later waves, gentle for the gunship
      var amp = f.kind === 'gunship' ? 18 : Math.min(55, 16 + 4 * game.wave);
      var w = f.kind === 'gunship' ? 0.18 : 0.42 + 0.02 * game.wave;
      f.tlx = Math.sin(t * w + f.phase) * amp + Math.sin(t * w * 2.3 + f.phase * 2) * amp * 0.35
        + lookBias(s, f.d);
      f.tly = Math.sin(t * w * 0.8 + f.phase * 1.7) * amp * 0.45 + (f.kind === 'gunship' ? 16 : 6);
    } else if (f.mode === 'form') {
      var side = (f.slot % 2 ? -1 : 1);
      f.tlx = side * (55 + f.slot * 24) + Math.sin(t * 0.3 + f.phase) * 20;
      f.tly = ((f.slot % 3) - 1) * 22 + Math.sin(t * 0.37 + f.phase) * 10;
    }
    if (dt > 0) {
      // spring the lateral offsets toward their targets: it banks into the turns
      var kk = f.mode === 'strafe' ? 3.2 : 1.4;
      var ax = (f.tlx - f.lx) * kk * kk - f.vlx * 2 * kk;
      var ay = (f.tly - f.ly) * kk * kk - f.vly * 2 * kk;
      f.vlx += ax * dt;
      f.vly += ay * dt;
      f.lx += f.vlx * dt;
      f.ly += f.vly * dt;
    }
    placeOnPath(f, s, f.lx, f.ly, frE);
    var v = Math.max(20, f.v);
    var dir = f.mode === 'strafe' ? -1 : 1;
    var fx = frE.T[0] * dir + (frE.L[0] * f.vlx + frE.U[0] * f.vly) / v;
    var fy = frE.T[1] * dir + (frE.L[1] * f.vlx + frE.U[1] * f.vly) / v;
    var fz = frE.T[2] * dir + (frE.L[2] * f.vlx + frE.U[2] * f.vly) / v;
    var bankT = Math.max(-1.1, Math.min(1.1, -f.vlx * 0.022 * dir + turnAt(s) * 160 * dir));
    if (f.kind === 'gunship') {
      bankT *= 0.35;
    }
    f.bank += (bankT - f.bank) * Math.min(1, dt * 3);
    setBasis(f, fx, fy, fz, frE.U[0], frE.U[1], frE.U[2], f.bank);
  }

  function stepFoes(dt, vP) {
    var w = game.wave;
    var resting = input.resting;
    var vE = input.typS * G * fleeFactor(Math.max(1, w));
    if (resting) {
      vE *= 0.35;   // they regroup while the rower rests
    }
    for (var i = 0; i < MAXF; i++) {
      var f = foes[i];
      if (!f.on) {
        continue;
      }
      f.flash = Math.max(0, f.flash - dt * 6);
      f.warp = Math.max(0, f.warp - dt * 1.6);
      for (var h = 0; h < 3; h++) {
        f.hits[h].age += dt * 1.4;
      }
      if (f.dying > 0) {
        // the gunship breaks up: blasts across the hull, then the big one
        f.dying -= dt;
        if (f.kind === 'gunship') {
          var since = game.t - game.gunshipDeathT;
          if (game.gunshipBooms < 6 && since > game.gunshipBooms * 0.28) {
            game.gunshipBooms++;
            emit('boom', f.pos[0] + (rand() - 0.5) * 40, f.pos[1] + (rand() - 0.5) * 14, f.pos[2] + (rand() - 0.5) * 50,
              0.9, 0, f, '');
          }
          if (f.dying <= 0) {
            emit('boom', f.pos[0], f.pos[1], f.pos[2], 3.2, 1, f, '');
            f.on = false;
          }
        }
        f.d += (vE * 0.6 - vP) * dt;
        placeFoe(f, dt);
        continue;
      }
      if (f.mode === 'target') {
        var speed = f.kind === 'gunship' ? vE * 0.92 : vE;
        f.v = speed;
        game.gap += (speed - vP) * dt;
        if (game.gap < minGap(f)) {
          game.gap = minGap(f);
        }
        if (debugGap > 0) {
          game.gap = debugGap;   // the harness holds a range to check the framing
        }
        f.d = game.gap;
        if (game.gap > LOSE_GAP && f.kind === 'raider' && !resting) {
          // it got away: it turns and comes back at you
          f.mode = 'strafe';
          f.strafeT = 0;
          f.burst = 3;
          f.burstAt = game.t + 0.6;
          // the pass goes wide of us and over: through the chase camera it was a wing filling a corner
          f.tlx = player.lx + f.side * 50;
          f.tly = player.ly + 20;
          emit('say', 0, 0, 0, 2.5, 0, null, 'IT GOT AWAY — HERE IT COMES');
          game.target = null;
        } else if (game.gap > LOSE_GAP) {
          game.gap = LOSE_GAP;
          f.d = LOSE_GAP;
        }
      } else if (f.mode === 'form') {
        f.v = vE;
        var tgtD = (game.target ? game.gap : START_GAP) + 30 + f.slot * 28;
        f.d += (tgtD - f.d) * Math.min(1, dt * 0.5);
        // now and then one peels off for a pass at you
        if (!resting && game.t > f.strafeT + 9 && game.phase === 'fight' && w >= 2 && rand() < dt * (0.05 + 0.012 * w)) {
          f.mode = 'strafe';
          f.burst = 2 + Math.floor(w / 3);
          f.burstAt = game.t + 0.5;
          f.tlx = player.lx + f.side * (44 + rand() * 20);
          f.tly = player.ly + 16 + rand() * 12;
        }
      } else if (f.mode === 'strafe') {
        // head-on at a closing speed of ~300 m/s, past, and away behind
        f.v = 160;
        f.d -= 300 * dt;
        if (f.d < -350) {
          f.mode = 'rejoin';
          f.tlx = -f.side * (60 + rand() * 30);
          f.tly = 25 + rand() * 15;
        }
      } else if (f.mode === 'rejoin') {
        // overtake on the far side and take its place in the formation
        f.v = vE;
        // with nothing else to shoot at, it hurries back into the fight
        f.d += (game.target ? 140 : 260) * dt;
        var slotD = (game.target ? game.gap : START_GAP) + 30 + f.slot * 28;
        if (f.d > slotD - 10) {
          f.mode = 'form';
          f.strafeT = game.t;
        }
      }
      // shooting
      if (game.phase === 'fight' && !resting) {
        if (f.mode === 'strafe' && f.burst > 0 && game.t > f.burstAt && f.d > 60 && f.d < 700) {
          foeFire(f, false);
          f.burst--;
          f.burstAt = game.t + 0.35;
        } else if (f.kind === 'gunship' && game.t > f.fireAt && f.d < 900) {
          foeFire(f, true);
          f.fireAt = game.t + Math.max(1.1, 2.6 - 0.1 * w) * (0.7 + rand() * 0.6);
        } else if (f.mode === 'form' && game.t > f.fireAt && f.d < 1000) {
          foeFire(f, false);
          f.fireAt = game.t + Math.max(2.8, 6.5 - 0.3 * w) * (0.7 + rand() * 0.6);
        } else if (f.mode === 'target' && f.kind === 'raider' && w >= 3 && game.t > f.fireAt && game.gap < 500) {
          // a flick of the tail gun
          foeFire(f, false);
          f.fireAt = game.t + Math.max(3.2, 8 - 0.35 * w) * (0.7 + rand() * 0.6);
        }
      }
      placeFoe(f, dt);
    }
  }

  function stepPlayer(dt) {
    var P = player;
    var boat = input.speed;
    var v = boat * G;
    if (game.phase === 'launch') {
      v = Math.max(v, 38);   // idling along before the first strokes
    }
    P.boost *= Math.exp(-dt / BOOST_TAU);
    P.burn = Math.max(0, P.burn - dt * 0.75);
    v = (v + P.boost) * (P.down ? 0.72 : 1);
    P.v += (v - P.v) * Math.min(1, dt * 6);
    P.s += P.v * dt;
    if (P.s > LEN * 1000) {
      P.s -= LEN * 1000;
    }
    // follow the target's line: the fighter turns after it, a beat behind
    var tg = game.target;
    var wlx = tg ? tg.lx * 0.82 : 0;
    var wly = tg ? tg.ly * 0.7 - 2 : 0;
    var k = 1.3;
    var ax = (wlx - P.lx) * k * k - P.vlx * 2 * k;
    var ay = (wly - P.ly) * k * k - P.vly * 2 * k;
    P.vlx += ax * dt;
    P.vly += ay * dt;
    P.lx += P.vlx * dt;
    P.ly += P.vly * dt;
    placeOnPath(P, P.s, P.lx, P.ly, frP);
    var vv = Math.max(25, P.v);
    var fx = frP.T[0] + (frP.L[0] * P.vlx + frP.U[0] * P.vly) / vv;
    var fy = frP.T[1] + (frP.L[1] * P.vlx + frP.U[1] * P.vly) / vv;
    var fz = frP.T[2] + (frP.L[2] * P.vlx + frP.U[2] * P.vly) / vv;
    // nose a little toward the target, so the guns visibly point at it
    if (tg && tg.on) {
      var dx = tg.pos[0] - P.pos[0];
      var dy = tg.pos[1] - P.pos[1];
      var dz = tg.pos[2] - P.pos[2];
      var dl = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
      fx += (dx / dl - fx) * 0.35;
      fy += (dy / dl - fy) * 0.35;
      fz += (dz / dl - fz) * 0.35;
    }
    var bankT = Math.max(-1.0, Math.min(1.0, -P.vlx * 0.028 + turnAt(P.s) * 170 - ax * 0.004));
    P.bank += (bankT - P.bank) * Math.min(1, dt * 2.5);
    setBasis(P, fx, fy, fz, frP.U[0], frP.U[1], frP.U[2], P.bank);
    P.flash = Math.max(0, P.flash - dt * 4);
    P.recoil = Math.max(0, P.recoil - dt * 5);
    for (var h = 0; h < 3; h++) {
      P.hits[h].age += dt * 1.3;
    }
    // shields: recharge while the rower keeps going, faster on a surge
    var rowing = game.t - input.lastStrokeT < 3.5;
    if (rowing) {
      var rate = 5 + (input.k >= SURGE_K ? 3 : 0);
      P.shield = Math.min(100, P.shield + rate * dt);
    }
    if (P.down && P.shield >= 30) {
      P.down = false;
      emit('banner', 0, 0, 0, 2, 0, null, 'SHIELDS BACK');
    }
  }

  function stepGunship(dt) {
    var f = game.target;
    hud.gunship = !!(f && f.kind === 'gunship' && f.dying === 0);
    if (!hud.gunship) {
      game.surge = Math.max(0, game.surge - dt / 15);
      return;
    }
    if (f.shieldUp) {
      var surging = input.k >= SURGE_K && game.t - input.lastShotT < 3.6;
      game.surge = Math.max(0, Math.min(1, game.surge + (surging ? dt / SURGE_SECONDS : -dt / 15)));
      if (game.surge >= 1) {
        f.shieldUp = false;
        game.shieldDownT = SHIELD_DOWN_SECONDS;
        game.surge = 0;
        emit('shieldBreak', f.pos[0], f.pos[1], f.pos[2], 0, 0, f, '');
        emit('banner', 0, 0, 0, 2.4, 0, null, 'SHIELD BROKEN — FIRE!');
      }
    } else {
      game.shieldDownT -= dt;
      if (game.shieldDownT <= 0) {
        f.shieldUp = true;
        emit('shieldUp', f.pos[0], f.pos[1], f.pos[2], 0, 0, f, '');
        emit('say', 0, 0, 0, 3, 0, null, 'SHIELD BACK UP — SURGE AGAIN');
      }
    }
  }

  /* ---------------- the step ---------------- */

  function step(dt) {
    game.t += dt;
    input.resting = game.t - input.lastStrokeT > REST_AFTER;
    var P = player;
    var lastGap = game.gap;
    var lastTarget = game.target;
    stepPlayer(dt);
    if (game.phase === 'launch') {
      var left = LAUNCH_STROKES - (input.strokes - Math.max(0, game.startStrokes));
      hud.launchLeft = Math.max(0, left);
      if (game.startStrokes < 0) {
        game.startStrokes = input.strokes;
      } else if (left <= 0) {
        emit('launch', 0, 0, 0, 0, 0, null, '');
        startWave(1);
      }
    } else if (game.phase === 'fight') {
      stepGunship(dt);
      stepFoes(dt, P.v);
      if (!game.target || !game.target.on || game.target.dying > 0) {
        pickTarget();
      }
      if (liveFoes() === 0 && (game.gunshipDeathT < 0 || game.t - game.gunshipDeathT > 2.2)) {
        game.phase = 'breather';
        game.ahead = NEXT_WAVE_M;
        emit('banner', 0, 0, 0, 2.6, 0, null, 'WAVE ' + game.wave + ' CLEAR');
        emit('clear', 0, 0, 0, game.wave, 0, null, '');
      }
    } else if (game.phase === 'breather') {
      stepFoes(dt, P.v);
      game.ahead -= Math.max(DRIFT_V, P.v) * dt;
      if (game.ahead <= 0) {
        startWave(game.wave + 1);
      }
    }
    stepBolts(dt);
    // gap readout
    var tg = game.target;
    if (tg && tg.on && tg.mode === 'target') {
      // a new target's gap is a jump, not a speed: start its rate from zero
      if (tg !== lastTarget) {
        game.gapRate = 0;
      } else {
        var rate = Math.max(-80, Math.min(80, (game.gap - lastGap) / Math.max(1e-3, dt)));
        game.gapRate += (rate - game.gapRate) * Math.min(1, dt * 2);
      }
      hud.gap = dist(P.pos, tg.pos);
      hud.inRange = hud.gap <= RANGE;
    } else {
      hud.gap = 0;
      hud.inRange = false;
    }
    hud.gapRate = game.gapRate;
    hud.target = tg && tg.on ? tg : null;
    hud.left = liveFoes();
    hud.total = game.waveTotal;
    hud.surge = game.surge;
    hud.shieldDownT = game.shieldDownT;
    hud.phase = game.phase;
    hud.resting = input.resting && game.phase !== 'launch';
    hud.ahead = game.phase === 'breather' ? Math.max(0, game.ahead) : 0;
  }

  /* ---------------- set-up ---------------- */

  function init(best, lifeKills) {
    buildPath();
    hud.best = best || 0;
    hud.lifeKills = lifeKills || 0;
    // Start on the inbound leg with the station about 2.5 km ahead.
    player.s = nearestS(START_T);
    placeOnPath(player, player.s, 0, 0, frP);
    setBasis(player, frP.T[0], frP.T[1], frP.T[2], frP.U[0], frP.U[1], frP.U[2], 0);
  }

  /** For the harness: jump straight to a wave. */
  function debugWave(w) {
    game.startStrokes = 0;
    startWave(Math.max(1, w));
  }

  return {
    init: init,
    step: step,
    fire: fire,
    nextEvent: nextEvent,
    debugWave: debugWave,
    setLandmarks: setLandmarks,
    debugGap: function (m) {
      debugGap = m || 0;
    },
    input: input,
    player: player,
    foes: foes,
    bolts: bolts,
    hud: hud,
    game: game,
    pathAt: pathAt,
    frameAt: frameAt,
    RANGE: RANGE,
    HEAVY_K: HEAVY_K,
    G: G,
    length: function () { return LEN; }
  };
})();
