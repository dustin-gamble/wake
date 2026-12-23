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

var canvasDue = false;

function sizeCanvas() {
  // Resizing a canvas wipes it. Done after the picture was drawn, that put a black frame on the glass at every
  // change of quality (until 3.41), so the size only changes just before drawing: see fitCanvas.
  canvasDue = true;
}

function fitCanvas() {
  if (!canvasDue) {
    return;
  }
  canvasDue = false;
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
  // a page that could not start its bake workers is baking between frames: those times are not the picture's
  var baking = Scene.stats.by === 'main' && !Scene.isFull();
  if (splashShown || dtMs > 250 || quality.locked || baking) {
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
    + Math.round(Scene.stats.bakeMs) + ' bakeby=' + Scene.stats.by + ' workms=' + Math.round(Scene.stats.workMs);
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
  // F the framed view direction (eased); V the drawn one (F plus shake)
  F: [0, 0, 1], V: [0, 0, 1], U: [0, 1, 0], R: [-1, 0, 0], up: [0, 1, 0], aim: [0, 0, 1],
  fov: BASE_FOV * Math.PI / 180, shake: 0, kick: 0, recoil: 0, vx: 0, vy: 0, vz: 0, px: 0, py: 0, pz: 0
};

function norm(v) {
  var l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) || 1;
  v[0] /= l;
  v[1] /= l;
  v[2] /= l;
  return v;
}

// Framing: the target in the upper middle, our fighter in the lower third, at any range. The camera
// height is solved each frame for the angle that puts them that far apart on screen, then the view
// is aimed between them. (A fixed height let a close target sit on the canopy.)
var FRAME_TY = 0.27;        // the target's screen height, NDC (+ up)
var FRAME_FY = -0.36;       // our fighter's centre (its tail and engines hang lower)
var camH = CAM_UP;
var frameP = [0, 0, 0];
var frameR = [0, 0, 150];   // the framed point relative to our fighter (eased in that frame, not the world's)
var camTY = FRAME_TY;       // the target's screen height after the safe-area rule
var camBack = CAM_BACK;     // how far behind the fighter, pulled back when a close target is big
var hudTop = 100;           // CSS px: the lowest bottom edge of the top HUD panels
var FIGHTER_UP = 3.5;       // metres of our fighter (nose, guns) above its centre, as the camera sees it
var camUpRef = [0, 1, 0];
var camWantF = [0, 0, 1];
var vT = [0, 0, 0];
var vF = [0, 0, 0];

/** The target bracket's radius as a share of the ship's bounding sphere. The gunship is long and
 * seen mostly end-on, so its sphere is far bigger than its outline. */
function bracketK(kind) {
  return kind === 'gunship' ? 0.55 : 0.8;
}

function sepAt(H, B, d, y) {
  return Math.atan2(H, B) + Math.atan2(y - H, d + B);
}

/** The height above the fighter that sets the angle between it and a point d ahead, y up, to `want`. */
function solveCamH(B, d, y, want) {
  var lo = 1.5;
  var hi = 30;
  if (sepAt(lo, B, d, y) >= want) {
    return lo;
  }
  if (sepAt(hi, B, d, y) <= want) {
    return hi;
  }
  for (var i = 0; i < 14; i++) {
    var mid = (lo + hi) * 0.5;
    if (sepAt(mid, B, d, y) < want) {
      lo = mid;
    } else {
      hi = mid;
    }
  }
  return (lo + hi) * 0.5;
}

function stepCamera(dt) {
  var P = Game.player;
  // the afterburner leaves the camera behind for a moment
  var back = CAM_BACK + Math.min(5, P.v / 50) + 3 * P.burn;
  // up: half the fighter's bank, half the world's
  camUpRef[0] = 0.45 * P.U[0];
  camUpRef[1] = 0.55 + 0.45 * P.U[1];
  camUpRef[2] = 0.45 * P.U[2];
  norm(camUpRef);
  // what to frame with the fighter: the target if it is ahead, else a point 150 m out
  var tg = Game.hud.target;
  var useT = false;
  if (tg) {
    var ad = (tg.pos[0] - P.pos[0]) * P.F[0] + (tg.pos[1] - P.pos[1]) * P.F[1] + (tg.pos[2] - P.pos[2]) * P.F[2];
    useT = ad > 25;
  }
  var kf = 1 - Math.exp(-dt * 3);
  var gx = useT ? tg.pos[0] - P.pos[0] : P.F[0] * 150;
  var gy = useT ? tg.pos[1] - P.pos[1] : P.F[1] * 150;
  var gz = useT ? tg.pos[2] - P.pos[2] : P.F[2] * 150;
  if (frames < 2) {
    kf = 1;
  }
  // Eased so a new target swings into place rather than jumping - and eased RELATIVE to our
  // fighter: eased in the world, at 150 m/s it trailed 50 m behind the target, so at close range
  // the camera framed a point beside the fighter, climbed to separate them, and the real target
  // rode up under the top HUD.
  frameR[0] += (gx - frameR[0]) * kf;
  frameR[1] += (gy - frameR[1]) * kf;
  frameR[2] += (gz - frameR[2]) * kf;
  frameP[0] = P.pos[0] + frameR[0];
  frameP[1] = P.pos[1] + frameR[1];
  frameP[2] = P.pos[2] + frameR[2];
  var rx = frameR[0];
  var ry = frameR[1];
  var rz = frameR[2];
  var dAl = Math.max(30, rx * P.F[0] + ry * P.F[1] + rz * P.F[2]);
  var yUp = rx * camUpRef[0] + ry * camUpRef[1] + rz * camUpRef[2];
  var tanH = Math.tan(cam.fov / 2);
  // The whole bracket stays in the safe area: below the top HUD and above our fighter. A big close
  // target is framed lower first, then the camera backs off until it fits; it never climbs.
  var tyW = FRAME_TY;
  var bkW = back;
  if (useT) {
    var rb = Ships.get(tg.kind).radius * bracketK(tg.kind);
    var dist = Math.sqrt(rx * rx + ry * ry + rz * rz);
    var safe = 1 - 2 * (hudTop + 16) / cssH;
    for (var it = 0; it < 12; it++) {
      var rN = rb / ((dist + bkW) * tanH);
      var fTop = FRAME_FY + FIGHTER_UP / (Math.sqrt(bkW * bkW + camH * camH) * tanH) + 0.05;
      tyW = Math.min(FRAME_TY, safe - rN);
      if (tyW - rN >= fTop) {
        break;
      }
      bkW += 4;
    }
  }
  var kb = frames < 2 ? 1 : 1 - Math.exp(-dt * 3);
  camTY += (tyW - camTY) * kb;
  camBack += (bkW - camBack) * kb;
  back = camBack;
  var want = Math.atan(camTY * tanH) + Math.atan(-FRAME_FY * tanH);
  var hWant = solveCamH(back, dAl, yUp, want);
  camH += (hWant - camH) * (1 - Math.exp(-dt * 2.5));
  // Behind and above the fighter, held in its frame so 150 m/s never drags the camera back; the
  // offset itself eases, so the fighter swings across the screen as it turns.
  var tx = -P.F[0] * back + camUpRef[0] * camH;
  var ty = -P.F[1] * back + camUpRef[1] * camH;
  var tz = -P.F[2] * back + camUpRef[2] * camH;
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
  // Aim between the two, tilted so their midpoint lands half way between their screen places.
  vT[0] = frameP[0] - cam.x;
  vT[1] = frameP[1] - cam.y;
  vT[2] = frameP[2] - cam.z;
  vF[0] = P.pos[0] - cam.x;
  vF[1] = P.pos[1] - cam.y;
  vF[2] = P.pos[2] - cam.z;
  norm(vT);
  norm(vF);
  var mx = vT[0] + vF[0];
  var my = vT[1] + vF[1];
  var mz = vT[2] + vF[2];
  var ml = Math.sqrt(mx * mx + my * my + mz * mz) || 1;
  mx /= ml;
  my /= ml;
  mz /= ml;
  var tilt = Math.atan(-(camTY + FRAME_FY) * 0.5 * tanH) + cam.recoil * 0.018;
  var ud = camUpRef[0] * mx + camUpRef[1] * my + camUpRef[2] * mz;
  var px = camUpRef[0] - mx * ud;
  var py = camUpRef[1] - my * ud;
  var pz = camUpRef[2] - mz * ud;
  var pl = Math.sqrt(px * px + py * py + pz * pz) || 1;
  var ct = Math.cos(tilt);
  var st = Math.sin(tilt) / pl;
  camWantF[0] = mx * ct + px * st;
  camWantF[1] = my * ct + py * st;
  camWantF[2] = mz * ct + pz * st;
  var ka = frames < 2 ? 1 : 1 - Math.exp(-dt * 6);
  cam.F[0] += (camWantF[0] - cam.F[0]) * ka;
  cam.F[1] += (camWantF[1] - cam.F[1]) * ka;
  cam.F[2] += (camWantF[2] - cam.F[2]) * ka;
  norm(cam.F);
  cam.recoil = Math.max(0, cam.recoil - dt * 6);
  // Shake turns the view (it moves the whole world, not just the ship).
  cam.V[0] = cam.F[0];
  cam.V[1] = cam.F[1];
  cam.V[2] = cam.F[2];
  if (cam.shake > 0.001) {
    var s = cam.shake * 0.012;
    cam.V[0] += (Math.sin(T * 61) + Math.sin(T * 37)) * s;
    cam.V[1] += (Math.sin(T * 53 + 1) + Math.sin(T * 29)) * s;
    cam.V[2] += Math.sin(T * 47 + 2) * s;
    norm(cam.V);
    cam.shake = Math.max(0, cam.shake - dt * 2.4);
  }
  // Up leans with the fighter's bank, about half as much.
  var ku = 1 - Math.exp(-dt * 3);
  cam.up[0] += (camUpRef[0] - cam.up[0]) * ku;
  cam.up[1] += (camUpRef[1] - cam.up[1]) * ku;
  cam.up[2] += (camUpRef[2] - cam.up[2]) * ku;
  // Camera right and up for billboards: right = V x up, up = right x V.
  var F = cam.V;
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
  // Field of view opens with speed, and kicks on every shot (harder on a heavy one).
  var fov = BASE_FOV + Math.min(9, P.v / 22) + cam.kick * 2.2 + 10 * P.burn;
  cam.kick = Math.max(0, cam.kick - dt * 4);
  cam.fov += (fov * Math.PI / 180 - cam.fov) * (1 - Math.exp(-dt * (4 + 5 * P.burn)));
}

/* ---------------- effects: atlas cells, sprites and streaks ---------------- */

var C = Bake.CELL;
var CELLS = new Uint8Array(Bake.ATLAS_CELLS * 4);

