'use strict';

/**
 * What stands along the river: the eight landmarks at their exact place and side, rapids and weirs, the named
 * places at the end of an expedition, and the farms, bridges and villages between them.
 */
var Places = (function () {
  var RK = null;                     // rocks, on the ground's shader
  var FL = null;                     // falling water
  var pt = [0, 0, 0, 0];
  var sp = [0, 0, 0, 0, 0];
  var spin = 0;
  var wheel = 0;
  var WHITE = [255, 255, 255];
  var SNOWC = [238, 243, 252];
  var STONE = [196, 188, 172];
  var WOOD = [150, 112, 78];
  var DARKW = [96, 72, 52];

  /* Falling water: sheets of white, torn at the edges, sliding. aT = metres across, metres down, how solid, how bright. */
  var FVS = VS_HP + 'attribute vec3 aPos;\nattribute vec4 aT;\nuniform mat4 uVP;\nuniform vec3 uOff;\nuniform float uT;\nuniform float uFlat;\nFOG_HERE'
    + 'varying HP vec4 vUV;\nvarying vec2 vK;\nvarying vec4 vFog;\n'
    + 'void main() {\n  vec3 p = aPos + uOff;\n  p.y = max(p.y, uFlat);\n  gl_Position = uVP * vec4(p, 1.0);\n'
    // Its depth is that of a point 2 m nearer, so no knuckle of rock comes through the sheet.
    + '  vec4 n = uVP * vec4(p * (1.0 - min(0.4, 2.0 / max(length(p), 1.0))), 1.0);\n  gl_Position.z = n.z / n.w * gl_Position.w;\n'
    + '  vUV = vec4(aT.x * 0.17, aT.y * 0.045 - uT * 0.34, aT.x * 0.34 + 0.4, aT.y * 0.075 - uT * 0.55);\n  vK = aT.zw;\n  vFog = vec4(fogCol(p / max(length(p), 0.01)), fogAmt(p));\n}\n';
  var FFS = FS_HP + 'uniform sampler2D uFoamT;\nuniform vec3 fFoam;\nvarying HP vec4 vUV;\nvarying vec2 vK;\nvarying vec4 vFog;\n'
    + 'void main() {\n  vec3 a = texture2D(uFoamT, vUV.xy).rgb;\n  vec3 b = texture2D(uFoamT, vUV.zw).rgb;\n'
    + '  float t = a.g * 0.6 + b.r * 0.5;\n  float al = clamp((t - 1.0 + vK.x * 1.5) * 2.2, 0.0, 1.0);\n'
    + '  vec3 c = fFoam * vK.y * (0.56 + 0.50 * t);\n  gl_FragColor = vec4(mix(c, vFog.rgb, vFog.a), al * 0.96);\n}\n';

  function init() {
    RK = RK || new RMesh(2600, 12000);
    FL = FL || new RMesh(1600, 8000);
    P.fall = R3.program(FVS.replace('FOG_HERE', R3.FOG_GLSL), FFS, ['aPos', 'aT'], ['uVP', 'uOff', 'uT', 'uFlat', 'uFoamT', 'fFoam'].concat(R3.FOG_U));
    signs = {};
    text = null;
    initText();
  }

  /* ---------------- what is where ---------------- */

  // Fields and folk between the landmarks: one bigger thing and one smaller for each stretch, on the side it fits.
  var BIG = ['village', 'farm', 'road', 'cottage', 'ruin', 'herd'];
  var SMALL = ['jetty', 'sheep', 'camp', 'punt', 'hut', 'jetty'];

  function busy(r, s, a, sd) {
    if (r.mark >= 0 && Math.abs(s - r.markAt) < a + 26 && (r.markSide === sd || r.mark === 1)) {
      return true;
    }
    if (r.dest && s > r.dest.s - 110 - a) {
      return true;
    }
    if (r.weirAt >= 0 && Math.abs(s - r.weirAt) < a + 16) {
      return true;
    }
    return !!(r.turn && s < 200 && sd === -r.turn);
  }

  function choose(r) {
    var list = [];
    var h = function (k) { return hash2(r.id, 500 + k); };
    var u = h(1);
    var big = r.index === 0 ? 'village' : u < 0.24 ? BIG[0] : u < 0.44 ? BIG[1] : u < 0.58 ? BIG[2] : u < 0.74 ? BIG[3] : u < 0.84 ? BIG[4] : BIG[5];
    for (var n = 0; n < 6; n++) {
      var sd = h(2 + n) < 0.5 ? -1 : 1;
      var s = 70 + 290 * h(12 + n);
      if (big === 'road' && (r.rapidsAt >= 0 && s > r.rapidsAt - 30 && s < r.rapidsAt + 190 || busy(r, s, 20, -sd) || (r.turn && s < 260))) {
        continue;
      }
      if (!busy(r, s, big === 'village' ? 55 : 28, sd)) {
        list.push({ type: big, side: sd, s: s });
        break;
      }
    }
    for (var m = 0; m < 2; m++) {
      var small = SMALL[Math.floor(h(30 + m) * SMALL.length)];
      for (n = 0; n < 6; n++) {
        sd = h(40 + n + m * 9) < 0.5 ? -1 : 1;
        s = 30 + 340 * h(60 + n + m * 9);
        var near = list.some(function (q) { return Math.abs(q.s - s) < 60 && (q.side === sd || q.type === 'road'); });
        if (!near && !busy(r, s, 14, sd) && !(r.rapidsAt >= 0 && s > r.rapidsAt - 15 && s < r.rapidsAt + 170)) {
          list.push({ type: small, side: sd, s: s });
          break;
        }
      }
    }
    return list;
  }

  /** Ground kept free of trees: [side, from, to, nearest, farthest metres from the water]. */
  function keep(r, out) {
    r.things = choose(r);
    r.built.life = [];
    var K = function (sd, s, a, t0, t1) { out.push([sd, s - a, s + a, t0, t1]); };
    if (r.mark >= 0) {
      var a = [9, 9, 13, 11, 13, 12, 15, 17][r.mark];
      K(r.markSide, r.markAt, a, -5, r.mark === 1 ? 26 : 22);
      // Open to the eye of someone coming up the river, too.
      K(r.markSide, r.markAt - a - 10, 12, -5, r.mark === 0 || r.mark === 5 ? 3 : 9);
      if (r.mark === 1) {
        K(-r.markSide, r.markAt, a, -5, 26);
        K(-r.markSide, r.markAt - a - 8, 9, -5, 8);
      }
    }
    if (r.turn && r.sib) {
      out.push([r.turn, 8, 118, 1.5, 70]);        // open ground across from the point, bare stones on it
      out.push([-r.turn, 20, 58, -5, 60]);
    }
    if (r.weirAt >= 0) {
      K(-1, r.weirAt, 8, -5, 7);
      K(1, r.weirAt, 8, -5, 7);
    }
    r.things.forEach(function (q) {
      var A = { village: [58, 24, 120], farm: [34, 12, 90], road: [9, -5, 160], cottage: [15, -2, 26], ruin: [18, 30, 80], herd: [34, 5, 60], jetty: [9, -5, 10], sheep: [26, 4, 50], camp: [9, -3, 14], punt: [7, -5, 3], hut: [10, -3, 16] }[q.type];
      K(q.side, q.s, A[0], A[1], A[2]);
      if (q.type === 'village' || q.type === 'farm' || q.type === 'ruin') {
        K(q.side, q.s - 26, 26, 3, 40);    // a view of it from downstream
      }
      if (q.type === 'road') {
        K(-q.side, q.s, 9, -5, 160);
      }
    });
    if (r.dest) {
      if (r.dest.kind === 0) {
        K(-1, r.dest.s + 20, 60, -5, 4);
        K(1, r.dest.s + 20, 60, -5, 4);
      } else {
        K(-1, r.dest.s, 40, -5, 9);
        K(1, r.dest.s, 40, -5, 9);
      }
    }
  }

  /* ---------------- building ---------------- */

  var R = null;                      // the stretch being built
  function spot(sd, s, t) {
    Bank.spot(R, sd, s, t, sp);
    return sp;
  }
  /** Set the kit down t metres back from the water, its front (z) to the river turned by `turn`. */
  function set(sd, s, t, turn, level) {
    spot(sd, s, t);
    Kit.pin(sp[0], level === undefined ? sp[1] : level, sp[2], sp[3] - sd * Math.PI / 2 + (turn || 0));
    return sp;
  }
  function wl(s) { return R.y[clamp(Math.round(s / STEP), 0, ROWS)]; }

  function* build(r, SM) {
    R = r;
    RK.reset();
    FL.reset();
    Kit.on(SM, r);
    r.built.spin = [];
    var i;
    if (r.rapidsAt >= 0 && r.rocks) {
      rapids(r);
      yield;
    }
    if (r.weirAt >= 0) {
      weir(r);
      yield;
    }
    if (r.mark >= 0) {
      [null, bridge, waterfall, lighthouse, windmill, null, boathouse, mill][r.mark] && [null, bridge, waterfall, lighthouse, windmill, null, boathouse, mill][r.mark](r.markSide, r.markAt);
      if (r.mark === 0 || r.mark === 5) {
        for (i = 0; i < 5; i++) {
          spot(r.markSide, r.markAt - 6 + i * 3.2, 0.2 - 0.6 * hash2(r.id, i));
          Kit.boulder(RK, r, sp[0], wl(r.markAt) + 0.02, sp[2], 0.5 + 0.7 * hash2(r.id, 20 + i), 0.45 + 0.25 * hash2(r.id, 30 + i), i + 1);
        }
      }
      yield;
    }
    if (r.turn && r.sib) {
      way(r);
      yield;
    }
    for (i = 0; i < r.things.length; i++) {
      var q = r.things[i];
      THING[q.type](q.side, q.s);
      yield;
    }
    // Water birds on every stretch that is quiet enough for them.
    var calm = function (s) { return !(r.rapidsAt >= 0 && s > r.rapidsAt - 25 && s < r.rapidsAt + 170) && !(r.weirAt >= 0 && Math.abs(s - r.weirAt) < 45); };
    for (i = 0; i < 4; i++) {
      var ws = 40 + 95 * i + 60 * hash2(r.id, 700 + i);
      var wd = hash2(r.id, 710 + i) < 0.5 ? -1 : 1;
      var what = hash2(r.id, 720 + i);
      if (calm(ws)) {
        if (what < 0.34) {
          r.built.life.push({ kind: 'ducks', side: wd, s: ws, t: -4.5 });
        } else if (what < 0.62) {
          r.built.life.push({ kind: 'king', side: wd, s: ws, t: 0.4 });
        } else if (what < 0.80) {
          r.built.life.push({ kind: 'swans', side: wd, s: ws, t: -7 });
        }
      }
    }
    if (r.dest) {
      [lake, falls, gorge][r.dest.kind](r.dest.s);
      sign(r.dest.s - (r.dest.kind === 0 ? 42 : 64));
      yield;
    }
    // Stones along the water's edge, thick where the bank is gravel.
    for (i = 0; i < 26; i++) {
      var s = SEG * hash2(r.id, 900 + i);
      var sd = i & 1 ? 1 : -1;
      if (hash2(r.id, 940 + i) < 0.25 + 0.75 * Bank.quality(r, sd, Bank.Q.grav, s)) {
        spot(sd, s, -0.5 + 1.8 * hash2(r.id, 980 + i));
        if (sp[4] > 2) {
          var z = 0.3 + 0.9 * Math.pow(hash2(r.id, 1020 + i), 2);
          Kit.boulder(RK, r, sp[0], Math.max(sp[1], wl(s) - 0.2) + z * 0.15, sp[2], z, z * 0.8, i);
        }
      }
    }
    if (RK.ni) {
      r.built.rock = RK.upload();
      r.built.rock.ball = RK.ball();
    }
    if (FL.ni) {
      r.built.fall = FL.upload();
      r.built.fall.ball = FL.ball();
    }
    r.built.extra = [r.built.rock, r.built.fall];
    yield;
  }

  /** A sheet of water from (t0, y0) back on the bank down to the river, w metres wide along it. */
  function sheet(sd, s, w, tTop, yTop, tFoot, yFoot, solid, seed) {
    var N = Math.max(4, Math.round(w / 1.6));
    var M = 9;
    var q = FL.nv;
    if (!FL.room((N + 1) * (M + 1), N * M * 6)) {
      return;
    }
    for (var i = 0; i <= N; i++) {
      var f = i / N;
      var u = s + (f - 0.5) * w;
      var lip = 0.7 * (vnoise(u * 0.6 + seed, 3) - 0.5);
      var edge = Math.min(1, Math.min(f, 1 - f) * N / 1.5) * solid;
      for (var j = 0; j <= M; j++) {
        var k = j / M;
        // Over the lip, then straight down.
        var t = lerp(tTop, tFoot, Math.pow(k, 0.55)) + lip * k;
        spot(sd, u, t);
        var y = Math.max(lerp(yTop + lip * 0.5, yFoot, Math.pow(k, 1.35)), j < M - 1 ? sp[1] + 0.55 : yFoot);
        var o = FL.nv * 7;
        FL.f[o] = sp[0] - R.x[0];
        FL.f[o + 1] = y;
        FL.f[o + 2] = sp[2] - R.z[0];
        FL.f[o + 3] = u - s + seed * 3.7;
        FL.f[o + 4] = (yTop - yFoot) * Math.sqrt(k) * 1.1;
        FL.f[o + 5] = edge * (0.95 - 0.25 * Math.abs(k - 0.2)) * (0.72 + 0.5 * vnoise(u * 0.5 + seed * 2, 9));
        FL.f[o + 6] = 0.86 + 0.24 * k;
        FL.nv++;
      }
    }
    for (i = 0; i < N; i++) {
      for (j = 0; j < M; j++) {
        var p = q + i * (M + 1) + j;
        FL.quad(p, p + 1, p + M + 2, p + M + 1);
      }
    }
  }

  /** Faced with old stone, two walls that meet in a nose: from down the river the point stands up pale between its two dark ways. Each arm builds its own side. */
  function prow(sd, tip) {
    var y = wl(tip);
    var P = [];
    for (var j = 0; j < 7; j++) {
      var s = tip - 1.5 + 4.2 * j;
      spot(sd, s, 0);
      var most = Math.max(0.3, sp[4]);
      spot(sd, s, j === 0 ? most + 0.9 : -0.5);
      P.push([sp[0], y, -sp[2]]);
      spot(sd, s, j === 0 ? most + 1.6 : Math.min(most, 1.1));
      P.push([sp[0], y, -sp[2]]);
    }
    var top = SE.snow ? SNOWC : [246, 238, 218];
    if (R.turn > 0) {
      // A round bastion where they meet takes the river head on.
      spot(sd, tip - 1.0, 0);
      spot(sd, tip - 1.0, Math.max(0.3, sp[4]) - 0.3);
      Kit.pin(sp[0], y, sp[2], 0);
      Kit.drum(0, -0.9, 0, 2.35, 2.25, 1.2, 14, 'stone', [120, 124, 108], 2.6);
      Kit.drum(0, 0.3, 0, 2.22, 2.10, 2.1, 14, 'stone', [255, 246, 222], 2.6);
      Kit.drum(0, 2.4, 0, 2.35, 2.35, 0.24, 14, 'stone', [250, 242, 224], 2.6);
      Kit.drum(0, 2.64, 0, 2.35, 0.05, 0.22, 14, SE.snow ? 'white' : 'stone', top, 2.6);
    }
    Kit.pin(0, 0, 0, 0);
    for (j = 0; j < 6; j++) {
      var a = P[j * 2];
      var b = P[j * 2 + 2];
      var c = P[j * 2 + 3];
      var d = P[j * 2 + 1];
      var nx = a[0] - d[0] + b[0] - c[0];
      var nz = a[2] - d[2] + b[2] - c[2];
      var l = Math.hypot(nx, nz) || 1;
      var N = [nx / l * 0.94, 0.34, nz / l * 0.94];
      band(a, b, -0.9, 0.30, 'stone', [120, 124, 108], N);
      band(a, b, 0.30, 2.0, 'stone', [255, 246, 222], N);
      Kit.face(lift(a, 2.0), lift(b, 2.0), lift(c, 2.04), lift(d, 2.04), SE.snow ? 'white' : 'stone', top, 1, 1, null, [N[0] * 0.3, 0.95, N[2] * 0.3]);
    }
  }
  function lift(p, h) { return [p[0], p[1] + h, p[2]]; }
  function band(a, b, y0, y1, cell, col, n) { Kit.face(lift(a, y0), lift(b, y0), lift(b, y1), lift(a, y1), cell, col, 1, 1, null, n); }

  /** Where the river divides: a stony point with a signpost for each arm, and lanterns up both sides of the way in. */
  function way(r) {
    var sd = -r.turn;
    var s = 30;
    while (s < 110) {
      spot(sd, s, 0.5);
      if (sp[4] > 2.4) {
        break;
      }
      s += 1;
    }
    var tip = s;
    var i;
    if (r.turn > 0) {
      for (i = 0; i < 13; i++) {
        var f = hash2(r.id, 60 + i);
        spot(sd, tip - 5 + 13 * f, (i & 1 ? -0.4 : 1.6) - 1.4 * hash2(r.id, 80 + i));
        Kit.boulder(RK, r, sp[0], wl(tip) + 0.12, sp[2], 0.6 + 1.0 * hash2(r.id, 100 + i), 0.5 + 0.7 * hash2(r.id, 120 + i), i + 3);
      }
      spot(sd, tip + 7, 0.5);
      spot(sd, tip + 7, sp[4] * 0.96);
      r.built.life.push({ kind: 'fork', s: tip + 7, x: sp[0], y: Math.max(sp[1], wl(tip) + 0.5), z: sp[2], h: r.h[0] });
    }
    prow(sd, tip);
    var at = [];
    for (i = 0; i < 5; i++) {
      s = tip - 16 + 21 * i;
      spot(r.turn, s, 0.7);
      at.push([sp[0], Math.max(sp[1], wl(s) + 0.2), sp[2]]);
      if (s > tip + 12) {
        spot(sd, s, 0.7);
        at.push([sp[0], Math.max(sp[1], wl(s) + 0.2), sp[2]]);
      }
    }
    r.built.life.push({ kind: 'way', s: tip, at: at });
  }

  function snowOn(x, y, z, w, d) {
    if (SE.snow) {
      Kit.box(x, y, z, w, 0.16, d, 'white', SNOWC, 4);
    }
  }

  /* ---------------- landmarks ---------------- */

  function bridge(sd, s) {
    r_at(s, 0);
    var y0 = wl(s);
    Kit.pin(pt[0], y0, pt[1], pt[2]);
    span(12.6, 6.4, 2.5, 34, [214, 204, 184], true);
    // Lanterns on the parapets.
    for (var i = -1; i <= 1; i += 2) {
      for (var k = -1; k <= 1; k += 2) {
        Kit.box(i * 11, 8.4 - 0.4, k * 2.35, 0.55, 1.1, 0.55, 'stone', STONE, 1);
        Kit.beam([i * 11, 8.9, k * 2.35], [i * 11, 10.6, k * 2.35], 0.13, 'white', [148, 138, 118]);
        Kit.box(i * 11, 10.6, k * 2.35, 0.46, 0.58, 0.46, 'white', [255, 222, 156, 110], 1);
        Kit.box(i * 11, 11.18, k * 2.35, 0.62, 0.12, 0.62, 'white', [96, 92, 84], 1);
        lamp(i * 11, 10.85, k * 2.35, 1.5);
      }
    }
  }
  function r_at(s, lat) { return R.pin(s, lat, pt); }

  /** One great arch from bank to bank (half span a, crown c above the water), half width hd, out to +-L. */
  function span(a, c, hd, L, col, flood) {
    var arch = function (x) {
      var q = Math.abs(x) / a;
      if (q < 1) {
        return c * Math.pow(1 - Math.pow(q, 2.3), 0.62);
      }
      if (flood) {
        var f = (Math.abs(x) - a - 5.4) / 2.5;
        return Math.abs(f) < 1 ? 1.2 + 2.6 * Math.sqrt(1 - f * f) : -3;
      }
      return -3;
    };
    var top = function (x) { return c + 1.25 - 0.0042 * x * x; };
    var xs = [];
    for (var x = -L; x <= L + 0.01; x += Math.abs(x) < a + 9 ? 1.05 : 3) {
      xs.push(x);
    }
    var m = [0, c, 0];
    for (var i = 0; i < xs.length - 1; i++) {
      var x0 = xs[i];
      var x1 = xs[i + 1];
      var b0 = arch(x0);
      var b1 = arch(x1);
      if (Math.abs(b0 - b1) > 3.2) {
        b0 = b1 = Math.min(b0, b1);
      }
      var t0 = top(x0);
      var t1 = top(x1);
      var shadeK = 0.92 + 0.16 * hash2(i, 5);
      var cl = [col[0] * shadeK, col[1] * shadeK, col[2] * shadeK];
      for (var k = -1; k <= 1; k += 2) {
        var z = k * hd;
        var n = [0, 0, k];
        // Three courses of the wall, the lowest a ring of lighter wedge stones along the arch.
        var r0 = Math.min(b0 + 0.55, t0);
        var r1 = Math.min(b1 + 0.55, t1);
        if (b0 > -2) {
          Kit.face([x0, b0, z * 1.03], [x1, b1, z * 1.03], [x1, r1, z * 1.03], [x0, r0, z * 1.03], 'stone', [col[0] * 1.12, col[1] * 1.10, col[2] * 1.06], 1, 1, null, n);
        }
        var nv = Math.max(1, Math.round((t0 - r0) / 2.2));
        Kit.face([x0, r0, z], [x1, r1, z], [x1, t1, z], [x0, t0, z], 'stone', cl, 1, nv, null, n);
        Kit.face([x0, t0 - 0.12, z * 1.05], [x1, t1 - 0.12, z * 1.05], [x1, t1 + 0.95, z * 1.05], [x0, t0 + 0.95, z * 1.05], 'stone', cl, 1, 1, null, n);
        Kit.face([x0, t0, z * 0.93], [x1, t1, z * 0.93], [x1, t1 + 0.95, z * 0.93], [x0, t0 + 0.95, z * 0.93], 'stone', cl, 1, 1, null, [0, 0, -k]);
        var lid = SE.snow ? SNOWC : [col[0] * 1.1, col[1] * 1.1, col[2] * 1.1];
        Kit.face([x0, t0 + 0.97, z * 0.90], [x1, t1 + 0.97, z * 0.90], [x1, t1 + 1.02, z * 1.08], [x0, t0 + 1.02, z * 1.08], SE.snow ? 'white' : 'stone', lid, 1, 1, null, [0, 1, 0]);
        Kit.face([x0, t0 + 0.88, z * 1.09], [x1, t1 + 0.88, z * 1.09], [x1, t1 + 1.03, z * 1.08], [x0, t0 + 1.03, z * 1.08], SE.snow ? 'white' : 'stone', lid, 1, 1, null, n);
      }
      if (b0 > -2) {
        Kit.face([x0, b0, -hd], [x1, b1, -hd], [x1, b1, hd], [x0, b0, hd], 'stone', [col[0] * 0.62, col[1] * 0.62, col[2] * 0.62], 1, 2, null, [x0 < 0 ? 0.5 : -0.5, -0.8, 0]);
      }
      Kit.face([x0, t0, -hd], [x1, t1, -hd], [x1, t1, hd], [x0, t0, hd], 'concrete', SE.snow ? [214, 220, 232] : [150, 142, 128], 1, 1, null, [0, 1, 0]);
    }
    // Cutwaters where the arch springs.
    for (k = -1; k <= 1; k += 2) {
      for (i = -1; i <= 1; i += 2) {
        Kit.drum(i * (a + 0.9), -1.5, k * hd, 1.15, 0.95, 4.4, 7, 'stone', [col[0] * 0.92, col[1] * 0.92, col[2] * 0.92], 1.4);
        Kit.drum(i * (a + 0.9), 2.9, k * hd, 0.95, 0.05, 0.9, 7, SE.snow ? 'white' : 'stone', SE.snow ? SNOWC : col, 2, 1);
      }
    }
  }

  function waterfall(sd, s) {
    var y = wl(s);
    spot(sd, s, 4.3);
    var top = sp[1];
    sheet(sd, s, 9, 4.9, top + 0.5, 0.1, y - 0.1, 1.0, 1);
    sheet(sd, s - 1.2, 3.4, 4.7, top + 0.3, 0.1, y - 0.1, 0.9, 2);
    sheet(sd, s + 7.6, 2.4, 4.6, top - 0.6, 0.9, y - 0.1, 0.7, 3);
    for (var i = 0; i < 9; i++) {
      var a = -9 + i * 2.3;
      spot(sd, s + a, -0.8 + 2.2 * hash2(i, 3));
      Kit.boulder(RK, R, sp[0], y + 0.1, sp[2], 0.7 + 1.1 * hash2(i, 4), 0.6 + 0.8 * hash2(i, 5), i, 0.85);
    }
    R.built.life.push({ kind: 'boil', side: sd, s: s, w: 5.5, t: -1.5, big: 1 });
  }

  function lighthouse(sd, s) {
    var y = wl(s);
    for (var i = 0; i < 16; i++) {
      var a = i / 16 * Math.PI * 2;
      spot(sd, s + Math.sin(a) * (5.2 + 1.5 * hash2(i, 2)), 2.2 + Math.cos(a) * 3.4);
      Kit.boulder(RK, R, sp[0], Math.max(y, sp[1]) + 0.2, sp[2], 1.2 + 1.1 * hash2(i, 3), 1.0 + 0.6 * hash2(i, 4), i);
    }
    set(sd, s, 2.8);
    var g = Math.max(sp[1], y + 1.0);
    Kit.pin(sp[0], g, sp[2], sp[3] - sd * Math.PI / 2);
    var red = [206, 58, 44];
    var wh = [250, 247, 240];
    Kit.drum(0, -2.5, 0, 3.3, 3.0, 3.3, 14, 'stone', STONE, 1.6);
    var h = 0.8;
    var r0 = 2.15;
    for (i = 0; i < 6; i++) {
      var r1 = r0 - 0.17;
      Kit.drum(0, h, 0, r0, r1, 1.95, 16, 'concrete', i & 1 ? red : wh, 2, 1);
      r0 = r1;
      h += 1.95;
    }
    Kit.drum(0, h, 0, 1.15, 1.75, 0.45, 14, 'concrete', wh, 2, 1);
    Kit.drum(0, h + 0.45, 0, 1.75, 1.75, 0.12, 14, 'steel', [70, 74, 80], 2, 1);
    for (i = 0; i < 10; i++) {
      a = i / 10 * Math.PI * 2;
      Kit.beam([Math.sin(a) * 1.65, h + 0.5, Math.cos(a) * 1.65], [Math.sin(a) * 1.65, h + 1.4, Math.cos(a) * 1.65], 0.07, 'white', [60, 62, 68]);
    }
    Kit.drum(0, h + 1.32, 0, 1.68, 1.68, 0.09, 14, 'white', [60, 62, 68], 2, 1);
    Kit.drum(0, h + 0.5, 0, 0.98, 0.98, 1.6, 10, 'white', [255, 226, 160, 10], 2, 1);
    for (i = 0; i < 5; i++) {
      a = i / 5 * Math.PI * 2;
      Kit.beam([Math.sin(a) * 1.02, h + 0.5, Math.cos(a) * 1.02], [Math.sin(a) * 1.02, h + 2.1, Math.cos(a) * 1.02], 0.09, 'white', [60, 62, 68]);
    }
    Kit.drum(0, h + 2.1, 0, 1.25, 0.12, 1.05, 12, SE.snow ? 'white' : 'metal', SE.snow ? SNOWC : [150, 44, 36], 2, 1);
    Kit.beam([0, h + 3.1, 0], [0, h + 4.1, 0], 0.07, 'white', [50, 50, 54]);
    // Door, windows up the stair, the keeper's cottage and his jetty.
    Kit.face([-0.5, 0.8, 2.2], [0.5, 0.8, 2.2], [0.5, 2.8, 2.06], [-0.5, 2.8, 2.06], 'boards', [92, 60, 44], 1, 1, null, [0, 0, 1]);
    Kit.pane(0, 5.2, 1.86, 0.45, 0.8, 1);
    Kit.pane(0, 9.0, 1.52, 0.4, 0.7, 1);
    R.built.life.push({ kind: 'beam', x: sp[0], y: g + h + 1.3, z: sp[2] });
    set(sd, s + 9, 9, -0.25);
    Kit.house(7.5, 5, 3, { wall: [250, 248, 242], tint: [90, 98, 112], roof: 'slate', front: 'wallA' });
    smoke(sd, s + 9, 9, 7.5 * 0.31, 3 + 2.1 + 1.1);
    jetty(sd, s - 7, 5);
  }

  function windmill(sd, s) {
    set(sd, s, 9.5, -0.95 * sd);
    Kit.drum(0, -2.5, 0, 4.3, 3.9, 4.6, 16, 'stone', STONE, 1.7);
    Kit.drum(0, 2.1, 0, 3.9, 2.55, 8.6, 16, 'boards', [236, 228, 210], 2.2);
    Kit.drum(0, 2.0, 0, 5.1, 5.1, 0.18, 16, 'planks', WOOD, 2, 1);
    for (var i = 0; i < 12; i++) {
      var a = i / 12 * Math.PI * 2;
      Kit.beam([Math.sin(a) * 4.0, 0.3, Math.cos(a) * 4.0], [Math.sin(a) * 5.0, 2.0, Math.cos(a) * 5.0], 0.16, 'white', DARKW);
      Kit.beam([Math.sin(a) * 5.0, 2.1, Math.cos(a) * 5.0], [Math.sin(a) * 5.0, 3.0, Math.cos(a) * 5.0], 0.09, 'white', DARKW);
    }
    Kit.drum(0, 2.95, 0, 5.05, 5.05, 0.1, 16, 'white', DARKW, 2, 1);
    Kit.drum(0, 10.7, 0, 2.85, 2.2, 1.3, 14, SE.snow ? 'white' : 'shake', SE.snow ? SNOWC : [128, 96, 70], 2, 1);
    Kit.drum(0, 12.0, 0, 2.2, 0.1, 1.5, 14, SE.snow ? 'white' : 'shake', SE.snow ? SNOWC : [128, 96, 70], 2, 1);
    Kit.beam([0, 11.4, 1.5], [0, 11.5, 4.0], 0.55, 'planks', DARKW);
    Kit.face([-0.6, 0, 4.05], [0.6, 0, 4.05], [0.6, 2.0, 3.98], [-0.6, 2.0, 3.98], 'boards', [110, 70, 50], 1, 1, null, [0, 0, 1]);
    Kit.pane(0, 4.6, 3.6, 0.7, 1.0, 1);
    Kit.pane(0, 8.0, 3.02, 0.6, 0.8, 1);
    R.built.spin.push({ kind: 'sails', x: sp[0], y: sp[1] + 11.5, z: sp[2], h: sp[3] - sd * Math.PI / 2 - 0.95 * sd, d: 4.1 });
    set(sd, s + 13, 12, 0.2);
    Kit.house(9, 6, 3.4, { wall: [232, 220, 196] });
    smoke(sd, s + 13, 12, 9 * 0.31, 3.4 + 2.5 + 1.1);
  }

  function boathouse(sd, s) {
    var y = wl(s);
    set(sd, s, 1.6, 0, y);
    var red = [168, 62, 48];
    // Over the water on piles, two slips under it.
    for (var i = -2; i <= 2; i++) {
      Kit.drum(i * 2.6, -1.6, 4.4, 0.18, 0.18, 2.5, 6, 'planks', DARKW, 1, 1);
      Kit.drum(i * 2.6, -1.6, 0, 0.18, 0.18, 2.5, 6, 'planks', DARKW, 1, 1);
    }
    var hw = 5.6;
    var m = [0, 3, 0];
    Kit.face([-hw, 0.75, 4.6], [hw, 0.75, 4.6], [hw, 0.95, 4.6], [-hw, 0.95, 4.6], 'planks', WOOD, 4, 1, m);
    Kit.face([-hw, 0.95, -4.4], [hw, 0.95, -4.4], [hw, 0.95, 6.6], [-hw, 0.95, 6.6], 'planks', SE.snow ? [206, 206, 214] : [172, 140, 104], 4, 4, null, [0, 1, 0]);
    Kit.face([-hw, 0.7, 6.6], [hw, 0.7, 6.6], [hw, 0.95, 6.6], [-hw, 0.95, 6.6], 'planks', DARKW, 4, 1, null, [0, 0, 1]);
    // Walls: open slips in the front, boards round them.
    var bays = [[-5.6, -4.6], [-0.7, 0.7], [4.6, 5.6]];
    bays.forEach(function (b) { Kit.face([b[0], 0.95, 4.3], [b[1], 0.95, 4.3], [b[1], 4.3, 4.3], [b[0], 4.3, 4.3], 'boards', red, 1, 2, null, [0, 0, 1]); });
    Kit.face([-hw, 3.5, 4.32], [hw, 3.5, 4.32], [hw, 4.5, 4.32], [-hw, 4.5, 4.32], 'boards', red, 6, 1, null, [0, 0, 1]);
    [[-4.6, -0.7], [0.7, 4.6]].forEach(function (b) {
      Kit.face([b[0], 0.95, 3.2], [b[1], 0.95, 3.2], [b[1], 3.5, 3.2], [b[0], 3.5, 3.2], 'white', [60, 44, 32], 1, 1, null, [0, 0, 1]);
      Kit.beam([b[0], 3.5, 4.36], [b[1], 3.5, 4.36], 0.2, 'white', [240, 236, 226]);
      Kit.beam([b[0], 0.95, 4.36], [b[0], 3.5, 4.36], 0.2, 'white', [240, 236, 226]);
      Kit.beam([b[1], 0.95, 4.36], [b[1], 3.5, 4.36], 0.2, 'white', [240, 236, 226]);
      // A skiff on the rack in each.
      Kit.beam([b[0] + 0.7, 1.5, 3.9], [b[1] - 0.7, 1.5, 3.9], 0.55, 'planks', b[0] < 0 ? [214, 160, 88] : [96, 140, 190]);
      lamp((b[0] + b[1]) / 2, 2.6, 4.2, 2.6);
    });
    for (i = -1; i <= 1; i += 2) {
      Kit.face([i * hw, 0.95, -4.4], [i * hw, 0.95, 4.3], [i * hw, 4.5, 4.3], [i * hw, 4.5, -4.4], 'boards', red, 4, 2, m);
    }
    Kit.roof(0, 4.5, 0, 2 * hw, 8.8, 3.6, 'shake', [140, 112, 88], 'boards', red);
    // A clock turret, a sign of oars, lamps on posts, the landing stage with moored skiffs.
    Kit.box(0, 7.6, 0, 1.5, 1.9, 1.5, 'boards', [240, 236, 226], 1.5);
    Kit.roof(0, 9.5, 0, 1.6, 1.7, 1.1, 'slate', [110, 116, 128], 'white', [240, 236, 226]);
    Kit.beam([-1.6, 5.2, 4.55], [1.6, 6.6, 4.55], 0.14, 'planks', [226, 184, 112]);
    Kit.beam([1.6, 5.2, 4.56], [-1.6, 6.6, 4.56], 0.14, 'planks', [226, 184, 112]);
    Kit.pane(-3, 5.0, 4.4, 0.9, 0.8, 1);
    Kit.pane(3, 5.0, 4.4, 0.9, 0.8, 1);
    for (i = -1; i <= 1; i += 2) {
      Kit.beam([i * 5.3, 0.95, 6.3], [i * 5.3, 3.6, 6.3], 0.13, 'white', [40, 42, 46]);
      Kit.box(i * 5.3, 3.6, 6.3, 0.34, 0.42, 0.34, 'white', [255, 214, 140, 20], 1);
      lamp(i * 5.3, 3.8, 6.3, 2.0);
    }
    jetty(sd, s - 11, 6);
    R.built.life.push({ kind: 'moored', side: sd, s: s - 8, t: -3.0, hull: 0 }, { kind: 'moored', side: sd, s: s + 8.4, t: -2.4, hull: 3 });
  }

  function mill(sd, s) {
    var y = wl(s);
    set(sd, s, 5.4, 0);
    var g = Math.max(sp[1], y + 0.9);
    Kit.pin(sp[0], g, sp[2], sp[3] - sd * Math.PI / 2);
    var ST = [204, 192, 170];
    var hw = 6;
    var hd = 4;
    var h = 7.2;
    var m = [0, 3, 0];
    [[-hw, hd, hw, hd, 4], [hw, -hd, -hw, -hd, 4], [-hw, -hd, -hw, hd, 3], [hw, hd, hw, -hd, 3]].forEach(function (w) {
      Kit.face([w[0], -3, w[1]], [w[2], -3, w[3]], [w[2], h, w[3]], [w[0], h, w[1]], 'stone', ST, w[4], 4, m);
    });
    Kit.roof(0, h, 0, 2 * hw, 2 * hd, 4.2, 'tile', [168, 92, 66], 'stone', ST);
    for (var i = 0; i < 3; i++) {
      Kit.pane(-3.9 + i * 3.9, 4.6, hd + 0.05, 0.95, 1.3, 1);
      Kit.pane(-3.9 + i * 3.9, 1.7, hd + 0.05, 0.95, 1.3, 1);
    }
    // The hoist, a lower wing, the chimney.
    Kit.box(-1.8, h + 0.4, hd - 0.4, 2.0, 2.2, 1.9, 'boards', [150, 108, 76], 1.6);
    Kit.roof(-1.8, h + 2.6, hd - 0.4, 2.2, 2.0, 1.0, 'tile', [168, 92, 66]);
    Kit.beam([-1.8, h + 2.2, hd], [-1.8, h + 2.2, hd + 2.0], 0.2, 'planks', DARKW);
    Kit.beam([-1.8, h + 2.2, hd + 1.8], [-1.8, h - 1.6, hd + 1.8], 0.06, 'white', [190, 170, 130]);
    Kit.box(4.0, h + 1.5, 0, 1.2, 4.6, 1.2, 'stone', [176, 134, 112], 1.2);
    spot(sd, s, 5.4);
    var hh = sp[3] - sd * Math.PI / 2;
    var wx = -7.6 * sd;                 // on the gable that meets you as you come up the river
    R.built.spin.push({ kind: 'wheel', x: sp[0] + Math.cos(hh) * wx, y: y + 2.1, z: sp[2] + Math.sin(hh) * wx, h: hh + Math.PI / 2, d: 0, sd: sd });
    // The leat on its trestle, spilling on the wheel.
    Kit.beam([wx, y - g + 5.0, -7.5], [wx, y - g + 4.8, 0.2], 0.9, 'planks', WOOD);
    for (i = 0; i < 3; i++) {
      Kit.beam([wx - 0.6, y - g - 1, -7 + i * 3], [wx - 0.6, y - g + 4.6, -7 + i * 3], 0.22, 'planks', DARKW);
      Kit.beam([wx + 0.6, y - g - 1, -7 + i * 3], [wx + 0.6, y - g + 4.6, -7 + i * 3], 0.22, 'planks', DARKW);
    }
    Kit.beam([-6 * sd, y - g + 2.1, 0], [wx - 1.4 * sd, y - g + 2.1, 0], 0.4, 'planks', DARKW);
    R.built.life.push({ kind: 'smoke', x: sp[0] + Math.cos(hh) * 4.0, y: g + h + 6.2, z: sp[2] + Math.sin(hh) * 4.0 });
    R.built.life.push({ kind: 'boil', side: sd, s: s - 7.6, w: 2.4, t: -0.8, big: 0.5 });
    set(sd, s + 15 * sd, 9, 0.3);
    Kit.house(7, 5, 3, { wall: [226, 212, 186] });
  }

  /* ---------------- rapids, weirs ---------------- */

  function rapids(r) {
    for (var k = 0; k < 6; k++) {
      var s = r.rapidsAt + 20 + 22 * k;
      r_at(s, r.rocks[k]);
      var y = pt[3];
      Kit.boulder(RK, r, pt[0], y + 0.10, pt[1], 2.0, 2.0, r.id % 31 + k);
      r_at(s + 1.2, r.rocks[k] + 1.5);
      Kit.boulder(RK, r, pt[0], y - 0.05, pt[1], 1.1, 1.0, k + 7);
      r_at(s - 1.6, r.rocks[k] - 1.2);
      Kit.boulder(RK, r, pt[0], y - 0.1, pt[1], 0.85, 0.75, k + 17);
      // More of them on that side of the river, out to the bank: the safe line is the open water.
      var out = r.rocks[k] > 0 ? 1 : -1;
      for (var n = 0; n < 3; n++) {
        r_at(s - 8 + 16 * hash2(k, n + r.id % 89), out * (7.6 + 7.5 * hash2(k + 9, n + r.id % 83)));
        var z = 0.6 + 0.9 * hash2(k + 4, n);
        Kit.boulder(RK, r, pt[0], pt[3] - 0.1, pt[1], z, z * 0.75, k * 3 + n);
      }
    }
  }

  /**
   * A block of masonry in the kit's frame, from x0 (the river's side of it) out to x1, z0 (downstream) to z1, y0 to y1.
   * Its faces are lit as if they looked down the river, so the two sides of a weir are the same stone in any light.
   */
  function block(x0, x1, z0, z1, y0, y1, col, px) {
    var nv = Math.max(1, Math.round((y1 - y0) / px));
    var b = 0.10 * (y1 - y0);
    var o = x1 > x0 ? 1 : -1;
    var top = SE.snow ? SNOWC : [Math.min(255, col[0] * 1.22), Math.min(255, col[1] * 1.22), Math.min(255, col[2] * 1.2)];
    var n = Math.max(1, Math.round(Math.abs(x1 - x0) / px));
    var m = Math.max(1, Math.round((z1 - z0) / px));
    Kit.face([x0, y0, z0], [x1, y0, z0], [x1, y1, z0 + b], [x0 + o * b, y1, z0 + b], 'stone', col, n, nv, null, [0, 0.42, -0.90]);
    Kit.face([x0, y0, z0], [x0, y0, z1], [x0 + o * b, y1, z1 - b], [x0 + o * b, y1, z0 + b], 'stone', col, m, nv, null, [0, 0.52, -0.85]);
    Kit.face([x0, y0, z1], [x1, y0, z1], [x1, y1, z1 - b], [x0 + o * b, y1, z1 - b], 'stone', col, n, nv, null, [0, 0.42, 0.90]);
    Kit.face([x0 + o * b, y1, z0 + b], [x1, y1, z0 + b], [x1, y1, z1 - b], [x0 + o * b, y1, z1 - b], SE.snow ? 'white' : 'stone', top, n, m, null, [0, 1, 0]);
  }

  function weir(r) {
    var s = r.weirAt;
    var U = WEIR_UP;
    r_at(s, 0);
    Kit.pin(pt[0], pt[3], pt[1], pt[2]);
    var wetS = [168, 166, 154];
    var dry = [222, 212, 190];
    var slime = [92, 106, 84];
    var i;
    for (i = -1; i <= 1; i += 2) {
      // The abutments: a heavy wall from below the fall to above it, stepping down the river, wet to the height the spray reaches.
      var w = HALF - 1.2;
      block(i * w, i * (w + 7), -7.4, 3.2, -U - 1.2, -U + 1.1, slime, 3.6);
      block(i * (w + 0.12), i * (w + 7), -7.2, 3.1, -U + 1.1, 0.5, wetS, 3.6);
      block(i * (w + 0.45), i * (w + 7), -6.9, 2.9, 0.5, 1.75, dry, 3.6);
      block(i * (w + 0.10), i * (w + 7), -7.25, 3.15, 1.75, 2.12, [240, 232, 212], 3.4);
      block(i * (w + 0.7), i * (w + 7), -13.0, -7.0, -U - 1.2, -U + 1.0, slime, 3.6);
      block(i * (w + 0.8), i * (w + 7), -12.8, -7.0, -U + 1.0, -0.1, wetS, 3.6);
      block(i * (w + 0.5), i * (w + 7), -13.1, -7.0, -0.1, 0.24, [240, 232, 212], 3.4);
      // A lamp, and the sign that says what this is.
      Kit.beam([i * (w + 1.3), 2.1, -6.0], [i * (w + 1.3), 5.0, -6.0], 0.26, 'planks', [120, 96, 74]);
      Kit.box(i * (w + 1.3), 5.6, -6.0, 0.70, 0.14, 0.70, SE.snow ? 'white' : 'planks', SE.snow ? SNOWC : [70, 62, 56], 1);
      R.built.life.push({ kind: 'post', lat: i * (w + 1.3), y: Kit.world(0, 5.25, 0)[1], s: s - 6.0 });
      var x = i * (w + 3.6);
      var N = [0, 0.3, -0.95];
      Kit.beam([x, 2.1, -6.3], [x, 3.0, -6.3], 0.22, 'planks', [120, 96, 74]);
      sign3(x, 2.75, -6.5, 1.45, [214, 44, 34], N);
      sign3(x, 3.02, -6.56, 0.98, [252, 246, 232], N);
      Kit.face([x - 0.10, 3.50, -6.62], [x + 0.10, 3.50, -6.62], [x + 0.13, 4.10, -6.62], [x - 0.13, 4.10, -6.62], 'white', [30, 28, 30], 1, 1, null, N);
      Kit.face([x - 0.11, 3.20, -6.62], [x + 0.11, 3.20, -6.62], [x + 0.11, 3.40, -6.62], [x - 0.11, 3.40, -6.62], 'white', [30, 28, 30], 1, 1, null, N);
      // A cutwater stands up out of the crest and splits the fall.
      cutwater(i * 8.7, U, wetS, slime);
    }
    R.built.life.push({ kind: 'weir', s: s });
    // A lock-keeper's hut on one end.
    var sd = r.id & 1 ? 1 : -1;
    set(sd, s + 3, 9);
    Kit.house(5, 4, 2.7, { wall: [240, 234, 220], tint: [92, 100, 112], roof: 'slate', chimney: 1 });
    // Broken stone below it, out of the way of the boat.
    for (i = 0; i < 8; i++) {
      var lat = (i & 1 ? 1 : -1) * (6.4 + 6.4 * hash2(i, 5));
      r_at(s - 8.5 - 5.5 * hash2(i, 4), lat);
      Kit.boulder(RK, r, pt[0], pt[3] + 0.05, pt[1], 0.7 + 0.8 * hash2(i, 6), 0.75 + 0.35 * hash2(i, 7), i);
    }
  }
  /** A three-cornered board, point up. */
  function sign3(x, y, z, w, col, n) {
    Kit.face([x - w, y, z], [x + w, y, z], [x + 0.04, y + w * 1.72, z], [x - 0.04, y + w * 1.72, z], 'white', col, 1, 1, null, n);
  }
  function cutwater(x, U, col, low) {
    var y0 = -U - 1;
    var y1 = 0.62;
    var ym = -U + 0.9;
    var h = 0.95;
    var nose = -4.4;
    for (var i = -1; i <= 1; i += 2) {
      // Two faces from the nose back to the shoulders, dark below where the water throws itself at them.
      Kit.face([x, y0, nose], [x + i * h, y0, nose + 2.0], [x + i * h, ym, nose + 2.2], [x, ym, nose + 0.4], 'stone', low, 1, 1, null, [i * 0.25, 0.40, -0.88]);
      Kit.face([x, ym, nose + 0.4], [x + i * h, ym, nose + 2.2], [x + i * h, y1, nose + 2.4], [x, y1, nose + 0.9], 'stone', col, 1, 1, null, [i * 0.25, 0.40, -0.88]);
      Kit.face([x + i * h, y0, nose + 2.0], [x + i * h, y0, 1.4], [x + i * h, y1, 1.2], [x + i * h, y1, nose + 2.4], 'stone', col, 2, 1, null, [i * 0.4, 0.5, -0.77]);
    }
    Kit.face([x - h, y0, 1.4], [x + h, y0, 1.4], [x + h, y1, 1.2], [x - h, y1, 1.2], 'stone', col, 1, 1, null, [0, 0.4, 0.9]);
    var top = SE.snow ? SNOWC : [178, 172, 158];
    Kit.face([x - h - 0.08, y1 + 0.02, nose + 2.3], [x + h + 0.08, y1 + 0.02, nose + 2.3], [x + h + 0.08, y1 + 0.02, 1.3], [x - h - 0.08, y1 + 0.02, 1.3], SE.snow ? 'white' : 'stone', top, 1, 2, null, [0, 1, 0]);
    Kit.tri([x - h - 0.08, y1 + 0.02, nose + 2.3], [x + h + 0.08, y1 + 0.02, nose + 2.3], [x, y1 + 0.02, nose + 0.8], SE.snow ? 'white' : 'stone', top, [x, -9, 0]);
  }

  /* ---------------- the named places ---------------- */

  var signs = {};
  /** An arch of timber over the river with the place's name carved on it. */
  function sign(s) {
    if (s < 8) {
      s = 8;
    }
    r_at(s, 0);
    Kit.pin(pt[0], pt[3], pt[1], pt[2]);
    var w = HALF + 1.4;
    for (var i = -1; i <= 1; i += 2) {
      Kit.beam([i * w, -1.5, 0], [i * w, 9.4, 0], 0.62, 'planks', WOOD);
      Kit.beam([i * w, 6.2, 0], [i * (w - 3.4), 8.9, 0], 0.36, 'planks', DARKW);
      Kit.box(i * w, 9.4, 0, 1.0, 0.3, 1.0, SE.snow ? 'white' : 'planks', SE.snow ? SNOWC : WOOD, 1);
      Kit.box(i * w, 5.0, -0.55, 0.4, 0.55, 0.4, 'white', [255, 214, 140, 20], 1);
      lamp(i * w, 5.3, -0.55, 2.2);
    }
    Kit.beam([-w - 0.8, 8.9, 0], [w + 0.8, 8.9, 0], 0.55, 'planks', WOOD);
    snowOn(0, 9.17, 0, 2 * w + 1.6, 0.6);
    for (i = -1; i <= 1; i += 2) {
      Kit.beam([i * 5.2, 8.7, 0], [i * 5.2, 7.9, 0], 0.09, 'white', [60, 60, 64]);
    }
    R.built.board = { x: pt[0], y: pt[3] + 5.75, z: pt[1], h: pt[2], w: 13.2, tall: 2.2, name: R.dest.name };
  }

  function lake(s) {
    // Far shore: a landing with lamps on one side, an island with one great tree off the line of the boat.
    var sd = R.id & 1 ? 1 : -1;
    var y = wl(s);
    set(sd, s + 20, 1.5, 0, y);
    Kit.box(0, 0.5, 5, 2.4, 0.18, 14, 'planks', SE.snow ? [206, 206, 214] : WOOD, 2.4);
    for (var i = 0; i < 5; i++) {
      Kit.drum(-1.1, -1.5, -1 + i * 3.2, 0.13, 0.13, 3.0, 6, 'planks', DARKW, 1, 1);
      Kit.drum(1.1, -1.5, -1 + i * 3.2, 0.13, 0.13, 3.0, 6, 'planks', DARKW, 1, 1);
    }
    Kit.box(0, 0.68, 10.5, 5.6, 0.1, 4.4, 'planks', SE.snow ? [206, 206, 214] : WOOD, 2.4);
    for (i = -1; i <= 1; i += 2) {
      for (var k = -1; k <= 1; k += 2) {
        Kit.beam([i * 2.4, 0.7, 10.5 + k * 1.8], [i * 2.4, 3.3, 10.5 + k * 1.8], 0.18, 'planks', WOOD);
      }
      lamp(i * 2.2, 2.6, 12.2, 2.0);
      Kit.box(i * 2.2, 2.5, 12.2, 0.3, 0.4, 0.3, 'white', [255, 214, 140, 20], 1);
    }
    Kit.roof(0, 3.3, 10.5, 5.2, 4.4, 1.7, 'shake', [140, 112, 88]);
    set(sd, s + 24, 14);
    Kit.house(11, 7, 5.6, { front: 'wallC', wall: [238, 228, 208] });
    smoke(sd, s + 24, 14, 11 * 0.31, 5.6 + 2.9 + 1.1);
    R.built.life.push({ kind: 'swans', side: -sd, s: s + 18, t: -16 }, { kind: 'moored', side: sd, s: s + 14, t: -8, hull: 1 }, { kind: 'moored', side: sd, s: s + 28, t: -9, hull: 2 },
      { kind: 'sail', side: -sd, s: s + 46, t: -13 }, { kind: 'sail', side: sd, s: s + 64, t: -20 });
  }

  function falls(s) {
    var y = wl(s);
    for (var k = 0; k < 2; k++) {
      var sd = k ? 1 : -1;
      spot(sd, s + 4, 4.5);
      var top = sp[1];
      sheet(sd, s + 4, 17, 5.0, top + 0.6, 0.2, y - 0.1, 1.0, 4 + k);
      sheet(sd, s + 1, 6, 4.8, top + 0.4, -0.6, y - 0.1, 0.95, 8 + k);
      sheet(sd, s + 18, 4, 4.8, top - 0.6, 0.6, y - 0.1, 0.8, 12 + k);
      sheet(sd, s - 9, 2.2, 4.8, top - 1.4, 0.8, y - 0.1, 0.7, 15 + k);
      for (var i = 0; i < 12; i++) {
        spot(sd, s - 12 + i * 2.8, -1.6 + 2.8 * hash2(i + k * 20, 3));
        Kit.boulder(RK, R, sp[0], y + 0.15, sp[2], 0.9 + 1.5 * hash2(i + k * 20, 4), 0.8 + 1.0 * hash2(i + k * 20, 5), i, 0.85);
      }
      R.built.life.push({ kind: 'boil', side: sd, s: s + 4, w: 11, t: -3, big: 2 });
    }
  }

  function gorge(s) {
    var y = wl(s);
    for (var k = 0; k < 5; k++) {
      var sd = k & 1 ? 1 : -1;
      var q = s - 44 + k * 26;
      spot(sd, q, 4.4);
      sheet(sd, q, 1.6 + 1.6 * hash2(k, 2), 4.8, sp[1] + 0.2, 0.7, y - 0.1, 0.78, 20 + k);
      R.built.life.push({ kind: 'boil', side: sd, s: q, w: 2.4, t: -1.2, big: 0.5 });
    }
    for (var i = 0; i < 22; i++) {
      var sd2 = i & 1 ? 1 : -1;
      spot(sd2, s - 70 + i * 7, -1.2 + 2.4 * hash2(i, 3));
      Kit.boulder(RK, R, sp[0], y + 0.1, sp[2], 0.8 + 1.7 * hash2(i, 4), 0.8 + 1.2 * hash2(i, 5), i, 0.8);
    }
    // A rope bridge high across it.
    r_at(s + 10, 0);
    Kit.pin(pt[0], pt[3], pt[1], pt[2]);
    var last = null;
    for (i = -11; i <= 11; i++) {
      var x = i * 2;
      var yy = 15.5 + 4.5 * (i / 11) * (i / 11);
      if (last) {
        Kit.beam([last[0], last[1], 0], [x, yy, 0], 0.32, 'planks', SE.snow ? [214, 214, 222] : WOOD);
        Kit.beam([last[0], last[1] + 1.1, 0.5], [x, yy + 1.1, 0.5], 0.07, 'white', [150, 124, 88]);
        Kit.beam([x, yy, 0.5], [x, yy + 1.1, 0.5], 0.06, 'white', [150, 124, 88]);
      }
      last = [x, yy];
    }
  }

  /* ---------------- farms and folk ---------------- */

  function jetty(sd, s, len) {
    var y = wl(s);
    set(sd, s, 0.8, 0, y);
    Kit.box(0, 0.55, len / 2 - 0.5, 1.5, 0.14, len, 'planks', SE.snow ? [212, 212, 220] : [176, 146, 112], 1.5);
    for (var i = 0; i <= 2; i++) {
      Kit.drum(-0.75, -1.4, -0.2 + i * (len - 0.8) / 2, 0.11, 0.11, 2.6, 6, 'planks', DARKW, 1, 1);
      Kit.drum(0.75, -1.4, -0.2 + i * (len - 0.8) / 2, 0.11, 0.11, 2.6, 6, 'planks', DARKW, 1, 1);
    }
  }

  var lampN = 0;
  /** A light at the kit's own coordinates: shown as a glow after dark. */
  function lamp(x, y, z, size) {
    R.built.life.push({ kind: 'lamp', p: Kit.world(x, y, z), size: size, i: lampN++ });
  }
  function smoke(sd, s, t, x, y) {
    R.built.life.push({ kind: 'smoke', at: Kit.world(x, y, 0) });
  }

  var WALLS = [[240, 230, 208], [232, 208, 176], [246, 242, 232], [214, 196, 170], [222, 178, 150]];
  var ROOFS = [['tile', [178, 98, 70]], ['slate', [104, 112, 126]], ['shake', [146, 116, 88]], ['tile', [196, 120, 82]]];
  function home(sd, s, t, k, turn, big) {
    spot(sd, s, t);
    if (sp[4] < t + 6) {
      return;
    }
    set(sd, s, t, turn);
    var W = WALLS[Math.floor(hash2(k, 1) * 5)];
    var F = ROOFS[Math.floor(hash2(k, 2) * 4)];
    var w = 8 + 5 * hash2(k, 3);
    var d = 5.6 + 1.6 * hash2(k, 4);
    var h = big ? 5.8 : 3.2 + 2.4 * hash2(k, 5);
    var rh = Kit.house(w, d, h, { wall: W, roof: F[0], tint: F[1], front: h > 4.6 ? 'wallC' : hash2(k, 6) < 0.5 ? 'wallA' : 'wallB' });
    if (hash2(k, 7) < 0.45) {
      smoke(sd, s, t, w * 0.31, h + rh + 1.2);
    }
  }

  var THING = {
    village: function (sd, s) {
      // A church on the rise and houses down to the water.
      set(sd, s + 8, 74, 0.5);
      if (sp[4] > 84) {
        var ST = [214, 204, 182];
        Kit.box(0, -2, 0, 16, 7.6, 7.5, 'stone', ST, 2.4);
        Kit.roof(0, 5.6, 0, 16, 7.5, 5.2, 'slate', [104, 112, 126], 'stone', ST);
        Kit.box(-10, -2, 0, 5.2, 17.5, 5.2, 'stone', ST, 2.4);
        Kit.drum(-10, 15.5, 0, 3.9, 0.1, 10.5, 4, SE.snow ? 'concrete' : 'slate', SE.snow ? SNOWC : [104, 112, 126], 3, 3);
        Kit.beam([-10, 26, 0], [-10, 27.6, 0], 0.16, 'white', [214, 178, 96]);
        for (var i = 0; i < 4; i++) {
          Kit.pane(-5.5 + i * 3.8, 1.2, 3.8, 1.0, 2.9, 1);
        }
        Kit.pane(-10, 9.8, 2.65, 1.3, 2.0, 1);
      }
      for (i = 0; i < 11; i++) {
        home(sd, s - 48 + 100 * hash2(R.id, i + 100), 27 + 38 * hash2(R.id, i + 130), i + R.id % 71, -0.4 + 0.8 * hash2(R.id, i + 160));
      }
      home(sd, s - 14, 13, 3, 0.1, true);
      home(sd, s + 14, 14, 8, -0.1, false);
      jetty(sd, s, 6);
      R.built.life.push({ kind: 'moored', side: sd, s: s + 3.4, t: -3, hull: 0 }, { kind: 'moored', side: sd, s: s - 3.6, t: -3.4, hull: 1 }, { kind: 'gulls', side: sd, s: s, t: 10 });
    },
    farm: function (sd, s) {
      home(sd, s - 12, 30, 5, 0.2, true);
      set(sd, s + 14, 34, -0.3);
      if (sp[4] > 44) {
        Kit.house(17, 9, 5, { wall: [178, 58, 44], front: 'barn', back: 'barn', side: 'boards', gable: 'boards', gcol: [178, 58, 44], roof: 'metal', tint: [170, 172, 178], chimney: 0, lit: 0, steep: 0.5 });
        set(sd, s + 27, 36, 0);
        Kit.drum(0, -2, 0, 2.1, 2.1, 12, 12, 'metal', [206, 210, 216], 2.4);
        Kit.drum(0, 10, 0, 2.15, 0.2, 1.4, 12, SE.snow ? 'white' : 'metal', SE.snow ? SNOWC : [180, 186, 194], 2, 1);
      }
      R.built.life.push({ kind: 'cows', side: sd, s: s - 6, t: 10, n: 6 });
    },
    road: function (sd, s) {
      // A plain road bridge, girders on two piers, and now and then a car.
      r_at(s, 0);
      Kit.pin(pt[0], pt[3], pt[1], pt[2]);
      var L = 44;
      var y = 6.6;
      Kit.box(0, y, 0, 2 * L, 0.5, 6.2, 'concrete', [188, 182, 172], 6, 'street', SE.snow ? [235, 238, 246] : WHITE);
      for (var k = -1; k <= 1; k += 2) {
        Kit.box(0, y - 0.9, k * 2.5, 2 * L, 0.9, 0.35, 'steel', [96, 128, 116], 4);
        for (var i = -14; i <= 14; i++) {
          Kit.box(i * 3, y + 0.5, k * 3.0, 0.14, 0.95, 0.14, 'white', [230, 230, 226], 1);
        }
        Kit.box(0, y + 1.38, k * 3.0, 2 * L, 0.12, 0.12, 'white', [230, 230, 226], 12);
        for (i = -1; i <= 1; i += 2) {
          Kit.box(i * 13.4, -2.2, k * 1.9, 1.1, y + 1.4, 1.1, 'concrete', [190, 184, 172], 2);
        }
      }
      R.built.life.push({ kind: 'car', s: s, y: pt[3] + y + 0.52, L: L });
    },
    cottage: function (sd, s) {
      home(sd, s, 9, R.id % 53, 0.15);
      jetty(sd, s - 5, 5);
      R.built.life.push({ kind: 'moored', side: sd, s: s - 8, t: -2.6, hull: R.id & 3 });
    },
    ruin: function (sd, s) {
      // A keep, half fallen, on a knoll.
      set(sd, s, 44, 0.4);
      if (sp[4] < 60) {
        return;
      }
      var ST = [176, 168, 150];
      Kit.drum(0, -3, 0, 4.6, 4.2, 15, 12, 'stone', ST, 2.2);
      for (var i = 0; i < 7; i++) {
        var a = i / 12 * Math.PI * 2;
        Kit.box(Math.sin(a) * 4.0, 12, Math.cos(a) * 4.0, 1.3, 0.8 + 1.6 * hash2(i, 8), 1.0, 'stone', ST, 1.5);
      }
      for (i = 0; i < 6; i++) {
        Kit.box(6.5 + i * 3.1, -3, -1 + hash2(i, 3), 3.2, 4.2 + 5.5 * hash2(i, 4), 1.5, 'stone', ST, 2);
      }
      R.built.life.push({ kind: 'crows', side: sd, s: s, t: 44, y: 17 });
    },
    herd: function (sd, s) { R.built.life.push({ kind: hash2(R.id, 77) < 0.5 ? 'deer' : 'horses', side: sd, s: s, t: 12, n: 5 }); },
    sheep: function (sd, s) { R.built.life.push({ kind: 'sheep', side: sd, s: s, t: 9, n: 8 }); },
    jetty: function (sd, s) {
      jetty(sd, s, 6);
      R.built.life.push({ kind: 'moored', side: sd, s: s + 3.2, t: -3, hull: (R.id >> 3) & 3 }, { kind: 'angler', side: sd, s: s, t: -4.4 });
    },
    camp: function (sd, s) {
      set(sd, s, 5.5, 0.2);
      // Two canvas tents and a fire.
      for (var i = 0; i < 2; i++) {
        var x = -2.6 + i * 5.0;
        var c = i ? [226, 150, 70] : [96, 148, 176];
        Kit.face([x - 1.5, 0, 1.5], [x - 1.5, 0, -1.7], [x, 1.9, -1.7], [x, 1.9, 1.5], 'concrete', c, 1, 1, [x, 0, 0]);
        Kit.face([x + 1.5, 0, 1.5], [x + 1.5, 0, -1.7], [x, 1.9, -1.7], [x, 1.9, 1.5], 'concrete', c, 1, 1, [x, 0, 0]);
        Kit.tri([x - 1.5, 0, 1.5], [x + 1.5, 0, 1.5], [x, 1.9, 1.5], 'white', [c[0] * 0.5, c[1] * 0.5, c[2] * 0.5], [x, 0, 0]);
      }
      R.built.life.push({ kind: 'fire', p: Kit.world(0.2, 0.2, 3.0) });
    },
    punt: function (sd, s) { R.built.life.push({ kind: 'moored', side: sd, s: s, t: -2.2, hull: 1 }, { kind: 'ducks', side: sd, s: s + 14, t: -3.5 }); },
    hut: function (sd, s) {
      set(sd, s, 6, -0.2);
      Kit.house(5.4, 4, 2.6, { wall: [150, 112, 80], front: 'boards', back: 'boards', side: 'boards', gable: 'boards', gcol: [150, 112, 80], roof: 'shake', tint: [120, 98, 76] });
      smoke(sd, s, 6, 5.4 * 0.31, 2.6 + 1.7 + 1.2);
      jetty(sd, s - 4, 4);
    }
  };

  /* ---------------- things that turn ---------------- */

  var sails = null;
  var wheelM = null;
  function turners() {
    var m = new RMesh(3000, 5000);
    Kit.on(m, null);
    Kit.pin(0, 0, 0, 0);
    for (var i = 0; i < 4; i++) {
      var a = i * Math.PI / 2;
      var ax = Math.sin(a);
      var ay = Math.cos(a);
      var at = function (l, w) { return [ax * l + ay * w, ay * l - ax * w, 0]; };
      Kit.beam(at(0, 0), at(8.6, 0), 0.28, 'planks', DARKW);
      // Canvas on a lattice.
      var p = at(1.6, 0.15);
      var q = at(8.4, 0.15);
      var r = at(8.4, 1.9);
      var t = at(1.6, 1.9);
      Kit.face(p, q, r, t, 'boards', SE.snow ? [226, 226, 230] : [240, 230, 208], 3, 1, null, [0, 0, 1]);
      for (var k = 0; k <= 5; k++) {
        Kit.beam(at(1.6 + k * 1.36, 0.1), at(1.6 + k * 1.36, 1.95), 0.10, 'white', DARKW);
      }
      Kit.beam(at(1.6, 1.92), at(8.4, 1.92), 0.10, 'white', DARKW);
    }
    Kit.drum(0, -0.4, 0, 0.45, 0.45, 0.8, 8, 'white', DARKW, 1, 1);
    sails = m.upload();
    m.reset();
    var R0 = 2.7;
    for (i = 0; i < 12; i++) {
      a = i / 12 * Math.PI * 2;
      var b = (i + 1) / 12 * Math.PI * 2;
      for (k = -1; k <= 1; k += 2) {
        Kit.beam([Math.sin(a) * R0, Math.cos(a) * R0, k * 0.75], [Math.sin(b) * R0, Math.cos(b) * R0, k * 0.75], 0.24, 'planks', DARKW);
        if (i % 2 === 0) {
          Kit.beam([0, 0, k * 0.75], [Math.sin(a) * R0, Math.cos(a) * R0, k * 0.75], 0.18, 'planks', WOOD);
        }
      }
      var c0 = [Math.sin(a) * (R0 - 0.45), Math.cos(a) * (R0 - 0.45)];
      var c1 = [Math.sin(a) * (R0 + 0.35), Math.cos(a) * (R0 + 0.35)];
      Kit.face([c0[0], c0[1], -0.75], [c0[0], c0[1], 0.75], [c1[0], c1[1], 0.75], [c1[0], c1[1], -0.75], 'planks', WOOD, 1, 1, null, [Math.cos(a), -Math.sin(a), 0.2]);
    }
    wheelM = m.upload();
  }

  var vpr = new Float32Array(16);
  function turned(vp, T, ang) {
    // World = place + heading * spin about the frame's own z.
    var c = Math.cos(T.h);
    var s = Math.sin(T.h);
    var ca = Math.cos(ang);
    var sa = Math.sin(ang);
    var x = T.x - cam.x + s * T.d;
    var y = T.y - cam.y;
    var z = T.z - cam.z - c * T.d;
    // Kit at heading 0 put (x, y, z) at (x, y, -z).
    var m = [ca * c, sa, ca * s, -sa * c, ca, -sa * s, -s, 0, c];
    for (var i = 0; i < 4; i++) {
      var a0 = vp[i];
      var a1 = vp[4 + i];
      var a2 = vp[8 + i];
      vpr[i] = a0 * m[0] + a1 * m[1] + a2 * m[2];
      vpr[4 + i] = a0 * m[3] + a1 * m[4] + a2 * m[5];
      vpr[8 + i] = a0 * m[6] + a1 * m[7] + a2 * m[8];
      vpr[12 + i] = a0 * x + a1 * y + a2 * z + vp[12 + i];
    }
    return vpr;
  }

  /* ---------------- drawing ---------------- */

  /** Is any of this mesh within reach and before the lens? Its ball was measured when it was built. */
  function sees(m, r, far) {
    var x = r.x[0] + m.ball[0] - cam.x;
    var y = m.ball[1] - cam.y;
    var z = r.z[0] + m.ball[2] - cam.z;
    var q = far + m.ball[3];
    return x * x + z * z < q * q && x * cam.fwd[0] + z * cam.fwd[2] > -m.ball[3] && R3.sphereVisible(cam.planes, x, y, z, m.ball[3]);
  }

  function inView(r, far) {
    // Any part of the stretch within reach and before the lens.
    for (var i = 0; i <= ROWS; i += 10) {
      var x = r.x[i] - cam.x;
      var z = r.z[i] - cam.z;
      if (x * x + z * z < far * far && x * cam.fwd[0] + z * cam.fwd[2] > -45) {
        return true;
      }
    }
    return false;
  }

  function draw(vp, flat, mirror) {
    var all = Chain.all();
    var far = mirror || 580;
    var n = 0;
    var k;
    if (!mirror) {
      var pr = River.useGround(vp, flat);
      for (k in all) {
        var r = all[k];
        var B = River.shown(r);
        if (B && B.rock && sees(B.rock, r, r.rapidsAt >= 0 ? 260 : 130)) {
          bindMesh(B.rock, 'ground');
          River.off(pr.u, r);
          River.tiles(pr.u, r.x[0], r.z[0], 0.62);
          gl.uniform3f(pr.u.fRock, 0.56, 0.54, 0.50);
          drawIdx(0, B.rock.n);
        }
      }
    }
    pr = River.useSolid(vp, flat, Tex.props);
    var u = pr.u;
    for (k in all) {
      r = all[k];
      B = River.shown(r);
      if (B && B.solid && sees(B.solid, r, mirror && r !== cam.reach ? Math.min(far, 110) : far)) {
        bindMesh(B.solid, 'solid');
        River.off(u, r);
        drawIdx(0, B.solid.n);
        n++;
      }
    }
    for (k in all) {
      r = all[k];
      B = River.shown(r);
      if (B && B.spin && B.spin.length && inView(r, mirror ? 200 : 700)) {
        for (var i = 0; i < B.spin.length; i++) {
          var T = B.spin[i];
          if (!sails) {
            turners();
            pr = River.useSolid(vp, flat, Tex.props);
          }
          gl.uniformMatrix4fv(u.uVP, false, turned(vp, T, T.kind === 'sails' ? spin : wheel * (T.sd || 1)));
          gl.uniform3f(u.uOff, 0, 0, 0);
          gl.uniform1f(u.uFlat, -1e6);
          bindMesh(T.kind === 'sails' ? sails : wheelM, 'solid');
          drawIdx(0, (T.kind === 'sails' ? sails : wheelM).n);
        }
      }
    }
    if (!mirror) {
      boards(vp);
    } else {
      drawFalls(vp, flat);
    }
  }

  function drawFalls(vp, flat) {
    var all = Chain.all();
    var pr = null;
    for (var k in all) {
      var r = all[k];
      var B = River.shown(r);
      if (B && B.fall && sees(B.fall, r, 520)) {
        if (!pr) {
          gl.enable(gl.BLEND);
          gl.depthMask(false);
          gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
          pr = R3.use(P.fall);
          gl.uniformMatrix4fv(pr.u.uVP, false, vp);
          gl.uniform1f(pr.u.uFlat, flat);
          gl.uniform1f(pr.u.uT, (Stage.seconds * 1.0) % 100);
          gl.uniform3f(pr.u.fFoam, lum.foam[0] * 1.04, lum.foam[1] * 1.04, lum.foam[2] * 1.04);
          setFog(pr);
          bindTex(0, Tex.foam, pr.u.uFoamT);
        }
        River.off(pr.u, r);
        gl.bindBuffer(gl.ARRAY_BUFFER, B.fall.vbo);
        gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, B.fall.ibo);
        gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 28, 0);
        gl.vertexAttribPointer(1, 4, gl.FLOAT, false, 28, 12);
        drawIdx(0, B.fall.n);
      }
    }
    if (pr) {
      gl.depthMask(true);
      gl.disable(gl.BLEND);
    }
  }

  /** The names of the places, carved: one small mesh and one picture for each name. */
  function boards(vp) {
    var all = Chain.all();
    for (var k in all) {
      var r = all[k];
      var B = River.shown(r);
      if (!B || !B.board || !inView(r, 500)) {
        continue;
      }
      var b = B.board;
      var S0 = signs[b.name] || (signs[b.name] = carve(b.name));
      if (!B.boardM) {
        var m = new RMesh(24, 36);
        Kit.on(m, null);
        Kit.pin(0, 0, 0, b.h);
        var A = ATLAS.white;
        ATLAS.board = [0, 0, 1, 1];
        for (var s = -1; s <= 1; s += 2) {
          // It faces both ways, the right way round from each.
          Kit.face([-b.w / 2 * -s, 0, s * 0.16], [b.w / 2 * -s, 0, s * 0.16], [b.w / 2 * -s, b.tall, s * 0.16], [-b.w / 2 * -s, b.tall, s * 0.16], 'board', [255, 255, 255, 205], 1, 1, null, [0, 0, s]);
        }
        B.boardM = m.upload();
        B.extra.push(B.boardM);
      }
      var pr = River.useSolid(vp, -1e6, S0);
      gl.uniform3f(pr.u.uOff, b.x - cam.x, b.y - cam.y, b.z - cam.z);
      bindMesh(B.boardM, 'solid');
      drawIdx(0, B.boardM.n);
    }
  }

  function carve(name) {
    var c = document.createElement('canvas');
    c.width = 1024;
    c.height = 128;
    var g = c.getContext('2d');
    g.fillStyle = '#5a3c26';
    g.fillRect(0, 0, 1024, 128);
    var rng = seeded(7);
    for (var i = 0; i < 240; i++) {
      g.fillStyle = rng() < 0.5 ? 'rgba(30,16,8,0.16)' : 'rgba(170,120,76,0.12)';
      g.fillRect(rng() * 900 - 60, rng() * 128, 120 + 420 * rng(), 1 + 2 * rng());
    }
    g.strokeStyle = '#d8b06a';
    g.lineWidth = 4;
    g.strokeRect(10, 9, 1004, 110);
    var size = 84;
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    do {
      g.font = 'bold ' + size + 'px Georgia, serif';
      size -= 4;
    } while (g.measureText(name).width > 930 && size > 30);
    g.fillStyle = 'rgba(20,10,4,0.8)';
    g.fillText(name, 515, 72);
    g.fillStyle = '#ffe2a4';
    g.fillText(name, 512, 68);
    var t = gl.createTexture();
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, c);
    gl.generateMipmap(gl.TEXTURE_2D);
    wrapTex(gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_LINEAR);
    return t;
  }

  /* ---------------- every frame ---------------- */

  function patchAt(r, s, lat, hw, hl, shape, dens, alpha, key, roll, dy) {
    r.pin(s, lat, pt);
    var c = Math.cos(pt[2]);
    var n = Math.sin(pt[2]);
    Water.patch(pt[0] - cam.x, pt[3] - cam.y + (dy || 0.03), pt[1] - cam.z, c * hw, n * hw, -n * hl, c * hl, shape, dens, alpha, key, roll);
  }

  function step(dt, now) {
    spin = (spin + dt * 0.55 * (0.6 + lum.wind * 0.5)) % (Math.PI * 2);
    wheel = (wheel + dt * 0.5) % (Math.PI * 2);
    var all = Chain.all();
    var t = now * 0.001;
    for (var k in all) {
      var r = all[k];
      if (!r.placed || !r.built) {
        continue;
      }
      if (r.rapidsAt >= 0 && r.rocks) {
        var along = F.a.v - r.index * SEG;
        for (var i = 0; i < 6; i++) {
          var s = r.rapidsAt + 20 + 22 * i;
          var gap = (s - along) * G.d;
          if (gap < -14 || gap > 190) {
            continue;
          }
          var lat = r.rocks[i];
          if (gap > 0 && gap < 95 && G.d > 0) {
            var next = i === 0 || along > s - 22;
            if (next) {
              var danger = Math.abs(F.l.v - lat) < 3.6;
              patchAt(r, s, lat, 4.0 + 0.25 * Math.sin(t * 5), 4.0 + 0.25 * Math.sin(t * 5), 2, 0.95, 0.85, danger ? 2 : 1, 0, 0.40);
              // And where to be: a lane of clear water, marked down its middle.
              patchAt(r, s - 3, Bank.safe(lat), 0.55, 13, 3, 0.62, 0.7, 1, 0, 0.10);
            }
          }
        }
      }
    }
  }

  /* ---------------- small words over things ---------------- */

  // Everything a label can say is lettered once, behind the splash: a plate, the kinds of boat, and the figures in both
  // colours. A label is then a few squares cut from that sheet, so a figure that changes every metre costs no lettering
  // and no upload.
  var LW = 512;
  var LH = 176;
  var ROW = 44;
  var CAP = 20;                       // round end of the plate, in sheet pixels
  var text = null;

  function initText() {
    var c = document.createElement('canvas');
    c.width = LW;
    c.height = LH;
    var g = c.getContext('2d');
    text = { tex: gl.createTexture(), names: [], figs: [[], []], vb: gl.createBuffer(), q: new Float32Array(9 * 24), n: 0 };
    g.fillStyle = 'rgba(9,14,22,0.82)';
    g.beginPath();
    g.arc(CAP + 1, 20, 18.5, Math.PI / 2, Math.PI * 1.5);
    g.arc(CAP + 61, 20, 18.5, -Math.PI / 2, Math.PI / 2);
    g.fill();
    g.font = '800 25px -apple-system, Roboto, "Segoe UI", sans-serif';
    g.textAlign = 'left';
    g.textBaseline = 'middle';
    var x = 100;
    var i;
    function put(what, row, colour) {
      var w = Math.ceil(g.measureText(what).width);
      g.fillStyle = colour;
      g.fillText(what, x + 2, row * ROW + 21);
      var at = [x + 2, row * ROW, w];
      x += w + 6;
      return at;
    }
    for (i = 0; i < 3; i++) {
      if (i === 1) {
        x = 2;
      }
      text.names.push(put(Life.KIND[i], i ? 1 : 0, i === 2 ? '#f0b132' : '#e6edf7'));
    }
    for (var k = 0; k < 2; k++) {
      x = 2;
      for (i = 0; i < 11; i++) {
        text.figs[k].push(put(i < 10 ? String(i) : 'm', 2 + k, k ? '#f0b132' : '#e6edf7'));
      }
    }
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, text.tex);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, c);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    wrapTex(gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR);
    gl.bindBuffer(gl.ARRAY_BUFFER, text.vb);
    gl.bufferData(gl.ARRAY_BUFFER, text.q.byteLength, gl.DYNAMIC_DRAW);
    P.text = R3.program('attribute vec4 aP;\nvarying vec2 vUV;\nvoid main() { vUV = aP.zw; gl_Position = vec4(aP.xy, 0.0, 1.0); }\n',
      FS_HP + 'uniform sampler2D uTex;\nuniform float fA;\nvarying vec2 vUV;\nvoid main() { gl_FragColor = texture2D(uTex, vUV) * fA; }\n', ['aP'], ['uTex', 'fA']);
  }

  /** One piece of the sheet: sw wide from (sx, sy), stood at x0..x1 across and y0..y1 up the screen. */
  function piece(sx, sy, sw, x0, x1, y0, y1) {
    var q = text.q;
    var n = text.n;
    var u0 = sx / LW;
    var u1 = (sx + sw) / LW;
    var v0 = sy / LH;
    var v1 = (sy + 40) / LH;
    q[n] = q[n + 12] = q[n + 20] = x0;
    q[n + 1] = q[n + 5] = q[n + 13] = y0;
    q[n + 4] = q[n + 8] = q[n + 16] = x1;
    q[n + 9] = q[n + 17] = q[n + 21] = y1;
    q[n + 2] = q[n + 14] = q[n + 22] = u0;
    q[n + 6] = q[n + 10] = q[n + 18] = u1;
    q[n + 3] = q[n + 7] = q[n + 15] = v1;
    q[n + 11] = q[n + 19] = q[n + 23] = v0;
    text.n += 24;
  }

  /** What kind of boat and how many metres off, over the point (x, y, z) from the camera. */
  function say(vp, kind, metres, x, y, z, alpha) {
    var w = vp[3] * x + vp[7] * y + vp[11] * z;
    if (w < 2 || !text) {
      return;
    }
    var px = (vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w;
    var py = (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w;
    if (Math.abs(px) > 1.05 || py > 0.86 || py < -1) {
      return;
    }
    var fig = text.figs[kind === 2 ? 1 : 0];
    var name = text.names[kind];
    var m = clamp(Math.round(metres), 0, 999);
    var a = m > 99 ? fig[Math.floor(m / 100)] : null;
    var b = m > 9 ? fig[Math.floor(m / 10) % 10] : null;
    var c = fig[m % 10];
    var wide = name[2] + 12 + (a ? a[2] : 0) + (b ? b[2] : 0) + c[2] + 7 + fig[10][2];
    var sx = 1.12 / (window.innerWidth / 2);
    var y1 = py + 40 * 1.12 / (window.innerHeight / 2);
    var at = px - wide / 2 * sx;
    var x0 = at - 15 * sx;
    var x1 = px + (wide / 2 + 15) * sx;
    text.n = 0;
    piece(0, 0, CAP, x0, x0 + CAP * sx, py, y1);
    piece(CAP + 10, 0, 20, x0 + CAP * sx, x1 - CAP * sx, py, y1);
    piece(CAP + 62, 0, CAP, x1 - CAP * sx, x1, py, y1);
    piece(name[0], name[1], name[2], at, at + name[2] * sx, py, y1);
    at += (name[2] + 12) * sx;
    if (a) {
      piece(a[0], a[1], a[2], at, at + a[2] * sx, py, y1);
      at += a[2] * sx;
    }
    if (b) {
      piece(b[0], b[1], b[2], at, at + b[2] * sx, py, y1);
      at += b[2] * sx;
    }
    piece(c[0], c[1], c[2], at, at + c[2] * sx, py, y1);
    at += (c[2] + 7) * sx;
    piece(fig[10][0], fig[10][1], fig[10][2], at, at + fig[10][2] * sx, py, y1);
    var pr = R3.use(P.text);
    gl.uniform1f(pr.u.fA, alpha);
    bindTex(0, text.tex, pr.u.uTex);
    gl.bindBuffer(gl.ARRAY_BUFFER, text.vb);
    gl.bufferSubData(gl.ARRAY_BUFFER, 0, text.q);
    gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 16, 0);
    gl.disable(gl.DEPTH_TEST);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.drawArrays(gl.TRIANGLES, 0, text.n / 4);
    frameStats.draws++;
    frameStats.tris += text.n / 12;
    gl.disable(gl.BLEND);
    gl.enable(gl.DEPTH_TEST);
  }

  return { init: init, keep: keep, build: build, step: step, event: function () {}, draw: draw, drawFalls: drawFalls, labels: function (vp) { Life.labels(vp, say); } };
})();
