'use strict';

/**
 * PACK: single file down a winding river. The lens is the game's own (it works a tap on the water back through it to the line it
 * points at), so this page only follows it. What the rules know about the water is painted on the water: the short way round a bend,
 * the line you asked for, a crew's wash and the way round them, a pier you are steering at.
 */
var Pack = (function () {
  var L = [6.6, 2.3, 38, 0.4];       // metres astern, metres up, degrees from top to bottom, how far under the middle you sit
  var T = { a: 0, u: 0, H: 2.3 };    // as told: round to one side, aside from there, up
  var E = { a: 0, u: 0, H: 2.3 };    // eased
  var line = -1;
  var lineA = 0;
  var lineAt = 0;
  var threat = null;
  var clearA = 0;
  var clearAt = 0;
  var boost = 0;
  var boostA = 0;
  var hit = 0;                       // a blow, dying away
  var hitSide = 1;
  var pt = [0, 0, 0];

  function feed(s, evs) {
    var l = s.l || L;
    for (var i = 0; i < 4; i++) {
      L[i] = l[i];
    }
    T.a = s.a || 0;
    T.u = s.u || 0;
    T.H = s.H || L[1];
    line = s.t === undefined ? -1 : s.t;
    if (line >= 0) {
      lineAt = line;
    }
    threat = s.v || null;
    boost = s.bo || 0;
    for (i = 0; evs && i < evs.length; i++) {
      event(evs[i]);
    }
  }

  function event(e) {
    var me = Fleet.me;
    var s = Math.sin(me.h);
    var c = Math.cos(me.h);
    if (e[0] === 'pier') {
      hit = 1;
      hitSide = (e[2] ? PIER : -PIER) > me.lat.v ? 1 : -1;
      Air.burst(me.x + s * 2 + c * hitSide * 1.6, 0.1, me.z - c * 2 + s * hitSide * 1.6, -s, c, 60, 5);
    } else if (e[0] === 'held') {
      hit = Math.max(hit, 0.4);
    } else if (e[0] === 'pass') {
      Air.burst(me.x + s * 3.5, 0.05, me.z - c * 3.5, s, -c, 26, 3.4);
    }
  }

  function wrap(a) { return a - Math.round(a / 6.283185) * 6.283185; }

  function aim(dt, now, C) {
    var V = RaceView;
    var me = Fleet.me;
    var hs = me.d.v - Crew.NOSE;
    world.on(hs, me.lat.v, pt);
    var h = pt[2];
    var a = T.a;
    var u = T.u;
    var H = T.H;
    var back = L[0];
    var low = L[3];
    if (V.st === 2) {
      // Over the line and under the banner; then round to your own sculler, clear of the card.
      C.end += dt;
      var k = smoothstep(2.4, 5.6, C.end);
      a = lerp(a, 0.55 + 0.03 * C.end, k);
      u = lerp(u, -0.42, k);
      back = lerp(back, 6.0, k);
      H = lerp(H, 1.8, k);
      low = lerp(low, 0.22, k);
    }
    if (!C.set || C.cut) {
      E.a = a;
      E.u = u;
      E.H = H;
      C.set = true;
      C.cut = 0;
      hit = 0;
    }
    var e = ease(dt, V.st === 2 ? 0.5 : 0.10);
    E.a += (a - E.a) * e;
    E.u += (u - E.u) * e;
    E.H += (H - E.H) * e;
    // The pull: the lens is left a little behind and catches up.
    C.kick += ((me.wet && me.v > 0.5 ? 1 : 0) - C.kick) * ease(dt, me.wet ? 0.22 : 0.5);
    hit *= Math.exp(-dt / 0.35);
    var d = back + 0.26 * C.kick;
    var r = h + E.a;
    cam.x = pt[0] - Math.sin(r) * d + 0.03 * Math.sin(now * 0.00071) + Math.cos(r) * hit * 0.16 * Math.sin(now * 0.045) * hitSide;
    cam.z = pt[1] + Math.cos(r) * d + 0.03 * Math.sin(now * 0.00083) + Math.sin(r) * hit * 0.16 * Math.sin(now * 0.045) * hitSide;
    // Under a low arch the lens stoops with the crew.
    var stoop = 0;
    var lens = hs - Math.cos(E.a) * d;
    for (var i = 0; i < world.bridges.length; i++) {
      var o = world.site.bridges[i % world.site.bridges.length];
      if (o.H < 4.5) {
        stoop = Math.max(stoop, 1 - smoothstep(4, 11, Math.abs(world.bridges[i].s - lens)));
      }
    }
    cam.y = lerp(E.H, Math.min(E.H, 1.55), stoop) + 0.05 * Math.sin(now * 0.0011) + 0.05 * C.kick;
    var fov = L[2] * Math.PI / 180 * (1 - 0.02 * C.kick);
    var asp = canvas.width / Math.max(1, canvas.height);
    var yaw = r + E.u;
    var pitch = -Math.atan2(cam.y - 0.62, d) + Math.atan(low * Math.tan(fov / 2));
    var cp = Math.cos(pitch);
    var sp = Math.sin(pitch);
    cam.fov = fov;
    cam.yaw = yaw;
    cam.look = E.a + E.u;
    cam.river = h;
    cam.s = hs;
    cam.fwd[0] = Math.sin(yaw) * cp;
    cam.fwd[1] = sp;
    cam.fwd[2] = -Math.cos(yaw) * cp;
    cam.up[0] = -Math.sin(yaw) * sp;
    cam.up[1] = cp;
    cam.up[2] = Math.cos(yaw) * sp;
    cam.half = Math.atan(Math.tan(fov / 2) * asp) + 0.06;
    R3.viewProj(cam.vp, fov, asp, 0.3, 9000, cam.fwd, cam.up);
    R3.frustum(cam.planes, cam.vp);
    // Your sculler glances over a shoulder at the crew ahead, or across at the one alongside.
    var look = 0;
    C.who = null;
    for (i = 1; i < 4; i++) {
      var b = Fleet.boats[i];
      if (b.on && b.flags & 2) {
        C.who = b;
        var gap = b.d.v - me.d.v;
        if (V.st === 1 && Math.abs(gap) < 30) {
          look = clamp(-Math.atan2(b.lat.v - me.lat.v, -gap), -1.1, 1.1) * smoothstep(0.45, 0.8, me.p) * 0.8;
        }
      }
    }
    me.look += (look - me.look) * ease(dt, 0.16);
  }

  /* ---------------- on the water ---------------- */

  /** A dash of paint lying along the river at s, lat: half its width and half its length in metres. */
  function dash(s, lat, w, l, shape, dens, alpha, key, flip) {
    world.on(s, lat, pt);
    var x = pt[0] - cam.x;
    var z = pt[1] - cam.z;
    if (x * cam.fwd[0] + z * cam.fwd[2] < -l) {
      return;
    }
    var c = Math.cos(pt[2]);
    var k = Math.sin(pt[2]);
    var f = flip ? -1 : 1;
    Water.patch(x, 0.014 - cam.y, z, c * w, k * w, -k * l * f, c * l * f, shape, dens, alpha, key, (s * 0.13) % 1);
  }

  function marks(dt) {
    var V = RaceView;
    var me = Fleet.me;
    var s0 = me.d.v;
    var t = Stage.seconds;
    var i;
    var s;
    // The short way round: gold along the inside of the bend, from where it starts to where it ends.
    for (i = 0; i < world.bends.length; i++) {
      var B = world.bends[i];
      var a = Math.max(B[0] * world.R, s0 - 8);
      var z = Math.min(B[1] * world.R, s0 + 78);
      for (s = Math.ceil(a / 7) * 7; s < z; s += 7) {
        dash(s, (B[2] ? 1 : -1) * 13.4, 0.42, 2.1, 3, 0.9, 0.85 * smoothstep(80, 50, s - s0), 1.5);
      }
    }
    // The line you tapped: dashes running up it, brighter as they go by.
    lineA += ((line >= 0 && V.st < 2 ? 1 : 0) - lineA) * ease(dt, 0.18);
    if (lineA > 0.02) {
      var lat = (lineAt - 0.5) * 30;
      for (s = Math.ceil((s0 - 4) / 4) * 4; s < s0 + 46; s += 4) {
        var glow = 0.6 + 0.4 * Math.sin(t * 5 - s * 0.5);
        dash(s, lat, 0.34, 1.25, 3, 1, lineA * glow * smoothstep(48, 26, s - s0), 1);
      }
    }
    // Every crew leaves its wash behind it; close astern of one, you are in it.
    for (i = 1; i < 4; i++) {
      var b = Fleet.boats[i];
      if (!b.on || b.vs < 1 || b.gone > 90) {
        continue;
      }
      var fade = 1 - smoothstep(40, 90, b.gone);
      // Each length runs out as the next one comes in, so it is one band of broken water, wider and fainter astern.
      for (var k = 0; k < 6; k++) {
        var back = 9.4 + k * 3.8;
        dash(b.d.v - back, b.lat.v, 0.55 + k * 0.34, 3.8, 3, 0.50 - k * 0.045, fade * (0.50 - k * 0.07), 0);
      }
      // The way past: the water beside them is clear.
      if (threat && threat[0] === i - 1) {
        clearAt = b.lat.v + threat[1] * 6.6;
      }
    }
    var on = threat && V.st === 1;
    clearA += ((on ? 1 : 0) - clearA) * ease(dt, 0.25);
    if (clearA > 0.03) {
      for (i = 0; i < 4; i++) {
        var run = (t * 0.9 + i / 4) % 1;
        dash(s0 - 1 + run * 17, clamp(clearAt, -14.2, 14.2), 1.5, 1.35, 1, 1, clearA * Math.sin(run * Math.PI) * 1.6, 1);
      }
    }
    // A pier you are heading for.
    for (i = 0; i < world.bridges.length; i++) {
      var g = world.bridges[i].s - s0;
      if (g > -2 && g < 60 && V.st === 1) {
        for (k = -1; k <= 1; k += 2) {
          var off = Math.abs(me.lat.v - k * PIER);
          var red = smoothstep(4.6, 3.0, off) * smoothstep(60, 45, g);
          if (red > 0.02) {
            var beat = 0.7 + 0.3 * Math.sin(t * 9);
            dash(s0 + g - 3.6, k * PIER, 2.5 + 0.3 * beat, 1.9, 2, 1, red * beat, 2);
            dash(s0 + g - 3.6, k * PIER, 1.7, 1.2, 0, 0.8, red * beat * 0.8, 2);
          }
        }
      }
    }
    // Carried on the wash of the crew you have passed: long gold streaks run by, both sides of you.
    mist();
    flurry(dt);
    boostA += (boost - boostA) * ease(dt, 0.3);
    if (boostA > 0.03) {
      for (i = 0; i < 10; i++) {
        var q = (t * 1.5 + i * 0.37) % 1;
        dash(s0 + 5 - q * 19, me.lat.v + (i & 1 ? 1 : -1) * (1.1 + (i * 0.61 % 1) * 2.6), 0.16, 1.9, 3, 1, boostA * Math.sin(q * Math.PI) * 0.9, i % 3 ? 1.5 : 0);
      }
    }
  }

  /* ---------------- what else is out there ---------------- */

  var NF = 70;
  var FL = new Float32Array(NF * 3);
  var LV = new Float32Array(48 * 4);
  var strewn = 0;
  /** Fowl by the reeds, geese going over, leaves lying on the water. All of it into the crews' own mesh `D`: no draw of its own. */
  function life(D) {
    var S = world.site;
    var t = Stage.seconds;
    var s0 = Fleet.me.d.v;
    var i;
    var k;
    var x;
    var z;
    if (S.fowl) {
      var at = Math.floor(s0 / 60);
      for (i = -1; i < 5; i++) {
        var h = hash2(at + i, 77);
        if (h < 0.40) {
          continue;
        }
        var sd = hash2(at + i, 9) < 0.5 ? -1 : 1;
        for (k = 0; k < (h > 0.82 ? 2 : 4); k++) {
          world.on((at + i) * 60 + 50 * hash2(at + i, 3) + k * 1.5 + 0.8 * Math.sin(t * 0.21 + k), sd * (15.6 + 0.6 * Math.sin(t * 0.13 + k * 2 + i) - 0.5 * (k & 1)), pt);
          x = pt[0] - cam.x;
          z = pt[1] - cam.z;
          if (x * x + z * z > 130 * 130 || x * cam.fwd[0] + z * cam.fwd[2] < 2) {
            continue;
          }
          if (h > 0.82) {
            D.card(x, -cam.y - 0.06, z, FOLK.swan[4] * 1.15, FOLK.swan[5] * 1.15, FOLK.swan, (k + i) & 1, 250, 250, 250);
          } else {
            D.card(x, -cam.y - 0.04, z, FOLK.duck[4] * 1.2, FOLK.duck[5] * 1.2, k & 1 ? FOLK.duck : FOLK.drake, i & 1, 236, 236, 236);
          }
        }
      }
    }
    if (S.geese) {
      // A ragged vee of them, up the river and over the trees, then a while with none.
      var run = (t * 0.022 + 0.1) % 1;
      if (run < 0.62) {
        for (i = 0; i < 9; i++) {
          var arm = i & 1 ? 1 : -1;
          var n = (i + 1) >> 1;
          world.on(s0 + 20 + 250 * run - n * 3.1 - 0.7 * hash2(i, 4), -34 + 62 * run + arm * n * 2.3 + 0.5 * Math.sin(t * 0.7 + i), pt);
          D.card(pt[0] - cam.x, 17 + 0.5 * Math.sin(t * 0.9 + i * 1.7) - cam.y, pt[1] - cam.z, 1.7, 0.62 * (0.35 + 0.65 * Math.abs(Math.sin(t * 5.2 + i * 1.1))), FOLK.gull, i & 1, 74, 68, 62);
        }
      }
    }
    if (S.litter) {
      for (i = 0; i < 48; i++) {
        k = i * 4;
        if (!strewn || Math.abs(LV[k] - s0) > 30) {
          // In knots of three or four, never evenly.
          var ahead = !strewn ? 0 : LV[k] > s0 ? -1 : 1;
          var knot = i % 4 && strewn;
          LV[k] = knot ? LV[k - 4] + (Math.random() - 0.5) * 1.8 : ahead ? s0 + ahead * (9 + 20 * Math.random()) : s0 + 56 * (Math.random() - 0.5);
          LV[k + 1] = clamp(knot ? LV[k - 3] + (Math.random() - 0.5) * 1.4 : 28 * (Math.random() - 0.5), -15, 15);
          LV[k + 2] = Math.random() * 6.28;
          LV[k + 3] = 0.8 + 0.8 * Math.random();
        }
        world.on(LV[k], LV[k + 1], pt);
        x = pt[0] - cam.x;
        z = pt[1] - cam.z;
        var far = x * x + z * z;
        if (x * cam.fwd[0] + z * cam.fwd[2] < 1.5 || far < 6 || far > 700) {
          continue;
        }
        D.pin(x, 0.012 - cam.y, z, LV[k + 2] + 0.1 * Math.sin(t * 0.4 + i), 0);
        var w = 0.055 * LV[k + 3];
        var l = 0.075 * LV[k + 3];
        var c = LEAF[i % 5];
        D.quad(-w, 0, 0, 0, 0.008, -l, w, 0, 0, 0, 0.018, l, 0, 1, 0, c[0], c[1], c[2], 255);
      }
      strewn = 1;
    }
  }
  var LEAF = [[232, 164, 52], [206, 96, 40], [236, 190, 84], [176, 88, 44], [220, 132, 46]];

  /** Snow coming down, in a box that goes along with the lens. */
  function flurry(dt) {
    if (!world.site.flurry) {
      return;
    }
    var v = Fleet.me.vs;
    for (var i = 0; i < NF; i++) {
      var k = i * 3;
      if (FL[k + 1] === 0) {
        FL[k] = Math.random() * 16;
        FL[k + 1] = Math.random() * 9 + 0.01;
        FL[k + 2] = Math.random() * 16;
      }
      var y = FL[k + 1] -= dt * (0.9 + 0.5 * (i % 3));
      if (y <= 0) {
        FL[k + 1] = y = 9;
      }
      // Fixed in the world, wrapped round the lens.
      var x = inBox(FL[k] + 0.5 * Math.sin(Stage.seconds * 0.8 + i) - cam.x, 16);
      var z = inBox(FL[k + 2] - cam.z, 16);
      if (x * cam.fwd[0] + z * cam.fwd[2] < 1.4) {
        continue;
      }
      var r = 0.028 + 0.013 * (i % 4);
      Air.puff(false, x, y - 0.4 - cam.y + 1.2, z, r, r * (1.1 + 0.04 * v), FOLK.spark, 240, 243, 255, 235, 0);
    }
  }
  function inBox(a, n) { return a - n * Math.floor(a / n + 0.5); }

  /** Breath on the water: banks of it lying across the river, drifting, thin enough to see a crew through. */
  function mist() {
    var m = world.site.breath;
    if (!m) {
      return;
    }
    var F = fogView.up;
    var s0 = Fleet.me.d.v;
    var at = Math.floor(s0 / 13);
    for (var i = 0; i < 11; i++) {
      var n = at + i;
      var u = hash2(n, 61);
      world.on(n * 13 + 9 * u, (hash2(n, 62) - 0.5) * 15 + 3 * Math.sin(Stage.seconds * 0.05 + n), pt);
      var x = pt[0] - cam.x;
      var z = pt[1] - cam.z;
      var d = Math.sqrt(x * x + z * z);
      if (x * cam.fwd[0] + z * cam.fwd[2] < 6) {
        continue;
      }
      // (It rests on the water: sunk into it, the surface cut it off in a straight line.)
      var tall = 1.0 + 0.8 * hash2(n, 63);
      Air.puff(false, x, tall * 0.96 - cam.y, z, 7 + 5 * u, tall, FOLK.mist, F[0] * 255, F[1] * 255, F[2] * 255, 105 * m * smoothstep(9, 30, d) * smoothstep(150, 90, d), 0);
    }
  }

  /* ---------------- names ---------------- */

  function tags(shown, scr) {
    var V = RaceView;
    var W = window.innerWidth;
    var H = window.innerHeight;
    Tags.keep(0, 0, 540, V.st === 0 ? 294 : 146);
    Tags.keep(540, 0, 1208, V.st === 0 ? 108 : boost > 0 ? 254 : 178);
    Tags.keep(1500, 0, W, V.st === 0 ? 220 : 180);
    Tags.keep(0, H - 124, 602, H);
    Tags.keep(1316, H - 150, W, H);
    Tags.keep(W - 62, 284, W, 356);
    if (V.st === 2 && V.card) {
      Tags.keep(0, 0, 1130, H);
    }
    for (var i = 0; i < 4; i++) {
      var b = Fleet.boats[i];
      b.px = -1;
      if (!b.on || !b.seen || b.gone > 260 || !shown(b.x - cam.x, 0.55 - cam.y, b.z - cam.z)) {
        continue;
      }
      var k = H * 0.5 / Math.tan(cam.fov / 2) / scr[2];
      var w = Math.min(k * (i ? 1.6 : 0.7), 300);
      b.px = scr[0];
      b.py = scr[1];
      b.k = k;
      Tags.keep(b.px - w, b.py - k * 0.62, b.px + w, b.py + k * 0.4);
    }
    for (i = 1; i < 4; i++) {
      b = Fleet.boats[i];
      if (b.px !== -1 && b.px >= -200 && b.px < W + 200 && b.name) {
        Tags.set(i, b.name, b.col);
        Tags.put(i, clamp(b.px, 40, W - 90), b.py - Math.max(b.k * 0.66, 12) - 8, b.px, b.py, b.gone);
      }
    }
  }

  return { life: life, feed: feed, aim: aim, marks: marks, tags: tags };
})();
