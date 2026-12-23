'use strict';

/**
 * CANYON's DRIVE game in 3D (3.40): a desert buggy on the canyon floor, a rival, and something with a great many lamps
 * behind. CanyonChaseGame.java keeps the rules and the panels and knows only metres of run, a place across the road and
 * how far back the hunter is; this page is told, and shows them exactly there. It decides nothing.
 */

var FOV = 47 * Math.PI / 180;
var UP = [0, 1, 0];
/* Where Java leaves a hole for the mirror, of a view 1896 x 811: left, top, width, height. (CanyonChaseGame.MIRROR_*) */
var MIRROR = [738, 10, 420, 112];

var game = { n: -1, s: 0, p: 0, pull: false, w: 0, boost: false, gap: 60, scrape: 0, margin: 0, ahead: false, surge: false };
var fx = new Follow(0.14, 8);
var fy = new Follow(0.10, 6);
var fv = new Follow(0.25, 6);
var fg = new Follow(0.30, 40);
var rx = new Follow(0.2, 12);
var fday = new Follow(0.5, 0.4);

var cam = { x: 0, y: 3, z: 0, fwd: [0, 0, 1], vp: new Float32Array(16), planes: new Float32Array(24) };
var view = { fresh: true, orb: 0, dist: 7, up: 2.3, fov: FOV, s: 0, y: 0, yaw: 0, hor: 0.38, shake: 0, kick: 0, look: 0, both: 0 };
var me = { x: 0, y: 0, z: 0, s: 0, drive: 0, surge: 0, boost: 0, sun: 1, run: 0, slip: 0 };
var them = { on: false, x: 0, y: 0, z: 0, s: 0, sun: 1, away: 0, dist: 1e9, wing: 0, clear: 0, lead: 1, push: 0 };
var it = { z: -60, s: 0, near: 0, came: 0 };
var hero = null, rival = null, truck = null;
var heroCar = null, rivalCar = null, truckCar = null;
var nearMesh = null, farMesh = null, truckMesh = null;
var heroPts = new Float32Array(30);
var now = 0;
var landReady = false;
var endedAt = -99;
var lastPull = false;
var owed = { dust: 0, spark: 0, stone: 0, spray: 0, rdust: 0, flame: 0 };
var lastTris = 0;
var parts = [0, 0, 0, 0];

/* ---------------- what Java says ---------------- */

function feed(s, events) {
  if (s.n !== game.n || s.off !== dayOffset) {
    game.n = s.n;
    dayOffset = s.off;
    rule.forks.length = 0;
    clearRows();
    fx.fresh = fy.fresh = fv.fresh = fg.fresh = rx.fresh = fday.fresh = false;
    ps.t.fill(9);
    scars.length = 0;
    view.fresh = true;
    me.surge = me.drive = me.boost = me.slip = 0;
    it.came = 0;
    endedAt = gateGlow.hit = -99;
  }
  if (s.f && s.f.length) { forkIs(s.f[0], s.f[1] === 1, s.f[2]); }
  fx.set(s.x, s.s === 1 ? s.v : 0);
  if (s.s < 2 || !fy.fresh) { fy.set(s.y, 0); }        // over or home: where it happened, whatever the paddle does next
  fv.set(s.v, 0);
  fg.set(s.g, 0);
  fday.set(s.day, 0);
  them.on = !!(s.r && s.r.length);
  if (them.on) { rx.set(s.r[0], s.s === 1 ? s.r[1] : 0); game.ahead = !!s.r[2]; game.surge = !!s.r[3]; }
  if (s.s > 1 && game.s === 1) { endedAt = now; }
  game.s = s.s; game.p = s.p; game.pull = !!s.u; game.w = s.w; game.boost = !!s.b; game.gap = s.g; game.scrape = s.sc; game.margin = s.m;
  for (var i = 0; events && i < events.length; i++) { happened(events[i]); }
}

function forkIs(start, slot, road) {
  for (var i = 0; i < rule.forks.length; i++) {
    var f = rule.forks[i];
    if (Math.abs(f.start - start) < 0.01) { f.slot = slot; f.road = road; return; }
  }
  rule.forks.push({ start: start, slot: slot, road: road, hers: -1 });
  if (rule.forks.length > 3) { rule.forks.shift(); }
}

function rnd(a, b) { return a + (b - a) * Math.random(); }

function happened(e) {
  var k = e[0];
  var fwd = fv.v * STRETCH;
  var i, p;
  if (k === 'boost') {
    view.kick = 1;
    for (i = 0; i < 16; i++) { p = at(hero, rnd(-0.4, 0.4), 1.1, -2.2); emit(SPARK, p[0], p[1], p[2], rnd(-3, 3), rnd(0, 4), fwd * rnd(0.3, 0.8), rnd(0.3, 0.7), 0.07, 0, 255, 170, 70, 255); }
  } else if (k === 'scrape') {
    view.shake = Math.max(view.shake, 0.8);
    owed.spark += 16;
    owed.dust += 6;
  } else if (k === 'gate') {
    gateGlow.hit = now;
    for (i = 0; i < 40; i++) {
      var q = i % 4;
      emit(PAPER, me.x + rnd(-9, 9), me.y + rnd(3, 8), me.z + rnd(4, 18), rnd(-2, 2), rnd(0, 3), fwd * rnd(0.6, 1.05), rnd(1.0, 2.0), rnd(0.09, 0.15), 0,
        q === 0 ? 60 : 255, q === 0 ? 220 : q === 1 ? 196 : q === 2 ? 110 : 245, q === 0 ? 200 : q === 1 ? 70 : q === 2 ? 90 : 225, 255);
    }
  } else if (k === 'lead') {
    view.kick = Math.max(view.kick, 0.5);
  } else if (k === 'caught') {
    view.shake = 1.4;
    owed.dust += 26;
    it.came = now;
  } else if (k === 'finish') {
    endedAt = now;
  }
}

/* ---------------- a car on the ground ---------------- */

/** Springs and wheels of one car: everything the ground and the pull do to it. */
function carNew(hubs, rf, rr) { return { hubs: hubs, rf: rf, rr: rr, y: 0, vy: 0, p: 0, vp: 0, r: 0, vr: 0, g: [0, 0, 0, 0], yaw: 0, fresh: true, steer: 0, wet: 0 }; }

/** One damped spring: `w` how stiff (radians a second), `c` how damped (1 is just not springing). */
function sprung(K, name, vname, want, w, c, dt) {
  var n = dt > 0.02 ? 2 : 1;
  dt /= n;
  for (var i = 0; i < n; i++) { K[vname] += ((want - K[name]) * w * w - 2 * c * w * K[vname]) * dt; K[name] += K[vname] * dt; }
}

/**
 * P stands at (x, z) of the world with heading yaw. squat > 0 puts its weight on the back wheels, lean > 0 on the right
 * ones. Wheels are where the ground is; the body follows on its springs.
 */
