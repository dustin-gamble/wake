'use strict';

/**
 * Coast Flight: a bird flown down WAKE's own coast by the rower. No map, no tiles, no library,
 * nothing from the network - the coast is built here, a kilometre at a time, by world.js, and
 * drawn by gl.js.
 *
 * The activity calls window.wakeFeed() about twelve times a second with the coasted boat speed,
 * the rowing clock and the drive phase; persistence goes through WakeNative into the app's
 * SharedPreferences. This file is the frame: stream the coast, fly the bird, place the camera,
 * draw, and keep the frame rate. The games (flock, lift, fog, postcards...) are in game.js.
 *
 * Coordinates are world.js's: z metres along the coast (the trip's `along`), y up, x across with
 * the land at +x (off the left wing) and the sea at -x. Everything is drawn relative to the
 * camera, which sits at the origin, so 840 km of coast never loses float precision.
 *
 * Chrome 70: ES2017 at most - no optional chaining, no `??`, no class fields.
 */

/* ---------------- numbers ---------------- */

var VIEW_AHEAD = 9300;       // chunks are built this far ahead of the camera
var KEEP_BEHIND = 1600;
var FOG_START = 1500;
var FOG_END = 8700;
var NEAR = 1.2;
var FAR = 11000;
// The gentle swing either side of the line, quickening with the rate. 140 m put the bird into a
// 40-degree bank on every swing, and the horizon with it; at 245 km/h even 100 m swung the heading
// 35 degrees either way. 45 m is a lazy S of about 15 degrees.
var WEAVE_METRES = 45;
var BUILD_MS = 5;            // chunk building per frame while flying (generator steps)
var BOOT_BUILD_MS = 40;      // ...and while the splash still covers the screen

var gl = null;
var canvas = null;
var actorBuf = null;
var fxBuf = null;
var worldReady = false;
var failed = false;

/* ---------------- streaming the coast ---------------- */

var chunks = {};             // index -> chunk
var chunkList = [];
var building = null;
var buildErrors = 0;
var buildStats = { built: 0, ms: 0, last: 0, freed: 0, maxStep: 0 };

function chunkAt(i) {
  var c = chunks[i];
  if (!c) {
    c = { i: i, z0: i * CHUNK, ready: false, job: null, mesh: null, surf: null };
    chunks[i] = c;
  }
  return c;
}

/** The chunks that should exist, nearest first. */
var wantList = [];
function planChunks(camZ, birdZ) {
  var i0 = Math.floor((Math.min(camZ, birdZ) - KEEP_BEHIND) / CHUNK);
  var ib = Math.floor(birdZ / CHUNK);
  var i1 = Math.floor((camZ + VIEW_AHEAD) / CHUNK);
  wantList.length = 0;
  for (var i = ib; i <= i1; i++) {
    wantList.push(i);
  }
  for (var j = ib - 1; j >= i0; j--) {
    wantList.push(j);
  }
  // Free what has fallen behind (or is far off after a jump).
  for (var k in chunks) {
    if (Object.prototype.hasOwnProperty.call(chunks, k)) {
      var c = chunks[k];
      if ((c.i < i0 - 1 || c.i > i1 + 1) && c !== building) {
        freeChunk(c);
        delete chunks[k];
        buildStats.freed++;
      }
    }
  }
  chunkList.length = 0;
  for (var n = 0; n < wantList.length; n++) {
    var ch = chunks[wantList[n]];
    if (ch && ch.ready) {
      chunkList.push(ch);
    }
  }
}

/** A chunk's buffers: one vertex buffer, its near/mid/far index lists, and the surf. */
function freeChunk(c) {
  R3.free(c.mesh);
  R3.free(c.surf);
  landFree(c);
  R3.free(c.sea);
  R3.free(c.deck);
}

/** Runs chunk generators for up to `budget` ms. One at a time: world.js has one scratch mesh. */
function pumpBuild(budget) {
  var t0 = performance.now();
  var spent = 0;
  while (spent < budget) {
    if (!building) {
      for (var n = 0; n < wantList.length; n++) {
        var c = chunkAt(wantList[n]);
        if (!c.ready && !c.bad) {
          building = c;
          c.job = chunkJob(c);
          break;
        }
      }
      if (!building) {
        break;
      }
    }
    var r;
    var ts = performance.now();
    try {
      r = building.job.next();
      if (!splashShown) {
        // The longest single slice once flying: anything near a frame is a visible hitch.
        buildStats.maxStep = Math.max(buildStats.maxStep, performance.now() - ts);
      }
    } catch (e) {
      // A kilometre that cannot be built is left out (the fog covers the gap), never retried.
      buildErrors++;
      if (buildErrors <= 3) {
        report('chunk-failed', 'z0=' + building.z0 + ' ' + ((e && e.message) || e));
      }
      building.job = null;
      building.ready = false;
      building.bad = true;
      building = null;
      continue;
    }
    if (r.done) {
      building.job = null;
      buildStats.built++;
      building = null;
    }
    spent = performance.now() - t0;
  }
  buildStats.ms += spent;
}

/** Are the chunks the camera can see near the bird built? */
function nearReady(birdZ, metres) {
  var ib = Math.floor(birdZ / CHUNK);
  var n = Math.ceil(metres / CHUNK);
  for (var i = ib - 1; i <= ib + n; i++) {
    var c = chunks[i];
    if (!c || (!c.ready && !c.bad)) {
      return false;
    }
  }
  return true;
}

/* ---------------- the bird ---------------- */

var bird = {
  x: 0, y: 0, z: 0,
  F: [0, 0, 1], U: [0, 1, 0], S: [-1, 0, 0],       // forward, up, right (banked)
  Fh: [0, 0, 1], Sh: [-1, 0, 0],                    // heading only
  slope: 0, pitch: 0, theta: 0, turn: 0, prevTheta: 0, prevWeave: 0, weaveSlope: 0,
  amp: 0.6, hover: 1, armed: true, prevBank: 0, rollRate: 0, look: 0, nod: 0, lookTo: 0, nodTo: 0, lookIn: 0
};

function pathSlope(z) {
  return (pathX(z + 30) - pathX(z - 30)) / 60;
}

var hoverClock = 0;

function stepFlight(dt, now, fresh) {
  var watts = fresh ? state.watts : 0;
  var boat = fresh ? state.boatSpeed : 0;
  state.smoothWatts += (watts - state.smoothWatts) * Math.min(1, dt / 3);
  var typical = Math.max(40, state.typicalWatts);
  var climb = 0;
  if (!state.hovering) {
    climb = ((state.smoothWatts - typical * LEVEL_SHARE) / typical) * CLIMB_SCALE;
    climb = clamp(climb, -SINK_MAX, CLIMB_MAX);
    climb += updateLift(dt, typical, watts);
    climb += updateFronts(dt, typical, watts);
    if (state.agl > MAX_AGL && lifting.strength < 0.05) {
      climb = Math.min(climb, -ALOFT_SETTLE);
    }
    var ceiling = state.agl > MAX_AGL || lifting.strength > 0.05 ? MAX_AGL + LIFT_CEILING : MAX_AGL;
    state.agl = clamp(state.agl + climb * dt, MIN_AGL, ceiling);
    state.smoothBoat += (boat - state.smoothBoat) * Math.min(1, dt / 2.2);
    var targetAir = airspeedFor(state.smoothBoat)
      * (1 + FLOCK_DRAFT * flock.inSlot + ALOFT_BONUS * aloft() + MIG_DRAFT * mig.draft + frontTailBonus())
      * (1 - FOG_DRAG * state.fog) * (1 - fronts.drag);
    targetAir = Math.min(AIRSPEED_MAX, targetAir);
    state.airspeed += (targetAir - state.airspeed) * Math.min(1, 1.5 * dt);
    state.along += state.airspeed * dt;
    race.flown += state.airspeed * dt;
    state.weavePhase += dt * (0.18 + Math.min(40, state.spm) * 0.012);
  } else {
    state.airspeed += (0 - state.airspeed) * Math.min(1, dt);
    state.smoothBoat = boat;
  }
  state.climb = climb;
  state.ditched = !state.hovering && state.agl <= MIN_AGL + 1;
  state.bob *= Math.exp(-dt * 1.6);
  var targetOffset = state.hovering ? 0 : Math.sin(state.weavePhase) * WEAVE_METRES;
  state.weaveOffset += (targetOffset - state.weaveOffset) * Math.min(1, dt * 1.2);

  var driveNow = state.hovering ? 0.6 : (fresh ? state.drive : 0);
  state.driveShown += (driveNow - state.driveShown) * Math.min(1, dt * 8);

  // Terrain following: the ground under the bird and a little ahead, smoothed so a headland
  // lifts you gently and lets you down slowly.
  var z = state.along;
  var x = pathX(z) + state.weaveOffset;
  var under = Math.max(0, heightAt(x, z));
  var a1 = Math.max(0, heightAt(pathX(z + 350) + state.weaveOffset, z + 350));
  var a2 = Math.max(0, heightAt(pathX(z + 800) + state.weaveOffset, z + 800)) * 0.85;
  var target = Math.max(under, a1, a2);
  state.ground += (target - state.ground) * Math.min(1, dt * (target > state.ground ? 1.4 : 0.5));
  hoverClock += dt;
  var hoverBob = state.hovering ? Math.sin(hoverClock * 1.1) * 1.6 : 0;
  var y = state.ground + state.agl + state.bob + hoverBob;
  y = Math.max(y, under + 9);
  var prevY = bird.y;
  bird.x = x;
  bird.y = y;
  bird.z = z;
  state.x = x;
  state.y = y;

  // Heading from the line and the weave; pitch from the climb; bank from the turn.
  var ws = state.airspeed > 5 ? (state.weaveOffset - bird.prevWeave) / Math.max(dt, 0.001) / state.airspeed : 0;
  bird.prevWeave = state.weaveOffset;
  bird.weaveSlope += (clamp(ws, -0.3, 0.3) - bird.weaveSlope) * Math.min(1, dt * 4);
  var slope = pathSlope(z) + bird.weaveSlope;
  bird.slope += (slope - bird.slope) * Math.min(1, dt * 5);
  var vy = dt > 0 ? (y - prevY) / dt : 0;
  var pitchT = state.hovering ? 0.05 : clamp(vy / Math.max(30, state.airspeed), -0.25, 0.25);
  bird.pitch += (pitchT - bird.pitch) * Math.min(1, dt * 2.5);
  var theta = Math.atan(bird.slope);
  var rate = dt > 0 ? (theta - bird.prevTheta) / dt : 0;
  bird.prevTheta = theta;
  bird.turn += (rate - bird.turn) * Math.min(1, dt * 2);
  // A coordinated turn: tan(bank) = v * omega / g. Turning toward +x (the land) is a left turn.
  var bankT = state.hovering ? 0 : clamp(-Math.atan(state.airspeed * bird.turn / 9.81) * 0.7, -0.5, 0.5);
  state.bank += (bankT - state.bank) * Math.min(1, dt * 1.7);
  orientBird();
}

function orientBird() {
  var fl = Math.sqrt(bird.slope * bird.slope + 1);
  var fx = bird.slope / fl;
  var fz = 1 / fl;
  bird.Fh[0] = fx; bird.Fh[1] = 0; bird.Fh[2] = fz;
  // Right = F x up, which for +z is -x: the sea side.
  bird.Sh[0] = -fz; bird.Sh[1] = 0; bird.Sh[2] = fx;
  var cp = Math.cos(bird.pitch);
  var sp = Math.sin(bird.pitch);
  var F = bird.F;
  F[0] = fx * cp; F[1] = sp; F[2] = fz * cp;
  // Up before the bank: perpendicular to F in the vertical plane.
  var ux = -fx * sp;
  var uy = cp;
  var uz = -fz * sp;
  var cb = Math.cos(state.bank);
  var sb = Math.sin(state.bank);
  var S = bird.S;
  var U = bird.U;
  // Roll right (positive bank): up tilts toward the right wing, the right wing drops.
  U[0] = ux * cb + bird.Sh[0] * sb;
  U[1] = uy * cb + bird.Sh[1] * sb;
  U[2] = uz * cb + bird.Sh[2] * sb;
  S[0] = bird.Sh[0] * cb - ux * sb;
  S[1] = bird.Sh[1] * cb - uy * sb;
  S[2] = bird.Sh[2] * cb - uz * sb;
}

