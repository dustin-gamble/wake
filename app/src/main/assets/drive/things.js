'use strict';

/**
 * What stands over the road (3.40) - gates, the boards of a fork, footbridges, the way out - and what flies up from it:
 * dust, stones, spray, sparks, flame. Places come from the rules (gates every 400 m, forks from the feed) or are fixed.
 */

/* ---------------- structures ---------------- */

var SPANS = [168, 640, 1082, 1465, 1715];       // metres of run
var built = null;
var thing = null;

function thingsInit() {
  built = { fork: buildForkSign(false, true), slot: buildForkSign(true, true), fork0: buildForkSign(false, false), slot0: buildForkSign(true, false),
    gate: [buildGate(1), buildGate(2), buildGate(3), buildGate(4)], exit: buildExit(), span: buildSpan(), piers: buildPiers() };
  thing = Kit.pose();
}

/** Fords with the old bridge's bents: every third, where no gate or fork is. */
function pierAt(i) {
  if (i % 3 !== 1 || i >= FORDS.length) { return -1; }
  var m = FORDS[i] / STRETCH;
  return nearFork(m, 40) > 0 || m % 400 < 14 || m % 400 > 386 || m > EXIT_M - 40 ? -1 : FORDS[i];
}

var THINGS_FAR = 460;
function putUp(cam, M, z, y, near) {
  if (z < cam.z - 34 || z > cam.z + (near || THINGS_FAR) * lodBias) { return; }
  var x = pathX(z);
  if (!R3.sphereVisible(cam.planes, x - cam.x, 6 - cam.y, z - cam.z, 30)) { return; }
  thing.at[0] = x - cam.x; thing.at[1] = y - cam.y; thing.at[2] = z - cam.z;
  // Square to the way the road goes there; the rules' cross-section is square to z, and it is never far off.
  Kit.aim(thing, Math.atan(pathSlope(z, 10)) * 0.5, 0, 0);
  thing.sun = sunAt(x, 9, z, light.key) * 0.6 + 0.3;
  Kit.draw(cam.vp, thing, M);
}

function thingsDraw(cam, t) {
  thing.wave = t;
  thing.lamp = light.lamp;
  for (var g = 1; g <= 4; g++) { putUp(cam, built.gate[g - 1], g * 400 * STRETCH, 0.4); }
  putUp(cam, built.exit, EXIT_Z, 0.4, 900);
  for (var i = 0; i < rule.forks.length; i++) {
    var f = rule.forks[i];
    putUp(cam, f.slot ? built.slot : built.fork, (f.start - 1) * STRETCH, 0.4);
    putUp(cam, f.slot ? built.slot0 : built.fork0, (f.start - 36) * STRETCH, 0.4);
  }
  for (i = 0; i < SPANS.length; i++) { if (nearFork(SPANS[i], 6) === 0) { putUp(cam, built.span, SPANS[i] * STRETCH, 0, 380); } }
  for (i = 0; i < FORDS.length; i++) { var z = pierAt(i); if (z > 0) { putUp(cam, built.piers, z, 0, 260); } }
}

/** The glow of the lanterns, and the one light they are allowed on the rock: the nearest ahead. */
var gateGlow = { z: 0, hit: -99 };
function lanternCards(cam, t) {
  var best = 1e9;
  function row(z, y, n, w, warm) {
    var d = z - cam.z;
    if (d < -4 || d > 420) { return; }
    if (d < best && d > -2) { best = d; gateGlow.z = z; }
    var k = light.lamp * (0.85 + 0.15 * Math.sin(t * 3 + z));
    if (k < 0.04) { return; }
    var x = pathX(z);
    for (var i = 0; i < n; i++) {
      var s = (i / (n - 1) * 2 - 1) * w;
      face(x - s - cam.x, y - cam.y, d, 0.9 + d * 0.004, 0.9 + d * 0.004, GLOW, 255, 255, warm, 70, 150 * k, 2);
    }
  }
  for (var g = 1; g <= 4; g++) { row(g * 400 * STRETCH, 9.35, 7, 12, 190); }
  row(EXIT_Z, 11.3, 9, 13, 190);
  for (var i = 0; i < rule.forks.length; i++) { row((rule.forks[i].start - 1) * STRETCH, 8.9, rule.forks[i].slot ? 2 : 3, rule.forks[i].slot ? 6.2 : 12.6, 170); }
  if (best < 60 && light.lamp > 0.05) { lamp(2, pathX(gateGlow.z), 8.5, gateGlow.z, 13, 1.3 * light.lamp, 0.85 * light.lamp, 0.38 * light.lamp, 0, 0, 1, 0); return true; }
  return false;
}

/* ---------------- dust, stones, spray, sparks ---------------- */