function carStep(K, P, x, z, yaw, squat, lean, steer, spin, rough, dt) {
  var cy = Math.cos(yaw), sy = Math.sin(yaw);
  var i;
  var mid = 0;
  K.wet = 0;
  for (i = 0; i < 4; i++) {
    var hx = K.hubs[i][0], hz = K.hubs[i][2];
    var wx = x - cy * hx + sy * hz;
    var wz = z + sy * hx + cy * hz;
    var s = clamp(pathX(wz) - wx, -13.9, 13.9);
    var g = groundAt(s, wz);
    if (g < -0.02) { K.wet++; }
    g = Math.max(g, -0.32) + rough * (vnoise(wz / 2.3, s * 0.9 + 60) - 0.5);
    K.g[i] = K.fresh ? g : K.g[i] + (g - K.g[i]) * ease(dt, 0.018);
    mid += K.g[i] / 4;
  }
  var pitch = ((K.g[0] + K.g[1]) - (K.g[2] + K.g[3])) / 2 / (K.hubs[0][2] - K.hubs[2][2]);
  var roll = ((K.g[0] + K.g[2]) - (K.g[1] + K.g[3])) / 2 / (K.hubs[1][0] - K.hubs[0][0]);
  if (K.fresh) { K.y = mid; K.p = pitch; K.r = roll; K.vy = K.vp = K.vr = 0; K.yaw = yaw; K.fresh = false; }
  sprung(K, 'y', 'vy', mid - 0.05 * Math.abs(squat), 11, 0.34, dt);
  sprung(K, 'p', 'vp', pitch + squat, 11, 0.36, dt);
  sprung(K, 'r', 'vr', roll + lean, 10, 0.36, dt);
  K.y = clamp(K.y, mid - 0.24, mid + 0.30);
  P.at[0] = x; P.at[1] = K.y; P.at[2] = z;
  Kit.aim(P, yaw, clamp(K.p, -0.3, 0.3), clamp(K.r, -0.3, 0.3));
  for (i = 0; i < 4; i++) {
    var H = K.hubs[i];
    var y = P.at[1] + P.R[1] * H[0] + P.U[1] * H[1] + P.F[1] * H[2];
    P.travel[i] = clamp((K.g[i] + (i < 2 ? K.rf : K.rr) - y) / P.U[1], -0.26, 0.28);
  }
  P.steer = steer;
  P.spin = (P.spin + spin * dt) % 6.2832;
  // What is loose on it goes the other way.
  P.whipX = clamp(-K.vr * 0.10 - lean * 0.8 + 0.03 * Math.sin(now * 6.1), -0.6, 0.6);
  P.whipZ = clamp(-0.10 - K.vp * 0.12 - squat * 2.4, -1.0, 0.4);
  P.lean = clamp(-lean * 0.9 - K.vr * 0.02, -0.16, 0.16);
  P.wave = now;
}

/* ---------------- every frame ---------------- */

function toward(a, b, dt, tau) { return a + (b - a) * ease(dt, tau); }

function step(dt) {
  now += dt;
  var x = fx.step(dt);
  var v = Math.max(0, fv.step(dt));
  var wasS = me.s;
  var s = fy.step(dt);
  var gap = Math.max(0, fg.step(dt));
  setHour(clamp(fday.step(dt), 0, 1.3));
  var live = game.s === 1;
  var ended = now - endedAt;
  // Over, or home: the rules have stopped the clock, but a car does not stop dead.
  if (live) { me.run = v; me.slip = 0; }
  else if (game.s > 1) { me.run = toward(me.run, 0, dt, game.s === 2 ? 0.45 : 0.9); me.slip += me.run * STRETCH * dt; }
  else { me.run = 0; }
  var fwd = (live ? v : me.run) * STRETCH;
  var going = clamp(fwd / 14, 0, 1);

  // The pull: she squats and leaps ahead of where the rules have her by no more than her own length, and eases back.
  var pull = live && game.pull ? 0.35 + 0.65 * smooth01(game.p * 1.5) : 0;
  me.drive = toward(me.drive, pull, dt, pull > me.drive ? 0.09 : 0.45);
  me.boost = toward(me.boost, game.boost && live ? 1 : 0, dt, game.boost ? 0.12 : 0.5);
  me.surge = toward(me.surge, me.drive * 1.9 * (1 - 0.4 * me.boost) + me.boost * 0.9, dt, 0.13);
  me.z = x * STRETCH + me.surge + (game.s === 3 ? me.slip : Math.min(me.slip, 5));
  me.s = clamp(s, -13, 13);
  me.x = pathX(me.z) - me.s;
  if (!hero) { return; }

  var side = view.fresh ? 0 : clamp((me.s - wasS) / Math.max(dt, 0.004), -9, 9);
  me.side = view.fresh ? 0 : toward(me.side, side, dt, 0.10);
  var road = pathSlope(me.z + 2, 5);
  var yaw = Math.atan(road - me.side / Math.max(fwd, 9));
  if (game.s === 2) { yaw += 0.85 * smooth01(ended * 1.6); }
  var turn = view.fresh ? 0 : (yaw - heroCar.yaw) / Math.max(dt, 0.004);
  heroCar.yaw = yaw;
  me.turn = view.fresh ? 0 : toward(me.turn, clamp(turn, -1.5, 1.5), dt, 0.14);
  var lean = clamp(me.turn * fwd * 0.020, -0.13, 0.13);
  carStep(heroCar, hero, me.x, me.z, yaw, 0.085 * me.drive + 0.05 * me.boost - (game.s === 2 ? 0.12 * Math.exp(-ended * 2) : 0) - 0.02, lean,
    clamp(me.turn * 0.42 + me.side * 0.035, -0.5, 0.5), Math.min(fwd / TYRE_R, 9 + fwd * 0.32), 0.10 * going, dt);
  me.y = heroCar.y;
  me.sun = view.fresh ? sunAt(me.x, me.y + 1.2, me.z, light.key) : toward(me.sun, sunAt(me.x, me.y + 1.2, me.z, light.key), dt, 0.06);
  hero.sun = me.sun;
  hero.lamp = light.lamp;

  rivalStep(dt, x);
  hunterStep(dt, x, gap, ended);
  placeCamera(dt, fwd, ended);
  leaveTraces(dt, fwd, going);
  partStep(dt);
  var urgent = !landReady && (splashShown || !chunkReady(cam.z));
  landReady = landStep(cam.z, urgent ? (splashShown ? 40 : 14) : 3);
  view.fresh = false;
}

function chunkReady(z) {
  var k = Math.floor((z + 10) / CHUNK);
  for (var i = 0; i < chunks.length; i++) { if (chunks[i].k === k) { return !!chunks[i].vbo; } }
  return false;
}

/** Her sister weaves about the line, takes the other road at a fork, and gives you room when you are alongside. */
/** How much room there is beside you at z for her to run in, on that side: 3 m from middle to middle, down to 2.5, or none. */
function besideMe(side, z) {
  var f = forkAt(z / STRETCH);
  var left = f && !f.slot ? SQUEEZE * rampAt(f, z / STRETCH) : 0;
  for (var g = 3; g > 2.4; g -= 0.1) {
    var s = me.s + g * side;
    if (s < 12.4 && s > left - 12.4 && !inRock(s, z, 1.0)) { return g; }
  }
  return 0;
}