/** The wingbeat: beat on the drive, glide on the recovery, flutter while hovering. */
function stepWings(dt, fresh) {
  var beat = state.driveShown;
  var hovering = state.hovering;
  bird.hover += ((hovering ? 1 : 0) - bird.hover) * Math.min(1, dt * 1.6);
  // Every drive starts with the wings coming over the top, so the pull itself is the downstroke.
  if (beat < 0.09) {
    bird.armed = true;
  } else if (bird.armed) {
    bird.armed = false;
    state.wingPhase = -0.75;
  }
  state.wingPhase += dt * Math.PI * 2 * (hovering ? 2.5 : 2.4) * (0.3 + 0.7 * beat);
  if (state.wingPhase > 1000) {
    state.wingPhase -= Math.PI * 200;
  }
  var typical = Math.max(40, state.typicalWatts);
  var amp = hovering ? 0.72 : 0.46 + 0.20 * Math.min(1.35, state.smoothWatts / typical);
  bird.amp += (amp - bird.amp) * Math.min(1, dt * 3);
  var rr = dt > 0 ? (state.bank - bird.prevBank) / dt : 0;
  bird.prevBank = state.bank;
  bird.rollRate += (clamp(rr, -0.8, 0.8) - bird.rollRate) * Math.min(1, dt * 5);
  // It looks about: a glance to one side every few seconds, longest while it glides.
  bird.lookIn -= dt;
  if (bird.lookIn < 0) {
    bird.lookIn = 2.2 + Math.random() * 5;
    var away = Math.random();
    bird.lookTo = away < 0.45 ? 0 : (away < 0.72 ? -1 : 1) * (0.18 + Math.random() * 0.42);
    bird.nodTo = -0.10 - Math.random() * 0.14;
  }
  bird.look += (bird.lookTo - bird.look) * Math.min(1, dt * 5);
  bird.nod += (bird.nodTo - bird.nod) * Math.min(1, dt * 4);
}

/** Down is the slow half of a real wingbeat, up the quick one. */
function beatPhase(p) {
  return p + 0.22 * Math.cos(p);
}

var birdPose = { phase: 0, beat: 0, amp: 0.6, bank: 0, roll: 0, fast: 0, climb: 0, hover: 0, look: 0, nod: 0, t: 0, seed: 0 };

function poseHero() {
  var p = birdPose;
  p.phase = beatPhase(state.wingPhase);
  p.beat = Math.min(1, state.driveShown * (1 + 0.7 * bird.hover));
  p.amp = bird.amp;
  p.bank = state.bank;
  p.roll = bird.rollRate;
  p.fast = clamp((state.airspeed - 25) / 55, 0, 1);
  p.climb = clamp(state.climb / 5, -1, 1);
  p.hover = bird.hover;
  p.look = bird.look;
  p.nod = bird.nod;
  p.t = seconds;
  p.seed = 0;
  Bird.pose(p);
}

/* ---------------- the camera ---------------- */

var cam = {
  x: 0, y: 0, z: 0,
  off: [0, 4, -14], offT: [0, 0, 0],
  fwd: [0, 0, 1], up: [0, 1, 0], right: [-1, 0, 0], upT: [0, 1, 0],
  fov: 0.98, roll: 0, look: [0, 0, 0], lookT: [0, 0, 0], lookW: 0,
  vp: new Float32Array(16), planes: new Float32Array(24)
};

var SWEEP_EVERY = 70;      // seconds of flying between side views
var SWEEP_LAST = 13;
var SWEEP_ANGLE = 0.92;
var sweep = { t: 25, side: 1, w: 0 };

/** The side view's angle round the bird: 0 behind it, positive toward its right. */
function stepSweep(dt) {
  var clear = !state.hovering && cam.lookW < 0.05 && !photo.pending && !pc.pending && state.fog < 0.5;
  if (!state.hovering) {
    sweep.t += dt;
  }
  if (sweep.t > SWEEP_EVERY + SWEEP_LAST) {
    sweep.t = 0;
    sweep.side = -sweep.side;
  }
  var on = clear && sweep.t > SWEEP_EVERY ? 1 : 0;
  sweep.w += (on - sweep.w) * Math.min(1, dt * 0.9);
  return sweep.w < 0.004 ? 0 : sweep.side * SWEEP_ANGLE * smooth01(sweep.w * 1.15);
}

function stepCamera(dt, now) {
  var Fh = bird.Fh;
  var Sh = bird.Sh;
  var speedK = clamp((state.airspeed - 25) / 55, 0, 1);
  // Close behind and a little above, so the bird is the hero: its wings span about a third of the
  // screen and the drive's wingbeat is plain. Swoop: climbing drops the camera toward the bird's
  // line, sinking lifts it.
  var back = 6.0 + 1.1 * speedK;
  var climbK = clamp(state.climb / 5, -1.6, 1);
  var high = 3.3 - 1.3 * climbK;
  var side = -state.bank * 5;
  var ox = -Fh[0] * back + Sh[0] * side;
  var oz = -Fh[2] * back + Sh[2] * side;
  var oy = high;
  if (state.hovering) {
    // While waiting for the third stroke the camera drifts round the bird to show the coast.
    var a = Math.sin(now / 7000) * 0.55;
    var ca = Math.cos(a);
    var sa = Math.sin(a);
    ox = -Fh[0] * 9.5 * ca + Sh[0] * 9.5 * sa;
    oz = -Fh[2] * 9.5 * ca + Sh[2] * 9.5 * sa;
    oy = 2.6;
  }
  // Every minute or so of clear flying the camera drifts out to one side and back, so you see the
  // bird fly past the coast it is following. Never while something is being looked at.
  var sw = stepSweep(dt);
  if (sw !== 0) {
    var sa2 = Math.sin(sw);
    var ca2 = Math.cos(sw);
    var near2 = back * (1 - 0.10 * Math.abs(sa2));
    ox = -Fh[0] * near2 * ca2 + Sh[0] * (near2 * sa2 + side);
    oz = -Fh[2] * near2 * ca2 + Sh[2] * (near2 * sa2 + side);
    oy = high * (1 - 0.35 * Math.abs(sa2));
  }
  // Where the look goes: ahead of the bird, or round to a landmark for a postcard or a photo.
  // Aimed a little under the line of flight, which puts the bird about two thirds down the
  // screen with the horizon well clear of the instrument bar.
  var ahead = 20 - 14 * Math.min(1, Math.abs(Math.sin(sw)) * 1.3);
  var tx = bird.x + bird.F[0] * ahead;
  var ty = bird.y + bird.F[1] * ahead - (state.hovering ? 0.5 : 0.7 + 0.095 * ahead);
  var tz = bird.z + bird.F[2] * ahead;
  var look = postcardLook(now);
  if (!look) {
    look = photoLook();
  }
  var w = look ? look.w : 0;
  cam.lookW += (w - cam.lookW) * Math.min(1, dt * 4);
  if (look && w > 0.001) {
    var lx = look.x - bird.x;
    var lz = look.z - bird.z;
    var right = lx * Sh[0] + lz * Sh[2];
    var sideSign = right > 0 ? 1 : -1;
    var k = look.full ? 0.9 : 0.55;
    tx += (look.x - tx) * w * k;
    ty += (look.y - ty) * w * k;
    tz += (look.z - tz) * w * k;
    if (look.full) {
      // Step out to the far side of the bird so it stands in the foreground of its own postcard.
      ox += ((-Sh[0] * sideSign * 15 - Fh[0] * 4) - ox) * w;
      oz += ((-Sh[2] * sideSign * 15 - Fh[2] * 4) - oz) * w;
      oy += (5.5 - oy) * w;
    }
  }
  var e = Math.min(1, dt * 3.2);
  cam.off[0] += (ox - cam.off[0]) * e;
  cam.off[1] += (oy - cam.off[1]) * e;
  cam.off[2] += (oz - cam.off[2]) * e;
  cam.x = bird.x + cam.off[0];
  cam.y = bird.y + cam.off[1];
  cam.z = bird.z + cam.off[2];
  // Never inside a hill or the sea.
  var g = heightAt(cam.x, cam.z);
  cam.y = Math.max(cam.y, Math.max(0, g) + 3);
  // Never look down more than ~18 degrees: a photo target close under the bird turned the whole
  // screen into ground.
  var hd = Math.sqrt((tx - cam.x) * (tx - cam.x) + (tz - cam.z) * (tz - cam.z));
  ty = Math.max(ty, cam.y - 0.32 * hd);
  // A photo look swings toward the landmark but never so far that the bird leaves the frame: it
  // is eight metres from the lens, so a quarter turn put it off the edge. (The full postcard look
  // composes the bird itself.)
  if (!(look && look.full)) {
    var bx = bird.x - cam.x;
    var by = bird.y - cam.y;
    var bz = bird.z - cam.z;
    var bl = Math.sqrt(bx * bx + by * by + bz * bz) || 1;
    bx /= bl; by /= bl; bz /= bl;
    var qx = tx - cam.x;
    var qy = ty - cam.y;
    var qz = tz - cam.z;
    var ql = Math.sqrt(qx * qx + qy * qy + qz * qz) || 1;
    qx /= ql; qy /= ql; qz /= ql;
    var dotq = bx * qx + by * qy + bz * qz;
    if (dotq < LOOK_COS) {
      var px = qx - bx * dotq;
      var py = qy - by * dotq;
      var pz = qz - bz * dotq;
      var pl = Math.sqrt(px * px + py * py + pz * pz) || 1;
      tx = cam.x + (bx * LOOK_COS + (px / pl) * LOOK_SIN) * ql;
      ty = cam.y + (by * LOOK_COS + (py / pl) * LOOK_SIN) * ql;
      tz = cam.z + (bz * LOOK_COS + (pz / pl) * LOOK_SIN) * ql;
    }
  }
  var fx = tx - cam.x;
  var fy = ty - cam.y;
  var fz = tz - cam.z;
  var fl = Math.sqrt(fx * fx + fy * fy + fz * fz) || 1;
  cam.fwd[0] = fx / fl;
  cam.fwd[1] = fy / fl;
  cam.fwd[2] = fz / fl;
  // Right and up, then the roll: a share of the bird's bank, and none while looking at a postcard.
  var rx = -cam.fwd[2];
  var rz = cam.fwd[0];
  var rl = Math.sqrt(rx * rx + rz * rz) || 1;
  rx /= rl;
  rz /= rl;
  var f = cam.fwd;
  // up = right x fwd = (ry*fz - rz*fy, rz*fx - rx*fz, rx*fy - ry*fx), with ry = 0.
  var ux = -rz * f[1];
  var uy = rz * f[0] - rx * f[2];
  var uz = rx * f[1];
  // The camera leans into a turn but never past ~7 degrees, and is level again within a second
  // of the turn ending: a world held tilted is disorienting on a machine that goes straight.
  // The bird itself banks up to 34 degrees.
  var rollT = clamp(state.bank * 0.3, -CAM_ROLL_MAX, CAM_ROLL_MAX) * (1 - cam.lookW);
  cam.roll += (rollT - cam.roll) * Math.min(1, dt * 3.5);
  var cr = Math.cos(cam.roll);
  var sr = Math.sin(cam.roll);
  cam.up[0] = ux * cr + rx * sr;
  cam.up[1] = uy * cr;
  cam.up[2] = uz * cr + rz * sr;
  cam.right[0] = rx * cr - ux * sr;
  cam.right[1] = -uy * sr;
  cam.right[2] = rz * cr - uz * sr;
  var fovT = (52 + 8 * speedK) * Math.PI / 180;
  cam.fov += (fovT - cam.fov) * Math.min(1, dt * 1.5);
  R3.viewProj(cam.vp, cam.fov, canvas.width / Math.max(1, canvas.height), NEAR, FAR, cam.fwd, cam.up);
  R3.frustum(cam.planes, cam.vp);
}

/* ---------------- light: an afternoon that turns to sunset down the coast ---------------- */

