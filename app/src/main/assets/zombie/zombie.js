'use strict';

/**
 * ZOMBIE RUN, the page: takes what ZombieRunGame.java says twenty times a second, moves everybody on
 * smoothly in between, points the lens and draws. No rule lives here: the gap, who is chasing, what is
 * ahead and when anything happens all come from Java. See state() and tellPage() there.
 */

var DISTRICT_M = 2700;
var game = { dc: 0, ds: 0, n: -1, s: 0, nh: -1, hv: -1, ev: -1, sf: 0, pl: 0, bw: -1, hp: 0, wh: 0, lm: 0, gb: 0, nt: 0, lb: 0, su: 0, st: 0, p: 0, k: 0, h: 0, t: 40, fl: 0,
  b: [0, 0, 0], r: [0, 0, 0, 0], sv: [-1, 0, 0], gr: [], dr: [0, 0, 0, 0] };

/* As in ZombieRunGame.java: LAT, BACK, GROUP_LAT. */
var carAt = -99;
var PACK_LAT = [-0.5, 1.35, -2.2, 2.9, -3.5, 0.5];
var PACK_BACK = [0, 0.5, 0.7, 1.3, 1.6, 1.9];
var GROUP_LAT = [0.75, 1.65, -0.7, 1.35];
var GROUP_ABREAST = [0.7, -0.5, 0.2, 1.1];
var GROUP_WIDE = [-1.3, 1.5, -2.3, 2.5];
var SHIRTS = [[0x6F, 0x8C, 0xFF], [0xE0, 0xA3, 0x3A], [0xB8, 0x6F, 0xE0], [0x4F, 0xB8, 0x6A], [0xE0, 0x6F, 0x9A], [0x4F, 0xC3, 0xE0]];

var fx = new Follow(0.12, 25);       // metres run
var fg = new Follow(0.22, 80);       // the gap
var fh = new Follow(0.3);            // the horde's speed
var fb = new Follow(0.10, 30);       // the brute's lead
var fr = [new Follow(0.10, 30), new Follow(0.10, 30)];
var fk = new Follow(0.05);           // the drive
var fsw = new Follow(0.06, 0.6);
var fq = [];                         // the lens: D, H, R, A, X, look, up
(function () { for (var i = 0; i < 7; i++) { fq.push(new Follow(0.12, 30)); } })();

var hero = null, pack = [], dash = [], brute = null, waiting = null, group = [], crowd = [];
var soft = { surge: 0, dark: 0, wall: 0, daze: 0, beat: 0, reach: 0, fall: 0, back: 0, hurt: 0, near: 0, planks: 0, spin: 0.2, lift: 0, final: 0 };
var flare = { t: 99, s0: 0, y0: 0, l0: 0, s1: 0, l1: 0 };
var strike = { t: 99, az: 0 };
var shake = { v: 0, t: 0 };
var wrecks = [];                     // where cars with somebody on the roof stand: [metre, shirt]
var chop = { at: -1, t: -1 };        // after a clearing it lifts off with whoever you brought
var crate = { at: -1, loot: 0, since: 0, gone: -1, on: false };
var gone = [];                       // survivors on their way out: { f, kind, t }
var stroke = 0;                      // since the last catch
var FAR = 175;

function setup() {
  Folk.init();
  Lay.init();
  Sky.init();
  Crowd.init();
  streetInit();
  thingsInit();
  cam.planes = new Float32Array(24);
  cam.right = [1, 0, 0];
  cam.upv = [0, 1, 0];
  if (!hero) { cast(); }
}

function cast() {
  hero = new Figure('runner', 'you', 3);
  hero.reach = 0;
  var who = ['clerk', 'gran', 'cook', 'gown', 'clerk', 'cook'];
  var tone = [[1, 1, 1], [1, 1, 1], [1, 1, 1], [1, 1, 1], [0.62, 0.85, 1.25], [1.15, 0.82, 0.62]];
  for (var i = 0; i < 6; i++) {
    var f = new Figure(who[i], 'walker', 21 + i * 7);
    f.scale = [1.0, 0.95, 1.05, 0.98, 1.07, 0.93][i];
    f.tint = [tone[i][0], tone[i][1], tone[i][2], 0];
    f.type = Crowd.TYPES.indexOf(who[i]);
    pack.push(f);
  }
  for (i = 0; i < 2; i++) { f = new Figure('dasher', 'dasher', 61 + i * 5); f.type = 4; f.scale = i ? 0.94 : 1; dash.push(f); }
  brute = new Figure('brute', 'brute', 71);
  brute.scale = 1.75;
  brute.type = 7;
  waiting = new Figure('survivor', 'survivor', 81);
  waiting.type = 5;
  for (i = 0; i < 4; i++) { f = new Figure('survivor', 'survivor', 91 + i * 3); f.scale = [0.97, 0.92, 1.0, 0.95][i]; f.type = 5; f.lat = GROUP_LAT[i]; group.push(f); }
  var r = seeded(5);
  for (i = 0; i < 36; i++) {
    var side = r();
    crowd.push({
      type: [0, 1, 2, 3, 0, 2, 3, 1, 4][Math.floor(r() * 9)], back: 2.6 + i * 0.56 + r() * 1.2, lat: (((i * 0.618 + 0.3) % 1) * 2 - 1 + (side - 0.5) * 0.2) * (3.7 + (i > 12 ? 1.6 : 0)), ph: r(), rate: 0.9 + r() * 0.25,
      size: 0.93 + r() * 0.14, flip: r() < 0.5, lean: (r() - 0.5) * 0.10, wob: r() * 6.28, r: 0.86 + r() * 0.3, g: 0.86 + r() * 0.3, b: 0.86 + r() * 0.3
    });
  }
}

/* ---------------- what Java says ---------------- */

function feed(s, events) {
  if (s.n !== game.n) { afresh(s); }
  var keep = game;
  Object.keys(s).forEach(function (k) { keep[k] = s[k]; });
  fx.set(s.x, s.s === 1 ? s.v : 0);
  fg.set(s.g, s.gv);
  fh.set(s.h, 0);
  fk.set(s.k, 0);
  fb.set(s.b[1], 0);
  fr[0].set(s.r[1], 0);
  fr[1].set(s.r[3], 0);
  fsw.set(s.q[0], s.q[1]);
  for (var i = 0; i < 7; i++) { fq[i].set(s.q[i + 2] || 0, 0); }
  hero.v = s.s === 1 ? s.v : 0;
  if (s.sv[0] > 0 && (!wrecks.length || Math.abs(wrecks[wrecks.length - 1] - s.sv[0]) > 1)) {
    wrecks.push(s.sv[0]);
    if (wrecks.length > 3) { wrecks.shift(); }
  }
  if (s.dr[0]) {
    if (!crate.on || Math.abs(crate.at - s.dr[1]) > 1) { crate.since = Math.max(0, 14 - s.dr[2]); crate.gone = -1; }
    crate.on = true; crate.at = s.dr[1]; crate.loot = s.dr[3];
  }
  if (s.ev > 0) { chop.at = s.ev; if (chop.t < 0) { chop.t = -1; } }
  for (i = 0; i < events.length; i++) { happen(events[i]); }
  if (!s.dr[0] && crate.on) { crate.on = false; if (crate.gone < 0) { crate.gone = 0; } }
}