function rivalStep(dt, x) {
  if (!them.on) { return; }
  var run = rx.step(dt);
  var z = run * STRETCH + (game.s === 3 ? me.slip : 0);
  var s = Math.sin(run / 33) * 4.2;
  var other = 0;                  // which side of you the road is that she takes and you do not
  for (var i = 0; i < rule.forks.length; i++) {
    var f = rule.forks[i];
    var p = parted(f, run);
    if (p > 0) {
      // The other road from yours; and if she is in there before you, the other from the one you are lined up with. She keeps it.
      if (f.hers < 0) { f.hers = (f.road >= 0 ? f.road === 1 : me.s > 0) ? 0 : 1; }
      s = lerp(s, laneOf(f, f.hers) * 0.98, p);
      if (f.hers !== (f.slot && Math.abs(me.s) < 6.5 ? 2 : me.s > 0 ? 1 : 0)) { other = laneOf(f, f.hers) < me.s ? -1 : 1; }
    }
  }
  // Wing to wing she would be inside you: she moves over, to whichever side she is on.
  var dz = z - me.z;
  var by = smoothstep(11, 6.5, Math.abs(dz));
  var gap = 0;
  if (by <= 0) {
    them.wing = 0;
    them.lead = dz < 0 ? -1 : 1;
  } else {
    if (other) { them.wing = other; }
    gap = them.wing ? besideMe(them.wing, z) : 0;
    if (!gap && !other) {
      var a = (view.fresh ? s : them.s) < me.s ? -1 : 1;
      gap = besideMe(a, z);
      them.wing = gap || !besideMe(-a, z) ? a : -a;
      gap = gap || besideMe(-a, z);
    }
    if ((s - me.s) * them.wing < gap) { s += by * (me.s + gap * them.wing - s); }
  }
  s = clamp(s, -12.4, 12.4);
  var was = them.s;
  them.s = view.fresh ? s : toward(them.s, s, dt, 0.22);
  // Once clear of you she stays clear, however fast you come over.
  if (gap && them.clear === them.wing && Math.abs(dz) < 5.4) { them.s = them.wing > 0 ? Math.max(them.s, me.s + 2.5) : Math.min(them.s, me.s - 2.5); }
  them.clear = (them.s - me.s) * them.wing > 2.49 ? them.wing : 0;
  // And where the road is too narrow for that, or while she is still moving over, she keeps a length ahead or behind.
  var len = 5.2 * (1 - smoothstep(1.9, 2.5, Math.abs(them.s - me.s)));
  if (Math.abs(dz) > 3) { them.lead = dz < 0 ? -1 : 1; }
  var push = Math.max(0, len - dz * them.lead) * them.lead;
  them.push = view.fresh ? push : toward(them.push, push, dt, 0.18);
  z += them.push;
  var side = view.fresh ? 0 : clamp((them.s - was) / Math.max(dt, 0.004), -8, 8);
  them.side = view.fresh ? 0 : toward(them.side, side, dt, 0.15);
  var rf = Math.max(8, rx.rate * STRETCH);
  var yaw = Math.atan(pathSlope(z + 2, 5) - them.side / rf);
  var turn = view.fresh ? 0 : clamp((yaw - rivalCar.yaw) / Math.max(dt, 0.004), -1.5, 1.5);
  rivalCar.yaw = yaw;
  them.turn = view.fresh ? 0 : toward(them.turn, turn, dt, 0.15);
  them.x = pathX(z) - them.s;
  them.z = z;
  var beat = Math.max(0, Math.sin(now * 2.6)) * (game.s === 1 ? 1 : 0);
  carStep(rivalCar, rival, them.x, z, yaw, 0.05 * beat, clamp(them.turn * rf * 0.02, -0.13, 0.13), clamp(them.turn * 0.42 + them.side * 0.03, -0.5, 0.5), game.s === 1 ? 9 + rf * 0.32 : me.run * 8, 0.10, dt);
  them.sun = toward(them.sun, sunAt(them.x, rivalCar.y + 1.2, z, light.key), dt, view.fresh ? 0.001 : 0.08);
  rival.sun = them.sun;
  rival.lamp = light.lamp;
}

/** The truck keeps to the middle of the road, as far behind as the rules say; when it has you it pulls up at your tail. */
function hunterStep(dt, x, gap, ended) {
  var far = Math.max(gap * STRETCH, game.s === 2 ? 6.6 : 5);
  it.near = game.s === 1 || game.s === 2 ? smoothstep(30, 4, gap) : 0;
  it.gap = gap;
  var z = x * STRETCH - far;
  if (game.s === 2) {
    z = me.z - lerp(far + 11, 7.4, smooth01(ended * 0.8));
    it.s = toward(it.s, clamp(me.s - 0.6, -11, 11), dt, view.fresh ? 0.001 : 0.3);
  } else {
    // Far off it keeps to the middle; the nearer it is, the more it is in your own tracks.
    it.s = toward(it.s, me.s * smoothstep(46, 9, gap), dt, view.fresh ? 0.001 : 0.7);
  }
  it.z = z;
  it.x = pathX(z) - it.s;
  if (game.s === 2) {
    carStep(truckCar, truck, it.x, z, Math.atan(pathSlope(z, 5)), -0.05 * Math.exp(-ended * 1.4) * Math.sin(ended * 6), 0, 0, 12 * Math.exp(-ended * 2.2), 0.05, dt);
    truck.sun = toward(truck.sun, sunAt(it.x, 2.5, z, light.key), dt, 0.1);
  } else { truckCar.fresh = true; }
}