function buildCells() {
  for (var i = 0; i < Bake.ATLAS_CELLS; i++) {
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

/**
 * A camera-facing sprite at a camera-relative position. blend: 0 additive, 1 over, or between (fire
 * is half of each: it hides what is behind it a little, so a pile of it stays orange and does not
 * burn out to white). eat: 0..1, how far the sprite is eaten away from its thin parts.
 */
function sprite(x, y, z, s, rotA, cell, r, g, b, a, blend, eat) {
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
  var bl = blend * 255;
  var et = eat ? eat * 255 : 0;
  r = cl(r); g = cl(g); b = cl(b); a = cl(a);
  fxBuf.fxVert(x - ax - bx, y - ay - by, z - az - bz, u0, v1, bl, r, g, b, a, et);
  fxBuf.fxVert(x + ax - bx, y + ay - by, z + az - bz, u1, v1, bl, r, g, b, a, et);
  fxBuf.fxVert(x + ax + bx, y + ay + by, z + az + bz, u1, v0, bl, r, g, b, a, et);
  fxBuf.fxVert(x - ax + bx, y - ay + by, z - az + bz, u0, v0, bl, r, g, b, a, et);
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
  fxBuf.fxVert(ax - sx, ay - sy, az - sz, u0, v1, bl, r, g, b, aA, 0);
  fxBuf.fxVert(bx - sx, by - sy, bz - sz, u1, v1, bl, r, g, b, aB, 0);
  fxBuf.fxVert(bx + sx, by + sy, bz + sz, u1, v0, bl, r, g, b, aB, 0);
  fxBuf.fxVert(ax + sx, ay + sy, az + sz, u0, v0, bl, r, g, b, aA, 0);
}

/* ---------------- particles: one fixed pool ---------------- */

var PMAX = 720;
var K_GLOW = 0;     // fixed colour, fades out
var K_FIRE = 1;     // a billow of fire: cools from white-hot to deep red and breaks up as it dies
var K_SMOKE = 2;    // blended over, grows, then breaks up
var K_SPARK = 3;    // a streak along its velocity
var K_SHOCK = 4;    // a shock front: a thin tilted hoop, built from strips so its empty middle costs nothing
var K_RING = 5;     // a small flat ring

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
    if (pAge[i] < 0) {
      // not yet: it rides along with whatever it will burst out of
      pX[i] += pVX[i] * dt;
      pY[i] += pVY[i] * dt;
      pZ[i] += pVZ[i] * dt;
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
/* Big soft puffs (smoke, fire) are capped on screen and fade near the camera and the frame's edge:
 * as the camera turned away from a kill, one puff swelled into a flat orange slab across the edge. */
var puffK = 1;      // set by limitPuff: scale for the size
var puffA = 1;      // and for the alpha

function limitPuff(x, y, z, s, capPx, tanH, aspect) {
  var V = cam.V;
  var zc = x * V[0] + y * V[1] + z * V[2];
  if (zc < 2) {
    puffA = 0;
    return;
  }
  var px = s * pxk / zc;
  puffK = px > capPx ? capPx / px : 1;
  puffA = Math.max(0, Math.min(1, (zc - 6) / 40));
  var nx = Math.abs(x * cam.R[0] + y * cam.R[1] + z * cam.R[2]) / (zc * tanH * aspect);
  var ny = Math.abs(x * cam.U[0] + y * cam.U[1] + z * cam.U[2]) / (zc * tanH);
  var edge = Math.max(nx, ny);
  if (edge > 0.7) {
    puffA *= Math.max(0, Math.min(1, (1.05 - edge) / 0.35));
  }
}

var HOOP_N = 20;
var hoopC = [];
for (var hi0 = 0; hi0 <= HOOP_N; hi0++) {
  hoopC.push([Math.cos(hi0 / HOOP_N * 6.28318), Math.sin(hi0 / HOOP_N * 6.28318)]);
}

/** A hoop of radius s and width w about (x, y, z), its plane tilted by `turn`: a shock front seen edge-on-ish. */
function hoop(x, y, z, s, w, turn, r, g, b, a) {
  var mb = fxBuf.mb;
  if (a < 1 || mb.nv + HOOP_N * 4 > mb.maxVerts) {
    return;
  }
  // the plane: mostly flat to the horizon, leaning toward us, a different lean for each blast
  var n0 = Math.cos(turn) * 0.45;
  var n2 = Math.sin(turn) * 0.45;
  var nl = Math.sqrt(n0 * n0 + 1 + n2 * n2);
  var nx = n0 / nl;
  var ny = 1 / nl;
  var nz = n2 / nl;
  var el0 = Math.sqrt(ny * ny + nx * nx);
  var ax = ny / el0;
  var ay = -nx / el0;
  // second axis n x a (a has no z)
  var bx = -nz * ay;
  var by = nz * ax;
  var bz = nx * ay - ny * ax;
  var o = C.SHOCK * 4;
  var u0 = CELLS[o];
  var u1 = CELLS[o + 2];
  var vIn = CELLS[o + 1];
  var vOut = CELLS[o + 3];
  r = cl(r); g = cl(g); b = cl(b); a = cl(a);
  var q = s - w;
  for (var i = 0; i < HOOP_N; i++) {
    var c0 = hoopC[i];
    var c1 = hoopC[i + 1];
    var px = ax * c0[0] + bx * c0[1];
    var py = ay * c0[0] + by * c0[1];
    var pz = bz * c0[1];
    var qx = ax * c1[0] + bx * c1[1];
    var qy = ay * c1[0] + by * c1[1];
    var qz = bz * c1[1];
    var ua = i % 2 ? u1 : u0;
    var ub = i % 2 ? u0 : u1;
    fxBuf.fxVert(x + px * q, y + py * q, z + pz * q, ua, vIn, 0, r, g, b, a, 0);
    fxBuf.fxVert(x + px * s, y + py * s, z + pz * s, ua, vOut, 0, r, g, b, a, 0);
    fxBuf.fxVert(x + qx * s, y + qy * s, z + qz * s, ub, vOut, 0, r, g, b, a, 0);
    fxBuf.fxVert(x + qx * q, y + qy * q, z + qz * q, ub, vIn, 0, r, g, b, a, 0);
  }
}

function drawParticles(pass) {
  var tanH = Math.tan(cam.fov / 2);
  var aspect = cssW / cssH;
  for (var i = 0; i < PMAX; i++) {
    if (!pOn[i]) {
      continue;
    }
    var k = pKind[i];
    if ((pass === 0) !== (k === K_SMOKE) || pAge[i] < 0) {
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
      // the texture is the fire's own colours; the tint cools it to a dull red, and it breaks into
      // scraps from the thin edges in
      var heat = 1 - u;
      limitPuff(x, y, z, s, 130, tanH, aspect);
      if (puffA > 0.01) {
        sprite(x, y, z, s * puffK, pRot[i], pCell[i], 255, 70 + 185 * heat, 30 + 225 * heat * heat,
          a * puffA * Math.min(1, heat * 2.6), 0.45, 0.08 + 0.8 * u * u);
      }
    } else if (k === K_SMOKE) {
      var fin = u < 0.12 ? u / 0.12 : 1;
      a *= fin * Math.min(1, (1 - u) * 1.8);
      limitPuff(x, y, z, s, 150, tanH, aspect);
      if (puffA > 0.01) {
        // lit from below by the fire at first: warm, then grey
        var ember = Math.max(0, 1 - u * 4);
        sprite(x, y, z, s * puffK, pRot[i], pCell[i], pR[i] + 120 * ember, pG[i] + 40 * ember, pB[i],
          a * puffA, 1, 0.24 + 0.66 * u);
      }
    } else if (k === K_SPARK) {
      a *= 1 - u;
      var vx = pVX[i];
      var vy = pVY[i];
      var vz = pVZ[i];
      var len = 0.05;
      streak(x, y, z, x - (vx - cam.vx) * len, y - (vy - cam.vy) * len, z - (vz - cam.vz) * len, s, C.SPARK, false,
        pR[i], pG[i], pB[i], a, a * 0.3, 0);
    } else if (k === K_SHOCK) {
      a *= (1 - u) * (1 - u);
      hoop(x, y, z, s, s * (0.3 - 0.16 * u), pRot[i], pR[i], pG[i], pB[i], a);
    } else if (k === K_RING) {
      a *= (1 - u) * (1 - u);
      sprite(x, y, z, s, 0, C.RING, pR[i], pG[i], pB[i], a, 0);
    }
  }
}

/* ---------------- flash lights: each hull is lit by whichever is brightest where it is ---------------- */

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
  }
}

/** The flash that lights a hull at (px, py, pz) most, into ptl, camera-relative. */
function pickLight(px, py, pz) {
  var best = 0;
  ptl.cr = 0; ptl.cg = 0; ptl.cb = 0; ptl.r = 1;
  ptl.x = 0; ptl.y = 0; ptl.z = 1e6;
  for (var i = 0; i < LMAX; i++) {
    var L = lights[i];
    if (!L.on) {
      continue;
    }
    var f = 1 - L.age / L.life;
    f *= f;
    var dx = L.x - px;
    var dy = L.y - py;
    var dz = L.z - pz;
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
  var p;
  // the flash, and the light it throws on every hull nearby
  emitP(K_GLOW, C.CORE, x, y, z, vx, vy, vz, 0.2, 16 * sc, 30 * sc, 255, 240, 210, 255, 0);
  emitP(K_GLOW, C.BLOB, x, y, z, vx, vy, vz, 0.6, 20 * sc, 40 * sc, 255, 120, 50, 150, 0);
  emitP(K_SHOCK, C.SHOCK, x, y, z, vx, vy, vz, 0.7, 5 * sc, 62 * sc, 255, 190, 120, 255, 0);
  if (big) {
    p = emitP(K_SHOCK, C.SHOCK, x, y, z, vx, vy, vz, 0.9, 5 * sc, 80 * sc, 255, 140, 80, 230, 0);
    pAge[p] = -0.12;
  }
  flashLight(x, y, z, vx, vy, vz, 140 * sc, 3.4, 2.0, 1.0, 1.0);
  // the fireball: a few big slow billows for the heart of it, smaller faster ones bursting out
  var nf = big ? 22 : 13;
  for (i = 0; i < nf; i++) {
    randDir();
    var core = i < nf * 0.35;
    var sp = (core ? rnd(3, 9) : rnd(14, 34)) * sc;
    p = emitP(K_FIRE, C.FIRE + (i & 3), x + rv[0] * sc * 2, y + rv[1] * sc * 2, z + rv[2] * sc * 2,
      vx + rv[0] * sp, vy + rv[1] * sp, vz + rv[2] * sp, core ? rnd(0.8, 1.3) : rnd(0.45, 0.95),
      (core ? rnd(5, 7) : rnd(2.5, 4.5)) * sc, (core ? rnd(12, 17) : rnd(6, 11)) * sc, 255, 255, 255, 255, 1.9);
    if (!core) {
      pAge[p] = -rnd(0, 0.09);
    }
  }
  // smoke, out of the fire as it cools
  var ns = big ? 9 : 5;
  for (i = 0; i < ns; i++) {
    randDir();
    var ss = rnd(4, 13) * sc;
    var gr = Math.round(rnd(50, 78));
    p = emitP(K_SMOKE, C.SMOKE + (i & 3), x + rv[0] * 3 * sc, y + rv[1] * 3 * sc, z + rv[2] * 3 * sc,
      vx * 0.94 + rv[0] * ss, vy * 0.94 + rv[1] * ss, vz * 0.94 + rv[2] * ss,
      rnd(1.0, 1.8), rnd(4, 6) * sc, rnd(10, 17) * sc, gr + 6, gr, gr + 8, 135, 0.6);
    pAge[p] = -rnd(0.16, 0.42);
  }
  // sparks
  var nk = big ? 50 : 26;
  for (i = 0; i < nk; i++) {
    randDir();
    var ks = rnd(50, 190) * sc;
    emitP(K_SPARK, C.SPARK, x, y, z, vx + rv[0] * ks, vy + rv[1] * ks, vz + rv[2] * ks, rnd(0.4, 1.1),
      rnd(0.18, 0.4) * Math.sqrt(sc), 0, 255, rnd(150, 220), 90, 255, 1.2);
  }
  // and the ship itself, in pieces
  var nh = big ? 16 : 10;
  for (i = 0; i < nh; i++) {
    randDir();
    var hs = rnd(12, 46) * sc;
    addChunk(x + rv[0] * 3 * sc, y + rv[1] * 3 * sc, z + rv[2] * 3 * sc, vx + rv[0] * hs, vy + rv[1] * hs, vz + rv[2] * hs,
      (i < 3 ? rnd(2.6, 4.2) : rnd(0.9, 2.2)) * sc, rnd(2, 3.6), i < 4);
  }
}

/* ---------------- wreckage: tumbling pieces of hull, one lit draw for all of them ---------------- */

var CHMAX = 40;
var chunks = [];
var chunkNext = 0;
var chunkBuf = null;
// charred: only just crimson, only just bone
var CHUNK_COLS = [[74, 16, 20], [40, 37, 44], [84, 74, 64], [52, 14, 18], [50, 47, 54], [30, 28, 34]];
var CHUNK_SHAPES = [];
var CHUNK_HALF = [1, 0.7, 1.1, 0.6];     // half length of each shape, along its x
for (var ch0 = 0; ch0 < CHMAX; ch0++) {
  chunks.push({ on: false, x: 0, y: 0, z: 0, vx: 0, vy: 0, vz: 0, ax: 0, ay: 1, az: 0, a: 0, va: 0, s: 1, age: 0, life: 1,
    shape: 0, col: CHUNK_COLS[0], burn: false, puff: 0 });
}

/** Four bent slabs of twelve triangles: nine floats a triangle for its corners, three for its normal. */
function buildChunkShapes() {
  var r = new Bake.Rand(515);
  var F = [[0, 1, 2, 3], [5, 4, 7, 6], [4, 0, 3, 7], [1, 5, 6, 2], [3, 2, 6, 7], [4, 5, 1, 0]];
  var half = [[CHUNK_HALF[0], 0.22, 0.6], [CHUNK_HALF[1], 0.3, 0.7], [CHUNK_HALF[2], 0.14, 0.4], [CHUNK_HALF[3], 0.45, 0.5]];
  for (var k = 0; k < 4; k++) {
    var v = [];
    for (var c = 0; c < 8; c++) {
      var sx = c === 0 || c === 3 || c === 4 || c === 7 ? -1 : 1;
      var sy = c === 2 || c === 3 || c === 6 || c === 7 ? 1 : -1;
      var sz = c > 3 ? -1 : 1;
      var j = function () {
        return 0.55 + 0.75 * r.next();
      };
      v.push([sx * half[k][0] * j(), sy * half[k][1] * j() + 0.25 * sx * sz * half[k][0], sz * half[k][2] * j()]);
    }
    var out = [];
    for (var f = 0; f < 6; f++) {
      for (var t = 0; t < 2; t++) {
        var A = v[F[f][0]];
        var B = v[F[f][t + 1]];
        var D = v[F[f][t + 2]];
        var nx = (B[1] - A[1]) * (D[2] - A[2]) - (B[2] - A[2]) * (D[1] - A[1]);
        var ny = (B[2] - A[2]) * (D[0] - A[0]) - (B[0] - A[0]) * (D[2] - A[2]);
        var nz = (B[0] - A[0]) * (D[1] - A[1]) - (B[1] - A[1]) * (D[0] - A[0]);
        var nl = Math.sqrt(nx * nx + ny * ny + nz * nz) || 1;
        out.push(A[0], A[1], A[2], B[0], B[1], B[2], D[0], D[1], D[2], nx / nl, ny / nl, nz / nl);
      }
    }
    CHUNK_SHAPES.push(out);
  }
}

function addChunk(x, y, z, vx, vy, vz, s, life, burn) {
  var c = chunks[chunkNext];
  chunkNext = (chunkNext + 1) % CHMAX;
  c.on = true;
  c.x = x; c.y = y; c.z = z;
  c.vx = vx; c.vy = vy; c.vz = vz;
  randDir();
  c.ax = rv[0]; c.ay = rv[1]; c.az = rv[2];
  c.a = rnd(0, 6.28);
  c.va = rnd(2.5, 8) * (Math.random() < 0.5 ? -1 : 1);
  c.s = s;
  c.age = 0;
  c.life = life;
  c.shape = Math.floor(Math.random() * 4) & 3;
  c.col = CHUNK_COLS[Math.floor(Math.random() * CHUNK_COLS.length)];
  c.burn = burn;
  c.puff = 0;
}

function stepChunks(dt) {
  for (var i = 0; i < CHMAX; i++) {
    var c = chunks[i];
    if (!c.on) {
      continue;
    }
    c.age += dt;
    if (c.age >= c.life) {
      c.on = false;
      continue;
    }
    c.x += c.vx * dt;
    c.y += c.vy * dt;
    c.z += c.vz * dt;
    c.a += c.va * dt;
    // the big pieces burn as they go, and leave a trail of it
    if (c.burn && c.age < 1.1) {
      c.puff -= dt;
      if (c.puff <= 0) {
        c.puff = 0.07;
        var q = 1 - c.age / 1.1;
        emitP(K_FIRE, C.FIRE + (i & 3), c.x, c.y, c.z, c.vx * 0.86, c.vy * 0.86, c.vz * 0.86, 0.42, c.s * 0.7 * (0.5 + q),
          c.s * 1.5 * (0.5 + q), 255, 255, 255, 230, 0);
      }
    }
  }
}

/** Every piece into one buffer, already turned and placed, and one draw. */
function drawChunks(pr) {
  var mb = chunkBuf.mb;
  mb.reset();
  mb.mat = R3.MAT.MATTE;       // burnt: a highlight on it turned crimson to salmon
  var bx = 0;
  var by = 0;
  var bz = 0;
  for (var i = 0; i < CHMAX; i++) {
    var c = chunks[i];
    if (!c.on) {
      continue;
    }
    var x = c.x - cam.x;
    var y = c.y - cam.y;
    var z = c.z - cam.z;
    // out of sight, or about to fill the screen
    var ahead = x * cam.V[0] + y * cam.V[1] + z * cam.V[2];
    if (ahead < 34 || !R3.sphereVisible(planes, x, y, z, c.s * 2)) {
      continue;
    }
    bx = c.x; by = c.y; bz = c.z;
    var ca = Math.cos(c.a);
    var sa = Math.sin(c.a);
    var t = 1 - ca;
    var ax = c.ax;
    var ay = c.ay;
    var az = c.az;
    var m0 = t * ax * ax + ca;
    var m1 = t * ax * ay + sa * az;
    var m2 = t * ax * az - sa * ay;
    var m3 = t * ax * ay - sa * az;
    var m4 = t * ay * ay + ca;
    var m5 = t * ay * az + sa * ax;
    var m6 = t * ax * az + sa * ay;
    var m7 = t * ay * az - sa * ax;
    var m8 = t * az * az + ca;
    // near the camera it dwindles instead of growing into a flat slab: never more than ~35 px across
    var s = Math.min(c.s * Math.min(1, (c.life - c.age) * 3), ahead * 0.024, (ahead - 34) * 0.06);     // it shrinks away at the end: no fading, it is solid
    var S = CHUNK_SHAPES[c.shape];
    // one torn edge glows, and the glow runs out across the plates from there. It cools by its colour
    // going to charcoal, never by the glow going out: an ember colour lit by the sun is flat salmon
    var hotness = Math.max(0, 1 - c.age / 2);
    hotness *= hotness;
    TORN[0] = 34 + 221 * hotness;
    TORN[1] = 10 + 120 * hotness;
    TORN[2] = 8 + 32 * hotness;
    var end = 0.42 * CHUNK_HALF[c.shape];
    for (var f = 0; f < 12; f++) {
      var o = f * 12;
      var n0 = S[o + 9];
      var n1 = S[o + 10];
      var n2 = S[o + 11];
      var nx = m0 * n0 + m3 * n1 + m6 * n2;
      var ny = m1 * n0 + m4 * n1 + m7 * n2;
      var nz = m2 * n0 + m5 * n1 + m8 * n2;
      for (var k = 0; k < 9; k += 3) {
        var hot = S[o + k] > end && S[o + k + 1] > 0;
        var p0 = S[o + k] * s;
        var p1 = S[o + k + 1] * s;
        var p2 = S[o + k + 2] * s;
        mb.vert(x + m0 * p0 + m3 * p1 + m6 * p2, y + m1 * p0 + m4 * p1 + m7 * p2, z + m2 * p0 + m5 * p1 + m8 * p2,
          nx, ny, nz, hot ? TORN : c.col, hot ? 142 : 255);
      }
    }
  }
  if (!mb.nv) {
    return;
  }
  pickLight(bx, by, bz);
  setHull(pr, HULL_WRECK);
  gl.uniformMatrix3fv(pr.u.uRot, false, IDENT);
  gl.uniform3f(pr.u.uOff, 0, 0, 0);
  gl.uniform1f(pr.u.uEng, 0);
  gl.uniform3f(pr.u.uFlash, 0, 0, 0);
  gl.uniform1f(pr.u.uPanel, 0);
  chunkBuf.flush();
  R3.bindLit();
  gl.drawArrays(gl.TRIANGLES, 0, mb.nv);
  fs.draws++;
  fs.tris += mb.nv / 3;
}

var TORN = [255, 130, 40];
var IDENT = new Float32Array([1, 0, 0, 0, 1, 0, 0, 0, 1]);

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
var TRN = 10;
var TRAIL_DT = 0.045;
var TRAIL_DRIFT = 40;       // m/s the contrail streams back from its ship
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
  var rec = trailClock > TRAIL_DT;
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
      // The engine's position, kept relative to OUR fighter: both fly at ~150 m/s, so a trail of
      // world positions is a 90 m beam that reaches past the camera. Relative positions keep only
      // the weave, and the trail streams back from the ship at TRAIL_DRIFT.
      var h = (trailHead[i] + 1) % TRN;
      trailHead[i] = h;
      var t = (i * TRN + h) * 3;
      var ez = Ships.get(f.kind).engines[0].p[2];
      trail[t] = f.pos[0] + f.F[0] * ez - P.pos[0];
      trail[t + 1] = f.pos[1] + f.F[1] * ez - P.pos[1];
      trail[t + 2] = f.pos[2] + f.F[2] * ez - P.pos[2];
      if (trailN[i] < TRN) {
        trailN[i]++;
      }
    }
  }
  damageSmoke(dt);
  // limping: smoke and sparks off the fighter
  if (P.down) {
    smokeClock += dt;
    while (smokeClock > 0.06) {
      smokeClock -= 0.06;
      var ex = P.pos[0] - P.F[0] * 4 + P.L[0] * rnd(-2, 2);
      var ey = P.pos[1] - P.F[1] * 4 + 0.8;
      var ez = P.pos[2] - P.F[2] * 4 + P.L[2] * rnd(-2, 2);
      emitP(K_SMOKE, C.SMOKE + (pNext & 3), ex, ey, ez, pVel[0] - P.F[0] * 30, pVel[1] - P.F[1] * 30 + 2, pVel[2] - P.F[2] * 30,
        0.7, 1.2, 5, 70, 66, 64, 190, 0);
      if (Math.random() < 0.3) {
        sparks(ex, ey, ez, pVel[0], pVel[1], pVel[2], 2, 25, 255, 170, 80);
      }
    }
  }
}

