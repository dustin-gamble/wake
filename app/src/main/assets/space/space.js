'use strict';

/**
 * SPACE: the frame. WAKE's SpaceGame calls window.wakeFeed() about twelve times a second with the
 * coasted boat speed, the rowing clock, the drive and the shots fired since the last feed (each
 * with its k, the stroke's power over the rower's typical). This file runs the camera, the
 * effects, the HUD, the frame-time telemetry and the adaptive resolution; the rules are game.js,
 * the sky and planet scene.js, the meshes ships.js, the GL plumbing gl.js.
 *
 * World: metres, y up. The station sits at the origin along z; the fight runs on a loop about two
 * kilometres out round it. Everything near is drawn relative to the camera (camera at the origin),
 * the far layer (sky, planet, moon) with the view rotation only.
 *
 * Nothing is allocated per frame in the render path: particles, trails, callouts and lights are
 * fixed pools, and the effect quads go into one preallocated buffer drawn with one call.
 *
 * Chrome 70: ES2017 at most - no optional chaining, no `??`, no class fields.
 */

var bridge = window.WakeNative || null;

function report(stage, detail) {
  if (bridge && bridge.report) {
    try {
      bridge.report(stage, String(detail));
    } catch (e) { /* the bridge is gone with the screen */ }
  }
}

function el(id) {
  return document.getElementById(id);
}

/* ---------------- numbers ---------------- */

var NEAR = 1.5;
var FAR = 14000;
var FAR_NEAR = 15000;       // the far layer's own projection
var FAR_FAR = 320000;
var BASE_FOV = 60;
var MAX_QUADS = 3200;
var CAM_BACK = 18;
var CAM_UP = 6.2;

var gl = null;
var canvas = null;
var fxBuf = null;
var failed = false;
var T = 0;                  // page clock, seconds
var frames = 0;
var splashShown = true;
var cssW = 1;
var cssH = 1;

var fs = { draws: 0, tris: 0, quads: 0, parts: 0 };
var vpNear = new Float32Array(16);
var vpFar = new Float32Array(16);
var planes = new Float32Array(24);
var rot = new Float32Array(9);

/* ---------------- quality: resolution follows measured frame times ---------------- */

var quality = { scale: 0.7, min: 0.5, max: 1.0, locked: false, checkAt: 0, lastDrop: -1e9, goodSince: -1,
  changes: 0 };
var win = { hist: new Uint16Array(101), n: 0 };
var perf = { hist: new Uint32Array(101), work: new Uint32Array(41), frames: 0, jank: 0, jank50: 0, reportAt: 0 };

function sizeCanvas() {
  cssW = Math.max(1, window.innerWidth);
  cssH = Math.max(1, window.innerHeight);
  // Device pixels are ignored on purpose (the cap is 1): the tablet's GPU is the limit, not the eye.
  var w = Math.max(64, Math.round(cssW * quality.scale));
  var h = Math.max(64, Math.round(cssH * quality.scale));
  if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
  }
}

function pctOf(hist, total, q) {
  var want = total * q;
  var run = 0;
  for (var i = 0; i < hist.length; i++) {
    run += hist[i];
    if (run >= want) {
      return i;
    }
  }
  return hist.length - 1;
}

/**
 * Every two seconds: p90 over 40 ms steps the resolution down by 0.1 (floor 0.5); p90 under 26 ms
 * for eight seconds, fifteen after the last drop, steps it up by 0.05 (ceiling 1.0).
 */
function adaptQuality(dtMs, now) {
  if (splashShown || dtMs > 250 || quality.locked) {
    quality.checkAt = now + 2000;
    return;
  }
  win.hist[Math.min(100, Math.round(dtMs))]++;
  win.n++;
  if (now < quality.checkAt || win.n < 20) {
    return;
  }
  quality.checkAt = now + 2000;
  var p90 = pctOf(win.hist, win.n, 0.9);
  win.hist.fill(0);
  win.n = 0;
  var old = quality.scale;
  if (p90 > 40 && quality.scale > quality.min + 0.001) {
    quality.scale = Math.max(quality.min, Math.round((quality.scale - 0.1) * 100) / 100);
    quality.lastDrop = now;
    quality.goodSince = -1;
  } else if (p90 < 26) {
    if (quality.goodSince < 0) {
      quality.goodSince = now;
    }
    if (now - quality.goodSince > 8000 && now - quality.lastDrop > 15000 && quality.scale < quality.max - 0.001) {
      quality.scale = Math.min(quality.max, Math.round((quality.scale + 0.05) * 100) / 100);
      quality.goodSince = now;
    }
  } else {
    quality.goodSince = -1;
  }
  if (quality.scale !== old) {
    sizeCanvas();
    if (quality.changes++ < 24) {
      report('scale', old.toFixed(2) + '->' + quality.scale.toFixed(2) + ' p90=' + p90 + 'ms');
    }
  }
}

function notePerf(dtMs, workMs, now) {
  if (splashShown || dtMs > 250) {
    return;
  }
  perf.frames++;
  perf.hist[Math.min(100, Math.round(dtMs))]++;
  perf.work[Math.min(40, Math.round(workMs))]++;
  if (dtMs > 25) {
    perf.jank++;
  }
  if (dtMs > 50) {
    perf.jank50++;
  }
  if (now > perf.reportAt && perf.frames > 200) {
    reportPerf();
    perf.reportAt = now + 60000;
  }
}

function perfLine() {
  var n = Math.max(1, perf.frames);
  var h = Game.hud;
  return 'frames=' + perf.frames + ' p50=' + pctOf(perf.hist, n, 0.5) + 'ms p90=' + pctOf(perf.hist, n, 0.9)
    + 'ms jank=' + Math.round((perf.jank / n) * 100) + '% jank50=' + Math.round((perf.jank50 / n) * 100)
    + '% js50=' + pctOf(perf.work, n, 0.5) + 'ms js90=' + pctOf(perf.work, n, 0.9) + 'ms scale='
    + quality.scale.toFixed(2) + ' px=' + canvas.width + 'x' + canvas.height + ' draws=' + fs.draws + ' tris='
    + fs.tris + ' quads=' + fs.quads + ' parts=' + fs.parts + ' wave=' + h.wave + ' foes=' + h.left
    + ' bake=' + (Scene.isFull() ? 'full' : Math.round(Scene.progress() * 100) + '%') + ' bakems='
    + Math.round(Scene.stats.bakeMs);
}

function reportPerf() {
  if (perf.frames > 0) {
    report('perf', perfLine());
  }
  perf.hist.fill(0);
  perf.work.fill(0);
  perf.frames = 0;
  perf.jank = 0;
  perf.jank50 = 0;
}

/* ---------------- camera ---------------- */

var cam = {
  x: 0, y: 0, z: 0, ox: 0, oy: CAM_UP, oz: -CAM_BACK,
  F: [0, 0, 1], U: [0, 1, 0], R: [-1, 0, 0], up: [0, 1, 0], aim: [0, 0, 1],
  fov: BASE_FOV * Math.PI / 180, shake: 0, kick: 0, vx: 0, vy: 0, vz: 0, px: 0, py: 0, pz: 0
};

function norm(v) {
  var l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) || 1;
  v[0] /= l;
  v[1] /= l;
  v[2] /= l;
  return v;
}

function stepCamera(dt) {
  var P = Game.player;
  // Behind and above the fighter, held in its frame so 150 m/s never drags the camera back; the
  // offset itself eases, so the fighter swings across the screen as it turns.
  var back = CAM_BACK + Math.min(5, P.v / 50);
  var tx = -P.F[0] * back + P.U[0] * CAM_UP;
  var ty = -P.F[1] * back + P.U[1] * CAM_UP;
  var tz = -P.F[2] * back + P.U[2] * CAM_UP;
  var k = 1 - Math.exp(-dt * 4.5);
  cam.ox += (tx - cam.ox) * k;
  cam.oy += (ty - cam.oy) * k;
  cam.oz += (tz - cam.oz) * k;
  cam.px = cam.x;
  cam.py = cam.y;
  cam.pz = cam.z;
  cam.x = P.pos[0] + cam.ox;
  cam.y = P.pos[1] + cam.oy;
  cam.z = P.pos[2] + cam.oz;
  if (dt > 0) {
    cam.vx = (cam.x - cam.px) / dt;
    cam.vy = (cam.y - cam.py) / dt;
    cam.vz = (cam.z - cam.pz) / dt;
  }
  // Aim: ahead of the fighter, drawn toward the target so it stays on screen.
  var ax = P.F[0];
  var ay = P.F[1];
  var az = P.F[2];
  var tg = Game.hud.target;
  if (tg) {
    var dx = tg.pos[0] - cam.x;
    var dy = tg.pos[1] - cam.y;
    var dz = tg.pos[2] - cam.z;
    var dl = Math.sqrt(dx * dx + dy * dy + dz * dz) || 1;
    var ahead = (dx * P.F[0] + dy * P.F[1] + dz * P.F[2]) / dl;
    var w = ahead > 0.2 ? 0.3 : 0;
    ax += (dx / dl - ax) * w;
    ay += (dy / dl - ay) * w;
    az += (dz / dl - az) * w;
  }
  var ka = 1 - Math.exp(-dt * 3.5);
  cam.aim[0] += (ax - cam.aim[0]) * ka;
  cam.aim[1] += (ay - cam.aim[1]) * ka;
  cam.aim[2] += (az - cam.aim[2]) * ka;
  norm(cam.aim);
  // Look at a point 60 m out along the aim from the fighter.
  var lx = P.pos[0] + cam.aim[0] * 60 - cam.x;
  var ly = P.pos[1] + cam.aim[1] * 60 - cam.y;
  var lz = P.pos[2] + cam.aim[2] * 60 - cam.z;
  cam.F[0] = lx;
  cam.F[1] = ly;
  cam.F[2] = lz;
  norm(cam.F);
  // Shake turns the view (it moves the whole world, not just the ship).
  if (cam.shake > 0.001) {
    var s = cam.shake * 0.012;
    cam.F[0] += (Math.sin(T * 61) + Math.sin(T * 37)) * s;
    cam.F[1] += (Math.sin(T * 53 + 1) + Math.sin(T * 29)) * s;
    cam.F[2] += Math.sin(T * 47 + 2) * s;
    norm(cam.F);
    cam.shake = Math.max(0, cam.shake - dt * 2.4);
  }
  // Up leans with the fighter's bank, about half as much.
  var ux = 0.45 * P.U[0];
  var uy = 0.55 + 0.45 * P.U[1];
  var uz = 0.45 * P.U[2];
  var ku = 1 - Math.exp(-dt * 3);
  cam.up[0] += (ux - cam.up[0]) * ku;
  cam.up[1] += (uy - cam.up[1]) * ku;
  cam.up[2] += (uz - cam.up[2]) * ku;
  // Camera right and up for billboards: right = F x up, up = right x F.
  var F = cam.F;
  var u = cam.up;
  var rx = F[1] * u[2] - F[2] * u[1];
  var ry = F[2] * u[0] - F[0] * u[2];
  var rz = F[0] * u[1] - F[1] * u[0];
  var rl = Math.sqrt(rx * rx + ry * ry + rz * rz) || 1;
  cam.R[0] = rx / rl;
  cam.R[1] = ry / rl;
  cam.R[2] = rz / rl;
  cam.U[0] = cam.R[1] * F[2] - cam.R[2] * F[1];
  cam.U[1] = cam.R[2] * F[0] - cam.R[0] * F[2];
  cam.U[2] = cam.R[0] * F[1] - cam.R[1] * F[0];
  // Field of view opens with speed, and kicks on a heavy shot.
  var fov = BASE_FOV + Math.min(9, P.v / 22) + cam.kick * 2.2;
  cam.kick = Math.max(0, cam.kick - dt * 4);
  cam.fov += (fov * Math.PI / 180 - cam.fov) * (1 - Math.exp(-dt * 3));
}