/** From where she is, how far toward s the ground at z stays open: a camera goes no further. */
function openTo(s, z) {
  s = clamp(s, -12.8, 12.8);
  var from = clamp(me.s, -12.5, 12.5), k = s > from ? 0.5 : -0.5, a = from;
  while ((s - a) * k > 0 && groundAt(a + k, z) < me.y + 1.0 && !inRock(a + k, z, 0.8)) { a += k; }
  return Math.abs(a - from) >= Math.abs(s - from) ? s : a;
}
function around(a) { return a - 6.283185 * Math.round(a / 6.283185); }
function placeCamera(dt, fwd, ended) {
  var V = view;
  var done = game.s === 3;
  // On the pull she draws away and up the picture, and the view stretches after her; on the recovery it drifts back.
  var dist = 5.9 + 0.4 * me.boost;
  var up = 2.10;
  var hor = 0.375 - 0.012 * me.drive;
  var fov = FOV * (1 + 0.05 * me.drive + 0.13 * me.boost);
  var orb = 0;
  var tau = 0.3;
  var look = 0;
  var both = 0;
  if (game.s === 0) {
    orb = 0.62 + 0.34 * Math.sin(now * 0.21);
    dist = 6.6;
    up = 1.5;
    hor = 0.44;
    look = 1;
    tau = 0.9;
  } else if (game.s === 2) {
    // It has you: round to the front quarter, low, with the lamps over your shoulder.
    // (By the side with room, and over the wheels on the way.)
    if (V.fresh || ended < 0.1) { V.side = openTo(me.s + 7, me.z + 4) - me.s > me.s - openTo(me.s - 7, me.z + 4) ? 1 : -1; }
    orb = 2.45 * V.side * smooth01(ended / 1.5);
    dist = 6.2 + 1.6 * Math.sin(Math.PI * clamp(ended / 1.7, 0, 1));
    up = 1.15 + 2.2 * Math.sin(Math.PI * clamp(ended / 1.8, 0, 1));
    hor = 0.47;
    look = 1;
    tau = 0.25;
  } else if (done) {
    // The photograph, from the side of the road; both in it if they are near enough.
    // From the quarter that has the other one behind her: ahead up the road, or following her out.
    var sep = them.on ? them.z - me.z : 999;
    both = 1 - smoothstep(62, 90, Math.abs(sep));
    if (V.fresh || ended < 0.1) { V.side = me.s > 3 ? -1 : 1; }
    orb = V.side * (sep > 0 ? 0.62 : 2.50);
    dist = 7.2;
    up = 1.55;
    hor = 0.44;
    look = 1;
    tau = 0.4;
  }
  var q = V.fresh ? 0.001 : tau;
  V.orb = toward(V.orb, orb, dt, q);
  V.look = toward(V.look, look, dt, q);
  V.both = toward(V.both, both, dt, q);
  V.dist = toward(V.dist, dist, dt, V.fresh ? 0.001 : 0.16);
  V.up = toward(V.up, up, dt, q);
  V.hor = toward(V.hor, hor, dt, V.fresh ? 0.001 : 0.14);
  V.fov = toward(V.fov, fov, dt, V.fresh ? 0.001 : 0.14);
  V.s = V.fresh ? me.s : toward(V.s, me.s, dt, 0.13);
  V.y = V.fresh ? me.y : toward(V.y, me.y, dt, 0.22);
  V.shake *= Math.exp(-dt * 3.4);
  V.kick *= Math.exp(-dt * 2.6);

  // It hangs back where she would be without the surge, and a little nearer the middle than she is.
  var z0 = me.z - me.surge;
  var s0 = V.s * 0.90;
  var ex = pathX(z0) - s0;
  var ez = z0;
  var a = Math.atan(lerp(pathSlope(z0 - 4, 5), pathSlope(z0 + 16, 9), 0.5));
  V.yaw = V.fresh ? a : toward(V.yaw, a, dt, 0.12);
  var b = V.yaw + V.orb;
  cam.x = ex - Math.sin(b) * V.dist;
  cam.z = ez - Math.cos(b) * V.dist;
  // Never in the rock.
  var cs = pathX(cam.z) - cam.x;
  var lim = 12.8;
  if (Math.abs(cs) > lim) { cam.x += cs - clamp(cs, -lim, lim); }
  cs = clamp(cs, -lim, lim);
  var tight = 0;
  if (game.s > 1 && !V.fresh) {
    // Round her in a narrow road is over her: what it may not have sideways it takes upward.
    var open = openTo(cs, cam.z);
    tight = clamp(Math.abs(open - cs) * 0.5, 0, 1.3) * smooth01(1.6 - ended * 0.8);
    var firm = smooth01(ended * 5);
    cam.x += (cs - open) * firm;
    cs = lerp(cs, open, firm);
  }
  var y = tight + Math.max(V.y + V.up, Math.max(0, groundAt(cs, cam.z)) + 0.8);
  cam.y = V.fresh ? y : toward(cam.y, y, dt, 0.10);
  var sh = V.shake * 0.06 + (game.scrape ? 0.035 : 0) + me.boost * 0.012 + 0.004 * clamp(fwd / 20, 0, 1);
  cam.x += sh * Math.sin(now * 39);
  cam.y += sh * Math.sin(now * 47 + 2);

  var asp = window.innerWidth / Math.max(1, window.innerHeight);
  var t = Math.tan(V.fov / 2);
  // Along the road; or, off the road, at what it is a picture of.
  var toYaw = Math.atan2(me.x - cam.x, me.z - cam.z);
  var d = around(toYaw - V.yaw);
  if (V.both > 0.001) { d += 0.5 * V.both * around(Math.atan2(them.x - cam.x, them.z - cam.z) - toYaw); }
  var yaw = V.yaw + d * V.look;
  var pitch = Math.atan((2 * V.hor - 1) * t);
  if (game.s === 2) {
    // Over her or beside her, she stays a little under the middle.
    var gx = me.x - cam.x, gz = me.z - cam.z;
    pitch = lerp(pitch, Math.atan2(me.y + 1.0 - cam.y, Math.sqrt(gx * gx + gz * gz)) + 0.17 * t, V.look);
  }
  cam.fwd[0] = Math.sin(yaw) * Math.cos(pitch);
  cam.fwd[1] = Math.sin(pitch);
  cam.fwd[2] = Math.cos(yaw) * Math.cos(pitch);
  V.asp = asp;
}

/* ---------------- what the wheels throw up ---------------- */

var spot = [0, 0, 0];
function at(P, x, y, z) {
  for (var c = 0; c < 3; c++) { spot[c] = P.at[c] + P.R[c] * x + P.U[c] * y + P.F[c] * z; }
  return spot;
}

/** Dust the colour of the road, as much of it as there is light. */
var dustC = [0, 0, 0];
function dustInk(sun) {
  var k = 0.40 + 0.60 * sun;
  var n = light.night;
  // (The low sun is red enough: dust in it stays dust, and does not glow like a coal.)
  var L = light.sunCol;
  var red = clamp(L[0] / Math.max(0.05, L[1]) - 1.2, 0, 1.6);
  dustC[0] = (196 - 90 * n) * k * (1 - 0.10 * red); dustC[1] = Math.min(230, (146 - 58 * n) * k * (1 + 0.36 * red)); dustC[2] = Math.min(220, (112 - 26 * n) * k * (1 + 0.62 * red));
}

function kickUp(K, P, dt, fwd, pull, mine) {
  dustInk(mine ? me.sun : them.sun);
  var key = mine ? 'dust' : 'rdust';
  var dry = K.wet === 0;
  owed[key] += dt * (dry ? 0.75 * fwd + 34 * pull * clamp(fwd / 12, 0, 1) : 0) * (mine ? 1 : 0.7);
  var p, i, s;
  for (i = 0; owed[key] >= 1 && i < 6; i++) {
    owed[key]--;
    s = Math.random() < 0.5 ? -1 : 1;
    p = at(P, s * rnd(0.8, 1.25), rnd(0.10, 0.30), -1.6);
    emit(DUST, p[0], p[1], p[2], P.R[0] * s * rnd(0.3, 2.4), rnd(0.3, 1.5) + pull * 1.2, fwd * rnd(0.55, 0.80), rnd(0.5, 1.0), rnd(0.18, 0.36), rnd(1.2, 2.4), dustC[0], dustC[1], dustC[2], (mine ? 96 : 130) + 60 * pull);
  }
  owed[key] = Math.min(owed[key], 4);
  if (!mine) { return; }
  // Stones and clods, off the back of each tyre when it bites.
  owed.stone += dt * (dry ? fwd * 0.25 + 46 * pull * clamp(fwd / 12, 0, 1) : 0);
  for (i = 0; owed.stone >= 1 && i < 5; i++) {
    owed.stone--;
    s = Math.random() < 0.5 ? -1 : 1;
    p = at(P, s * rnd(0.8, 1.15), 0.12, -1.55);
    emit(STONE1, p[0], p[1], p[2], P.R[0] * rnd(-0.8, 0.8) + P.R[0] * s * 0.8, rnd(1.2, 4.6), fwd * rnd(0.50, 0.85), rnd(0.35, 0.7), rnd(0.02, 0.05), 0, 96 * (0.3 + 0.7 * me.sun), 60 * (0.3 + 0.7 * me.sun), 42 * (0.35 + 0.65 * me.sun), 255);
  }
  if (K.wet > 0) {
    owed.spray += dt * (fwd * 6.5) * K.wet / 4;
    var l = 0.55 + 0.45 * me.sun - 0.35 * light.night;
    for (i = 0; owed.spray >= 1 && i < 8; i++) {
      owed.spray--;
      s = Math.random() < 0.5 ? -1 : 1;
      var front = Math.random() < 0.45;
      p = at(P, s * (front ? 1.1 : 1.25), 0.05, front ? 1.3 : -1.4);
      emit(SPRAY, p[0], Math.max(0, p[1]), p[2], P.R[0] * s * rnd(1.5, 5.5), rnd(1.8, 5.2), fwd * rnd(0.62, 0.98), rnd(0.35, 0.8), Math.random() < 0.72 ? rnd(0.018, 0.045) : rnd(0.12, 0.24), Math.random() < 0.5 ? 0 : 0.03, 214 * l, 222 * l, 235 * l, 210);
    }
  }
}