var hurtClock = 0;

/**
 * A wounded enemy trails smoke from the place it was hit, and burns once it is nearly done: the
 * rower can see which one is close to going. Reads hp, changes nothing.
 */
function damageSmoke(dt) {
  hurtClock += dt;
  if (hurtClock < 0.075) {
    return;
  }
  hurtClock = 0;
  for (var i = 0; i < MAXF; i++) {
    var f = Game.foes[i];
    if (!f.on || f.warp > 0 || !(f.hp < f.hpMax)) {
      continue;
    }
    var gun = f.kind === 'gunship';
    var k = gun ? 2.1 : 1;
    var left = Math.max(0, f.hp / f.hpMax);
    var sd = f.phase % 1 < 0.5 ? 1 : -1;
    // a fixed wound: high on one shoulder
    var a = (gun ? 9 : 4.6) * sd;
    var b = gun ? 7 : 4;
    var c = gun ? -20 : -4;
    var x = f.pos[0] + f.L[0] * a + f.U[0] * b + f.F[0] * c;
    var y = f.pos[1] + f.L[1] * a + f.U[1] * b + f.F[1] * c;
    var z = f.pos[2] + f.L[2] * a + f.U[2] * b + f.F[2] * c;
    var o = i * 3;
    var vx = foeVel[o] - f.F[0] * 30;
    var vy = foeVel[o + 1] - f.F[1] * 30 + 3;
    var vz = foeVel[o + 2] - f.F[2] * 30;
    var g = Math.round(rnd(58, 92));
    // a trail behind it, thin enough that the ship is still the thing you see
    emitP(K_SMOKE, C.SMOKE + (pNext & 3), x, y, z, vx, vy, vz, 0.8, 1.1 * k, (2.8 + 1.8 * (1 - left)) * k, g + 8, g, g, 105, 0);
    if (left < 0.55) {
      emitP(K_FIRE, C.FIRE + (pNext & 3), x, y, z, foeVel[o] - f.F[0] * 16, foeVel[o + 1] - f.F[1] * 16, foeVel[o + 2] - f.F[2] * 16,
        0.34, 1.5 * k, 3.4 * k, 255, 255, 255, 240, 0);
    }
    if (Math.random() < 0.25) {
      sparks(x, y, z, foeVel[o], foeVel[o + 1], foeVel[o + 2], 2, 26 * k, 255, 190, 90);
    }
  }
}

