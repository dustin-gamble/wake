'use strict';

/**
 * CANYON's FLY game in 3D (3.39): a little biplane seen from behind, down a red-rock canyon that Java
 * knows only as metres of run and a height from 0 to 1. CanyonFlightGame.java keeps the rules and the
 * panels; this page is told where things are and shows them exactly there. It decides nothing.
 */

/* Where the plane is on the screen: across, and down. Java puts "+1" and the rest beside it (PAGE_X, PAGE_Y). */
var PLANE_AT = [0.5, 0.60];
var FOV = 42 * Math.PI / 180;
var UP = [0, 1, 0];

var game = { n: -1, s: 0, was: 0, day: 0, p: 0, pull: false, w: 0, boost: false, streak: 0, lives: 3, hurt: 0, scrape: 0, margin: 0, rings: [], rival: null };
var fx = new Follow(0.14, 5);
var fy = new Follow(0.10, 0.5);
var fv = new Follow(0.25, 6);
var rx = new Follow(0.2, 8);
var ry = new Follow(0.14, 0.5);
var fday = new Follow(0.5, 0.4);

var cam = { x: 0, y: 60, z: 0, fwd: [0, 0, 1], forward: true, vp: new Float32Array(16), planes: new Float32Array(24) };
var view = { both: 0, orb: 0, dist: 19, up: 6, y: 0, fov: FOV, shake: 0, turn: 0, ringX: 50, ringY: 50, px: PLANE_AT[0], py: PLANE_AT[1], low: 0, fresh: true };
var me = { x: 0, y: 14, z: 0, alt: 0, was: 14, yaw: 0, pitch: 0, roll: 0, surge: 0, drive: 0, shudder: 0, rock: 9, climb: 0, boost: 0, sun: 1, touch: 0, sink: 0 };
var them = { photo: 0, on: false, x: 0, y: 0, z: 0, roll: 0, was: 0, climb: 0, sun: 1 };
var hero = null;
var rival = null;
var heroPts = new Float32Array(30);
var now = 0;
var canyonReady = false;
var endedAt = -99;
var lastPull = false;
var owed = { dust: 0, spark: 0, vapour: 0, smoke: 0 };

function sameList(a, b) {
  if (a.length !== b.length) { return false; }
  for (var i = 0; i < a.length; i++) { if (Math.abs(a[i] - b[i]) > 1e-6) { return false; } }
  return true;
}

/* ---------------- what Java says ---------------- */

function feed(s, events) {
  if (s.n !== game.n || !sameList(s.c, rule.c) || s.off !== dayOffset) {
    game.n = s.n;
    rule.c = s.c;
    rule.key = s.c.join(',') + '/' + s.off;
    dayOffset = s.off;
    clearRows();
    ringDone.length = 0;
    fx.fresh = fy.fresh = fv.fresh = rx.fresh = ry.fresh = fday.fresh = false;
    ps.t.fill(9);
    view.fresh = true;
    me.sink = me.shudder = me.boost = me.surge = 0;
    me.rock = 9;
    gateHit = endedAt = -99;
  }
  if (forksChanged(s.f)) {
    var f = [];
    for (var i = 0; i < s.f.length; i += 3) { f.push({ start: s.f[i], slot: s.f[i + 1] === 1, chosen: s.f[i + 2] }); }
    rule.forks = f;
  }
  fx.set(s.x, s.s === 1 ? s.v : 0);
  fy.set(s.y, 0);
  fv.set(s.v, 0);
  fday.set(s.day, 0);
  if (s.r && s.r.length) {
    rx.set(s.r[0], s.s === 1 ? s.r[1] : 0);
    ry.set(s.r[2], 0);
    them.on = true;
  } else { them.on = false; }
  if (s.s === 3 && game.s !== 3) { endedAt = now; }
  game.s = s.s;
  game.p = s.p;
  game.pull = !!s.u;
  game.w = s.w;
  game.boost = !!s.b;
  game.streak = s.st;
  game.lives = s.l;
  game.hurt = s.h;
  game.scrape = s.sc;
  game.margin = s.m;
  game.rings = s.q;
  for (i = 0; events && i < events.length; i++) { happened(events[i]); }
}

function forksChanged(f) {
  if (f.length !== rule.forks.length * 3) { return true; }
  for (var i = 0; i < rule.forks.length; i++) {
    if (Math.abs(rule.forks[i].start - f[i * 3]) > 1e-3 || rule.forks[i].slot !== (f[i * 3 + 1] === 1)) { return true; }
    rule.forks[i].chosen = f[i * 3 + 2];
  }
  return false;
}

function rnd(a, b) { return a + (b - a) * Math.random(); }

/** A burst round a ring: along it, or from its middle. */
function burst(at, branch, n, r0, kind, speed, life, size, r, g, b) {
  var z = at * STRETCH;
  var x = pathX(z);
  var y = me.y;
  for (var i = 0; i < game.rings.length; i += 5) {
    if (Math.abs(game.rings[i] - at) < 0.06 && Math.max(0, game.rings[i + 3]) === Math.max(0, branch)) { y = heightOf(game.rings[i + 1]); }
  }
  var fwd = fv.v * STRETCH;
  for (i = 0; i < n; i++) {
    var a = (i + Math.random()) / n * 6.2832;
    var c = Math.cos(a);
    var s = Math.sin(a) * (branch === 2 ? 0.4 : 1);
    var v = speed * rnd(0.5, 1);
    // They leave with most of the plane's own speed, or they would be behind the camera at once.
    emit(kind, x + c * r0, y + s * r0, z, c * v, s * v, fwd * rnd(0.75, 1.15), life * rnd(0.7, 1.2), size * rnd(0.7, 1.3), 0, r, g, b, 255);
  }
}