// Moods by sun elevation (degrees): afternoon, late afternoon, golden hour, sunset. zen, mid and
// fogA/fogB are the sky overhead, half way down and at the horizon (away from the sun and toward
// it); wsky is the sky the waves mirror; deep is the water with no bottom in it.
var MOODS = [
  { el: 36, sun: [0.94, 0.90, 0.81], sky: [0.38, 0.46, 0.58], gnd: [0.26, 0.25, 0.21],
    zen: [0.13, 0.33, 0.68], mid: [0.38, 0.60, 0.86], fogA: [0.72, 0.83, 0.92], fogB: [0.95, 0.93, 0.86],
    glow: [1.0, 0.90, 0.70], deep: [0.012, 0.118, 0.200], wsky: [0.26, 0.46, 0.72], hi: [0.98, 0.98, 0.98] },
  { el: 20, sun: [0.98, 0.86, 0.68], sky: [0.37, 0.43, 0.56], gnd: [0.28, 0.24, 0.19],
    zen: [0.13, 0.30, 0.63], mid: [0.42, 0.58, 0.80], fogA: [0.75, 0.80, 0.86], fogB: [1.0, 0.87, 0.66],
    glow: [1.0, 0.80, 0.50], deep: [0.016, 0.104, 0.186], wsky: [0.30, 0.44, 0.68], hi: [1.0, 0.95, 0.88] },
  { el: 10, sun: [1.00, 0.74, 0.48], sky: [0.36, 0.38, 0.52], gnd: [0.27, 0.21, 0.16],
    zen: [0.13, 0.25, 0.55], mid: [0.46, 0.51, 0.70], fogA: [0.76, 0.70, 0.74], fogB: [1.0, 0.74, 0.44],
    glow: [1.0, 0.62, 0.30], deep: [0.026, 0.092, 0.182], wsky: [0.36, 0.40, 0.60], hi: [1.0, 0.82, 0.66] },
  { el: 3, sun: [1.00, 0.54, 0.29], sky: [0.36, 0.32, 0.46], gnd: [0.23, 0.17, 0.15],
    zen: [0.09, 0.16, 0.40], mid: [0.40, 0.34, 0.56], fogA: [0.72, 0.47, 0.56], fogB: [1.0, 0.64, 0.24],
    glow: [1.0, 0.45, 0.17], deep: [0.056, 0.076, 0.170], wsky: [0.42, 0.34, 0.54], hi: [0.98, 0.52, 0.48] }
];
var light = { sun: [0, 0, 0], sunCol: [0, 0, 0], sky: [0, 0, 0], gnd: [0, 0, 0], zen: [0, 0, 0],
  mid: [0, 0, 0], midS: [0, 0, 0], fogA: [0, 0, 0], fogB: [0, 0, 0], glowC: [0, 0, 0], deep: [0, 0, 0], wsky: [0, 0, 0],
  fog: [0, 0, 1], glow: 0, el: 30, storm: 0,
  // Cloud shadow, for the land and the sea: uv = (position from the camera).xz * shade[2] + shade.xy,
  // direct sun *= mix(1, texture(R3.tex.cloudShade, uv).r, shade[3]).
  shade: [0, 0, 1 / 5200, 0.7],
  // For skysea.js: the sun's glint, the bed under shallow water, foam, wet sand, high cloud, the
  // banks on the horizon, the fog's top and the clouds (each lit part and sky part), wind and caps.
  mirror: 1, glint: [0, 0, 0], bed: [0, 0, 0], foam: [0, 0, 0], wet: [0, 0, 0], hi: [0, 0, 0], hiA: [0, 0, 0], hiB: [0, 0, 0],
  bankL: [0, 0, 0], bankS: [0, 0, 0], deckL: [0, 0, 0], deckA: [0, 0, 0], cloudL: [0, 0, 0], cloudA: [0, 0, 0],
  low: 0, wind: 1, caps: 0.5, high3: [0, 0, 0], banks: 0.8 };
var GREY = [0.44, 0.48, 0.54];

/*
 * What the camera sees of the murk (3.32). Visual only: the game's own `state.fog` (flock, drag,
 * photos, labels) is untouched. `depth` comes from the deck mesh itself (deckAt), so the fog starts
 * exactly where the white surface the rower can see starts - sinking into the deck is a gradual
 * fade, not the pop it was when this followed the game's lagged fog value. The shaders read it as
 * uFogL (top above the camera, density, amount), uFogN (drifting patch phases) and two colours.
 */
var fogView = { amount: 0, depth: -1000, top: 0, density: 0, n: [0, 0, 0],
  up: [0.9, 0.92, 0.94], dn: [0.6, 0.66, 0.72] };
var FOG_UP = [0.90, 0.92, 0.94];
var FOG_DN = [0.47, 0.55, 0.63];
var CLOUD_UP = [0.95, 0.96, 0.97];
var CLOUD_DN = [0.74, 0.77, 0.81];
// Per metre. In the layer shapes fade over about a kilometre and a half: near things clear, the next
// headland a shadow, the one after a hint. A cloud is thicker.
var FOG_DENSITY = 0.0030;
var CLOUD_DENSITY = 0.014;
var TWO_PI = Math.PI * 2;

function mix3(out, a, b, t) {
  out[0] = a[0] + (b[0] - a[0]) * t;
  out[1] = a[1] + (b[1] - a[1]) * t;
  out[2] = a[2] + (b[2] - a[2]) * t;
}

function stepLight() {
  var el = sunAt(state.along, light.sun);
  light.el = el;
  var i = 0;
  while (i < MOODS.length - 2 && el < MOODS[i + 1].el) {
    i++;
  }
  var a = MOODS[i];
  var b = MOODS[i + 1];
  var t = clamp((a.el - el) / (a.el - b.el), 0, 1);
  mix3(light.sunCol, a.sun, b.sun, t);
  mix3(light.sky, a.sky, b.sky, t);
  mix3(light.gnd, a.gnd, b.gnd, t);
  mix3(light.zen, a.zen, b.zen, t);
  mix3(light.mid, a.mid, b.mid, t);
  mix3(light.fogA, a.fogA, b.fogA, t);
  mix3(light.fogB, a.fogB, b.fogB, t);
  mix3(light.glowC, a.glow, b.glow, t);
  mix3(light.deep, a.deep, b.deep, t);
  mix3(light.wsky, a.wsky, b.wsky, t);
  mix3(light.hi, a.hi, b.hi, t);
  light.low = smooth01((25 - el) / 17);
  light.glow = smooth01((16 - el) / 13);
  var fogStart = FOG_START;
  var fogEnd = FOG_END;
  // A front: a grey lid, the sun gone, the view drawn in, the sea up.
  var storm = fronts.strength * (1 - 0.35 * fronts.push);
  if (storm > 0.001) {
    mix3(light.fogA, light.fogA, GREY, storm * 0.85);
    mix3(light.fogB, light.fogB, GREY, storm * 0.9);
    mix3(light.zen, light.zen, GREY, storm * 0.8);
    mix3(light.mid, light.mid, GREY, storm * 0.8);
    mix3(light.hi, light.hi, GREY, storm * 0.8);
    mix3(light.wsky, light.wsky, GREY, storm * 0.7);
    mix3(light.glowC, light.glowC, GREY, storm);
    mix3(light.deep, light.deep, STORM_SEA, storm * 0.75);
    light.sunCol[0] *= 1 - 0.75 * storm;
    light.sunCol[1] *= 1 - 0.75 * storm;
    light.sunCol[2] *= 1 - 0.72 * storm;
    fogStart = lerp(fogStart, 200, storm);
    fogEnd = lerp(fogEnd, 3600, storm);
    light.glow = Math.max(light.glow, storm * 0.7);
  }
  light.storm = storm;
  seaLight(storm);
  stepFogView(el, storm);
  light.fog[0] = fogStart;
  light.fog[1] = 1 / Math.max(1, fogEnd - fogStart);
  light.fog[2] = 1;
}

/** Everything skysea.js lights its water and cloud with, from the mood of the moment. */
function seaLight(storm) {
  var S = light.sunCol;
  var K = light.sky;
  // A low sun glances off the water instead of lighting it from inside.
  var into = 0.30 + 0.70 * smooth01(light.sun[1] / 0.5);
  for (var i = 0; i < 3; i++) {
    light.deep[i] *= 0.45 + 0.55 * into;
    light.glint[i] = S[i] * (0.62 + 0.78 * light.low) * (1 - storm);
    light.bed[i] = SAND_BED[i] * (S[i] * 0.55 + K[i] * 0.62) * into;
    light.foam[i] = Math.min(1, S[i] * 0.50 + K[i] * 0.92);
    light.wet[i] = SAND_BED[i] * 0.34 * (S[i] * 0.6 + K[i] * 0.8);
    light.cloudL[i] = S[i] * (0.78 + 0.10 * light.low);
    light.cloudA[i] = K[i] * 0.42 + light.mid[i] * 0.34 + 0.02;
    light.deckL[i] = S[i] * 0.60;
    light.deckA[i] = K[i] * 0.62 + light.mid[i] * 0.22 + 0.09;
    // Half-way up the sky toward a low sun: rose over gold.
    light.midS[i] = lerp(light.mid[i], light.fogB[i] * ROSE[i], 0.72 * light.low);
    light.hiA[i] = light.hi[i] * 0.94;
    light.hiB[i] = Math.min(1, light.hi[i] * 0.45 + light.fogB[i] * (0.75 + 0.15 * light.low));
    light.bankL[i] = S[i] * 0.62 + K[i] * 0.62;
    light.bankS[i] = K[i] * 0.72 + light.mid[i] * 0.20;
  }
  light.mirror = 1 + 0.75 * light.low;
  light.wind = 1 + 0.7 * storm;
  light.caps = 0.68 - 0.33 * storm;
  light.shade[3] = 0.72 * (1 - storm);
  // Three high skies along the coast, one melting into the next over a dozen kilometres, with clear
  // stretches between: mares' tails, a mackerel sky, a thin veil, then the tails and flakes together.
  var hp = state.along / 26000 + 0.35;
  var leg = Math.floor(hp);
  var turn = smooth01((hp - leg - 0.52) / 0.48);
  for (var c = 0; c < 3; c++) {
    light.high3[c] = lerp(HIGH_SKIES[leg % HIGH_SKIES.length][c], HIGH_SKIES[(leg + 1) % HIGH_SKIES.length][c], turn) * (1 - storm);
  }
  light.banks = 0.85 * (1 - 0.8 * storm);
}
var HIGH_SKIES = [[0.62, 0, 0], [0.16, 0.10, 0], [0, 0.72, 0.10], [0.10, 0, 0.55], [0, 0.12, 0.14], [0.42, 0.40, 0]];
var ROSE = [0.98, 0.72, 1.55];
var STORM_SEA = [0.085, 0.125, 0.135];
var SAND_BED = [0.92, 0.86, 0.64];

function stepFogView(el, storm) {
  var F = fogView;
  var deck = deckAt(cam.x, cam.z);
  var depth = deck - cam.y;
  F.depth = depth;
  // From 26 m above the deck's surface to 14 m into it: the top of a layer is not a sheet.
  var vis = deck > -39 ? smooth01((depth + 26) / 40) * SkySea.coverAt(cam.x, cam.z) : 0;
  var cloud = state.cloud;
  var dim = 0.72 + 0.28 * smooth01(el / 22);
  if (cloud > vis && cloud > 0.001) {
    F.amount = cloud;
    F.top = 1e5;
    F.density = CLOUD_DENSITY;
    mix3(F.up, CLOUD_UP, light.fogB, 0.14);
    mix3(F.dn, CLOUD_DN, GREY, Math.min(1, storm * 0.9));
  } else {
    F.amount = vis;
    F.top = depth;
    F.density = FOG_DENSITY * (0.75 + 0.25 * smooth01(depth / 70));
    mix3(F.up, FOG_UP, light.fogB, 0.18);
    mix3(F.dn, FOG_DN, light.wsky, 0.3);
    if (storm > 0.001) {
      mix3(F.up, F.up, GREY, storm * 0.5);
      mix3(F.dn, F.dn, GREY, storm * 0.6);
    }
  }
  for (var i = 0; i < 3; i++) {
    F.up[i] *= dim;
    F.dn[i] *= dim;
  }
  if (F.amount < 0.001) {
    F.amount = 0;
    return;
  }
  // The patches are fixed to the ground and drift on the wind, so you fly through them. The page
  // works the phases out in doubles and wraps them; the shader only adds its camera-relative part.
  F.n[0] = (cam.x * 0.0093 + cam.z * 0.0041 + seconds * 0.05) % TWO_PI;
  F.n[1] = (cam.z * 0.0062 - cam.x * 0.0029 + seconds * 0.031) % TWO_PI;
  F.n[2] = (cam.x * 0.021 - cam.z * 0.017 + cam.y * 0.03 + seconds * 0.11) % TWO_PI;
  // Inside, the sun is diffused: the bird and the near ground lose their hard light.
  var k = 1 - 0.42 * F.amount;
  light.sunCol[0] *= k;
  light.sunCol[1] *= k;
  light.sunCol[2] *= k;
}

/* ---------------- drawing ---------------- */

var frameStats = { draws: 0, tris: 0, chunks: 0, actors: 0, fx: 0 };
var seconds = 0;

function setFog(pr) {
  var u = pr.u;
  gl.uniform3fv(u.uFogA, light.fogA);
  gl.uniform3fv(u.uFogB, light.fogB);
  gl.uniform3fv(u.uFog, light.fog);
  gl.uniform3fv(u.uSun, light.sun);
  gl.uniform4f(u.uFogL, fogView.top, fogView.density, fogView.amount, 0);
  gl.uniform3fv(u.uFogN, fogView.n);
  gl.uniform3fv(u.uFogUp, fogView.up);
  gl.uniform3fv(u.uFogDn, fogView.dn);
}