/* ---------------- game events -> effects, HUD, records ---------------- */

var banner = { until: 0, el: null, bad: false, box: [0, 0, 0, 0] };
var say = { until: 0, box: [0, 0, 0, 0] };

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
var CRIT_K = 1.6;
var TIER_WORD = ['GRAZE', 'HIT', 'HEAVY', 'CRIT'];
var TIER_CLS = ['graze', 'hit', 'heavy', 'crit'];
var TIER_COL = [[150, 190, 230], [120, 235, 255], [255, 196, 70], [255, 90, 200]];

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
      callout(e.b > 1 ? 'KILL x' + e.b : 'KILL', 'kill', e.x, e.y, e.z, v[0], v[1], v[2], 1.4);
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
      // one per wing gun: a star flash at each, one light and one kick for the pair
      cam.kick = Math.max(cam.kick, e.b > 0 ? 1.7 : 0.75);
      cam.recoil = e.b > 0 ? 1 : 0.6;
      cam.shake = Math.min(1.2, cam.shake + (e.b > 0 ? 0.22 : 0.08));
      fireFlash = 1;
      fireHeavy = e.b > 0;
      if (e.a === 0) {
        flashLight(e.x, e.y, e.z, pVel[0], pVel[1], pVel[2], 22, e.b > 0 ? 2.6 : 0.9, e.b > 0 ? 1.8 : 2.0,
          e.b > 0 ? 0.7 : 2.6, 0.16);
      }
      emitP(K_GLOW, C.CORE, e.x, e.y, e.z, pVel[0], pVel[1], pVel[2], 0.12, e.b > 0 ? 3.6 : 2.6, e.b > 0 ? 6 : 4.2,
        e.b > 0 ? 255 : 190, e.b > 0 ? 220 : 245, e.b > 0 ? 140 : 255, 255, 0);
      emitP(K_GLOW, C.MUZZLE, e.x, e.y, e.z, pVel[0], pVel[1], pVel[2], 0.1, e.b > 0 ? 7 : 5, e.b > 0 ? 11 : 7.5,
        e.b > 0 ? 255 : 120, e.b > 0 ? 190 : 225, e.b > 0 ? 90 : 255, 230, 0);
      break;
    case 'spark':
      // the twin bolt landing beside the scoring one: light only
      v = velOf(e.ref, ev3);
      sparks(e.x, e.y, e.z, v[0], v[1], v[2], e.a > 0 ? 8 : 5, e.a > 0 ? 90 : 60, 255, e.b > 0 ? 110 : 230,
        e.b > 0 ? 170 : 200);
      emitP(K_GLOW, C.CORE, e.x, e.y, e.z, v[0], v[1], v[2], 0.16, e.a > 0 ? 5 : 3, e.a > 0 ? 11 : 7,
        e.a > 0 ? 255 : 200, e.a > 0 ? 210 : 240, e.a > 0 ? 130 : 255, 230, 0);
      break;
    case 'foeMuzzle':
      v = velOf(e.ref, ev3);
      emitP(K_GLOW, C.MUZZLE, e.x, e.y, e.z, v[0], v[1], v[2], 0.14, e.a > 0 ? 7 : 4, e.a > 0 ? 11 : 6.5, 255, 140, 90,
        255, 0);
      flashLight(e.x, e.y, e.z, v[0], v[1], v[2], e.a > 0 ? 40 : 22, 1.8, 0.7, 0.4, 0.14);
      break;
    case 'hit':
      // e.b is the shot's k: the word and colour say how hard it was, never the number
      v = velOf(e.ref, ev3);
      var tier = e.b >= CRIT_K ? 3 : (e.a > 0 ? 2 : (e.b >= 0.8 ? 1 : 0));
      var tc = TIER_COL[tier];
      sparks(e.x, e.y, e.z, v[0], v[1], v[2], 10 + tier * 7, 60 + tier * 25, tc[0], tc[1], tc[2]);
      emitP(K_GLOW, C.IMPACT, e.x, e.y, e.z, v[0], v[1], v[2], 0.26, 6 + tier * 2, 13 + tier * 5, 255,
        (255 + tc[1]) >> 1, (255 + tc[2]) >> 1, 255, 0);
      // the hull gives: a lick of fire and a scrap or two of plate
      if (!(e.ref && e.ref.shieldUp)) {
        for (var hf = 0; hf < 2 + tier; hf++) {
          randDir();
          emitP(K_FIRE, C.FIRE + (hf & 3), e.x, e.y, e.z, v[0] + rv[0] * 13, v[1] + rv[1] * 13, v[2] + rv[2] * 13, rnd(0.3, 0.5),
            rnd(1, 2), rnd(3, 4.5) + tier, 255, 255, 255, 240, 1.5);
        }
        for (var hc = 0; hc < 1 + tier; hc++) {
          randDir();
          addChunk(e.x, e.y, e.z, v[0] + rv[0] * 34, v[1] + rv[1] * 34, v[2] + rv[2] * 34, rnd(0.6, 1.1), rnd(0.9, 1.6), false);
        }
      }
      emitP(K_RING, C.RING, e.x, e.y, e.z, v[0], v[1], v[2], 0.3, 2, 12 + tier * 6, tc[0], tc[1], tc[2], 220, 0);
      flashLight(e.x, e.y, e.z, v[0], v[1], v[2], 45 + tier * 12, 1.4 + tier * 0.3, 1.2 + tier * 0.1, 1.1, 0.25);
      // the killing shot says KILL instead
      if (!(e.ref && e.ref.hp <= 0)) {
        callout(TIER_WORD[tier], TIER_CLS[tier], e.x, e.y, e.z, v[0], v[1], v[2], 0.95);
      }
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
      break;
    case 'boost':
      // nothing in reach: the stroke went to the engines. A shock ring and a wash of blue light
      // behind the fighter, the camera kicked back; the plume and streaks follow player.burn.
      cam.kick = Math.max(cam.kick, 1.2);
      cam.shake = Math.min(1.2, cam.shake + 0.1 + 0.14 * e.a);
      boostAt = T;
      var pe = Ships.get('player').engines;
      for (var be = 0; be < pe.length; be++) {
        engineWorld(P, pe[be].p, engW);
        emitP(K_RING, C.RING, engW[0], engW[1], engW[2], pVel[0] * 0.86, pVel[1] * 0.86, pVel[2] * 0.86, 0.4, 0.8,
          5 + 3 * e.a, 120, 225, 255, 230, 0);
        sparks(engW[0], engW[1], engW[2], pVel[0] * 0.72, pVel[1] * 0.72, pVel[2] * 0.72, 5, 16, 150, 230, 255);
      }
      flashLight(P.pos[0] - P.F[0] * 7, P.pos[1] - P.F[1] * 7 + 2, P.pos[2] - P.F[2] * 7, pVel[0], pVel[1], pVel[2],
        26, 0.7, 1.9, 2.8, 0.45);
      screenCallout('BOOST', e.a >= Game.HEAVY_K ? 'boost big' : 'boost', 0.9);
      break;
    case 'ouch':
      // the shield takes it: a ring of light where it struck, on top of the bubble's ripple
      emitP(K_RING, C.RING, e.x, e.y, e.z, pVel[0], pVel[1], pVel[2], 0.35, 1.5, 9, e.a > 0 ? 255 : 110,
        e.a > 0 ? 120 : 210, e.a > 0 ? 70 : 255, 230, 0);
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
var boostAt = -10;          // when the last boost lit, for its shock diamonds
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
  gl.uniform1i(pr.u.uTex, 0);
}