function happened(e) {
  var k = e[0];
  if (k === 'ring') {
    ringIs(e[1], e[2], e[3]);
    if (e[3] === 1) {
      burst(e[1], e[2], 34, 10, SPARK, 15, 0.8, 0.34, 120, 255, 226);
      burst(e[1], e[2], 1, 0, GLINT, 0, 0.35, 5, 60, 120, 108);
      view.kick = 0.6;
    } else if (e[3] === 2) {
      // A close shave: sparks off the rim on the side that nearly touched.
      var up = e[5] > 0 ? 1 : -1;
      for (var i = 0; i < 26; i++) { emit(SPARK, me.x + rnd(-4, 4), me.y + up * rnd(1.5, 2.5), me.z + rnd(-2, 2), rnd(-7, 7), up * rnd(-2, 7), fv.v * STRETCH * rnd(0.5, 1), rnd(0.35, 0.8), 0.24, 0, 255, 196, 90, 255); }
      me.shudder = Math.max(me.shudder, 0.35);
    } else {
      burst(e[1], e[2], 14, 11, SPARK, 7, 0.6, 0.26, 255, 214, 110);
    }
    if (e[4] >= 0) {
      var c = e[4] === 0 ? [110, 255, 236] : e[4] === 1 ? [255, 96, 96] : [255, 190, 70];
      burst(e[1], e[2], 26, 0.8, SPARK, 13, 0.9, 0.36, c[0], c[1], c[2]);
      burst(e[1], e[2], 1, 0.5, GLINT, 2, 0.4, 3, c[0] * 0.6, c[1] * 0.6, c[2] * 0.6);
    }
  } else if (k === 'miss') {
    ringIs(e[1], e[2], 3);
    me.shudder = 0.8;
    me.rock = 0;
    view.shake = 1;
    for (i = 0; i < 34; i++) { emit(SPARK, me.x + rnd(-15, 15), me.y + rnd(-14, 12), me.z + rnd(6, 26), rnd(-8, 8), rnd(-4, 8), fv.v * STRETCH * rnd(0.6, 1.1), rnd(0.5, 1.3), 0.40, 0, 255, 96, 60, 255); }
  } else if (k === 'boost') {
    view.kick = 1;
    for (i = 0; i < 18; i++) { emit(SPARK, me.x + rnd(-1, 1), me.y - 0.4, me.z - 2, rnd(-6, 6), rnd(-4, 6), fv.v * STRETCH * 0.6, rnd(0.4, 0.9), 0.34, 0, 255, 160, 60, 255); }
  } else if (k === 'gate') {
    gateHit = now;
    gateAt = Math.round(fx.v / 400) - 1;
    for (i = 0; i < 46; i++) {
      var q = i % 4;
      emit(PAPER, me.x + rnd(-22, 22), me.y + rnd(2, 16), me.z + rnd(6, 30), rnd(-3, 3), rnd(0, 5), fv.v * STRETCH * rnd(0.6, 1.1), rnd(1.2, 2.4), rnd(0.35, 0.6), 0,
        q === 0 ? 60 : 255, q === 0 ? 220 : q === 1 ? 196 : q === 2 ? 110 : 245, q === 0 ? 200 : q === 1 ? 70 : q === 2 ? 90 : 225, 255);
    }
  } else if (k === 'rock') {
    view.shake = Math.max(view.shake, 0.7);
    me.shudder = Math.max(me.shudder, 0.6);
    owed.dust += 8;
    owed.spark += 14;
  } else if (k === 'finish') {
    endedAt = now;
  }
}

/* ---------------- every frame ---------------- */

function toward(a, b, dt, tau) { return a + (b - a) * ease(dt, tau); }