function afresh(s) {
  if (street.pieces) { streetClear(); }
  wrecks.length = 0;
  gone.length = 0;
  chop.at = -1; chop.t = -1;
  crate.at = -1; crate.on = false; crate.gone = -1;
  flare.t = 99;
  soft.fall = 0; soft.planks = 0; soft.beat = 0; soft.wall = 0; soft.daze = 0; soft.hurt = 0;
  fx.fresh = fg.fresh = fsw.fresh = false;
  for (var i = 0; i < 7; i++) { fq[i].fresh = false; }
}

function happen(e) {
  var s = fx.v;
  switch (e[0]) {
    case 'push': stroke = 0; break;
    case 'flare':
      flare.t = 0; flare.s0 = s; flare.l0 = yourLat(s); flare.s1 = s - Math.max(2.5, fg.v - 1.6); flare.l1 = 0.4;
      break;
    case 'strike': strike.t = 0; strike.az = (e[1] - 0.5) * 2.2; break;
    case 'thump': shake.v = Math.max(shake.v, 0.6); splinters(game.bw > 0 ? game.bw : game.hv, 5); break;
    case 'plank': if (game.hv > 0) { dustAt(game.hv, 0, 1.6, 2); } shake.v = Math.max(shake.v, 0.25); break;
    case 'bite': shake.v = Math.max(shake.v, 1); break;
    case 'caught': shake.v = 1; break;
    case 'down': splinters(e[1], 34); shake.v = 1; break;
    case 'got': crate.gone = 0; crate.on = false; sparkle(e[1]); crate.at = -1; break;
    case 'miss': crate.on = false; crate.gone = 0; break;
    case 'join': if (group[e[1]]) { var g = group[e[1]]; g.lat = 3.5; g.fromS = Math.abs(carAt - s) < 40 ? carAt : s; g.joinT = 0; g.up = 1.3; } break;
    case 'home': case 'lost': leave(e[1], e[0]); break;
    case 'clear': chop.t = 0; break;
    default: break;
  }
}

function leave(i, kind) {
  var g = group[i];
  if (!g) { return; }
  var f = new Figure('survivor', 'survivor', 191 + i * 3 + gone.length);
  f.s = g.s; f.lat = g.lat; f.v = g.v; f.ph = g.ph; f.scale = g.scale; f.type = 5;
  f.tint = g.tint.slice();
  gone.push({ f: f, kind: kind, t: 0, fly: chop.at > 0 && Math.abs(chop.at - g.s) < 12 });
  if (gone.length > 4) { gone.shift(); }
}

/* ---------------- sparks ---------------- */

function splinters(at, n) {
  if (!(at > 0)) { return; }
  for (var i = 0; i < n; i++) {
    var l = (Math.random() - 0.5) * 7;
    emit(K_WOOD, roadX(at) + l, roadY(at) + 0.6 + Math.random() * 2.6, -at, (Math.random() - 0.5) * 3, 1 + Math.random() * 4, -(1 + Math.random() * 5), 1.6, 0.16 + Math.random() * 0.16, 170, 130, 82, 255);
  }
  dustAt(at, 0, 1.2, Math.min(7, 1 + n / 4));
}

function dustAt(at, lat, up, n) {
  for (var i = 0; i < n; i++) { emit(K_SMOKE, roadX(at) + lat + (Math.random() - 0.5) * 5, roadY(at) + up + (Math.random() - 0.5), -at, (Math.random() - 0.5) * 2, 0.5, -Math.random() * 1.5, 1.4, 1.8, 90, 84, 78, 110); }
}

function sparkle(at) {
  for (var i = 0; i < 26; i++) { emit(K_SPARK, roadX(at) + yourLat(at) + (Math.random() - 0.5), roadY(at) + 0.6, -at, (Math.random() - 0.5) * 6, 2 + Math.random() * 5, -fx.rate + (Math.random() - 0.5) * 5, 0.9 + Math.random() * 0.5, 0.34, 255, 190, 80, 0); }
}

/* ---------------- every frame ---------------- */