/* ---------------- effects: atlas cells, sprites and streaks ---------------- */

var C = Bake.CELL;
var CELLS = new Uint8Array(16 * 4);

function buildCells() {
  for (var i = 0; i < 14; i++) {
    var c = Bake.cellUV(i);
    CELLS[i * 4] = c[0];
    CELLS[i * 4 + 1] = c[1];
    CELLS[i * 4 + 2] = c[2];
    CELLS[i * 4 + 3] = c[3];
  }
  HEX_UV = Bake.cellUV(C.HEX);
}

function cl(v) {
  return v < 0 ? 0 : v > 255 ? 255 : v;
}

/** A camera-facing sprite at a camera-relative position. blend: 0 additive, 1 over. */
function sprite(x, y, z, s, rotA, cell, r, g, b, a, blend) {
  var mb = fxBuf.mb;
  if (mb.nv + 4 > mb.maxVerts || a < 1) {
    return;
  }
  var c = Math.cos(rotA) * s;
  var n = Math.sin(rotA) * s;
  var R = cam.R;
  var U = cam.U;
  var ax = R[0] * c + U[0] * n;
  var ay = R[1] * c + U[1] * n;
  var az = R[2] * c + U[2] * n;
  var bx = U[0] * c - R[0] * n;
  var by = U[1] * c - R[1] * n;
  var bz = U[2] * c - R[2] * n;
  var o = cell * 4;
  var u0 = CELLS[o];
  var v0 = CELLS[o + 1];
  var u1 = CELLS[o + 2];
  var v1 = CELLS[o + 3];
  var bl = blend ? 255 : 0;
  r = cl(r); g = cl(g); b = cl(b); a = cl(a);
  fxBuf.fxVert(x - ax - bx, y - ay - by, z - az - bz, u0, v1, bl, r, g, b, a);
  fxBuf.fxVert(x + ax - bx, y + ay - by, z + az - bz, u1, v1, bl, r, g, b, a);
  fxBuf.fxVert(x + ax + bx, y + ay + by, z + az + bz, u1, v0, bl, r, g, b, a);
  fxBuf.fxVert(x - ax + bx, y - ay + by, z - az + bz, u0, v0, bl, r, g, b, a);
}

/**
 * A strip from a to b (camera-relative), turned to face the camera, `w` half-width. With `half`
 * the start maps to the middle of the cell (its brightest part) and the end to its edge. aA and aB
 * are the alphas at each end.
 */
function streak(ax, ay, az, bx, by, bz, w, cell, half, r, g, b, aA, aB, blend) {
  var mb = fxBuf.mb;
  if (mb.nv + 4 > mb.maxVerts || (aA < 1 && aB < 1)) {
    return;
  }
  var dx = bx - ax;
  var dy = by - ay;
  var dz = bz - az;
  var mx = (ax + bx) * 0.5;
  var my = (ay + by) * 0.5;
  var mz = (az + bz) * 0.5;
  var sx = dy * mz - dz * my;
  var sy = dz * mx - dx * mz;
  var sz = dx * my - dy * mx;
  var sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
  if (sl < 1e-6) {
    sx = cam.R[0];
    sy = cam.R[1];
    sz = cam.R[2];
    sl = 1;
  }
  var k = w / sl;
  sx *= k;
  sy *= k;
  sz *= k;
  var o = cell * 4;
  var u0 = half ? (CELLS[o] + CELLS[o + 2]) >> 1 : CELLS[o];
  var u1 = CELLS[o + 2];
  var v0 = CELLS[o + 1];
  var v1 = CELLS[o + 3];
  var bl = blend ? 255 : 0;
  r = cl(r); g = cl(g); b = cl(b);
  aA = cl(aA); aB = cl(aB);
  fxBuf.fxVert(ax - sx, ay - sy, az - sz, u0, v1, bl, r, g, b, aA);
  fxBuf.fxVert(bx - sx, by - sy, bz - sz, u1, v1, bl, r, g, b, aB);
  fxBuf.fxVert(bx + sx, by + sy, bz + sz, u1, v0, bl, r, g, b, aB);
  fxBuf.fxVert(ax + sx, ay + sy, az + sz, u0, v0, bl, r, g, b, aA);
}

/* ---------------- particles: one fixed pool ---------------- */

var PMAX = 720;
var K_GLOW = 0;     // fixed colour, fades out
var K_FIRE = 1;     // white-hot to deep red as it ages
var K_SMOKE = 2;    // blended over, grows, fades in then out
var K_SPARK = 3;    // a streak along its velocity
var K_SHARD = 4;    // a tumbling plate of hull, blended over
var K_RING = 5;     // a shock ring

var pX = new Float32Array(PMAX);
var pY = new Float32Array(PMAX);
var pZ = new Float32Array(PMAX);
var pVX = new Float32Array(PMAX);
var pVY = new Float32Array(PMAX);
var pVZ = new Float32Array(PMAX);
var pAge = new Float32Array(PMAX);
var pLife = new Float32Array(PMAX);
var pS0 = new Float32Array(PMAX);
var pS1 = new Float32Array(PMAX);
var pRot = new Float32Array(PMAX);
var pVR = new Float32Array(PMAX);
var pDrag = new Float32Array(PMAX);
var pA = new Float32Array(PMAX);
var pR = new Uint8Array(PMAX);
var pG = new Uint8Array(PMAX);
var pB = new Uint8Array(PMAX);
var pKind = new Uint8Array(PMAX);
var pCell = new Uint8Array(PMAX);
var pOn = new Uint8Array(PMAX);
var pNext = 0;

for (var pi0 = 0; pi0 < PMAX; pi0++) {
  pLife[pi0] = 1;
}

function emitP(kind, cell, x, y, z, vx, vy, vz, life, s0, s1, r, g, b, a, drag) {
  var i = pNext;
  pNext = (pNext + 1) % PMAX;
  pOn[i] = 1;
  pKind[i] = kind;
  pCell[i] = cell;
  pX[i] = x;
  pY[i] = y;
  pZ[i] = z;
  pVX[i] = vx;
  pVY[i] = vy;
  pVZ[i] = vz;
  pAge[i] = 0;
  pLife[i] = life;
  pS0[i] = s0;
  pS1[i] = s1;
  pR[i] = r;
  pG[i] = g;
  pB[i] = b;
  pA[i] = a;
  pDrag[i] = drag || 0;
  pRot[i] = Math.random() * 6.283;
  pVR[i] = (Math.random() - 0.5) * 3;
  return i;
}

function stepParticles(dt) {
  var live = 0;
  for (var i = 0; i < PMAX; i++) {
    if (!pOn[i]) {
      continue;
    }
    pAge[i] += dt;
    if (pAge[i] >= pLife[i]) {
      pOn[i] = 0;
      continue;
    }
    live++;
    if (pDrag[i] > 0) {
      var d = Math.exp(-pDrag[i] * dt);
      pVX[i] *= d;
      pVY[i] *= d;
      pVZ[i] *= d;
    }
    pX[i] += pVX[i] * dt;
    pY[i] += pVY[i] * dt;
    pZ[i] += pVZ[i] * dt;
    pRot[i] += pVR[i] * dt;
  }
  fs.parts = live;
}

/** Particles into the effect buffer. Pass 0 writes the over-blended kinds, pass 1 the additive. */
function drawParticles(pass) {
  for (var i = 0; i < PMAX; i++) {
    if (!pOn[i]) {
      continue;
    }
    var k = pKind[i];
    var over = k === K_SMOKE || k === K_SHARD;
    if ((pass === 0) !== over) {
      continue;
    }
    var u = pAge[i] / pLife[i];
    var x = pX[i] - cam.x;
    var y = pY[i] - cam.y;
    var z = pZ[i] - cam.z;
    var s = pS0[i] + (pS1[i] - pS0[i]) * (1 - (1 - u) * (1 - u));
    var a = pA[i];
    if (k === K_GLOW) {
      a *= (1 - u) * (1 - u);
      sprite(x, y, z, s, pRot[i], pCell[i], pR[i], pG[i], pB[i], a, 0);
    } else if (k === K_FIRE) {
      // white-yellow, then orange, then a dull red as it cools
      var heat = 1 - u;
      var r = 255;
      var g = 90 + 165 * heat * heat;
      var b = 30 + 200 * heat * heat * heat;
      a *= heat * (0.6 + 0.4 * heat);
      sprite(x, y, z, s, pRot[i], C.FIRE, r, g, b, a, 0);
    } else if (k === K_SMOKE) {
      var fin = u < 0.12 ? u / 0.12 : 1;
      a *= fin * (1 - u);
      // smoke right at the camera would be a screen-filling grey slab: fade it out there
      var dd = x * x + y * y + z * z;
      if (dd < 400) {
        a *= dd / 400;
      }
      sprite(x, y, z, s, pRot[i], C.SMOKE, pR[i], pG[i], pB[i], a, 1);
    } else if (k === K_SPARK) {
      a *= 1 - u;
      var vx = pVX[i];
      var vy = pVY[i];
      var vz = pVZ[i];
      var len = 0.05;
      streak(x, y, z, x - (vx - cam.vx) * len, y - (vy - cam.vy) * len, z - (vz - cam.vz) * len, s, C.SPARK, false,
        pR[i], pG[i], pB[i], a, a * 0.3, 0);
    } else if (k === K_SHARD) {
      a *= u > 0.7 ? (1 - u) / 0.3 : 1;
      sprite(x, y, z, s, pRot[i], C.SHARD, pR[i], pG[i], pB[i], a, 1);
    } else if (k === K_RING) {
      a *= (1 - u) * (1 - u);
      sprite(x, y, z, s, 0, C.RING, pR[i], pG[i], pB[i], a, 0);
    }
  }
}