function step(dt) {
  now += dt;
  var x = fx.step(dt);
  var v = fv.step(dt);
  me.alt = fy.step(dt);
  setHour(clamp(fday.step(dt), 0, 1.3));
  var live = game.s === 1;
  var going = clamp(v / 3, 0, 1);

  // The pull: it surges ahead of where the rules have it by no more than its own length, and eases back.
  var pull = live && game.pull ? 0.35 + 0.65 * smooth01(game.p * 1.4) : 0;
  me.drive = toward(me.drive, pull, dt, pull > me.drive ? 0.10 : 0.42);
  me.surge = toward(me.surge, me.drive * 2.6 + (game.boost ? 1.6 : 0), dt, 0.12);
  me.rock += dt;
  me.boost = toward(me.boost, game.boost ? 1 : 0, dt, game.boost ? 0.12 : 0.5);
  me.z = x * STRETCH + me.surge;
  me.x = pathX(me.z);
  gapAt(me.z, heightOf(me.alt));
  var want = heightOf(me.alt);
  // Where the rules have it inside rock, it is on the rock's face: wheels below, top wing above.
  var y = clamp(want, gapLo + 2.0, Math.max(gapLo + 2.0, gapHi - 1.9));
  if (game.s === 2) { me.sink += dt; y = Math.max(gapLo + 2.0, y - me.sink * me.sink * 1.6); }
  if (game.s === 0) { y += 0.5 * Math.sin(now * 0.9); }
  var climb = view.fresh ? 0 : (y - me.was) / Math.max(dt, 0.001);
  me.was = y;
  me.y = y;
  me.climb = toward(me.climb, clamp(climb, -40, 40), dt, 0.16);

  var fly = Math.max(v * STRETCH, 13);
  me.shudder *= Math.exp(-dt * 1.9);
  var bump = me.shudder + (game.scrape ? 0.35 : 0) + 0.12 * me.boost;
  var j1 = Math.sin(now * 41) * Math.sin(now * 13.7);
  var j2 = Math.sin(now * 47 + 1) * Math.cos(now * 17.3);
  var bend = (pathSlope(me.z + 26, 12) - pathSlope(me.z - 8, 12)) / 34;
  var roll = -Math.atan(bend * 150) * (0.25 + 0.75 * going);
  var wasRoll = me.roll;
  me.roll = toward(me.roll, roll, dt, 0.30);
  var pitch = Math.atan2(me.climb, fly) * 0.72 + 0.17 * me.drive - 0.03 * going + 0.10 * (1 - going);
  var wasPitch = me.pitch;
  me.pitch = toward(me.pitch, clamp(pitch, -0.62, 0.62), dt, 0.11);
  me.yaw = Math.atan(pathSlope(me.z + 6, 12));
  if (!hero) { return; }
  hero.at[0] = me.x; hero.at[1] = me.y; hero.at[2] = me.z;
  var idle = 1 - going;
  // Buffeted by a ring it missed: over on one wing, back past level, and still.
  var rk = me.rock < 3 ? Math.exp(-me.rock * 1.5) : 0;
  Plane.aim(hero, me.yaw + 0.02 * Math.sin(now * 0.7), me.pitch + bump * j2 * 0.07 - 0.16 * rk * Math.sin(me.rock * 5) + idle * 0.03 * Math.sin(now * 1.3), me.roll + bump * j1 * 0.20 + 0.62 * rk * Math.sin(me.rock * 7.5) + 0.035 * Math.sin(now * 0.93) + 0.02 * Math.sin(now * 2.1) + (game.s === 2 ? -0.35 * smooth01(me.sink) : 0));
  hero.ail = clamp((me.roll - wasRoll) / Math.max(dt, 0.004) * 0.45 + 0.10 * Math.sin(now * 2.1) + bump * j1 * 0.3, -0.4, 0.4);
  hero.ele = clamp(-(me.pitch - wasPitch) / Math.max(dt, 0.004) * 0.35 - me.drive * 0.16 + bump * j2 * 0.2, -0.45, 0.45);
  hero.rud = clamp(me.roll * 0.35, -0.3, 0.3);
  hero.wave += dt * (0.5 + 0.7 * going + 0.5 * me.boost);
  hero.lift = 0.30 * (1 - going) * (1 - me.boost);
  hero.sway = me.roll * 0.5;
  hero.spin = (hero.spin + dt * (26 + 9 * me.drive)) % 6.2832;
  hero.blur = 0.34 - 0.12 * me.drive;
  hero.lamp = light.lamp;
  hero.heat = Math.max(me.boost * (0.7 + 0.3 * Math.sin(now * 31)) * 0.8, clamp(game.hurt, 0, 1) * 0.0);
  var sun = litAt(me.x, me.y + 2.5, me.z);
  me.sun = toward(me.sun, sun, dt, view.fresh ? 0.001 : 0.09);
  hero.sun = me.sun;

  rivalStep(dt, x);
  placeCamera(dt, going);
  leaveTraces(dt, going);
  partStep(dt);
  canyonReady = landStep(cam.z, canyonReady || !splashShown ? 3 : 40);
}

/** The rival is on the line, except near you: there it flies off your right wing, so you never pass through each other. */
function rivalStep(dt, x) {
  if (!them.on) { return; }
  var z = rx.step(dt) * STRETCH;
  var alt = ry.step(dt);
  var gap = z / STRETCH - x;
  // For the photograph it comes back onto the line, unless the two are wing to wing.
  var photo = game.s === 3 ? 1 : 0;
  them.photo = view.fresh ? photo : toward(them.photo, photo, dt, 0.35);
  var s = 12.5 * lerp(smoothstep(11, 3.5, Math.abs(gap)), smoothstep(2.4, 1.3, Math.abs(gap)), them.photo);
  var yaw = Math.atan(pathSlope(z + 6, 12));
  gapAt(z, heightOf(alt));
  var y = clamp(heightOf(alt), gapLo + 2, Math.max(gapLo + 2, gapHi - 2)) + 0.5 * Math.sin(now * 0.8 + 2);
  them.climb = view.fresh ? 0 : toward(them.climb, clamp((y - them.was) / Math.max(dt, 0.001), -40, 40), dt, 0.2);
  them.was = y;
  them.x = pathX(z) - Math.cos(yaw) * s;
  them.z = z + Math.sin(yaw) * s;
  them.y = y;
  var bend = (pathSlope(z + 26, 12) - pathSlope(z - 8, 12)) / 34;
  them.roll = toward(them.roll, -Math.atan(bend * 170) + 0.10 * Math.sin(now * 0.6), dt, 0.3);
  rival.at[0] = them.x; rival.at[1] = them.y; rival.at[2] = them.z;
  Plane.aim(rival, yaw, Math.atan2(them.climb, 32) * 0.7 + 0.03 * Math.sin(now * 2.6), them.roll);
  rival.ail = 0.12 * Math.sin(now * 1.7);
  rival.wave += dt * 1.15;
  rival.spin = (rival.spin + dt * 29) % 6.2832;
  rival.lamp = light.lamp;
  them.sun = toward(them.sun, litAt(them.x, them.y + 2.5, them.z), dt, 0.1);
  rival.sun = them.sun;
}

/*
 * The next ring is what the rower steers for, so it is kept clear of the panels: below the score, inside the height
 * scale. The plane stays where it is in the picture. For a ring that is high the camera sinks behind the plane instead,
 * down to where it looks up past it, and for one that lies round a bend it swings a little to the outside.
 */