function boxVisible(planes, x0, y0, z0, x1, y1, z1) {
  for (var i = 0; i < 6; i++) {
    var a = planes[i * 4];
    var b = planes[i * 4 + 1];
    var c = planes[i * 4 + 2];
    var d = planes[i * 4 + 3];
    if (a * (a > 0 ? x1 : x0) + b * (b > 0 ? y1 : y0) + c * (c > 0 ? z1 : z0) + d < 0) {
      return false;
    }
  }
  return true;
}

/**
 * A chunk's box is ~16 km wide (deep sea to the inland hills) and only 1 km long, and a box that
 * size passes the six-plane test from almost anywhere - the kilometre behind the camera was being
 * drawn. Testing four slices across it culls what is really out of view.
 */
function chunkVisible(b, oz) {
  var y0 = b[1] - cam.y;
  var y1 = b[4] - cam.y;
  var z0 = b[2] + oz;
  var z1 = b[5] + oz;
  var w = (b[3] - b[0]) / 4;
  for (var s = 0; s < 4; s++) {
    var x0 = b[0] + w * s - cam.x;
    if (boxVisible(cam.planes, x0, y0, z0, x0 + w, y1, z1)) {
      return true;
    }
  }
  return false;
}

var lodBias = 1;
/*
 * Detail by distance: the land draws its fine skin under NEAR_LOD, every other row past it, and a coarse
 * one past MID_LOD; trees, houses and beach life drop out by their own distances (land.js). lodBias
 * (adaptQuality) pulls them all in.
 */
var NEAR_LOD = 1200;
var MID_LOD = 3000;

/**
 * Do all four edges of the view point forward along the route? Then nothing at or behind the
 * camera's z can be on screen, and the part of its own kilometre behind the lens is skipped.
 */
function frustumForward() {
  var tv = Math.tan(cam.fov / 2);
  var th = tv * canvas.width / Math.max(1, canvas.height);
  var f = cam.fwd;
  var u = cam.up;
  var r = cam.right;
  for (var sx = -1; sx <= 1; sx += 2) {
    for (var sy = -1; sy <= 1; sy += 2) {
      if (f[2] + r[2] * th * sx + u[2] * tv * sy <= 0.01) {
        return false;
      }
    }
  }
  return true;
}

/**
 * Deep in the murk, a chunk whose nearest point is past where the fog is opaque for even its
 * tallest thing (the thinnest patch, the shortest path under the top) cannot be seen at all.
 */
function lostInFog(b, dist) {
  var F = fogView;
  if (F.amount < 0.995 || F.top <= 0) {
    return false;
  }
  var rise = b[4] - cam.y;
  var under = rise > F.top ? Math.max(0.05, F.top / rise) : 1;
  return dist * F.density * 0.39 * under > 4.6;
}

var skyEnv = { cam: cam, light: light, chunks: chunkList, byZ: [], stats: frameStats, setFog: setFog, deckY: -40,
  murk: 0, t: 0, effort: 0, speed: 0, bx: 0, by: 0 };
function byZ0(p, q) {
  return p.z0 - q.z0;
}

function render() {
  frameStats.draws = 0;
  frameStats.tris = 0;
  frameStats.chunks = 0;
  Picture.beginWorld();
  gl.clearColor(light.fogA[0], light.fogA[1], light.fogA[2], 1);
  gl.depthMask(true);
  gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);

  // ---- the coast, nearest first: which kilometres can be seen, then the land (land.js) ----
  gl.enable(gl.DEPTH_TEST);
  gl.disable(gl.BLEND);
  gl.enable(gl.CULL_FACE);
  for (var i = 0; i < chunkList.length; i++) {
    var ch = chunkList[i];
    ch.oz = ch.z0 - cam.z;
    ch.dist = Math.max(0, ch.oz, -(ch.oz + CHUNK));
    ch.visible = chunkVisible(ch.box, ch.oz) && !lostInFog(ch.box, ch.dist);
    frameStats.chunks += ch.visible ? 1 : 0;
  }
  landDraw(gl, chunkList, cam, light, setFog, frustumForward(), frameStats, NEAR_LOD * lodBias, Math.max(2000, MID_LOD * lodBias), lodBias);

  // ---- what moves: lit, both faces ----
  var pr = R3.use(R3.progs.lit);
  gl.uniformMatrix4fv(pr.u.uVP, false, cam.vp);
  gl.uniform3fv(pr.u.uSunCol, light.sunCol);
  gl.uniform3fv(pr.u.uSky, light.sky);
  gl.uniform3fv(pr.u.uGnd, light.gnd);
  gl.uniform1f(pr.u.uGlow, light.glow);
  gl.uniform1f(pr.u.uAlpha, 1);
  gl.uniform3fv(pr.u.uZen, light.zen);
  setFog(pr);
  // ---- birds, boats, cars and whales: one buffer, both faces ----
  if (actorBuf.mb.nv > 0) {
    gl.disable(gl.CULL_FACE);
    actorBuf.flush();
    gl.uniform3f(pr.u.uOff, 0, 0, 0);
    R3.bindLit();
    gl.drawArrays(gl.TRIANGLES, 0, actorBuf.mb.nv);
    frameStats.draws++;
    frameStats.tris += actorBuf.mb.nv / 3;
  }
  drawFarBirds();

  // ---- sea, surf, fog deck, sky and clouds: skysea.js ----
  skyEnv.deckY = deckAt(cam.x, cam.z);
  skyEnv.murk = fogView.amount;
  skyEnv.t = seconds;
  // What the rower is putting in: the drive of the moment, by how hard it is for them.
  skyEnv.effort = state.hovering ? 0 : state.driveShown * clamp((state.smoothWatts / Math.max(40, state.typicalWatts) - 0.55) * 1.6, 0, 1.3);
  skyEnv.speed = state.hovering ? 0 : clamp((state.airspeed - 25) / 40, 0, 1);
  skyEnv.bx = bird.x;
  skyEnv.by = bird.y;
  skyEnv.byZ.length = 0;
  for (var k = 0; k < chunkList.length; k++) {
    skyEnv.byZ.push(chunkList[k]);
  }
  skyEnv.byZ.sort(byZ0);
  cam.forward = frustumForward();
  SkySea.drawOpaque(skyEnv);
  SkySea.drawBlended(skyEnv);

  // ---- spray, wakes, glows, beams, rain ----
  if (fxBuf.mb.nv > 0) {
    pr = R3.use(R3.progs.fx);
    gl.uniformMatrix4fv(pr.u.uVP, false, cam.vp);
    gl.uniform1i(pr.u.uTex, 0);
    setFog(pr);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, R3.tex.atlas);
    fxBuf.flush();
    R3.bindFx();
    gl.drawArrays(gl.TRIANGLES, 0, fxBuf.mb.nv);
    frameStats.draws++;
    frameStats.tris += fxBuf.mb.nv / 3;
  }
  gl.disable(gl.BLEND);
  gl.depthMask(true);
  Picture.endWorld();
  drawNearBirds();
}

/* ---------------- actors: written into one buffer each frame, relative to the camera ---------------- */

var aF = [0, 0, 1];
var aU = [0, 1, 0];
var aS = [-1, 0, 0];

function basisFromHeading(hx, hz) {
  var l = Math.sqrt(hx * hx + hz * hz) || 1;
  aF[0] = hx / l; aF[1] = 0; aF[2] = hz / l;
  aU[0] = 0; aU[1] = 1; aU[2] = 0;
  aS[0] = -aF[2]; aS[1] = 0; aS[2] = aF[0];
}

function near(x, y, z, r) {
  return R3.sphereVisible(cam.planes, x - cam.x, y - cam.y, z - cam.z, r);
}

var carP = null;
var flockPos = [];
for (var fpi = 0; fpi < 6; fpi++) {
  flockPos.push({ x: 0, y: 0, z: 0, on: false });
}
var ghostPos = { x: 0, y: 0, z: 0, on: false };
var leaderPos = { x: 0, y: 0, z: 0, on: false };

var HERO_SCALE = 1.8;
var CAM_ROLL_MAX = 0.12;     // radians, ~7 degrees
var LOOK_COS = Math.cos(0.5); // a photo look turns at most ~29 degrees away from the bird
var LOOK_SIN = Math.sin(0.5);

function drawActors(t) {
  var mb = actorBuf.mb;
  mb.reset();
  // The flock, in the hero's heading frame with part of its bank.
  for (var i = 0; i < flock.birds.length; i++) {
    var b = flock.birds[i];
    var p = flockPos[i];
    p.on = b.pres > 0.01;
    if (!p.on) {
      continue;
    }
    var k = ease(b.pres);
    var slot = FLOCK_SLOTS[i];
    var sx = FLOCK_ENTRY[0] * (1 - k) + slot[0] * (k * 0.8 + 0.2) + Math.sin(t * 0.7 + i * 2.6) * 0.5;
    var sy = FLOCK_ENTRY[1] + (slot[1] - FLOCK_ENTRY[1]) * k + Math.sin(t * 1.4 + i * 1.7) * 0.35;
    var sz = FLOCK_ENTRY[2] + (slot[2] - FLOCK_ENTRY[2]) * k + Math.sin(t * 0.5 + i * 1.9) * 0.6;
    p.x = bird.x + bird.S[0] * sx + bird.U[0] * sy + bird.F[0] * sz;
    p.y = bird.y + bird.S[1] * sx + bird.U[1] * sy + bird.F[1] * sz;
    p.z = bird.z + bird.S[2] * sx + bird.U[2] * sy + bird.F[2] * sz;
  }
  // The ghost of the last flight, and the migration leader.
  ghostPos.on = false;
  if (race.visible) {
    var gz = state.along + race.ahead;
    ghostPos.x = pathX(gz) + state.weaveOffset * 0.4 + 26;
    ghostPos.y = state.ground + race.agl + Math.sin(t * 2.4) * 1.5;
    ghostPos.z = gz;
    ghostPos.on = near(ghostPos.x, ghostPos.y, ghostPos.z, 6);
  }
  leaderPos.on = false;
  if (mig.visible) {
    var lz = state.along + mig.gap;
    leaderPos.x = pathX(lz) + state.weaveOffset * 0.5 - 18;
    leaderPos.y = state.ground + mig.agl + Math.sin(t * 1.9) * 1.8;
    leaderPos.z = lz;
    leaderPos.on = near(leaderPos.x, leaderPos.y, leaderPos.z, 6);
  }
  circlers.n = 0;
  drawLife(mb, t);
  frameStats.actors = mb.nv / 3;
}

/* The birds that are more than a speck are the real gull (bird.js), each a draw of its own. */

var GHOST_LOOK = { tint: [1, 1.05, 1.2, 0], ghost: [0.80, 0.90, 1.0, 0.62], alpha: 0.55 };
var LEADER_LOOK = { tint: [0.86, 0.58, 0.32, 0.12], ghost: [1.0, 0.80, 0.42, 0.10], alpha: 1 };
// A flock is never six copies: greyer and paler adults, and one bird still in its brown first year.
var FLOCK_LOOKS = [
  { tint: [0.98, 0.98, 1.0, 0], ghost: [0, 0, 0, 0], alpha: 1 },
  { tint: [0.84, 0.86, 0.92, 0], ghost: [0, 0, 0, 0], alpha: 1 },
  { tint: [0.50, 0.40, 0.31, 0.5], ghost: [0, 0, 0, 0], alpha: 1 },
  { tint: [1.0, 0.98, 0.95, 0], ghost: [0, 0, 0, 0], alpha: 1 },
  { tint: [0.90, 0.92, 0.98, 0], ghost: [0, 0, 0, 0], alpha: 1 },
  { tint: [0.76, 0.70, 0.64, 0.22], ghost: [0, 0, 0, 0], alpha: 1 }
];
var CIRCLERS_MAX = 5;
var CIRCLER_RANGE = 230;
var circlers = { n: 0, at: [] };

function poseOther(phase, beat, amp, bank, seed) {
  var p = birdPose;
  p.phase = beatPhase(phase);
  p.beat = beat;
  p.amp = amp;
  p.bank = bank;
  p.roll = 0;
  p.fast = 0.4;
  p.climb = 0;
  p.hover = 0;
  p.look = Math.sin(seconds * 0.37 + seed * 2.1) * 0.25;
  p.nod = -0.1;
  p.t = seconds;
  p.seed = seed + 1;
  Bird.pose(p);
}

function countBird(tris) {
  frameStats.draws++;
  frameStats.tris += tris;
}