/*
 * How a hull stands out from the sky: a rim colour, and a light from the camera. We chase the enemy,
 * so we look at its shadow side all game; without its own key light it was a black shape on a dark
 * sky. [rim r, g, b, key r, g, b]
 */
var HULL_OURS = [0.2, 0.3, 0.52, 0.12, 0.13, 0.16];
// the enemy's rim is ice against its own crimson and furnace: over the lava planet a red one vanished
var HULL_FOE = [0.12, 0.62, 0.78, 0.4, 0.34, 0.36];
var HULL_WRECK = [0.05, 0.08, 0.12, 0.1, 0.09, 0.1];
var HULL_ROCK = [0.05, 0.08, 0.15, 0.015, 0.02, 0.035];
var HULL_FAR = [0.14, 0.18, 0.34, 0.07, 0.07, 0.09];

/** Rim, key and the passing flash (from pickLight) for the next hull. */
function setHull(pr, h) {
  gl.uniform3f(pr.u.uRimCol, h[0], h[1], h[2]);
  gl.uniform3f(pr.u.uKey, h[3], h[4], h[5]);
  gl.uniform4f(pr.u.uPt, ptl.x, ptl.y, ptl.z, ptl.r);
  gl.uniform3f(pr.u.uPtCol, ptl.cr, ptl.cg, ptl.cb);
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
  pickLight(P.pos[0], P.pos[1], P.pos[2]);
  setHull(pr, HULL_OURS);
  drawMesh(pr, pm.mesh, pm.tris, pm.panel, P.pos[0], P.pos[1], P.pos[2], P.L, P.U, P.F, 1, pm.radius, eng,
    hurt, hurt * 0.5, hurt * 0.2);
  for (var i = 0; i < MAXF; i++) {
    var f = Game.foes[i];
    if (!f.on) {
      continue;
    }
    var m = Ships.get(f.kind);
    // a ship right on the camera (a pass gone close) is a flat slab across a corner: skip it
    var cdx = f.pos[0] - cam.x;
    var cdy = f.pos[1] - cam.y;
    var cdz = f.pos[2] - cam.z;
    if (cdx * cdx + cdy * cdy + cdz * cdz < m.radius * m.radius * 1.4) {
      continue;
    }
    var fl = f.flash * 0.45;
    pickLight(f.pos[0], f.pos[1], f.pos[2]);
    setHull(pr, HULL_FOE);
    var fe = f.kind === 'gunship' ? 1.1 : 1.0 + 0.25 * Math.sin(T * 9 + i);
    var dying = f.dying > 0 && f.kind === 'gunship' ? 0.35 + 0.35 * Math.sin(T * 30) : 0;
    drawMesh(pr, m.mesh, m.tris, m.panel, f.pos[0], f.pos[1], f.pos[2], f.L, f.U, f.F, 1, m.radius, fe,
      fl + dying, fl * 0.8 + dying * 0.4, fl * 0.6 + dying * 0.1);
  }
  drawChunks(pr);
  pickLight(P.pos[0], P.pos[1], P.pos[2]);
  setHull(pr, HULL_FAR);
  var st = Ships.get('station');
  drawMesh(pr, st.mesh, st.tris, st.panel, 0, 0, 0, SL, SU, SF, 1, st.radius, 1.0, 0, 0, 0);
  if (st.spin) {
    var a = T * st.spin.rate;
    HL[0] = Math.cos(a); HL[1] = Math.sin(a); HL[2] = 0;
    HU[0] = -Math.sin(a); HU[1] = Math.cos(a); HU[2] = 0;
    drawMesh(pr, st.spin.mesh, st.spin.tris, st.panel, 0, 0, 0, HL, HU, SF, 1, 260, 1.0, 0, 0, 0);
  }
  // the asteroids: their own surface, one hard sun and next to nothing from the lava
  gl.bindTexture(gl.TEXTURE_2D, Scene.tex.rock);
  setHull(pr, HULL_ROCK);
  gl.uniform3f(pr.u.uFillCol, 0.05, 0.03, 0.03);
  gl.uniform3f(pr.u.uAmb, 0.05, 0.065, 0.1);
  for (i = 0; i < rockFields.length; i++) {
    var rk = rockFields[i];
    var rx = rk.at[0] - cam.x;
    var ry = rk.at[1] - cam.y;
    var rz = rk.at[2] - cam.z;
    if (rx * rx + ry * ry + rz * rz > 2400 * 2400) {
      continue;     // the biggest of them is a few pixels from here
    }
    drawMesh(pr, rk.mesh, rk.tris, 1 / 74, rk.at[0], rk.at[1], rk.at[2], SL, SU, SF, 1, rk.radius, 0, 0, 0, 0);
  }
}

var rockFields = [];

/** Asteroids beside the loop, placed clear of it (Ships.rocks). Needs the path, so after Game.init. */
function buildRocks() {
  var step = 24;
  var n = 0;
  var pts = [];
  var p = [0, 0, 0];
  var first = Game.pathAt(0, [0, 0, 0]);
  var far = 0;
  // once round: until it comes back to where it began
  for (n = 0; n < 2000; n++) {
    Game.pathAt(n * step, p);
    var d = Math.abs(p[0] - first[0]) + Math.abs(p[1] - first[1]) + Math.abs(p[2] - first[2]);
    far = Math.max(far, d);
    if (far > 1000 && d < step * 2) {
      break;
    }
    pts.push(p[0], p[1], p[2]);
  }
  // Where the view can point: from every place on the loop, along it to where a target would be.
  var tv = Math.tan(BASE_FOV * Math.PI / 360);
  var to = [0, 0, 0];
  var look = [];
  for (var li = 0; li < n; li += 4) {
    // a near target and a far one: on the bends they are not in the same direction
    for (var reach = 80; reach <= 240; reach += 160) {
      Game.pathAt(li * step + reach, to);
      var ax = to[0] - pts[li * 3];
      var ay = to[1] - pts[li * 3 + 1];
      var az = to[2] - pts[li * 3 + 2];
      var al = Math.sqrt(ax * ax + ay * ay + az * az) || 1;
      look.push([pts[li * 3], pts[li * 3 + 1], pts[li * 3 + 2], ax / al, ay / al, az / al, Math.sqrt(ax * ax + az * az) / al || 1]);
    }
  }
  rockFields = Ships.rocks(function (u, out) {
    Game.pathAt(u * n * step, out);
  }, function (x, y, z, size) {
    var i;
    var a;
    var b;
    var c;
    for (i = 0; i < pts.length; i += 3) {
      a = x - pts[i];
      b = y - pts[i + 1];
      c = z - pts[i + 2];
      if (a * a + b * b + c * c < (130 + size * 1.6) * (130 + size * 1.6)) {
        return false;                    // in the flight corridor
      }
    }
    for (i = 0; i < look.length; i++) {
      var k = look[i];
      a = x - k[0];
      b = y - k[1];
      c = z - k[2];
      var ahead = a * k[3] + b * k[4] + c * k[5];
      if (ahead < 60 || ahead > 2400 || size / ahead < 0.009) {
        continue;                        // behind us, not drawn, or a speck
      }
      // across and up, as shares of half the screen's height
      var side = Math.abs(a * k[5] - c * k[3]) / k[6] / ahead / tv;
      var up = (b - 6 - ahead * k[4]) / ahead / tv;
      var half = size / ahead / tv;
      if (side - half < 1.5 && up + half > -0.55 && up - half < 1.1) {
        return false;                    // between the top HUD and our fighter: the target's part of the screen
      }
    }
    return true;
  });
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
    // the whole bubble flickers on for a moment as the ripple runs out from the hit
    drawShield(pr, P.pos[0], P.pos[1], P.pos[2], P.L, P.U, P.F, Ships.get('player').shield, P.flash * 0.3,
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
  // the afterburner draws the dust out longer, under the rush lines of drawRush
  var burn = Math.min(1, Game.player.burn);
  var blur = 0.05 + 0.05 * burn;
  var wide = 1 + burn;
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
    var a = (150 + 90 * burn) * Math.min(1, (d - 4) / 12) * (1 - d / h);
    streak(x, y, z, x + cam.vx * blur, y + cam.vy * blur, z + cam.vz * blur, (0.06 + d * 0.0012) * wide, C.SPARK, false,
      190 - 50 * burn, 215 + 10 * burn, 255, a, a * 0.2, 0);
  }
  void dt;
}

/*
 * The rush: bold streaks in a tunnel round the line of flight while the afterburner burns. The dust
 * alone was too thin and too sparse to say "faster" at the tablet's half resolution.
 */
var RUSH = 40;
var RUSH_L = 190;
var rushRun = 0;