function step(dt, now) {
  var i, f;
  fx.step(dt); fg.step(dt); fh.step(dt); fk.step(dt); fb.step(dt); fr[0].step(dt); fr[1].step(dt); fsw.step(dt);
  fsw.v = clamp(fsw.v, 0, 1);
  for (i = 0; i < 7; i++) { fq[i].step(dt); }
  stroke += dt;
  var s = fx.v, gap = Math.max(0, fg.v), you = yourLat(s);
  var running = game.s === 1, caught = game.s === 2;
  soft.dark += (game.nt - soft.dark) * ease(dt, 0.5);
  soft.near = smooth01((26 - game.t) / 22);
  soft.wall += (game.wh - soft.wall) * ease(dt, 0.35);
  soft.daze += ((game.st || flare.t > 0.4 && flare.t < 2.6 ? 1 : 0) - soft.daze) * ease(dt, 0.18);
  soft.fall += ((caught ? 1 : 0) - soft.fall) * ease(dt, 0.22);
  soft.back += (game.lb - soft.back) * ease(dt, 0.12);
  soft.hurt += (Math.max(game.lm > 0.02 ? 0.35 + 0.65 * Math.min(1, game.lm / 0.3) : 0, game.gb > 0 ? 1 : 0) - soft.hurt) * ease(dt, 0.4);
  var want = game.pl > 0 ? game.pl : game.hp;
  soft.planks = want > soft.planks ? Math.min(want, soft.planks + dt * 4) : want;
  strike.t += dt;
  flare.t += dt;
  shake.v *= Math.exp(-dt / 0.22);
  shake.t += dt;
  crate.since += dt;
  if (crate.gone >= 0) { crate.gone += dt; }
  var q = strike.t;
  var flash = q < 0.09 ? 1 : q < 0.16 ? 0.25 : q < 0.30 ? 0.85 * (1 - (q - 0.16) / 0.30) : Math.max(0, 0.4 - (q - 0.30) * 0.9);
  setNight(soft.dark, flash, soft.near);

  /* you */
  // the drive throws you at the lens (or away from it, seen from behind); lens() spends this
  soft.surge += ((running ? smooth01(fk.v) : 0) - soft.surge) * ease(dt, fk.v > soft.surge ? 0.12 : 0.42);
  hero.s = s; hero.lat = you; hero.push = clamp(fk.v, 0, 1); hero.back = soft.back * (1 - soft.fall) + (game.gb > 0 ? 0.6 : 0); hero.hurt = soft.hurt; hero.fall = soft.fall;
  hero.walk(dt);

  /* the front of the horde */
  var hs = running ? Math.max(0, fh.v) * (1 - soft.daze) : 0;
  var held = soft.wall;
  for (i = 0; i < 6; i++) {
    f = pack[i];
    var back = PACK_BACK[i];
    var k = smooth01((3.2 - (gap + back)) / 2.6);
    f.s = s - gap - back - held * 0.75;
    f.lat = PACK_LAT[i] + (you + (PACK_LAT[i] < you ? -0.75 : 0.75) - PACK_LAT[i]) * k * 0.6 + 0.12 * Math.sin(Stage.seconds * 0.7 + i * 2) * (1 - k);
    f.yaw = 0;
    f.v = hs * (1 - held);
    f.reach = lerp(0.88 + 0.12 * smooth01((40 - gap) / 30), 1.1, k);
    f.beat = held;
    f.dazed = soft.daze;
    f.fall = i % 3 === 1 ? smooth01((soft.daze - 0.4) * 2) * 0.9 : 0;
    if (caught) {
      // round you, looking down, very pleased; the side towards the lens stays open
      var a = -1.45 + i * 0.58, rr = 1.35 + 0.35 * (i % 2);
      f.s = lerp(f.s, s - Math.cos(a) * rr * 0.9, soft.fall);
      f.lat = lerp(f.lat, you + Math.sin(a) * rr, soft.fall);
      f.yaw = -a * soft.fall;
      f.reach = 0.75;
      f.lookY = 0.35 * soft.fall;
    } else { f.lookY = 0; }
    f.walk(dt);
  }
  for (i = 0; i < 2; i++) {
    f = dash[i];
    f.on = game.r[i * 2] > 0 && !caught;
    if (!f.on) { continue; }
    var bk = Math.max(0, gap - fr[i].v);
    k = smooth01((14 - bk) / 13);
    f.s = s - bk; f.lat = (i === 0 ? -1.5 : 2.3) * (1 - k) + (you + (i === 0 ? -0.8 : 0.8)) * k;
    f.v = Math.max(0, hs + (game.r[i * 2] === 1 ? 1.8 : 0.3));
    f.charge = 1;
    f.dazed = soft.daze;
    f.walk(dt);
  }
  f = brute;
  bk = Math.max(0, gap - fb.v) + 2.4 * (1 - Math.min(1, fb.v / 2.4)) + held * 1.0;
  k = smooth01((14 - bk) / 13);
  f.s = s - bk; f.lat = -1.1 * (1 - k) + (you - 1.6) * k;
  f.loom = k * (1 - game.b[2]);                                 // bent over you, so his face is in the picture and not above it
  f.wind = game.b[2]; f.charge = game.b[0] === 2 ? 1 : 0;
  f.v = (hs + (game.b[0] === 2 ? 1.6 : 0)) * (1 - held) * (1 - f.wind);
  f.beat = held; f.dazed = soft.daze;
  if (caught) { f.s = s - 2.9; f.lat = you - 0.6; }
  f.walk(dt);
  if (f.land < dt * 1.5 && f.v > 0.5) { shake.v = Math.max(shake.v, 0.30 * smooth01((26 - bk) / 24)); }

  /* those who run with you: behind you, or beside you when the lens is behind */
  var ab = smooth01(fsw.v);
  for (i = 0; i < 4; i++) {
    f = group[i];
    f.on = i < game.gr.length;
    if (!f.on) { continue; }
    var c = SHIRTS[Math.floor(game.gr[i] / 10) % 6];
    shirt(f, c);
    var ts = s - (i + 1) * 1.8 * (1 - ab) - GROUP_ABREAST[i] * ab, tl = you + lerp(GROUP_LAT[i], GROUP_WIDE[i], ab);
    if (f.joinT === undefined) { f.joinT = 9; f.fromS = ts; }
    f.joinT += dt;
    var jk = smooth01(f.joinT / 1.1);
    f.s = lerp(f.fromS, ts, jk); f.lat = f.joinT < 1.2 ? lerp(3.5, tl, jk) : tl;
    f.up = f.joinT < 0.5 ? 1.45 * (1 - (f.joinT / 0.5) * (f.joinT / 0.5)) : 0;
    f.v = Math.max(1.5, hero.v); f.lookX = 0.35 * Math.sin(Stage.seconds * 0.9 + i * 2) * soft.near;
    if (caught) { f.on = false; }
    f.walk(dt);
  }
  f = waiting;
  f.on = game.sv[0] > 0;
  if (f.on && Math.abs(game.sv[0] - s) < 40) { carAt = game.sv[0]; }     // by the time they join you, sv is the next one's
  if (f.on) { shirt(f, SHIRTS[game.sv[1] % 6]); f.s = game.sv[0]; f.lat = 3.5; f.up = 1.42; f.v = 0; f.wave = 1; f.yaw = Math.PI * 0.92; f.walk(dt); }
  for (i = gone.length - 1; i >= 0; i--) {
    var g = gone[i];
    g.t += dt;
    if (g.t > 3.2) { gone.splice(i, 1); continue; }
    f = g.f;
    if (g.kind === 'lost') { f.s = lerp(f.s, s - gap - 1.5, ease(dt, 0.5)); f.v = 0.4; f.fall = smooth01(g.t / 0.4) * (1 - smooth01((g.t - 1.8) / 1)); } else { f.v = 3.4; f.yaw = 1.2; f.s += 1.2 * dt; f.lat += 3.1 * dt; }
    f.walk(dt);
  }

  /* the many behind: only their stride and their place */
  for (i = 0; i < crowd.length; i++) {
    var z = crowd[i];
    z.ph += dt * (0.32 + hs * 0.44) * z.rate;
  }
  if (chop.t >= 0) { chop.t += dt; if (chop.t > 16) { chop.t = -1; chop.at = -1; } }
  soft.spin = game.ev > 0 || chop.t >= 0 ? 1 : 0.3;
  fireworks(dt, s, gap);
  partsStep(dt);
  if (picsLeft === 0 && !Crowd.taken()) { Crowd.take(); }
  streetStep(s, 175, 130, splashShown ? 14 : 3.2);
}

