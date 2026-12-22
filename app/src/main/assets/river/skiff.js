'use strict';

/**
 * Your own boat: the bow of a varnished skiff and two oars that do what you do. It is drawn last, at the
 * screen's own sharpness, in its own frame: x to the right, y up from the water, z ahead of the seat.
 */
var Skiff = (function () {
  var D = null;                      // the hull, built once
  var O = new Dyn(1400, 5000);       // the oars, every frame
  var vpB = new Float32Array(16);
  var fwd = [0, 0, -1];
  var up = [0, 1, 0];
  var t = 0;
  var puddles = [];
  var dripT = 0;
  var wasQ = 0;
  var eff = 1;
  var CLIMB = 1.3;
  var climb = 0;
  var shake = 0;
  var blade = [{ x: 0, y: 0, z: 0, wx: 0, wz: 0 }, { x: 0, y: 0, z: 0, wx: 0, wz: 0 }];
  var LOCK_X = 1.02;
  var LOCK_Y = 0.80;
  var LOCK_Z = 3.45;
  var OUT = 2.70;
  var IN = 1.05;
  var Z0 = 1.9;                      // the sheer begins to rise here
  var ZB = 0.9;                      // the hull is built from here: under the seat, for when the bow goes up
  var TIP = 6.1;                     // to the stem

  function init() {
    D = null;
    O.lost();
    for (var i = 0; i < 6; i++) {
      puddles[i] = { x: 0, y: 0, z: 0, age: 99, k: 1 };
    }
  }

  function half(z) {
    var u = clamp((z - 1.2) / (TIP - 1.2), 0, 1);
    return 1.06 * Math.pow(1 - Math.pow(u, 2.15), 0.78) + 0.012;
  }
  function sheer(z) {
    var u = clamp((z - Z0) / (TIP - Z0), 0, 1);
    return 0.60 + 0.30 * u * u;
  }

  /** The hull, once: planking, ribs, gunwales, a thwart, the foredeck with its rope and lamp. */
  function build() {
    var d = new Dyn(5200, 16000);
    d.begin();
    d.pin(0, 0, 0, 0, 0);
    var PL = THINGS.plank;
    var N = 14;
    var i;
    var s;
    var m = d.m;
    // Inside planking: three strakes a side, each lapping the next, darker as it goes down.
    for (s = -1; s <= 1; s += 2) {
      for (var k = 0; k < 3; k++) {
        for (i = 0; i < N; i++) {
          var za = lerp(ZB, TIP - 0.05, i / N);
          var zb = lerp(ZB, TIP - 0.05, (i + 1) / N);
          var A = side(za, k);
          var ax = A[0], ay = A[1], ax2 = A[2], ay2 = A[3];
          A = side(zb, k);
          var bx = A[0], by = A[1], bx2 = A[2], by2 = A[3];
          var q = [226, 188, 148][k];
          var u0 = PL[0] + (PL[2] - PL[0]) * (i / N * 1.0);
          var u1 = PL[0] + (PL[2] - PL[0]) * ((i + 1) / N * 1.0);
          var v0 = PL[1] + (PL[3] - PL[1]) * (k * 0.25 + 0.02);
          var v1 = v0 + (PL[3] - PL[1]) * 0.23;
          strip(d, s * ax, ay, za, s * bx, by, zb, s * bx2, by2, zb, s * ax2, ay2, za, -s, 0.55, -0.15, q * 1.10, q * 0.96, q * 0.80, 0.72, u0, u1, v0, v1);
        }
      }
      // Gunwale: a rail of pale ash, its inner edge in shadow, a dark rubbing strake outside.
      for (i = 0; i < N; i++) {
        za = lerp(ZB, TIP, i / N);
        zb = lerp(ZB, TIP, (i + 1) / N);
        var ha = half(za);
        var hb = half(zb);
        var ya = sheer(za);
        var yb = sheer(zb);
        u0 = PL[0] + (PL[2] - PL[0]) * (i % 4) / 4;
        u1 = u0 + (PL[2] - PL[0]) / 4;
        strip(d, s * (ha - 0.075), ya + 0.02, za, s * (hb - 0.075), yb + 0.02, zb, s * (hb + 0.03), yb + 0.025, zb, s * (ha + 0.03), ya + 0.025, za, s * 0.12, 1, 0, 255, 226, 178, 1, u0, u1, PL[1] + 0.012, PL[1] + 0.05);
        strip(d, s * (ha - 0.075), ya - 0.06, za, s * (hb - 0.075), yb - 0.06, zb, s * (hb - 0.075), yb + 0.02, zb, s * (ha - 0.075), ya + 0.02, za, -s, 0.2, 0, 190, 150, 108, 0.8, u0, u1, PL[1] + 0.012, PL[1] + 0.05);
        strip(d, s * (ha + 0.03), ya + 0.025, za, s * (hb + 0.03), yb + 0.025, zb, s * (hb + 0.045), yb - 0.10, zb, s * (ha + 0.045), ya - 0.10, za, s, 0.15, 0.1, 150, 84, 46, 0.9, u0, u1, PL[1] + 0.05, PL[1] + 0.09);
        // The outside, down to the water.
        strip(d, s * (ha + 0.03), ya - 0.10, za, s * (hb + 0.03), yb - 0.10, zb, s * hb * 0.80, -0.04, zb, s * ha * 0.80, -0.04, za, s, -0.1, 0.25, 206, 142, 86, 0.55, u0, u1, PL[1] + 0.02, PL[3] - 0.01);
      }
      // Ribs.
      for (i = 0; i < 11; i++) {
        var z = 1.04 + i * 0.37;
        if (z > 4.55) {
          break;
        }
        var P0 = side(z, 0);
        var p1x = P0[2];
        var p1y = P0[3];
        var p0x = P0[0];
        var p0y = P0[1];
        P0 = side(z, 1);
        var p2x = P0[2];
        var p2y = P0[3];
        P0 = side(z, 2);
        d.tube(s * (p0x - 0.02), p0y, z, s * (p1x - 0.02), p1y, z, 0.026, 0.026, 5, 232, 184, 122);
        d.tube(s * (p1x - 0.02), p1y, z, s * (p2x - 0.02), p2y, z, 0.026, 0.026, 5, 198, 154, 102);
        d.tube(s * (p2x - 0.02), p2y, z, s * (P0[2] - 0.02), P0[3], z, 0.026, 0.026, 5, 156, 120, 80);
      }
    }
    // Floorboards.
    for (k = -3; k <= 3; k++) {
      var x0 = k * 0.135;
      strip(d, x0 - 0.06, 0.14, ZB, x0 - 0.06, 0.155, 4.7, x0 + 0.06, 0.155, 4.7, x0 + 0.06, 0.14, ZB, 0, 1, 0, 176, 142, 104, 0.62, PL[0], PL[2], PL[1] + 0.01 + 0.03 * ((k + 3) % 4), PL[1] + 0.035 + 0.03 * ((k + 3) % 4));
    }
    strip(d, -1.0, 0.10, ZB, -0.5, 0.10, 4.8, 0.5, 0.10, 4.8, 1.0, 0.10, ZB, 0, 1, 0, 70, 52, 38, 0.6, PL[0], PL[2], PL[1], PL[3]);
    // A thwart across, on its knees.
    z = 3.42;
    var w = half(z) - 0.05;
    for (k = 0; k < 2; k++) {
      strip(d, -w, 0.46, z - 0.15 + k * 0.153, w, 0.46, z - 0.15 + k * 0.153, w, 0.46, z - 0.003 + k * 0.153, -w, 0.46, z - 0.003 + k * 0.153, 0, 1, 0, 255, 220, 168, 1, PL[0], PL[2], PL[1] + (PL[3] - PL[1]) * (0.27 + 0.25 * k), PL[1] + (PL[3] - PL[1]) * (0.48 + 0.25 * k));
    }
    strip(d, -w, 0.46, z - 0.15, w, 0.46, z - 0.15, w, 0.40, z - 0.15, -w, 0.40, z - 0.15, 0, 0, -1, 176, 126, 80, 0.8, PL[0], PL[2], PL[1] + 0.02, PL[1] + 0.05);
    // The foredeck: planks let into a coaming, a king plank down the middle.
    var DZ = 4.62;
    for (k = 0; k < 8; k++) {
      var f0 = k / 4 - 1;
      var f1 = (k + 1) / 4 - 1;
      for (i = 0; i < 6; i++) {
        za = lerp(DZ, TIP - 0.10, i / 6);
        zb = lerp(DZ, TIP - 0.10, (i + 1) / 6);
        ha = Math.max(0.02, half(za) - 0.07);
        hb = Math.max(0.02, half(zb) - 0.07);
        ya = sheer(za) + 0.012;
        yb = sheer(zb) + 0.012;
        var c0 = 0.05 * (1 - f0 * f0);
        var c1 = 0.05 * (1 - f1 * f1);
        var tone = k & 1 ? 0.96 : 1.06;
        strip(d, f0 * ha, ya + c0, za, f0 * hb, yb + c0, zb, f1 * hb, yb + c1, zb, f1 * ha, ya + c1, za, (f0 + f1) * 0.18, 1, -0.06, 236 * tone, 172 * tone, 104 * tone, 1, PL[0] + (PL[2] - PL[0]) * i / 6, PL[0] + (PL[2] - PL[0]) * (i + 1) / 6, PL[1] + (PL[3] - PL[1]) * ((k % 4) * 0.25 + 0.02), PL[1] + (PL[3] - PL[1]) * ((k % 4) * 0.25 + 0.23));
      }
    }
    for (i = 0; i < 6; i++) {
      za = lerp(DZ, TIP - 0.10, i / 6);
      zb = lerp(DZ, TIP - 0.10, (i + 1) / 6);
      strip(d, -0.035, sheer(za) + 0.075, za, -0.035, sheer(zb) + 0.075, zb, 0.035, sheer(zb) + 0.075, zb, 0.035, sheer(za) + 0.075, za, 0, 1, 0, 150, 84, 46, 1, PL[0], PL[2], PL[1] + 0.02, PL[1] + 0.05);
    }
    // The coaming's edge and the dark under the deck.
    ha = half(DZ) - 0.07;
    ya = sheer(DZ);
    d.tube(-ha, ya + 0.01, DZ, 0, ya + 0.075, DZ - 0.03, 0.036, 0.036, 6, 246, 206, 150);
    d.tube(0, ya + 0.075, DZ - 0.03, ha, ya + 0.01, DZ, 0.036, 0.036, 6, 246, 206, 150);
    strip(d, -ha, ya, DZ + 0.03, ha, ya, DZ + 0.03, ha * 0.6, 0.12, DZ + 0.1, -ha * 0.6, 0.12, DZ + 0.1, 0, 0, -1, 40, 28, 20, 0.7, PL[0], PL[2], PL[1], PL[3]);
    // The stem, a brass ring, a cleat, and a coil of rope with its end led forward.
    d.tube(0, 0.1, TIP + 0.02, 0, sheer(TIP) + 0.13, TIP + 0.06, 0.05, 0.045, 6, 170, 98, 54);
    d.ball(0, sheer(TIP) + 0.14, TIP + 0.06, 0.055, 0.05, 0.055, 232, 186, 92);
    d.tube(-0.10, sheer(5.35) + 0.12, 5.35, 0.10, sheer(5.35) + 0.12, 5.35, 0.018, 0.018, 5, 236, 190, 96);
    d.tube(0, sheer(5.35) + 0.05, 5.35, 0, sheer(5.35) + 0.12, 5.35, 0.026, 0.022, 5, 236, 190, 96);
    var RP = THINGS.rope;
    for (k = 0; k < 4; k++) {
      var R = 0.235 - k * 0.045 + (k === 3 ? 0.045 : 0);
      var hy = sheer(4.98) + 0.075 + (k === 3 ? 0.05 : 0);
      for (i = 0; i < 16; i++) {
        var a0 = i / 16 * Math.PI * 2;
        var a1 = (i + 1) / 16 * Math.PI * 2;
        d.tube(0.24 + Math.cos(a0) * R, hy, 4.97 + Math.sin(a0) * R, 0.24 + Math.cos(a1) * R, hy, 4.97 + Math.sin(a1) * R, 0.026, 0.026, 6, 250, 236, 206, RP);
      }
    }
    var px = 0.24;
    var pz = 5.2;
    for (i = 1; i <= 5; i++) {
      var nx = lerp(0.24, 0.02, i / 5) + 0.05 * Math.sin(i * 1.8);
      var nz = lerp(5.2, 5.38, i / 5);
      d.tube(px, sheer(5.2) + 0.085, pz, nx, sheer(5.3) + 0.085, nz, 0.022, 0.022, 5, 250, 236, 206, RP);
      px = nx;
      pz = nz;
    }
    // Brass rowlocks.
    for (s = -1; s <= 1; s += 2) {
      var lx = s * (half(LOCK_Z) - 0.02);
      var ly = sheer(LOCK_Z);
      d.tube(lx, ly, LOCK_Z, lx, ly + 0.09, LOCK_Z, 0.03, 0.024, 6, 226, 180, 88);
      for (i = 0; i < 6; i++) {
        a0 = Math.PI * (1.08 + 0.84 * 0) + (i / 6) * Math.PI * 1.1;
        a1 = Math.PI * 1.08 + ((i + 1) / 6) * Math.PI * 1.1;
        a0 = Math.PI * 1.08 + (i / 6) * Math.PI * 1.1;
        d.tube(lx, ly + 0.17 + Math.sin(a0) * 0.075, LOCK_Z + Math.cos(a0) * 0.075, lx, ly + 0.17 + Math.sin(a1) * 0.075, LOCK_Z + Math.cos(a1) * 0.075, 0.016, 0.016, 5, 236, 192, 100);
      }
    }
    // A small brass lantern on the deck, for the night.
    var LX = -0.24;
    var LZ = 5.0;
    var b = sheer(LZ) + 0.055;
    d.tube(LX, b, LZ, LX, b + 0.04, LZ, 0.085, 0.075, 8, 222, 176, 88);
    d.tube(LX, b + 0.21, LZ, LX, b + 0.28, LZ, 0.085, 0.03, 8, 222, 176, 88);
    for (i = 0; i < 4; i++) {
      a0 = i / 4 * Math.PI * 2 + 0.7;
      d.tube(LX + Math.cos(a0) * 0.066, b + 0.03, LZ + Math.sin(a0) * 0.066, LX + Math.cos(a0) * 0.066, b + 0.22, LZ + Math.sin(a0) * 0.066, 0.008, 0.008, 4, 222, 176, 88);
    }
    d.pin(LX, b + 0.04, LZ, 0, 0);
    // (the frame's z runs up the screen: at() is camera-relative, so undo its turn below)
    d.pin(0, 0, 0, 0, 0);
    d.box(LX, b + 0.04, LZ, 0.075, 0.17, 0.075, 255, 214, 140, 60);
    d.upload();
    d.m = { ni: m.ni };
    lamp = [LX, b + 0.12, LZ];
    return d;
  }
  var lamp = [0, 1, 5];

  var sideOut = [0, 0, 0, 0];
  /** One strake of the inside at z: its upper edge x, y and lower edge x, y. */
  function side(z, k) {
    var h = half(z) - 0.03;
    var y = sheer(z);
    var f = [[1, 1], [0.93, 0.70], [0.80, 0.42], [0.56, 0.16]];
    var lap = k ? 0.018 : 0;
    var lo = 0.14 + 0.35 * Math.pow(clamp((z - 3.2) / 2.8, 0, 1), 2);
    sideOut[0] = h * f[k][0] - lap;
    sideOut[1] = lerp(lo, y, (f[k][1] - 0.16) / 0.84);
    sideOut[2] = h * f[k + 1][0] + 0.004;
    sideOut[3] = lerp(lo, y, (f[k + 1][1] - 0.16) / 0.84);
    return sideOut;
  }

  /** A quad with its own piece of the picture and a darker far edge (ao). */
  function strip(d, ax, ay, az, bx, by, bz, cx, cy, cz, ex, ey, ez, nx, ny, nz, r, g, b, ao, u0, u1, v0, v1) {
    var m = d.m;
    if (!m.room(4, 6)) {
      return;
    }
    r = Math.min(255, r);
    g = Math.min(255, g);
    b = Math.min(255, b);
    var q = d.v(ax, ay, az, nx, ny, nz, r, g, b, 255, u0, v0);
    d.v(bx, by, bz, nx, ny, nz, r, g, b, 255, u1, v0);
    d.v(cx, cy, cz, nx, ny, nz, r * ao, g * ao, b * ao, 255, u1, v1);
    d.v(ex, ey, ez, nx, ny, nz, r * ao, g * ao, b * ao, 255, u0, v1);
    m.quad(q, q + 1, q + 2, q + 3);
  }

  /* ---------------- the stroke ---------------- */

  function event(e) {
    if (e[0] === 'catch') {
      eff = e[1] || 1;
      for (var i = 0; i < 2; i++) {
        Life.splash(blade[i].wx, cam.level, blade[i].wz, Math.round(5 + 7 * eff), 1.5 + 1.3 * eff, 0.35, 0.030);
      }
    } else if (e[0] === 'finish') {
      for (i = 0; i < 2; i++) {
        var p = puddles[0];
        for (var k = 1; k < puddles.length; k++) {
          if (puddles[k].age > p.age) {
            p = puddles[k];
          }
        }
        p.x = blade[i].wx;
        p.z = blade[i].wz;
        p.y = cam.level;
        p.age = 0;
        p.k = eff;
        Life.splash(blade[i].wx, cam.level, blade[i].wz, Math.round(3 + 4 * eff), 1.2 + 0.7 * eff, 0.3, 0.026);
      }
    } else if (e[0] === 'hit') {
      shake = 1;
      var fx = Math.sin(cam.yaw);
      var fz = -Math.cos(cam.yaw);
      // On the side the rock is.
      var at = Chain.here();
      var sd = at && at.rocks && at.rocks[e[1]] !== undefined && at.rocks[e[1]] * G.d < cam.lat ? -1 : 1;
      for (i = 0; i < 3; i++) {
        var fo = 5.4 - i * 1.0;
        var si = sd * (0.35 + i * 0.42);
        Life.burst(cam.x + fx * fo - fz * si, cam.level, cam.z + fz * fo + fx * si, fx * 0.3 - fz * sd * 0.8, fz * 0.3 + fx * sd * 0.8, 26, 6.8 - i * 0.8);
      }
    } else if (e[0] === 'over') {
      climb = CLIMB;
    }
  }

  var ROUGH = [0, 0, 0];
  var bow0 = 0;
  var spit = 0;

  function step(dt) {
    t += dt;
    if (climb > 0) {
      // Up the face of the weir: the bow throws the fall aside, less and less as it comes level.
      climb -= dt;
      var sy0 = Math.sin(cam.yaw);
      var cy0 = Math.cos(cam.yaw);
      for (var n = -1; n <= 1; n += 2) {
        Life.sheet(cam.x + sy0 * 5.0 + cy0 * n * 0.75, cam.level, cam.z - cy0 * 5.0 + sy0 * n * 0.75, cy0 * n, sy0 * n, sy0, -cy0, clamp(climb / CLIMB, 0, 1) * dt, clamp(F.a.rate * G.d, 0, 20));
      }
    }
    // White water breaks on the bow, and more of it when the bow comes down.
    var fo0 = Chain.walk(cam.reach, cam.s + G.d * 5.0);
    var foam = fo0.r.rough(clamp(fo0.s, 0, SEG), cam.lat, ROUGH)[1];
    var slap = clamp((bow0 - cam.bow) / Math.max(dt, 0.005) * 3, 0, 1.6);
    bow0 = cam.bow;
    if (foam > 0.12) {
      var go = clamp((F.a.rate * G.d + G.w * (G.d > 0 ? 1 : -1)) / 4, 0.3, 1.5);
      spit += dt * foam * go * (16 + 90 * slap);
      while (spit > 1) {
        spit -= 1;
        var sd0 = Math.random() < 0.5 ? -1 : 1;
        var ax0 = Math.sin(cam.yaw);
        var az0 = -Math.cos(cam.yaw);
        var up0 = Math.random();
        var big = Math.random() < 0.35;
        Life.spawn(cam.x + ax0 * (5.2 - up0) - az0 * sd0 * 0.4, cam.level + 0.25, cam.z + az0 * (5.2 - up0) + ax0 * sd0 * 0.4, -az0 * sd0 * (1 + 1.6 * up0) + ax0 * 1.4, 1.3 + 2.4 * Math.random(), ax0 * sd0 * (1 + 1.6 * up0) + az0 * 1.4,
          0.35 + 0.35 * Math.random(), big ? 0.22 + 0.16 * Math.random() : 0.03 + 0.05 * Math.random(), big ? 2 : 4);
      }
    }
    if (!D) {
      D = build();
    }
    shake *= Math.exp(-dt * 5);
    var p = clamp(F.p.v, 0, 1);
    var lift = clamp(F.f.v, 0, 1);
    var sq = clamp(F.s.v, 0, 1);
    var ang = lerp(1.02, 0.24, p);               // from well up toward the bow to just short of square across, where the lens would lose it
    var ca = Math.cos(ang);
    var sa = Math.sin(ang);
    var sy = Math.sin(cam.yaw);
    var cy = Math.cos(cam.yaw);
    var by = lerp(-0.07, 0.50, lift);
    var back = 0.30 * F.c.v;                     // the lens lunges ahead of the boat on the drive
    O.begin();
    O.pin(0, 0, 0, 0, 0);
    for (var i = 0; i < 2; i++) {
      var s = i ? 1 : -1;
      var lx = s * (half(LOCK_Z) - 0.02);
      var ly = sheer(LOCK_Z) + 0.17;
      var ex = lx + s * OUT * ca;
      var ez = LOCK_Z + OUT * sa;
      var k = (by - ly) / OUT;
      var hx = lx - s * IN * ca;
      var hz = LOCK_Z - IN * sa;
      var hy = ly - k * IN;
      var B = blade[i];
      B.x = ex + s * 0.28 * ca;
      B.z = ez + 0.28 * sa;
      B.y = by;
      B.wx = cam.x + B.x * cy + (B.z - back) * sy;
      B.wz = cam.z + B.x * sy - (B.z - back) * cy;
      // Loom, leather at the lock, grip.
      O.tube(hx, hy, hz, ex, by, ez, 0.036, 0.028, 7, 255, 196, 124);
      O.tube(lerp(hx, ex, 0.235), lerp(hy, by, 0.235), lerp(hz, ez, 0.235), lerp(hx, ex, 0.32), lerp(hy, by, 0.32), lerp(hz, ez, 0.32), 0.043, 0.042, 7, 122, 70, 40);
      O.tube(hx, hy, hz, lerp(hx, ex, 0.055), lerp(hy, by, 0.055), lerp(hz, ez, 0.055), 0.036, 0.036, 7, 62, 48, 40);
      // The blade: square to the pull in the water, all but flat on its way back. It rolls so that its hollow face goes
      // from looking aft to looking up, which is how a hand feathers it, and so that face is never edge on to the rower.
      paddle(ex, by, ez, s * ca, k, sa, s, lerp(0.26, Math.PI / 2, sq));
      var foam = !G.q || lift > 0.4 ? 0 : 1;
      if (foam) {
        // The swirl behind the blade while it is pulling.
        Water.patch(B.wx - cam.x, cam.level - cam.y + 0.04, B.wz - cam.z, 0.62 + 0.25 * eff, 0, 0, 0.50 + 0.20 * eff, 0, 0.46 + 0.14 * eff, 0.75, 0, t * 0.9 + i);
      }
      if (lift > 0.45 && !G.q) {
        dripT += dt * 13;
        while (dripT > 1) {
          dripT -= 1;
          var f = Math.random();
          Life.spawn(B.wx + (Math.random() - 0.5) * 0.4, cam.level + by, B.wz + (Math.random() - 0.5) * 0.4, 0, -0.2, 0, 0.6, 0.016 + 0.01 * f, 0);
        }
      }
    }
    O.upload();
    // What the blades leave behind goes down with the river.
    var rx = -Math.sin(cam.river) * G.d * G.w;
    var rz = Math.cos(cam.river) * G.d * G.w;
    for (i = 0; i < puddles.length; i++) {
      var P0 = puddles[i];
      if (P0.age > 4.2) {
        continue;
      }
      P0.age += dt;
      P0.x += rx * dt;
      P0.z += rz * dt;
      var R = 0.55 + 0.34 * P0.age;
      var al = Math.pow(1 - clamp(P0.age / 4.2, 0, 1), 1.2);
      Water.patch(P0.x - cam.x, P0.y - cam.y + 0.03, P0.z - cam.z, R, 0, 0, R, 2, 0.80 * al + 0.1, al * 0.55, 0, i);
      Water.patch(P0.x - cam.x, P0.y - cam.y + 0.035, P0.z - cam.z, R * 0.7, 0, 0, R * 0.7, 0, 0.58 * al * Math.min(1.2, P0.k), al, 0, i + P0.age * 0.5);
    }
    // The bow wave: two white moustaches that open with the speed.
    var v = clamp((G.u + G.cv * 0.8) / 4.2, 0, 1.3);
    if (v > 0.15) {
      for (var sd = -1; sd <= 1; sd += 2) {
        var cx = sd * (0.85 + 0.35 * v);
        var cz = 4.5 - back;
        // Along the hull, leaning out behind.
        var lx2 = sd * 0.62;
        var lz2 = -1.7;
        Water.patch(cx * cy + cz * sy, cam.level - cam.y + 0.05, cx * sy - cz * cy, 0.36 * cy, 0.36 * sy, lx2 * cy + lz2 * sy, lx2 * sy - lz2 * cy, 3, 0.26 + 0.24 * v, Math.min(0.8, v), 0, Water.run() * 0.2 + F.a.v * 0.3);
      }
      if (Math.random() < dt * 16 * v * v) {
        sd = Math.random() < 0.5 ? -1 : 1;
        Life.spawn(cam.x + (sd * 0.35) * cy + (TIP - 0.4 - back) * sy, cam.level + 0.1, cam.z + (sd * 0.35) * sy - (TIP - 0.4 - back) * cy, sd * cy * 1.2 + sy, 0.8 + 1.4 * v * Math.random(), sd * sy * 1.2 - cy, 0.6, 0.022 + 0.02 * Math.random(), 0);
      }
    }
  }

  var BL = [0, 0.055, 0.16, 0.150, 0.46, 0.182, 0.74, 0.180, 0.86, 0.140];     // along the blade, half its width
  /** One blade from its neck at (x, y, z) out along (dx, dy, dz), rolled by a: hollow, with an edge you can see. */
  function paddle(x, y, z, dx, dy, dz, s, a) {
    var m = O.m;
    if (!m.room(30, 72)) {
      return;
    }
    var C = THINGS.blade;
    var W = THINGS.white;
    // Across the blade, and out of its hollow face.
    var wx = -s * dz * Math.cos(a);
    var wz = Math.abs(dx) * Math.cos(a);
    var wy = Math.sin(a);
    var nx = s * dz * Math.sin(a);
    var nz = -Math.abs(dx) * Math.sin(a);
    var ny = Math.cos(a);
    var T = 0.034;
    var base = m.nv;
    for (var i = 0; i < 5; i++) {
      var t = BL[i * 2];
      var h = BL[i * 2 + 1];
      var bend = 0.075 * t * t;
      var px = x + dx * t + nx * bend;
      var py = y + dy * t + ny * bend;
      var pz = z + dz * t + nz * bend;
      var u = C[0] + 0.004 + (C[2] - C[0] - 0.008) * t / 0.86;
      // Hollow face: two edges and the middle a little deeper. Then the back's two edges.
      O.v(px - wx * h, py - wy * h, pz - wz * h, nx, ny, nz, 255, 240, 208, 255, u, C[3] - 0.004);
      O.v(px + wx * h, py + wy * h, pz + wz * h, nx, ny, nz, 255, 240, 208, 255, u, C[1] + 0.004);
      O.v(px - wx * h - nx * T, py - wy * h - ny * T, pz - wz * h - nz * T, -wx, -wy, -wz, 214, 158, 96, 255, (W[0] + W[2]) / 2, (W[1] + W[3]) / 2);
      O.v(px + wx * h - nx * T, py + wy * h - ny * T, pz + wz * h - nz * T, wx, wy, wz, 214, 158, 96, 255, (W[0] + W[2]) / 2, (W[1] + W[3]) / 2);
      O.v(px - wx * h + nx * 0.004, py - wy * h + ny * 0.004, pz - wz * h + nz * 0.004, -wx, -wy, -wz, 214, 158, 96, 255, (W[0] + W[2]) / 2, (W[1] + W[3]) / 2);
      O.v(px + wx * h + nx * 0.004, py + wy * h + ny * 0.004, pz + wz * h + nz * 0.004, wx, wy, wz, 214, 158, 96, 255, (W[0] + W[2]) / 2, (W[1] + W[3]) / 2);
      if (i) {
        var q = base + i * 6;
        m.quad(q - 6, q, q + 1, q - 5);
        m.quad(q - 4, q + 2, q + 3, q - 3);
        m.quad(q - 2, q + 4, q + 2, q - 4);
        m.quad(q - 1, q + 5, q + 3, q - 3);
      }
    }
    m.quad(q + 4, q + 5, q + 3, q + 2);
  }

  /* ---------------- drawing ---------------- */

  var BOW = new Float32Array(24);
  var OAR = new Float32Array(12);
  var sunB = [0, 1, 0];
  var off = [0, 0, 0];

  function use(vp) {
    var pr = River.useSolid(vp, -1e6, Tex.things);
    var u = pr.u;
    // The boat's own frame: turn the sun into it instead of the boat into the world.
    var c = cam.cy;
    var s = cam.sy;
    sunB[0] = light.sun[0] * c + light.sun[2] * s;
    sunB[1] = light.sun[1];
    sunB[2] = -light.sun[0] * s + light.sun[2] * c;
    gl.uniform3fv(u.uSun, sunB);
    gl.uniform3f(u.uFog, 1e5, 0, 0);
    gl.uniform4f(u.uFogL, 0, 0, 0, 0);
    gl.uniform3f(u.uOff, off[0], off[1], off[2]);
    gl.uniform1f(u.uCut, 0.4);
    return pr;
  }

  function drawBow(vp) {
    gl.uniform1f(use(vp).u.uGloss, 1);
    gl.disable(gl.BLEND);
    gl.disable(gl.CULL_FACE);
    bindMesh(D.mesh, 'solid');
    drawIdx(0, D.mesh.n);
    if (lum.dark > 0.1) {
      glow(vp);
    }
  }
  var which = 0;
  function drawOar(vp) {
    // The water hides what is under it: nothing is drawn lower than its surface.
    var u = use(vp).u;
    gl.uniform1f(u.uFlat, off[1]);
    gl.uniform1f(u.uGloss, 0.5);
    gl.disable(gl.BLEND);
    gl.disable(gl.CULL_FACE);
    bindMesh(O.mesh, 'solid');
    var n = O.m.ni / 2;
    drawIdx(which * n, n);
  }

  var GL2 = null;
  function glow(vp) {
    // The lantern's own light in the patch.
    if (!GL2 || GL2.ctx !== gl) {
      GL2 = new R3.DynBuffer(12);
      GL2.ctx = gl;
    }
    GL2.mb.nv = 0;
    var k = lum.dark * (0.93 + 0.07 * Math.sin(t * 8));
    var x = lamp[0] + off[0];
    var y = lamp[1] + off[1];
    var z = -lamp[2] + off[2];
    for (var n = 0; n < 2; n++) {
      var R = n ? 0.16 : 0.75;
      var C = THINGS.spark;
      for (var q = 0; q < 6; q++) {
        var sx = q === 0 || q === 3 || q === 5 ? -1 : 1;
        var sy = q === 0 || q === 1 || q === 3 ? -1 : 1;
        GL2.fxVert(x + sx * R, y + sy * R, z + 0.1, (sx < 0 ? C[0] : C[2]) * 255, (sy < 0 ? C[3] : C[1]) * 255, 255, n ? 230 : 170, n ? 170 : 80, (n ? 255 : 110) * k);
      }
    }
    GL2.flush();
    gl.enable(gl.BLEND);
    gl.depthMask(false);
    gl.blendFuncSeparate(gl.SRC_ALPHA, gl.ONE, gl.ZERO, gl.ONE);
    var pr = R3.use(R3.progs.fx);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    setFog(pr);
    gl.uniform3f(pr.u.uFog, 1e5, 0, 0);
    gl.uniform4f(pr.u.uFogL, 0, 0, 0, 0);
    bindTex(0, Tex.things, pr.u.uTex);
    gl.bindBuffer(gl.ARRAY_BUFFER, GL2.vbo);
    R3.bindFx();
    gl.drawArrays(gl.TRIANGLES, 0, 12);
    frameStats.draws++;
    gl.depthMask(true);
    gl.disable(gl.BLEND);
  }

  function pts(P0, i, x, y, z) {
    P0[i * 3] = x + off[0];
    P0[i * 3 + 1] = y + off[1];
    P0[i * 3 + 2] = -z + off[2];
  }

  function draw() {
    if (!D || !O.mesh) {
      return;
    }
    // The lens as the boat feels it: level with the seat, the bow rising against the picture on the drive.
    var lift = F.b.v;
    var pitch = -DOWN - lift * 14 / FOCAL + F.o.v * 0.5 / FOCAL - cam.bow * 0.48;
    if (shake > 0.01) {
      pitch += Math.sin(t * 60) * 0.012 * shake;
    }
    fwd[1] = Math.sin(pitch);
    fwd[2] = -Math.cos(pitch);
    up[1] = Math.cos(pitch);
    up[2] = Math.sin(pitch) * 1;
    var asp = canvas.width / Math.max(1, canvas.height);
    R3.viewProj(vpB, FOV, asp, 0.3, 60, fwd, up);
    off[0] = 0;
    off[1] = -EYE;
    off[2] = 0.30 * F.c.v;
    var w = half(2.6);
    pts(BOW, 0, -w - 0.06, 0.62, 1.5);
    pts(BOW, 1, w + 0.06, 0.62, 1.5);
    pts(BOW, 2, -half(3.6) - 0.06, 0.95, 3.6);
    pts(BOW, 3, half(3.6) + 0.06, 0.95, 3.6);
    pts(BOW, 4, 0, sheer(TIP) + 0.22, TIP + 0.1);
    pts(BOW, 5, -0.45, 0.0, TIP);
    pts(BOW, 6, 0.45, 0.0, TIP);
    pts(BOW, 7, 0, 0.5, 1.5);
    for (which = 0; which < 2; which++) {
      var s = which ? 1 : -1;
      var B = blade[which];
      pts(OAR, 0, B.x + s * 0.75, 0.78, B.z + 0.45);
      pts(OAR, 1, B.x + s * 0.75, -0.08, B.z - 0.35);
      pts(OAR, 2, s * 0.0, 1.30, 3.0);
      pts(OAR, 3, s * 0.1, 0.70, 2.6);
      Picture.closeUp(vpB, OAR, 4, drawOar);
    }
    Picture.closeUp(vpB, BOW, 8, drawBow);
  }

  return { init: init, step: step, event: event, draw: draw };
})();