function drawRush(dt) {
  var P = Game.player;
  var b = Math.min(1, P.burn * 1.3);
  if (b < 0.02) {
    return;
  }
  rushRun += dt * (160 + P.v * 1.1);
  for (var i = 0; i < RUSH; i++) {
    var h1 = (i * 0.6180340) % 1;
    var h2 = (i * 0.7548777 + 0.31) % 1;
    var h3 = (i * 0.5698403 + 0.67) % 1;
    var ang = h1 * 6.2832;
    var rad = 11 + 30 * h2;
    var f = 1 - ((rushRun / RUSH_L + h3) % 1);       // 1 far ahead .. 0 level with the camera
    var d = f * RUSH_L - 8;
    var len = (16 + 22 * h2) * (0.4 + 0.6 * b);
    var cx = Math.cos(ang) * rad;
    var cy = Math.sin(ang) * rad;
    var x = P.F[0] * d + cam.R[0] * cx + cam.U[0] * cy;
    var y = P.F[1] * d + cam.R[1] * cx + cam.U[1] * cy;
    var z = P.F[2] * d + cam.R[2] * cx + cam.U[2] * cy;
    var a = 215 * b * Math.min(1, (1 - f) * 5) * Math.min(1, f * 9);
    // tapered at both ends: one strip stopped dead at the near end reads as a cut plank
    var w = 0.5 + 0.35 * h3;
    var mx = x + P.F[0] * len * 0.35;
    var my = y + P.F[1] * len * 0.35;
    var mz = z + P.F[2] * len * 0.35;
    streak(x, y, z, mx, my, mz, w, C.TRAIL, false, 150, 218, 255, 0, a, 0);
    streak(mx, my, mz, x + P.F[0] * len, y + P.F[1] * len, z + P.F[2] * len, w, C.TRAIL, false, 150, 218, 255, a, 0, 0);
  }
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
  // disc, glare and rays are one sprite: they were three, each covering a third of the screen
  sprite(x, y, z, 2100, T * 0.01, C.SUN, 255, 244, 226, 255 * vis, 0);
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
    var dx = cam.V[0] + cam.R[0] * nx * k * tx + cam.U[0] * ny * k * ty;
    var dy = cam.V[1] + cam.R[1] * nx * k * tx + cam.U[1] * ny * k * ty;
    var dz = cam.V[2] + cam.R[2] * nx * k * tx + cam.U[2] * ny * k * ty;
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
/** An engine's glow and plume. minPx: the core's radius never drops below this many CSS pixels. */
function drawEngine(o, e, thrust, plume, minPx) {
  engineWorld(o, e.p, engW);
  var x = engW[0] - cam.x;
  var y = engW[1] - cam.y;
  var z = engW[2] - cam.z;
  var c = e.col;
  var r = e.r;
  if (minPx > 0) {
    r = Math.max(r, minPx * Math.sqrt(x * x + y * y + z * z) / pxk);
  }
  var th = Math.min(1.4, thrust);
  if (minPx > 0) {
    drawFoeEngine(o, x, y, z, r, c, th, plume);
    return;
  }
  // a white-hot core tinted toward the exhaust colour, a coloured halo, and the plume
  sprite(x, y, z, r * (0.5 + 0.25 * th), T * 3, C.CORE, 70 + c[0] * 0.72, 70 + c[1] * 0.72, 70 + c[2] * 0.72,
    130 + 60 * th, 0);
  sprite(x, y, z, r * (1.5 + 0.9 * th), 0, C.BLOB, c[0], c[1], c[2], 40 + 45 * th, 0);
  var len = r * plume * (4 + 7 * th);
  streak(x, y, z, x - o.F[0] * len, y - o.F[1] * len, z - o.F[2] * len, r * (1.0 + 0.35 * th), C.PLUME, false,
    c[0], c[1], c[2], 200 + 55 * th, 160 + 60 * th, 0);
}

/**
 * The afterburner on top of drawEngine: a wide blue-white flare at the nozzle and shock diamonds
 * down the plume, which run back as it lights. From the chase camera the plume points almost at
 * us, so the flare carries most of it.
 */
function drawAfterburner(o, e, burn) {
  engineWorld(o, e.p, engW);
  var x = engW[0] - cam.x;
  var y = engW[1] - cam.y;
  var z = engW[2] - cam.z;
  var b = Math.min(1, burn);
  var fl = 0.9 + 0.1 * Math.sin(T * 47 + e.p[0]);
  var r = e.r;
  sprite(x, y, z, r * (2.6 + 2.2 * b) * fl, 0, C.BLOB, 70, 170, 255, 120 * b, 0);
  sprite(x, y, z, r * (1.5 + 1.4 * b) * fl, T * 2, C.FLARE, 190, 240, 255, 200 * b, 0);
  sprite(x, y, z, r * (0.7 + 0.5 * b) * fl, 0, C.CORE, 255, 255, 255, 255 * b, 0);
  var run = Math.min(1, (T - boostAt) / 0.18);
  // the long plume: a blue sheath and a white-hot core, reaching back toward the camera
  var len = (5 + 8 * b) * (0.35 + 0.65 * run) * fl;
  streak(x, y, z, x - o.F[0] * len, y - o.F[1] * len, z - o.F[2] * len, r * (1.7 + 0.7 * b), C.TRAIL, true,
    60, 165, 255, 230 * b, 0, 0);
  streak(x, y, z, x - o.F[0] * len * 0.6, y - o.F[1] * len * 0.6, z - o.F[2] * len * 0.6, r * 0.95, C.TRAIL, true,
    225, 246, 255, 255 * b, 0, 0);
  for (var i = 1; i <= 4; i++) {
    var back = r * (1.1 + 1.9 * i) * (0.4 + 0.6 * run);
    sprite(x - o.F[0] * back, y - o.F[1] * back, z - o.F[2] * back, r * (0.75 - 0.12 * i) * (0.6 + 0.5 * b), 0, C.CORE,
      200, 240, 255, (230 - 38 * i) * b * fl, 0);
  }
}

/**
 * An enemy engine: a small white-yellow core, a hot orange body and a soft red falloff, all capped in
 * screen pixels - up close a size in metres became a flat orange disc as big as the ship. The
 * exhaust is short and flickers, and fades out when it points at the camera (a raider flying away
 * from us), where it read as a beam fired straight at our fighter.
 */
function drawFoeEngine(o, x, y, z, r, c, th, plume) {
  var d = Math.sqrt(x * x + y * y + z * z) || 1;
  var mpp = d / pxk;                       // metres per CSS pixel at this distance
  var fl = 0.86 + 0.08 * Math.sin(T * 41 + o.phase * 7) + 0.06 * Math.sin(T * 67 + o.phase * 3);
  // smaller than they were: the bell itself glows now (Ships' nozzle), and shows its depth if they let it
  var rc = Math.min(r * (0.3 + 0.12 * th), 11 * mpp) * fl;
  var rm = Math.min(r * (0.6 + 0.25 * th), 19 * mpp) * fl;
  var rh = Math.min(r * (1.6 + 0.6 * th), 44 * mpp);
  sprite(x, y, z, rh, 0, C.BLOB, c[0], c[1] * 0.55, c[2] * 0.5, (55 + 35 * th) * fl, 0);
  sprite(x, y, z, rm, 0, C.BLOB, 255, 160 + c[1] * 0.2, 80, (105 + 45 * th) * fl, 0);
  sprite(x, y, z, rc, T * 3, C.CORE, 255, 248, 225, 255, 0);
  // the exhaust: how much it points back at the camera decides whether to draw it at all
  var away = (o.F[0] * x + o.F[1] * y + o.F[2] * z) / d;
  var show = Math.max(0, Math.min(1, (0.82 - away) / 0.3));
  if (show > 0.02) {
    var len = Math.min(r * plume * (1.6 + 2.2 * th), 60 * mpp) * fl;
    var w = Math.min(r * (0.5 + 0.2 * th), 13 * mpp);
    streak(x, y, z, x - o.F[0] * len, y - o.F[1] * len, z - o.F[2] * len, w * 1.7, C.PLUME, false,
      255, 130 + c[1] * 0.3, 60, (190 + 60 * th) * show * fl, 150 * show * fl, 0);
  }
}

/** A model's lights. minPx: the core's radius never drops below this many CSS pixels. */
function drawLights(model, o, pos, minPx) {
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
    var s = Math.max(l.size, d * minPx / pxk);
    sprite(x, y, z, s, 0, C.CORE, l.col[0], l.col[1], l.col[2], 255 * on, 0);
    sprite(x, y, z, s * 2.6, 0, C.BLOB, l.col[0], l.col[1], l.col[2], 70 * on, 0);
  }
}

var STATION_POS = [0, 0, 0];

/** CSS pixels per metre at one metre: sizes with a pixel floor divide by this. */
var pxk = 400;

/**
 * Bolts. From the chase camera a bolt flies almost straight away (ours) or straight at us (theirs),
 * and a short streak foreshortens to a dot. So ours draw from the head back toward the wing gun that
 * fired it - half the flight long - which keeps a diagonal line on screen for the whole 0.25-0.4 s,
 * and every part has a minimum width in pixels.
 */
function drawBolts() {
  var B = Game.bolts;
  var P = Game.player;
  for (var i = 0; i < B.length; i++) {
    var b = B[i];
    if (!b.on || b.t > b.T) {
      continue;
    }
    var x = b.x - cam.x;
    var y = b.y - cam.y;
    var z = b.z - cam.z;
    var d = Math.sqrt(x * x + y * y + z * z) || 1;
    var minW = d / pxk;     // metres per pixel at the head
    var w;
    var len;
    var trav;
    if (b.mine) {
      var heavy = b.heavy;
      var crit = b.k >= CRIT_K;
      // where the gun is now (the start rides with the ship), how far the bolt has come, the whole path
      var nx = b.sx + P.F[0] * P.v * b.t;
      var ny = b.sy + P.F[1] * P.v * b.t;
      var nz = b.sz + P.F[2] * P.v * b.t;
      trav = Math.sqrt((b.x - nx) * (b.x - nx) + (b.y - ny) * (b.y - ny) + (b.z - nz) * (b.z - nz));
      var u = Math.max(0.05, b.t / b.T);
      len = Math.min(trav, Math.max(10, 0.55 * trav / u));
      w = Math.max(heavy ? 1.4 : 0.85, (heavy ? 3.2 : 2.2) * minW);
      var tx = x - b.dx * len;
      var ty = y - b.dy * len;
      var tz = z - b.dz * len;
      var cr = heavy ? 255 : 215;
      var cg = heavy ? 236 : 250;
      var cb = heavy ? 180 : 255;
      var gr = crit ? 255 : (heavy ? 255 : 50);
      var gg = crit ? 110 : (heavy ? 160 : 205);
      var gb = crit ? 200 : (heavy ? 40 : 255);
      streak(tx, ty, tz, x, y, z, w * 3.4, C.STREAK, false, gr, gg, gb, 0, 190, 0);
      streak(tx, ty, tz, x, y, z, w, C.BOLT, false, cr, cg, cb, 50, 255, 0);
      sprite(x, y, z, w * (heavy ? 9 : 7), 0, C.BLOB, gr, gg, gb, 190, 0);
      sprite(x, y, z, w * (heavy ? 3.4 : 2.6), 0, C.CORE, cr, cg, cb, 255, 0);
      if (heavy) {
        sprite(x, y, z, w * 6, T * 4 + i, C.FLARE, gr, gg, gb, 200, 0);
      }
    } else {
      // theirs: a short hot slug coming at you, its head never smaller than a few pixels
      w = Math.max(b.heavy ? 1.4 : 0.95, (b.heavy ? 4.4 : 3.6) * minW);
      len = Math.min(b.heavy ? 18 : 12, 4 + b.t * 60);
      streak(x - b.dx * len, y - b.dy * len, z - b.dz * len, x, y, z, w * 2.6, C.STREAK, false, 255, 50, 30, 0, 200, 0);
      streak(x - b.dx * len * 0.7, y - b.dy * len * 0.7, z - b.dz * len * 0.7, x, y, z, w, C.BOLT, false, 255, 205, 170,
        60, 255, 0);
      sprite(x, y, z, w * 8, 0, C.BLOB, 255, 60, 35, 210, 0);
      sprite(x, y, z, w * 3.2, T * 5 + i, C.FLARE, 255, 150, 110, 240, 0);
      sprite(x, y, z, w * 1.8, 0, C.CORE, 255, 225, 200, 255, 0);
    }
  }
}