/** Part of the world: circling gulls, the ghost and the leader, behind whatever hides them. */
function drawFarBirds() {
  if (!circlers.n && !ghostPos.on && !leaderPos.on) {
    return;
  }
  Bird.begin(cam.vp, setFog);
  for (var i = 0; i < circlers.n; i++) {
    var c = circlers.at[i];
    // Soaring gulls mostly hold their wings still and flap in bursts.
    var burst = smooth01((Math.sin(seconds * 0.55 + c.seed * 2.4) - 0.35) / 0.25);
    poseOther(seconds * 13 + c.seed * 1.9, burst, 0.55, c.bank, c.seed);
    aF[0] = c.F[0]; aF[1] = c.F[1]; aF[2] = c.F[2];
    tiltBasis(c.bank);
    countBird(Bird.draw(c.x - cam.x, c.y - cam.y, c.z - cam.z, aF, aU, aS, 1.25, 1, null));
  }
  if (leaderPos.on) {
    basisFromHeading(pathSlope(leaderPos.z), 1);
    var lb = smooth01((Math.sin(seconds * 0.9) + 0.5) / 0.4);
    poseOther(seconds * 11, lb, 0.6, 0, 9);
    countBird(Bird.draw(leaderPos.x - cam.x, leaderPos.y - cam.y, leaderPos.z - cam.z, aF, aU, aS, 2.3, 0, LEADER_LOOK));
  }
  if (ghostPos.on) {
    basisFromHeading(pathSlope(ghostPos.z), 1);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
    poseOther(seconds * 12, smooth01((Math.sin(seconds * 1.7) + 0.3) / 0.4), 0.6, 0, 5);
    countBird(Bird.draw(ghostPos.x - cam.x, ghostPos.y - cam.y, ghostPos.z - cam.z, aF, aU, aS, 1.9, 0, GHOST_LOOK));
    gl.disable(gl.BLEND);
  }
}

/** Bank the level basis in aF / aU / aS: right side down for positive. */
function tiltBasis(bank) {
  var fx = aF[0];
  var fz = aF[2];
  var cb = Math.cos(bank);
  var sb = Math.sin(bank);
  aU[0] = -fz * sb; aU[1] = cb; aU[2] = fx * sb;
  aS[0] = -fz * cb; aS[1] = -sb; aS[2] = fx * cb;
}

var heroPts = new Float32Array(17 * 3);

function drawHeroPatch(vp) {
  Bird.begin(vp, setFog);
  countBird(Bird.draw(bird.x - cam.x, bird.y - cam.y, bird.z - cam.z, bird.F, bird.U, bird.S, HERO_SCALE, 0, null));
}

/** On the sharp canvas: the flock, then the hero over everything. */
function drawNearBirds() {
  var begun = false;
  for (var i = 0; i < flock.birds.length; i++) {
    var p = flockPos[i];
    if (!p.on || !near(p.x, p.y, p.z, 4)) {
      continue;
    }
    if (!begun) {
      Bird.begin(cam.vp, setFog);
      begun = true;
    }
    var beat = state.hovering ? 0 : state.driveShown;
    poseOther(flock.birds[i].phase - Math.PI / 2, beat * 0.95, 0.56, state.bank, i + 1);
    var d2 = (p.x - cam.x) * (p.x - cam.x) + (p.y - cam.y) * (p.y - cam.y) + (p.z - cam.z) * (p.z - cam.z);
    countBird(Bird.draw(p.x - cam.x, p.y - cam.y, p.z - cam.z, bird.F, bird.U, bird.S, 1.62, d2 < 20 * 20 ? 0 : 1, FLOCK_LOOKS[i % FLOCK_LOOKS.length]));
  }
  poseHero();
  var n = Bird.bounds(heroPts, bird.x - cam.x, bird.y - cam.y, bird.z - cam.z, bird.F, bird.U, bird.S, HERO_SCALE);
  Picture.closeUp(cam.vp, heroPts, n, drawHeroPatch);
}

/**
 * Gulls circling the cliffs, boats, cars on the coast road, the whales and dolphins; since 3.32
 * also ships far out on the haze, balloons over the farms and paragliders on the bluffs.
 */
function drawLife(mb, t) {
  var gullsDrawn = 0;
  for (var i = 0; i < chunkList.length; i++) {
    var ch = chunkList[i];
    var dz = ch.z0 + CHUNK * 0.5 - cam.z;
    if (dz > -1500 && dz < 7500 && ch.visible !== false) {
      drawSights(mb, ch, dz, t);
    }
    if (dz < -900 || dz > 3200) {
      continue;
    }
    for (var g = 0; g < ch.gulls.length && gullsDrawn < 36; g++) {
      var G = ch.gulls[g];
      for (var n = 0; n < G.n; n++) {
        var a = G.phase + t * G.speed + (n / G.n) * Math.PI * 2;
        var gx = G.x + Math.cos(a) * G.r;
        var gy = G.y + Math.sin(t * 0.6 + n * 2.1) * 5;
        var gz = G.z + Math.sin(a) * G.r;
        if (!near(gx, gy, gz, 3)) {
          continue;
        }
        var dir = G.speed > 0 ? 1 : -1;
        basisFromHeading(-Math.sin(a) * dir, Math.cos(a) * dir);
        var d2 = (gx - cam.x) * (gx - cam.x) + (gy - cam.y) * (gy - cam.y) + (gz - cam.z) * (gz - cam.z);
        if (d2 < CIRCLER_RANGE * CIRCLER_RANGE && circlers.n < CIRCLERS_MAX) {
          var ci = circlers.at[circlers.n] || (circlers.at[circlers.n] = { x: 0, y: 0, z: 0, F: [0, 0, 1], bank: 0, seed: 0 });
          circlers.n++;
          ci.x = gx;
          ci.y = gy;
          ci.z = gz;
          ci.F[0] = aF[0];
          ci.F[1] = 0;
          ci.F[2] = aF[2];
          ci.bank = dir * 0.38;
          ci.seed = n + g * 3;
          gullsDrawn++;
          continue;
        }
        // Never smaller than ~12 px across at the lowest resolution: real-size gulls a few hundred
        // metres off were two-pixel streaks.
        drawFarGull(mb, gx - cam.x, gy - cam.y, gz - cam.z, aF, aU, aS, Math.max(0.9, Math.sqrt(d2) / 150),
          Math.sin(t * 6.5 + n * 1.9 + g) * smooth01((Math.sin(t * 0.55 + n * 2.4 + g) + 0.1) / 0.4));
        gullsDrawn++;
      }
    }
    for (var bi = 0; bi < ch.boats.length; bi++) {
      var B = ch.boats[bi];
      var trip = ((t * B.speed + B.seed * 37) % 500) - 250;
      var hx = Math.sin(B.heading);
      var hz = Math.cos(B.heading);
      var bx = B.x + hx * trip;
      var bz = B.z + hz * trip;
      B.cx = bx;
      B.cz = bz;
      B.on = near(bx, 4, bz, 14);
      if (!B.on) {
        continue;
      }
      basisFromHeading(hx, hz);
      drawBoat(mb, bx - cam.x, Math.sin(t * 1.3 + B.seed) * 0.25 - cam.y, bz - cam.z, aF, aU, aS, B.kind, B.seed);
    }
  }
  drawCars(mb, t);
  drawWhales(mb, t);
  drawDolphins(mb, t);
}

function drawSights(mb, ch, dz, t) {
  // Ships: under way along the coast, at most SHIP_RUN from where they were first seen.
  for (var s = 0; s < ch.ships.length; s++) {
    var SH = ch.ships[s];
    if (SH.t0 === undefined) {
      SH.t0 = t;
    }
    var run = clamp(SH.speed * (t - SH.t0), 0, 2 * SHIP_RUN) - SHIP_RUN;
    SH.cz = SH.z + SH.dir * run;
    SH.on = near(SH.x, 12, SH.cz, 95);
    if (!SH.on) {
      continue;
    }
    basisFromHeading(0, SH.dir);
    drawShip(mb, SH.x - cam.x, Math.sin(t * 0.4 + SH.seed) * 0.3 - cam.y, SH.cz - cam.z, aF, aU, aS, SH.kind, SH.seed);
  }
  if (dz > 5200) {
    return;
  }
  // Balloons drifting over the farm country, each on its own slow loop.
  for (var b = 0; b < ch.balloons.length; b++) {
    var BL = ch.balloons[b];
    var bx = BL.x + Math.sin(t * 0.021 + BL.phase) * 140;
    var bz = BL.z + Math.cos(t * 0.017 + BL.phase * 1.3) * 140;
    var by = BL.y + Math.sin(t * 0.13 + BL.phase) * 9;
    if (!near(bx, by + 10, bz, 32)) {
      continue;
    }
    basisFromHeading(Math.sin(BL.phase), Math.cos(BL.phase));
    drawBalloon(mb, bx - cam.x, by - cam.y, bz - cam.z, aF, aU, aS, BL.cols, 1.25);
  }
  if (dz < -900 || dz > 3200) {
    return;
  }
  // Paragliders working the lift along the bluffs.
  for (var g = 0; g < ch.gliders.length; g++) {
    var GL = ch.gliders[g];
    var ga = GL.phase + t * GL.speed;
    var gx = GL.x + Math.cos(ga) * GL.r;
    var gz = GL.z + Math.sin(ga) * GL.r * 0.7;
    var gy = GL.y + Math.sin(t * 0.35 + GL.phase) * 12;
    if (!near(gx, gy, gz, 12)) {
      continue;
    }
    var gd = GL.speed > 0 ? 1 : -1;
    basisFromHeading(-Math.sin(ga) * gd, Math.cos(ga) * gd * 0.7);
    drawGlider(mb, gx - cam.x, gy - cam.y, gz - cam.z, aF, aU, aS, GL.col, 1.3);
  }
}

/* Cars: two lanes of steady traffic, each car a fixed member of its stream so none ever jumps. */
var LANES = [{ dir: 1, gap: 260, speed: 26 }, { dir: -1, gap: 330, speed: 23 }];

function roadXAt(z) {
  if (!carP) {
    carP = newParams();
  }
  paramsAt(z, carP);
  if (carP.road < 0.5) {
    return null;
  }
  return shoreX(z) + roadU(z, carP);
}

function drawCars(mb, t) {
  var z0 = cam.z - 250;
  var z1 = cam.z + 1400;
  var glow = light.glow > 0.35 ? 1 : 0;
  for (var l = 0; l < LANES.length; l++) {
    var L = LANES[l];
    var off = ((L.dir * L.speed * t) % L.gap + L.gap) % L.gap;
    var k0 = Math.ceil((z0 - off) / L.gap);
    var k1 = Math.floor((z1 - off) / L.gap);
    for (var k = k0; k <= k1; k++) {
      if (hash2(k, l * 7 + 3) < 0.3) {
        continue;   // gaps in the traffic
      }
      var z = k * L.gap + off;
      var x = roadXAt(z);
      if (x === null) {
        continue;
      }
      var x2 = roadXAt(z + 6);
      if (x2 === null) {
        continue;
      }
      var hx = (x2 - x) / 6 * L.dir;
      var hz = L.dir;
      basisFromHeading(hx, hz);
      // Keep right.
      var px = x + aS[0] * 2.6;
      var pz = z + aS[2] * 2.6;
      var py = roadH(z) + 0.1;
      if (!near(px, py, pz, 6)) {
        continue;
      }
      drawCar(mb, px - cam.x, py - cam.y, pz - cam.z, aF, aU, aS, Math.floor(hash2(k, l) * 60), glow);
    }
  }
}

/* Whales: they breach where the region has them, a few hundred metres off the bird's line. */
var whales = [];
var whaleClock = { next: 12 };
var whaleP = null;

function stepWhales(dt) {
  stepDolphins(dt);
  if (state.hovering) {
    return;
  }
  whaleClock.next -= dt;
  if (!whaleP) {
    whaleP = newParams();
  }
  if (whaleClock.next <= 0) {
    paramsAt(state.along + 1000, whaleP);
    whaleClock.next = 10 + 30 * (1 - whaleP.whales) + Math.random() * 12;
    if (Math.random() < 0.25 + whaleP.whales && whales.length < 2) {
      var z = state.along + 700 + Math.random() * 900;
      var x = pathX(z) - 120 - Math.random() * 380;
      if (heightAt(x, z) < -12) {
        whales.push({ x: x, z: z, t: 0, dur: 5.2, heading: (Math.random() - 0.5) * 1.2, splashed: 0, spout: 0 });
      }
    }
  }
  for (var i = whales.length - 1; i >= 0; i--) {
    var W = whales[i];
    W.t += dt;
    if (W.t > W.dur + 4 || W.z < cam.z - 300) {
      whales.splice(i, 1);
    }
  }
}

/* Dolphins (3.32): a pod porpoising along the coast, leap after leap, mostly the bird's way. */
var pods = [];
var podClock = { next: 20 };
var LEAP_PERIOD = 1.5;
var LEAP_AIR = 0.5;
var DOLPHIN_SPEED = 9;