function shirt(f, c) {
  f.tint[0] = Math.pow(c[0] / 255, 2.2) * 2.6 + 0.05; f.tint[1] = Math.pow(c[1] / 255, 2.2) * 2.6 + 0.05; f.tint[2] = Math.pow(c[2] / 255, 2.2) * 2.6 + 0.05;
}

/** Where the flare is, and what it throws off. */
function fireworks(dt, s, gap) {
  var t = flare.t;
  if (t < 3.6) {
    var k = clamp(t / 0.45, 0, 1);
    var fs = lerp(flare.s0, flare.s1, k);
    var fl = lerp(flare.l0, flare.l1, k);
    flare.x = roadX(fs) + fl; flare.z = -fs; flare.y = roadY(fs) + (1 - k) * 1.7 + 0.12 + Math.sin(k * Math.PI) * 2.2;
    flare.on = t < 0.45 ? 0.5 : (1 - smooth01((t - 2.4) / 1.2)) * (0.86 + 0.14 * Math.sin(t * 47) * Math.sin(t * 31));
    flare.hot = t < 0.45 ? 0.4 : flare.on * (1 + 1.6 * Math.exp(-(t - 0.45) * 7));
    flare.drip = (flare.drip || 0) + dt * (t < 0.45 ? 40 : 26 * flare.on);
    while (flare.drip > 1) {
      flare.drip--;
      emit(K_SPARK, flare.x, flare.y, flare.z, (Math.random() - 0.5) * 4, 1 + Math.random() * 4, (Math.random() - 0.5) * 4, 0.5 + Math.random() * 0.4, 0.22, 255, 120, 50, 0);
      if (Math.random() < 0.32) { emit(K_SMOKE, flare.x, flare.y + 0.3, flare.z, (Math.random() - 0.5) * 0.8, 1.2, (Math.random() - 0.5) * 0.8, 1.8, 1.5, 200, 70, 44, 90); }
    }
  } else { flare.on = 0; flare.hot = 0; }
  if (crate.at > 0 && crate.since > 2.5 && Math.abs(crate.at - s) < 90) {
    crate.puff = (crate.puff || 0) + dt * 5;
    if (crate.puff > 1) { crate.puff = 0; emit(K_SMOKE, roadX(crate.at) + yourLat(crate.at) + 0.7, roadY(crate.at) + 1, -crate.at, 0.3, 1.5, 0.2, 2.4, 1.0, 235, 90, 40, 80); }
  }
}

/** The eye. The same lines, in the same order, as lens() in ZombieRunGame.java. */
function lens() {
  var D = fq[0].v, H = fq[1].v, R = fq[2].v, A = fq[3].v, X = fq[4].v, L = Math.max(3, fq[5].v);
  var s = fx.v, lat = yourLat(s), rx = roadX(s) + lat, ry = roadY(s);
  var gb = clamp(fg.v, 4, 60);
  var hf = Math.atan2(rx - roadX(s - gb), gb), ht = Math.atan2(roadX(s + L) - rx, L);
  var e = smooth01(fsw.v), bump = Math.sin(Math.PI * e);
  A *= Math.min(1, 9.6 / D);
  var th = hf + A + (ht - Math.PI - 0.17 - hf - A) * e;
  var lift = e * fq[6].v;
  var d = (D + (6.0 + 1.5 * lift - D) * e) * (1 - 0.34 * bump), nudge = (0.10 + 0.07 * smooth01((D - 9) / 7)) * d * soft.surge * (1.7 * e - 1);
  d += nudge;
  var hi = H + (2.2 - H) * e + 0.7 * bump;
  var rs = (R + (0.50 - 0.12 * lift - R) * e) * (1 - 0.24 * bump);
  var xr = X + (-0.40 - X) * e;
  var w = window.innerWidth, h = Math.max(1, window.innerHeight);
  cam.x = rx + d * Math.sin(th); cam.y = ry + hi; cam.z = -s - d * Math.cos(th);
  var off = cam.x - roadX(-cam.z);
  cam.x += past(-3.0 - off) - past(off - 1.9);
  d = Math.hypot(cam.x - rx, cam.z + s);
  th = Math.atan2(cam.x - rx, -cam.z - s);
  cam.tanV = 0.9 / (rs * (d - nudge));     // a push of the lens and not a zoom: you come nearer, they do not
  cam.tanH = cam.tanV * w / h;
  cam.yaw = th + Math.PI - Math.atan(xr * cam.tanH);
  cam.pitch = Math.atan2(0.92 - hi, d) + Math.atan((0.30 + 0.12 * lift) * cam.tanV) + 0.5 * (roadY(s - gb) - ry) / (d + gb) * (1 - e);
  // by hand: never quite still, and jolted when something heavy lands
  var t = Stage.seconds, sh = shake.v;
  cam.yaw += 0.0022 * Math.sin(t * 0.9) + 0.0016 * Math.sin(t * 2.1 + 1) + sh * 0.010 * Math.sin(shake.t * 41);
  cam.pitch += 0.0020 * Math.sin(t * 1.2 + 2) + 0.0012 * Math.sin(t * 2.7) + sh * 0.012 * Math.sin(shake.t * 53 + 1);
  var cp = Math.cos(cam.pitch), sp = Math.sin(cam.pitch), cy = Math.cos(cam.yaw), sy = Math.sin(cam.yaw);
  cam.fwd[0] = sy * cp; cam.fwd[1] = sp; cam.fwd[2] = -cy * cp;
  cam.right[0] = cy; cam.right[1] = 0; cam.right[2] = sy;
  cam.upv[0] = -sy * sp; cam.upv[1] = cp; cam.upv[2] = cy * sp;
  cam.ground = roadY(-cam.z);
  cam.front = e < 0.5;
  // clean air as far as them, and it thickens at their backs
  night.clear = lerp(D + 0.62 * Math.min(clamp(fg.v, 4, 130), 62), 5, e);
  var thick = 1 + 1.3 * smooth01((gb - 8) / 30) * (1 - e);
  night.air[0] *= thick; night.air[2] *= thick;
  R3.viewProj(cam.vp, 2 * Math.atan(cam.tanV), w / h, 0.35, 420, cam.fwd, UP);
  R3.frustum(cam.planes, cam.vp);
}
var UP = [0, 1, 0];

function past(v) { return v <= -0.5 ? 0 : v >= 0.5 ? v : (v + 0.5) * (v + 0.5) / 2; }

/* ---------------- drawing ---------------- */

var line = [];                       // the figures that are drawn as bodies this frame, nearest first
var HP_PTS = new Float32Array(24);

