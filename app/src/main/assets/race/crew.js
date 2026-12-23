'use strict';

/**
 * Racing shells and the people who row them, sculpted fresh every frame. Everything is worked out from one
 * number, how far through the pull the handles are (0 the catch, 1 the finish): legs, then back, then arms, the
 * hands wherever the oar puts them, elbows and knees where the lengths of the bones leave them.
 *
 * The boat's frame: x to the right looking ahead, y up from the water, z toward the bow, the first sculler's rowlocks at z = 0.
 * A sculler looks at the stern (-z).
 */
var Crew = (function () {
  var SEAT = 0.175;                  // top of the seat over the water
  var PIN_X = 0.80;
  var PIN_Y = 0.305;
  var IN = 0.88;                     // oar inboard and outboard of the pin
  var OUT = 2.02;
  var REACH = 0.628;                 // shoulder to the handle, arm straight
  var FINISH = -0.75;                // the oar's angle at the end of the pull; + is toward the bow
  var STEP = 1.32;                   // from one sculler to the next in a crew boat
  var NOSE = 4.12;                   // rowlocks to the tip of the bow in a single
  var TAIL = 3.98;

  /* ---------------- skin over rings ---------------- */

  var MAXR = 48;
  var R = new Float32Array(MAXR * 14);
  var rn = 0;
  var CS = {};
  function circle(n) {
    var c = CS[n];
    if (!c) {
      c = CS[n] = new Float32Array((n + 1) * 2);
      for (var i = 0; i <= n; i++) {
        c[i * 2] = Math.cos(i / n * Math.PI * 2);
        c[i * 2 + 1] = Math.sin(i / n * Math.PI * 2);
      }
    }
    return c;
  }
  var ink = [255, 255, 255];
  function dye(c, k) {
    k = k === undefined ? 1 : k;
    ink[0] = Math.min(255, c[0] * k);
    ink[1] = Math.min(255, c[1] * k);
    ink[2] = Math.min(255, c[2] * k);
  }
  /** A ring at c: half width a along the unit vector u, b along w. */
  function ring(cx, cy, cz, ux, uy, uz, a, wx, wy, wz, b) {
    if (rn >= MAXR) {
      return;
    }
    var o = rn++ * 14;
    R[o] = cx; R[o + 1] = cy; R[o + 2] = cz;
    R[o + 3] = ux; R[o + 4] = uy; R[o + 5] = uz; R[o + 6] = a;
    R[o + 7] = wx; R[o + 8] = wy; R[o + 9] = wz; R[o + 10] = b;
    R[o + 11] = ink[0]; R[o + 12] = ink[1]; R[o + 13] = ink[2];
  }
  /** The rings so far, skinned over: n round, shine 0..0.5. `foot`: darkens the under side (0..1). */
  function skin(D, n, shine, foot) {
    var m = D.m;
    var K = rn;
    rn = 0;
    if (K < 2 || !m.room(K * (n + 1), (K - 1) * n * 6)) {
      return;
    }
    var C = circle(n);
    var W = FOLK.white;
    var tu = (W[0] + W[2]) / 2;
    var tv = (W[1] + W[3]) / 2;
    var base = m.nv;
    for (var i = 0; i < K; i++) {
      var o = i * 14;
      var j = o;
      var k = o;
      while (j > 0 && far(o, j) < 1e-7) {
        j -= 14;
      }
      while (k < (K - 1) * 14 && far(o, k) < 1e-7) {
        k += 14;
      }
      var tx = R[k] - R[j];
      var ty = R[k + 1] - R[j + 1];
      var tz = R[k + 2] - R[j + 2];
      var L = Math.sqrt(tx * tx + ty * ty + tz * tz) || 1;
      var da = (R[k + 6] - R[j + 6]) / L;
      var db = (R[k + 10] - R[j + 10]) / L;
      tx /= L; ty /= L; tz /= L;
      var a = R[o + 6];
      var b = R[o + 10];
      for (var q = 0; q <= n; q++) {
        var c = C[q * 2];
        var s = C[q * 2 + 1];
        var na = c * (b + 0.002);
        var nb = s * (a + 0.002);
        var l = 1 / (Math.sqrt(na * na + nb * nb) || 1);
        na *= l;
        nb *= l;
        var sl = da * c * c + db * s * s;
        var nx = R[o + 3] * na + R[o + 7] * nb - tx * sl;
        var ny = R[o + 4] * na + R[o + 8] * nb - ty * sl;
        var nz = R[o + 5] * na + R[o + 9] * nb - tz * sl;
        l = 1 / (Math.sqrt(nx * nx + ny * ny + nz * nz) || 1);
        ny *= l;
        var sh = foot ? 1 - foot * Math.max(0, -ny) : 1;
        D.v(R[o] + R[o + 3] * a * c + R[o + 7] * b * s, R[o + 1] + R[o + 4] * a * c + R[o + 8] * b * s, R[o + 2] + R[o + 5] * a * c + R[o + 9] * b * s,
          nx * l, ny, nz * l, R[o + 11] * sh, R[o + 12] * sh, R[o + 13] * sh, 255, tu, tv, shine);
      }
    }
    for (i = 0; i < K - 1; i++) {
      for (q = 0; q < n; q++) {
        o = base + i * (n + 1) + q;
        m.quad(o, o + 1, o + n + 2, o + n + 1);
      }
    }
  }
  function far(o, j) {
    var x = R[o] - R[j];
    var y = R[o + 1] - R[j + 1];
    var z = R[o + 2] - R[j + 2];
    return x * x + y * y + z * z;
  }

  /* ---------------- the stroke ---------------- */

  /** Where everything is, `p` of the way through the pull. `lift`: 0 blades buried, 1 clear of the water. */
  var B = { hip: 0, lean: 0, arm: 0, th: 0, hx: 0, hy: 0, hz: 0, k: 0, sy: 0, sz: 0, ny: 0, nz: 0 };
  var LEAN0 = 0.46;
  var HIP0 = 0.02;
  var HIP1 = 0.59;
  var LEAN1 = -0.44;
  function pose(p, lift) {
    p = clamp(p, 0, 1);
    var legs = smooth01(p / 0.66);
    var back = smooth01((p - 0.20) / 0.68);
    var arms = smooth01((p - 0.56) / 0.44);
    B.hip = lerp(HIP0, HIP1, 0.25 * clamp(p / 0.66, 0, 1) + 0.75 * legs);
    B.lean = lerp(LEAN0, LEAN1, back);
    // The spine: a hinge at the hips and a little more of a curve above.
    B.sy = SEAT + 0.085 + 0.24 * Math.cos(B.lean * 0.78) + 0.235 * Math.cos(B.lean * 1.12);
    B.sz = B.hip - 0.24 * Math.sin(B.lean * 0.78) - 0.235 * Math.sin(B.lean * 1.12);
    // The oar goes through its pin: the blade's height sets the handle's.
    var by = lerp(-0.10, 0.215, lift);
    B.k = (by - PIN_Y) / 1.82;
    B.hy = PIN_Y - B.k * IN;
    // Arms straight: where on its arc is the handle a full reach from the shoulder?
    var lo = -0.95;
    var hi = 1.30;
    var dy = B.sy - 0.02 - B.hy;
    for (var i = 0; i < 12; i++) {
      var t = (lo + hi) / 2;
      var x = PIN_X - IN * Math.cos(t) - 0.19;
      var z = -IN * Math.sin(t) - B.sz;
      if (x * x + z * z + dy * dy > REACH * REACH) {
        hi = t;
      } else {
        lo = t;
      }
    }
    B.th = lerp(Math.min(lo, 1.16), FINISH, arms);
    B.arm = arms;
    B.hx = PIN_X - IN * Math.cos(B.th);
    B.hz = -IN * Math.sin(B.th);
  }

  /** Elbow or knee: the joint between two bones of length l1 and l2, bent toward (px, py, pz). */
  var J = [0, 0, 0];
  function joint(ax, ay, az, bx, by, bz, l1, l2, px, py, pz) {
    var dx = bx - ax;
    var dy = by - ay;
    var dz = bz - az;
    var d = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1e-4;
    dx /= d; dy /= d; dz /= d;
    var e = Math.min(d, (l1 + l2) * 0.9995);
    var t = (l1 * l1 - l2 * l2 + e * e) / (2 * e);
    var h = Math.sqrt(Math.max(0, l1 * l1 - t * t));
    var q = px * dx + py * dy + pz * dz;
    px -= dx * q; py -= dy * q; pz -= dz * q;
    var l = Math.sqrt(px * px + py * py + pz * pz) || 1;
    t *= d / e;
    J[0] = ax + dx * t + px / l * h;
    J[1] = ay + dy * t + py / l * h;
    J[2] = az + dz * t + pz / l * h;
  }

  /* ---------------- limbs ---------------- */

  var T = [0, 0, 0];
  var S = [0, 0, 0];
  var V = [0, 0, 0];
  var P1 = [0, 0, 0];
  /** A ring across the direction T, its broad side square to `S`'s part of it. */
  function across(x, y, z, a, b) {
    var d = S[0] * T[0] + S[1] * T[1] + S[2] * T[2];
    var ux = S[0] - T[0] * d;
    var uy = S[1] - T[1] * d;
    var uz = S[2] - T[2] * d;
    var l = Math.sqrt(ux * ux + uy * uy + uz * uz) || 1;
    ux /= l; uy /= l; uz /= l;
    ring(x, y, z, ux, uy, uz, a, T[1] * uz - T[2] * uy, T[2] * ux - T[0] * uz, T[0] * uy - T[1] * ux, b);
  }
  function aim(o, ax, ay, az, bx, by, bz) {
    var x = bx - ax;
    var y = by - ay;
    var z = bz - az;
    var l = Math.sqrt(x * x + y * y + z * z) || 1;
    o[0] = x / l; o[1] = y / l; o[2] = z / l;
  }
  function halfway() {
    T[0] += V[0]; T[1] += V[1]; T[2] += V[2];
    var l = Math.sqrt(T[0] * T[0] + T[1] * T[1] + T[2] * T[2]) || 1;
    T[0] /= l; T[1] /= l; T[2] /= l;
  }

  /**
   * One arm. s: +1 the hand on the boat's right. K: { skin, top, hoop }.
   */
  function arm(D, s, z0, K, n, over) {
    var ax = s * 0.178;
    var ay = B.sy - 0.022;
    var az = z0 + B.sz;
    var hx = s * B.hx - s * 0.012;
    var hy = B.hy + (s > 0 ? over : -over * 0.3);
    var hz = z0 + B.hz;
    // The wrist sits a little above and behind the handle.
    var wx = hx + s * 0.012;
    var wy = hy + 0.022;
    var wz = hz + 0.055;
    joint(ax, ay, az, wx, wy, wz, 0.295, 0.272, s * lerp(0.35, 0.72, B.arm), lerp(-0.9, -0.62, B.arm), lerp(0.1, 0.45, B.arm));
    var ex = J[0];
    var ey = J[1];
    var ez = J[2];
    aim(T, ax, ay, az, ex, ey, ez);
    aim(V, ex, ey, ez, wx, wy, wz);
    S[0] = 0.2 * s; S[1] = 1; S[2] = 0.15;
    var at = function (t, a, b) { across(lerp(ax, ex, t), lerp(ay, ey, t), lerp(az, ez, t), a, b); };
    dye(K.top, 0.94);
    at(-0.16, 0.040, 0.046);
    at(-0.05, 0.066, 0.066);
    at(0.14, 0.071, 0.064);
    dye(K.top);
    at(0.38, 0.062, 0.057);
    dye(K.hoop);
    at(0.38, 0.0625, 0.0575);
    at(0.46, 0.060, 0.055);
    dye(K.skin, 0.90);
    at(0.46, 0.053, 0.048);
    dye(K.skin);
    at(0.66, 0.050, 0.046);
    at(0.90, 0.043, 0.041);
    aim(V, ex, ey, ez, wx, wy, wz);
    var bend = 1 - (T[0] * V[0] + T[1] * V[1] + T[2] * V[2]);
    halfway();
    // Folded tight, the point of the elbow stands out behind the joint.
    var pt = 0.010 * bend;
    aim(P1, (ax + wx) / 2, (ay + wy) / 2, (az + wz) / 2, ex, ey, ez);
    across(ex + P1[0] * pt, ey + P1[1] * pt, ez + P1[2] * pt, 0.044 + 0.006 * bend, 0.040 + 0.004 * bend);
    aim(T, ex, ey, ez, wx, wy, wz);
    fore0(0.10);
    function fore0(t) { across(lerp(ex, wx, t), lerp(ey, wy, t), lerp(ez, wz, t), 0.045, 0.041); }
    var fore = function (t, a, b) { across(lerp(ex, wx, t), lerp(ey, wy, t), lerp(ez, wz, t), a, b); };
    fore(0.20, 0.046, 0.042);
    fore(0.42, 0.043, 0.038);
    fore(0.75, 0.031, 0.027);
    fore(1.0, 0.027, 0.022);
    skin(D, n, 0, 0.25);
    // The hand: back of it over the handle, fingers curled round.
    S[0] = 0; S[1] = 1; S[2] = 0;
    aim(T, wx, wy, wz, hx, hy + 0.016, hz - 0.02);
    dye(K.skin, 1.02);
    across(wx, wy, wz, 0.020, 0.027);
    across(lerp(wx, hx, 0.45), lerp(wy, hy, 0.4) + 0.016, lerp(wz, hz, 0.45), 0.020, 0.043);
    across(hx, hy + 0.027, hz - 0.004, 0.018, 0.047);
    T[1] = -0.9; T[2] = -0.44;
    across(hx, hy + 0.010, hz - 0.036, 0.013, 0.046);
    dye(K.skin, 0.84);
    T[2] = 0.2;
    across(hx, hy - 0.022, hz - 0.028, 0.013, 0.044);
    across(hx, hy - 0.034, hz - 0.002, 0.007, 0.040);
    skin(D, n, 0, 0.3);
  }

  /** One leg; s: which side. `heel`: how far the heel is off the stretcher. */
  function leg(D, s, z0, K, n) {
    var ax = s * 0.085;
    var ay = SEAT + 0.075;
    var az = z0 + B.hip - 0.03;
    var heel = smoothstep(HIP0 + 0.25, HIP0, B.hip);
    var fx = s * 0.075;
    var fy = 0.085 + 0.055 * heel;
    var fz = z0 - 0.255 - 0.02 * heel;
    joint(ax, ay, az, fx, fy, fz, 0.435, 0.430, s * 0.16, 1, -0.05);
    var kx = J[0];
    var ky = J[1];
    var kz = J[2];
    aim(T, ax, ay, az, kx, ky, kz);
    S[0] = 1; S[1] = 0; S[2] = 0;
    var at = function (t, a, b) { across(lerp(ax, kx, t), lerp(ay, ky, t), lerp(az, kz, t), a, b); };
    dye(K.shorts, 0.8);
    at(-0.12, 0.070, 0.075);
    dye(K.shorts);
    at(0.05, 0.088, 0.088);
    at(0.30, 0.084, 0.086);
    at(0.52, 0.075, 0.078);
    dye(K.skin, 0.92);
    at(0.52, 0.069, 0.072);
    dye(K.skin);
    at(0.74, 0.060, 0.064);
    at(0.92, 0.050, 0.054);
    aim(V, kx, ky, kz, fx, fy, fz);
    halfway();
    dye(K.skin, 1.04);
    across(kx, ky, kz, 0.049, 0.053);
    aim(T, kx, ky, kz, fx, fy, fz);
    dye(K.skin);
    var low = function (t, a, b, back) { across(lerp(kx, fx, t), lerp(ky, fy, t) - T[2] * 0, lerp(kz, fz, t) + back, a, b); };
    low(0.14, 0.046, 0.051, 0.006);
    low(0.32, 0.050, 0.056, 0.016);
    low(0.55, 0.041, 0.045, 0.010);
    low(0.80, 0.030, 0.033, 0);
    dye(K.sock);
    low(0.80, 0.033, 0.036, 0);
    low(1.0, 0.034, 0.038, 0);
    skin(D, n, 0, 0.3);
    // A shoe on the stretcher, toes up toward the stern.
    var c = Math.cos(0.80 - 0.25 * heel);
    var si = Math.sin(0.80 - 0.25 * heel);
    T[0] = 0; T[1] = si; T[2] = -c;
    dye(K.shoe);
    var hx = fx;
    var hy = fy - 0.055;
    var hz = fz + 0.035;
    var foot = function (t, a, b, up) { across(hx + s * 0.01 * t, hy + T[1] * t * 0.27 + c * up, hz + T[2] * t * 0.27 + si * up, a, b); };
    foot(-0.05, 0.020, 0.020, 0.03);
    foot(0.0, 0.034, 0.040, 0.03);
    foot(0.28, 0.036, 0.046, 0.034);
    foot(0.62, 0.043, 0.034, 0.018);
    dye(K.top);
    foot(0.62, 0.0435, 0.0345, 0.018);
    foot(0.80, 0.042, 0.027, 0.012);
    foot(0.98, 0.028, 0.018, 0.008);
    foot(1.02, 0.008, 0.006, 0.006);
    skin(D, n, 0.06, 0.3);
  }

  function torso(D, z0, K, n) {
    var L0 = B.lean * 0.55;
    var y = SEAT + 0.02;
    var z = z0 + B.hip;
    var at = 0;
    // Up the spine from the seat: distance, lean there, half width, half depth, how far the front stands out.
    function go(d, lean, a, b, out) {
      var h = d - at;
      at = d;
      y += h * Math.cos(lean);
      z -= h * Math.sin(lean);
      var fy = Math.sin(lean);
      var fz = Math.cos(lean);
      // u: across the boat; w: out of the chest (toward the stern, and down as they lean on to it)
      ring(0, y - fy * (out || 0), z - fz * (out || 0), 1, 0, 0, a, 0, -fy, -fz, b);
    }
    var L = B.lean;
    dye(K.shorts, 0.75);
    go(-0.01, L0, 0.115, 0.085, 0.01);
    go(0.035, L0, 0.168, 0.118, 0.008);
    dye(K.shorts);
    go(0.10, L * 0.65, 0.166, 0.116, 0.004);
    go(0.165, L * 0.75, 0.148, 0.104, 0.004);
    dye(K.top, 0.88);
    go(0.166, L * 0.75, 0.152, 0.108, 0.004);
    dye(K.top);
    go(0.235, L * 0.85, 0.143, 0.100, 0.006);
    go(0.305, L * 0.95, 0.154, 0.107, 0.010);
    dye(K.hoop);
    go(0.306, L * 0.95, 0.1545, 0.1075, 0.010);
    go(0.375, L * 1.05, 0.170, 0.117, 0.014);
    dye(K.top);
    go(0.376, L * 1.05, 0.1705, 0.1175, 0.014);
    go(0.455, L * 1.12, 0.183, 0.117, 0.010);
    go(0.515, L * 1.15, 0.180, 0.098, 0.000);
    go(0.552, L * 1.15, 0.142, 0.079, -0.006);
    go(0.575, L * 1.1, 0.090, 0.064, -0.006);
    dye(K.top, 0.8);
    go(0.585, L * 1.0, 0.066, 0.060, -0.002);
    dye(K.skin, 0.82);
    go(0.586, L * 1.0, 0.062, 0.061, 0.0);
    dye(K.skin, 0.95);
    go(0.615, L * 0.75, 0.057, 0.058, 0.004);
    go(0.65, L * 0.55, 0.057, 0.060, 0.012);
    skin(D, n, 0, 0.30);
    B.ny = y;
    B.nz = z;
  }

  /** The head: level whatever the back does; `look`: turned toward the boat's right, radians. */
  function head(D, K, look, n) {
    var c = Math.cos(look);
    var s = Math.sin(look);
    var cy = B.ny + 0.105;
    var cz = B.nz - 0.028;
    var nod = B.lean * 0.22;
    var cn = Math.cos(nod);
    var sn = Math.sin(nod);
    // its own frame: a to its side, f the way it looks, u up
    var fx = s * cn;
    var fy = -sn;
    var fz = -c * cn;
    var ux = s * sn;
    var uy = cn;
    var uz = -c * sn;
    var ax = c;
    var az = s;
    function r0(h, a, b, out) { ring(ux * h + fx * out, cy + uy * h + fy * out, cz + uz * h + fz * out, ax, 0, az, a, fx, fy, fz, b); }
    dye(K.skin, 0.80);
    r0(-0.118, 0.020, 0.028, 0.040);
    r0(-0.108, 0.040, 0.052, 0.030);
    dye(K.skin, 0.96);
    r0(-0.082, 0.056, 0.074, 0.018);
    dye(K.skin);
    r0(-0.050, 0.066, 0.086, 0.010);
    r0(-0.010, 0.073, 0.094, 0.002);
    r0(0.030, 0.076, 0.097, 0.000);
    r0(0.070, 0.074, 0.094, -0.002);
    skin(D, n, 0.03, 0.35);
    // Hair, below the cap: round the back and sides.
    dye(K.hair);
    function h0(h, a, b, out) { ring(ux * h + fx * out, cy + uy * h + fy * out, cz + uz * h + fz * out, ax, 0, az, a, fx, fy, fz, b); }
    h0(-0.070, 0.044, 0.030, -0.066);
    h0(-0.045, 0.066, 0.060, -0.044);
    h0(0.000, 0.078, 0.078, -0.026);
    h0(0.045, 0.080, 0.084, -0.018);
    skin(D, n, 0.05, 0.2);
    // The cap and its peak.
    dye(K.cap, 0.86);
    r0(0.042, 0.080, 0.101, -0.002);
    dye(K.cap);
    r0(0.075, 0.081, 0.102, -0.003);
    r0(0.105, 0.072, 0.091, -0.006);
    r0(0.130, 0.050, 0.065, -0.009);
    r0(0.142, 0.020, 0.028, -0.010);
    r0(0.144, 0.004, 0.005, -0.010);
    skin(D, n, 0.02, 0);
    dye(K.cap, 0.92);
    var pk = function (out, a, up, b) { ring(ux * up + fx * out, cy + uy * up + fy * out, cz + uz * up + fz * out, ax, 0, az, a, ux, uy, uz, b); };
    pk(0.080, 0.070, 0.054, 0.012);
    pk(0.120, 0.066, 0.051, 0.006);
    pk(0.155, 0.048, 0.044, 0.005);
    pk(0.168, 0.020, 0.040, 0.004);
    skin(D, 6, 0.02, 0.5);
    // Dark glasses, a nose, a mouth, ears.
    dye(K.lens);
    r0(0.004, 0.0772, 0.0982, 0.0015);
    r0(0.036, 0.0790, 0.1002, 0.001);
    arcOnly(D, n, 0.34);
    dye(K.skin, 1.05);
    pk(0.094, 0.006, 0.012, 0.012);
    pk(0.106, 0.011, -0.010, 0.014);
    pk(0.113, 0.013, -0.026, 0.009);
    pk(0.098, 0.010, -0.036, 0.004);
    skin(D, 6, 0.03, 0.4);
    dye([150, 78, 70]);
    r0(-0.064, 0.0626, 0.0822, 0.0150);
    r0(-0.057, 0.0648, 0.0846, 0.0130);
    arcOnly(D, n, 0.10);
    for (var e = -1; e <= 1; e += 2) {
      dye(K.skin, 0.92);
      var ex = ax * e * 0.078;
      var ez = az * e * 0.078;
      for (var i = 0; i < 3; i++) {
        var w = [0.008, 0.022, 0.012][i];
        ring(ex + ax * e * 0.004 * i - fx * 0.004, cy + uy * (-0.030 + 0.026 * i), cz + ez - fz * 0.004, fx, fy, fz, w, ax, 0, az, 0.008);
      }
      skin(D, 5, 0, 0.2);
    }
    if (K.tail) {
      // Hair tied back, swinging a little behind the stroke.
      dye(K.hair);
      var sw = K.swing || 0;
      var px = -fx * 0.095;
      var py = cy + 0.035;
      var pz = cz - fz * 0.095;
      ring(px, py, pz, ax, 0, az, 0.016, ux, uy, uz, 0.016);
      ring(px - fx * 0.035, py - 0.012, pz - fz * 0.035 + sw * 0.02, ax, 0, az, 0.026, ux, uy, uz, 0.026);
      ring(px - fx * 0.055, py - 0.075, pz - fz * 0.055 + sw * 0.05, ax, 0, az, 0.027, fx, fy, fz, 0.024);
      ring(px - fx * 0.050, py - 0.150, pz - fz * 0.050 + sw * 0.10, ax, 0, az, 0.018, fx, fy, fz, 0.016);
      ring(px - fx * 0.042, py - 0.195, pz - fz * 0.042 + sw * 0.13, ax, 0, az, 0.003, fx, fy, fz, 0.003);
      skin(D, 6, 0.05, 0.2);
    }
  }

  /** Only the part of two rings that faces the way w points: `half` of the round either side of it. */
  function arcOnly(D, n, half) {
    var m = D.m;
    var K = rn;
    rn = 0;
    var N = Math.max(4, Math.round(n * half * 1.3));
    if (!m.room((N + 1) * K, N * (K - 1) * 6)) {
      return;
    }
    var W = FOLK.white;
    var tu = (W[0] + W[2]) / 2;
    var tv = (W[1] + W[3]) / 2;
    var base = m.nv;
    for (var i = 0; i < K; i++) {
      var o = i * 14;
      for (var q = 0; q <= N; q++) {
        var a = Math.PI / 2 + (q / N * 2 - 1) * half * Math.PI;
        var c = Math.cos(a);
        var s = Math.sin(a);
        D.v(R[o] + R[o + 3] * R[o + 6] * c + R[o + 7] * R[o + 10] * s, R[o + 1] + R[o + 4] * R[o + 6] * c + R[o + 8] * R[o + 10] * s, R[o + 2] + R[o + 5] * R[o + 6] * c + R[o + 9] * R[o + 10] * s,
          R[o + 3] * c + R[o + 7] * s, R[o + 4] * c + R[o + 8] * s, R[o + 5] * c + R[o + 9] * s, R[o + 11], R[o + 12], R[o + 13], 255, tu, tv, 0.5);
      }
    }
    for (i = 0; i < K - 1; i++) {
      for (q = 0; q < N; q++) {
        o = base + i * (N + 1) + q;
        m.quad(o, o + 1, o + N + 2, o + N + 1);
      }
    }
  }

  /* ---------------- the oar ---------------- */

  var BL = [0, 0.016, 0.10, 0.050, 0.24, 0.092, 0.50, 0.112, 0.80, 0.113, 0.80, 0.113, 1.0, 0.108];
  /** s: +1 the right-hand oar; roll: PI / 2 square, 0 flat. Leaves where the blade is in `tips`. */
  function oar(D, s, z0, K, roll, n, tip) {
    var ct = Math.cos(B.th);
    var st = Math.sin(B.th);
    var ck = 1 / Math.sqrt(1 + B.k * B.k);
    var ox = s * ct * ck;
    var oy = B.k * ck;
    var oz = st * ck;
    var px = s * PIN_X;
    T[0] = ox; T[1] = oy; T[2] = oz;
    S[0] = 0; S[1] = 1; S[2] = 0;
    var at = function (d, r) { across(px + ox * d, PIN_Y + oy * d, z0 + oz * d, r, r); };
    dye(K.grip);
    at(-IN - 0.03, 0.004);
    at(-IN - 0.03, 0.019);
    at(-IN + 0.10, 0.019);
    dye(K.shaft);
    at(-IN + 0.10, 0.017);
    at(-0.05, 0.022);
    dye([232, 236, 240]);
    at(-0.05, 0.028);
    at(0.10, 0.028);
    dye(K.shaft);
    at(0.10, 0.022);
    at(0.9, 0.020);
    at(OUT - 0.40, 0.014);
    skin(D, n, 0.30, 0);
    // The button against the gate.
    dye([240, 210, 60]);
    at(-0.012, 0.028);
    at(-0.012, 0.043);
    at(0.006, 0.043);
    at(0.006, 0.028);
    skin(D, n, 0.1, 0);
    // The blade: hollow face to the stern when it is square, to the sky when it is flat.
    var m = D.m;
    if (!m.room(7 * 6, 6 * 24)) {
      return;
    }
    var hx = -s * st;
    var hz = ct;
    var ux = -ox * oy;
    var uy = 1 - oy * oy;
    var uz = -oz * oy;
    var l = 1 / Math.sqrt(ux * ux + uy * uy + uz * uz);
    ux *= l; uy *= l; uz *= l;
    var cr = Math.cos(roll);
    var sr = Math.sin(roll);
    var ax = ux * sr + hx * cr;
    var ay = uy * sr;
    var az = uz * sr + hz * cr;
    var nx = ux * cr - hx * sr;
    var ny = uy * cr;
    var nz = uz * cr - hz * sr;
    var W = FOLK.white;
    var tu = (W[0] + W[2]) / 2;
    var tv = (W[1] + W[3]) / 2;
    var base = m.nv;
    var len = 0.45;
    var d0 = OUT - 0.42;
    for (var i = 0; i < 7; i++) {
      var t = BL[i * 2];
      var h = BL[i * 2 + 1];
      var C = i < 5 ? K.blade : K.tip;
      var bend = 0.035 * t * t;
      var x = px + ox * (d0 + len * t) + nx * bend;
      var y = PIN_Y + oy * (d0 + len * t) + ny * bend;
      var z = z0 + oz * (d0 + len * t) + nz * bend;
      var th = 0.009;
      for (var f = 0; f < 2; f++) {
        var g = f ? -1 : 1;
        var e = f ? -th : 0;
        var sh = f ? 0.90 : 1;
        // Dished: the middle lies a little deeper than the edges.
        D.v(x - ax * h + nx * (e + 0.012), y - ay * h + ny * (e + 0.012), z - az * h + nz * (e + 0.012), (nx + ax * 0.35) * g, (ny + ay * 0.35) * g, (nz + az * 0.35) * g, C[0] * sh, C[1] * sh, C[2] * sh, 255, tu, tv, 0.22);
        D.v(x + nx * (e - 0.004), y + ny * (e - 0.004), z + nz * (e - 0.004), nx * g, ny * g, nz * g, C[0] * sh * 0.95, C[1] * sh * 0.95, C[2] * sh * 0.95, 255, tu, tv, 0.22);
        D.v(x + ax * h + nx * (e + 0.012), y + ay * h + ny * (e + 0.012), z + az * h + nz * (e + 0.012), (nx - ax * 0.35) * g, (ny - ay * 0.35) * g, (nz - az * 0.35) * g, C[0] * sh, C[1] * sh, C[2] * sh, 255, tu, tv, 0.22);
      }
      if (i) {
        var o = base + i * 6;
        m.quad(o - 6, o, o + 1, o - 5);
        m.quad(o - 5, o + 1, o + 2, o - 4);
        m.quad(o - 3, o + 3, o + 4, o - 2);
        m.quad(o - 2, o + 4, o + 5, o - 1);
      }
    }
    m.quad(o, o + 3, o + 5, o + 2);
    if (tip) {
      tip[0] = px + ox * (d0 + len * 0.6);
      tip[1] = PIN_Y + oy * (d0 + len * 0.6);
      tip[2] = z0 + oz * (d0 + len * 0.6);
    }
  }

  /* ---------------- the shell ---------------- */

  /** One side of one section of the hull, from under the water to its middle line; open: in the cockpit. */
  function section(D, s, z, w, g, h, rise, open, K, slope, plain) {
    var W = FOLK.white;
    var tu = (W[0] + W[2]) / 2;
    var tv = (W[1] + W[3]) / 2;
    var H = K.hull;
    var P2 = plain ? K.hull : K.stripe;
    var Q = K.deck;
    function p(x, y, nx, ny, c, k, shine) { D.v(s * x, y, z, s * nx, ny, -slope * nx, Math.min(255, c[0] * k), Math.min(255, c[1] * k), Math.min(255, c[2] * k), 255, tu, tv, shine); }
    // Dark where she sits in the water, or she looks laid on top of it.
    p(w * 0.60, -0.09, 0.55, -0.83, H, 0.24, 0.1);
    p(w * 0.97, 0.004, 0.95, -0.30, H, 0.34, 0.2);
    p(lerp(w, g, 0.45), h * 0.30, 0.98, -0.12, H, 0.92, 0.5);
    p(lerp(w, g, 0.82), h * 0.70, 0.98, 0.05, H, 1.04, 0.5);
    p(lerp(w, g, 0.82), h * 0.70, 0.98, 0.05, P2, 1, 0.4);
    p(g, h * 0.86, 0.97, 0.22, P2, 1, 0.4);
    p(g, h * 0.86, 0.80, 0.6, Q, 0.9, 0.3);
    if (open) {
      p(g * 0.97, h + 0.030, 0.7, 0.7, Q, 0.95, 0.3);
      p(g * 0.88, h + 0.034, -0.1, 1, Q, 1, 0.3);
      p(g * 0.80, h - 0.01, -0.95, 0.2, K.inside, 1.2, 0.05);
      p(g * 0.62, 0.05, -0.7, 0.7, K.inside, 0.75, 0);
      p(0, 0.03, 0, 1, K.inside, 0.6, 0);
    } else {
      p(g * 0.94, h, 0.42, 0.91, Q, 1, 0.3);
      p(g * 0.70, h + rise * 0.45, 0.26, 0.96, Q, 1, 0.3);
      p(g * 0.40, h + rise * 0.80, 0.16, 0.98, Q, 1, 0.3);
      p(g * 0.12, h + rise * 0.98, 0.05, 1, Q, 1, 0.3);
      p(0, h + rise, 0, 1, Q, 1, 0.3);
    }
  }
  var PER = 12;

  /** The hull of a boat for `seats` people, N stations. */
  function shell(D, seats, K, N) {
    var m = D.m;
    var z1 = NOSE + (seats - 1) * STEP;
    var z0 = -TAIL;
    var c0 = -0.86;
    var c1 = 1.06 + (seats - 1) * STEP;
    if (!m.room((N + 5) * PER * 2, (N + 4) * PER * 12)) {
      return;
    }
    var base = m.nv;
    var mid = (z0 + z1) / 2;
    var half = (z1 - z0) / 2;
    HALF = half;
    MID = mid;
    FORE = c1;
    var rows = 0;
    function put(z, open) {
      var u = clamp((z - mid) / half, -1, 1);
      var f = Math.pow(Math.max(0, 1 - Math.pow(Math.abs(u), 2.3)), 0.92);
      var f2 = Math.pow(Math.max(0, 1 - Math.pow(Math.abs(Math.min(1, u + 0.02)), 2.3)), 0.92);
      var w = 0.004 + 0.142 * f;
      // The sides flare to take the riggers, about the cockpit only.
      var fl = smoothstep(c0 - 1.4, c0 + 0.2, z) * smoothstep(c1 + 1.5, c1 - 0.2, z);
      var g = 0.006 + 0.150 * f + 0.058 * fl;
      var h = 0.100 + 0.040 * f + 0.018 * fl + 0.03 * Math.max(0, u) * Math.max(0, u);
      var sl = (f2 - f) * 0.142 / (0.02 * half);
      for (var s = -1; s <= 1; s += 2) {
        section(D, s, z, w, g, h, 0.012 + 0.052 * f, open, K, sl, N > 20 && (Math.abs(z - z1 + NAME) < 0.50 || Math.abs(z - z0 - NAME + 0.35) < 0.50));
      }
      rows++;
    }
    var n0 = Math.max(3, Math.round(N * 0.40));
    var n1 = Math.max(2, N - 2 * n0);
    for (var i = 0; i <= n0; i++) {
      var t = i / n0;
      put(lerp(z0, c0, t * (0.55 + 0.45 * t) + 0), false);
    }
    for (i = 0; i <= n1; i++) {
      put(lerp(c0, c1, i / n1), true);
    }
    for (i = 0; i <= n0; i++) {
      t = 1 - i / n0;
      put(lerp(z1, c1, t * (0.55 + 0.45 * t)), false);
    }
    for (i = 0; i < rows - 1; i++) {
      for (var s = 0; s < 2; s++) {
        var o = base + (i * 2 + s) * PER;
        for (var k = 0; k < PER - 1; k++) {
          if (k === 3 || k === 5) {
            continue;                  // two colours meet: the same corner twice, nothing between
          }
          m.quad(o + k, o + k + PER * 2, o + k + PER * 2 + 1, o + k + 1);
        }
      }
    }
    if (N < 14) {
      return;
    }
    // Her name on both sides of the foredeck's flank, on a plate over the stripe.
    for (var side = N > 20 ? -1 : 2; side <= 1; side += 2) {
      name(D, side, z1 - NAME, 0.62, K);
      name(D, side, z0 + NAME - 0.35, 0.62, K);
    }
    // The bow ball, the number on its card, the breakwater, the slides, the stretchers.
    dye([250, 250, 246]);
    for (i = 0; i < 5; i++) {
      var a = -Math.PI / 2 + i / 4 * Math.PI;
      ring(0, 0.135, z1 + 0.012 + 0.026 * Math.sin(a), 1, 0, 0, 0.026 * Math.cos(a) + 0.001, 0, 1, 0, 0.026 * Math.cos(a) + 0.001);
    }
    skin(D, 8, 0.1, 0.2);
  }

  function flank(z, y) {
    var u = clamp((z - MID) / HALF, -1, 1);
    var f = Math.pow(Math.max(0, 1 - Math.pow(Math.abs(u), 2.3)), 0.92);
    var fl = smoothstep(-2.26, -0.66, z) * smoothstep(FORE + 1.5, FORE - 0.2, z);
    return lerp(0.004 + 0.142 * f, 0.006 + 0.150 * f + 0.058 * fl, clamp(y / 0.115, 0, 1)) + 0.006;
  }
  var NAME = 2.35;
  function name(D, s, z, len, K) {
    // It reads from the stern to the bow on her right side, from the bow to the stern on her left. In two halves, to lie on the curve.
    var C = FOLK.wake;
    var c = K.stripe;
    for (var k = 0; k < 2; k++) {
      var za = z + s * len * (k / 2 - 0.5);
      var zb = za + s * len / 2;
      var cell = NAMES[k] = NAMES[k] || [lerp(C[0], C[2], k / 2) - k * 0.002, C[1], lerp(C[0], C[2], (k + 1) / 2) + (1 - k) * 0.002, C[3]];
      D.quad(s * flank(za, 0.028), 0.028, za, s * flank(zb, 0.028), 0.028, zb, s * flank(zb, 0.128), 0.128, zb, s * flank(za, 0.128), 0.128, za, s, 0.15, 0, c[0], c[1], c[2], 255, cell, 0.3);
    }
  }
  var NAMES = [];
  var HALF = 4;
  var MID = 0;
  var FORE = 1;

  /** What stands on one sculler's part of the boat: rigger, slides, stretcher. */
  function rig(D, z0, K, n, fine) {
    var g = 0.205;
    for (var s = -1; s <= 1; s += 2) {
      var x = s * g;
      D.tube(x, 0.185, z0 - 0.42, s * PIN_X, PIN_Y - 0.075, z0 - 0.02, 0.013, 0.011, n, 206, 212, 220);
      D.tube(x, 0.185, z0 + 0.36, s * PIN_X, PIN_Y - 0.075, z0 + 0.02, 0.013, 0.011, n, 206, 212, 220);
      if (!fine) {
        continue;
      }
      D.tube(x, 0.120, z0 - 0.02, s * PIN_X, PIN_Y - 0.080, z0, 0.011, 0.010, n, 190, 196, 206);
      D.tube(s * PIN_X, PIN_Y - 0.09, z0, s * PIN_X, PIN_Y + 0.085, z0, 0.013, 0.013, n, 150, 158, 170);
      // The gate.
      D.box(s * PIN_X, PIN_Y - 0.040, z0 - 0.024, 0.045, 0.012, 0.055, 40, 44, 52, 255);
      D.box(s * PIN_X, PIN_Y + 0.036, z0 - 0.024, 0.045, 0.012, 0.055, 40, 44, 52, 255);
      D.tube(s * 0.10, SEAT - 0.045, z0 - 0.15, s * 0.10, SEAT - 0.045, z0 + 0.76, 0.011, 0.011, 4, 176, 184, 194);
    }
    if (!fine) {
      return;
    }
    // Seat, and the board the feet push on.
    D.box(0, SEAT - 0.025, z0 + B.hip, 0.29, 0.035, 0.24, 46, 50, 58, 255);
    D.quad(-0.16, -0.01, z0 - 0.19, 0.16, -0.01, z0 - 0.19, 0.16, 0.24, z0 - 0.45, -0.16, 0.24, z0 - 0.45, 0, 0.72, 0.69, 70, 76, 86, 255);
  }

  function breakwater(D, z, K) {
    var c = K.stripe;
    for (var s = -1; s <= 1; s += 2) {
      D.quad(0, 0.17, z + 0.34, s * 0.205, 0.145, z, s * 0.207, 0.178, z - 0.02, 0, 0.208, z + 0.31, s * 0.55, 0.1, 0.83, c[0], c[1], c[2], 255);
      D.quad(0, 0.17, z + 0.335, s * 0.20, 0.145, z - 0.005, s * 0.202, 0.178, z - 0.025, 0, 0.208, z + 0.305, -s * 0.55, 0.1, -0.83, c[0] * 0.8, c[1] * 0.8, c[2] * 0.8, 255);
    }
  }

  /**
   * One boat and its crew at the frame `D.pin` has set. o: { p, lift, square 0..1, look, seats, lod 0 (the hero) | 1 | 2, K: [kit, one a seat] }.
   * tips: 2 x [x, y, z], where the first sculler's blades are, in the boat's frame.
   */
  var LOD = [
    { hull: 24, torso: 18, limb: 10, head: 14, oar: 8, fine: true },
    { hull: 14, torso: 12, limb: 7, head: 9, oar: 5, fine: true },
    { hull: 9, torso: 8, limb: 5, head: 7, oar: 4, fine: false },
    { hull: 21, torso: 13, limb: 7, head: 10, oar: 5, fine: true }        // you, with a crew of three or four in the boat
  ];
  function draw(D, o, tips) {
    var Q = LOD[o.lod];
    var K0 = o.K[0];
    shell(D, o.seats, K0, Q.hull);
    if (Q.fine) {
      breakwater(D, 1.06 + (o.seats - 1) * STEP, K0);
    }
    var roll = lerp(0.12, Math.PI / 2 + 0.05, o.square);
    for (var i = 0; i < o.seats; i++) {
      var z = i * STEP;
      var K = o.K[Math.min(i, o.K.length - 1)];
      if (i === 1) {
        Q = LOD[o.lod === 3 ? 1 : Math.min(2, o.lod + 1)];   // the ones behind you, a step coarser
      }
      // A crew is never quite a machine: each a hair behind the one in front.
      pose(o.p, o.lift);
      rig(D, z, K0, Q.fine ? 6 : 4, Q.fine);
      torso(D, z, K, Q.torso);
      head(D, K, o.look * (i ? 0.4 : 1), Q.head);
      for (var s = -1; s <= 1; s += 2) {
        leg(D, s, z, K, Q.limb);
        arm(D, s, z, K, Q.limb, 0.014 + 0.012 * Math.max(0, 1 - Math.abs(B.hx) * 9));
        oar(D, s, z, K0, roll, Q.oar, i || !tips ? null : tips[s > 0 ? 1 : 0]);
      }
    }
  }

  return { draw: draw, pose: pose, B: B, NOSE: NOSE, TAIL: TAIL, STEP: STEP };
})();
