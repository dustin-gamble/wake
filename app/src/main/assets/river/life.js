'use strict';

/**
 * Everything alive or drifting: the other boats at the places the game gives them, animals and birds, smoke,
 * lamps, rain, snow, petals, fireflies, spray. Moving solids share one mesh; what drifts in the air shares two
 * small ones (laid over the picture, and added to it as light).
 */
var Life = (function () {
  var D = new Dyn(9000, 26000);
  var AIR = null;
  var GLOW = null;
  var pt = [0, 0, 0, 0];
  var sp = [0, 0, 0, 0, 0];
  var t = 0;
  var HULL = [[245, 197, 24], [232, 87, 60], [53, 208, 186], [111, 140, 255]];
  var KIND = ['KAYAK', 'ROWBOAT', 'SCULLER'];
  var boats = [];
  var herons = {};                   // stretch id -> when it took off
  var otters = {};
  var scared = {};                   // swans
  var over = [];                     // landmarks within reach, for the arrival marks

  /* loose drops: x, y, z (world), vx, vy, vz, age, life, size, kind */
  var NP = 230;
  var PV = new Float32Array(NP * 10);
  var pn = 0;

  var airB = null;
  var glowB = null;
  function init() {
    D.lost();
    AIR = new R3.DynBuffer(6 * 620);
    GLOW = new R3.DynBuffer(6 * 260);
    // Both go to the card in one buffer and one draw: the byte after a corner's place in the picture says which it is.
    for (var q = 0; q < 6 * 260; q++) {
      GLOW.mb.u[q * 20 + 14] = 255;
    }
    airB = new Uint8Array(AIR.mb.buf);
    glowB = new Uint8Array(GLOW.mb.buf);
    gl.bindBuffer(gl.ARRAY_BUFFER, AIR.vbo);
    gl.bufferData(gl.ARRAY_BUFFER, 6 * 880 * 20, gl.DYNAMIC_DRAW);
    P.air = R3.program(VS_HP + 'attribute vec3 aPos;\nattribute vec4 aUV;\nattribute vec4 aCol;\nuniform mat4 uVP;\n' + R3.FOG_GLSL + 'varying vec3 vUV;\nvarying vec4 vCol;\n'
      + 'void main() {\n  gl_Position = uVP * vec4(aPos, 1.0);\n  vUV = aUV.xyz;\n  vCol = vec4(aCol.rgb, aCol.a * (1.0 - fogAmt(aPos)));\n}\n',
      FS_HP + 'uniform sampler2D uTex;\nvarying vec3 vUV;\nvarying vec4 vCol;\nvoid main() {\n  vec4 t = texture2D(uTex, vUV.xy);\n  float a = vCol.a * t.a;\n  gl_FragColor = vec4(vCol.rgb * t.rgb * a, a * (1.0 - vUV.z));\n}\n',
      ['aPos', 'aUV', 'aCol'], ['uVP', 'uTex'].concat(R3.FOG_U));
    for (var i = 0; i < 4; i++) {
      boats[i] = boats[i] || { on: false, kind: 0, pos: new Follow(0.25, 12), lat: new Follow(0.3, 8), speed: 0, phase: 0, hull: 0, seen: -9, gap: 0, x: 0, y: 0, z: 0 };
    }
  }

  function event() {}

  function spawn(x, y, z, vx, vy, vz, life, size, kind) {
    var o = pn * 10;
    pn = (pn + 1) % NP;
    PV[o] = x; PV[o + 1] = y; PV[o + 2] = z;
    PV[o + 3] = vx; PV[o + 4] = vy; PV[o + 5] = vz;
    PV[o + 6] = 0; PV[o + 7] = life; PV[o + 8] = size; PV[o + 9] = kind;
  }
  /** Water thrown up at a world place: n drops, up to v metres a second. */
  function splash(x, y, z, n, v, spread, size) {
    for (var i = 0; i < n; i++) {
      var a = Math.random() * 6.283;
      var k = 0.35 + 0.65 * Math.random();
      spawn(x + Math.cos(a) * spread * 0.4, y + 0.03, z + Math.sin(a) * spread * 0.4, Math.cos(a) * v * 0.55 * k, v * (0.55 + 0.6 * Math.random()), Math.sin(a) * v * 0.55 * k, 0.5 + 0.55 * Math.random(), size * (0.5 + Math.random()), 0);
    }
    spawn(x, y + 0.15, z, 0, v * 0.22, 0, 0.7, size * 16, 1);
  }

  /** White water thrown up in a sheet, away from (dx, dz) the way the boat was going: a rock, or the lip of the weir. */
  function burst(x, y, z, dx, dz, n, v) {
    for (var i = 0; i < n; i++) {
      var a = (Math.random() - 0.5) * 2.6;
      var k = v * (0.45 + 0.6 * Math.random());
      var ca = Math.cos(a);
      var sa = Math.sin(a);
      spawn(x + (Math.random() - 0.5) * 1.2, y + 0.05, z + (Math.random() - 0.5) * 1.2, (dx * ca - dz * sa) * k * 0.55, k * (0.75 + 0.5 * Math.random()), (dx * sa + dz * ca) * k * 0.55,
        0.55 + 0.6 * Math.random(), 0.16 + 0.26 * Math.random(), i % 3 === 0 ? 0 : 2);
    }
  }

  /** Water thrown off the bow as a sheet: many fine drops and a little mist, for `amount` seconds' worth. (ox, oz) is out from the hull, (ax, az) ahead, `carry` the speed of the boat. */
  function sheet(x, y, z, ox, oz, ax, az, amount, carry) {
    for (var q = 0; q < 2; q++) {
      var n = amount * (q ? 44 : 190);
      n = Math.floor(n) + (Math.random() < n % 1 ? 1 : 0);
      for (var i = 0; i < n; i++) {
        var out = (q ? 1.0 : 1.4) + 3.6 * Math.random();
        var on = carry * (0.84 + 0.2 * Math.random());
        var b = Math.random() * 1.6;
        spawn(x - ax * b + ox * b * 0.3, y + 0.05, z - az * b + oz * b * 0.3, ox * out + ax * on, q ? 0.9 + 1.2 * Math.random() : 2.2 + 3.0 * Math.random(), oz * out + az * on,
          q ? 0.5 + 0.35 * Math.random() : 0.35 + 0.3 * Math.random(), q ? 0.4 + 0.4 * Math.random() : 0.035 + 0.05 * Math.random(), q ? 3 : 4);
      }
    }
  }

  /* ---------------- soft pictures in the air ---------------- */

  /** A square that faces the camera. */
  function puff(buf, x, y, z, hw, hh, cell, r, g, b, a, spin) {
    if (buf.mb.nv + 6 > buf.mb.maxVerts || a < 2) {
      return;
    }
    var l = Math.sqrt(x * x + z * z) || 1;
    var rx = -z / l;
    var rz = x / l;
    var c = Math.cos(spin || 0);
    var s = Math.sin(spin || 0);
    var u0 = cell[0] * 255 + 0.6;
    var u1 = cell[2] * 255 - 0.6;
    var v0 = cell[1] * 255 + 0.6;
    var v1 = cell[3] * 255 - 0.6;
    for (var k = 0; k < 6; k++) {
      var sx = k === 0 || k === 3 || k === 5 ? -1 : 1;
      var sy = k === 0 || k === 1 || k === 3 ? -1 : 1;
      var qx = (sx * c - sy * s) * hw;
      var qy = (sx * s + sy * c) * hh;
      buf.fxVert(x + rx * qx, y + qy, z + rz * qx, sx < 0 ? u0 : u1, sy < 0 ? v1 : v0, r, g, b, a);
    }
  }
  /** A thin streak between two points, w wide, seen from the camera. */
  function streak(buf, x0, y0, z0, x1, y1, z1, w, r, g, b, a) {
    if (buf.mb.nv + 6 > buf.mb.maxVerts) {
      return;
    }
    var l = Math.sqrt(x0 * x0 + z0 * z0) || 1;
    var rx = -z0 / l * w;
    var rz = x0 / l * w;
    var C = THINGS.white;
    var u = (C[0] + C[2]) * 127;
    var v = (C[1] + C[3]) * 127;
    buf.fxVert(x0 - rx, y0, z0 - rz, u, v, r, g, b, a);
    buf.fxVert(x0 + rx, y0, z0 + rz, u, v, r, g, b, a);
    buf.fxVert(x1 + rx, y1, z1 + rz, u, v, r, g, b, 0);
    buf.fxVert(x0 - rx, y0, z0 - rz, u, v, r, g, b, a);
    buf.fxVert(x1 + rx, y1, z1 + rz, u, v, r, g, b, 0);
    buf.fxVert(x1 - rx, y1, z1 - rz, u, v, r, g, b, 0);
  }

  /* ---------------- boats ---------------- */

  function takeBoats(dt) {
    for (var i = 0; i < 4; i++) {
      boats[i].on = false;
    }
    for (i = 0; i < G.T.length; i++) {
      var q = G.T[i];
      var b = boats[q[0]];
      if (!b) {
        continue;
      }
      if (G.tAt <= dt * 1.5) {
        if (t - b.seen > 0.5 || b.kind !== q[1]) {
          b.pos.fresh = b.lat.fresh = false;
        }
        b.pos.set(q[2], G.d * q[4]);
        b.lat.set(q[3], 0);
        b.phase = q[5];
      }
      b.on = true;
      b.kind = q[1];
      b.speed = q[4];
      b.hull = q[6];
      b.passed = q[7];
      b.seen = t;
    }
  }

  function drawBoat(b, dt) {
    var pos = b.pos.step(dt);
    var lat = b.lat.step(dt);
    b.phase += dt * (b.kind === 0 ? 2.4 : b.kind === 2 ? 1.7 : 1.3);
    b.gap = (pos - F.a.v) * G.d;
    if (b.gap > 340 || b.gap < -10) {
      b.x = b.z = 0;
      return;
    }
    var W = Chain.walk(cam.reach, pos - cam.reach.index * SEG);
    var r = W.r;
    r.pin(clamp(W.s, 0, SEG), lat, pt);
    var h = pt[2] + (G.d < 0 ? Math.PI : 0);
    var x = b.x = pt[0] - cam.x;
    var y = b.y = pt[3] - cam.y;
    var z = b.z = pt[1] - cam.z;
    var fx = Math.sin(h);
    var fz = -Math.cos(h);
    var c = b.phase / Math.PI;
    c -= Math.floor(c);
    var H = HULL[b.hull] || HULL[0];
    var bob = 0.03 * Math.sin(b.phase * 1.3);
    var v = b.speed;
    var roll = Water.run() * 0.11 + b.hull * 1.7;
    // Farther off it is drawn larger than life, so that from the seat there is someone to catch; alongside it is its true size.
    big = 1 + 0.55 * smoothstep(7, 34, Math.sqrt(x * x + z * z));
    if (b.kind === 0) {
      kayak(x, y + bob, z, h, c, H);
      Water.patch(x - fx * 3.6, y + 0.03, z - fz * 3.6, -fz * 1.5, fx * 1.5, -fx * 3.4, -fz * 3.4, 1, 0.75, 0.8, 0, roll);
    } else {
      rowing(x, y + bob, z, h, c, H, b.kind === 2, v);
      var L = b.kind === 2 ? 5.0 : 4.2;
      Water.patch(x - fx * L, y + 0.03, z - fz * L, -fz * 1.9, fx * 1.9, -fx * 4.0, -fz * 4.0, 1, 0.8, 0.85, 0, roll);
    }
  }

  var big = 1;
  function kayak(x, y, z, h, c, H) {
    D.pin(x, y, z, h, 0.05 * Math.sin(c * 6.283));
    D.q = big;
    D.hull(4.4, 0.36, 0.24, H[0], H[1], H[2], true);
    // A blade each side in turn, drawn back while it is under.
    var a = c * Math.PI * 2;
    var tilt = 0.62 * Math.cos(a);
    var sw = Math.sin(a) * (Math.cos(a) > 0 ? 1 : -1);
    var cx = 0;
    var cy = 0.72 + 0.05 * Math.abs(Math.sin(a));
    var cz = 0.42;
    var dx = Math.cos(tilt) * 1.08;
    var dy = -Math.sin(tilt) * 1.0;
    var side = Math.cos(a) > 0 ? 1 : -1;
    var dz = side * 0.55 * Math.cos(clamp(Math.abs(sw), 0, 1) * Math.PI) * 0.8;
    var rx = dx;
    var ry = dy;
    D.person(0.16, -0.25, 1, 0.12, cx + rx * 0.33, cy + ry * 0.33, cz + dz * 0.33, cx - rx * 0.33, cy - ry * 0.33, cz - dz * 0.33, 44, 56, 74, 240, 120, 44, false);
    D.tube(cx - rx, cy - ry, cz - dz, cx + rx, cy + ry, cz + dz, 0.022, 0.022, 5, 224, 226, 230);
    for (var s = -1; s <= 1; s += 2) {
      var bx = cx + s * rx * 1.18;
      var by = cy + s * ry * 1.18;
      var bz = cz + s * dz * 1.1;
      D.quad(cx + s * rx * 0.98, cy + s * ry * 0.98 - 0.09, cz + s * dz, bx, by - 0.09, bz, bx, by + 0.09, bz, cx + s * rx * 0.98, cy + s * ry * 0.98 + 0.09, cz + s * dz, 0, 0.3, -1, H[0], H[1], H[2], 255);
    }
  }

  function rowing(x, y, z, h, c, H, scull, v) {
    var drive = c < 0.42;
    var q = drive ? smooth01(c / 0.42) : 1 - smooth01((c - 0.42) / 0.58);
    D.pin(x, y, z, h, 0);
    D.q = big;
    if (scull) {
      D.hull(7.6, 0.33, 0.20, H[0], H[1], H[2], true);
    } else {
      D.hull(4.4, 0.72, 0.42, H[0], H[1], H[2], false);
      D.box(0, 0.26, 1.2, 1.1, 0.05, 0.26, 176, 132, 86, 255);
      D.box(0, 0.26, -1.3, 1.1, 0.05, 0.30, 176, 132, 86, 255);
    }
    var lw = scull ? 0.80 : 0.74;
    var ly = scull ? 0.38 : 0.50;
    var out = scull ? 1.95 : 1.75;
    var inb = scull ? 0.78 : 0.68;
    var ph = lerp(0.86, -0.50, q);               // the blade: well toward the bow at the catch, past square at the finish
    var cp = Math.cos(ph);
    var sn = Math.sin(ph);
    var dip = drive ? -0.10 * smoothstep(0, 0.12, c) * smoothstep(0.42, 0.36, c) - 0.03 : 0.30 * smoothstep(0.42, 0.52, c) * smoothstep(1.0, 0.92, c);
    var slide = scull ? 0.38 * (1 - q) : 0.06 * (1 - q);
    var hz = -inb * sn;
    var hy = ly + 0.16 - dip * 0.35;
    var seat = 0.42 - slide;
    D.person(scull ? 0.24 : 0.32, seat, -1, lerp(0.52, -0.30, smooth01(q)), lw - inb * cp, hy, hz, -(lw - inb * cp), hy, hz, scull ? 238 : 232, scull ? 240 : 226, scull ? 244 : 210, scull ? 208 : 200, scull ? 60 : 72, scull ? 52 : 56, true);
    for (var s = -1; s <= 1; s += 2) {
      var bx = s * (lw + out * cp);
      var bz = out * sn;
      D.tube(s * (lw - inb * cp), hy, hz, bx, dip + 0.02, bz, 0.026, 0.022, 5, 226, 196, 150);
      if (scull) {
        D.tube(s * 0.3, 0.20, 0, s * lw, ly, 0, 0.018, 0.018, 4, 190, 194, 200);
        D.tube(s * 0.3, 0.20, -0.5, s * lw, ly, 0, 0.018, 0.018, 4, 190, 194, 200);
      }
      // Square in the water, flat coming back.
      var up = drive ? 0.11 : 0.02;
      var fw = drive ? 0.01 : 0.11;
      var ex = s * (lw + (out + 0.46) * cp);
      var ez = (out + 0.46) * sn;
      var ey = dip - 0.02;
      D.quad(bx, dip - up, bz - fw, ex, ey - up, ez - fw, ex, ey + up, ez + fw, bx, dip + up, bz + fw, 0, 0.5, -0.8, H[0], H[1], H[2], 255);
      // The puddle it leaves, falling behind.
      var age = drive ? 0 : (c - 0.42) * 2.4;
      if (!drive) {
        var pz = out * Math.sin(-0.50) - v * age;
        var px = s * (lw + out * 0.88);
        var wx = x + px * D.c + pz * D.s;
        var wz = z + px * D.s - pz * D.c;
        var R = 0.35 + 0.5 * age;
        Water.patch(wx, y + 0.03, wz, R, 0, 0, R, 2, 0.75, 0.8 * (1 - age / 1.5), 0, 0);
      }
    }
  }

  /* ---------------- creatures ---------------- */

  /** A bird on the wing: body on a card, two wings that beat. heading: the way it flies. */
  function bird(x, y, z, heading, beat, size, body, wing, r, g, b, plain) {
    var l = Math.sqrt(x * x + z * z) || 1;
    // Which way across the picture it is going.
    var across = Math.sin(heading) * -z / l - Math.cos(heading) * x / l;
    var up = Math.sin(beat);
    // Seen from behind it is short and slim, side on it is its full length. It rises a little on each pull of its wings.
    y -= 0.05 * size * up;
    D.card(x, y - body[5] * size * 0.42, z, body[4] * size * lerp(0.30, 1, Math.min(1, Math.abs(across) * 1.2)), body[5] * size * 0.84, body, across < 0, plain ? 255 : r, plain ? 255 : g, plain ? 255 : b);
    var m = D.m;
    if (!m.room(12, 24)) {
      return;
    }
    var span = wing[4] * size * 0.62;
    var ch = wing[5] * size * 0.9;
    // The arm, then the hand, which hangs back: it trails up on the way down and folds in on the way up.
    var a = 0.10 + 0.62 * up;
    var h = a - 0.62 * Math.cos(beat);
    var fold = 1 - 0.28 * Math.max(0, Math.cos(beat));
    var x1 = span * 0.46 * Math.cos(a);
    var y1 = span * 0.46 * Math.sin(a);
    var x2 = x1 + span * 0.54 * fold * Math.cos(h);
    var y2 = y1 + span * 0.54 * fold * Math.sin(h);
    var sweep = -0.30 * ch * (1 - fold) * 3;
    var e = 0.002;
    var u0 = wing[0] + e;
    var um = lerp(wing[0], wing[2], 0.46);
    var u2 = wing[2] - e;
    var va = wing[3] - e;
    var vb = wing[1] + e;
    D.pin(x, y, z, heading, 0);
    for (var s = -1; s <= 1; s += 2) {
      var q = D.v(0, 0.02 * size, -ch * 0.5, 0, 1, 0, r, g, b, 255, u0, va, 1);
      D.v(s * x1, y1, -ch * 0.52, 0, 1, 0, r, g, b, 255, um, va, 1);
      D.v(s * x1, y1, ch * 0.46, 0, 1, 0, r, g, b, 255, um, vb, 1);
      D.v(0, 0.02 * size, ch * 0.5, 0, 1, 0, r, g, b, 255, u0, vb, 1);
      D.v(s * x2, y2, -ch * 0.55 + sweep, 0, 1, 0, r, g, b, 255, u2, va, 1);
      D.v(s * x2, y2, ch * 0.35 + sweep, 0, 1, 0, r, g, b, 255, u2, vb, 1);
      m.quad(q, q + 1, q + 2, q + 3);
      m.quad(q + 1, q + 4, q + 5, q + 2);
    }
  }

  function herd(L, r, cells, scale, gap) {
    for (var i = 0; i < L.n; i++) {
      var h = hash2(r.id + i, L.s | 0);
      var g = hash2(r.id + i, (L.s | 0) + 31);
      // Two of them have come down to drink.
      var back = i < 2 ? 1.6 + 2.6 * g : L.t + g * 22;
      Bank.spot(r, L.side, clamp(L.s + (i < 2 ? i * 5 - 2.5 : (h - 0.5) * gap * L.n * 0.7), 2, 398), back, sp);
      if (sp[4] < back + 2) {
        continue;
      }
      var C = cells[Math.floor(g * 7.99) % cells.length];
      var nod = Math.sin(t * 0.7 + i * 2.1) > 0.4 ? 0.02 : 0;
      D.card(sp[0] - cam.x, sp[1] - cam.y - 0.05, sp[2] - cam.z, C[4] * scale, C[5] * scale * (1 - nod), C, h < 0.5, 255, 252, 246);
    }
  }

  function floating(L, r, cell, n, scale, spread, calm) {
    for (var i = 0; i < n; i++) {
      var h = hash2(r.id + i * 7, L.s | 0);
      var g = hash2(r.id + i * 7, (L.s | 0) + 11);
      var drift = Math.sin(t * 0.13 + i * 2 + h * 6) * 1.1;
      Bank.spot(r, L.side, clamp(L.s + (h - 0.5) * spread * n + drift, 2, 398), L.t - g * 2.2, sp);
      var y = r.y[clamp(Math.round(L.s / STEP), 0, ROWS)] - cam.y;
      var x = sp[0] - cam.x;
      var z = sp[2] - cam.z;
      var C = Array.isArray(cell[0]) ? cell[i % cell.length] : cell;
      D.card(x, y - 0.05 + 0.02 * Math.sin(t * 1.7 + i), z, C[4] * scale, C[5] * scale, C, Math.cos(t * 0.13 + i * 2 + h * 6) * (g < 0.5 ? 1 : -1) < 0, 255, 255, 255);
      if (x * x + z * z < 70 * 70) {
        Water.patch(x, y + 0.02, z, C[4] * scale * 0.8, 0, 0, C[4] * scale * 0.5, 2, 0.5, 0.45, 0, i);
      }
    }
  }

  function gapTo(r, s) { return (r.index * SEG + s - F.a.v) * G.d; }

  function heron(r) {
    var gap = gapTo(r, r.markAt);
    if (gap < 23 && gap > 0 && herons[r.id] === undefined) {
      herons[r.id] = t;
    }
    var off = herons[r.id];
    var sd = r.markSide;
    if (off === undefined || t - off > 60 && gap > 60) {
      r.pin(r.markAt, sd * WADE, pt);
      var y = pt[3] - 0.16 - cam.y;
      var C = THINGS.heron;
      var strike = Math.max(0, Math.sin(t * 1.3) - 0.85) * 1.2;
      D.card(pt[0] - cam.x, y, pt[1] - cam.z, C[4] * 3.7, C[5] * 3.7 * (1 - strike), C, sd > 0, 255, 255, 255);
      Water.patch(pt[0] - cam.x, y + 0.18, pt[1] - cam.z, 0.8, 0, 0, 0.6, 2, 0.5, 0.5, 0, 1);
      return;
    }
    var a = t - off;
    if (a > 14) {
      return;
    }
    if (a < 0.1) {
      r.pin(r.markAt, sd * WADE, pt);
      splash(pt[0], pt[3], pt[1], 14, 2.8, 0.9, 0.06);
    }
    // Right across the bow, low and slow and huge, then up the river ahead and away over the trees on the far side.
    course(r, sd, a + 0.12);
    var x1 = pt[0];
    var z1 = pt[1];
    course(r, sd, a);
    var lift = Math.min(1, a / 0.7);
    bird(pt[0] - cam.x, pt[3] - cam.y + 1.5 * lift + 0.42 * a + 0.045 * a * a, pt[1] - cam.z, Math.atan2(x1 - pt[0], pt[1] - z1), a < 1.2 ? a * 11 : 13.2 + (a - 1.2) * 5.6, 3.9, THINGS.heronb, THINGS.wing, 255, 255, 255);
    if (a < 1.6) {
      Water.patch(pt[0] - cam.x, pt[3] - cam.y + 0.03, pt[1] - cam.z, 1.1 + a, 0, 0, 0.9 + a, 2, 0.7, 0.7 * (1 - a / 1.6), 0, a);
    }
  }
  var WADE = HALF - 4.6;
  function course(r, sd, a) {
    var W = Chain.walk(r, r.markAt + G.d * (0.3 * a + 0.50 * a * a));
    W.r.pin(clamp(W.s, 0, SEG), sd * lerp(WADE, -HALF - 7, smoothstep(0.1, 8, a)), pt);
  }

  function otter(r) {
    var gap = gapTo(r, r.markAt);
    if (gap < 17 && otters[r.id] === undefined) {
      otters[r.id] = t;
      r.pin(r.markAt, r.markSide * (HALF * 0.5 + 1.5), pt);
      splash(pt[0], pt[3], pt[1], 22, 3.4, 2.4, 0.07);
    }
    var off = otters[r.id];
    var gone = off !== undefined ? t - off : -1;
    for (var i = 0; i < 3; i++) {
      // Once they have gone under they come up again beside the boat and keep it company for a while.
      var play = gone > PLAY && gone < 21;
      if (play) {
        var W = Chain.walk(r, (F.a.v + G.d * (6.8 + i * 2.3 + 0.9 * Math.sin(gone * 0.5 + i))) - r.index * SEG);
        W.r.pin(clamp(W.s, 0, SEG), G.d * cam.lat + r.markSide * (4.9 + i * 1.1 + 0.4 * Math.sin(gone * 0.7 + i * 2)), pt);
      } else {
        r.pin(r.markAt + (i - 1) * 2.6 + Math.sin(t * 0.4 + i * 2) * 0.7, r.markSide * (HALF * 0.42 + i * 2.1), pt);
      }
      var x = pt[0] - cam.x;
      var y = pt[3] - cam.y;
      var z = pt[1] - cam.z;
      // Two swim and dive in turn, the middle one stands up in the water to look at you; near you, all go under.
      var st = gone >= 0 ? 0.7 + gone * 0.45 + i * 0.02 : i === 1 ? 0.2 : (t * 0.18 + i * 0.33) % 1;
      if (play) {
        st = gone > 19 ? 0.7 + (gone - 19) * 0.4 : ((gone - PLAY) * 0.27 + i * 0.31) % 1.12;
        if (gone - PLAY < i * 0.5) {
          continue;
        }
      } else if (gone > 26) {
        st = (t * 0.10 + i * 0.4) % 1;
      }
      if (st > 1) {
        continue;
      }
      if (st < 0.70) {
        var C = i === 1 && !play ? THINGS.ottup : THINGS.otter;
        var k = play ? 3.3 : i === 1 ? 2.8 : 3.4;
        D.card(x, y - (play ? 0.16 : 0.10) + 0.05 * Math.sin(t * 3 + i), z, C[4] * k, C[5] * k, C, r.markSide > 0, 255, 250, 244);
        Water.patch(x, y + 0.03, z, 1.4, 0, 0, 1.0, 2, 0.42, 0.42, 0, i);
      } else if (st < 0.82) {
        // Tail up.
        C = THINGS.otter;
        k = play ? 3.3 : 3.4;
        D.card(x, y - 0.33 * k + (st - 0.7) * -7, z, C[4] * k, C[5] * k, C, r.markSide > 0, 255, 250, 244, 0.9);
        Water.patch(x, y + 0.03, z, 1.3, 0, 0, 1.0, 0, 0.6, 0.6, 0, i);
      } else {
        var R = (play ? 0.5 : 0.9) + (st - 0.82) * (play ? 5 : 9);
        Water.patch(x, y + 0.03, z, R, 0, 0, R, 2, 0.5, 0.55 * (1 - (st - 0.82) / 0.18), 0, i);
      }
    }
  }

  var PLAY = 2.4;                    // seconds they are under before they come up by the oar

  function swans(L, r) {
    var key = r.id + ':' + L.s;
    var gap = gapTo(r, L.s);
    if (gap < 19 && scared[key] === undefined) {
      scared[key] = t;
    }
    var off = scared[key];
    if (off === undefined || off < t - 90) {
      floating(L, r, THINGS.swan, 2, 1.65, 1.9);
      return;
    }
    var a = t - off;
    if (a > 12) {
      return;
    }
    for (var i = 0; i < 2; i++) {
      // A long run along the water, then up.
      var W = Chain.walk(r, L.s + G.d * (2 + 3 * a + 0.75 * a * a) + i * 2.6);
      W.r.pin(clamp(W.s, 0, SEG), -L.side * -(HALF + L.t * 0.6 - i * 1.7) * (1 - 0.02 * a), pt);
      var y = Math.max(0.35, (a - 2.6) * 1.9);
      bird(pt[0] - cam.x, pt[3] - cam.y + y, pt[1] - cam.z, pt[2] + (G.d < 0 ? Math.PI : 0), a * 9 + i, 1.75, THINGS.swanb, THINGS.swanw, 255, 255, 255);
      if (a < 2.8) {
        Water.patch(pt[0] - cam.x, pt[3] - cam.y + 0.03, pt[1] - cam.z, 0.9, 0, 0, 0.9, 0, 0.8, 0.8, 0, a);
      }
    }
  }

  /* ---------------- everything on one stretch ---------------- */

  function plume(x, y, z, seed, k) {
    // Smoke from a chimney: eight puffs, each older than the last, leaning with the wind.
    if (x * x + z * z > 420 * 420) {
      return;
    }
    var c = lum.sky;
    var s = lum.sun;
    var r = Math.min(255, (c[0] * 1.0 + s[0] * 0.40) * 235);
    var g = Math.min(255, (c[1] * 1.0 + s[1] * 0.40) * 235);
    var b = Math.min(255, (c[2] * 1.0 + s[2] * 0.40) * 235);
    for (var i = 0; i < 8; i++) {
      var a = (t * 0.10 + i / 8 + seed) % 1;
      var w = a * a * 9 * lum.wind;
      puff(AIR, x + w * 0.9 + Math.sin(a * 5 + seed * 9) * 0.5, y + a * 8.5, z + w * 0.4, (0.45 + a * 2.1) * k, (0.45 + a * 1.9) * k, THINGS.smoke, r, g, b, 120 * smooth01(a * 8) * (1 - a) * (1 - a), seed * 6 + a * 1.4 + i);
    }
  }

  function boil(L, r) {
    Bank.spot(r, L.side, clamp(L.s, 1, 399), L.t, sp);
    var y = r.y[clamp(Math.round(L.s / STEP), 0, ROWS)] - cam.y;
    var x = sp[0] - cam.x;
    var z = sp[2] - cam.z;
    if (x * x + z * z > 330 * 330) {
      return;
    }
    var c = Math.cos(sp[3]);
    var n = Math.sin(sp[3]);
    for (var i = 0; i < 3; i++) {
      var k = 1 + 0.06 * Math.sin(t * 3 + i * 2);
      Water.patch(x - c * L.side * i * 0.8, y + 0.04 + i * 0.01, z - n * L.side * i * 0.8, c * (2.0 + i * 0.9) * k, n * (2.0 + i * 0.9) * k, -n * L.w * 0.62, c * L.w * 0.62, 0, 0.95 - i * 0.14, 1, 0, Water.run() * 0.12 + i * 2 + t * 0.12);
    }
    var fr = Math.min(255, lum.foam[0] * 236);
    var fg = Math.min(255, lum.foam[1] * 236);
    var fb = Math.min(255, lum.foam[2] * 240);
    var N = L.big >= 2 ? 12 : L.big >= 1 ? 8 : 4;
    for (i = 0; i < N; i++) {
      var a = (t * 0.17 + i / N) % 1;
      var u = (hash2(i, 3) - 0.5) * L.w * 1.3;
      var m = (0.9 + 3.0 * a) * (0.7 + 0.5 * L.big);
      puff(AIR, x - n * u - c * L.side * a * 3.2, y + 0.5 + a * (2.4 + 2.6 * L.big), z + c * u - n * L.side * a * 3.2, m, m * 0.8, THINGS.smoke, fr, fg, fb, 78 * smooth01(a * 6) * (1 - a), i * 1.7 + a);
    }
  }

  /** The foot of a weir: mist that stands off the boil, thickest at the sides, and drops thrown clear of it. */
  function weir(L, r) {
    var gap = gapTo(r, L.s);
    if (gap > 330 || gap < -40) {
      return;
    }
    var fr = Math.min(255, lum.foam[0] * 236);
    var fg = Math.min(255, lum.foam[1] * 236);
    var fb = Math.min(255, lum.foam[2] * 240);
    for (var i = 0; i < 10; i++) {
      var a = (t * 0.21 + i * 0.37) % 1;
      var u = -12.6 + 2.8 * i + Math.sin(i * 7 + t * 0.4) * 0.8;
      var mid = Math.abs(u) < 5 ? 0.55 : 1;
      r.pin(L.s - APRON - 1.2 - a * 3.4, u, pt);
      var m = (1.0 + 1.7 * a) * mid;
      puff(AIR, pt[0] - cam.x, pt[3] - cam.y + 0.7 + a * 2.6 * mid, pt[1] - cam.z, m * 1.25, m, THINGS.smoke, fr, fg, fb, 150 * smooth01(a * 5) * (1 - a), i * 1.7 + a);
    }
    if (gap < 90) {
      spray += dtNow * 46;
      while (spray > 1) {
        spray -= 1;
        u = (Math.random() - 0.5) * 27;
        r.pin(L.s - APRON - 0.6 - Math.random() * 1.6, u, pt);
        spawn(pt[0], pt[3] + 0.4, pt[1], (Math.random() - 0.5) * 1.6 - Math.sin(pt[2]) * 1.2, 1.6 + 2.6 * Math.random(), (Math.random() - 0.5) * 1.6 + Math.cos(pt[2]) * 1.2, 0.5 + 0.4 * Math.random(), Math.random() < 0.25 ? 0.26 : 0.05 + 0.05 * Math.random(), Math.random() < 0.25 ? 2 : 4);
      }
    }
  }
  var spray = 0;
  var dtNow = 0;

  /** Two signposts on the point between the arms, each with a board cut to an arrow. The way the rower has picked is lit. */
  function fork(L, r) {
    var gap = gapTo(r, L.s);
    if (G.d < 0 || gap < -30 || gap > 300) {
      return;
    }
    var x = L.x - cam.x;
    var y = L.y - cam.y;
    var z = L.z - cam.z;
    D.pin(x, y, z, L.h, 0);
    var dusk = 0.35 * lum.dark;
    for (var s = -1; s <= 1; s += 2) {
      var lit = (s > 0) === (Chain.next() === r.id || G.on === r.id);
      var top = s > 0 ? 6.3 : 5.0;
      var px = s * 0.6;
      D.tube(px, -0.8, 0, px, top + 0.4, 0, 0.20, 0.16, 7, 196, 168, 132);
      var y0 = top - 1.75;
      var xe = s * 5.0;
      var xt = s * 6.6;
      var ym = (top + y0) / 2;
      // The board, whitewashed, with a dark rim behind it; its point; the arrow on it. Both keep their own light, as cards do.
      D.quad(s * 0.05, y0 - 0.12, -0.18, xe, y0 - 0.12, -0.18, xe, top + 0.12, -0.18, s * 0.05, top + 0.12, -0.18, 0, 1, 0, 74, 52, 38, 255, null, 1);
      D.quad(xe, y0 - 0.12, -0.18, xt + s * 0.2, ym, -0.18, xt + s * 0.2, ym, -0.18, xe, top + 0.12, -0.18, 0, 1, 0, 74, 52, 38, 255, null, 1);
      var R0 = 255;
      var G0 = lit ? 214 : 240;
      var B0 = lit ? 104 : 214;
      D.quad(s * 0.17, y0, -0.24, xe, y0, -0.24, xe, top, -0.24, s * 0.17, top, -0.24, 0, 1, 0, R0, G0, B0, 255, null, 1);
      D.quad(xe, y0, -0.24, xt, ym, -0.24, xt, ym, -0.24, xe, top, -0.24, 0, 1, 0, R0, G0, B0, 255, null, 1);
      var r0 = lit ? 196 : 92;
      var g0 = lit ? 52 : 84;
      var b0 = lit ? 20 : 78;
      D.quad(s * 0.9, ym - 0.24, -0.30, s * 3.7, ym - 0.24, -0.30, s * 3.7, ym + 0.24, -0.30, s * 0.9, ym + 0.24, -0.30, 0, 1, 0, r0, g0, b0, 255, null, 1);
      D.quad(s * 3.5, ym - 0.66, -0.30, s * 5.5, ym, -0.30, s * 5.5, ym, -0.30, s * 3.5, ym + 0.66, -0.30, 0, 1, 0, r0, g0, b0, 255, null, 1);
      if (SE.snow) {
        D.box(s * 2.5, top + 0.10, -0.14, 4.9, 0.16, 0.34, 244, 248, 255, 255);
      }
      if (lit) {
        var pl = 0.85 + 0.15 * Math.sin(t * 3);
        puff(GLOW, x + D.c * s * 3.2, y + ym, z + D.s * s * 3.2, 5.4, 3.2, THINGS.spark, 255, 184, 84, (58 + 110 * dusk) * pl);
      }
    }
  }

  /** Lanterns on both sides of one arm. Those of the way ahead burn, by day too, and there is light in the air over it. */
  function way(L, r) {
    var gap = gapTo(r, L.s);
    if (G.d < 0 || gap < -90 || gap > 260) {
      return;
    }
    var lit = Chain.next() === r.id || G.on === r.id;
    var k = 0.55 + 0.45 * lum.dark;
    for (var i = 0; i < L.at.length; i++) {
      var P0 = L.at[i];
      var x = P0[0] - cam.x;
      var y = P0[1] - cam.y;
      var z = P0[2] - cam.z;
      D.pin(x, y, z, 0, 0);
      D.tube(0, -0.6, 0, 0, 2.7, 0, 0.10, 0.08, 5, 176, 146, 110);
      D.quad(-0.27, 2.7, 0, 0.27, 2.7, 0, 0.27, 3.32, 0, -0.27, 3.32, 0, 0, 1, 0, lit ? 255 : 120, lit ? 222 : 112, lit ? 140 : 104, 255, null, 1);
      D.quad(0, 2.7, -0.27, 0, 2.7, 0.27, 0, 3.32, 0.27, 0, 3.32, -0.27, 0, 1, 0, lit ? 255 : 120, lit ? 222 : 112, lit ? 140 : 104, 255, null, 1);
      D.box(0, 3.3, 0, 0.66, 0.12, 0.66, SE.snow ? 238 : 84, SE.snow ? 243 : 70, SE.snow ? 252 : 58, 255);
      if (lit) {
        var f = k * (0.92 + 0.08 * Math.sin(t * 6 + i * 2));
        puff(GLOW, x, y + 3.0, z, 2.6, 2.6, THINGS.spark, 255, 168, 70, 190 * f);
        puff(GLOW, x, y + 3.0, z, 0.8, 0.8, THINGS.spark, 255, 236, 180, 255 * Math.min(1, f + 0.3));
        puff(GLOW, x, 2 * (cam.level - cam.y) - y - 2.6, z, 0.8, 2.2, THINGS.spark, 255, 176, 80, 90 * f);
      }
    }
    if (lit && gap > -40) {
      // Motes in the light over the water of it.
      for (i = 0; i < 16; i++) {
        var a = hash2(i, 31);
        r.pin(clamp(L.s - 24 + 100 * a, 1, 399), (hash2(i, 32) - 0.5) * 24 + Math.sin(t * 0.5 + i) * 1.6, pt);
        var s = 0.22 + 0.16 * hash2(i, 33);
        puff(GLOW, pt[0] - cam.x, pt[3] - cam.y + 1.0 + 3.4 * hash2(i, 34) + Math.sin(t * 0.7 + i * 2), pt[1] - cam.z, s, s, THINGS.spark, 255, 214, 130, 230 * k * (0.5 + 0.5 * Math.sin(t * 1.7 + i * 1.3)));
      }
    }
  }

  /** White thrown up where the river meets the rocks near the boat. */
  function rocks(r) {
    for (var i = 0; i < 6; i++) {
      var gap = gapTo(r, r.rapidsAt + 20 + 22 * i);
      if (gap < -3 || gap > 62) {
        continue;
      }
      if (Math.random() < dtNow * 15) {
        r.pin(r.rapidsAt + 21.2 + 22 * i, r.rocks[i] + (Math.random() - 0.5) * 3.4, pt);
        var sd = Math.random() < 0.5 ? -1 : 1;
        var c = Math.cos(pt[2]);
        var n = Math.sin(pt[2]);
        for (var k = 0; k < 5; k++) {
          var out = sd * (0.4 + 1.3 * Math.random());
          spawn(pt[0], pt[3] + 0.35, pt[1], c * out - n * 0.9, 1.4 + 2.2 * Math.random(), n * out + c * 0.9, 0.45 + 0.4 * Math.random(), k === 0 ? 0.30 + 0.2 * Math.random() : 0.04 + 0.05 * Math.random(), k === 0 ? 2 : 4);
        }
      }
    }
  }

  function life(r, B) {
    if (r.rapidsAt >= 0 && r.rocks) {
      rocks(r);
    }
    if (r.mark === 0) {
      heron(r);
    } else if (r.mark === 5) {
      otter(r);
    }
    for (var i = 0; i < B.life.length; i++) {
      var L = B.life[i];
      switch (L.kind) {
        case 'smoke':
          if (L.at) {
            plume(L.at[0] - cam.x, L.at[1] - cam.y, L.at[2] - cam.z, i * 0.37 % 1, 1);
          } else {
            plume(L.x - cam.x, L.y - cam.y, L.z - cam.z, i * 0.37 % 1, 1.2);
          }
          break;
        case 'lamp':
          if (lum.dark > 0.05) {
            var k = lum.dark * (0.94 + 0.06 * Math.sin(t * 7 + i));
            var x = L.p[0] - cam.x;
            var y = L.p[1] - cam.y;
            var z = L.p[2] - cam.z;
            if (x * x + z * z < 420 * 420) {
              puff(GLOW, x, y, z, L.size, L.size, THINGS.spark, 255, 172, 84, 120 * k);
              puff(GLOW, x, y, z, L.size * 0.26, L.size * 0.26, THINGS.spark, 255, 232, 180, 255 * k);
              // Its light on the water below.
              puff(GLOW, x, 2 * (cam.level - cam.y) - y, z, L.size * 0.5, L.size * 1.5, THINGS.spark, 255, 172, 84, 70 * k);
            }
          }
          break;
        case 'fire':
          var fl = 0.8 + 0.2 * Math.sin(t * 11) * Math.sin(t * 7.3);
          x = L.p[0] - cam.x;
          y = L.p[1] - cam.y;
          z = L.p[2] - cam.z;
          puff(GLOW, x, y + 0.5, z, 0.55, 0.85 * fl, THINGS.spark, 255, 140, 40, 255);
          puff(GLOW, x, y + 0.35, z, 0.35, 0.5 * fl, THINGS.spark, 255, 220, 120, 255);
          puff(GLOW, x, y + 0.6, z, 3.2, 2.6, THINGS.spark, 255, 120, 40, (40 + 90 * lum.dark) * fl);
          plume(x, y + 0.9, z, 0.2, 0.6);
          break;
        case 'post':
          r.pin(L.s, L.lat, pt);
          var done = r.weirDone;
          x = pt[0] - cam.x;
          y = L.y - cam.y;
          z = pt[1] - cam.z;
          var pl = 0.75 + 0.25 * Math.sin(t * 4);
          D.pin(x, y - 0.15, z, pt[2], 0);
          D.box(0, 0, 0, 0.5, 0.5, 0.5, done ? 70 : 255, done ? 226 : 180, done ? 196 : 60, 40);
          puff(GLOW, x, y + 0.1, z, 1.6, 1.6, THINGS.spark, done ? 60 : 255, done ? 226 : 170, done ? 190 : 50, 120 * pl);
          break;
        case 'beam':
          beam(L);
          break;
        case 'moored':
          Bank.spot(r, L.side, clamp(L.s, 1, 399), L.t, sp);
          y = r.y[clamp(Math.round(L.s / STEP), 0, ROWS)] - cam.y + 0.02 * Math.sin(t * 1.1 + i);
          D.pin(sp[0] - cam.x, y, sp[2] - cam.z, sp[3] + 0.12 * Math.sin(t * 0.23 + i) + 0.1, 0.03 * Math.sin(t * 0.9 + i));
          var H = HULL[L.hull & 3];
          D.hull(4.3, 0.7, 0.42, lerp(H[0], 205, 0.35), lerp(H[1], 180, 0.35), lerp(H[2], 150, 0.35), false);
          D.box(0, 0.26, 0.7, 1.1, 0.05, 0.28, 176, 132, 86, 255);
          D.box(0, 0.26, -0.9, 1.1, 0.05, 0.28, 176, 132, 86, 255);
          if (SE.snow) {
            D.box(0, 0.31, 0.7, 1.0, 0.07, 0.26, 238, 243, 252, 255);
            D.box(0, 0.31, -0.9, 1.0, 0.07, 0.26, 238, 243, 252, 255);
          }
          break;
        case 'sail':
          Bank.spot(r, L.side, clamp(L.s, 1, 399), L.t + 5 * Math.sin(t * 0.05 + i), sp);
          y = r.y[clamp(Math.round(L.s / STEP), 0, ROWS)] - cam.y;
          D.pin(sp[0] - cam.x, y, sp[2] - cam.z, sp[3] + 1.1 + 0.2 * Math.sin(t * 0.1 + i), 0.10 + 0.03 * Math.sin(t * 0.7 + i));
          D.hull(4.6, 0.75, 0.45, 244, 244, 240, false);
          D.tube(0, 0.3, 0.6, 0, 6.2, 0.4, 0.05, 0.03, 5, 226, 196, 150);
          D.quad(0.06, 0.95, 0.5, 0.5, 0.85, -2.1, 0.06, 6.0, 0.4, 0.05, 6.0, 0.4, 1, 0.1, 0.2, i & 1 ? 250 : 236, i & 1 ? 248 : 96, i & 1 ? 240 : 70, 255);
          D.quad(-0.05, 0.6, 2.2, 0.3, 0.7, 0.6, 0.05, 4.6, 0.55, 0.04, 4.6, 0.55, 1, 0.1, 0.2, 250, 248, 240, 255);
          D.person(0.42, -1.2, 1, 0.1, 0.35, 0.7, -0.8, -0.3, 0.6, -0.8, 60, 84, 120, 240, 170, 60, true);
          break;
        case 'angler':
          Bank.spot(r, L.side, clamp(L.s, 1, 399), L.t, sp);
          y = r.y[clamp(Math.round(L.s / STEP), 0, ROWS)] - cam.y;
          D.pin(sp[0] - cam.x, y, sp[2] - cam.z, sp[3] - L.side * Math.PI / 2, 0);
          D.box(0, 0.68, -0.3, 0.5, 0.4, 0.4, 96, 74, 54, 255);
          var tw = 0.05 * Math.sin(t * 0.8);
          D.person(1.05, -0.3, 1, 0.12, 0.12, 1.32 + tw * 0.3, 0.32, -0.12, 1.28, 0.22, 74, 92, 70, 160, 120, 66, true);
          D.tube(0.12, 1.32, 0.3, 0.3, 2.9 + tw * 3, 3.6, 0.026, 0.014, 4, 92, 70, 50);
          break;
        case 'cows':
          herd(L, r, COWS, 1.35, 6);
          break;
        case 'sheep':
          herd(L, r, SHEEP, 1.35, 4);
          break;
        case 'deer':
          herd(L, r, DEER, 1.35, 5);
          break;
        case 'horses':
          herd(L, r, HORSE, 1.35, 6);
          break;
        case 'ducks':
          floating(L, r, DUCKS, 5, 1.65, 1.7);
          break;
        case 'swans':
          swans(L, r);
          break;
        case 'king':
          king(L, r);
          break;
        case 'gulls':
        case 'crows':
          if (lum.night > 0.6) {
            break;                       // gone to roost
          }
          Bank.spot(r, L.side, L.s, L.t, sp);
          for (k = 0; k < 6; k++) {
            var a = t * (0.32 + 0.05 * k) + k * 1.9;
            var R = 7 + 5 * hash2(k, 5);
            var cr = L.kind === 'crows' ? 58 : 255;
            bird(sp[0] + Math.sin(a) * R - cam.x, sp[1] - cam.y + (L.y || 7) + 3 * Math.sin(a * 0.7 + k) + k, sp[2] - Math.cos(a) * R - cam.z, a + Math.PI / 2, t * 7 + k * 2, 1.5, THINGS.gull, THINGS.swanw, cr, cr, L.kind === 'crows' ? 66 : 255);
          }
          break;
        case 'car':
          var u = ((t * 9 + r.id % 100) % 320) - 160;
          if (Math.abs(u) < L.L) {
            r.pin(L.s, 0, pt);
            var h = pt[2];
            x = pt[0] + Math.cos(h) * u - cam.x;
            z = pt[1] + Math.sin(h) * u - cam.z;
            D.pin(x, L.y - cam.y, z, h + Math.PI / 2, 0);
            D.box(1.4, 0.3, 0, 1.75, 0.62, 4.1, 204, 58, 48, 255);
            D.box(1.4, 0.92, -0.2, 1.55, 0.58, 2.1, 70, 84, 98, 255);
            D.box(1.4, 1.5, -0.2, 1.5, 0.06, 1.9, 204, 58, 48, 255);
            for (k = 0; k < 4; k++) {
              D.tube(1.4 + (k & 1 ? 0.7 : -0.9), 0.32, k & 2 ? 1.25 : -1.25, 1.4 + (k & 1 ? 0.9 : -0.7), 0.32, k & 2 ? 1.25 : -1.25, 0.32, 0.32, 7, 30, 30, 34);
            }
            puff(GLOW, x + Math.cos(h) * 2.2, L.y - cam.y + 0.7, z + Math.sin(h) * 2.2, 0.9, 0.9, THINGS.spark, 255, 236, 190, 40 + 200 * lum.dark);
          }
          break;
        case 'boil':
          boil(L, r);
          break;
        case 'weir':
          weir(L, r);
          break;
        case 'fork':
          fork(L, r);
          break;
        case 'way':
          way(L, r);
          break;
      }
    }
  }
  var COWS = [THINGS.cow0, THINGS.cow1, THINGS.cow0];
  var SHEEP = [THINGS.sheep0, THINGS.sheep1];
  var DEER = [THINGS.deer];
  var HORSE = [THINGS.horse];
  var DUCKS = [THINGS.drake, THINGS.duck];

  /** A kingfisher: a blue flash low over the water from bank to bank as you come. */
  function king(L, r) {
    var gap = gapTo(r, L.s);
    var C = THINGS.king;
    var key = 'k' + r.id + ':' + L.s;
    if (gap < 22 && scared[key] === undefined) {
      scared[key] = t;
    }
    var off = scared[key];
    Bank.spot(r, L.side, clamp(L.s, 2, 398), 0.4, sp);
    if (off === undefined) {
      D.card(sp[0] - cam.x, sp[1] - cam.y + 1.3, sp[2] - cam.z, C[4] * 2.5, C[5] * 2.5, C, L.side > 0, 255, 255, 255);
      D.pin(sp[0] - cam.x, sp[1] - cam.y, sp[2] - cam.z, 0, 0);
      D.tube(0, -0.6, 0, 0.1, 1.32, 0, 0.05, 0.035, 5, 104, 82, 62);
      return;
    }
    var a = (t - off) / 2.8;
    if (a > 1) {
      return;
    }
    r.pin(clamp(L.s + G.d * 9 * a, 1, 399), L.side * HALF * (1 - 2 * a), pt);
    bird(pt[0] - cam.x, pt[3] - cam.y + 0.9 + 1.2 * Math.abs(a - 0.5), pt[1] - cam.z, pt[2] - L.side * 0.9, t * 26, 2.5, C, THINGS.wing, 60, 170, 235, true);
  }

  function beam(L) {
    // The lamp turns; its light is seen as it sweeps through the haze after sundown.
    var x = L.x - cam.x;
    var y = L.y - cam.y;
    var z = L.z - cam.z;
    var a = t * 0.75;
    var seen = Math.max(0.10, lum.dark);
    var away = 0.5 - 0.5 * (Math.sin(a) * x - Math.cos(a) * z) / (Math.sqrt(x * x + z * z) || 1);
    puff(GLOW, x, y, z, 2.5 + 4 * away * away * seen, 2.5 + 3 * away * away * seen, THINGS.spark, 255, 224, 150, 90 + 165 * away * seen);
    if (seen < 0.2 || GLOW.mb.nv + 24 > GLOW.mb.maxVerts) {
      return;
    }
    var C = THINGS.white;
    var u = (C[0] + C[2]) * 127;
    var v = (C[1] + C[3]) * 127;
    for (var s = -1; s <= 1; s += 2) {
      var dx = Math.sin(a) * s;
      var dz = -Math.cos(a) * s;
      // A blade of light, bright at the lamp and along its middle, gone at its edges and its end.
      for (var k = -1; k <= 1; k += 2) {
        var al = 120 * seen;
        var mx = x + dx * 42;
        var my = y - 0.6;
        var mz = z + dz * 42;
        var ex = mx - dz * 0.8 * k;
        var ez = mz + dx * 0.8 * k;
        var ey = my + 2.6 * k;
        GLOW.fxVert(x, y, z, u, v, 255, 226, 160, al);
        GLOW.fxVert(mx, my, mz, u, v, 255, 226, 160, al * 0.34);
        GLOW.fxVert(ex, ey, ez, u, v, 255, 226, 160, 0);
        GLOW.fxVert(mx, my, mz, u, v, 255, 226, 160, al * 0.34);
        GLOW.fxVert(ex, ey, ez, u, v, 255, 226, 160, 0);
        GLOW.fxVert(x + dx * 150, y - 2, z + dz * 150, u, v, 255, 226, 160, 0);
      }
    }
  }

  /* ---------------- weather and drift ---------------- */

  function drift() {
    var i;
    var lit = season === 3 ? Math.min(1, lum.foam[1] * 1.7) : lum.sky[0] + lum.sun[0] * 0.5;
    var wx = lum.wind;
    // Petals, seeds, leaves or a few flakes always in the air; a fall of snow or rain when the weather says so.
    var N = season === 3 ? 26 : season === 1 ? 14 : 34;
    var col = SEASON_AIR[season];
    var fall = season === 3 ? sky4.n : 0;
    N = Math.round(N + 300 * fall);
    for (i = 0; i < N; i++) {
      var h = hash2(i, 71);
      var g = hash2(i, 72);
      var k = hash2(i, 73);
      var S = 26;
      var fx = (h * S - cam.x + t * (0.5 + wx * 0.8) * (0.7 + g * 0.6) + Math.sin(t * 0.9 + i) * 0.5) % S;
      var fz = (g * S - cam.z + t * 0.35 + Math.cos(t * 0.8 + i * 2) * 0.5) % S;
      fx = (fx + S) % S - S / 2;
      fz = (fz + S) % S - S / 2;
      var fy = 9 - (k * 9 + t * (season === 3 ? 0.9 + 0.5 * g + 0.5 * fall : season === 1 ? 0.10 : 0.55 + 0.3 * g)) % 9 - cam.y + cam.level;
      var x = fx + cam.fwd[0] * 12;
      var z = fz + cam.fwd[2] * 12;
      if (x * cam.fwd[0] + z * cam.fwd[2] < 3.2) {
        continue;
      }
      var c = col[i % col.length];
      var s = season === 3 ? 0.022 + 0.022 * g + 0.032 * fall * (0.6 + g) : season === 1 ? 0.02 : 0.05 + 0.03 * g;
      var turn = t * (1.2 + g) + i;
      puff(AIR, x, fy, z, s * (season === 3 ? 1 : 0.35 + 0.65 * Math.abs(Math.sin(turn))), s, season === 3 || season === 1 ? THINGS.spark : season === 2 ? THINGS.leaf : THINGS.petal, c[0] * lit, c[1] * lit, c[2] * lit, season === 1 ? 150 : 225, turn * 0.7);
    }
    if (season !== 3 && sky4.n > 0.03) {
      N = Math.round(210 * sky4.n);
      var r = Math.min(255, 130 + 110 * lum.fogA[0]);
      for (i = 0; i < N; i++) {
        h = hash2(i, 81);
        g = hash2(i, 82);
        k = hash2(i, 83);
        S = 18;
        fx = ((h * S - cam.x + t * 1.2) % S + S) % S - S / 2 + cam.fwd[0] * 9;
        fz = ((g * S - cam.z) % S + S) % S - S / 2 + cam.fwd[2] * 9;
        if (fx * cam.fwd[0] + fz * cam.fwd[2] < 1.4) {
          continue;
        }
        fy = 8 - (k * 8 + t * (8.5 + g * 2)) % 8 - cam.y + cam.level;
        streak(AIR, fx, fy, fz, fx - 0.09, fy + 0.62, fz, 0.008 + 0.005 * g, r, r, r + 8, 130);
      }
      // Rings where it lands.
      N = Math.round(26 * sky4.n);
      for (i = 0; i < N; i++) {
        var age = (t * 1.7 + hash2(i, 91)) % 1;
        var n = Math.floor(t * 1.7 + hash2(i, 91));
        var dd = 4 + 17 * hash2(i, n);
        var aa = (hash2(i, n + 77) - 0.5) * 1.5 + cam.yaw;
        var R = 0.06 + 0.34 * age;
        Water.patch(Math.sin(aa) * dd, cam.level - cam.y + 0.02, -Math.cos(aa) * dd, R, 0, 0, R, 2, 0.95, 0.75 * (1 - age), 0, 0);
      }
    }
    // Fireflies over the banks on a dry night.
    if (lum.dark > 0.5 && sky4.n < 0.3) {
      N = season === 3 ? 0 : 46;
      for (i = 0; i < N; i++) {
        h = hash2(i, 61);
        g = hash2(i, 62);
        S = 90;
        fz = ((g * S - (F.a.v * G.d)) % S + S) % S + 5;
        var sd = i & 1 ? 1 : -1;
        var lat = sd * (HALF - 3 + 9 * h);
        x = Math.sin(cam.river) * fz + Math.cos(cam.river) * lat + Math.sin(t * 0.7 + i) * 0.8;
        z = -Math.cos(cam.river) * fz + Math.sin(cam.river) * lat + Math.cos(t * 0.6 + i * 2) * 0.8;
        var bl = Math.max(0, Math.sin(t * (0.9 + g) + i * 1.7));
        fy = cam.level - cam.y + 0.9 + 1.8 * hash2(i, 63) + 0.4 * Math.sin(t * 0.8 + i);
        puff(GLOW, x, fy, z, 0.16, 0.16, THINGS.spark, 210, 255, 120, 255 * bl * smoothstep(0.5, 0.8, lum.dark));
      }
    }
  }
  var SEASON_AIR = [[[255, 206, 224], [255, 240, 244], [255, 188, 212]], [[255, 248, 210]], [[232, 142, 44], [206, 84, 40], [226, 186, 70]], [[255, 255, 255]]];

  function drops(dt) {
    var fr = Math.min(255, lum.foam[0] * 245);
    var fg = Math.min(255, lum.foam[1] * 245);
    var fb = Math.min(255, lum.foam[2] * 250);
    for (var i = 0; i < NP; i++) {
      var o = i * 10;
      if (PV[o + 6] >= PV[o + 7]) {
        continue;
      }
      var a = PV[o + 6] += dt;
      var life = PV[o + 7];
      if (a >= life) {
        continue;
      }
      if (PV[o + 9] !== 1) {
        PV[o + 4] -= (PV[o + 9] === 3 ? 4 : 9.8) * dt;
      } else {
        PV[o + 4] *= 1 - 1.5 * dt;
      }
      PV[o] += PV[o + 3] * dt;
      PV[o + 1] += PV[o + 4] * dt;
      PV[o + 2] += PV[o + 5] * dt;
      if (PV[o + 9] !== 1 && PV[o + 1] < cam.level - (PV[o + 9] >= 2 ? 2.2 : 0.02)) {
        PV[o + 6] = life;
        continue;
      }
      var x = PV[o] - cam.x;
      var y = PV[o + 1] - cam.y;
      var z = PV[o + 2] - cam.z;
      if (x * cam.fwd[0] + z * cam.fwd[2] < 0.8) {
        continue;
      }
      var k = a / life;
      if (PV[o + 9] === 0 || PV[o + 9] === 4) {
        var s = PV[o + 8] * (PV[o + 8] > 0.12 ? 0.3 : 1);
        puff(AIR, x, y, z, s, s * 1.5, THINGS.spark, fr, fg, fb, 255 * (1 - k * k));
      } else if (PV[o + 9] === 2) {
        s = PV[o + 8] * (0.7 + 1.5 * k);
        puff(AIR, x, y, z, s, s * 1.25, THINGS.smoke, fr, fg, fb, 250 * (1 - k) * Math.min(1, k * 12), i + a * 2);
      } else if (PV[o + 9] === 3) {
        s = PV[o + 8] * (0.8 + 1.1 * k);
        puff(AIR, x, y, z, s * 1.2, s * 0.8, THINGS.smoke, fr, fg, fb, 125 * (1 - k) * Math.min(1, k * 8), i + a);
      } else {
        s = PV[o + 8] * (0.6 + 0.9 * k);
        puff(AIR, x, y, z, s, s * 0.8, THINGS.smoke, fr, fg, fb, 90 * (1 - k), i);
      }
    }
  }

  /** A bird too far off for feathers: a dark body and two bent wings. */
  function far(x, y, z, h, beat, k) {
    D.pin(x, y, z, h, 0);
    var u = Math.sin(beat);
    var a = 0.55 * u + 0.12;
    var b = a - 0.35 - 0.25 * Math.cos(beat);
    D.quad(0.09 * k, 0, -0.62 * k, 0.09 * k, 0, 0.30 * k, -0.09 * k, 0, 0.30 * k, -0.09 * k, 0, -0.62 * k, 0, 1, 0, 62, 58, 56, 255);
    D.quad(0.05 * k, 0, 0.30 * k, 0.05 * k, 0.05 * k, 0.85 * k, -0.05 * k, 0.05 * k, 0.85 * k, -0.05 * k, 0, 0.30 * k, 0, 1, 0, 42, 40, 40, 255);
    for (var s = -1; s <= 1; s += 2) {
      var x1 = s * 0.55 * k * Math.cos(a);
      var y1 = 0.55 * k * Math.sin(a);
      var x2 = x1 + s * 0.55 * k * Math.cos(b);
      var y2 = y1 + 0.55 * k * Math.sin(b);
      D.quad(s * 0.05 * k, 0, -0.18 * k, x1, y1, -0.20 * k, x1, y1, 0.16 * k, s * 0.05 * k, 0, 0.20 * k, 0, 1, 0, 78, 74, 72, 255);
      D.quad(x1, y1, -0.20 * k, x2, y2, -0.16 * k, x2, y2, -0.08 * k, x1, y1, 0.16 * k, 0, 1, 0, 58, 55, 54, 255);
    }
  }

  /** Wild geese, high and far, now and then; a balloon on a fair day. */
  function high() {
    var u = (t % 95) / 40;
    if (u < 1 && lum.night < 0.5 && sky4.n < 0.4) {
      var a = lum.valley + 0.9;
      var bx = Math.sin(lum.valley) * 230 + Math.sin(a - 1.6) * (u - 0.45) * 330;
      var bz = -Math.cos(lum.valley) * 230 - Math.cos(a - 1.6) * (u - 0.45) * 330;
      for (var i = 0; i < 9; i++) {
        var k = i === 0 ? 0 : Math.ceil(i / 2);
        var s = i & 1 ? 1 : -1;
        far(bx - Math.sin(a - 1.6) * k * 3.4 + Math.cos(a - 1.6) * s * k * 2.4, 52 + Math.sin(t + i) * 0.5, bz + Math.cos(a - 1.6) * k * 3.4 + Math.sin(a - 1.6) * s * k * 2.4, a - 1.6, t * 6 + i * 0.7, 1.5);
      }
    }
    var r = cam.reach;
    // One stretch in four has a balloon over it.
    if (sky4.n < 0.1 && sky4.k < 0.5 && lum.night < 0.3 && sky4.i < 0.5 && hash2(r.index >> 1, 61) < 0.28) {
      balloon(Math.sin(lum.valley + 0.33) * 420 - (r.index % 3) * 30, 92 + 5 * Math.sin(t * 0.07), -Math.cos(lum.valley + 0.33) * 420 + 60 * Math.sin(t * 0.01), 0);
    }
  }
  function balloon(x, y, z, k) {
    var m = D.m;
    var N = 14;
    var R = 8;
    if (!m.room((N + 1) * (R + 1), N * R * 6)) {
      return;
    }
    D.pin(x, y - cam.y, z, 0, 0);
    var C = THINGS.white;
    var u = (C[0] + C[2]) / 2;
    var v = (C[1] + C[3]) / 2;
    for (var j = 0; j < N; j++) {
      var red = j % 2 === 0;
      for (var i = 0; i < R; i++) {
        var base = m.nv;
        if (!m.room(4, 6)) {
          return;
        }
        for (var q = 0; q < 4; q++) {
          var a = (j + (q === 1 || q === 2 ? 1 : 0)) / N * Math.PI * 2;
          var e = (i + (q > 1 ? 1 : 0)) / R;
          var th = Math.PI * (1 - e);
          var rad = 9.5 * Math.pow(Math.sin(Math.max(0.12, th)), 0.8) * (e < 0.5 ? 0.55 + 0.9 * e : 1);
          D.v(Math.cos(a) * rad, -Math.cos(th) * 11.5, Math.sin(a) * rad, Math.cos(a) * Math.sin(th), -Math.cos(th), Math.sin(a) * Math.sin(th), red ? 226 : 250, red ? 78 : 212, red ? 58 : 96, 255, u, v);
        }
        m.quad(base, base + 1, base + 2, base + 3);
      }
    }
    D.box(0, -16.5, 0, 1.8, 1.5, 1.8, 128, 88, 54, 255);
    for (i = 0; i < 4; i++) {
      var sx = i & 1 ? 1 : -1;
      var sz = i & 2 ? 1 : -1;
      D.tube(sx * 0.9, -15, sz * 0.9, sx * 2.2, -10.6, sz * 2.2, 0.06, 0.06, 3, 70, 60, 50);
    }
  }

  /* ---------------- every frame ---------------- */

  function step(dt) {
    t = Stage.seconds;
    dtNow = dt;
    D.begin();
    AIR.mb.nv = 0;
    GLOW.mb.nv = 0;
    takeBoats(dt);
    for (var i = 0; i < 4; i++) {
      if (boats[i].on) {
        drawBoat(boats[i], dt);
      }
    }
    var all = Chain.all();
    for (var k in all) {
      var r = all[k];
      var B = River.shown(r);
      if (B && B.life) {
        var g = (r.index * SEG - F.a.v) * G.d;
        if (g < 420 && g > -SEG - 420 && near(r)) {
          life(r, B);
        }
      }
    }
    high();
    drops(dt);
    drift();
    D.upload();
    gl.bindBuffer(gl.ARRAY_BUFFER, AIR.vbo);
    var n = AIR.mb.nv * 20;
    if (n) {
      gl.bufferSubData(gl.ARRAY_BUFFER, 0, airB.subarray(0, n));
    }
    if (GLOW.mb.nv) {
      gl.bufferSubData(gl.ARRAY_BUFFER, n, glowB.subarray(0, GLOW.mb.nv * 20));
    }
  }

  function near(r) {
    for (var i = 0; i <= ROWS; i += 20) {
      var x = r.x[i] - cam.x;
      var z = r.z[i] - cam.z;
      if (x * x + z * z < 380 * 380 && x * cam.fwd[0] + z * cam.fwd[2] > -90) {
        return true;
      }
    }
    return false;
  }

  function solid(vp, flat) {
    if (!D.m.ni) {
      return;
    }
    var pr = River.useSolid(vp, flat, Tex.things);
    gl.uniform3f(pr.u.uOff, 0, 0, 0);
    gl.uniform1f(pr.u.uCut, 0.4);
    bindMesh(D.mesh, 'solid');
    drawIdx(0, D.m.ni);
  }

  function drawAir(vp) {
    var n = AIR.mb.nv + GLOW.mb.nv;
    if (!n) {
      return;
    }
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    var pr = R3.use(P.air);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    setFog(pr);
    bindTex(0, Tex.things, pr.u.uTex);
    gl.bindBuffer(gl.ARRAY_BUFFER, AIR.vbo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 20, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
    gl.drawArrays(gl.TRIANGLES, 0, n);
    frameStats.draws++;
    frameStats.tris += n / 3;
  }

  function labels(vp, say) {
    // Over the boat you are catching: what it is and how far.
    // Only while it can be made out: near enough, and not round a bend.
    var best = null;
    for (var i = 0; i < 4; i++) {
      var b = boats[i];
      if (b.on && !b.passed && b.gap > 4 && b.gap < 62 && (b.x || b.z) && (!best || b.gap < best.gap) && inSight(b)) {
        best = b;
      }
    }
    named = clamp(named + (best ? dtNow : -dtNow) * 5, 0, 1);
    if (best && named > 0) {
      say(vp, best.kind, best.gap, best.x, best.y + 2.0 + best.gap * 0.022, best.z, named);
    }
  }
  var named = 0;

  /** Is there open water all the way to it? */
  function inSight(b) {
    for (var k = 1; k < 5; k++) {
      var W = Chain.walk(cam.reach, cam.s + G.d * b.gap * k / 5);
      W.r.pin(clamp(W.s, 0, SEG), 0, pt);
      var dx = pt[0] - cam.x - b.x * k / 5;
      var dz = pt[1] - cam.z - b.z * k / 5;
      if (dx * dx + dz * dz > 18 * 18) {
        return false;
      }
    }
    return true;
  }

  return { KIND: KIND, init: init, step: step, event: event, draw: function (vp) { solid(vp, -1e6); }, drawMirror: function (vp, flat) { if (D.near < 130 * 130) { solid(vp, flat); } },
    drawAir: drawAir, labels: labels, splash: splash, burst: burst, sheet: sheet, spawn: spawn };
})();