/** The lamps near somebody, as one warm light from one side; a flare drowns the lot. */
function warmth(f) {
  var x = 0, y = 0, z = 0, r = 0, g = 0, b = 0;
  var px = roadX(f.s) + f.lat, pz = -f.s, py = roadY(f.s) + 1.2;
  var j0 = Math.floor((f.s - 9) / 30);
  for (var j = j0; j <= j0 + 1; j++) {
    var L = lampAt(j);
    if (!L || L.dead) { continue; }
    var hd = L.lat - L.side * 0.4;
    var dx = roadX(L.s) + hd - px, dy = roadY(L.s) + L.h - py, dz = -L.s - pz;
    var d2 = dx * dx + dy * dy + dz * dz, d = Math.sqrt(d2);
    var k = 0.95 / (1 + d2 * 0.022) * (1 - 0.35 * soft.dark);
    var c = LAMP_COLS[L.kind];
    x += dx / d * k; y += dy / d * k; z += dz / d * k; r += c[0] * k; g += c[1] * k; b += c[2] * k;
  }
  var hs = [game.nh, game.hv];
  for (j = 0; j < 2; j++) {
    if (!(hs[j] > 0)) { continue; }
    dx = roadX(hs[j]) - px; dy = 2.8; dz = -hs[j] - pz;
    d2 = dx * dx + dy * dy + dz * dz; d = Math.sqrt(d2);
    k = 1.3 / (1 + d2 * 0.018);
    x += dx / d * k; y += dy / d * k; z += dz / d * k; r += k; g += 0.7 * k; b += 0.36 * k;
  }
  if (flare.hot > 0) {
    dx = flare.x - px; dy = flare.y + 0.6 - py; dz = flare.z - pz;
    d2 = dx * dx + dy * dy + dz * dz; d = Math.sqrt(d2) + 0.1;
    k = 5.5 * flare.hot / (1 + d2 * 0.05);
    x += dx / d * k; y += dy / d * k; z += dz / d * k; r += k; g += 0.27 * k; b += 0.11 * k;
  }
  // your lamp on whoever it falls on: in front of you, or behind when you look round
  if (f === hero) {
    k = 0.30 + 0.16 * soft.dark;
    x += -cam.fwd[0] * k * 0.7 + cam.right[0] * k * 0.6; y += k * 0.5; z += -cam.fwd[2] * k * 0.7 + cam.right[2] * k * 0.6;
    r += 0.78 * k; g += 0.76 * k; b += 0.72 * k;
  } else if (soft.back > 0.05) {
    dx = fx.v - f.s;
    k = soft.back * 1.8 / (1 + dx * dx * 0.012);
    z -= k; y += 0.2 * k; r += k; g += 0.92 * k; b += 0.75 * k;
  }
  var l = Math.sqrt(x * x + y * y + z * z) || 1;
  f.warm[0] = x / l; f.warm[1] = y / l; f.warm[2] = z / l;
  f.warmCol[0] = r; f.warmCol[1] = g; f.warmCol[2] = b;
}

function far2(f) {
  var dx = roadX(f.s) + f.lat - cam.x, dz = -f.s - cam.z;
  return dx * dx + dz * dz;
}

/** In the picture at all? */
function inView(f, r) {
  return R3.sphereVisible(cam.planes, roadX(f.s) + f.lat - cam.x, roadY(f.s) + 1 + f.up - cam.y, -f.s - cam.z, r);
}

function body(f) {
  f.d2 = far2(f);
  if (!inView(f, 1.4 * f.scale)) { return; }
  warmth(f);
  f.pose(cam.x, cam.y, cam.z);
  var i = line.length;
  line.push(f);
  while (i > 0 && line[i - 1].d2 > f.d2) { line[i] = line[i - 1]; i--; }
  line[i] = f;
}

/** The same person as a picture: for those too far off to tell. */
function poster(f, type) {
  if (!inView(f, 1.4 * f.scale)) { return; }
  warmth(f);
  var g = 128;
  Crowd.stand(type, f.ph, roadX(f.s) + f.lat - cam.x, roadY(f.s) + f.up - cam.y, -f.s - cam.z, f.scale, false,
    Math.min(255, g * (0.8 + f.warmCol[0] * 1.2)), Math.min(255, g * (0.8 + f.warmCol[1] * 1.2)), Math.min(255, g * (0.8 + f.warmCol[2] * 1.2)), 0);
}

function shadowOf(f, type) {
  if (f.up > 0.4 || f.fall > 0.6) { return; }
  Crowd.lie(type, f.ph, roadX(f.s) + f.lat - cam.x, roadY(f.s) - cam.y, -f.s - cam.z, f.scale, 3.0, 165 * (1 - 0.55 * soft.dark));
}

var ghost = { s: 0, lat: 0, up: 0, scale: 1, fall: 0, warm: [0, 0, 0], warmCol: [0, 0, 0], ph: 0 };

function gather() {
  var i, f;
  var gap = fg.v, s = fx.v;
  line.length = 0;
  Crowd.start();
  /* shadows first: quads 0..shades are the ones that lie down */
  for (i = 0; i < 6; i++) { shadowOf(pack[i], pack[i].type); }
  shadowOf(brute, 7);
  for (i = 0; i < 2; i++) { if (dash[i].on) { shadowOf(dash[i], 4); } }
  for (i = 0; i < 4; i++) { if (group[i].on) { shadowOf(group[i], 5); } }
  shadowOf(hero, 6);
  var count = Math.round((24 + 3 * Math.min(4, Math.max(0, Math.floor((s - game.ds) / 500)))) * (0.4 + 0.6 * lodBias));
  if (game.ev > 0) { count = Math.round(36 * (0.4 + 0.6 * lodBias)); }
  var held = soft.wall, caught = game.s === 2;
  for (i = 0; i < Math.min(12, count); i++) { place36(crowd[i], s, gap, held, caught); shadowOf(ghost, crowd[i].type); }
  var shades = Crowd.count();
  for (i = 0; i < count; i++) {
    var z = crowd[i];
    place36(z, s, gap, held, caught);
    if (!inView(ghost, 1.4)) { continue; }
    warmth(ghost);
    var wr = ghost.warmCol, k = 112;
    var tilt = z.lean + 0.085 * Math.sin(z.ph * 6.28 + z.wob) + (soft.daze ? 0.12 * soft.daze * Math.sin(z.wob + Stage.seconds * 4) : 0);
    Crowd.stand(z.type, z.ph, roadX(ghost.s) + ghost.lat - cam.x, roadY(ghost.s) + bobOf(z) - cam.y, -ghost.s - cam.z, z.size, z.flip,
      Math.min(255, k * z.r * (0.75 + wr[0] * 1.1)), Math.min(255, k * z.g * (0.75 + wr[1] * 1.1)), Math.min(255, k * z.b * (0.75 + wr[2] * 1.1)), tilt);
    if (i < 26) {
      var tip = tilt * 1.62 * z.size * (z.flip ? -1 : 1);
      eyes(roadX(ghost.s) + ghost.lat + cam.right[0] * tip, roadY(ghost.s) + 1.62 * z.size + bobOf(z), -ghost.s + cam.right[2] * tip, z.size, 0.85);
    }
  }
  /* bodies: all the front while they are close, fewer as they shrink */
  var tallPx = 1.8 * 405 / (cam.tanV * Math.sqrt(far2(pack[0])));
  var most = tallPx > 140 ? 6 : tallPx > 90 ? 5 : 3;
  most = Math.max(1, Math.round(most * (0.4 + 0.6 * lodBias)));
  if (caught) { most = 6; }
  for (i = 0; i < 6; i++) { if (i < most) { body(pack[i]); } else { poster(pack[i], pack[i].type); } }
  body(brute);
  for (i = 0; i < 2; i++) { if (dash[i].on) { body(dash[i]); } }
  for (i = 0; i < 4; i++) { if (group[i].on) { body(group[i]); } }
  for (i = 0; i < gone.length; i++) { body(gone[i].f); }
  if (waiting.on && Math.abs(waiting.s - s) < 90) { body(waiting); }
  Crowd.upload();
  return shades;
}