var PN = 260;
var ps = { x: new Float64Array(PN), y: new Float64Array(PN), z: new Float64Array(PN), vx: new Float32Array(PN), vy: new Float32Array(PN), vz: new Float32Array(PN),
  t: new Float32Array(PN).fill(9), life: new Float32Array(PN).fill(1), size: new Float32Array(PN), grow: new Float32Array(PN), kind: new Uint8Array(PN), r: new Uint8Array(PN), g: new Uint8Array(PN), b: new Uint8Array(PN), a: new Uint8Array(PN), next: 0 };
var DUST = 0;                    // lit, soft, hangs
var SPARK = 1;                   // a hot streak that falls
var GLINT = 2;                   // a soft light that fades
var PAPER = 3;                   // confetti
var STONE1 = 4;                  // a clod or a pebble
var SPRAY = 5;                   // water, thrown

function emit(kind, x, y, z, vx, vy, vz, life, size, grow, r, g, b, a) {
  var i = ps.next;
  ps.next = (i + 1) % PN;
  ps.kind[i] = kind;
  ps.x[i] = x; ps.y[i] = y; ps.z[i] = z;
  ps.vx[i] = vx; ps.vy[i] = vy; ps.vz[i] = vz;
  ps.t[i] = 0; ps.life[i] = life; ps.size[i] = size; ps.grow[i] = grow;
  ps.r[i] = r; ps.g[i] = g; ps.b[i] = b; ps.a[i] = a;
}

function partStep(dt) {
  for (var i = 0; i < PN; i++) {
    if (ps.t[i] >= ps.life[i]) { continue; }
    ps.t[i] += dt;
    var k = ps.kind[i];
    var drag = Math.exp(-dt * (k === DUST ? 2.0 : k === PAPER ? 2.0 : k === SPRAY ? 1.1 : 0.5));
    ps.vx[i] *= drag; ps.vy[i] *= drag; ps.vz[i] *= drag;
    if (k === SPARK || k === STONE1 || k === SPRAY) { ps.vy[i] -= 11 * dt; } else if (k === PAPER) { ps.vy[i] -= 4 * dt; }
    ps.x[i] += ps.vx[i] * dt; ps.y[i] += ps.vy[i] * dt; ps.z[i] += ps.vz[i] * dt;
    ps.size[i] += ps.grow[i] * dt;
    if (k === STONE1 && ps.vy[i] < 0 && ps.y[i] < 0.5) { ps.vy[i] *= -0.4; }
  }
}

/** A card stretched from a to b (from the camera), `w` wide. */
function streak(ax, ay, az, bx, by, bz, w, cell, kind, r, g, b, al) {
  var mb = cards.mb;
  var i = mb.nv;
  if (i + 6 > mb.maxVerts || al < 2) { return; }
  mb.nv = i + 6;
  var dx = bx - ax, dy = by - ay, dz = bz - az;
  // Across: square to both the streak and the look at it.
  var cx = dy * az - dz * ay, cy = dz * ax - dx * az, cz = dx * ay - dy * ax;
  var l = Math.sqrt(cx * cx + cy * cy + cz * cz) || 1;
  cx *= w / l; cy *= w / l; cz *= w / l;
  quadOut(ax, ay, az, bx, by, bz, cx, cy, cz, cell, kind, 0, r, g, b, al, i);
}
/** A soft card from a to b lying on a face with normal n. */
function patch3(ax, ay, az, bx, by, bz, nx, ny, nz, w, r, g, b, al, pull) {
  var mb = cards.mb;
  var i = mb.nv;
  if (i + 6 > mb.maxVerts || al < 2) { return; }
  mb.nv = i + 6;
  var dx = bx - ax, dy = by - ay, dz = bz - az;
  var cx = dy * nz - dz * ny, cy = dz * nx - dx * nz, cz = dx * ny - dy * nx;
  var l = Math.sqrt(cx * cx + cy * cy + cz * cz) || 1;
  quadOut(ax, ay, az, bx, by, bz, cx * w / l, cy * w / l, cz * w / l, PUFF, 0, pull || 1, r, g, b, al, i);
}
function quadOut(ax, ay, az, bx, by, bz, cx, cy, cz, cell, kind, pull, r, g, b, al, i) {
  var C = CELL[cell];
  var ink = ((Math.round(clamp(al, 0, 255)) << 24) | (clamp(b, 0, 255) << 16) | (clamp(g, 0, 255) << 8) | clamp(r, 0, 255)) >>> 0;
  var f = cards.mb.f;
  var o = i * 5;
  for (var k = 0; k < 6; k++, o += 5) {
    var e = k === 0 || k === 3 || k === 5 ? 0 : 1;
    var s = k === 0 || k === 1 || k === 3 ? -1 : 1;
    f[o] = (e ? bx : ax) + cx * s; f[o + 1] = (e ? by : ay) + cy * s; f[o + 2] = (e ? bz : az) + cz * s;
    ink32[o + 3] = ((pull << 24) | (kind << 16) | ((s < 0 ? C[3] : C[1]) << 8) | (e ? C[2] : C[0])) >>> 0;
    ink32[o + 4] = ink;
  }
}