function leaveTraces(dt, fwd, going) {
  kickUp(heroCar, hero, dt, fwd, me.drive, true);
  if (them.on && game.s === 1 && them.z > cam.z && them.z - cam.z < 200) { kickUp(rivalCar, rival, dt, rx.rate * STRETCH, 0.3, false); }
  // Each catch: the pipes cough.
  if (game.pull && !lastPull && game.s === 1) {
    for (var s = -1; s <= 1; s += 2) {
      var p = at(hero, s * 0.205, 1.25, -2.18);
      emit(DUST, p[0], p[1], p[2], rnd(-0.4, 0.4), rnd(0.8, 1.8), fwd * 0.72, 0.42, 0.10, 1.1, 120, 116, 124, 130);
      emit(GLINT, p[0], p[1], p[2], 0, 0.5, fwd * 0.96, 0.13, 0.22, 0, 255, 150, 60, 255);
    }
  }
  lastPull = game.pull;
  var hit = game.scrape;
  if (hit && going > 0.05) {
    owed.spark += dt * 110;
    s = hit > 0 ? 1 : -1;
    p = at(hero, s * 1.12, 0, 0.2);
    dustInk(me.sun);
    scarStep(true, p[0] + hero.R[0] * s * 0.06, me.y, me.z + 0.6);
    if (Math.random() < 0.7) { p = at(hero, s * 1.18, rnd(0.45, 1.0), rnd(-1.5, 1.5)); emit(GLINT, p[0], p[1], p[2], 0, 0, fwd * 0.9, 0.09, rnd(0.25, 0.5), 0, 255, 180, 80, 230); }
    for (var i = 0; owed.spark >= 1 && i < 6; i++) {
      owed.spark--;
      p = at(hero, s * 1.14, rnd(0.3, 1.1), rnd(-1.4, 1.6));
      emit(SPARK, p[0], p[1], p[2], -hero.R[0] * s * rnd(0.5, 5.5), rnd(-0.5, 4.8), fwd * rnd(0.55, 1.0), rnd(0.25, 0.7), rnd(0.022, 0.045), 0, 255, 204, 110, 255);
      if (i & 1) { p = at(hero, s * 1.1, rnd(0.2, 1.2), rnd(-1.6, 0.6)); emit(DUST, p[0], p[1], p[2], -hero.R[0] * s * rnd(0.3, 2), rnd(0, 1.6), fwd * rnd(0.5, 0.8), rnd(0.5, 0.9), rnd(0.2, 0.4), 1.8, dustC[0], dustC[1] * 0.86, dustC[2] * 0.78, 170); }
    }
  } else { scarStep(false); owed.spark = 0; }
  if (game.s === 2 && owed.dust > 0) {
    dustInk(1);
    for (i = 0; i < 3 && owed.dust >= 1; i++) { owed.dust--; p = at(hero, rnd(-1.2, 1.2), 0.2, rnd(-2, 1.5)); emit(DUST, p[0], p[1], p[2], rnd(-2, 2), rnd(0.4, 1.8), rnd(0, 4), rnd(1.2, 2.2), 0.5, 1.4, dustC[0], dustC[1], dustC[2], 120); }
  }
  if (me.boost > 0.3) {
    owed.flame += dt * 40 * me.boost;
    while (owed.flame >= 1) { owed.flame--; s = Math.random() < 0.5 ? -1 : 1; p = at(hero, s * 0.205, 1.22, -2.3); emit(SPARK, p[0], p[1], p[2], rnd(-1.2, 1.2), rnd(0, 2.4), fwd * rnd(0.4, 0.8), rnd(0.15, 0.4), 0.04, 0, 255, 170, 80, 255); }
  }
}

/* ---------------- the picture ---------------- */

/** Under a car, and where the sun throws its shadow. */
function shadowCards(P, sun, big) {
  if (P.at[2] < cam.z - 6) { return; }
  var d = light.key;
  var x = P.at[0] - cam.x, z = P.at[2] - cam.z;
  var y = P.at[1] + 0.10 - cam.y;
  var F = P.F, R = P.R;
  var L = 3.0 * big, w = 2.2 * big;
  patch3(x - F[0] * L * 1.2, y - F[1] * L, z - F[2] * L * 1.2, x + F[0] * L * 1.1, y + F[1] * L, z + F[2] * L * 1.1, 0, 1, 0, w * 1.2, 14, 8, 10, 235, 1);
  if (sun > 0.12 && d[1] > 0.05) {
    // Its height laid along the light, no longer than twice itself.
    var k = Math.min(1.25 * big / d[1], 2.8 * big);
    var ox = -d[0] * k, oz = -d[2] * k;
    patch3(x - F[0] * L + ox * 0.35, y, z - F[2] * L + oz * 0.35, x + F[0] * L * 0.9 + ox * 0.35, y, z + F[2] * L * 0.9 + oz * 0.35, 0, 1, 0, w, 16, 9, 12, 190 * sun, 1);
    patch3(x - F[0] * L * 0.7 + ox * 0.85, y, z - F[2] * L * 0.7 + oz * 0.85, x + F[0] * L * 0.4 + ox * 0.85, y, z + F[2] * L * 0.4 + oz * 0.85, 0, 1, 0, w * 0.8, 16, 9, 12, 150 * sun, 1);
  }
  if (it.near > 0.1 && P === hero) {
    // And ahead of you, long and swinging, when its lamps are on your back.
    var a = it.near * (0.35 + 0.65 * light.lamp) * 170;
    var sx = (it.x - P.at[0]) / Math.max(6, P.at[2] - it.z);
    patch3(x + F[0] * 1.5, y, z + F[2] * 1.5, x - sx * 11 + F[0] * 6, y, z + 12, 0, 1, 0, w * 1.05, 12, 7, 10, a, 1);
  }
}

/** Grains of dust hung in the light, in a box that goes along with the camera; drawn as long as they move in a frame. */
var AIR = 40;
var airP = new Float32Array(AIR * 4);
(function () { for (var i = 0; i < AIR; i++) { airP[i * 4] = hash2(i, 501) * 26; airP[i * 4 + 1] = hash2(i, 502) * 9; airP[i * 4 + 2] = hash2(i, 503) * 46; airP[i * 4 + 3] = hash2(i, 504); } })();
function wrap(a, n) { return a - Math.floor(a / n) * n; }
function airCards(fwd) {
  var L = light;
  var tone = (0.35 + 0.65 * L.sunCol[0] * 0.5) * (1 - 0.5 * L.night);
  var rush = me.boost;
  for (var i = 0; i < AIR; i++) {
    var h = airP[i * 4 + 3];
    var z = wrap(airP[i * 4 + 2] - cam.z, 46) + 2;
    var x = wrap(airP[i * 4] + 0.7 * Math.sin(now * (0.7 + h) + i) - cam.x, 26) - 13;
    var y = 0.4 + wrap(airP[i * 4 + 1] + 0.3 * Math.sin(now * (1.1 + h) + i * 2), 9) - cam.y;
    var r = Math.sqrt(x * x + y * y);
    // Off to the sides and overhead, never across her or the road just ahead.
    if (r < 1.9 + z * 0.06) { continue; }
    var al = (90 + 120 * rush) * smoothstep(48, 32, z) * smoothstep(2, 5, z);
    var len = fwd * (0.022 + 0.05 * rush) + 0.05;
    streak(x, y, z, x, y, z + len, 0.018 + 0.014 * rush, GLOW, 120, 255 * tone, 216 * tone, 170 * tone, al);
    if (rush > 0.05) {
      // The rush: near lines of lit dust that stand beside her and overhead, never over the road.
      x = (x < 0 ? -1 : 1) * (2.3 + Math.abs(x) * 0.22);
      streak(x, y * 0.8, z, x, y * 0.8, z + len * 1.8, 0.034, PUFF, 200, 255, 196, 130, 235 * rush * smoothstep(48, 30, z) * smoothstep(3, 9, z));
    }
  }
}