/** Up and down with their own steps, no two together. */
function bobOf(z) { return 0.07 * Math.abs(Math.sin(z.ph * 6.28 + z.wob)) * (1 - soft.wall); }

/** Light lying on the wet road round metre m, as steep as the road is there. */
function sheen(m, half, wide, k) {
  var a = m - half, b = m + half, ax = roadX(a) - cam.x, bx = roadX(b) - cam.x, ay = roadY(a) - cam.y + 0.09, by = roadY(b) - cam.y + 0.09;
  Sky.piece('soft', ax - wide, ay, -a - cam.z, ax + wide, ay, -a - cam.z, bx + wide, by, -b - cam.z, bx - wide, by, -b - cam.z, 60 * k, 77 * k, 96 * k, 0);
}

/** What you see of them last and first: two pale sparks run into one, and a breath of glow. */
function eyes(x, y, z, size, k) {
  var dx = x - cam.x, dz = z - cam.z, px = cam.tanV * Math.sqrt(dx * dx + dz * dz) / 405;     // metres to one of the panel's pixels
  k *= 1 - 0.7 * soft.daze;
  // out of the skull and into the air before it, or the head hides its own eyes
  var d = Math.sqrt(dx * dx + dz * dz) || 1, o = 0.24 * size / d;
  x -= dx * o; z -= dz * o;
  var near = smooth01((24 - d) / 12), a = 0.036 * size + 1.2 * px, w = 0.055 * size + (3.4 - 2 * near) * px;
  Sky.face('soft', x, y, z, 0.40 * size + 6 * px, 0.22 * size + 4 * px, 46 * k, 62 * k, 16 * k, 0);
  k *= 1 - 0.55 * near;                                         // close to, the painted ones take over
  for (var e = -1; e < 2; e += 2) { Sky.face('soft', x + cam.right[0] * a * e, y, z + cam.right[2] * a * e, w, w * 0.9, 235 * k, 250 * k, 120 * k, 0); }
}

function place36(z, s, gap, held, caught) {
  var t = Stage.seconds;
  ghost.s = s - gap - z.back * (1 - 0.25 * held) - held * 0.9;
  ghost.lat = z.lat + 0.25 * Math.sin(t * 0.5 + z.wob);
  if (held > 0) { ghost.lat *= 1 - 0.2 * held; }
  if (caught) {
    var a = (z.wob - 3.14) * 0.62, rr = 2.6 + z.back * 0.33;
    ghost.s = lerp(ghost.s, s - Math.cos(a) * rr, soft.fall); ghost.lat = lerp(ghost.lat, yourLat(s) + Math.sin(a) * rr, soft.fall);
  }
  ghost.ph = z.ph;
  ghost.scale = z.size;
}

/** Puts something built across the road at metre s: false if it is out of sight. */
var at = { x: 0, y: 0, z: 0, yaw: 0 };
function stands(s, r, far) {
  at.x = roadX(s) - cam.x; at.y = roadY(s) - cam.y; at.z = -s - cam.z; at.yaw = -roadTurn(s);
  return at.x * at.x + at.z * at.z < far * far && R3.sphereVisible(cam.planes, at.x, at.y + 3, at.z, r);
}

function lampsOf(list) {
  var c = Math.cos(at.yaw), s = Math.sin(at.yaw);
  for (var i = 0; i < list.length; i++) {
    var L = list[i];
    shine(at.x + cam.x + L.x * c + L.z * s, at.y + cam.y + L.y, at.z + cam.z + L.z * c - L.x * s, L.r, L.g, L.b, L.size, L.road);
  }
}

/** A lamp's halo, and its streak on the wet road. */
function shine(x, y, z, r, g, b, size, road) {
  var dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
  if (dx * cam.fwd[0] + dy * cam.fwd[1] + dz * cam.fwd[2] < 0.6) { return; }
  var d = Math.sqrt(dx * dx + dy * dy + dz * dz);
  var k = Math.exp(-d * 0.009);
  var w = size * (1 + d * 0.012) * 1.5;
  Sky.face('soft', x, y, z, w, w, 150 * r * k, 150 * g * k, 150 * b * k, 0);
  Sky.face('soft', x, y, z, w * 0.34, w * 0.34, 255 * r * k, 240 * g * k, 225 * b * k, 0);
  if (road) { Sky.gleam(x, y, z, roadY(-z), 120 * r * k, 105 * g * k, 95 * b * k, 5.5, 0.5); }
}