/* ---------------- flash lights: the brightest one lights the hulls ---------------- */

var LMAX = 6;
var lights = [];
for (var li0 = 0; li0 < LMAX; li0++) {
  lights.push({ on: false, x: 0, y: 0, z: 0, vx: 0, vy: 0, vz: 0, r: 1, cr: 0, cg: 0, cb: 0, age: 0, life: 1 });
}
var lightNext = 0;
var ptl = { x: 0, y: 0, z: 0, r: 1, cr: 0, cg: 0, cb: 0 };

function flashLight(x, y, z, vx, vy, vz, radius, cr, cg, cb, life) {
  var L = lights[lightNext];
  lightNext = (lightNext + 1) % LMAX;
  L.on = true;
  L.x = x; L.y = y; L.z = z;
  L.vx = vx; L.vy = vy; L.vz = vz;
  L.r = radius;
  L.cr = cr; L.cg = cg; L.cb = cb;
  L.age = 0;
  L.life = life;
}

function stepLights(dt) {
  var P = Game.player;
  var best = 0;
  ptl.cr = 0; ptl.cg = 0; ptl.cb = 0; ptl.r = 1;
  ptl.x = 0; ptl.y = 0; ptl.z = 1e6;
  for (var i = 0; i < LMAX; i++) {
    var L = lights[i];
    if (!L.on) {
      continue;
    }
    L.age += dt;
    if (L.age >= L.life) {
      L.on = false;
      continue;
    }
    L.x += L.vx * dt;
    L.y += L.vy * dt;
    L.z += L.vz * dt;
    var f = 1 - L.age / L.life;
    f *= f;
    var dx = L.x - P.pos[0];
    var dy = L.y - P.pos[1];
    var dz = L.z - P.pos[2];
    var score = f * (L.cr + L.cg + L.cb) / (1 + (dx * dx + dy * dy + dz * dz) / (L.r * L.r));
    if (score > best) {
      best = score;
      ptl.x = L.x - cam.x;
      ptl.y = L.y - cam.y;
      ptl.z = L.z - cam.z;
      ptl.r = L.r;
      ptl.cr = L.cr * f;
      ptl.cg = L.cg * f;
      ptl.cb = L.cb * f;
    }
  }
}

/* ---------------- recipes ---------------- */

function rnd(a, b) {
  return a + Math.random() * (b - a);
}

var rv = [0, 0, 0];

/** A random direction, into rv. */
function randDir() {
  var z = Math.random() * 2 - 1;
  var t = Math.random() * 6.2832;
  var q = Math.sqrt(1 - z * z);
  rv[0] = q * Math.cos(t);
  rv[1] = q * Math.sin(t);
  rv[2] = z;
  return rv;
}

function explode(x, y, z, vx, vy, vz, sc, big) {
  var i;
  // the flash, and the light it throws on every hull nearby
  emitP(K_GLOW, C.CORE, x, y, z, vx, vy, vz, 0.32, 10 * sc, 34 * sc, 255, 236, 200, 255, 0);
  emitP(K_GLOW, C.BLOB, x, y, z, vx, vy, vz, 0.9, 18 * sc, 60 * sc, 255, 120, 50, 170, 0);
  emitP(K_RING, C.RING, x, y, z, vx, vy, vz, 0.55, 4 * sc, 70 * sc, 255, 170, 90, 220, 0);
  flashLight(x, y, z, vx, vy, vz, 140 * sc, 3.2, 2.0, 1.1, 0.9);
  // the fireball: overlapping billows thrown out and slowed
  var nf = big ? 22 : 12;
  for (i = 0; i < nf; i++) {
    randDir();
    var sp = rnd(6, 26) * sc;
    emitP(K_FIRE, C.FIRE, x + rv[0] * sc * 2, y + rv[1] * sc * 2, z + rv[2] * sc * 2,
      vx + rv[0] * sp, vy + rv[1] * sp, vz + rv[2] * sp, rnd(0.6, 1.3), rnd(3, 6) * sc, rnd(9, 17) * sc,
      255, 255, 255, 235, 1.6);
  }
  // smoke that lingers where the ship was
  var ns = big ? 14 : 8;
  for (i = 0; i < ns; i++) {
    randDir();
    var ss = rnd(3, 11) * sc;
    // lit from the fire inside it at first: a warm grey-brown that reads against the dark
    var gr = Math.round(rnd(80, 120));
    emitP(K_SMOKE, C.SMOKE, x, y, z, vx * 0.92 + rv[0] * ss, vy * 0.92 + rv[1] * ss, vz * 0.92 + rv[2] * ss,
      rnd(2.4, 4.2), rnd(4, 8) * sc, rnd(18, 32) * sc, gr + 12, gr, gr - 10, 190, 0.5);
  }
  // sparks
  var nk = big ? 50 : 26;
  for (i = 0; i < nk; i++) {
    randDir();
    var ks = rnd(50, 190) * sc;
    emitP(K_SPARK, C.SPARK, x, y, z, vx + rv[0] * ks, vy + rv[1] * ks, vz + rv[2] * ks, rnd(0.4, 1.1),
      rnd(0.18, 0.4) * Math.sqrt(sc), 0, 255, rnd(150, 220), 90, 255, 1.2);
  }
  // hull plates, tumbling away
  var nh = big ? 16 : 7;
  for (i = 0; i < nh; i++) {
    randDir();
    var hs = rnd(14, 48) * sc;
    var p = emitP(K_SHARD, C.SHARD, x, y, z, vx + rv[0] * hs, vy + rv[1] * hs, vz + rv[2] * hs, rnd(2, 3.4),
      rnd(0.7, 1.8) * sc, rnd(0.7, 1.8) * sc, 150, 140, 140, 255, 0.15);
    pVR[p] = rnd(-9, 9);
  }
}

function sparks(x, y, z, vx, vy, vz, n, speed, r, g, b) {
  for (var i = 0; i < n; i++) {
    randDir();
    var s = rnd(0.35, 1) * speed;
    emitP(K_SPARK, C.SPARK, x, y, z, vx + rv[0] * s, vy + rv[1] * s, vz + rv[2] * s, rnd(0.25, 0.6),
      rnd(0.12, 0.26), 0, r, g, b, 255, 2);
  }
}

/* ---------------- ships: velocities, trails ---------------- */

var MAXF = Game.foes.length;
var foeVel = new Float32Array(MAXF * 3);
var foePrev = new Float32Array(MAXF * 3);
var foeSeen = new Uint8Array(MAXF);
var TRN = 14;
var trail = new Float32Array(MAXF * TRN * 3);
var trailN = new Uint8Array(MAXF);
var trailHead = new Uint8Array(MAXF);
var trailClock = 0;
var pVel = [0, 0, 0];
var pPrev = [0, 0, 0];
var smokeClock = 0;

function trackShips(dt) {
  var P = Game.player;
  if (dt > 0) {
    pVel[0] = (P.pos[0] - pPrev[0]) / dt;
    pVel[1] = (P.pos[1] - pPrev[1]) / dt;
    pVel[2] = (P.pos[2] - pPrev[2]) / dt;
  }
  pPrev[0] = P.pos[0];
  pPrev[1] = P.pos[1];
  pPrev[2] = P.pos[2];
  trailClock += dt;
  var rec = trailClock > 0.045;
  if (rec) {
    trailClock = 0;
  }
  for (var i = 0; i < MAXF; i++) {
    var f = Game.foes[i];
    var o = i * 3;
    if (!f.on) {
      foeSeen[i] = 0;
      trailN[i] = 0;
      continue;
    }
    if (foeSeen[i] && dt > 0) {
      foeVel[o] = (f.pos[0] - foePrev[o]) / dt;
      foeVel[o + 1] = (f.pos[1] - foePrev[o + 1]) / dt;
      foeVel[o + 2] = (f.pos[2] - foePrev[o + 2]) / dt;
    } else {
      foeVel[o] = f.F[0] * f.v;
      foeVel[o + 1] = f.F[1] * f.v;
      foeVel[o + 2] = f.F[2] * f.v;
    }
    foeSeen[i] = 1;
    foePrev[o] = f.pos[0];
    foePrev[o + 1] = f.pos[1];
    foePrev[o + 2] = f.pos[2];
    if (rec && f.kind === 'raider') {
      // the engine's position, behind the ship
      var h = (trailHead[i] + 1) % TRN;
      trailHead[i] = h;
      var t = (i * TRN + h) * 3;
      var ez = Ships.get(f.kind).engines[0].p[2];
      trail[t] = f.pos[0] + f.F[0] * ez;
      trail[t + 1] = f.pos[1] + f.F[1] * ez;
      trail[t + 2] = f.pos[2] + f.F[2] * ez;
      if (trailN[i] < TRN) {
        trailN[i]++;
      }
    }
  }
  // limping: smoke and sparks off the fighter
  if (P.down) {
    smokeClock += dt;
    while (smokeClock > 0.06) {
      smokeClock -= 0.06;
      var ex = P.pos[0] - P.F[0] * 4 + P.L[0] * rnd(-2, 2);
      var ey = P.pos[1] - P.F[1] * 4 + 0.8;
      var ez = P.pos[2] - P.F[2] * 4 + P.L[2] * rnd(-2, 2);
      emitP(K_SMOKE, C.SMOKE, ex, ey, ez, pVel[0] - P.F[0] * 30, pVel[1] - P.F[1] * 30 + 2, pVel[2] - P.F[2] * 30,
        0.7, 1.2, 5, 70, 66, 64, 190, 0);
      if (Math.random() < 0.3) {
        sparks(ex, ey, ez, pVel[0], pVel[1], pVel[2], 2, 25, 255, 170, 80);
      }
    }
  }
}

/* ---------------- game events -> effects, HUD, records ---------------- */