function partDraw(cam) {
  for (var i = 0; i < PN; i++) {
    if (ps.t[i] >= ps.life[i]) { continue; }
    var x = ps.x[i] - cam.x;
    var y = ps.y[i] - cam.y;
    var z = ps.z[i] - cam.z;
    var deep = x * cam.fwd[0] + y * cam.fwd[1] + z * cam.fwd[2];
    if (deep < 0.9) { continue; }
    var k = 1 - ps.t[i] / ps.life[i];
    var s = ps.size[i];
    var kind = ps.kind[i];
    // Never a wall of brown in your face: what drifts up to the camera thins away.
    var near = smoothstep(1.0, 4.6, deep);
    if (kind === DUST) {
      face(x, y, z, s, s * 0.8, PUFF, 0, ps.r[i], ps.g[i], ps.b[i], ps.a[i] * k * Math.min(1, ps.t[i] * 9) * near, 1);
    } else if (kind === SPRAY) {
      // Drops are drawn as long as they fly in a thirtieth of a second, along the way they are seen to go; mist hangs.
      if (s < 0.09) { streak(x - ps.vx[i] * 0.035, y - ps.vy[i] * 0.035, z - (ps.vz[i] - fv.v * STRETCH) * 0.035, x, y, z, s, PUFF, 0, ps.r[i], ps.g[i], ps.b[i], ps.a[i] * Math.min(1, k * 2.5) * near); }
      else { face(x, y, z, s, s, PUFF, 0, ps.r[i], ps.g[i], ps.b[i], ps.a[i] * k * near, 1); }
    } else if (kind === SPARK) {
      var q = 0.055;
      streak(x - (ps.vx[i]) * q, y - ps.vy[i] * q, z - (ps.vz[i] - fv.v * STRETCH * 0.6) * q, x, y, z, s, PUFF, 255, ps.r[i], ps.g[i] * (0.4 + 0.6 * k), ps.b[i] * k, ps.a[i] * Math.min(1, k * 2) * near);
    } else if (kind === GLINT) {
      face(x, y, z, s, s, GLOW, 255, ps.r[i] * k, ps.g[i] * k, ps.b[i] * k, ps.a[i], 0);
    } else if (kind === STONE1) {
      face(x, y, z, s, s, PUFF, 0, ps.r[i], ps.g[i], ps.b[i], ps.a[i] * Math.min(1, k * 4), 0);
    } else {
      face(x, y, z, s * (0.25 + 0.75 * Math.abs(Math.sin(ps.t[i] * 9 + i))), s, GLOW, 0, ps.r[i], ps.g[i], ps.b[i], ps.a[i] * Math.min(1, k * 3), 0);
    }
  }
}

/* ---------------- the scars you leave ---------------- */

var SCARS = 24;
var scars = [];
var scarOn = null;
/** While you scrape: pale fresh rock, a line at each height something sticks out. */
function scarStep(on, x, y, z) {
  if (!on) { scarOn = null; return; }
  if (!scarOn || z - scarOn.z1 > 6) {
    scarOn = { x0: x, y0: y, z0: z, x1: x, y1: y, z1: z, k: Math.random(), r: Math.min(255, dustC[0] * 1.22), g: Math.min(255, dustC[1] * 1.26), b: Math.min(255, dustC[2] * 1.30) };
    scars.push(scarOn);
    if (scars.length > SCARS) { scars.shift(); }
  }
  scarOn.x1 = x; scarOn.y1 = y; scarOn.z1 = z;
  if (z - scarOn.z0 > 4) { scarOn = null; }
}
function scarDraw(cam) {
  for (var i = 0; i < scars.length; i++) {
    var S = scars[i];
    // Pale scratches in the rock's own light, gone before they reach the glass.
    var al = 200 * smoothstep(2.2, 7, S.z0 - cam.z);
    if (al < 4) { continue; }
    for (var j = 0; j < 4; j++) {
      var h = 0.34 + 0.27 * j + 0.16 * Math.sin(S.k * 40 + j * 2.4);
      var cut = 0.35 * Math.sin(S.k * 71 + j * 5);
      streak(S.x0 - cam.x, S.y0 + h - cam.y, S.z0 + cut - cam.z, S.x1 - cam.x, S.y1 + h - 0.06 - cam.y, S.z1 + 0.2 - cut - cam.z, 0.022 + 0.014 * (j & 1), PUFF, 0, S.r, S.g, S.b, al);
    }
  }
}