var RING_TOP = 0.188;            // how far down the picture its upper edge may come
var RING_IN = [0.115, 0.79];     // and how far across
var SINK = 0.2;                  // never lower than this over the plane
var goal = { up: 99, turn: 0 };
function ringGoal(t, asp, base) {
  var V = view;
  goal.up = 99;
  goal.turn = 0;
  var q = game.rings;
  var best = -1;
  for (var i = 0; i < q.length; i += 5) {
    if (q[i + 4] === 0 && q[i] > fx.v - 0.2 && (best < 0 || q[i] < q[best])) { best = i; }
  }
  if (best < 0 || game.s !== 1) { return; }
  var z = q[best] * STRETCH;
  var ahead = z - me.z;
  if (ahead > 1100) { return; }
  var x = pathX(z);
  var away = Math.max(8, Math.sqrt((x - cam.x) * (x - cam.x) + (z - cam.z) * (z - cam.z)));
  // As big as it is drawn, with its glow.
  var r = Math.max(RING_R, away * 0.044) * 1.15;
  var top = heightOf(q[best + 1]) + r;
  // Reckoned for where a stroke puts it highest, or the ring would bob up behind the panel on every pull.
  t = Math.tan(FOV / 2);
  var dist = 18.5;
  var tip = Math.atan((2 * (PLANE_AT[1] - 0.045 - 0.12 * V.low) - 1) * t);
  // How far down the picture its top is with the camera u over the plane.
  function at(u) { return 0.5 - 0.5 * Math.tan(clamp(Math.atan((top - V.y - u) / away) + Math.atan(u / dist) - tip, -1.4, 1.4)) / t; }
  if (at(base) < RING_TOP) {
    var lo = SINK;
    var hi = base;
    for (i = 0; i < 7; i++) { var mid = (lo + hi) / 2; if (at(mid) < RING_TOP) { hi = mid; } else { lo = mid; } }
    goal.up = lo;
  }
  // Across: where it would be with no turn at all, and how much turn brings it in.
  var gain = 1 - V.dist / away;
  if (gain > 0.25) {
    var yaw = Math.atan2(cam.fwd[0], cam.fwd[2]);
    var off = Math.atan2(x - cam.x, z - cam.z) - yaw + V.turn * gain;       // left of the middle is +
    var w = Math.atan(r / away);
    var left = Math.atan((1 - 2 * RING_IN[0]) * t * asp) - w;
    var right = Math.atan((2 * RING_IN[1] - 1) * t * asp) - w;
    goal.turn = clamp((off > left ? off - left : off < -right ? off + right : 0) / gain, -0.36, 0.36) * smoothstep(20, 60, ahead);
  }
}

function placeCamera(dt, going) {
  var V = view;
  var done = game.s === 3;
  var orb = 0;
  var both = 0;
  // On the pull the plane draws ahead of the camera, and the view stretches after it; on the recovery it drifts back.
  var dist = 17.8 + 3.5 * me.boost + 5.6 * me.drive;
  var up = 6.0;
  var fov = FOV * (1 + 0.16 * me.boost + 0.075 * me.drive);
  var px = PLANE_AT[0];
  var py = PLANE_AT[1] - 0.045 * me.drive;
  var tau = 0.35;
  var quick = 0.10;
  if (game.s === 0) {
    // Waiting for the first stroke: walk round it.
    orb = 0.95 * Math.sin(now * 0.22 + 0.6);
    dist = 15.5;
    up = 3.6;
    tau = view.fresh ? 0.001 : 0.8;
  } else if (game.s === 2) {
    orb = 0.5 * smooth01(me.sink / 5);
    dist = 24;
    tau = 0.9;
  } else if (done) {
    // The photograph: from the right, against the light, both of them in it if they are near enough.
    // It looks at the point between them, and both stand inside the window of the card (0.17-0.83 across, 0.11-0.73 down).
    var sep = them.on ? Math.abs(rx.v - fx.v) * STRETCH : 99;
    both = 1 - smoothstep(40, 60, sep);
    orb = 0.80;
    dist = 17 + both * (sep * 0.5 + Math.min(40, Math.abs(me.y - them.y)) * 1.35 - 2 + 9 * smoothstep(20, 9, sep));
    up = -1.2;
    px = 0.5;
    py = lerp(0.50, 0.42, both);
    tau = 0.32;
  }
  var asp = window.innerWidth / Math.max(1, window.innerHeight);
  if (!V.fresh) { ringGoal(Math.tan(V.fov / 2), asp, up); up = Math.min(up, goal.up); }
  if (game.s !== 1) { quick = Math.min(tau, 0.3); }
  if (V.fresh) { tau = quick = 0.001; }
  V.orb = toward(V.orb, orb, dt, tau);
  V.dist = toward(V.dist, dist, dt, quick);
  V.up = toward(V.up, up, dt, tau);
  V.turn = V.fresh ? 0 : toward(V.turn, goal.turn, dt, 0.6);
  V.fov = toward(V.fov, fov, dt, Math.max(quick, 0.12));
  V.both = toward(V.both, both, dt, tau);
  V.px = toward(V.px, px, dt, tau);
  V.py = toward(V.py, py, dt, quick);
  V.y = V.fresh ? me.y : toward(V.y, me.y, dt, 0.14);
  V.shake *= Math.exp(-dt * 3.2);

  // Behind it down the canyon, and a little to the outside of the bend, so you see where it is going.
  var a = Math.atan(lerp(pathSlope(me.z - 9, 10), pathSlope(me.z + 30, 16), 0.45)) + V.orb + V.turn;
  var half = 0.5 * V.both;
  var ex = me.x + (them.x - me.x) * half;
  var ey = me.y + (them.y - me.y) * half;
  var ez = me.z + (them.z - me.z) * half;
  cam.x = ex - Math.sin(a) * V.dist;
  cam.z = ez - Math.cos(a) * V.dist;
  var lo = -1e9;
  var hi = 1e9;
  for (var i = 0; i < 4; i++) {
    gapAt(cam.z + (me.z + 14 - cam.z) * i / 3, me.y);
    lo = Math.max(lo, gapLo);
    hi = Math.min(hi, gapHi);
  }
  var free = V.y + ey - me.y + V.up;
  var y = clamp(free, lo + 2.4, Math.max(lo + 2.4, hi - 2.6));
  // Pressed down by a roof it looks along it, not into it: the plane goes up the picture a little and the way ahead with it.
  V.low = toward(V.low, done || V.fresh ? 0 : clamp((free - y) / 7, 0, 1), dt, 0.45);
  var near2 = V.fresh ? y : toward(cam.y, y, dt, 0.10);
  cam.y = clamp(near2, y - 6, y + 6);
  var sh = (V.shake + (game.scrape ? 0.35 : 0)) * 0.30 + me.boost * 0.035;
  cam.x += sh * Math.sin(now * 37);
  cam.y += sh * Math.sin(now * 43 + 2);

  // Turned so that the plane stands at (px, py) of the picture.
  var dx = ex - cam.x;
  var dy = ey - cam.y;
  var dz = ez - cam.z;
  var flat = Math.sqrt(dx * dx + dz * dz);
  var t = Math.tan(V.fov / 2);
  var pitch = Math.atan2(dy, flat) + Math.atan((2 * (V.py - 0.12 * V.low) - 1) * t);
  // px < 0.5 puts it left of the middle: look further to the right of it. Right of the way we look is -x.
  var yaw = Math.atan2(dx, dz) + Math.atan((2 * V.px - 1) * t * asp);
  cam.fwd[0] = Math.sin(yaw) * Math.cos(pitch);
  cam.fwd[1] = Math.sin(pitch);
  cam.fwd[2] = Math.cos(yaw) * Math.cos(pitch);
  V.fresh = false;
}