var banner = { until: 0, el: null, bad: false };
var say = { until: 0 };

function drainEvents() {
  var e = Game.nextEvent();
  while (e) {
    handle(e);
    e = Game.nextEvent();
  }
}

function velOf(ref, out) {
  if (ref && ref.id !== undefined && ref.on !== undefined && ref.hits && ref !== Game.player) {
    out[0] = foeVel[ref.id * 3];
    out[1] = foeVel[ref.id * 3 + 1];
    out[2] = foeVel[ref.id * 3 + 2];
  } else {
    out[0] = pVel[0];
    out[1] = pVel[1];
    out[2] = pVel[2];
  }
  return out;
}

var ev3 = [0, 0, 0];

function handle(e) {
  var P = Game.player;
  var v;
  switch (e.type) {
    case 'banner':
      showBanner(e.text, e.a, e.b > 0);
      break;
    case 'say':
      showSay(e.text, e.a);
      break;
    case 'wave':
      if (bridge && bridge.recordWave) {
        try {
          bridge.recordWave(e.a);
        } catch (x) { /* records are best-effort */ }
      }
      break;
    case 'kill':
      if (bridge && bridge.addKill) {
        try {
          bridge.addKill();
        } catch (x) { /* records are best-effort */ }
      }
      v = velOf(e.ref, ev3);
      callout(e.b > 1 ? 'KILL  x' + e.b : 'KILL', 'kill', e.x, e.y, e.z, v[0], v[1], v[2], 1.4);
      cam.shake = Math.min(1.2, cam.shake + 0.35);
      break;
    case 'boom':
      v = velOf(e.ref, ev3);
      explode(e.x, e.y, e.z, v[0], v[1], v[2], e.a * (e.ref && e.ref.kind === 'gunship' ? 2.2 : 1), e.b > 0 || e.a > 2);
      if (e.b > 0) {
        cam.shake = Math.min(1.6, cam.shake + 1);
      }
      break;
    case 'muzzle':
      cam.kick = e.b > 0 ? 1 : 0.35;
      fireFlash = 1;
      fireHeavy = e.b > 0;
      flashLight(e.x, e.y, e.z, pVel[0], pVel[1], pVel[2], 18, e.b > 0 ? 2.4 : 0.8, e.b > 0 ? 1.8 : 1.8, e.b > 0 ? 0.8 : 2.4,
        0.16);
      emitP(K_GLOW, C.CORE, e.x, e.y, e.z, pVel[0], pVel[1], pVel[2], 0.12, e.b > 0 ? 3.2 : 2.2, e.b > 0 ? 5 : 3.4,
        e.b > 0 ? 255 : 170, e.b > 0 ? 230 : 240, e.b > 0 ? 160 : 255, 255, 0);
      break;
    case 'foeMuzzle':
      v = velOf(e.ref, ev3);
      emitP(K_GLOW, C.CORE, e.x, e.y, e.z, v[0], v[1], v[2], 0.14, e.a > 0 ? 5 : 2.6, e.a > 0 ? 8 : 4, 255, 120, 80,
        255, 0);
      break;
    case 'hit':
      v = velOf(e.ref, ev3);
      sparks(e.x, e.y, e.z, v[0], v[1], v[2], e.a > 0 ? 22 : 12, e.a > 0 ? 110 : 70, 255, e.a > 0 ? 210 : 235,
        e.a > 0 ? 120 : 200);
      emitP(K_GLOW, C.CORE, e.x, e.y, e.z, v[0], v[1], v[2], 0.22, e.a > 0 ? 6 : 3.5, e.a > 0 ? 14 : 8,
        e.a > 0 ? 255 : 190, e.a > 0 ? 220 : 240, e.a > 0 ? 150 : 255, 255, 0);
      flashLight(e.x, e.y, e.z, v[0], v[1], v[2], 40, 1.6, 1.4, 1.2, 0.25);
      callout(e.a > 0 ? 'HEAVY  ' + Game.input.k.toFixed(1) + 'x' : 'HIT  ' + Game.input.k.toFixed(1) + 'x',
        e.a > 0 ? 'heavy' : 'hit', e.x, e.y, e.z, v[0], v[1], v[2], 1.0);
      break;
    case 'deflect':
      v = velOf(e.ref, ev3);
      sparks(e.x, e.y, e.z, v[0], v[1], v[2], 10, 60, 255, 90, 140);
      callout('SHIELDED', 'miss', e.x, e.y, e.z, v[0], v[1], v[2], 0.9);
      break;
    case 'whiff':
      v = velOf(e.ref, ev3);
      callout('JINKED', 'miss', e.x, e.y, e.z, v[0], v[1], v[2], 0.9);
      break;
    case 'fizzle':
      emitP(K_GLOW, C.BLOB, e.x, e.y, e.z, pVel[0] * 0.9, pVel[1] * 0.9, pVel[2] * 0.9, 0.3, 1.5, 4, 120, 220, 255, 160, 0);
      if (Game.hud.target) {
        screenCallout('OUT OF RANGE', 'miss', 0.9);
      }
      break;
    case 'ouch':
      cam.shake = Math.min(1.4, cam.shake + (e.a > 0 ? 0.9 : 0.45));
      sparks(e.x, e.y, e.z, pVel[0], pVel[1], pVel[2], e.a > 0 ? 14 : 8, 40, e.a > 0 ? 255 : 120,
        e.a > 0 ? 160 : 210, e.a > 0 ? 80 : 255);
      flashLight(e.x, e.y, e.z, pVel[0], pVel[1], pVel[2], 20, e.a > 0 ? 2 : 0.6, e.a > 0 ? 0.8 : 1.2, e.a > 0 ? 0.3 : 2.2,
        0.3);
      break;
    case 'warp':
      v = velOf(e.ref, ev3);
      flashLight(e.x, e.y, e.z, v[0], v[1], v[2], 90 * e.a, 1.2, 0.5, 0.6, 0.5);
      emitP(K_RING, C.RING, e.x, e.y, e.z, v[0], v[1], v[2], 0.5, 2 * e.a, 26 * e.a, 255, 90, 110, 200, 0);
      if (e.ref) {
        trailN[e.ref.id] = 0;
        foeSeen[e.ref.id] = 0;
      }
      break;
    case 'shieldBreak':
      v = velOf(e.ref, ev3);
      emitP(K_RING, C.RING, e.x, e.y, e.z, v[0], v[1], v[2], 0.8, 30, 150, 255, 80, 130, 255, 0);
      emitP(K_GLOW, C.BLOB, e.x, e.y, e.z, v[0], v[1], v[2], 0.6, 40, 110, 255, 90, 150, 200, 0);
      sparks(e.x, e.y, e.z, v[0], v[1], v[2], 40, 160, 255, 110, 170);
      flashLight(e.x, e.y, e.z, v[0], v[1], v[2], 200, 2.4, 0.8, 1.4, 0.8);
      cam.shake = Math.min(1.4, cam.shake + 0.5);
      shieldBurst = 1;
      break;
    case 'shieldUp':
      shieldBurst = 0.6;
      break;
    case 'launch':
      showBanner('LAUNCH', 1.6, false);
      cam.shake = 0.5;
      break;
    default:
      break;
  }
}

/* ---------------- drawing ---------------- */

var fireFlash = 0;
var fireHeavy = false;
var shieldBurst = 0;
var SL = [1, 0, 0];
var SU = [0, 1, 0];
var SF = [0, 0, 1];
var HL = [1, 0, 0];
var HU = [0, 1, 0];

function setShipUniforms(pr) {
  var Lt = Scene.LIGHT;
  gl.uniformMatrix4fv(pr.u.uVP, false, vpNear);
  gl.uniform3fv(pr.u.uSun, Lt.sun);
  gl.uniform3fv(pr.u.uSunCol, Lt.sunCol);
  gl.uniform3fv(pr.u.uFill, Lt.fill);
  gl.uniform3fv(pr.u.uFillCol, Lt.fillCol);
  gl.uniform3fv(pr.u.uAmb, Lt.amb);
  gl.uniform3fv(pr.u.uRimCol, Lt.rim);
  gl.uniform4f(pr.u.uPt, ptl.x, ptl.y, ptl.z, ptl.r);
  gl.uniform3f(pr.u.uPtCol, ptl.cr, ptl.cg, ptl.cb);
  gl.uniform1i(pr.u.uTex, 0);
}

function drawMesh(pr, mesh, tris, panel, px, py, pz, L, U, F, s, radius, eng, fr, fg, fb) {
  var x = px - cam.x;
  var y = py - cam.y;
  var z = pz - cam.z;
  if (!R3.sphereVisible(planes, x, y, z, radius * s)) {
    return false;
  }
  R3.basisMat3(rot, L, U, F, s);
  gl.uniformMatrix3fv(pr.u.uRot, false, rot);
  gl.uniform3f(pr.u.uOff, x, y, z);
  gl.uniform1f(pr.u.uEng, eng);
  gl.uniform3f(pr.u.uFlash, fr, fg, fb);
  gl.uniform1f(pr.u.uPanel, panel);
  gl.bindBuffer(gl.ARRAY_BUFFER, mesh.vbo);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.ibo);
  R3.bindLit();
  gl.drawElements(gl.TRIANGLES, mesh.count, gl.UNSIGNED_SHORT, 0);
  fs.draws++;
  fs.tris += tris;
  return true;
}