var held = [0, 0, 0];
function drawCar(vp, P, M) {
  held[0] = P.at[0]; held[1] = P.at[1]; held[2] = P.at[2];
  P.at[0] -= cam.x; P.at[1] -= cam.y; P.at[2] -= cam.z;
  // The hunter's lamps on whatever is ahead of it.
  var k = it.near * (0.45 + 0.55 * light.lamp);
  P.back[0] = it.x - cam.x; P.back[1] = 2.6 - cam.y; P.back[2] = it.z - cam.z; P.back[3] = 1 / 900;
  P.backC[0] = 1.5 * k; P.backC[1] = 1.25 * k; P.backC[2] = 0.85 * k;
  Kit.draw(vp, P, M);
  P.at[0] = held[0]; P.at[1] = held[1]; P.at[2] = held[2];
}

/** Flame, tail lamps, head lamps: over the car, in its own sharp patch. */
function carGlows(P, boost, tail) {
  var s, p, ax, ay, az;
  for (s = -1; s <= 1; s += 2) {
    if (boost > 0.05) {
      var fl = 0.75 + 0.25 * Math.sin(now * 57 + s) + 0.2 * Math.sin(now * 91);
      p = at(P, s * 0.205, 1.22, -2.14);
      ax = p[0] - cam.x; ay = p[1] - cam.y; az = p[2] - cam.z;
      // Two tongues of flame, laid back and up: balls of it down each, white at the pipe and red where it tears off.
      for (var j = 5; j >= 0; j--) {
        var q = j / 5, lick = Math.sin(now * 31 + j * 2.1 + s * 1.7) * 0.10 * q;
        p = at(P, s * (0.225 + 0.34 * q) + lick, 1.24 + 0.42 * q * fl, -2.16 - 1.7 * q * boost * fl);
        var big = (0.12 + 0.13 * Math.sin(Math.PI * (0.2 + 0.7 * q))) * boost * (0.85 + 0.3 * fl);
        face(p[0] - cam.x, p[1] - cam.y, p[2] - cam.z, big, big, PUFF, 255, 255, 200 - 160 * q, 110 - 100 * q, 220 - 120 * q, now * 9 + j);
      }
      face(ax, ay, az, 0.62 * boost, 0.62 * boost, GLOW, 255, 255, 120, 40, 200 * fl, 0);
    }
    if (tail > 0.05) {
      p = at(P, s * 0.47, 0.86, -1.98);
      face(p[0] - cam.x, p[1] - cam.y, p[2] - cam.z, 0.42, 0.42, GLOW, 255, 255, 40, 24, 200 * tail, 0);
    }
  }
}
/** Two sheets of water off each front wheel, thrown out and back, never the same twice. */
function wash(P, K, fwd) {
  if (K.wet < 2) { return; }
  var k = clamp(fwd / 18, 0, 1) * K.wet / 4;
  var l = 0.55 + 0.45 * P.sun - 0.35 * light.night;
  for (var s = -1; s <= 1; s += 2) {
    for (var i = 0; i < 3; i++) {
      var f = now * 7 + i * 0.37 + s;
      f -= Math.floor(f);
      var p = at(P, s * 0.98, 0.02, 1.25 - i * 0.2);
      var ax = p[0] - cam.x, ay = Math.max(p[1], 0.02) - cam.y, az = p[2] - cam.z;
      p = at(P, s * (1.5 + 1.5 * f * k + 0.3 * i), 0.35 + (0.9 + 0.3 * Math.sin(now * 31 + i * 2 + s)) * k * (1.1 - 0.5 * f), 0.7 - 1.7 * f - 0.4 * i);
      streak(ax, ay, az, p[0] - cam.x, p[1] - cam.y, p[2] - cam.z, 0.20 + 0.30 * f, WISP, 0, 220 * l, 228 * l, 240 * l, 235 * k * (1 - f * 0.7));
    }
  }
}
function drawHero(vp) { drawCar(vp, hero, nearMesh); carGlows(hero, me.boost, 0.35 + 0.65 * light.lamp); cardsFlush(vp); }
function drawRival(vp) { drawCar(vp, rival, nearMesh); carGlows(rival, game.surge ? 0.8 : 0, 0.35 + 0.65 * light.lamp); cardsFlush(vp); }
function drawTruck(vp) { drawCar(vp, truck, truckMesh); truckGlows(truck.at[0] - cam.x, truck.at[1] - cam.y, truck.at[2] - cam.z, truck.R, truck.U, truck.F, 1); cardsFlush(vp); }

function truckGlows(x, y, z, R, U, F, k) {
  for (var i = 0; i < TRUCK_LAMPS.length; i++) {
    var l = TRUCK_LAMPS[i];
    var f = l[2] + 0.25;
    var r = (l[3] > 0.17 ? 0.85 : 0.60) * k;
    var fl = 225 + 25 * Math.sin(now * 23 + i * 2);
    face(x + R[0] * l[0] + U[0] * l[1] + F[0] * f, y + R[1] * l[0] + U[1] * l[1] + F[1] * f, z + R[2] * l[0] + U[2] * l[1] + F[2] * f, r, r, GLOW, 255, 255, 214, 140, fl, 1);
  }
}

var CAR_BOX = [1.22, 0, -2.35, 1.80, 2.10];
var TRUCK_BOX = [1.75, 0, -3.3, 3.5, 3.2];
function closeUp(P, B, fn, tail) {
  var n = 0;
  for (var i = 0; i < 8; i++) {
    var x = i & 1 ? B[0] : -B[0], y = i & 2 ? B[3] : B[1], z = i & 4 ? B[4] : B[2];
    for (var c = 0; c < 3; c++) { heroPts[n * 3 + c] = P.at[c] + P.R[c] * x + P.U[c] * y + P.F[c] * z; }
    heroPts[n * 3] -= cam.x; heroPts[n * 3 + 1] -= cam.y; heroPts[n * 3 + 2] -= cam.z;
    n++;
  }
  if (tail > 0) {
    at(P, -0.5, 2.8, -2.0); heroPts[n * 3] = spot[0] - cam.x; heroPts[n * 3 + 1] = spot[1] - cam.y; heroPts[n * 3 + 2] = spot[2] - cam.z; n++;
  }
  return Picture.closeUp(cam.vp, heroPts, n, fn);
}

/* ---- the mirror ---- */