/*
 * What is in the air: leaves off the cottonwoods and grains of dust, hung in the canyon in a box that goes along with
 * the camera, each wrapping to the front as it is passed. Drawn as long as they move in a thirtieth of a second.
 */
var AIR = 46;
var airP = new Float32Array(AIR * 4);
(function () { for (var i = 0; i < AIR; i++) { airP[i * 4] = hash2(i, 501) * 44; airP[i * 4 + 1] = hash2(i, 502) * 26; airP[i * 4 + 2] = hash2(i, 503) * 78; airP[i * 4 + 3] = hash2(i, 504); } })();
function wrap(a, n) { return a - Math.floor(a / n) * n; }
function airCards() {
  var fwd = Math.max(fv.v, 0) * STRETCH;
  var L = light;
  var tone = 0.30 + 0.70 * (L.sunCol[0] * 0.5 + L.sky[0]) * (1 - 0.55 * L.night);
  for (var i = 0; i < AIR; i++) {
    var h = airP[i * 4 + 3];
    var leaf = i % 3 === 0;
    var z = wrap(airP[i * 4 + 2] - cam.z, 78) + 3;
    var x = wrap(airP[i * 4] + 1.6 * Math.sin(now * (0.7 + h) + i) - cam.x, 44) - 22;
    var y = wrap(airP[i * 4 + 1] - now * (leaf ? 1.1 : 0.2) + 0.7 * Math.sin(now * (1.1 + h) + i * 2) - cam.y, 26) - 13;
    // Off to the sides and overhead: never across the plane or the way to the next ring.
    var r = Math.sqrt(x * x + y * y);
    if (r < 3.4 + z * 0.05 || y + cam.y < gapLo + 1) { continue; }
    var al = (leaf ? 235 : 120) * smoothstep(80, 56, z) * smoothstep(3, 9, z) * smoothstep(3.4 + z * 0.05, 5 + z * 0.08, r);
    var len = fwd * (leaf ? 0.018 : 0.034) + 0.12;
    if (leaf) { streak(x, y, z, x + 0.10 * Math.sin(now * 7 + i), y + 0.12, z + len, 0.22 + 0.16 * Math.abs(Math.sin(now * (5 + 4 * h) + i)), GLOW, 0, 236 * tone, (120 + 70 * h) * tone, 46 * tone, al); }
    else { streak(x, y, z, x, y, z + len, 0.085, GLOW, 120, 255 * tone, 214 * tone, 170 * tone, al); }
  }
}

/** A point of a plane's own (right, up, forward) in the world. */
var spot = [0, 0, 0];
function at(P, x, y, z) {
  for (var c = 0; c < 3; c++) { spot[c] = P.at[c] + P.R[c] * x + P.U[c] * y + P.F[c] * z; }
  return spot;
}