function drawShips() {
  var P = Game.player;
  gl.enable(gl.DEPTH_TEST);
  gl.depthMask(true);
  gl.enable(gl.CULL_FACE);
  gl.disable(gl.BLEND);
  var pr = R3.use(R3.progs.ship);
  setShipUniforms(pr);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, Scene.tex.panel);
  // nearest first: the fighter covers the middle of the screen
  var pm = Ships.get('player');
  // the nozzles flare on the drive but stay cyan: past ~1.7 the face saturates to a white disc
  var eng = 0.45 + 0.85 * feed.drive + fireFlash * 0.35;
  var hurt = P.down ? P.flash * 0.6 : 0;
  drawMesh(pr, pm.mesh, pm.tris, pm.panel, P.pos[0], P.pos[1], P.pos[2], P.L, P.U, P.F, 1, pm.radius, eng,
    hurt, hurt * 0.5, hurt * 0.2);
  for (var i = 0; i < MAXF; i++) {
    var f = Game.foes[i];
    if (!f.on) {
      continue;
    }
    var m = Ships.get(f.kind);
    var fl = f.flash * 0.7;
    var fe = f.kind === 'gunship' ? 1.1 : 1.0 + 0.25 * Math.sin(T * 9 + i);
    var dying = f.dying > 0 && f.kind === 'gunship' ? 0.35 + 0.35 * Math.sin(T * 30) : 0;
    drawMesh(pr, m.mesh, m.tris, m.panel, f.pos[0], f.pos[1], f.pos[2], f.L, f.U, f.F, 1, m.radius, fe,
      fl + dying, fl * 0.8 + dying * 0.4, fl * 0.6 + dying * 0.1);
  }
  var st = Ships.get('station');
  drawMesh(pr, st.mesh, st.tris, st.panel, 0, 0, 0, SL, SU, SF, 1, st.radius, 1.0, 0, 0, 0);
  if (st.spin) {
    var a = T * st.spin.rate;
    HL[0] = Math.cos(a); HL[1] = Math.sin(a); HL[2] = 0;
    HU[0] = -Math.sin(a); HU[1] = Math.cos(a); HU[2] = 0;
    drawMesh(pr, st.spin.mesh, st.spin.tris, st.panel, 0, 0, 0, HL, HU, SF, 1, 260, 1.0, 0, 0, 0);
  }
}

var hitU = new Float32Array(12);
var HEX_UV = [0, 0, 0, 0];

function shieldHits(hits) {
  var any = false;
  for (var i = 0; i < 3; i++) {
    var h = hits[i];
    hitU[i * 4] = h.x;
    hitU[i * 4 + 1] = h.y;
    hitU[i * 4 + 2] = h.z;
    hitU[i * 4 + 3] = h.age;
    if (h.age < 1) {
      any = true;
    }
  }
  return any;
}

function drawShield(pr, px, py, pz, L, U, F, rad, base, r, g, b) {
  var x = px - cam.x;
  var y = py - cam.y;
  var z = pz - cam.z;
  var big = Math.max(rad[0], rad[1], rad[2]);
  if (!R3.sphereVisible(planes, x, y, z, big)) {
    return;
  }
  rot[0] = L[0] * rad[0]; rot[1] = L[1] * rad[0]; rot[2] = L[2] * rad[0];
  rot[3] = U[0] * rad[1]; rot[4] = U[1] * rad[1]; rot[5] = U[2] * rad[1];
  rot[6] = F[0] * rad[2]; rot[7] = F[1] * rad[2]; rot[8] = F[2] * rad[2];
  gl.uniformMatrix3fv(pr.u.uRot, false, rot);
  gl.uniform3f(pr.u.uOff, x, y, z);
  gl.uniform4f(pr.u.uH0, hitU[0], hitU[1], hitU[2], hitU[3]);
  gl.uniform4f(pr.u.uH1, hitU[4], hitU[5], hitU[6], hitU[7]);
  gl.uniform4f(pr.u.uH2, hitU[8], hitU[9], hitU[10], hitU[11]);
  gl.uniform1f(pr.u.uBase, base);
  gl.uniform3f(pr.u.uCol, r, g, b);
  var sm = Scene.mesh.shield;
  gl.bindBuffer(gl.ARRAY_BUFFER, sm.vbo);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, sm.ibo);
  R3.bindPosUV();
  gl.drawElements(gl.TRIANGLES, sm.count, gl.UNSIGNED_SHORT, 0);
  fs.draws++;
  fs.tris += sm.tris;
}

function drawShields() {
  var P = Game.player;
  var pr = null;
  var hc = HEX_UV;
  for (var i = 0; i < MAXF; i++) {
    var f = Game.foes[i];
    if (!f.on || f.kind !== 'gunship' || f.dying > 0) {
      continue;
    }
    var any = shieldHits(f.hits);
    if (!f.shieldUp && !any && shieldBurst <= 0) {
      continue;
    }
    if (!pr) {
      pr = beginShields(hc);
    }
    var base = f.shieldUp ? 0.32 + 0.25 * Game.hud.surge : shieldBurst * 0.8;
    drawShield(pr, f.pos[0], f.pos[1], f.pos[2], f.L, f.U, f.F, Ships.get('gunship').shield, base, 1.0, 0.32, 0.5);
  }
  if (shieldHits(P.hits)) {
    if (!pr) {
      pr = beginShields(hc);
    }
    drawShield(pr, P.pos[0], P.pos[1], P.pos[2], P.L, P.U, P.F, Ships.get('player').shield, 0,
      P.down ? 1.0 : 0.35, P.down ? 0.45 : 0.8, P.down ? 0.2 : 1.0);
  }
  if (pr) {
    gl.depthMask(true);
    gl.disable(gl.BLEND);
  }
}

function beginShields(hc) {
  var pr = R3.use(R3.progs.shield);
  gl.enable(gl.BLEND);
  gl.blendFunc(gl.ONE, gl.ONE);
  gl.depthMask(false);
  gl.enable(gl.CULL_FACE);
  gl.uniformMatrix4fv(pr.u.uVP, false, vpNear);
  gl.uniform1f(pr.u.uT, T % 1000);
  gl.uniform1i(pr.u.uTex, 0);
  gl.uniform4f(pr.u.uCell, hc[0] / 255, hc[1] / 255, (hc[2] - hc[0]) / 255, (hc[3] - hc[1]) / 255);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, Scene.tex.atlas);
  return pr;
}

/* ---------------- the effect buffer ---------------- */

var DUST = 110;
var DUST_BOX = 260;
var dust = new Float32Array(DUST * 3);

function initDust() {
  for (var i = 0; i < DUST; i++) {
    dust[i * 3] = (Math.random() - 0.5) * DUST_BOX;
    dust[i * 3 + 1] = (Math.random() - 0.5) * DUST_BOX;
    dust[i * 3 + 2] = (Math.random() - 0.5) * DUST_BOX;
  }
}

/** Dust drifting past: the one thing that shows speed in empty space. Stored camera-relative. */
function drawDust(dt) {
  var h = DUST_BOX / 2;
  var dx = cam.x - cam.px;
  var dy = cam.y - cam.py;
  var dz = cam.z - cam.pz;
  var blur = 0.05;
  for (var i = 0; i < DUST; i++) {
    var o = i * 3;
    var x = dust[o] - dx;
    var y = dust[o + 1] - dy;
    var z = dust[o + 2] - dz;
    if (x > h) { x -= DUST_BOX; } else if (x < -h) { x += DUST_BOX; }
    if (y > h) { y -= DUST_BOX; } else if (y < -h) { y += DUST_BOX; }
    if (z > h) { z -= DUST_BOX; } else if (z < -h) { z += DUST_BOX; }
    dust[o] = x;
    dust[o + 1] = y;
    dust[o + 2] = z;
    var d = Math.sqrt(x * x + y * y + z * z);
    if (d < 4 || d > h) {
      continue;
    }
    var a = 150 * Math.min(1, (d - 4) / 12) * (1 - d / h);
    streak(x, y, z, x + cam.vx * blur, y + cam.vy * blur, z + cam.vz * blur, 0.06 + d * 0.0012, C.SPARK, false,
      190, 215, 255, a, a * 0.2, 0);
  }
  void dt;
}

/** The sun: a disc, its glare and starburst, and a few faint ghosts when it is on screen. */
function drawSun() {
  var S = Scene.SUN;
  var vis = Scene.sunVisible();
  if (vis <= 0) {
    return;
  }
  var D = 6000;
  var x = S[0] * D;
  var y = S[1] * D;
  var z = S[2] * D;
  sprite(x, y, z, 520, 0, C.CORE, 255, 246, 225, 255 * vis, 0);
  sprite(x, y, z, 2300, 0, C.BLOB, 255, 196, 140, 90 * vis, 0);
  sprite(x, y, z, 1900, T * 0.02, C.FLARE, 255, 230, 200, 120 * vis, 0);
  // ghosts along the line through the screen centre
  var m = vpNear;
  var X = m[0] * x + m[4] * y + m[8] * z;
  var Y = m[1] * x + m[5] * y + m[9] * z;
  var W = m[3] * x + m[7] * y + m[11] * z;
  if (W <= 0) {
    return;
  }
  var nx = X / W;
  var ny = Y / W;
  if (nx < -1.3 || nx > 1.3 || ny < -1.3 || ny > 1.3) {
    return;
  }
  var on = vis * Math.max(0, 1 - Math.sqrt(nx * nx + ny * ny) / 1.6);
  var tx = Math.tan(cam.fov / 2) * (canvas.width / canvas.height);
  var ty = Math.tan(cam.fov / 2);
  var GH = [-0.35, 0.3, -0.75, -1.15];
  var GS = [0.06, 0.03, 0.1, 0.18];
  var GA = [60, 45, 34, 26];
  for (var g = 0; g < 4; g++) {
    var k = GH[g];
    var dx = cam.F[0] + cam.R[0] * nx * k * tx + cam.U[0] * ny * k * ty;
    var dy = cam.F[1] + cam.R[1] * nx * k * tx + cam.U[1] * ny * k * ty;
    var dz = cam.F[2] + cam.R[2] * nx * k * tx + cam.U[2] * ny * k * ty;
    var dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
    var r = 3 / dl;
    sprite(dx * r, dy * r, dz * r, GS[g] * 3, 0, C.GHOST, g % 2 ? 140 : 255, g % 2 ? 220 : 170, g % 2 ? 255 : 110,
      GA[g] * on, 0);
  }
}

var engW = [0, 0, 0];

function engineWorld(o, e, out) {
  out[0] = o.pos[0] + o.L[0] * e[0] + o.U[0] * e[1] + o.F[0] * e[2];
  out[1] = o.pos[1] + o.L[1] * e[0] + o.U[1] * e[1] + o.F[1] * e[2];
  out[2] = o.pos[2] + o.L[2] * e[0] + o.U[2] * e[1] + o.F[2] * e[2];
  return out;
}

/** An engine: hot core, halo, and a plume back along the ship's axis. */
function drawEngine(o, e, thrust, plume) {
  engineWorld(o, e.p, engW);
  var x = engW[0] - cam.x;
  var y = engW[1] - cam.y;
  var z = engW[2] - cam.z;
  var c = e.col;
  var r = e.r;
  var th = Math.min(1.4, thrust);
  // a white-hot core tinted toward the exhaust colour, a coloured halo, and the plume
  sprite(x, y, z, r * (0.5 + 0.25 * th), T * 3, C.CORE, 70 + c[0] * 0.72, 70 + c[1] * 0.72, 70 + c[2] * 0.72,
    130 + 60 * th, 0);
  sprite(x, y, z, r * (1.5 + 0.9 * th), 0, C.BLOB, c[0], c[1], c[2], 40 + 45 * th, 0);
  var len = r * plume * (2.5 + 5 * th);
  streak(x, y, z, x - o.F[0] * len, y - o.F[1] * len, z - o.F[2] * len, r * (0.55 + 0.25 * th), C.STREAK, true,
    c[0], c[1], c[2], 160 + 60 * th, 0, 0);
}