var mirProg = null;
var mirQuad = null;
var mirVp = new Float32Array(16);
var mirTruck = null;
var MIR_FOV = 15 * Math.PI / 180;
var mirL = [0, 0, 0];
var mirR = [0, 0, 0];
function mirrorInit() {
  mirProg = R3.program('attribute vec2 aP;\nvarying highp vec2 vP;\nvoid main() { vP = aP; gl_Position = vec4(aP, 0.0, 1.0); }\n',
    HP_DEF + 'precision HP float;\nuniform vec4 uM;\nuniform vec4 uS;\nuniform vec3 uWallL;\nuniform vec3 uWallR;\nuniform vec3 uFloor;\nuniform vec3 uFog;\nuniform vec3 uTop;\nuniform vec3 uGlow;\nuniform sampler2D uNear;\nuniform sampler2D uWall;\nvarying highp vec2 vP;\nvoid main() {\n'
    + '  vec2 r = vec2(vP.x * uM.x, vP.y * uM.y + uM.z);\n'
    // The road behind, as a corridor: floor, two walls, sky; it bends as the road does.
    + '  float b = uS.y;\n  float f = 2.0 / max(-r.y, 0.0005);\n  float x = r.x + b * min(f, 90.0) * 0.004;\n  float w = (x > 0.0 ? 14.0 - uS.z : 14.0 + uS.z) / max(abs(x), 0.0005);\n'
    + '  float d = min(f, w);\n  float h = r.y * w;\n'
    + '  vec3 c;\n  if (f < w) {\n    vec4 t = texture2D(uNear, vec2(r.x * d * 0.12, d * 0.12 + uS.x * 0.25), 0.0);\n    float rut = 1.0 - smoothstep(0.15, 0.5, abs(abs(r.x * d) - 0.95));\n    c = uFloor * (0.45 + 1.1 * t.b) * (1.12 - 0.35 * rut - 0.25 * smoothstep(2.5, 5.0, abs(r.x * d)));\n  } else {\n'
    + '    vec3 t = texture2D(uWall, vec2(w * 0.025 + uS.x * 0.025, -h * 0.025), 0.0).rgb;\n    c = (x > 0.0 ? uWallR : uWallL) * t * 1.5;\n    c /= 1.0 + max(max(c.r, c.g) - 0.52, 0.0) * 0.78;\n    c = mix(c, uTop, smoothstep(22.0, 24.5, h + 4.0 * sin(w * 0.05 + uS.x * 0.05)));\n  }\n'
    + '  c = mix(c, uFog, clamp(1.0 - exp(-d * 0.0075), 0.0, 0.8));\n'
    + '  c += uGlow * exp(-dot(r - vec2(uM.w, 0.0), r - vec2(uM.w, 0.0)) * uS.w);\n'
    // Glass: darker toward its rim.
    + '  c *= 1.0 - 0.30 * smoothstep(0.75, 1.0, abs(vP.x)) - 0.22 * smoothstep(0.55, 1.0, abs(vP.y));\n  gl_FragColor = vec4(c, 1.0);\n}\n',
    ['aP'], ['uM', 'uS', 'uWallL', 'uWallR', 'uFloor', 'uFog', 'uTop', 'uGlow', 'uNear', 'uWall']);
  mirQuad = buffer(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]));
}

function mirrorDraw() {
  var W = window.innerWidth, H = window.innerHeight;
  var kx = canvas.width / W, ky = canvas.height / H;
  var ux = W / 1896, uy = H / 811;
  var w = Math.round(MIRROR[2] * ux * kx), h = Math.round(MIRROR[3] * uy * ky);
  var x = Math.round(MIRROR[0] * ux * kx), y = canvas.height - Math.round(MIRROR[1] * uy * ky) - h;
  gl.viewport(x, y, w, h);
  gl.scissor(x, y, w, h);
  gl.enable(gl.SCISSOR_TEST);
  gl.clear(gl.DEPTH_BUFFER_BIT);
  gl.disable(gl.DEPTH_TEST);
  gl.disable(gl.BLEND);
  var t = Math.tan(MIR_FOV / 2);
  var asp = MIRROR[2] * ux / (MIRROR[3] * uy);
  // The glass is a little round, so that what is far off can still be seen: distance is drawn in, but always in order.
  var away = 7 + 26 * Math.log(1 + it.gap / 12);
  var right = it.s - me.s;                                    // metres to your right of you, and so in the glass
  var seen = clamp(right * (0.45 + 0.55 * smoothstep(40, 5, it.gap)), -0.36 * away, 0.36 * away);
  var pr = R3.use(mirProg);
  var u = pr.u;
  gl.uniform4f(u.uM, t * asp, t, 0.018, seen / away);
  gl.uniform4f(u.uS, (-fx.v * STRETCH) % 400, (pathSlope(me.z - 50, 8) - pathSlope(me.z, 8)) * 1.2, -me.s, 90);
  var L = light;
  for (var c = 0; c < 3; c++) { mirL[c] = L.sky[c] * 0.55 + L.bounce[c] * 0.8 + L.gnd[c] * 0.3; mirR[c] = L.sunCol[c] * 0.62 + L.sky[c] * 0.6 + L.bounce[c]; }
  var dull = 0.55 * smoothstep(1.4, 3, mirR[0] / Math.max(0.05, mirR[1])), mean = (mirR[0] + mirR[1] + mirR[2]) / 3;
  for (c = 0; c < 3; c++) { mirR[c] = lerp(mirR[c], mean, dull); }
  gl.uniform3fv(u.uWallL, mirL);                            // a glass keeps right on the right: the lit wall too
  gl.uniform3fv(u.uWallR, mirR);
  gl.uniform3f(u.uFloor, L.sand[0] * (L.sky[0] + 0.4 * L.sunCol[0]) * 0.8, L.sand[1] * (L.sky[1] + 0.4 * L.sunCol[1]) * 0.8, L.sand[2] * (L.sky[2] + 0.4 * L.sunCol[2]) * 0.8);
  // Haze between rock and rock is the colour of the rock's own light, not of the open sky.
  gl.uniform3f(u.uFog, lerp(L.fogA[0], mirR[0] * 0.62, 0.6), lerp(L.fogA[1], mirR[1] * 0.42, 0.6), lerp(L.fogA[2], mirR[2] * 0.32, 0.6));
  gl.uniform3fv(u.uTop, L.mid);
  var g = 0.10 + 0.35 * it.near + 0.12 * L.lamp;
  gl.uniform3f(u.uGlow, g, g * 0.8, g * 0.45);
  gl.uniform1i(u.uNear, 0);
  gl.uniform1i(u.uWall, 1);
  gl.activeTexture(gl.TEXTURE1);
  gl.bindTexture(gl.TEXTURE_2D, landTex.wall);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, landTex.near);
  gl.bindBuffer(gl.ARRAY_BUFFER, mirQuad);
  gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 8, 0);
  gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
  frameStats.draws++;
  gl.enable(gl.DEPTH_TEST);
  // In the glass: right stays right (-x here), and what is behind lies ahead (+z).
  var fwdM = [0, -0.018, 1];
  R3.viewProj(mirVp, MIR_FOV, asp, 0.8, 400, fwdM, UP);
  var P = mirTruck;
  P.at[0] = -seen; P.at[1] = -1.95 + 0.04 * Math.sin(now * 13) * clamp(fv.v, 0, 1); P.at[2] = away + 2.8;
  Kit.aim(P, Math.PI + 0.02 * Math.sin(now * 1.3), 0.01 * Math.sin(now * 9), 0.02 * Math.sin(now * 5.3));
  P.sun = 0.35 + 0.35 * me.sun;
  P.lamp = 1;
  P.spin = -(now * 12) % 6.2832;
  P.haze = 0.6;
  var kz = light.key[2], sz = light.sun[2];
  light.key[2] = -kz; light.sun[2] = -sz;
  Kit.draw(mirVp, P, truckMesh);
  light.key[2] = kz; light.sun[2] = sz;
  truckGlows(P.at[0], P.at[1], P.at[2], P.R, P.U, P.F, 1 + it.gap * 0.008);
  cardsFlush(mirVp);
  gl.disable(gl.SCISSOR_TEST);
  gl.viewport(0, 0, canvas.width, canvas.height);
}

/* ---- one frame ---- */

function lampsSet() {
  var k = light.lamp;
  // Yours reach a little way down the road and out to the walls.
  at(hero, 0, 1.1, 1.6);
  lamp(0, spot[0], spot[1], spot[2], 30, 2.6 * k, 2.1 * k, 1.35 * k, hero.F[0], hero.F[1] - 0.10, hero.F[2], 1);
  var n = it.near * (0.22 + 0.78 * k);
  if (n > 0.01) { lamp(1, it.x, 2.9, Math.min(it.z, me.z - 7), 46, 2.3 * n, 1.8 * n, 1.0 * n, 0, -0.03, 1, 0.92); } else { lampOff(1); }
}