function leaveTraces(dt, going) {
  var fwd = fv.v * STRETCH;
  var lit = 0.45 + 0.55 * me.sun;
  if (game.scrape && going > 0.1) {
    owed.dust += dt * 34;
    owed.spark += dt * 60;
  }
  var top = game.scrape > 0;
  while (owed.spark >= 1) {
    owed.spark--;
    var p = at(hero, top ? rnd(-4.2, 4.2) : rnd(-1.2, 1.2), top ? 1.6 : -1.85, top ? rnd(0, 1.4) : 1.6);
    emit(SPARK, p[0], p[1], p[2], rnd(-6, 6), top ? rnd(-9, 0) : rnd(0, 9), fwd * rnd(0.35, 0.9), rnd(0.25, 0.7), 0.20, 0, 255, 200, 96, 255);
  }
  while (owed.dust >= 1) {
    owed.dust--;
    p = at(hero, rnd(-3, 3), top ? 2.0 : -2.0, rnd(-2, 1.5));
    emit(DUST, p[0], p[1], p[2], rnd(-4, 4), top ? rnd(-3, 0) : rnd(0, 4), fwd * rnd(0.45, 0.85), rnd(0.7, 1.3), rnd(1.0, 2.0), rnd(4, 7), 235 - 165 * light.night, 160 - 95 * light.night, 118 - 30 * light.night, 150 - 90 * light.night);
  }
  // Each catch: a cough of blue smoke from the pipes.
  if (game.pull && !lastPull && game.s === 1) {
    for (var s = -1; s <= 1; s += 2) {
      for (var i = 0; i < 2; i++) { p = at(hero, s * 0.72, -0.4, 0.2); emit(DUST, p[0], p[1], p[2], s * rnd(0.5, 1.8), rnd(-0.5, 1), fwd * rnd(0.55, 0.8), rnd(0.35, 0.6), 0.35, 2.6, 190, 196, 212, 110); }
    }
  }
  lastPull = game.pull;
  // Vapour off the tips when it pulls hard round a bend, or burns: wisps, gone in a moment.
  if (going > 0.6 && (Math.abs(me.roll) > 0.34 || me.boost > 0.4)) {
    owed.vapour += dt * 26 * Math.max(me.boost, smoothstep(0.30, 0.6, Math.abs(me.roll)));
    while (owed.vapour >= 1) {
      owed.vapour--;
      s = Math.random() < 0.5 ? -1 : 1;
      p = at(hero, s * 4.55, 1.45, 0.1);
      emit(DUST, p[0], p[1], p[2], rnd(-0.4, 0.4), rnd(-0.4, 0.4), fwd * 0.55, rnd(0.25, 0.45), 0.22, 1.5, 250, 246, 240, 70);
    }
  }
  if (game.s === 2 && me.sink < 9) {
    owed.smoke += dt * 14;
    while (owed.smoke >= 1) { owed.smoke--; p = at(hero, 0, 0.3, 2.6); emit(DUST, p[0], p[1], p[2], rnd(-1, 1), rnd(1, 3), -4, rnd(1.4, 2.4), 0.8, 2.4, 92, 84, 84, 170); }
  }
  if (me.boost > 0.3) {
    owed.smoke += dt * 40 * me.boost;
    while (owed.smoke >= 1) {
      owed.smoke--;
      s = Math.random() < 0.5 ? -1 : 1;
      p = at(hero, s * 0.7, -0.4, -1.5);
      emit(SPARK, p[0], p[1], p[2], rnd(-2.5, 2.5), rnd(-2.5, 2.5), fwd * rnd(0.3, 0.7), rnd(0.2, 0.5), 0.2, 0, 255, 170, 80, 255);
    }
  }
}

/* ---------------- the picture ---------------- */

/** Its shadow, where the sun throws it: two soft bars, wings and body, lying on whatever they meet. */
function shadowCards(P, lit) {
  var d = light.key;
  if (d[1] < 0.07 || lit < 0.15) { return; }
  var t = 3;
  var a = 0;
  for (var i = 0; i < 30 && t < 420; i++) {
    a = airAt(P.at[0] - d[0] * t, P.at[1] - d[1] * t, P.at[2] - d[2] * t);
    if (P.at[1] - d[1] * t < 0.4) { a = 0; }
    if (a < 0.4) { break; }
    t += Math.max(1.2, a * 0.75);
  }
  if (a >= 0.4) { return; }
  var x = P.at[0] - d[0] * t, y = P.at[1] - d[1] * t, z = P.at[2] - d[2] * t;
  // Which way the rock faces there.
  var e = 2.5;
  var nx = airAt(x + e, y + 1, z) - airAt(x - e, y + 1, z);
  var ny = airAt(x, y + 1 + e, z) - airAt(x, y + 1 - e, z);
  var nz = airAt(x, y + 1, z + e) - airAt(x, y + 1, z - e);
  var l = Math.sqrt(nx * nx + ny * ny + nz * nz);
  if (l < 0.5 || y < 9) { nx = nz = 0; ny = l = 1; if (y < 9) { y = groundAt(pathX(z) - x, z); } }
  nx /= l; ny /= l; nz /= l;
  var dn = d[0] * nx + d[1] * ny + d[2] * nz;
  if (dn < 0.08) { return; }
  var ink = 185 * lit * smoothstep(420, 40, t) * smoothstep(0.08, 0.2, dn);
  var R = P.R, F = P.F;
  shBar.x = x - cam.x; shBar.y = y - cam.y; shBar.z = z - cam.z; shBar.dn = dn; shBar.ink = ink; shBar.n[0] = nx; shBar.n[1] = ny; shBar.n[2] = nz;
  bar(R, F, 5.6, 0, -5.6, 0, 1.9);
  bar(R, F, 0, 4.2, 0, -6, 1.35);
  bar(R, F, 2.2, -4.4, -2.2, -4.4, 1.0);
}

/** One bar of a shadow, from (r1, f1) to (r2, f2) in the plane's own metres right and forward, slid along the light onto the face. */
var shBar = { x: 0, y: 0, z: 0, dn: 1, ink: 0, n: [0, 1, 0] };
function bar(R, F, r1, f1, r2, f2, w) {
  var S = shBar;
  var d = light.key;
  var n = S.n;
  var px = R[0] * r1 + F[0] * f1, py = R[1] * r1 + F[1] * f1, pz = R[2] * r1 + F[2] * f1;
  var qx = R[0] * r2 + F[0] * f2, qy = R[1] * r2 + F[1] * f2, qz = R[2] * r2 + F[2] * f2;
  var k = (px * n[0] + py * n[1] + pz * n[2]) / S.dn;
  var j = (qx * n[0] + qy * n[1] + qz * n[2]) / S.dn;
  patch3(S.x + px - d[0] * k + n[0] * 0.4, S.y + py - d[1] * k + n[1] * 0.4, S.z + pz - d[2] * k + n[2] * 0.4,
    S.x + qx - d[0] * j + n[0] * 0.4, S.y + qy - d[1] * j + n[1] * 0.4, S.z + qz - d[2] * j + n[2] * 0.4, n[0], n[1], n[2], w, S.ink);
}