function drawLights(model, o, pos, minAng) {
  var ls = model.lights;
  for (var i = 0; i < ls.length; i++) {
    var l = ls[i];
    var on = 1;
    if (l.blink > 0) {
      var ph = (T * l.blink + l.phase) % 1;
      on = ph < 0.14 ? 1 : (ph < 0.3 ? 0.25 * (1 - (ph - 0.14) / 0.16) : 0);
      if (on <= 0) {
        continue;
      }
    }
    var wx;
    var wy;
    var wz;
    if (o) {
      engineWorld(o, l.p, engW);
      wx = engW[0];
      wy = engW[1];
      wz = engW[2];
    } else {
      wx = pos[0] + l.p[0];
      wy = pos[1] + l.p[1];
      wz = pos[2] + l.p[2];
    }
    var x = wx - cam.x;
    var y = wy - cam.y;
    var z = wz - cam.z;
    var d = Math.sqrt(x * x + y * y + z * z);
    var s = Math.max(l.size, d * minAng);
    sprite(x, y, z, s, 0, C.CORE, l.col[0], l.col[1], l.col[2], 255 * on, 0);
    sprite(x, y, z, s * 2.6, 0, C.BLOB, l.col[0], l.col[1], l.col[2], 70 * on, 0);
  }
}

var STATION_POS = [0, 0, 0];

function drawBolts() {
  var B = Game.bolts;
  for (var i = 0; i < B.length; i++) {
    var b = B[i];
    if (!b.on || b.t > b.T) {
      continue;
    }
    var x = b.x - cam.x;
    var y = b.y - cam.y;
    var z = b.z - cam.z;
    var len;
    var w;
    var cr;
    var cg;
    var cb;
    var gr;
    var gg;
    var gb;
    // Long tracers: from the chase camera a bolt flies almost straight away, so a short one
    // foreshortens to a dot. A long fading tail draws the line from the wing gun to the target.
    if (b.mine) {
      len = b.heavy ? 95 : 75;
      w = b.heavy ? 1.6 : 1.0;
      if (b.heavy) {
        cr = 255; cg = 238; cb = 190; gr = 255; gg = 170; gb = 60;
      } else {
        cr = 200; cg = 248; cb = 255; gr = 40; gg = 200; gb = 255;
      }
    } else {
      len = b.heavy ? 40 : 30;
      w = b.heavy ? 1.3 : 0.8;
      cr = 255; cg = 170; cb = 150; gr = 255; gg = 50; gb = 30;
    }
    // never longer than the distance travelled, so it leaves the gun rather than appearing behind it
    var trav = Math.sqrt((b.x - b.sx) * (b.x - b.sx) + (b.y - b.sy) * (b.y - b.sy) + (b.z - b.sz) * (b.z - b.sz));
    if (b.mine) {
      trav = Math.max(trav - Game.player.v * b.t, 2);
    }
    len = Math.min(len, Math.max(2, trav));
    var tx = x - b.dx * len;
    var ty = y - b.dy * len;
    var tz = z - b.dz * len;
    // a glow sheath, the hot core, and a bright head that stays readable as the bolt flies away
    streak(tx, ty, tz, x, y, z, w * 3.2, C.STREAK, false, gr, gg, gb, 0, 170, 0);
    streak(tx, ty, tz, x, y, z, w, C.BOLT, false, cr, cg, cb, 40, 255, 0);
    sprite(x, y, z, w * 7, 0, C.BLOB, gr, gg, gb, 170, 0);
    sprite(x, y, z, w * 2.4, 0, C.CORE, cr, cg, cb, 255, 0);
  }
}

function drawShipFx() {
  var P = Game.player;
  var i;
  var pm = Ships.get('player');
  var thrust = 0.35 + 1.0 * feed.drive + fireFlash * 0.4;
  if (P.down) {
    thrust *= 0.5 + 0.5 * Math.abs(Math.sin(T * 17));
  }
  for (i = 0; i < pm.engines.length; i++) {
    drawEngine(P, pm.engines[i], thrust, 1.0);
  }
  drawLights(pm, P, null, 0);
  for (i = 0; i < MAXF; i++) {
    var f = Game.foes[i];
    if (!f.on) {
      continue;
    }
    var m = Ships.get(f.kind);
    var fx = f.pos[0] - cam.x;
    var fy = f.pos[1] - cam.y;
    var fz = f.pos[2] - cam.z;
    if (!R3.sphereVisible(planes, fx, fy, fz, m.radius * 4 + 80)) {
      continue;
    }
    var th = f.kind === 'gunship' ? 1.0 : 0.9 + 0.25 * Math.sin(T * 9 + i);
    for (var e = 0; e < m.engines.length; e++) {
      drawEngine(f, m.engines[e], th, f.kind === 'gunship' ? 1.6 : 1.4);
    }
    drawLights(m, f, null, 0.003);
    // the engine trail: where the raider has been
    var n = trailN[i];
    if (n > 1 && f.kind === 'raider') {
      var h = trailHead[i];
      var base = i * TRN;
      var c = m.engines[0].col;
      for (var k = 0; k < n - 1; k++) {
        var a0 = ((h - k + TRN) % TRN + base) * 3;
        var a1 = ((h - k - 1 + TRN) % TRN + base) * 3;
        var al0 = 170 * (1 - k / (n - 1));
        var al1 = 170 * (1 - (k + 1) / (n - 1));
        streak(trail[a0] - cam.x, trail[a0 + 1] - cam.y, trail[a0 + 2] - cam.z, trail[a1] - cam.x, trail[a1 + 1] - cam.y,
          trail[a1 + 2] - cam.z, 1.1 + k * 0.2, C.TRAIL, false, c[0], c[1] * 0.8, c[2] * 0.7, al0, al1, 0);
      }
    }
    // arriving from a warp: a streak of light that snaps into the ship
    if (f.warp > 0) {
      var wl = 420 * f.warp * f.warp;
      streak(fx - f.F[0] * wl, fy - f.F[1] * wl, fz - f.F[2] * wl, fx, fy, fz, (f.kind === 'gunship' ? 14 : 4) * f.warp,
        C.STREAK, false, 255, 150, 170, 255 * f.warp, 255 * f.warp, 0);
      sprite(fx, fy, fz, (f.kind === 'gunship' ? 90 : 26) * f.warp, 0, C.FLARE, 255, 200, 220, 255 * f.warp, 0);
    }
  }
  var st = Ships.get('station');
  drawLights(st, null, STATION_POS, 0.0035);
  for (i = 0; i < st.engines.length; i++) {
    var se = st.engines[i];
    var sx = se.p[0] - cam.x;
    var sy = se.p[1] - cam.y;
    var sz = se.p[2] - cam.z;
    sprite(sx, sy, sz, se.r * 3.4, 0, C.BLOB, se.col[0], se.col[1], se.col[2], 80, 0);
  }
}

function drawFx(dt) {
  fxBuf.mb.reset();
  // over-blended first (smoke, hull plates), additive after
  drawParticles(0);
  drawSun();
  drawDust(dt);
  drawShipFx();
  drawBolts();
  drawParticles(1);
  var q = fxBuf.quads();
  fs.quads = q;
  if (q === 0) {
    return;
  }
  var pr = R3.use(R3.progs.fx);
  gl.uniformMatrix4fv(pr.u.uVP, false, vpNear);
  gl.uniform1i(pr.u.uTex, 0);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, Scene.tex.atlas);
  gl.enable(gl.BLEND);
  gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
  gl.enable(gl.DEPTH_TEST);
  gl.depthMask(false);
  gl.disable(gl.CULL_FACE);
  fxBuf.flush();
  R3.bindFx();
  gl.drawElements(gl.TRIANGLES, q * 6, gl.UNSIGNED_SHORT, 0);
  fs.draws++;
  fs.tris += q * 2;
  gl.depthMask(true);
  gl.disable(gl.BLEND);
}

function render(dt) {
  fs.draws = 0;
  fs.tris = 0;
  var w = canvas.width;
  var h = canvas.height;
  gl.viewport(0, 0, w, h);
  gl.depthMask(true);
  gl.depthRange(0, 1);
  gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
  var aspect = w / h;
  R3.viewProj(vpFar, cam.fov, aspect, FAR_NEAR, FAR_FAR, cam.F, cam.up);
  R3.viewProj(vpNear, cam.fov, aspect, NEAR, FAR, cam.F, cam.up);
  R3.frustum(planes, vpNear);
  Scene.drawFar(vpFar, T, quality.scale, fs);
  gl.depthRange(0, 0.7);
  drawShips();
  drawShields();
  drawFx(dt);
  gl.depthRange(0, 1);
}

/* ---------------- HUD ---------------- */

var H = {};
var pj = [0, 0, 0];

function setText(e, v) {
  if (e.__t !== v) {
    e.__t = v;
    e.textContent = v;
  }
}

function setCls(e, name, on) {
  var k = '__c_' + name;
  if (e[k] !== on) {
    e[k] = on;
    if (on) {
      e.classList.add(name);
    } else {
      e.classList.remove(name);
    }
  }
}

function setShow(e, on) {
  if (e.__s !== on) {
    e.__s = on;
    e.style.display = on ? 'block' : 'none';
  }
}

function setOpacity(e, v) {
  v = Math.round(v * 20) / 20;
  if (e.__o !== v) {
    e.__o = v;
    e.style.opacity = String(v);
  }
}

function setXform(e, x, y, extra) {
  x = Math.round(x);
  y = Math.round(y);
  var key = x * 100003 + y + (extra || '');
  if (e.__x !== key) {
    e.__x = key;
    e.style.transform = 'translate(' + x + 'px,' + y + 'px)' + (extra || '');
  }
}

function setScaleX(e, v) {
  v = Math.round(Math.max(0, Math.min(1, v)) * 200) / 200;
  if (e.__sx !== v) {
    e.__sx = v;
    e.style.transform = 'scaleX(' + v + ')';
  }
}