function stepDolphins(dt) {
  if (!whaleP) {
    whaleP = newParams();
  }
  podClock.next -= state.hovering ? 0 : dt;
  if (podClock.next <= 0) {
    paramsAt(state.along + 800, whaleP);
    podClock.next = 16 + 26 * (1 - whaleP.whales) + Math.random() * 12;
    if (pods.length < 1 && Math.random() < 0.3 + 0.6 * whaleP.whales) {
      var z = state.along + 450 + Math.random() * 700;
      var x = pathX(z) - 80 - Math.random() * 320;
      if (heightAt(x, z) > -4) {
        podClock.next = 3;   // too shallow there: look again shortly
      } else {
        var n = 3 + Math.floor(Math.random() * 4);
        var m = [];
        for (var k = 0; k < n; k++) {
          m.push({ side: (Math.random() - 0.5) * 16, back: k * 3 + Math.random() * 14, phase: Math.random(),
            air: false, x: 0, z: 0 });
        }
        pods.push({ x: x, z: z, heading: (Math.random() < 0.7 ? 0 : Math.PI) + (Math.random() - 0.5) * 0.5,
          t: 0, life: 18, m: m });
      }
    }
  }
  for (var i = pods.length - 1; i >= 0; i--) {
    var P = pods[i];
    P.t += dt;
    var any = false;
    for (var j = 0; j < P.m.length; j++) {
      any = any || P.m[j].air;
    }
    if ((P.t > P.life && !any) || P.z + Math.cos(P.heading) * P.t * DOLPHIN_SPEED < cam.z - 400) {
      pods.splice(i, 1);
    }
  }
}

function drawDolphins(mb, t) {
  for (var i = 0; i < pods.length; i++) {
    var P = pods[i];
    var hx = Math.sin(P.heading);
    var hz = Math.cos(P.heading);
    for (var j = 0; j < P.m.length; j++) {
      var M = P.m[j];
      var along = P.t * DOLPHIN_SPEED - M.back;
      var mx = P.x + hx * along - hz * M.side;
      var mz = P.z + hz * along + hx * M.side;
      var cyc = (P.t / LEAP_PERIOD + M.phase) % 1;
      // Past the pod's time, a dolphin finishes the leap it is in and stays down.
      var air = cyc < LEAP_AIR && (P.t < P.life || M.air);
      if (air !== M.air) {
        var dx = mx - cam.x;
        var dzz = mz - cam.z;
        if (dx * dx + dzz * dzz < 700 * 700) {
          droplets(mx, mz);
        }
      }
      M.air = air;
      if (!air) {
        continue;
      }
      var s = cyc / LEAP_AIR;
      var y = -1.1 + 3.6 * Math.sin(Math.PI * s);
      if (!near(mx, y, mz, 4)) {
        continue;
      }
      var pitch = Math.cos(Math.PI * s) * 0.85;
      var cp = Math.cos(pitch);
      var sp = Math.sin(pitch);
      aF[0] = hx * cp; aF[1] = sp; aF[2] = hz * cp;
      aU[0] = -hx * sp; aU[1] = cp; aU[2] = -hz * sp;
      aS[0] = -hz; aS[1] = 0; aS[2] = hx;
      drawWhale(mb, mx - cam.x, y - cam.y, mz - cam.z, aF, aU, aS, 0.2, Math.sin(t * 9 + j) * 0.5,
        DOLPHIN, DOLPHIN_BELLY);
    }
  }
}

function drawWhales(mb, t) {
  for (var i = 0; i < whales.length; i++) {
    var W = whales[i];
    var u = W.t / W.dur;
    if (u > 1) {
      continue;
    }
    // A breach: up out of the water nose first, a twist at the top, and back in on its side.
    var hx = Math.sin(W.heading);
    var hz = Math.cos(W.heading);
    var along = (u - 0.5) * 26;
    var y = -16 + 36 * Math.sin(Math.PI * Math.min(1, u * 1.05));
    var pitch = (0.5 - u) * 2.4;
    var cp = Math.cos(pitch);
    var sp = Math.sin(pitch);
    aF[0] = hx * cp; aF[1] = sp; aF[2] = hz * cp;
    var roll = u * 1.6;
    var ux = -hx * sp;
    var uy = cp;
    var uz = -hz * sp;
    var sx = -hz;
    var sz = hx;
    var cr = Math.cos(roll);
    var sr = Math.sin(roll);
    aU[0] = ux * cr + sx * sr; aU[1] = uy * cr; aU[2] = uz * cr + sz * sr;
    aS[0] = sx * cr - ux * sr; aS[1] = -uy * sr; aS[2] = sz * cr - uz * sr;
    var wx = W.x + hx * along;
    var wz = W.z + hz * along;
    if (near(wx, y, wz, 14)) {
      drawWhale(mb, wx - cam.x, y - cam.y, wz - cam.z, aF, aU, aS, 1.15, Math.sin(t * 3) * 0.4);
    }
    W.cx = wx;
    W.cy = y;
    W.cz = wz;
  }
}

/* ---------------- effects: soft particles, wakes, glows, beams and rain ---------------- */

var LIFT_GAP = 170;   // metres of coast between two spirals of rising air

var MAXP = 260;
var parts = [];
for (var pi = 0; pi < MAXP; pi++) {
  parts.push({ on: false, x: 0, y: 0, z: 0, vx: 0, vy: 0, vz: 0, age: 0, life: 1, size: 1, grow: 0,
    q: 0, r: 255, g: 255, b: 255, a: 1, grav: 0 });
}
var partNext = 0;

function spawn(x, y, z, vx, vy, vz, life, size, grow, q, r, g, b, a, grav) {
  var p = parts[partNext];
  partNext = (partNext + 1) % MAXP;
  p.on = true;
  p.x = x; p.y = y; p.z = z;
  p.vx = vx; p.vy = vy; p.vz = vz;
  p.age = 0; p.life = life; p.size = size; p.grow = grow;
  p.q = q; p.r = r; p.g = g; p.b = b; p.a = a; p.grav = grav;
}

// Atlas quadrants, in bytes: blob, streak, ring, wedge.
var QU = [[2, 2, 125, 125], [130, 2, 253, 125], [2, 130, 125, 253], [130, 130, 253, 253]];

/** A camera-facing square. */
function fxQuad(x, y, z, s, q, r, g, b, a) {
  var mb = fxBuf.mb;
  if (mb.nv + 6 > mb.maxVerts) {
    return;
  }
  var R = cam.right;
  var U = cam.up;
  var Q = QU[q];
  var rx = R[0] * s;
  var ry = R[1] * s;
  var rz = R[2] * s;
  var ux = U[0] * s;
  var uy = U[1] * s;
  var uz = U[2] * s;
  var A = clamp(Math.round(a * 255), 0, 255);
  fxBuf.fxVert(x - rx - ux, y - ry - uy, z - rz - uz, Q[0], Q[3], r, g, b, A);
  fxBuf.fxVert(x + rx - ux, y + ry - uy, z + rz - uz, Q[2], Q[3], r, g, b, A);
  fxBuf.fxVert(x + rx + ux, y + ry + uy, z + rz + uz, Q[2], Q[1], r, g, b, A);
  fxBuf.fxVert(x - rx - ux, y - ry - uy, z - rz - uz, Q[0], Q[3], r, g, b, A);
  fxBuf.fxVert(x + rx + ux, y + ry + uy, z + rz + uz, Q[2], Q[1], r, g, b, A);
  fxBuf.fxVert(x - rx + ux, y - ry + uy, z - rz + uz, Q[0], Q[1], r, g, b, A);
}

/**
 * A strip from (x,y,z) along (dx,dy,dz), turned to face the camera about its own axis.
 * Widths at each end; texture v runs from the start (v0) to the end (v1) of quadrant q.
 */
function strip(x, y, z, dx, dy, dz, w0, w1, q, r, g, b, a, flat) {
  var mb = fxBuf.mb;
  if (mb.nv + 6 > mb.maxVerts) {
    return;
  }
  var wx;
  var wy;
  var wz;
  if (flat) {
    // Lying on the water: across is horizontal and square to the strip.
    wx = -dz; wy = 0; wz = dx;
  } else {
    // Across = axis x (direction to the camera).
    var cx = -x;
    var cy = -y;
    var cz = -z;
    wx = dy * cz - dz * cy;
    wy = dz * cx - dx * cz;
    wz = dx * cy - dy * cx;
  }
  var wl = Math.sqrt(wx * wx + wy * wy + wz * wz) || 1;
  wx /= wl; wy /= wl; wz /= wl;
  var Q = QU[q];
  var A = clamp(Math.round(a * 255), 0, 255);
  var ex = x + dx;
  var ey = y + dy;
  var ez = z + dz;
  fxBuf.fxVert(x - wx * w0, y - wy * w0, z - wz * w0, Q[0], Q[1], r, g, b, A);
  fxBuf.fxVert(x + wx * w0, y + wy * w0, z + wz * w0, Q[2], Q[1], r, g, b, A);
  fxBuf.fxVert(ex + wx * w1, ey + wy * w1, ez + wz * w1, Q[2], Q[3], r, g, b, A);
  fxBuf.fxVert(x - wx * w0, y - wy * w0, z - wz * w0, Q[0], Q[1], r, g, b, A);
  fxBuf.fxVert(ex + wx * w1, ey + wy * w1, ez + wz * w1, Q[2], Q[3], r, g, b, A);
  fxBuf.fxVert(ex - wx * w1, ey - wy * w1, ez - wz * w1, Q[0], Q[3], r, g, b, A);
}

var fxClock = { spray: 0, mist: 0 };