/** A soft dark card from a to b lying on a face with normal n. */
function patch3(ax, ay, az, bx, by, bz, nx, ny, nz, w, al) {
  var mb = cards.mb;
  var i = mb.nv;
  if (i + 6 > mb.maxVerts || al < 2) { return; }
  mb.nv = i + 6;
  var dx = bx - ax, dy = by - ay, dz = bz - az;
  var cx = dy * nz - dz * ny, cy = dz * nx - dx * nz, cz = dx * ny - dy * nx;
  var l = Math.sqrt(cx * cx + cy * cy + cz * cz) || 1;
  cx *= w / l; cy *= w / l; cz *= w / l;
  var C = CELL[GLOW];
  var ink = ((Math.round(al) << 24) | (22 << 16) | (12 << 8) | 14) >>> 0;
  var f = mb.f;
  var o = i * 5;
  for (var k = 0; k < 6; k++, o += 5) {
    var e = k === 0 || k === 3 || k === 5 ? 0 : 1;
    var s = k === 0 || k === 1 || k === 3 ? -1 : 1;
    f[o] = (e ? bx : ax) + cx * s; f[o + 1] = (e ? by : ay) + cy * s; f[o + 2] = (e ? bz : az) + cz * s;
    ink32[o + 3] = ((1 << 24) | ((s < 0 ? C[3] : C[1]) << 8) | (e ? C[2] : C[0])) >>> 0;
    ink32[o + 4] = ink;
  }
}

/** Flame, and lamps at dusk: drawn over the plane, in its own sharp patch. */
function planeGlows(P, boost, lamp) {
  var ex = -cam.x, ey = -cam.y, ez = -cam.z;
  var p;
  if (boost > 0.05) {
    for (var s = -1; s <= 1; s += 2) {
      var fl = 0.75 + 0.25 * Math.sin(now * 57 + s) + 0.2 * Math.sin(now * 91);
      p = at(P, s * 0.66, -0.36, 0.45);
      var ax = p[0] + ex, ay = p[1] + ey, az = p[2] + ez;
      p = at(P, s * 0.80, -0.42, -2.6 - 2.2 * boost * fl);
      streak(p[0] + ex, p[1] + ey, p[2] + ez, ax, ay, az, 0.62 * boost, GLOW, 255, 255, 120, 34, 235);
      streak(p[0] + ex, p[1] + ey, p[2] + ez, ax, ay, az, 0.30 * boost, GLOW, 255, 255, 220, 150, 255);
      face(ax, ay, az, 1.0 * boost, 1.0 * boost, GLOW, 255, 255, 150, 60, 200 * fl, 0);
    }
  }
  if (lamp > 0.05) {
    p = at(P, 4.6, 1.49, 0.78);
    face(p[0] + ex, p[1] + ey, p[2] + ez, 0.75, 0.75, GLOW, 255, 60, 255, 120, 210 * lamp, 0);
    p = at(P, -4.6, 1.49, 0.78);
    face(p[0] + ex, p[1] + ey, p[2] + ez, 0.75, 0.75, GLOW, 255, 255, 70, 60, 210 * lamp, 0);
    p = at(P, 0, 1.62, -4.7);
    face(p[0] + ex, p[1] + ey, p[2] + ez, 0.55, 0.55, GLOW, 255, 255, 240, 210, 200 * lamp * (0.6 + 0.4 * Math.sin(now * 5)), 0);
  }
}

var held = [0, 0, 0];
function drawPlane(vp, P, boost, near) {
  // The mesh draws from the camera; the pose is kept in the world.
  held[0] = P.at[0]; held[1] = P.at[1]; held[2] = P.at[2];
  P.at[0] -= cam.x; P.at[1] -= cam.y; P.at[2] -= cam.z;
  Plane.draw(vp, P, near);
  P.at[0] = held[0]; P.at[1] = held[1]; P.at[2] = held[2];
  planeGlows(P, boost, P.lamp);
  cardsFlush(vp);
}
function drawHero(vp) { drawPlane(vp, hero, me.boost, true); }
function drawRival(vp) { drawPlane(vp, rival, 0, true); }

function closeUp(P, fn, tail) {
  held[0] = P.at[0]; held[1] = P.at[1]; held[2] = P.at[2];
  P.at[0] -= cam.x; P.at[1] -= cam.y; P.at[2] -= cam.z;
  var n = Plane.bounds(heroPts, P);
  if (tail > 0.05) {
    for (var c = 0; c < 3; c++) { heroPts[n * 3 + c] = P.at[c] - P.F[c] * 5.5 * tail - P.U[c] * 1.2; }
    n++;
  }
  P.at[0] = held[0]; P.at[1] = held[1]; P.at[2] = held[2];
  return Picture.closeUp(cam.vp, heroPts, n, fn);
}