function drawShipFx() {
  var P = Game.player;
  var i;
  var pm = Ships.get('player');
  var thrust = 0.35 + 1.0 * feed.drive + fireFlash * 0.4 + 0.9 * P.burn;
  if (P.down) {
    thrust *= 0.5 + 0.5 * Math.abs(Math.sin(T * 17));
  }
  for (i = 0; i < pm.engines.length; i++) {
    drawEngine(P, pm.engines[i], thrust, 1 + 1.5 * P.burn, 0);
    if (P.burn > 0.03) {
      drawAfterburner(P, pm.engines[i], P.burn);
    }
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
    var raider = f.kind === 'raider';
    // a raider never shrinks below a few pixels of engine and four red points
    for (var e = 0; e < m.engines.length; e++) {
      drawEngine(f, m.engines[e], th, raider ? 1.4 : 1.6, raider ? 9 : 2);
    }
    drawLights(m, f, null, raider ? 5 : 2.5);
    // the engine trail: where the raider has been, relative to us, streaming back
    var n = Math.min(5, trailN[i]);
    var tAway = (f.F[0] * fx + f.F[1] * fy + f.F[2] * fz) / (Math.sqrt(fx * fx + fy * fy + fz * fz) || 1);
    var tShow = Math.max(0, Math.min(1, (0.8 - tAway) / 0.3)) * (0.8 + 0.2 * Math.sin(T * 53 + i * 2.1));
    if (n > 1 && raider && tShow > 0.02) {
      var h = trailHead[i];
      var base = i * TRN;
      var c = m.engines[0].col;
      var tw = m.engines[0].r;
      var bx = P.pos[0] - cam.x;
      var by = P.pos[1] - cam.y;
      var bz = P.pos[2] - cam.z;
      var dr = TRAIL_DRIFT * TRAIL_DT;
      for (var k = 0; k < n - 1; k++) {
        var a0 = ((h - k + TRN) % TRN + base) * 3;
        var a1 = ((h - k - 1 + TRN) % TRN + base) * 3;
        var s0 = dr * k;
        var s1 = dr * (k + 1);
        var x0 = bx + trail[a0] - f.F[0] * s0;
        var y0 = by + trail[a0 + 1] - f.F[1] * s0;
        var z0 = bz + trail[a0 + 2] - f.F[2] * s0;
        var x1 = bx + trail[a1] - f.F[0] * s1;
        var y1 = by + trail[a1 + 1] - f.F[1] * s1;
        var z1 = bz + trail[a1 + 2] - f.F[2] * s1;
        // never across the camera: stop the trail short of it
        if (x1 * cam.V[0] + y1 * cam.V[1] + z1 * cam.V[2] < 30) {
          break;
        }
        // exhaust, not a contrail: short, thinning fast, flickering
        var q0 = 1 - k / (n - 1);
        var q1 = 1 - (k + 1) / (n - 1);
        streak(x0, y0, z0, x1, y1, z1, tw * (0.45 * q0 + 0.1), C.TRAIL, false, c[0], c[1] * 0.8, c[2] * 0.7,
          150 * q0 * q0 * tShow, 150 * q1 * q1 * tShow, 0);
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
  drawLights(st, null, STATION_POS, 2.4);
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
  drawRush(dt);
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
  pxk = 0.5 * cssH / Math.tan(cam.fov / 2);
  var w = canvas.width;
  var h = canvas.height;
  gl.viewport(0, 0, w, h);
  gl.depthMask(true);
  gl.depthRange(0, 1);
  gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
  var aspect = w / h;
  R3.viewProj(vpFar, cam.fov, aspect, FAR_NEAR, FAR_FAR, cam.V, cam.up);
  R3.viewProj(vpNear, cam.fov, aspect, NEAR, FAR, cam.V, cam.up);
  R3.frustum(planes, vpNear);
  gl.depthRange(0, 0.7);
  drawShips();
  Scene.drawFar(vpFar, T, quality.scale, fs);
  gl.depthRange(0, 0.7);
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
    'bestNum', 'surgeBox', 'surgeCap', 'surgeFill', 'gapBox', 'gapCap', 'gapText', 'gapRange', 'gapMark', 'gapHint', 'banner',
    'bannerText', 'say', 'sayText', 'launch', 'launchPips', 'launchText', 'splash', 'splashState'];
  for (var i = 0; i < ids.length; i++) {
    H[ids[i]] = el(ids[i]);
  }
  var host = el('calls');
  for (var c = 0; c < CALLS; c++) {
    var d = document.createElement('div');
    d.className = 'call';
    host.appendChild(d);
    calls.push({ el: d, on: false, x: 0, y: 0, z: 0, vx: 0, vy: 0, vz: 0, age: 0, life: 1, screen: false, cls: '',
      slot: -1, seq: 0, w: 120, h: 34, text: '', ax: 0, ay: 0, sx: 0, sy: 0, dx: 0, dy: 0, vis: false, placed: false,
      fixed: false, shown: false });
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
  c.slot = -1;
  c.seq = ++callSeq;
  if (c.cls !== cls) {
    c.el.className = 'call ' + cls;
    c.cls = cls;
  }
  setText(c.el, text);
  c.text = text;
  c.shown = false;
  // A word about a hit stays where the hit was on screen when it landed: anchored in the world it
  // swings about with the camera, and the placement pass makes it hop from slot to slot.
  c.fixed = false;
  if (project(x, y, z)) {
    c.fixed = true;
    c.ax = pj[0];
    c.ay = pj[1];
  }
  setShow(c.el, true);
  // measured once, at its resting size (transforms do not change offset sizes)
  c.w = c.el.offsetWidth || 120;
  c.h = c.el.offsetHeight || 34;
}

function screenCallout(text, cls, life) {
  // the same word twice is one callout popped again, not a stack of them
  for (var i = 0; i < CALLS; i++) {
    var o = calls[i];
    if (o.on && o.screen && o.text === text) {
      o.age = 0;
      o.life = life;
      return;
    }
  }
  callout(text, cls, 0, 0, 0, 0, 0, 0, life);
  var c = calls[(callNext + CALLS - 1) % CALLS];
  c.screen = true;
  c.fixed = false;
}

/* Rectangles nothing may cover: the fighter, the target's bracket and label, the HUD panels. */
var RMAX = 32;
var rects = new Float32Array(RMAX * 4);
var rectN = 0;
var hudRects = new Float32Array(6 * 4);
var hudRectN = 0;
var hudRectsAt = -1;
var fighterRect = [0, 0, 0, 0];
var callSeq = 0;
var order = [];
// where a callout may sit, relative to its anchor (CSS px), in order of preference
var SLOTS = [0, -58, 104, -44, -104, -44, 0, -112, 150, -98, -150, -98, 0, -166, 200, -150, -200, -150, 104, 30, -104, 30,
  0, -230, 260, -200, -260, -200, 260, -60, -260, -60, 320, 20, -320, 20];

function addRect(x0, y0, x1, y1) {
  if (rectN >= RMAX) {
    return;
  }
  var o = rectN * 4;
  rects[o] = x0;
  rects[o + 1] = y0;
  rects[o + 2] = x1;
  rects[o + 3] = y1;
  rectN++;
}

function readHudRects() {
  var ids = ['shieldBox', 'waveBox', 'scoreBox', 'gapBox', 'surgeBox', 'launch'];
  hudRectN = 0;
  var top = 0;
  for (var j = 0; j < 3; j++) {
    var b = H[ids[j]].getBoundingClientRect();
    if (b.height > 0) {
      top = Math.max(top, b.bottom);
    }
  }
  if (top > 0) {
    hudTop = top;
  }
  for (var i = 0; i < ids.length; i++) {
    var e = H[ids[i]];
    if (!e || e.__s === false) {
      continue;
    }
    var r = e.getBoundingClientRect();
    if (r.width < 1) {
      continue;
    }
    var o = hudRectN * 4;
    hudRects[o] = r.left - 6;
    hudRects[o + 1] = r.top - 6;
    hudRects[o + 2] = r.right + 6;
    hudRects[o + 3] = r.bottom + 6;
    hudRectN++;
  }
}

function freeAt(x0, y0, x1, y1, upto) {
  if (x0 < 8 || y0 < 8 || x1 > cssW - 8 || y1 > cssH - 8) {
    return false;
  }
  for (var i = 0; i < upto; i++) {
    var o = i * 4;
    if (x0 < rects[o + 2] && x1 > rects[o] && y0 < rects[o + 3] && y1 > rects[o + 1]) {
      return false;
    }
  }
  return true;
}

/**
 * Placed in two passes. First every callout that already has a slot keeps it if that slot is still
 * clear of the fighter, the target's bracket and label, the HUD panels and the banners; then the
 * rest, oldest first, take the first clear slot round their anchor. So a callout never hops
 * because a newer one arrived, only when something it must not cover moves onto it.
 */
function placeCallouts(dt) {
  var i;
  var n;
  var c;
  order.length = 0;
  for (i = 0; i < CALLS; i++) {
    if (calls[i].on) {
      order.push(calls[i]);
    }
  }
  order.sort(bySeq);
  for (i = 0; i < hudRectN && rectN < RMAX; i++) {
    addRect(hudRects[i * 4], hudRects[i * 4 + 1], hudRects[i * 4 + 2], hudRects[i * 4 + 3]);
  }
  // banners win: a callout moves out of their way
  if (T < banner.until) {
    addRect(banner.box[0], banner.box[1], banner.box[2], banner.box[3]);
  }
  if (T < say.until) {
    addRect(say.box[0], say.box[1], say.box[2], say.box[3]);
  }
  var fixed = rectN;
  // age, move and anchor each one
  for (n = 0; n < order.length; n++) {
    c = order[n];
    c.age += dt;
    c.vis = false;
    c.placed = false;
    if (c.age >= c.life) {
      c.on = false;
      c.slot = -1;
      continue;
    }
    if (c.screen) {
      c.ax = retPos[0];
      c.ay = retPos[1];
    } else if (!c.fixed) {
      c.x += c.vx * dt;
      c.y += c.vy * dt;
      c.z += c.vz * dt;
      if (!project(c.x, c.y, c.z)) {
        c.shown = false;
        continue;
      }
      c.ax = pj[0];
      c.ay = pj[1];
    }
    c.vis = true;
  }
  // pass 1: keep a slot that is still clear of the fixed rects and of the callouts kept before it
  for (n = 0; n < order.length; n++) {
    c = order[n];
    if (c.vis && c.slot >= 0 && slotFree(c, c.slot, rectN)) {
      takeSlot(c, c.slot);
    }
  }
  // pass 2: everyone else, oldest first
  for (n = 0; n < order.length; n++) {
    c = order[n];
    if (!c.vis || c.placed) {
      continue;
    }
    c.slot = -1;
    for (var k = 0; k < SLOTS.length / 2; k++) {
      if (slotFree(c, k, rectN)) {
        takeSlot(c, k);
        break;
      }
    }
  }
  for (n = 0; n < order.length; n++) {
    c = order[n];
    if (!c.placed) {
      // expired, behind the camera, or nowhere clear: hidden rather than drawn over something
      setShow(c.el, false);
      c.shown = false;
      continue;
    }
    // pop in past full size, settle, then pop out: scale only, always opaque
    var u = c.age / c.life;
    var pop;
    if (u < 0.1) {
      pop = 0.35 + u / 0.1 * 0.95;
    } else if (u < 0.2) {
      pop = 1.3 - (u - 0.1) / 0.1 * 0.3;
    } else if (u > 0.88) {
      pop = Math.max(0.05, (1 - u) / 0.12);
    } else {
      pop = 1;
    }
    // a forced move slides rather than jumps
    if (!c.shown) {
      c.shown = true;
      c.dx = c.sx;
      c.dy = c.sy;
    } else {
      var ke = 1 - Math.exp(-dt * 22);
      c.dx += (c.sx - c.dx) * ke;
      c.dy += (c.sy - c.dy) * ke;
    }
    setShow(c.el, true);
    setXform(c.el, c.dx, c.dy, ' translate(-50%,-50%) scale(' + pop.toFixed(2) + ')');
  }
  rectN = fixed;
}

function slotY(c, k) {
  return c.ay + SLOTS[k * 2 + 1] - c.age / c.life * 26;
}

function slotFree(c, k, upto) {
  var hw = c.w * 0.5 + 6;
  var hh = c.h * 0.5 + 4;
  var x = c.ax + SLOTS[k * 2];
  var y = slotY(c, k);
  return freeAt(x - hw, y - hh, x + hw, y + hh, upto);
}

function takeSlot(c, k) {
  var hw = c.w * 0.5 + 6;
  var hh = c.h * 0.5 + 4;
  c.slot = k;
  c.placed = true;
  c.sx = c.ax + SLOTS[k * 2];
  c.sy = slotY(c, k);
  addRect(c.sx - hw, c.sy - hh, c.sx + hw, c.sy + hh);
}

function bySeq(a, b) {
  return a.seq - b.seq;
}

function boxOf(wrap, e, out) {
  // measured at full size: show it unscaled for the one layout read
  setShow(wrap, true);
  setXform(e, 0, 0, '');
  var r = e.getBoundingClientRect();
  out[0] = r.left - 8;
  out[1] = r.top - 8;
  out[2] = r.right + 8;
  out[3] = r.bottom + 8;
}

function showBanner(text, secs, bad) {
  setText(H.bannerText, text);
  setCls(H.banner, 'bad', !!bad);
  banner.until = T + (secs || 2.5);
  banner.start = T;
  boxOf(H.banner, H.bannerText, banner.box);
}

function showSay(text, secs) {
  setText(H.sayText, text);
  say.until = T + (secs || 3);
  say.start = T;
  boxOf(H.say, H.sayText, say.box);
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
  // ---- our fighter's footprint on screen, which nothing may cover ----
  rectN = 0;
  if (project(P.pos[0], P.pos[1], P.pos[2])) {
    var fw = 8.5 * pxk / pj[2];
    var fh = 5 * pxk / pj[2];
    fighterRect[0] = pj[0] - fw;
    // seen from above and behind, the tail and engines hang below its centre
    fighterRect[1] = pj[1] - fh * 0.9;
    fighterRect[2] = pj[0] + fw;
    fighterRect[3] = pj[1] + fh * 1.7;
    addRect(fighterRect[0], fighterRect[1], fighterRect[2], fighterRect[3]);
  }
  if (hudRectsAt < 0 || T - hudRectsAt > 2) {
    hudRectsAt = T;
    readHudRects();
  }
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
      // the gunship is long and seen mostly end-on, so its sphere is far bigger than its outline
      var rp = Math.max(26, Math.min(220, m.radius * bracketK(tg.kind) / pj[2] * f * cssH * 0.5));
      setXform(H.brk, pj[0], pj[1]);
      setXform(H.cTL, -rp, -rp);
      setXform(H.cTR, rp, -rp);
      setXform(H.cBL, -rp, rp);
      setXform(H.cBR, rp, rp);
      // The label sits beside the bracket, never under it: under is where the bolts fly from our
      // wings to the target, and where our fighter is. Right side, or left near the screen edge,
      // or above if both sides would touch the fighter.
      var lh = 62;
      var lw = 80;
      var lx = rp + 14 + lw;
      var ly = -lh / 2;
      if (pj[0] + lx + lw > cssW - 16) {
        lx = -lx;
      }
      if (pj[1] + ly + lh > fighterRect[1] && pj[1] + ly < fighterRect[3] && pj[0] + lx - lw < fighterRect[2]
        && pj[0] + lx + lw > fighterRect[0]) {
        lx = 0;
        ly = -rp - 12 - lh;
      }
      setXform(H.tLbl, lx, ly);
      // the ship itself (the bracket's corners may be covered, the ship may not)
      addRect(pj[0] - rp * 0.7, pj[1] - rp * 0.7, pj[0] + rp * 0.7, pj[1] + rp * 0.7);
      addRect(pj[0] + lx - lw, pj[1] + ly, pj[0] + lx + lw, pj[1] + ly + lh);
      setCls(H.brk, 'inrange', h.inRange);
      setText(H.tName, tg.kind === 'gunship' ? (tg.shieldUp ? 'GUNSHIP - SHIELDED' : 'GUNSHIP - OPEN') : 'RAIDER');
      if (hudTick - dt <= 0) {
        setText(H.tDist, Math.round(h.gap) + ' m');     // ten times a second: a text change is a layout
      }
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
  // the reticle's ring
  addRect(retPos[0] - 30, retPos[1] - 30, retPos[0] + 30, retPos[1] + 30);
  placeCallouts(dt);
  // ---- banners ----
  popBanner(H.banner, H.bannerText, banner);
  popBanner(H.say, H.sayText, say);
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
      hint = 'BOOST IN - CLOSING ' + Math.round(-rate) + ' m/s';
      cls = 'good';
    } else if (rate > 3) {
      hint = 'PULLING AWAY ' + Math.round(rate) + ' m/s - BOOST AFTER IT';
      cls = 'bad';
    } else {
      hint = 'OUT OF RANGE - EVERY DRIVE BOOSTS';
      cls = 'warn';
    }
    setText(H.gapHint, hint);
    if (H.gapHint.__k !== cls) {
      H.gapHint.__k = cls;
      H.gapHint.className = cls;
    }
  } else if (h.phase === 'breather') {
    // open space: the bar counts down the distance to the next wave, and every drive eats into it
    setText(H.gapText, Math.ceil(h.ahead / 10) * 10 + ' m');
    if (!H.gapW) {
      H.gapW = H.gapMark.parentNode.clientWidth || 600;
    }
    setXform(H.gapMark, Math.min(1, h.ahead / GAP_SCALE) * H.gapW, 0);
    setCls(H.gapBox, 'inrange', false);
    setText(H.gapHint, 'ALL CLEAR - EVERY DRIVE BOOSTS');
    if (H.gapHint.__k !== 'boostc') {
      H.gapHint.__k = 'boostc';
      H.gapHint.className = 'boostc';
    }
  } else {
    setText(H.gapText, '-');
    setText(H.gapHint, 'FINDING A TARGET');
    if (H.gapHint.__k !== '') {
      H.gapHint.__k = '';
      H.gapHint.className = '';
    }
  }
  setText(H.gapCap, h.phase === 'breather' ? 'NEXT WAVE' : 'TARGET RANGE');
  setCls(H.gapBox, 'open', h.phase === 'breather');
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

/* Banners pop in past full size, settle, and pop out: scale only, always opaque. A banner faded
 * through alpha is a grey slab over the fight for half a second. 0 = hidden. */
function bannerPop(b) {
  if (T > b.until) {
    return 0;
  }
  var out = (b.until - T) / 0.22;
  if (out < 1) {
    return Math.max(0.05, out);
  }
  var a = (T - b.start) / 0.2;
  if (a < 0.6) {
    return 0.5 + a / 0.6 * 0.62;
  }
  if (a < 1) {
    return 1.12 - (a - 0.6) / 0.4 * 0.12;
  }
  return 1;
}

function popBanner(wrap, text, b) {
  var sc = bannerPop(b);
  setShow(wrap, sc > 0);
  if (sc > 0) {
    sc = Math.round(sc * 20) / 20;
    setXform(text, 0, 0, sc === 1 ? '' : ' scale(' + sc + ')');
  }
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
  if (d.f && d.f.length && !dbg.freeze) {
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
  if (dbg.freeze) {
    // the harness's frame-by-frame mode: time moves only when it says so
    dt = dbg.steps > 0 ? 1 / 30 : 0;
    dbg.steps = Math.max(0, dbg.steps - 1);
  }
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
  stepChunks(dt);
  fitCanvas();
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

var dbg = { freeze: false, steps: 0 };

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
  gap: function (m) {
    Game.debugGap(m);
  },
  freeze: function (on) {
    dbg.freeze = !!on;
    dbg.steps = 0;
  },
  advance: function (n) {
    dbg.steps += n || 1;
  },
  finishBake: function () {
    Scene.finishNow();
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
  chunkBuf = new R3.DynLit(CHMAX * 12);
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
      buildRocks();
      report('context-restored', R3.info.renderer);
    } catch (e) {
      report('context-restore-failed', e && e.message);
    }
  }, false);
  buildCells();
  buildChunkShapes();
  initHud();
  sizeCanvas();
  fitCanvas();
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
  Game.setLandmarks(Scene.PLANET.dir, STATION_POS);
  Game.init(best, kills);
  buildRocks();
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