function stepFx(dt, t) {
  var mb = fxBuf.mb;
  mb.reset();
  // Particles.
  for (var i = 0; i < MAXP; i++) {
    var p = parts[i];
    if (!p.on) {
      continue;
    }
    p.age += dt;
    if (p.age >= p.life) {
      p.on = false;
      continue;
    }
    p.vy -= p.grav * dt;
    p.x += p.vx * dt;
    p.y += p.vy * dt;
    p.z += p.vz * dt;
    var u = p.age / p.life;
    var fade = u < 0.15 ? u / 0.15 : 1 - (u - 0.15) / 0.85;
    var px = p.x - cam.x;
    var py = p.y - cam.y;
    var pz = p.z - cam.z;
    if (!R3.sphereVisible(cam.planes, px, py, pz, p.size * 2 + 2)) {
      continue;
    }
    fxQuad(px, py, pz, p.size + p.grow * p.age, p.q, p.r, p.g, p.b, p.a * fade);
  }
  var glow = light.glow;
  var white = fogView.amount;
  // Skimming the sea: spray thrown up behind the bird.
  if (!state.hovering && state.agl < 34 && state.ground < 1 && state.airspeed > 35 && white < 0.5) {
    fxClock.spray -= dt;
    if (fxClock.spray <= 0) {
      fxClock.spray = 0.03;
      var k = 1 - state.agl / 34;
      spawn(bird.x + (Math.random() - 0.5) * 3, 0.6, bird.z - 3,
        (Math.random() - 0.5) * 6, 4 + Math.random() * 6 * k, state.airspeed * 0.55,
        0.9, 1.4 + k * 1.5, 3, 0, 240, 246, 250, 0.55 * k, 9);
    }
  }
  // Boats: a feathered wake on the water and a curl of white at the bow.
  for (var c = 0; c < chunkList.length; c++) {
    var ch = chunkList[c];
    var dzc = ch.z0 + CHUNK * 0.5 - cam.z;
    if (dzc < -900 || dzc > 3200) {
      continue;
    }
    for (var b = 0; b < ch.boats.length; b++) {
      var B = ch.boats[b];
      if (!B.on || B.speed <= 0) {
        continue;
      }
      var hx = Math.sin(B.heading);
      var hz = Math.cos(B.heading);
      var len = 30 + B.speed * 9;
      strip(B.cx - hx * 6 - cam.x, 0.25 - cam.y, B.cz - hz * 6 - cam.z, -hx * len, 0, -hz * len,
        2.2, 9 + B.speed, 3, 246, 250, 252, 0.7, true);
      strip(B.cx + hx * 7 - cam.x, 0.3 - cam.y, B.cz + hz * 7 - cam.z, -hx * 12, 0, -hz * 12,
        0.8, 3.2, 3, 255, 255, 255, 0.55, true);
    }
    // Ships: a long pale wake fanning out astern.
    for (var sw = 0; sw < ch.ships.length; sw++) {
      var SW = ch.ships[sw];
      if (SW.on && ch.visible !== false) {
        strip(SW.x - cam.x, 0.3 - cam.y, SW.cz - SW.dir * 70 - cam.z, 0, 0, -SW.dir * 320,
          14, 60, 3, 240, 246, 250, 0.3, true);
      }
    }
    // Lamps: lighthouse beams sweeping, a wheel's lights, the harbour light, brighter at dusk.
    for (var l = 0; l < ch.lamps.length; l++) {
      var L = ch.lamps[l];
      var lx = L.x - cam.x;
      var ly = L.y - cam.y;
      var lz = L.z - cam.z;
      if (!R3.sphereVisible(cam.planes, lx, ly, lz, L.beam ? 420 : 40)) {
        continue;
      }
      var ga = 0.25 + 0.75 * glow;
      fxQuad(lx, ly, lz, L.wheel ? 30 : 9 + 6 * glow, 0, 255, 226, 150, ga * (L.wheel ? 0.5 : 0.9));
      if (L.beam) {
        var ang = t * 0.8 + L.z * 0.001;
        for (var bm = 0; bm < 2; bm++) {
          var ca = Math.cos(ang + bm * Math.PI);
          var sa = Math.sin(ang + bm * Math.PI);
          strip(lx, ly, lz, ca * 420, -6, sa * 420, 2, 34, 3, 255, 236, 190, 0.08 + 0.42 * glow, false);
        }
      }
    }
    // Waterfall mist.
    for (var m = 0; m < ch.spray.length; m++) {
      var M = ch.spray[m];
      if (Math.abs(M.z - cam.z) < 3000 && Math.random() < dt * 6) {
        spawn(M.x + (Math.random() - 0.5) * 20, M.y + 2, M.z + (Math.random() - 0.5) * 24,
          -2 - Math.random() * 3, 3 + Math.random() * 3, (Math.random() - 0.5) * 2,
          3.2, 8, 6, 0, 240, 246, 255, 0.4, -0.5);
      }
    }
  }
  // Whales: the splash in, the splash out, and a blow.
  for (var w = 0; w < whales.length; w++) {
    var W = whales[w];
    var u2 = W.t / W.dur;
    if (W.splashed === 0 && u2 > 0.12) {
      W.splashed = 1;
      splash(W.cx, W.cz, 1);
    } else if (W.splashed === 1 && u2 > 0.86) {
      W.splashed = 2;
      splash(W.cx, W.cz, 1.5);
    }
    if (u2 > 1 && W.spout === 0 && W.t > W.dur + 1.2) {
      W.spout = 1;
      for (var sp2 = 0; sp2 < 8; sp2++) {
        spawn(W.x + Math.sin(W.heading) * 16, 1, W.z + Math.cos(W.heading) * 16,
          (Math.random() - 0.5) * 2, 9 + Math.random() * 5, (Math.random() - 0.5) * 2,
          1.8, 2.5, 2.5, 0, 236, 242, 248, 0.6, 5);
      }
    }
  }
  // Glows round the ghost and the leader, so they read as what they are at any distance.
  if (ghostPos.on) {
    fxQuad(ghostPos.x - cam.x, ghostPos.y - cam.y, ghostPos.z - cam.z, 7, 0, 170, 200, 255, 0.45);
    fxQuad(ghostPos.x - cam.x, ghostPos.y - cam.y, ghostPos.z - cam.z, 5, 2, 200, 220, 255, 0.35);
  }
  if (leaderPos.on) {
    fxQuad(leaderPos.x - cam.x, leaderPos.y - cam.y, leaderPos.z - cam.z, 8, 0, 255, 190, 80, 0.4);
  }
  // Rain in a front: soft and thin, or a drop near the lens reads as a flying shard of glass.
  var storm = fronts.strength * (1 - 0.35 * fronts.push);
  if (storm > 0.12) {
    streaks(t, Math.round(98 * storm), 0.30 * smooth01((storm - 0.12) * 3), 205, 214, 228, 34, 0.17);
  }
  // Rising air: slow spirals of warm motes standing on the cliffs, so the bird flies past them. (They were tall
  // thin threads that kept pace with the bird, and against a detailed sky they read as wires.)
  var liftShow = Math.max(lifting.strength, !state.hovering && lifting.nextIn < 900 ? 0.3 * (1 - lifting.nextIn / 900) : 0);
  if (liftShow > 0.02) {
    var first = Math.floor(bird.z / LIFT_GAP);
    for (var lc = 1; lc < 7; lc++) {
      var cz0 = (first + lc) * LIFT_GAP;
      var turn = (first + lc) * 2.4;
      var cx0 = shoreX(cz0) + 34 + 22 * Math.sin(turn);
      var cy0 = Math.max(0, heightAt(cx0, cz0));
      for (var lw = 0; lw < 10; lw++) {
        var fr = (t * (0.06 + lifting.rate * 0.012) + lw / 10 + turn) % 1;
        var la = turn + fr * 9 + lw * 0.7;
        var lr = 9 + 20 * fr;
        var mx = cx0 + Math.cos(la) * lr - cam.x;
        var my = cy0 + 6 + fr * 170 - cam.y;
        var mz = cz0 + Math.sin(la) * lr - cam.z;
        var md = Math.sqrt(mx * mx + my * my + mz * mz);
        var ma = liftShow * Math.sin(Math.PI * fr) * smooth01((md - 25) / 45);
        var ms = Math.max(0.8, md * 0.0052);   // far ones keep a few pixels, or they vanish at half resolution
        ma *= 1 - 0.75 * smooth01((md - 500) / 700);
        if (ma > 0.02) {
          fxQuad(mx, my, mz, ms * 3.2, 0, 255, 200, 110, ma * 0.42);
          fxQuad(mx, my, mz, ms, 0, 255, 247, 218, ma);
        }
      }
    }
  }
  frameStats.fx = mb.nv / 3;
}

function splash(x, z, k) {
  for (var i = 0; i < 16; i++) {
    var a = Math.random() * Math.PI * 2;
    var s = 3 + Math.random() * 7;
    spawn(x + Math.cos(a) * 3, 1, z + Math.sin(a) * 3, Math.cos(a) * s, 8 + Math.random() * 10 * k,
      Math.sin(a) * s, 1.6, 2.2 * k, 2.4, 0, 244, 248, 252, 0.8, 14);
  }
  spawn(x, 0.4, z, 0, 0, 0, 2.4, 6 * k, 9, 2, 250, 252, 255, 0.5, 0);
}

/** A dolphin's small splash: a handful of drops, not a whale's. */
function droplets(x, z) {
  for (var i = 0; i < 5; i++) {
    var a = Math.random() * Math.PI * 2;
    var s = 1.5 + Math.random() * 2.5;
    spawn(x + Math.cos(a), 0.6, z + Math.sin(a), Math.cos(a) * s, 3 + Math.random() * 4, Math.sin(a) * s,
      0.9, 0.7, 1.4, 0, 244, 248, 252, 0.7, 12);
  }
}

/** Streaks in a tube round the line of flight, rushing toward the camera. */
function streaks(t, n, alpha, r, g, b, radius, width) {
  if (n <= 0) {
    return;
  }
  var F = bird.F;
  var S = bird.Sh;
  var len = Math.max(4, state.airspeed * 0.06);
  var depth = 170;
  for (var i = 0; i < n; i++) {
    var h1 = hash2(i, 11);
    var h2 = hash2(i, 29);
    var ang = h1 * Math.PI * 2;
    var rad = 9 + h2 * radius;
    var along = depth - ((t * (state.airspeed + 20) + hash2(i, 7) * depth) % depth) - 12;
    var ox = Math.cos(ang) * rad;
    var oy = Math.sin(ang) * rad * 0.7;
    var x = cam.x + F[0] * along + S[0] * ox;
    var y = cam.y + F[1] * along + oy;
    var z = cam.z + F[2] * along + S[2] * ox;
    var fade = clamp((depth - 12 - along) / 40, 0, 1) * clamp((along - 16) / 30, 0, 1);
    strip(x - cam.x, y - cam.y, z - cam.z, -F[0] * len, -F[1] * len - 3.5, -F[2] * len, width * 0.5, width,
      1, r, g, b, alpha * fade, false);
  }
}

/* ---------------- clouds you can fly into ---------------- */

function stepClouds(dt) {
  var inside = 0;
  for (var i = 0; i < chunkList.length; i++) {
    var ch = chunkList[i];
    if (Math.abs(ch.z0 + CHUNK * 0.5 - cam.z) > 1200) {
      continue;
    }
    for (var c = 0; c < ch.clouds.length; c++) {
      var L = ch.clouds[c];
      for (var k = 0; k < L.length; k += 4) {
        var dx = cam.x - L[k];
        var dy = (cam.y - L[k + 1]) * 1.3;
        var dz = cam.z - L[k + 2];
        var r = L[k + 3];
        var d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d < r * 1.15) {
          inside = Math.max(inside, clamp((r * 1.15 - d) / (r * 0.4), 0, 1));
        }
      }
    }
  }
  state.cloud += (inside - state.cloud) * Math.min(1, dt * (inside > state.cloud ? 4 : 2));
  if (state.cloud < 0.003) {
    state.cloud = 0;
  }
}

/* ---------------- landmark labels ---------------- */

var LABELS = 4;
var labelEls = [];
var labelShown = [];
var labPos = { x: 0, y: 0, z: 0 };
var labCands = [];

function initLabels() {
  var host = el('labels');
  for (var i = 0; i < LABELS; i++) {
    var d = document.createElement('div');
    d.className = 'lbl';
    d.style.opacity = '0';
    host.appendChild(d);
    labelEls.push(d);
    labelShown.push({ text: '', x: -1, y: -1, o: -1 });
  }
}

function updateLabels() {
  labCands.length = 0;
  var lapZ = state.along - modRoute(state.along);
  for (var lap = 0; lap < 2; lap++) {
    for (var i = 0; i < LANDMARKS.length; i++) {
      var L = LANDMARKS[i];
      var z = lapZ + lap * ROUTE_LENGTH + L.z;
      var ahead = z - cam.z;
      if (ahead > -300 && ahead < 7500) {
        labCands.push(L, z);
      }
    }
  }
  var W = window.innerWidth;
  var H = window.innerHeight;
  var vp = cam.vp;
  var used = 0;
  for (var c = 0; c < labCands.length && used < LABELS; c += 2) {
    var Lm = labCands[c];
    var zz = labCands[c + 1];
    landmarkPos(Lm, zz - Lm.z, labPos);
    var px = labPos.x - cam.x;
    var py = Math.max(0, heightAt(labPos.x, labPos.z)) + 48 - cam.y;
    var pz = labPos.z - cam.z;
    var cw = vp[3] * px + vp[7] * py + vp[11] * pz + vp[15];
    if (cw < 1) {
      continue;
    }
    var cx = (vp[0] * px + vp[4] * py + vp[8] * pz + vp[12]) / cw;
    var cy = (vp[1] * px + vp[5] * py + vp[9] * pz + vp[13]) / cw;
    if (cx < -1.1 || cx > 1.1 || cy < -1.1 || cy > 1.1) {
      continue;
    }
    var dist = Math.sqrt(px * px + pz * pz);
    var o = clamp((7300 - dist) / 1500, 0, 1) * clamp((dist - 180) / 300, 0, 1)
      * (1 - Math.max(state.fog, state.cloud));
    var sx = Math.round((cx * 0.5 + 0.5) * W);
    var sy = Math.round((0.5 - cy * 0.5) * H);
    var e = labelEls[used];
    var s = labelShown[used];
    var text = Lm.name.toUpperCase() + '  ·  ' + (dist >= 1000 ? (dist / 1000).toFixed(1) + ' km' : Math.round(dist / 10) * 10 + ' m');
    if (s.text !== text) {
      s.text = text;
      e.textContent = text;
    }
    if (s.x !== sx || s.y !== sy) {
      s.x = sx;
      s.y = sy;
      e.style.transform = 'translate3d(' + sx + 'px,' + sy + 'px,0)';
      e.style.webkitTransform = e.style.transform;
    }
    var oq = Math.round(o * 20) / 20;
    if (s.o !== oq) {
      s.o = oq;
      e.style.opacity = String(oq);
    }
    used++;
  }
  for (var u = used; u < LABELS; u++) {
    if (labelShown[u].o !== 0) {
      labelShown[u].o = 0;
      labelEls[u].style.opacity = '0';
    }
  }
}

/* ---------------- the HUD ---------------- */

var climbShown = { top: -1, height: -1, cls: '' };