/* Triangles so far this frame after the land, the plants, the living things and the checkpoints: for the frame-time report. */
var parts = [0, 0, 0, 0];
var vegAt = 0;
var lastTris = 0;                // the stage sets its own count to nothing before it calls render()
function render() {
  // Where a fork, a grove and a bridge all stand in one picture, detail reaches a little less far until they are past.
  thrift = clamp(thrift + (lastTris > 80000 ? -0.05 : lastTris < 71000 ? 0.004 : 0), 0.36, 1);
  frameStats.draws = frameStats.tris = 0;
  R3.viewProj(cam.vp, view.fov, window.innerWidth / Math.max(1, window.innerHeight), 0.8, 10000, cam.fwd, UP);
  R3.frustum(cam.planes, cam.vp);
  Picture.beginWorld();
  gl.clearColor(light.fogA[0], light.fogA[1], light.fogA[2], 1);
  gl.depthMask(true);
  gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
  gl.enable(gl.DEPTH_TEST);
  gl.disable(gl.BLEND);
  lampsSet(cam, now);
  landDraw(cam);
  parts[0] = frameStats.tris;
  riverDraw(cam, now);
  vegDraw(cam, now);
  parts[1] = frameStats.tris;
  vegAt = frameStats.draws;
  lifeDraw(cam, now);
  parts[2] = frameStats.tris;
  thingsDraw(cam, game.rings, fx.v, now);
  parts[3] = frameStats.tris;
  var there = them.on && game.s !== 0;
  var rz = them.z - me.z;
  var dist = there ? Math.sqrt((them.x - cam.x) * (them.x - cam.x) + (them.y - cam.y) * (them.y - cam.y) + (them.z - cam.z) * (them.z - cam.z)) : 1e9;
  var sharp = dist < 70 && dist > 4;
  if (there && !sharp && dist < 1500 && them.z > cam.z) {
    held[0] = rival.at[0]; held[1] = rival.at[1]; held[2] = rival.at[2];
    rival.at[0] -= cam.x; rival.at[1] -= cam.y; rival.at[2] -= cam.z;
    // Far away it is drawn a little larger than it is, or it is a speck.
    var big = 1 + clamp((dist - 90) / 500, 0, 1) * 1.1;
    for (var c = 0; c < 3; c++) { rival.R[c] *= big; rival.U[c] *= big; rival.F[c] *= big; }
    rival.disc = dist < 160;
    Plane.draw(cam.vp, rival, false);
    for (c = 0; c < 3; c++) { rival.R[c] /= big; rival.U[c] /= big; rival.F[c] /= big; }
    rival.at[0] = held[0]; rival.at[1] = held[1]; rival.at[2] = held[2];
  }
  farDraw(cam);
  skyDraw(cam, now);
  fallsDraw(cam, now);
  sunCards(cam);
  cloudCards(cam, now);
  shadowCards(hero, me.sun);
  if (there) { shadowCards(rival, them.sun); }
  lifeCards(cam, now);
  if (there && dist > 60 && dist < 1500) { face(them.x - cam.x, them.y - cam.y, them.z - cam.z, 2 + dist * 0.012, 2 + dist * 0.012, GLOW, 255, 255, 80, 120, 130 + 60 * Math.sin(now * 6), 0); }
  ringDraw(cam, game.rings, fx.v, now);
  partDraw(cam);
  if (game.s !== 3) { airCards(); }
  cardsFlush(cam.vp);
  Picture.endWorld();
  if (sharp && rz >= 0) { closeUp(rival, drawRival, 0); }
  closeUp(hero, drawHero, me.boost);
  if (sharp && rz < 0) { closeUp(rival, drawRival, 0); }
  lastTris = frameStats.tris;
}

/** Where the next ring is in the picture: across, the upper edge down (hundredths), and how far ahead (m). For the bench. */
function ringOnScreen() {
  var q = game.rings, best = -1;
  for (var i = 0; i < q.length; i += 5) { if (q[i + 4] === 0 && q[i] > fx.v - 0.2 && (best < 0 || q[i] < q[best])) { best = i; } }
  if (best < 0) { return '-'; }
  var m = cam.vp, z = q[best] * STRETCH - cam.z, x = pathX(q[best] * STRETCH) - cam.x;
  var y = heightOf(q[best + 1]) + Math.max(RING_R, z * 0.044) - cam.y;
  var w = m[3] * x + m[7] * y + m[11] * z + m[15];
  return (50 + 50 * (m[0] * x + m[4] * y + m[8] * z + m[12]) / w).toFixed(1) + ',' + (50 - 50 * (m[1] * x + m[5] * y + m[9] * z + m[13]) / w).toFixed(1) + ',' + (q[best] * STRETCH - me.z).toFixed(0);
}

/** Where the plane stands in the picture: across, down (hundredths), wing tip to wing tip, and nose up (degrees). For the bench. */
function onScreen() {
  var m = cam.vp;
  function put(x, y, z) { var w = m[3] * x + m[7] * y + m[11] * z + m[15]; return [50 + 50 * (m[0] * x + m[4] * y + m[8] * z + m[12]) / w, 50 - 50 * (m[1] * x + m[5] * y + m[9] * z + m[13]) / w]; }
  var x = hero.at[0] - cam.x, y = hero.at[1] - cam.y, z = hero.at[2] - cam.z;
  var a = put(x, y, z), b = put(x - hero.R[0] * 4.6, y - hero.R[1] * 4.6, z - hero.R[2] * 4.6), c = put(x + hero.R[0] * 4.6, y + hero.R[1] * 4.6, z + hero.R[2] * 4.6);
  return a[0].toFixed(1) + ',' + a[1].toFixed(1) + ',' + Math.abs(c[0] - b[0]).toFixed(1) + ',' + (Math.asin(hero.F[1]) * 57.3).toFixed(0) + ',' + me.drive.toFixed(2);
}

Stage.run({
  level: 'canyon.level',
  init: function () {
    landInit2();
    lookInit();
    Plane.init();
    thingsInit();
    lifeInit();
    if (!hero) {
      hero = Plane.pose();
      hero.paint = [0.09, 0.60, 0.56];
      rival = Plane.pose();
      rival.paint = [0.90, 0.24, 0.42];
      rival.star = true;
    }
  },
  feed: feed,
  step: step,
  ready: function () { return canyonReady && landLeft === 0; },
  render: render,
  note: function () { return 'z=' + Math.round(me.z) + ' day=' + light.t.toFixed(2) + ' v=' + vegAt + ' k=' + parts.map(function (n) { return Math.round(n / 1000); }).join('/') + ' at=' + onScreen() + ' ring=' + ringOnScreen() + ' up=' + (cam.y - me.y).toFixed(1) + ',' + view.up.toFixed(1) + ',' + view.low.toFixed(2); }
});