function glows() {
  var i, j;
  for (i = 0; i < seen.length; i++) {
    var p = seen[i];
    if (p.d > 150) { continue; }
    for (j = 0; j < p.lamps.length; j++) {
      var L = p.lamps[j];
      var k = L.sick ? (vnoise(Stage.seconds * 9, L.seed) > 0.42 ? 1 : 0.18) : 1;
      shine(L.x, L.y, L.z, L.r * k, L.g * k, L.b * k, L.size, L.road);
    }
  }
  // the mist, in a few large soft pieces that drift across the road between you and them
  var s = fx.v, t = Stage.seconds;
  var n = Math.round(9 * lodBias);
  for (i = 0; i < n; i++) {
    var q = Math.floor(s / 14) - 6 + i * (cam.front ? 1 : 1);
    var ms = q * 14 + 6 + (cam.front ? -20 : 40);
    var x = roadX(ms) + (hash2(q, 5) - 0.5) * 15 + 2 * Math.sin(t * 0.11 + q), z = -ms;
    var d = Math.hypot(x - cam.x, z - cam.z);
    if (d < 9) { continue; }
    var a = 74 * smooth01((d - 9) / 10) * smooth01((125 - d) / 40) * (0.6 + 0.4 * hash2(q, 6));
    if (cam.front) { a *= ms > s - fg.v ? 0.30 : 1.25; }        // little between you and them: it belongs behind them
    var m = 0.26 + 0.12 * soft.dark;
    Sky.face('puff', x, roadY(ms) + 0.75, z, 11 + 4 * hash2(q, 8), 2.6, a * (m * 0.7 + night.fogMoon[0]) , a * (m * 0.9 + night.fogMoon[1]), a * (m * 1.25 + night.fogMoon[2]), a);
  }
  // and the light they run in front of: the moon in the mist behind them, and its path on the wet road
  if (cam.front && game.s === 1) {
    var bk = smooth01((fg.v - 6) / 22) * (1 - 0.45 * soft.dark), bs = s - fg.v - 17, gx = roadX(bs), gy = roadY(bs);
    var br = 1 + 0.05 * Math.sin(t * 0.7);
    Sky.face('soft', gx, gy + 2.6, -bs, 25, 11.5 * br, 64 * bk, 84 * bk, 114 * bk, 0);
    Sky.face('soft', gx, gy + 1.6, -bs, 14, 6 * br, 56 * bk, 72 * bk, 82 * bk, 0);
    for (i = 0; i < 4; i++) { sheen(s - fg.v - 3 + i * 5, 4.5, 7 - i * 0.8, bk * (1 - i * 0.2)); }
  }
  // eyes of the front ones: a touch of glow, so they are the last thing the mist hides
  for (i = 0; i < line.length; i++) {
    var f = line[i];
    if (f === hero || f.kind === 'survivor' || f.fall > 0.4) { continue; }
    eyes(f.head[0] + cam.x, f.head[1] + cam.y - (f === brute ? 0.12 : 0), f.head[2] + cam.z, f.scale, 1);
  }
  if (flare.hot > 0) {
    var h = flare.hot;
    Sky.face('soft', flare.x, flare.y + 0.3, flare.z, 9, 9, 200 * h, 52 * h, 22 * h, 0);
    Sky.face('soft', flare.x, flare.y + 0.1, flare.z, 1.8, 1.8, 255 * h, 200 * h, 150 * h, 0);
    Sky.face('spark', flare.x, flare.y + 0.1, flare.z, 1.3 + 0.4 * Math.sin(t * 60), 1.3, 255 * h, 220 * h, 170 * h, 0);
    Sky.gleam(flare.x, flare.y + 0.8, flare.z, roadY(-flare.z), 220 * h, 60 * h, 26 * h, 8, 1.1);
  }
}

function render() {
  var i, pr;
  lens();
  Picture.beginWorld();
  gl.depthMask(true);
  gl.clearColor(0.02, 0.03, 0.05, 1);
  gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
  gl.enable(gl.DEPTH_TEST);
  gl.disable(gl.BLEND);
  if (R3.info) { gl.frontFace(gl.CCW); }
  Sky.start();
  streetSee(FAR * (0.62 + 0.38 * lodBias));

  /* the light you carry, and the one you threw */
  var s = fx.v;
  warmth(hero);
  hero.pose(cam.x, cam.y, cam.z);
  var T = Lay.lit.torch, B = Lay.lit.beam, F = Lay.lit.flare;
  T[0] = hero.head[0]; T[1] = hero.head[1] + 0.1; T[2] = hero.head[2]; T[3] = (1.6 + 1.9 * soft.dark) * (1 - soft.fall);
  var by = -roadTurn(s) + Math.PI * soft.back * 0.8 + 0.05 * Math.sin(hero.ph * 6.28);
  B[0] = -Math.sin(by) * 0.985; B[1] = -0.17; B[2] = -Math.cos(by) * 0.985;
  F[0] = (flare.x || 0) - cam.x; F[1] = (flare.y || 0) + 0.5 - cam.y; F[2] = (flare.z || 0) - cam.z; F[3] = 7 * (flare.hot || 0);
  var fc = Lay.lit.flareCol;
  fc[0] = 1; fc[1] = 0.26; fc[2] = 0.10;
  if (!(flare.hot > 0.02)) {
    // no flare: the same light does for the safe house's floodlit gate, whichever is nearer
    var hs = game.hv > 0 && (!(game.nh > 0) || s - game.hv < game.nh - s) ? game.hv : game.nh;
    if (game.ev > 0 && game.ev - s < 90) { hs = game.ev; }
    if (hs > 0 && Math.abs(hs - s) < 130) {
      F[0] = roadX(hs) + (hs === game.ev ? 6 : 0) - cam.x; F[1] = roadY(hs) + 3.6 - cam.y; F[2] = -hs - cam.z; F[3] = 1.5 + 0.5 * soft.dark;
      fc[1] = 0.70; fc[2] = 0.36;
    }
  }

  var shades = gather();
  var alone = cam.front && !(game.gb > 0) && !(game.s === 2);
  Folk.begin(cam.vp, 1.15);
  if (!alone) { Folk.draw(hero); }
  for (i = 0; i < line.length; i++) { Folk.draw(line[i]); }

  pr = Lay.walls(false);
  streetDraw('w', pr);
  var near = [game.nh, game.hv], hav = 0;
  for (i = 0; i < 2; i++) {
    if (!(near[i] > 0) || i === 1 && near[1] === near[0] || game.ev > 0 && Math.abs(near[i] - game.ev) < 5 || chop.at > 0 && Math.abs(near[i] - chop.at) < 5) { continue; }
    if (!stands(near[i], 22, 180)) { continue; }
    hav |= 1 << i;
    Lay.draw(pr, things.haven, at.x, at.y, at.z, at.yaw);
    lampsOf(things.havenLamps);
  }
  if (soft.planks > 0.01 && stands(game.bw > 0 ? game.bw : game.hv, 7, 130)) {
    planksBuild(soft.planks, shake.v * soft.wall);
    Lay.draw(pr, things.planks, at.x, at.y, at.z, at.yaw);
  }
  for (i = 0; i < wrecks.length; i++) {
    if (!stands(wrecks[i], 4, 110)) { continue; }
    var c = Math.cos(at.yaw), q = Math.sin(at.yaw);
    Lay.draw(pr, things.wreck, at.x + 3.5 * c, at.y, at.z - 3.5 * q, at.yaw);
    if (Math.sin(Stage.seconds * 7) > 0) { shine(at.x + cam.x + 3.5 * c, at.y + cam.y + 0.75, at.z + cam.z + 2.2, 1, 0.5, 0.08, 0.6, 1); }
  }
  if (crate.at > 0 && !(crate.gone > 6) && stands(crate.at, 12, 120)) {
    var fall = clamp(crate.since / 2.5, 0, 1), up = (1 - fall) * 22, sw = Math.sin(crate.since * 2.4) * 0.8 * (1 - fall), l = yourLat(crate.at);
    Lay.draw(pr, things.crate[crate.loot] || things.crate[0], at.x + l + sw, at.y + up, at.z, at.yaw + sw * 0.3);
    if (crate.since < 3.6) { Lay.draw(pr, things.chute, at.x + l + sw * 1.2, at.y + up - 5.2 * smooth01((crate.since - 2.5) / 1.0), at.z + 1.5 * smooth01((crate.since - 2.5) / 0.6), at.yaw); }
    var pu = 0.65 + 0.35 * Math.sin(Stage.seconds * 6);
    shine(at.x + cam.x + l, at.y + cam.y + up + 1.3, at.z + cam.z, pu, 0.35 * pu, 0.12 * pu, 2.2, 1);
  }
  if (chop.at > 0 && stands(chop.at, 26, 230)) { drawChopper(pr); }

  gl.enable(gl.CULL_FACE);
  pr = Lay.walls(true);
  streetDraw('c', pr);
  for (i = 0; i < 2; i++) { if (hav & 1 << i && stands(near[i], 22, 180)) { Lay.draw(pr, things.haven.cards, at.x, at.y, at.z, at.yaw); } }
  if (chop.at > 0 && stands(chop.at, 26, 200)) { Lay.draw(pr, things.pad.cards, at.x, at.y, at.z, at.yaw); }

  pr = Lay.grounds();
  streetDraw('g', pr);

  Crowd.draw(false, shades, Crowd.count());

  pr = Lay.walls(false);
  Sky.horizonDraw(pr, districtAt(s));
  Sky.draw();
  Crowd.draw(true, 0, shades);

  /* what glows. The moon first: the rest goes over it */
  Sky.moon();
  glows();
  partsDraw();
  if (!alone) { headlamp(); }
  Sky.flush();

  Picture.endWorld();
  if (alone) {
    var o = 0;
    for (i = 0; i < 8; i++) {
      HP_PTS[o++] = hero.hips[0] + (i & 1 ? 0.95 : -0.95); HP_PTS[o++] = hero.hips[1] + (i & 2 ? 1.12 : -1.08); HP_PTS[o++] = hero.hips[2] + (i & 4 ? 0.95 : -0.95);
    }
    Picture.closeUp(cam.vp, HP_PTS, 8, drawHero);
    Sky.start();
    headlamp();
    Sky.flush();
  }
}