function updateHud(fresh) {
  setText('alt', String(Math.round(state.agl)));
  setText('spd', String(Math.round(state.airspeed * 3.6)));
  var fill = el('climbFill');
  var frac = clamp(state.climb / 5, -1, 1);
  var half = 130;
  var top;
  var height;
  var cls;
  if (frac >= 0) {
    top = Math.round(half - frac * half);
    height = half - top;
    cls = lifting.strength > 0.05 ? 'lift' : 'up';
  } else {
    top = half;
    height = Math.round(-frac * half);
    cls = 'down';
  }
  if (top !== climbShown.top) {
    climbShown.top = top;
    fill.style.top = top + 'px';
  }
  if (height !== climbShown.height) {
    climbShown.height = height;
    fill.style.height = height + 'px';
  }
  if (cls !== climbShown.cls) {
    climbShown.cls = cls;
    fill.className = cls;
  }
  var level = Math.round(Math.max(40, state.typicalWatts) * LEVEL_SHARE);
  var leg = LEGS[Math.max(0, legNav.idx)] || LEGS[0];
  var m = modRoute(state.along);
  if (state.hovering) {
    var left = TAKEOFF_STROKES - Math.max(0, state.strokes - state.strokesAtStart);
    setText('landmark', 'Hovering over ' + REGIONS[regionAt(state.along)].name + ' — row to take off');
    setText('hint', state.started ? left + (left === 1 ? ' stroke' : ' strokes') + ' to take off' : 'Waiting for the rower');
  } else {
    var remain = Math.max(0, leg.start + leg.length - m);
    setText('landmark', fresh ? leg.to.name + ' — ' + (remain / 1000).toFixed(1) + ' km ahead' : 'Resting — gliding down');
    setText('hint', !fresh ? 'Take a stroke to climb again.'
      : state.ditched ? 'Skimming the water — ' + level + ' W holds your height, more climbs'
        : state.smoothWatts < level ? 'Sinking — ' + level + ' W holds you level' : '');
  }
  var pct = ((m / ROUTE_LENGTH) * 100).toFixed(2) + '%';
  if (pct !== shownText.__progress) {
    shownText.__progress = pct;
    el('progressFill').style.width = pct;
  }
  setText('trip', 'Trip: ' + (state.along / 1000).toFixed(0) + ' km of ' + (ROUTE_LENGTH / 1000).toFixed(0)
    + ' km · lap ' + (Math.floor(state.along / ROUTE_LENGTH) + 1));
}

/* ---------------- keeping it smooth: resolution follows the measured frame time ---------------- */

var perf = { hist: new Uint32Array(101), frames: 0, jank: 0, workHist: new Uint32Array(41), since: 0,
  reportAt: 0, firstReport: true };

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
  // Device pixels are ignored on purpose (the cap is 1): the tablet is the bottleneck, not the eye.
  var w = Math.max(64, Math.round(Math.max(1, window.innerWidth) * quality.out));
  var h = Math.max(64, Math.round(Math.max(1, window.innerHeight) * quality.out));
  if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
  }
}

function notePerf(dtMs, workMs, now) {
  if (!state.started || splashShown || dtMs > 250) {
    return;
  }
  perf.frames++;
  perf.hist[Math.min(100, Math.round(dtMs))]++;
  perf.workHist[Math.min(40, Math.round(workMs))]++;
  if (dtMs > 25) {
    perf.jank++;
  }
  if (now > perf.reportAt && perf.frames > 300) {
    reportPerf();
    perf.reportAt = now + (perf.firstReport ? 120000 : 300000);
    perf.firstReport = false;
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

function perfLine() {
  var n = Math.max(1, perf.frames);
  return 'frames=' + perf.frames + ' p50=' + pctOf(perf.hist, n, 0.5) + 'ms p90=' + pctOf(perf.hist, n, 0.9)
    + 'ms jank=' + Math.round((perf.jank / n) * 100) + '% js50=' + pctOf(perf.workHist, n, 0.5)
    + 'ms js90=' + pctOf(perf.workHist, n, 0.9) + 'ms scale=' + quality.scale.toFixed(2)
    + ' level=' + quality.level + ' lod=' + lodBias + ' draws=' + frameStats.draws + ' tris=' + Math.round(frameStats.tris)
    + ' chunks=' + frameStats.chunks + ' built=' + buildStats.built + ' buildms='
    + Math.round(buildStats.ms / Math.max(1, buildStats.built)) + ' at=' + Math.round(state.along / 1000) + 'km';
}

function reportPerf() {
  if (perf.frames > 0) {
    report('perf', perfLine());
  }
  perf.hist = new Uint32Array(101);
  perf.workHist = new Uint32Array(41);
  perf.frames = 0;
  perf.jank = 0;
}

/* ---------------- the frame ---------------- */

var lastFrame = 0;
var lastSave = 0;
var lastLabels = 0;
var splashShown = true;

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
  var dtMs = lastFrame ? now - lastFrame : 16.7;
  lastFrame = now;
  var dt = Math.min(0.1, dtMs / 1000);
  var t0 = performance.now();
  seconds += dt;
  if (seconds > 1e6) {
    seconds = 0;
  }
  var fresh = Date.now() - state.lastData < 3000;
  state.fresh = fresh;

  stepFlight(dt, now, fresh);
  stepWings(dt, fresh);
  updateFog(dt, fresh);
  updateFlock(dt, fresh);
  updatePostcards(now);
  updateGhost();
  updateLegs(dt);
  updateMigration(dt);
  updatePhoto();
  updatePassportPage();
  updatePlace();
  stepWhales(dt);
  stepCamera(dt, now);
  planChunks(cam.z, bird.z);
  stepClouds(dt);
  stepLight();

  SkySea.step(cam, light, seconds);

  var ready = nearReady(bird.z, 3000);
  var budget = (!ready || splashShown) ? BOOT_BUILD_MS : BUILD_MS;
  pumpBuild(budget);
  if (!worldReady && nearReady(bird.z, 5000)) {
    worldReady = true;
    report('world-ready', 'chunks=' + buildStats.built + ' ms=' + Math.round(buildStats.ms)
      + ' at=' + Math.round(state.along) + ' ' + R3.info.renderer);
  }
  updateSplash();

  drawActors(seconds);
  stepFx(dt, seconds);
  var work = performance.now() - t0;
  fitCanvas();
  render();
  if (pc.pending) {
    capturePostcard(canvas);
  }
  if (photo.pending) {
    capturePhoto(canvas);
  }
  if (now - lastLabels > 33) {
    lastLabels = now;
    updateLabels();
  }
  updateHud(fresh);
  updateBanner();
  adaptQuality(dtMs, now);
  notePerf(dtMs, work, now);
  CoastProbe.tick(dtMs, now, performance.now() - t0);
  if (now - lastSave > 10000) {
    lastSave = now;
    saveTrip();
  }
}

function updateSplash() {
  if (!splashShown) {
    return;
  }
  if (!worldReady) {
    var want = 0;
    var have = 0;
    var ib = Math.floor(bird.z / CHUNK);
    for (var i = ib - 1; i <= ib + 5; i++) {
      want++;
      if (chunks[i] && chunks[i].ready) {
        have++;
      }
    }
    setText('splashState', 'Building the coast… ' + Math.round((100 * have) / want) + '%');
    return;
  }
  setText('splashState', 'Take three strokes to take off.');
  if (state.started) {
    splashShown = false;
    el('splash').className = 'hidden';
  }
}

/* ---------------- the feed from the activity ---------------- */

window.wakeFeed = function (d) {
  state.watts = Number(d.w) || 0;
  state.spm = Number(d.r) || 0;
  state.boatSpeed = Number(d.s) || 0;
  state.clock = Number(d.t) || 0;
  state.drive = clamp(Number(d.d) || 0, 0, 1);
  if (Number(d.p) > 0) {
    state.typicalWatts = Number(d.p);
  }
  if (Number(d.q) > 0) {
    state.typicalSpeed = Number(d.q);
  }
  if (Number(d.h) > 0) {
    state.highWatts = Number(d.h);
  }
  var strokes = Number(d.k) || 0;
  if (state.strokesAtStart < 0) {
    state.strokesAtStart = strokes;
    race.clockAtStart = state.clock;
  }
  if (state.strokes >= 0 && strokes > state.strokes) {
    state.bob = 4;
  }
  if (state.hovering && strokes - state.strokesAtStart >= TAKEOFF_STROKES) {
    state.hovering = false;
    showToast('AWAY DOWN THE COAST');
  }
  state.strokes = strokes;
  state.lastData = Date.now();
  state.started = true;
};

// The activity calls this on the way out, so a trip is never lost by leaving the screen.
window.wakeSave = function () {
  saveTrip();
  saveGhost();
  saveLift();
  saveFlightRecords();
  reportPerf();
};

/* For the test harness and for poking at it over DevTools. Nothing in the app calls these. */
window.wakeDebug = {
  jump: function (km) {
    state.along = km * 1000;
    state.ground = Math.max(0, heightAt(pathX(state.along), state.along));
    pc.prevAlong = -1;
    photo.prevAlong = -1;
    legNav.idx = -1;
  },
  agl: function (m) {
    state.agl = m;
  },
  ready: function (metres) {
    return nearReady(bird.z, metres || 6000);
  },
  stats: function () {
    return perfLine() + ' actors=' + Math.round(frameStats.actors) + ' fx=' + Math.round(frameStats.fx)
      + ' w=' + canvas.width + ' h=' + canvas.height + ' renderer=' + R3.info.renderer
      + ' depth=' + R3.info.depthBits;
  },
  frame: function () {
    return { draws: frameStats.draws, tris: Math.round(frameStats.tris), chunks: frameStats.chunks,
      actors: Math.round(frameStats.actors), fx: Math.round(frameStats.fx), scale: quality.scale,
      built: buildStats.built, buildMs: Math.round(buildStats.ms),
      maxStepMs: Math.round(buildStats.maxStep * 10) / 10 };
  },
  quality: function (s) {
    quality.fixed = true;
    quality.scale = s;
    quality.smooth = true;
    quality.out = Math.min(1, Math.max(0.8, s));
    lodBias = 1;
    sizeCanvas();
  },
  state: state
};

/* ---------------- boot ---------------- */

function boot() {
  canvas = el('gl');
  canvas.addEventListener('webglcontextlost', function (ev) {
    ev.preventDefault();
    report('context-lost', 'at=' + Math.round(state.along));
  }, false);
  canvas.addEventListener('webglcontextrestored', function () {
    // Every buffer died with the context: rebuild the renderer and the coast from scratch.
    try {
      R3.init(canvas);
      gl = R3.gl;
      actorBuf = new R3.DynBuffer(12000);
      fxBuf = new R3.DynBuffer(9000);
      Picture.init(canvas);
      Bird.init();
      chunks = {};
      chunkList.length = 0;
      building = null;
      report('context-restored', R3.info.renderer);
    } catch (e) {
      report('context-restore-failed', e && e.message);
    }
  }, false);
  if (!R3.init(canvas)) {
    throw new Error(R3.info.error || 'no WebGL');
  }
  gl = R3.gl;
  actorBuf = new R3.DynBuffer(12000);
  fxBuf = new R3.DynBuffer(9000);
  Picture.init(canvas);
  Bird.init();
  loadLevel();
  fitCanvas();
  window.addEventListener('resize', sizeCanvas);
  initGame();
  initLabels();
  perf.reportAt = performance.now() + 60000;
  // Bird and camera start in place, so the first frame is already the right view.
  state.ground = Math.max(0, heightAt(pathX(state.along), state.along));
  stepFlight(0, 0, false);
  cam.x = bird.x;
  cam.y = bird.y + 3;
  cam.z = bird.z - 13;
  var track = el('progressTrack');
  for (var t = 0; t < LANDMARKS.length; t++) {
    var tick = document.createElement('div');
    tick.className = 'tick';
    tick.style.left = ((LANDMARKS[t].z / ROUTE_LENGTH) * 100) + '%';
    track.appendChild(tick);
  }
  el('reset').addEventListener('click', function (ev) {
    ev.preventDefault();
    state.along = 0;
    state.ground = 0;
    pc.prevAlong = -1;
    photo.prevAlong = -1;
    legNav.idx = -1;
    saveTrip();
  });
  report('engine', 'own-world chrome=' + (window.__WAKE_CHROME__ || '?') + ' gl=' + R3.info.renderer
    + ' vendor=' + R3.info.vendor + ' depth=' + R3.info.depthBits + ' maxTex=' + R3.info.maxTex
    + ' css=' + window.innerWidth + 'x' + window.innerHeight + ' dpr=' + (window.devicePixelRatio || 1));
}

try {
  boot();
  if (bridge && bridge.ready) {
    try {
      bridge.ready();
    } catch (e) { /* the feed just will not start; the splash says so */ }
  }
  window.requestAnimationFrame(frame);
} catch (e) {
  failed = true;
  var msg = (e && e.message) || String(e);
  var st = document.getElementById('splashState');
  if (st) {
    st.textContent = 'Coast Flight could not start: ' + msg;
  }
  report('boot-failed', msg + ' gl=' + (R3.info ? R3.info.renderer : '?'));
}