/** Whether there is rock on the straight line from the eye to a car at x, z. */
function inSight(x, z) {
  for (var i = 1; i < 12; i++) {
    var pz = lerp(cam.z, z, i / 11);
    var s = pathX(pz) - lerp(cam.x, x, i / 11);
    if (Math.abs(s) > 13.8) { return false; }
    if (inRock(s, pz, 0.2)) { return false; }
  }
  return true;
}
/** Whether a place across the road is in, or within `by` metres of, the rock that parts a fork. */
function inRock(s, z, by) {
  var m = z / STRETCH;
  var f = forkAt(m);
  if (!f) { return false; }
  var r = rampAt(f, m);
  return r > 0 && (f.slot ? Math.abs(Math.abs(s) - 6.5) < 1.5 * r + by : Math.abs(s) < 3 * r + by);
}

/** Head lamps, seen in the dust of the evening. */
function beams(P, k) {
  if (k < 0.1) { return; }
  for (var s = -1; s <= 1; s += 2) {
    var p = at(P, s * 0.30, 0.95, 1.7);
    var ax = p[0] - cam.x, ay = p[1] - cam.y, az = p[2] - cam.z;
    p = at(P, s * 1.5, 0.5, 15);
    streak(ax, ay, az, p[0] - cam.x, p[1] - cam.y, p[2] - cam.z, 1.5, GLOW, 255, 120, 96, 58, 100 * k);
  }
}

function render() {
  thrift = clamp(thrift + (lastTris > 50000 ? -0.05 : lastTris < 43000 ? 0.004 : 0), 0.4, 1);
  frameStats.draws = frameStats.tris = 0;
  R3.viewProj(cam.vp, view.fov, view.asp, 0.45, 10000, cam.fwd, UP);
  R3.frustum(cam.planes, cam.vp);
  Picture.beginWorld();
  gl.clearColor(light.fogA[0], light.fogA[1], light.fogA[2], 1);
  gl.depthMask(true);
  gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
  gl.enable(gl.DEPTH_TEST);
  gl.disable(gl.BLEND);
  lampsSet();
  if (!lanternCards(cam, now)) { lampOff(2); }
  if (me.boost > 0.05) {
    // The flame lights the road and the rock beside her.
    at(hero, 0, 1.3, -2.9);
    var fire = me.boost * (0.85 + 0.15 * Math.sin(now * 43));
    lamp(2, spot[0], spot[1], spot[2], 8, 0.50 * fire, 0.25 * fire, 0.09 * fire, 0, 1, 0, 0);
  }
  landDraw(cam);
  parts[0] = frameStats.tris;
  riverDraw(cam, now);
  vegDraw(cam, now);
  parts[1] = frameStats.tris;
  thingsDraw(cam, now);
  parts[2] = frameStats.tris;
  var there = them.on && game.s !== 0;
  var dx = them.x - cam.x, dz = them.z - cam.z;
  var dist = there ? Math.sqrt(dx * dx + dz * dz) : 1e9;
  var ahead = dx * cam.fwd[0] + dz * cam.fwd[2];
  // In her own sharp patch she is drawn over everything, so only when no rock stands between.
  var sharp = dist < 42 && ahead > 2.6 && inSight(them.x, them.z);
  if (there && !sharp && ahead > 2 && dist < 700) { drawCar(cam.vp, rival, farMesh); }
  if (game.s === 2) { drawCar(cam.vp, truck, truckMesh); }
  skyDraw(cam, now);
  sunCards(cam);
  cloudCards(cam, now);
  shadowCards(hero, me.sun, 1);
  if (there && ahead > 0 && dist < 260) { shadowCards(rival, them.sun, 1); }
  if (game.s === 2) { shadowCards(truck, truck.sun, 1.5); truckGlows(truck.at[0] - cam.x, truck.at[1] - cam.y, truck.at[2] - cam.z, truck.R, truck.U, truck.F, 1.5); }
  if (there && !sharp && ahead > 2 && dist < 700) { face(dx, 0.9 - cam.y, dz, 0.5 + dist * 0.006, 0.5 + dist * 0.006, GLOW, 255, 255, 70, 110, 110 + 40 * Math.sin(now * 6), 0); }
  beams(hero, light.lamp);
  if (there && !sharp && ahead > 0 && dist < 200) { beams(rival, light.lamp); }
  scarDraw(cam);
  partDraw(cam);
  if (game.s === 1) {
    airCards(fv.v * STRETCH);
    wash(hero, heroCar, fv.v * STRETCH);
    if (them.on && ahead > 0 && dist < 120) { wash(rival, rivalCar, rx.rate * STRETCH); }
  }
  cardsFlush(cam.vp);
  Picture.endWorld();
  parts[3] = frameStats.tris;
  if (sharp && them.z >= me.z) { closeUp(rival, CAR_BOX, drawRival, 1); }
  closeUp(hero, CAR_BOX, drawHero, 1);
  if (sharp && them.z < me.z) { closeUp(rival, CAR_BOX, drawRival, 1); }
  if (game.s < 2) { mirrorDraw(); }
  lastTris = frameStats.tris;
}

/** Where she stands in the picture: across, the ground under her, width (pixels of 1896 x 811), nose up (degrees). For the bench. */
function onScreen() {
  var m = cam.vp;
  function put(x, y, z) { x -= cam.x; y -= cam.y; z -= cam.z; var w = m[3] * x + m[7] * y + m[11] * z + m[15]; return [948 + 948 * (m[0] * x + m[4] * y + m[8] * z + m[12]) / w, 405.5 - 405.5 * (m[1] * x + m[5] * y + m[9] * z + m[13]) / w]; }
  at(hero, -1.17, 0, -1.6); var a = put(spot[0], spot[1], spot[2]);
  at(hero, 1.17, 0, -1.6); var b = put(spot[0], spot[1], spot[2]);
  at(hero, 0, 1.75, -0.6); var c = put(spot[0], spot[1], spot[2]);
  return ((a[0] + b[0]) / 2).toFixed(0) + ',' + ((a[1] + b[1]) / 2).toFixed(0) + ',' + (b[0] - a[0]).toFixed(0) + ',' + c[1].toFixed(0) + ',' + (Math.asin(hero.F[1]) * 57.3).toFixed(1) + ',' + me.drive.toFixed(2);
}

Stage.run({
  level: 'drive.level',
  init: function () {
    driveLandInit();
    lookInit();
    vegInit();
    Kit.init();
    nearMesh = buildBuggy(1);
    farMesh = buildBuggy(0.5);
    truckMesh = buildTruck(0.7);
    thingsInit();
    mirrorInit();
    if (!hero) {
      hero = Kit.pose();
      hero.paint = [0.09, 0.62, 0.58];
      rival = Kit.pose();
      rival.paint = [0.95, 0.27, 0.50];
      truck = Kit.pose();
      mirTruck = Kit.pose();
      heroCar = carNew(HUBS, TYRE_F, TYRE_R);
      rivalCar = carNew(HUBS, TYRE_F, TYRE_R);
      truckCar = carNew(T_HUBS, 0.82, 0.82);
    }
  },
  feed: feed,
  step: step,
  ready: function () { return landReady && landLeft === 0; },
  render: render,
  note: function () { return 'm=' + (me.z / STRETCH).toFixed(1) + ' s=' + me.s.toFixed(1) + ' gap=' + it.gap.toFixed(1) + ' day=' + light.t.toFixed(2) + ' k=' + parts.map(function (n) { return (n / 1000).toFixed(1); }).join('/') + ' cars=' + (nearMesh.count / 3) + '/' + (farMesh.count / 3) + '/' + (truckMesh.count / 3) + ' at=' + onScreen(); }
});