function drawHero(crop) {
  gl.enable(gl.DEPTH_TEST);
  Folk.begin(crop, 1.15);
  Folk.draw(hero);
}

/** Your lamp seen from the front: a small hard star and its bloom, less as it turns away. */
function headlamp() {
  var B = Lay.lit.beam, f = cam.fwd;
  var k = clamp(-(B[0] * f[0] + B[1] * f[1] + B[2] * f[2]), 0, 1);
  k = k * k * (1 - soft.fall);
  if (k < 0.05) { return; }
  var h = hero.head, x = h[0] + cam.x + B[0] * 0.12, y = h[1] + cam.y + 0.115, z = h[2] + cam.z + B[2] * 0.12;
  Sky.face('soft', x, y, z, 1.1, 1.1, 80 * k, 73 * k, 58 * k, 0);
  Sky.face('spark', x, y, z, 0.36, 0.36, 230 * k, 220 * k, 190 * k, 0);
}

function drawChopper(pr) {
  var c = Math.cos(at.yaw), q = Math.sin(at.yaw);
  Lay.draw(pr, things.pad, at.x, at.y, at.z, at.yaw);
  lampsOf(things.padLamps);
  var t = Math.max(0, chop.t - 4.4);                          // the map is up until then: go where it can be seen going
  var on = Math.max(0, t - 0.7), turn = 0.35 + 1.9 * smooth01(t / 3.2);
  on = on * on * 0.62;
  var up = 2.6 * smooth01(t / 2.2) + on * 0.11;                // low over the wall, or it leaves by the top of the picture
  if (t > 9.5) { return; }
  var hx = at.x + 9.6 * c - on, hy = at.y + 0.08 + up + (chop.t >= 0 ? 0.05 * Math.sin(Stage.seconds * 5) : 0), hz = at.z - 9.6 * q + on * 1.5;
  Lay.draw(pr, things.chopper, hx, hy, hz, at.yaw + turn);
  // the rotor: two blurred blades and the disc they make
  var ang = Stage.seconds * 19, R = 5.6, y = hy + 3.78;
  for (var i = 0; i < 2; i++) {
    var a = ang + i * 1.5708, ca = Math.cos(a), sa = Math.sin(a), w = 0.42;
    Sky.piece('soft', hx - ca * R - sa * w, y, hz - sa * R + ca * w, hx - ca * R + sa * w, y, hz - sa * R - ca * w, hx + ca * R + sa * w, y, hz + sa * R - ca * w, hx + ca * R - sa * w, y, hz + sa * R + ca * w, 40, 46, 56, 120);
  }
  Sky.piece('soft', hx - R, y, hz - R, hx + R, y, hz - R, hx + R, y, hz + R, hx - R, y, hz + R, 16, 19, 24, 34);
  if (Math.sin(Stage.seconds * 5.2) > 0.4) { shine(hx + cam.x, hy + cam.y + 3.4, hz + cam.z + 0.4, 1, 0.12, 0.08, 1.4, 0); }
  shine(hx + cam.x, hy + cam.y + 0.9, hz + cam.z - 3.1, 1, 0.95, 0.8, 2.4, 1);
}

Stage.run({
  level: 'zombie.level',
  init: setup,
  feed: feed,
  step: step,
  ready: function () { return picsLeft === 0 && Crowd.taken() && street.left === 0; },
  render: render,
  progress: function () { return picsLeft > 0 ? 'waking the horde' : 'lighting the street'; },
  note: function () { return 'bodies=' + line.length + ' crowd=' + Crowd.count() + ' pieces=' + seen.length; }
});
