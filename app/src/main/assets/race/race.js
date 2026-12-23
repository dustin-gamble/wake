'use strict';

/**
 * RACE, the scene (3.40): what the game sends in, the lens, what is built when, and the order it is all drawn in. DUEL and PACK
 * are one page with different water under it. Every rule is in PaceBoatGame.java and HeadRaceGame.java; this page only shows
 * their numbers.
 */
var FOV = 36 * Math.PI / 180;
var WIDE = 47 * Math.PI / 180;         // the lens over the last of the course: you, the crew beside you and the line, all in it
var GATE = 6.7;                      // how high the top of the FINISH banner hangs
var cam = { x: 0, y: 2, z: 0, yaw: 0, river: 0, level: 0, fwd: [0, 0, -1], up: [0, 1, 0], vp: new Float32Array(16), planes: new Float32Array(24), half: 1, s: 0, look: 0, fov: FOV };
var G = { d: 1 };
var world = null;                    // the course on show
var lanes = [0, 0, 0, 0, 0, 0, 0, 0];  // each lane's current and wind, as last told, and eased after it
var RaceView = { m: 0, st: 0, R: 1000, id: -1, joy: 0, h: 0, sprint: 0, place: 0, card: 0, id0: -1 };

/** Boats, banks and boards all wear this. */
function useSolid(vp, flat, tex) {
  var pr = R3.use(P.solid);
  var u = pr.u;
  gl.uniformMatrix4fv(u.uVP, false, vp);
  gl.uniform1f(u.uFlat, flat);
  setLight(pr);
  gl.uniform1f(u.uGlow, lum.dark);
  gl.uniform1f(u.uCut, 0.35);
  bindTex(0, tex, u.uTex);
  return pr;
}

/* ---------------- the water's surface ---------------- */

/** One mesh of it about the lens: fine close by, coarse far off, each lane with its own ripples. Built again as the boat goes along. */
var Sea = (function () {
  var WM = null;
  var mesh = null;
  var at = 1e9;
  var way = 0;
  var old = 0;
  var COLS = null;
  var rows = [];

  function init() {
    WM = WM || new RMesh(4200, 24000);
    mesh = null;
    at = 1e9;
  }
  /** How rough the wind has made it at lat, 0..1. */
  function rough(lat) {
    if (RaceView.m) {
      return world.site.chop;
    }
    var l = clamp(lat / 9 + 1.5, 0, 3);
    var i = Math.min(2, Math.floor(l));
    var a = Math.abs(lanes[4 + i]);
    var b = Math.abs(lanes[5 + i]);
    return 0.05 + 0.5 * lerp(a, b, smoothstep(0.35, 0.65, l - i));
  }

  function build(s0, ahead) {
    at = s0;
    way = ahead;
    old = 0;
    rows.length = 0;
    // Out both ways from here in steps that grow; a row is always at a whole number of its own step, so it does not swim.
    var far = ahead > -0.3 ? 1000 : 260;
    var back = ahead < 0.3 ? 1000 : 260;
    var s = Math.floor(s0 / 8) * 8;
    var lo = [];
    for (var q = s; q > s0 - back;) {
      var step = s0 - q < 90 ? 8 : s0 - q < 260 ? 32 : 128;
      q = Math.ceil(q / step) * step - step;
      lo.push(q);
    }
    for (var i = lo.length - 1; i >= 0; i--) {
      rows.push(lo[i]);
    }
    rows.push(s);
    for (q = s; q < s0 + far;) {
      step = q - s0 < 90 ? 8 : q - s0 < 260 ? 32 : 128;
      q = Math.floor(q / step) * step + step;
      rows.push(q);
    }
    var base = Math.round(s0 / 400) * 400;
    COLS = world.site.wet;
    var NW = COLS.length;
    WM.reset();
    world.on(s0, 0, tmp3);
    mesh = mesh || null;
    var ox = tmp3[0];
    var oz = tmp3[1];
    for (i = 0; i < rows.length; i++) {
      s = clamp(rows[i], world.s0, world.s1);
      for (var c = 0; c < NW; c++) {
        var f = COLS[c];
        var e = world.edge(f > 0 ? 1 : -1, s);
        var lat = Math.abs(f) > 1 ? (e + 1.3) * (f > 0 ? 1 : -1) : f * e;
        world.on(s, lat, tmp3);
        var id = WM.nv++;
        var o = id * 7;
        var k = id * 28 + 12;
        WM.f[o] = tmp3[0] - ox;
        WM.f[o + 1] = 0;
        WM.f[o + 2] = tmp3[1] - oz;
        WM.b[k] = WM.b[k + 1] = WM.b[k + 2] = WM.b[k + 3] = 0;
        WM.u[k + 4] = clamp((e - Math.abs(lat)) / 7, 0, 1) * 255;
        WM.u[k + 5] = b8(rough(lat));
        WM.u[k + 6] = WM.u[k + 7] = 0;
        WM.h[(k + 8) >> 1] = clamp((s - base) * 32, -32700, 32700);
        WM.h[(k + 10) >> 1] = lat * 128;
      }
      if (i) {
        for (c = 0; c < NW - 1; c++) {
          var p = (i - 1) * NW + c;
          WM.quad(p, p + NW, p + NW + 1, p + 1);
        }
      }
    }
    mesh = WM.upload(mesh, gl.DYNAMIC_DRAW);
    mesh.ox = ox;
    mesh.oz = oz;
  }

  function step(dt, s, ahead) {
    old += dt;
    if (Math.abs(s - at) > 16 || Math.abs(ahead - way) > 0.5 || old > 0.8) {
      build(s, ahead);
    }
  }
  function draw(vp) {
    if (!mesh) {
      return;
    }
    var pr = Water.begin(vp);
    gl.uniform3f(pr.u.uOff, mesh.ox - cam.x, -cam.y, mesh.oz - cam.z);
    bindMesh(mesh, 'water');
    drawIdx(0, mesh.n);
  }
  return { init: init, step: step, draw: draw, again: function () { at = 1e9; } };
})();