/** World -> CSS pixels into pj. False if behind the camera (pj then holds the clip x, y). */
function project(x, y, z) {
  var cx = x - cam.x;
  var cy = y - cam.y;
  var cz = z - cam.z;
  var m = vpNear;
  var X = m[0] * cx + m[4] * cy + m[8] * cz + m[12];
  var Y = m[1] * cx + m[5] * cy + m[9] * cz + m[13];
  var W = m[3] * cx + m[7] * cy + m[11] * cz + m[15];
  pj[2] = W;
  if (W <= 0.5) {
    pj[0] = X;
    pj[1] = Y;
    return false;
  }
  pj[0] = (X / W * 0.5 + 0.5) * cssW;
  pj[1] = (0.5 - Y / W * 0.5) * cssH;
  return true;
}

var CALLS = 7;
var calls = [];

function initHud() {
  var ids = ['brk', 'cTL', 'cTR', 'cBL', 'cBR', 'tLbl', 'tName', 'tDist', 'tHpFill', 'arrow', 'ret', 'retFill',
    'shieldBox', 'shieldFill', 'shieldPct', 'waveBox', 'waveText', 'pips', 'scoreBox', 'killNum', 'streakNum',
    'bestNum', 'surgeBox', 'surgeCap', 'surgeFill', 'gapBox', 'gapText', 'gapRange', 'gapMark', 'gapHint', 'banner',
    'bannerText', 'say', 'sayText', 'launch', 'launchPips', 'launchText', 'splash', 'splashState'];
  for (var i = 0; i < ids.length; i++) {
    H[ids[i]] = el(ids[i]);
  }
  var host = el('calls');
  for (var c = 0; c < CALLS; c++) {
    var d = document.createElement('div');
    d.className = 'call';
    host.appendChild(d);
    calls.push({ el: d, on: false, x: 0, y: 0, z: 0, vx: 0, vy: 0, vz: 0, age: 0, life: 1, screen: false, cls: '' });
  }
  H.pipEls = [];
  H.pipKey = '';
  H.launchPipEls = H.launchPips.getElementsByTagName('span');
  // the range zone on the gap track: 0..GAP_SCALE metres
  H.gapRange.style.width = (Game.RANGE / GAP_SCALE * 100) + '%';
}

var GAP_SCALE = 1000;
var callNext = 0;

function callout(text, cls, x, y, z, vx, vy, vz, life) {
  var c = calls[callNext];
  callNext = (callNext + 1) % CALLS;
  c.on = true;
  c.screen = false;
  c.x = x; c.y = y; c.z = z;
  c.vx = vx; c.vy = vy; c.vz = vz;
  c.age = 0;
  c.life = life;
  if (c.cls !== cls) {
    c.el.className = 'call ' + cls;
    c.cls = cls;
  }
  setText(c.el, text);
}

function screenCallout(text, cls, life) {
  callout(text, cls, 0, 0, 0, 0, 0, 0, life);
  calls[(callNext + CALLS - 1) % CALLS].screen = true;
}

function showBanner(text, secs, bad) {
  setText(H.bannerText, text);
  setCls(H.banner, 'bad', !!bad);
  banner.until = T + (secs || 2.5);
  banner.start = T;
}

function showSay(text, secs) {
  setText(H.sayText, text);
  say.until = T + (secs || 3);
  say.start = T;
}

var retPos = [0, 0];
var hudTick = 0;

function stepHud(dt) {
  var h = Game.hud;
  var P = Game.player;
  var i;
  // ---- reticle: where the guns point, 300 m out; its ring is the drive ----
  var onR = project(P.pos[0] + P.F[0] * 300, P.pos[1] + P.F[1] * 300, P.pos[2] + P.F[2] * 300);
  if (onR) {
    retPos[0] = pj[0];
    retPos[1] = pj[1];
  }
  setXform(H.ret, retPos[0], retPos[1], fireFlash > 0.05 ? ' scale(' + (1 + fireFlash * 0.35).toFixed(2) + ')' : '');
  var fill = feed.prog >= 0 ? feed.prog : 0;
  if (fireFlash > 0.05) {
    fill = 1;
  }
  var off = Math.round(220 * (1 - fill));
  if (H.retFill.__o !== off) {
    H.retFill.__o = off;
    H.retFill.style.strokeDashoffset = off;
  }
  setCls(H.ret, 'fired', fireFlash > 0.05 && !fireHeavy);
  setCls(H.ret, 'heavy', fireFlash > 0.05 && fireHeavy);
  fireFlash = Math.max(0, fireFlash - dt * 3.5);
  shieldBurst = Math.max(0, shieldBurst - dt * 1.5);
  // ---- target bracket ----
  var tg = h.target;
  var showB = false;
  var showA = false;
  if (tg && h.phase !== 'launch') {
    var m = Ships.get(tg.kind);
    var vis = project(tg.pos[0], tg.pos[1], tg.pos[2]);
    var margin = 40;
    if (vis && pj[0] > margin && pj[0] < cssW - margin && pj[1] > margin && pj[1] < cssH - margin) {
      showB = true;
      var f = 1 / Math.tan(cam.fov / 2);
      var rp = Math.max(26, Math.min(220, m.radius * 0.8 / pj[2] * f * cssH * 0.5));
      setXform(H.brk, pj[0], pj[1]);
      setXform(H.cTL, -rp, -rp);
      setXform(H.cTR, rp, -rp);
      setXform(H.cBL, -rp, rp);
      setXform(H.cBR, rp, rp);
      setXform(H.tLbl, 0, rp + 14);
      setCls(H.brk, 'inrange', h.inRange);
      setText(H.tName, tg.kind === 'gunship' ? (tg.shieldUp ? 'GUNSHIP - SHIELDED' : 'GUNSHIP - OPEN') : 'RAIDER');
      setText(H.tDist, Math.round(h.gap) + ' m');
      setScaleX(H.tHpFill, tg.hp / tg.hpMax);
    } else {
      // off screen: an arrow on the edge, pointing the way
      showA = true;
      var ax = pj[0];
      var ay = pj[1];
      if (vis) {
        ax = ax / cssW * 2 - 1;
        ay = 1 - ay / cssH * 2;
      } else {
        ax = -ax;
        ay = -ay;
      }
      var ang = Math.atan2(-ay, ax);
      var ex = cssW / 2 + Math.cos(ang) * (cssW / 2 - 70);
      var ey = cssH / 2 + Math.sin(ang) * (cssH / 2 - 70);
      setXform(H.arrow, ex, ey, ' rotate(' + Math.round(ang * 57.3) + 'deg)');
    }
  }
  setShow(H.brk, showB);
  setShow(H.arrow, showA);
  // ---- callouts ----
  for (i = 0; i < CALLS; i++) {
    var c = calls[i];
    if (!c.on) {
      continue;
    }
    c.age += dt;
    if (c.age >= c.life) {
      c.on = false;
      setOpacity(c.el, 0);
      continue;
    }
    var u = c.age / c.life;
    var sx;
    var sy;
    if (c.screen) {
      sx = retPos[0];
      sy = retPos[1] - 64;
    } else {
      c.x += c.vx * dt;
      c.y += c.vy * dt;
      c.z += c.vz * dt;
      if (!project(c.x, c.y, c.z)) {
        setOpacity(c.el, 0);
        continue;
      }
      sx = pj[0] + 30;
      sy = pj[1] - 30;
    }
    var pop = u < 0.12 ? 0.6 + u / 0.12 * 0.5 : (u < 0.22 ? 1.1 - (u - 0.12) : 1);
    setXform(c.el, sx, sy - u * 40, ' translate(-50%,-50%) scale(' + pop.toFixed(2) + ')');
    setOpacity(c.el, u > 0.7 ? (1 - u) / 0.3 : 1);
  }
  // ---- banners ----
  setOpacity(H.banner, bannerAlpha(banner));
  setOpacity(H.say, bannerAlpha(say));
  // ---- slower panels, ten times a second ----
  hudTick -= dt;
  if (hudTick > 0) {
    return;
  }
  hudTick = 0.1;
  var launch = h.phase === 'launch';
  setShow(H.launch, launch && !splashShown);
  if (launch) {
    for (i = 0; i < 3; i++) {
      setCls(H.launchPipEls[i], 'on', i < 3 - h.launchLeft);
    }
  }
  setShow(H.shieldBox, !launch);
  setShow(H.waveBox, !launch);
  setShow(H.scoreBox, !launch);
  setShow(H.gapBox, !launch);
  setShow(H.ret, !launch);
  setScaleX(H.shieldFill, P.shield / 100);
  setText(H.shieldPct, Math.round(P.shield) + '%');
  setCls(H.shieldBox, 'low', P.shield < 35);
  setCls(H.shieldBox, 'down', P.down);
  setText(H.waveText, h.phase === 'breather' ? 'WAVE ' + h.wave + ' CLEAR' : 'WAVE ' + Math.max(1, h.wave));
  setCls(H.waveBox, 'rest', h.resting);
  setText(H.killNum, String(h.kills));
  setText(H.streakNum, h.streak > 1 ? 'x' + h.streak : String(h.streak));
  setText(H.bestNum, String(Math.max(h.best, h.wave)));
  updatePips(h);
  // gap
  if (tg && h.gap > 0) {
    setText(H.gapText, Math.round(h.gap) + ' m');
    if (!H.gapW) {
      H.gapW = H.gapMark.parentNode.clientWidth || 600;
    }
    setXform(H.gapMark, Math.min(1, h.gap / GAP_SCALE) * H.gapW, 0);
    setCls(H.gapBox, 'inrange', h.inRange);
    var rate = h.gapRate;
    var hint;
    var cls;
    if (h.resting) {
      hint = 'ROW TO GIVE CHASE';
      cls = 'warn';
    } else if (h.inRange && rate > 4) {
      hint = 'IN RANGE - IT IS PULLING AWAY, PULL HARDER';
      cls = 'warn';
    } else if (h.inRange) {
      hint = 'IN RANGE - EVERY DRIVE FIRES';
      cls = 'good';
    } else if (rate < -3) {
      hint = 'CLOSING ' + Math.round(-rate) + ' m/s';
      cls = 'good';
    } else if (rate > 3) {
      hint = 'PULLING AWAY ' + Math.round(rate) + ' m/s - ROW HARDER';
      cls = 'bad';
    } else {
      hint = 'HOLDING - ROW A LITTLE HARDER';
      cls = 'warn';
    }
    setText(H.gapHint, hint);
    if (H.gapHint.__k !== cls) {
      H.gapHint.__k = cls;
      H.gapHint.className = cls;
    }
  } else {
    setText(H.gapText, '-');
    setText(H.gapHint, h.phase === 'breather' ? 'NEXT WAVE IN ' + Math.max(1, Math.ceil(h.breather)) : 'FINDING A TARGET');
    if (H.gapHint.__k !== '') {
      H.gapHint.__k = '';
      H.gapHint.className = '';
    }
  }
  // gunship surge
  setShow(H.surgeBox, h.gunship);
  if (h.gunship) {
    var gs = tg && tg.kind === 'gunship' ? tg : null;
    var open = gs && !gs.shieldUp;
    setCls(H.surgeBox, 'open', !!open);
    if (open) {
      setText(H.surgeCap, 'SHIELD DOWN - FIRE! ' + Math.max(0, Math.ceil(h.shieldDownT)) + ' s');
      setScaleX(H.surgeFill, h.shieldDownT / 12);
    } else {
      setText(H.surgeCap, 'BREAK ITS SHIELD - SURGE ' + Math.round(h.surge * 10) + ' / 10 s');
      setScaleX(H.surgeFill, h.surge);
    }
  }
}

function bannerAlpha(b) {
  if (T > b.until) {
    return 0;
  }
  var a = Math.min(1, (T - b.start) / 0.15);
  var out = Math.min(1, (b.until - T) / 0.4);
  return Math.min(a, out);
}

function updatePips(h) {
  var key = '';
  for (var i = 0; i < Game.foes.length; i++) {
    var f = Game.foes[i];
    if (f.on || i < h.total) {
      key += f.on && f.dying === 0 ? (f.kind === 'gunship' ? 'G' : 'R') : 'x';
    }
  }
  if (h.phase === 'launch') {
    key = '';
  }
  if (key === H.pipKey) {
    return;
  }
  H.pipKey = key;
  var host = H.pips;
  while (host.childNodes.length < key.length) {
    host.appendChild(document.createElement('span'));
  }
  for (var k = 0; k < host.childNodes.length; k++) {
    var s = host.childNodes[k];
    if (k >= key.length) {
      s.style.display = 'none';
      continue;
    }
    s.style.display = '';
    var ch = key.charAt(k);
    s.className = ch === 'x' ? 'dead' : (ch === 'G' ? 'gs' : '');
  }
}

/* ---------------- the feed from WAKE ---------------- */

var feed = { w: 0, r: 0, t: 0, drive: 0, driveTarget: 0, prog: -1, at: 0 };

window.wakeFeed = function (d) {
  if (!d) {
    return;
  }
  var I = Game.input;
  I.speed = Number(d.s) || 0;
  if (Number(d.q) > 0.5) {
    I.typS = Number(d.q);
  }
  if (Number(d.p) > 20) {
    I.typW = Number(d.p);
  }
  if (d.n !== undefined) {
    var n = Number(d.n) || 0;
    if (n > I.strokes) {
      I.lastStrokeT = Game.game.t;
    }
    I.strokes = n;
  }
  feed.w = Number(d.w) || 0;
  feed.r = Number(d.r) || 0;
  feed.t = Number(d.t) || 0;
  feed.driveTarget = Math.max(0, Math.min(1, Number(d.d) || 0));
  feed.prog = d.c === undefined ? -1 : Number(d.c);
  feed.at = T;
  if (d.f && d.f.length) {
    for (var i = 0; i < d.f.length; i++) {
      Game.fire(Math.max(0.3, Math.min(2.2, Number(d.f[i]) || 1)));
    }
  }
};

window.wakeSave = function () {
  reportPerf();
};

/* ---------------- the frame ---------------- */

var lastFrame = 0;
var frameErrors = 0;

function frame(now) {
  if (failed) {
    return;
  }
  window.requestAnimationFrame(frame);
  if (gl.isContextLost()) {
    return;
  }
  try {
    step(now);
  } catch (e) {
    frameErrors++;
    if (frameErrors <= 5) {
      report('frame-error', ((e && e.message) || e) + ' ' + ((e && e.stack) || '').split('\n').slice(0, 3).join(' | '));
    }
  }
}

function step(now) {
  var t0 = performance.now();
  var dtMs = lastFrame ? now - lastFrame : 16.7;
  lastFrame = now;
  var dt = Math.min(0.1, Math.max(0, dtMs / 1000));
  T += dt;
  if (!Scene.isFull()) {
    Scene.pump(splashShown ? 40 : (Game.hud.phase === 'launch' ? 8 : 3));
  }
  // the drive eases in fast and out slower, so the engines flare on the pull
  feed.drive += (feed.driveTarget - feed.drive) * Math.min(1, dt * (feed.driveTarget > feed.drive ? 16 : 5));
  if (T - feed.at > 1.5) {
    feed.driveTarget = 0;
    Game.input.speed *= Math.exp(-dt * 0.5);   // no feed: let the boat coast down rather than hold
  }
  Game.step(dt);
  trackShips(dt);
  drainEvents();
  stepCamera(dt);
  stepLights(dt);
  stepParticles(dt);
  render(dt);
  stepHud(dt);
  frames++;
  if (splashShown && frames > 2) {
    splashShown = false;
    H.splash.className = 'gone';
    setTimeout(function () {
      H.splash.style.display = 'none';
    }, 900);
    perf.reportAt = now + 60000;
    quality.checkAt = now + 3000;
  }
  notePerf(dtMs, performance.now() - t0, now);
  adaptQuality(dtMs, now);
}

/* ---------------- harness and debugging hooks ---------------- */

window.wakeDebug = {
  wave: function (n) {
    Game.debugWave(n);
  },
  quality: function (s) {
    quality.locked = true;
    quality.scale = s;
    sizeCanvas();
  },
  frame: function () {
    return { draws: fs.draws, tris: fs.tris, quads: fs.quads, parts: fs.parts, scale: quality.scale,
      px: canvas.width + 'x' + canvas.height, far: Scene.farTris(), bake: Scene.isFull(), wave: Game.hud.wave,
      foes: Game.hud.left, phase: Game.hud.phase };
  },
  fire: function (k) {
    Game.fire(k || 1);
  },
  finishBake: function () {
    Scene.pump(1e9);
  },
  boom: function () {
    var P = Game.player;
    explode(P.pos[0] + P.F[0] * 70, P.pos[1] + P.F[1] * 70 + 6, P.pos[2] + P.F[2] * 70, pVel[0], pVel[1], pVel[2], 1,
      false);
  },
  shields: function (v) {
    Game.player.shield = v;
  },
  perf: function () {
    return perfLine();
  },
  stats: function () {
    var out = {};
    var ks = Ships.kinds;
    for (var i = 0; i < ks.length; i++) {
      var m = Ships.get(ks[i]);
      out[ks[i]] = m.tris + (m.spin ? m.spin.tris : 0);
    }
    out.far = Scene.farTris();
    out.bakeQuickMs = Scene.stats.quickMs;
    return out;
  },
  state: function () {
    return Game.hud;
  }
};

/* ---------------- boot ---------------- */

function initGL() {
  if (!R3.init(canvas)) {
    throw new Error(R3.info.error || 'no WebGL');
  }
  gl = R3.gl;
  fxBuf = new R3.DynBuffer(MAX_QUADS);
  Scene.init();
  // Build every model now, so a raider's first appearance does not stall a frame.
  for (var i = 0; i < Ships.kinds.length; i++) {
    Ships.get(Ships.kinds[i]);
  }
}

function boot() {
  canvas = el('gl');
  canvas.addEventListener('webglcontextlost', function (ev) {
    ev.preventDefault();
    report('context-lost', 'wave=' + Game.hud.wave);
  }, false);
  canvas.addEventListener('webglcontextrestored', function () {
    // Every buffer and texture died with the context: rebuild them all.
    try {
      Ships.reset();
      initGL();
      report('context-restored', R3.info.renderer);
    } catch (e) {
      report('context-restore-failed', e && e.message);
    }
  }, false);
  buildCells();
  initHud();
  sizeCanvas();
  window.addEventListener('resize', sizeCanvas);
  var t0 = performance.now();
  initGL();
  var best = 0;
  var kills = 0;
  if (bridge) {
    try {
      best = bridge.best ? Number(bridge.best()) || 0 : 0;
      kills = bridge.kills ? Number(bridge.kills()) || 0 : 0;
    } catch (e) { /* a fresh start */ }
  }
  Game.init(best, kills);
  initDust();
  var P = Game.player;
  cam.ox = -P.F[0] * CAM_BACK + P.U[0] * CAM_UP;
  cam.oy = -P.F[1] * CAM_BACK + P.U[1] * CAM_UP;
  cam.oz = -P.F[2] * CAM_BACK + P.U[2] * CAM_UP;
  cam.aim[0] = P.F[0];
  cam.aim[1] = P.F[1];
  cam.aim[2] = P.F[2];
  pPrev[0] = P.pos[0];
  pPrev[1] = P.pos[1];
  pPrev[2] = P.pos[2];
  stepCamera(0);
  cam.px = cam.x;
  cam.py = cam.y;
  cam.pz = cam.z;
  var st = Ships.get('station');
  report('engine', 'space chrome=' + (window.__WAKE_CHROME__ || '?') + ' gl=' + R3.info.renderer + ' vendor='
    + R3.info.vendor + ' maxTex=' + R3.info.maxTex + ' depth=' + R3.info.depthBits + ' fragHigh=' + R3.info.fragHigh
    + ' pointMax=' + R3.info.pointMax + ' css=' + cssW + 'x' + cssH + ' dpr=' + (window.devicePixelRatio || 1)
    + ' scale=' + quality.scale + ' boot=' + Math.round(performance.now() - t0) + 'ms quickBake=' + Scene.stats.quickMs
    + 'ms station=' + (st.tris + (st.spin ? st.spin.tris : 0)) + 'tris');
}

try {
  boot();
  if (bridge && bridge.ready) {
    try {
      bridge.ready();
    } catch (e) { /* the feed just will not start */ }
  }
  window.requestAnimationFrame(frame);
} catch (e) {
  failed = true;
  var msg = (e && e.message) || String(e);
  var stEl = document.getElementById('splashState');
  if (stEl) {
    stEl.textContent = 'Space could not start: ' + msg;
  }
  report('boot-failed', msg + ' gl=' + (R3.info ? R3.info.renderer : '?'));
}