var Race = (function () {
  var next = null;                   // a course being built while the old one is still on show
  var job = null;
  var jobOf = null;
  var joyT = 0;
  var wind = [0, 0];
  var pt = [0, 0, 0];
  var pt2 = [0, 0, 0];
  var waited = 0;
  var bend = 0;
  var events = [];

  /* the lens */
  var C = { a: 0, av: 0, dist: 5.6, high: 1.9, yaw: 0, set: false, who: null, held: 99, back: false, backFor: 0, x: 0, z: 0, shift: 0, cut: 0, end: 0, kick: 0, h: 0, low: 0.2, wide: 0, off: 0, cuts: 99, run: false, flash: 0, named: 0 };

  function init() {
    initArt();
    Sky.init();
    Water.init();
    Site.init();
    Hills.init();
    Air.init();
    Sea.init();
    Tags.init();
    Fleet.init();
    job = jobOf = next = null;
    if (world) {                     // after a lost context: everything again
      var k = world;
      world = null;
      begin(k.kind, k.R, k.bends, k.bridgesIn);
    } else {
      loadPlants(1);                 // most courses are in leaf: no waiting for the game's first word
    }
  }

  /* ---------------- which course ---------------- */

  function begin(kind, R, bends, bridges) {
    var c = new Course(kind, R, bends, bridges);
    c.bridgesIn = bridges;
    if (job) {
      job.return();                  // whatever it had made is let go of
    }
    job = null;
    jobOf = null;
    if (next && next !== world) {
      next.free();
    }
    var S = SITES[kind];
    var M = MOODS[S.mood];
    if (!world || SITES[world.kind].mood !== S.mood) {
      season = M.season;
      SE = M.late ? LATE : SEASONS[season];
      loadPlants(season);
    }
    c.signs = Signs.paint(R, SITES[kind].bridges && (bridges || []));
    next = c;
    if (!world) {
      world = c;
      setMood(M);
    }
  }

  function feed(s, evs) {
    var V = RaceView;
    V.m = s.m;
    V.R = s.R;
    var kind = s.m ? s.k : 'duel';
    var now = next || world;
    if (!now || now.kind !== kind || now.R !== s.R) {
      begin(kind, s.R, s.B, s.P);
    }
    if (V.st !== 2 && s.st === 2) {
      C.end = 0;
      C.flash = 1;
      Fleet.party(s.pl === 1);
    }
    if (s.id !== V.id) {
      V.id = s.id;
      C.cut = 1;                     // a new race: the lens is put at the start, not flown there
    }
    V.st = s.st;
    V.h = s.h;
    V.sprint = s.sp ? 1 : 0;
    V.place = s.pl || 0;
    V.card = s.f || 0;
    for (var i = 0; i < 8; i++) {
      lanes[i + 8] = clamp((s.w ? s.w[i] : 0) / (i < 4 ? 25 : 20), -1, 1);
    }
    Fleet.feed(s);
    if (s.m) {
      Pack.feed(s, evs);
    }
    V.said = s.b || null;
    V.mate = s.o || '';
  }


  /* ---------------- what is built when ---------------- */

  function pick(c, at) {
    var best = null;
    var bd = 1e9;
    for (var i = 0; i < c.reaches.length; i++) {
      var r = c.reaches[i];
      var a = c.s0 + i * LEN - at;
      if (r.built) {
        // (Not the ones about the start: the next race begins there, all at once.)
        if (c === world && (a > 1700 || a < -1500 && i * LEN > BEFORE + 600)) {
          drop(r);
        }
        continue;
      }
      var gap = a > 0 ? a : a > -LEN ? 0 : -a - LEN + 260;
      if (gap < 1050 && gap < bd) {
        bd = gap;
        best = r;
      }
    }
    return best;
  }
  /** Is all of it there that the lens could show now? */
  function whole(c, at) {
    if (!c.ground) {
      return false;
    }
    for (var i = 0; i < c.reaches.length; i++) {
      var a = c.s0 + i * LEN - at;
      if (!c.reaches[i].built && a < 620 && a > -LEN - 120) {
        return false;
      }
    }
    return true;
  }

  function work(at, budget) {
    var end = performance.now() + budget;
    do {
      var c = next || world;
      var where = c === world ? at : 0;
      if (!job) {
        jobOf = pick(c, where);
        if (jobOf) {
          job = Site.reach(c, jobOf);
        } else if (c.pale()) {
          job = Site.ground(c);
          jobOf = c;
        }
      }
      if (job && job.next().done) {
        job = null;
        jobOf = null;
      }
      if (next && whole(next, 0)) {
        if (world !== next) {
          world.free();
          world = next;
          setMood(MOODS[world.site.mood]);
          Sea.again();
          Fleet.again();
          C.cut = 1;
        }
        next = null;
      }
      if (!job && !pick(c, where) && !c.pale()) {
        return;
      }
    } while (performance.now() < end);
  }

  /* ---------------- the lens ---------------- */

  function wrap(a) { return a - Math.round(a / 6.283185) * 6.283185; }

  /** The crew the sprint panel names over the last 250 m: the next one ahead, or the one behind you when you lead. */
  function sprintCrew() {
    var B = Fleet.boats;
    var me = Fleet.me;
    if (RaceView.st !== 1 || RaceView.R - me.d.v > 250) {
      return null;
    }
    var up = null;
    var down = null;
    for (var i = 1; i < 4; i++) {
      var b = B[i];
      if (!b.on || b.flags & 8) {
        continue;
      }
      if (b.d.v >= me.d.v) {
        up = !up || b.d.v < up.d.v ? b : up;
      } else {
        down = !down || b.d.v > down.d.v ? b : down;
      }
    }
    return up ? (up.d.v - me.d.v < 40 ? up : null) : down && me.d.v - down.d.v < 30 ? down : null;
  }

  /** Which crew the picture is about: the nearest one, one ahead rather than one behind; not a new one every moment. */
  function rival(dt) {
    var B = Fleet.boats;
    var me = Fleet.me;
    var aimed = sprintCrew();
    C.held += dt;
    var best = null;
    var bs = 1e9;
    for (var i = 1; i < 4; i++) {
      var b = B[i];
      if (!b.on || (b.flags & 8 && RaceView.st === 1)) {
        continue;
      }
      var g = b.d.v - me.d.v;
      var k = (g > -1.5 ? Math.abs(g) : 6 - g * 1.25) + Math.abs(b.lat.v - me.lat.v) * 0.18 + (b.flags & 4 ? -4 : 0);
      if (b === C.who) {
        k -= 5;
      }
      if (b === aimed) {
        k -= 60;
      }
      if (k < bs) {
        bs = k;
        best = b;
      }
    }
    // The crew the sprint panel names is the one to see, and at once.
    C.named = aimed && best === aimed && best !== C.who ? C.named + dt : 0;
    if (best !== C.who && (C.held > 9 || C.named > 0.7 || !C.who || !C.who.on)) {
      C.who = best;
      C.held = 0;
    }
    return C.who;
  }

  function aim(dt, now) {
    var V = RaceView;
    if (V.m) {
      Pack.aim(dt, now, C);
      return;
    }
    var me = Fleet.me;
    var B = rival(dt);
    var hs = me.d.v - Crew.NOSE - (me.seats - 1) * Crew.STEP * 0.5;
    world.on(hs, me.lat.v, pt);
    world.on(hs + 30, 0, pt2);
    var h = pt[2] + wrap(pt2[2] - pt[2]) * 0.5;
    if (!C.set || C.cut) {
      C.h = h;
    }
    C.h += wrap(h - C.h) * ease(dt, 0.6);
    h = C.h;
    var want = 0.20;                 // how far round from straight up the course the lens looks
    var shift = 0;                   // and how far your boat stands from the middle of the picture
    var dist = 5.0 + (me.seats - 1) * 0.75;
    var high = 1.75;
    var gap = 0;
    var side = 1;
    if (B) {
      gap = B.d.v - me.d.v;
      side = B.lat.v >= me.lat.v ? 1 : -1;
    }
    var left = V.R - me.d.v;
    // Being chased for a while: move round ahead of the bow and look back. And no sooner back again than it has been worth it.
    var sprint = V.st === 1 && left < 250;
    var chased = B && V.st === 1 && gap < -3.5 && gap > -42 && left > 110 && me.d.v > 40;
    C.backFor = clamp(C.backFor + (chased ? (sprint ? dt * 6 : dt) : -dt * 1.6), 0, 7);
    if (!C.back && C.backFor > 5.5) {
      C.back = true;
    } else if (C.back && (C.backFor < 1.5 || left < 110)) {
      C.back = false;
    }
    // Over the line: on under the banner first, and only then round to look at you.
    C.run = V.st === 1 && left < 150 && !C.back || V.st === 2 && C.run && C.end < 3.1;
    if (V.st === 2) {
      C.end += dt;
      want = 0.5 + C.end * 0.05;
      shift = -0.30;
      dist += 1.6;
      high = 2.0;
    } else if (V.st === 0) {
      want = 0.24 * -side;
      dist += 0.5;
      high = 2.1;
      shift = 0.02 * side;
    } else if (B && C.back) {
      want = side * lerp(2.15, 2.72, smoothstep(-4, -22, gap));
      shift = 0.16;
      dist += 0.7;
      high = 1.7;
    } else if (B && gap > -12) {
      want = side * (lerp(1.02, 0.24, smoothstep(-2, 24, gap)) + 0.5 * smoothstep(-1.5, -7, gap));
      shift = 0.15;
    } else {
      want = 0.26 * side;
      shift = 0.10;
    }
    var low = 0.20;                  // how far under the middle of the picture you sit: the more, the more sky
    var fov = FOV;
    if (C.run) {
      // The finish: a wider lens from between the two of you, straight up the course, and tipped so that the banner hangs clear under the plates.
      fov = WIDE;
      var tan = Math.tan(WIDE / 2);
      var wide = Math.atan(tan * canvas.width / Math.max(1, canvas.height));
      var D = B ? Math.abs(B.lat.v - me.lat.v) : 0;
      var both = B && gap > -7 && gap < 34;
      var own = both ? lerp(0.42, 0.24, smoothstep(3, 20, gap)) : 0.14;
      var lean = 0;
      dist = 7.4 + (me.seats - 1) * 0.75;
      for (var n = 0; both && n < 4; n++) {
        var at = Math.atan2(D + Math.sin(lean - own) * dist, Math.max(0.5, gap + Math.cos(lean - own) * dist));
        dist = clamp(dist + (at - lean > wide * 0.84 ? 0.8 : 0), 0, (gap < 0 ? lerp(9, 7.4, clamp(-gap / 7, 0, 1)) : 11) + (me.seats - 1) * 0.75);
        lean = clamp(at - wide * 0.80, 0, 0.20);
      }
      want = side * (lean - own);
      shift = side * own;
      high = 2.3;
      var gate = Math.max(6, left + Crew.NOSE + dist);
      var dropTo = Math.atan((high - 0.62) / dist);
      low = clamp(Math.tan(dropTo + Math.atan((150 / 405.5 - 1) * tan + (GATE - high) / gate)) / tan, 0.30, 0.64);
    }
    // A boat between the lens and yours would fill the picture: go up over it.
    var cx = pt[0] - Math.sin(h + C.a) * dist;
    var cz = pt[1] + Math.cos(h + C.a) * dist;
    for (var i = 1; i < 4; i++) {
      var b = Fleet.boats[i];
      if (b.on) {
        var dx = b.x - cx;
        var dz = b.z - cz;
        var al = Math.sin(b.h) * dx - Math.cos(b.h) * dz;
        var ac = Math.cos(b.h) * dx + Math.sin(b.h) * dz;
        var q = Math.max(Math.abs(al) - 4.6, 0) + Math.max(Math.abs(ac) - 2.2, 0);
        high = Math.max(high, lerp(3.5, 0, clamp(q / 3.5, 0, 1)));
      }
    }
    // Over the last of the course there is no time to fly round: a move that would be a long one is a cut, and one cut is enough for a while.
    C.cuts += dt;
    C.off = Math.abs(wrap(want - C.a)) > 0.6 && (sprint || C.run) ? C.off + dt : 0;
    if (V.st === 1 && C.off > 0.2 && C.cuts > (C.off > 1.1 ? 2.5 : 7)) {
      C.cut = 1;
      C.cuts = 0;
    }
    if (!C.set || C.cut) {
      C.a = want;
      C.av = 0;
      C.wide = fov;
      C.yaw = C.run ? shift : 0;
      C.dist = dist;
      C.high = high;
      C.shift = shift;
      C.low = low;
      C.back = false;
      C.backFor = 0;
      C.set = true;
      C.cut = 0;
    }
    // One smooth move at a time: up to speed, across, and to rest.
    var e = wrap(want - C.a);
    var top = clamp(Math.abs(e) * 1.1, 0, sprint ? 1.2 : 0.75);
    var vw = Math.sign(e) * top;
    var acc = (sprint ? 1.6 : 0.8) * dt;
    C.av += clamp(vw - C.av, -acc, acc);
    C.wide += (fov - C.wide) * ease(dt, 1.3);
    C.a = wrap(C.a + C.av * dt);
    C.dist += (dist - C.dist) * ease(dt, 1.1);
    C.high += (high - C.high) * ease(dt, 0.9);
    C.shift += (shift - C.shift) * ease(dt, 1.4);
    C.low += (low - C.low) * ease(dt, 1.4);
    // The pull: the lens is left a little behind and catches up.
    C.kick += ((me.wet && me.v > 0.5 ? 1 : 0) - C.kick) * ease(dt, me.wet ? 0.22 : 0.5);
    var d = C.dist + 0.22 * C.kick;
    var a = h + C.a;
    cam.x = pt[0] - Math.sin(a) * d + 0.03 * Math.sin(now * 0.00071);
    cam.z = pt[1] + Math.cos(a) * d + 0.03 * Math.sin(now * 0.00083);
    cam.y = C.high + 0.05 * Math.sin(now * 0.0011) + 0.05 * C.kick;
    // Toward the other crew by part of the way between the two of you.
    var turn = 0;
    if (C.run) {
      turn = shift;
    } else if (B && V.st < 2) {
      dx = B.x - cam.x;
      dz = B.z - cam.z;
      turn = clamp(wrap(Math.atan2(dx, -dz) - a), -0.42, 0.42) * smoothstep(90, 30, Math.abs(gap)) * (V.st ? 1 : 0.4);
      turn = clamp(turn * 0.55, -C.shift * 1.3, C.shift * 1.3);
    } else if (V.st === 2) {
      turn = C.shift;
    }
    C.yaw += (turn - C.yaw) * ease(dt, 0.8);
    var yaw = a + C.yaw;
    var asp = canvas.width / Math.max(1, canvas.height);
    fov = C.wide * (1 - 0.018 * C.kick);
    cam.fov = fov;
    var drop = Math.atan2(cam.y - 0.62, d);
    var pitch = -drop + Math.atan(C.low * Math.tan(fov / 2));
    var cp = Math.cos(pitch);
    var sp = Math.sin(pitch);
    cam.yaw = yaw;
    cam.look = C.a + C.yaw;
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
    // Your sculler glances at the crew that matters, at the finish of a stroke.
    var look = 0;
    if (B && V.st === 1 && Math.abs(gap) < 30) {
      var q2 = Math.atan2((B.lat.v - me.lat.v), -(gap));          // from the way they face, toward their right hand
      look = clamp(-q2, -1.1, 1.1) * smoothstep(0.45, 0.8, me.p) * 0.8;
    }
    me.look += (look - me.look) * ease(dt, 0.16);
  }

  /* ---------------- every frame ---------------- */

  function step(dt, now) {
    var V = RaceView;
    if (!world) {
      return;
    }
    waited += dt;
    for (var i = 0; i < 8; i++) {
      lanes[i] += ((lanes[i + 8] || 0) - lanes[i]) * ease(dt, 1.6);
    }
    // Whoever wins, they are all on their feet for the last of it.
    V.joy += (Math.max(clamp(V.h, 0, 1), V.st === 1 && !V.m ? smoothstep(70, 30, V.R - Fleet.me.d.v) : 0, V.st === 2 && C.end < 7 ? 1 : 0) - V.joy) * ease(dt, 0.8);
    joyT = (joyT + dt) % 600;
    wind[0] = (wind[0] + dt * (1.1 + lum.wind * 0.5)) % (Math.PI * 2);
    wind[1] = (wind[1] + dt * 2.3) % (Math.PI * 2);
    work(Fleet.me.d.v, splashShown ? 26 : quality.level >= 2 ? 3.2 : 2.4);
    Fleet.move(dt);
    aim(dt, now);
    if (fogView.amount > 0) {
      fogView.top = fogView.level - cam.y;
      fogView.n[0] = (cam.x * 0.021 + now * 0.00003) % (Math.PI * 200);
      fogView.n[1] = (cam.z * 0.017 - now * 0.00002) % (Math.PI * 200);
      fogView.n[2] = ((cam.x + cam.z) * 0.011 + now * 0.00004) % (Math.PI * 200);
    }
    Sky.step(dt);
    Water.step(dt, 0.15);
    // Put down somewhere else, for another race: the hills must be round the new place in the same frame.
    Hills.step(cam.x, cam.z, 0, dt, splashShown && !Hills.ready() || Math.abs(cam.x - Hills.at.x) + Math.abs(cam.z - Hills.at.z) > 150);
    if (!world.ground) {
      return;
    }
    Sea.step(dt, cam.s, Math.cos(cam.look));
    Air.begin(dt);
    Fleet.lay(dt);
    if (V.m) {
      Pack.marks(dt);
    }
    sparkle();
    cameras(dt);
    Air.upload();
    tags();
  }

  /** Midges and seeds in the low sun. */
  function sparkle() {
    if (lum.low < 0.3 || season === 3) {
      return;
    }
    var g = lum.glow;
    for (var i = 0; i < 26; i++) {
      var t = Stage.seconds * 0.05 + i * 0.618;
      var x = ((i * 7.31 + Math.sin(t * 5 + i) * 1.4 - cam.x) % 26 + 52) % 26 - 13 + cam.fwd[0] * 12;
      var z = ((i * 3.97 + Math.cos(t * 4 + i) * 1.4 - cam.z) % 26 + 52) % 26 - 13 + cam.fwd[2] * 12;
      var y = 0.6 + (i * 0.37 % 1) * 2.4 + 0.3 * Math.sin(t * 9) - cam.y;
      var a = 0.5 + 0.5 * Math.sin(Stage.seconds * 1.3 + i * 2.4);
      Air.puff(true, x, y, z, 0.035, 0.035, FOLK.spark, g[0] * 255, g[1] * 255, g[2] * 220, 130 * a * a, 0);
    }
  }

  /** At the line: the lamp of the photo finish, and everybody on the banks with a camera. */
  function cameras(dt) {
    var V = RaceView;
    var left = V.R - Fleet.me.d.v;
    if (C.flash > 0.02) {
      var k = 150 * C.flash * C.flash;
      Air.puff(true, cam.fwd[0] * 1.2, cam.fwd[1] * 1.2, cam.fwd[2] * 1.2, 2.4, 1.6, FOLK.white, 255, 246, 226, k, 0);
      C.flash *= Math.exp(-dt / 0.16);
    }
    if (V.st === 0 || left > 45 || V.st === 2 && C.end > 5) {
      return;
    }
    for (var i = 0; i < 12; i++) {
      var q = Stage.seconds * 4.3 + i * 0.391;
      var n = Math.floor(q);
      var a = 1 - (q - n) * 3.4;
      if (a <= 0) {
        continue;
      }
      var sd = hash2(n, i) < 0.72 ? 1 : -1;
      world.spot(sd, V.R + 34 - 110 * hash2(i, n), sd > 0 ? 6.5 + 2.2 * hash2(n, i + 40) : 2.2, pt2);
      var r = 0.35 + 0.5 * hash2(i + 9, n);
      Air.puff(true, pt2[0] - cam.x, pt2[1] + 1.6 - cam.y, pt2[2] - cam.z, r, r, FOLK.spark, 255, 255, 255, 255 * a, 0);
    }
  }

  var scr = [0, 0, 0];
  /** Where a point (from the lens) is on the screen: x, y in pixels and how far off, or false. */
  function shown(x, y, z) {
    var vp = cam.vp;
    var w = vp[3] * x + vp[7] * y + vp[11] * z;
    if (w < 0.5) {
      return false;
    }
    scr[0] = ((vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w * 0.5 + 0.5) * window.innerWidth;
    scr[1] = (0.5 - (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w * 0.5) * window.innerHeight;
    scr[2] = w;
    return true;
  }

  var dtTag = 0;
  function tags() {
    var V = RaceView;
    var W = window.innerWidth;
    var H = window.innerHeight;
    Tags.begin();
    if (V.m) {
      Pack.tags(shown, scr);
      return;
    }
    if (V.st === 2 && V.card) {
      Tags.keep(0, 0, V.card === 2 ? 1190 : 812, H);
    }
    Tags.keep(0, 0, 424, 150);
    Tags.keep(420, 0, 1212, V.sprint ? 140 : 80);
    Tags.keep(1516, 0, W, 304);
    Tags.keep(0, H - 124, 450, H);
    var B = Fleet.boats;
    var i;
    // First the rowers themselves: no plate may lie on one.
    for (i = 0; i < 4; i++) {
      var b = B[i];
      b.px = -1;
      if (!b.on || !b.seen || b.gone > 220) {
        continue;
      }
      if (shown(b.x - cam.x, 0.55 - cam.y, b.z - cam.z)) {
        var px = scr[0];
        var py = scr[1];
        var k = H * 0.5 / Math.tan(cam.fov / 2) / scr[2];
        var w = Math.min(k * (i ? 1.6 : 0.7), 300);
        b.px = px;
        b.py = py;
        b.k = k;
        Tags.keep(px - w, py - k * 0.62, px + w, py + k * 0.4);
      }
    }
    for (i = 1; i < 4; i++) {
      b = B[i];
      if (C.run && V.st === 1 && b === C.who && b.name && (b.px === -1 || b.px < 0 || b.px > W) && b.d.v < Fleet.me.d.v) {
        // The crew you are holding off has dropped out of the picture: its name waits at the edge it left by.
        var lf = b.lat.v < Fleet.me.lat.v;
        Tags.set(i, lf ? '\u2039 ' + b.name : b.name + ' \u203a', b.col);
        Tags.put(i, lf ? 0 : W, H * 0.66, 0, 0, b.gone);
        continue;
      }
      if (b.px >= -200 && b.px !== -1 && b.px < W + 200 && b.name && !(V.st === 2 && V.card === 2)) {
        Tags.set(i, b.name, b.col);
        Tags.put(i, clamp(b.px, 40, W - 90), b.py - b.k * 0.66 - 8, b.px, b.py, b.gone);
        if (V.said && V.said[0] === i - 1 && V.said[1]) {
          Tags.set(4 + i - 1, '“' + V.said[1] + '”', b.col);
          Tags.put(4 + i - 1, clamp(b.px, 40, W - 90), b.py - b.k * 0.66 - 56, b.px, b.py, b.gone + 0.1);
        }
      }
    }
    if (V.mate && B[0].px > 0) {
      Tags.set(7, '“' + V.mate + '”', [52, 200, 182]);
      Tags.put(7, B[0].px, B[0].py - B[0].k * 0.75, B[0].px, B[0].py, 0);
    }
  }

  function ready() {
    if (texLeft > 0 && waited < 25) {
      return false;
    }
    return !!world && !next && whole(world, Fleet.me.d.v) && Hills.ready();
  }

  /* ---------------- drawing ---------------- */

  function frac(v) { return v - Math.floor(v); }

  function useGround(vp, flat) {
    var pr = R3.use(P.ground);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    gl.uniform1f(u.uFlat, flat);
    setLight(pr);
    gl.uniform4fv(u.uShade, lum.shade);
    gl.uniform3fv(u.uSunF, light.sunCol);
    gl.uniform1f(u.fShade, lum.shade[3]);
    var S = SE.snow;
    gl.uniform4f(u.uSnow, S, 0, 0, 0);
    gl.uniform3f(u.fRock, 0.52, 0.43, 0.33);
    gl.uniform3f(u.fGrav, 0.74, 0.64, 0.50);
    gl.uniform4f(u.fSn, 0.93, 0.95, 1.0, 0.9 * S);
    bindTex(1, Tex.mac, u.uMac);
    bindTex(2, Tex.shade, u.uCld);
    bindTex(0, Tex.det, u.uDetT);
    return pr;
  }
  function tiles(u, x, z, det) {
    gl.uniform1f(u.uDet, det);
    gl.uniform1f(u.fLump, det > 0.5 ? 0.85 : 0);
    gl.uniform4f(u.uTile, frac(x * det), frac(z * det), frac(x * 0.0113 + z * 0.0048), frac(x * -0.0048 + z * 0.0113));
  }

  /** Can any of the piece of bank about s be seen? Banks stand out to both sides, so the ball is a wide one. */
  function seenAt(s, rad) {
    world.on(s, 0, pt);
    var x = pt[0] - cam.x;
    var z = pt[1] - cam.z;
    return x * cam.fwd[0] + z * cam.fwd[2] > -rad && R3.sphereVisible(cam.planes, x, 6 - cam.y, z, rad);
  }

  var span = [0, 0, 0, 0];
  /** The pieces in view: first and last within `near` metres, first and last of all within `far`. */
  function pieces(near, far) {
    var n0 = 1e9;
    var n1 = -1;
    var f0 = 1e9;
    var f1 = -1;
    var N = world.n * STEP / BL;
    for (var i = 0; i < N; i++) {
      var s = world.s0 + (i + 0.5) * BL;
      var d = Math.abs(s - cam.s);
      if (d < far && seenAt(s, 125)) {
        f0 = Math.min(f0, i);
        f1 = Math.max(f1, i);
        if (d < near) {
          n0 = Math.min(n0, i);
          n1 = Math.max(n1, i);
        }
      }
    }
    span[0] = n0;
    span[1] = n1;
    span[2] = f0;
    span[3] = f1;
  }
  function run(list, a, b) {
    if (b < a) {
      return;
    }
    var from = list[a * 2];
    var n = list[b * 2] + list[b * 2 + 1] - from;
    if (n > 0) {
      drawIdx(from, n);
    }
  }

  function drawGround(vp, flat, near) {
    var pr = useGround(vp, flat);
    var u = pr.u;
    if (world.ground) {
      bindMesh(world.ground, 'ground');
      gl.uniform3f(u.uOff, -cam.x, -cam.y, -cam.z);
      world.on(cam.s, 0, pt);
      gl.uniform2f(u.uAlong, Math.sin(pt[2]), -Math.cos(pt[2]));
      tiles(u, 0, 0, 0.19);
      if (near) {
        pieces(near, 1000);
        run(world.lists[0], span[0], span[1]);
        // The far part lies ahead of the near one, or behind it, or both.
        if (span[1] < 0) {
          run(world.lists[1], span[2], span[3]);
        } else {
          run(world.lists[1], span[2], span[0] - 1);
          run(world.lists[1], span[1] + 1, span[3]);
        }
      } else {
        pieces(0, 260);
        run(world.lists[1], span[2], span[3]);
      }
    }
    gl.uniform3f(u.uOff, Hills.at.x - cam.x, -cam.y, Hills.at.z - cam.z);
    tiles(u, Hills.at.x, Hills.at.z, 0.031);
    gl.uniform2f(u.uAlong, 0, 0);
    // The far hills keep a haze of their own, a little darker than the air behind them (see river.js).
    var lid = 1 - 0.30 * smoothstep(0.30, 0.95, lum.cover);
    for (var k = 0; k < 3; k++) {
      ridge[k] = lerp(lum.fogA[k], lum.fogB[k], 0.40) * HAZE[k] * lid;
    }
    gl.uniform3fv(u.uFogB, ridge);
    for (k = 0; k < 3; k++) {
      ridge[k] = lum.fogA[k] * lid;
    }
    gl.uniform3fv(u.uFogA, ridge);
    Hills.draw(pr, cam.yaw, cam.half);
  }
  var ridge = [0, 0, 0];
  var HAZE = [0.84, 0.92, 1.0];

  /** One kind of thing on every length of bank in view: whole close by, only the big ones further on. */
  function banks(pr, key, kind, near, far) {
    for (var i = 0; i < world.reaches.length; i++) {
      var r = world.reaches[i];
      var m = r[key];
      if (!r.built || !m) {
        continue;
      }
      var a = world.s0 + i * LEN;
      if (a > cam.s + far || a + LEN < cam.s - far) {
        continue;
      }
      var f0 = 99;
      var f1 = -1;
      var n0 = 99;
      var n1 = -1;
      for (var b = 0; b < NB; b++) {
        var d = Math.abs(a + (b + 0.5) * BL - cam.s);
        if (d < far && seenAt(a + (b + 0.5) * BL, 125)) {
          f0 = Math.min(f0, b);
          f1 = b;
          if (d < near) {
            n0 = Math.min(n0, b);
            n1 = b;
          }
        }
      }
      if (f1 < 0) {
        continue;
      }
      bindMesh(m, kind);
      gl.uniform3f(pr.u.uOff, r.ox - cam.x, -cam.y, r.oz - cam.z);
      if (n1 < 0) {
        run(m.far, f0, f1);
      } else {
        run(m.near, n0, n1);
        run(m.far, f0, n0 - 1);
        run(m.far, n1 + 1, f1);
      }
    }
  }

  function drawPlants(vp, flat, near, far, seen) {
    var pr = R3.use(P.plant);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    gl.uniform1f(u.uFlat, flat);
    setLight(pr);
    gl.uniform4f(u.uWind, wind[0], wind[1], 0.05 * (0.5 + lum.wind), 0);
    gl.uniform1f(u.uSeen, seen);
    gl.uniform3fv(u.uBack, lum.wsky);
    bindTex(0, Tex.plants, u.uTex);
    banks(pr, 'plants', 'plant', near, far);
  }
  function drawFolk(vp, flat, far) {
    var pr = R3.use(P.folk);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    gl.uniform1f(u.uFlat, flat);
    setLight(pr);
    gl.uniform4f(u.uJoy, RaceView.joy, joyT, 0, 0);
    gl.uniform1f(u.uCut, 0.4);
    bindTex(0, Tex.folk, u.uTex);
    banks(pr, 'folk', 'solid', 0, far);
  }

  function mirrorScene(vp, vps) {
    var flat = 0.02 - cam.y;
    gl.disable(gl.CULL_FACE);
    gl.enable(gl.DEPTH_TEST);
    gl.depthFunc(gl.LEQUAL);
    var low = quality.level < 2;
    drawGround(vp, flat, 0);
    banks(useSolid(vp, flat, Tex.props), 'solid', 'solid', 0, (low ? 160 : 260) * (world.site.glass || 1));
    if (world.site.bridges) {
      banks(useSolid(vp, flat, world.signs), 'sign', 'solid', 0, 200);
    }
    // At every level: without its people the stand is a brown slab of benches in the water.
    drawFolk(vp, flat, low ? 140 : 200);
    drawPlants(vp, flat, 0, low ? 170 : 300, 0.75);
    Fleet.drawMirror(vp, flat);
    Sky.draw(vps);
    Sky.drawClouds(vps, true);
  }

  function render() {
    var vp = cam.vp;
    Sky.lay();
    Water.mirror(vp, -cam.y, mirrorScene);
    Picture.beginWorld();
    gl.clear(gl.DEPTH_BUFFER_BIT);
    gl.enable(gl.DEPTH_TEST);
    gl.depthFunc(gl.LEQUAL);
    gl.depthMask(true);
    gl.disable(gl.BLEND);
    gl.disable(gl.CULL_FACE);
    var none = -1e6;
    drawGround(vp, none, 40 + 110 * lodBias);
    banks(useSolid(vp, none, Tex.props), 'solid', 'solid', 0, world.site.far || 800);
    banks(useSolid(vp, none, world.signs), 'sign', 'solid', 0, 560);
    Fleet.draw(vp);
    drawFolk(vp, none, 620);
    Sea.draw(vp);
    drawPlants(vp, none, 40 + 110 * lodBias, 720, lodBias < 0.6 ? 0.72 : 1);
    Sky.draw(vp);
    Sky.drawClouds(vp, false);
    gl.enable(gl.BLEND);
    gl.depthMask(false);
    gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
    Water.drawPatches(vp);
    Fleet.drawGhosts(vp);
    gl.enable(gl.BLEND);
    gl.depthMask(false);
    Air.draw(vp);
    gl.depthMask(true);
    gl.disable(gl.BLEND);
    Picture.endWorld();
    Fleet.closeUp(vp);
    Tags.draw(1 / 60);
  }

  function progress() { return texLeft > 0 ? 'Painting the banks' : 'Laying out the course'; }

  return { init: init, feed: feed, step: step, ready: ready, render: render, progress: progress, level: 'race.level', lens: C,
    note: function () { return 'cam=' + (C.a * 57.3).toFixed(0) + ' who=' + (C.who ? C.who.i : '-') + (C.back ? ' back' : ''); } };
})();
