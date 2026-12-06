'use strict';

/**
 * Coast Flight's games: the flock, ridge lift, fog banks, postcards, the ghost, legs, the passport,
 * migration, weather fronts and photo challenges. Ported from the Cesium page (3.20 - 3.25) with
 * the same rules and the same saved data, re-placed on WAKE's own coast and retuned for a world
 * flown lower: the ceiling is 380 m (it was 700) because a low-poly coast reads best close up.
 *
 * Everything here is logic and HUD. The 3D drawing of the flock, the ghost and the leader is in
 * fly.js, which reads the positions this file keeps. Loaded after world.js, before fly.js.
 * Chrome 70: ES2017 at most, no optional chaining, no `??`.
 */

/* ---------------- bridge and page helpers ---------------- */

var bridge = window.WakeNative || null;

function report(stage, detail) {
  if (bridge && bridge.report) {
    try {
      bridge.report(stage, String(detail));
    } catch (e) { /* the flight matters more than the telemetry */ }
  }
}

function el(id) {
  return document.getElementById(id);
}

/* Text writes only when the text changes: the HUD is rewritten every frame otherwise. */
var shownText = {};
function setText(id, text) {
  if (shownText[id] !== text) {
    shownText[id] = text;
    var e = el(id);
    if (e) {
      e.textContent = text;
    }
  }
}

function setClass(id, cls) {
  if (shownText['__c' + id] !== cls) {
    shownText['__c' + id] = cls;
    el(id).className = cls;
  }
}

var toastUntil = 0;
function showToast(text, ms) {
  el('toast').textContent = text;
  el('toast').className = 'overlay';
  toastUntil = Date.now() + (ms || 2600);
}

function ease(x) {
  x = clamp(x, 0, 1);
  return x * x * (3 - 2 * x);
}

function modRoute(m) {
  return ((m % ROUTE_LENGTH) + ROUTE_LENGTH) % ROUTE_LENGTH;
}

function fmtClock(seconds) {
  if (!isFinite(seconds) || seconds < 0 || seconds > 5999) {
    return '—';
  }
  var total = Math.round(seconds);
  var s = total % 60;
  return Math.floor(total / 60) + ':' + (s < 10 ? '0' + s : s);
}

function starText(n) {
  var out = '';
  for (var i = 0; i < 3; i++) {
    out += i < n ? '★' : '☆';
  }
  return out;
}

/* ---------------- the flight model's numbers ----------------

   Height is above the ground or sea under the bird. Level flight is 60% of the rower's own
   typical power (from the profile, fed as `p`); more climbs, less sinks. The band is lower than
   the Cesium page's because this coast is built to be seen from 30-400 m, not from a kilometre.

   Airspeed (3.29): the rower's typical boat speed flies at ~245 km/h, and airspeed goes
   with the cube of boat speed over that - which is to say with power, since P ~ v^3 - so a hard
   surge (205 W, 4.19 m/s, against 129 W and 3.85) reaches the 320 km/h cap. The boat speed is the coasted
   needle, smoothed over a stroke so the number does not pump with every catch. The Cesium page
   flew 24 + 22 v m/s, 390 km/h at a solid row with bonuses past 450: too fast to see a coast this
   close up. 245 is what the rower settled on before that. */
var TAKEOFF_STROKES = 3;
var MIN_AGL = 22;
var MAX_AGL = 380;
var START_AGL = 95;
var CLIMB_SCALE = 12;        // m/s of climb per typical-watts above level flight
var CLIMB_MAX = 5;
var SINK_MAX = 8;
var LEVEL_SHARE = 0.6;
var GLIDE_AIRSPEED = 20;      // m/s with the boat stopped (72 km/h)
// 72 m/s is 259 km/h at exactly the typical speed. The coasted needle averages ~4% under the
// monitor's figure over a stroke, so a typical row flies at 230-255.
var TYPICAL_AIRSPEED = 72;
var AIRSPEED_MAX = 89;        // a hard surge, or every bonus stacked, tops out at 320 km/h

function typicalBoat() {
  return Math.max(2.2, state.typicalSpeed);
}

/** Airspeed in m/s for a (smoothed, coasted) boat speed. */
function airspeedFor(boat) {
  var k = Math.max(0, boat) / typicalBoat();
  return Math.max(GLIDE_AIRSPEED, TYPICAL_AIRSPEED * k * k * k);
}

/** The boat speed that flies at `air` m/s: the inverse, for the leader's split. */
function boatFor(air) {
  return typicalBoat() * Math.pow(Math.max(0, air) / TYPICAL_AIRSPEED, 1 / 3);
}

var state = {
  watts: 0,
  spm: 0,
  boatSpeed: 0,
  clock: 0,
  drive: 0,
  strokes: -1,
  strokesAtStart: -1,
  along: 0,
  agl: START_AGL,
  y: START_AGL,
  ground: 0,
  airspeed: 0,
  smoothBoat: 0,
  climb: 0,
  hovering: true,
  started: false,
  lastData: 0,
  typicalWatts: 129,
  typicalSpeed: 3.85,
  highWatts: 205,
  smoothWatts: 0,
  fog: 0,
  cloud: 0,
  bank: 0,
  weavePhase: 0,
  weaveOffset: 0,
  bob: 0,
  driveShown: 0,
  wingPhase: 0,
  x: 0,
  ditched: false
};

function loadTrip() {
  if (!bridge || !bridge.trip) {
    return 0;
  }
  try {
    var v = Number(bridge.trip());
    return isFinite(v) && v > 0 ? v : 0;
  } catch (e) {
    return 0;
  }
}

function saveTrip() {
  if (!bridge || !bridge.saveTrip) {
    return;
  }
  try {
    bridge.saveTrip(Math.round(state.along));
  } catch (e) { /* progress is a nicety, not worth failing the frame over */ }
}

/* ---- 1. the flock ----

   Birds join while you row solidly and drop back when you ease off; every bird holding its place
   is +1.5% airspeed. They fly a V behind and beside you, in your own frame (x right, y up, z
   forward, metres), arriving from behind the camera and dropping back to it. */

var FLOCK_MAX = 6;
var FLOCK_DRAFT = 0.015;
var FLOCK_JOIN_SHARE = 0.8;
var FLOCK_JOIN_S = 3;
var FLOCK_LEAVE_S = 4;
var FLOCK_FOG_LEAVE_S = 1.2;
// Spread for the hero at 1.8x: the first pair clears its wingtips by a metre and a half.
var FLOCK_SLOTS = [
  [-7.5, 1.2, 5.0], [7.5, 1.2, 5.0], [-13.0, 2.2, 9.0], [13.0, 2.2, 9.0], [-18.5, 3.2, 13.0], [18.5, 3.2, 13.0]
];
var FLOCK_ENTRY = [0, 9, -24];

var flock = { birds: [], want: 0, inSlot: 0, timer: 0, fullToasted: false };

function initFlock() {
  for (var i = 0; i < FLOCK_MAX; i++) {
    flock.birds.push({ pres: 0, phase: i * 1.3 });
  }
}

function updateFlock(dt, fresh) {
  var typical = Math.max(40, state.typicalWatts);
  var flying = !state.hovering;
  var strong = flying && fresh && state.smoothWatts >= typical * FLOCK_JOIN_SHARE && state.fog < 0.3;
  var weak = flying && (!fresh || state.smoothWatts < typical * LEVEL_SHARE);
  // Easing off to drop into a postcard's height window is the point of the approach, not a lapse.
  if (weak && fresh && pc.next && pc.nextIn < POSTCARD_APPROACH && state.agl > pc.next.hi) {
    weak = false;
  }
  var fogged = state.fog > 0.5;
  var before = flock.want;
  if (fogged || weak) {
    flock.timer += dt;
    var every = fogged ? FLOCK_FOG_LEAVE_S : FLOCK_LEAVE_S;
    if (flock.timer >= every && flock.want > 0) {
      flock.timer = 0;
      flock.want--;
    }
  } else if (strong) {
    flock.timer += dt;
    if (flock.timer >= FLOCK_JOIN_S && flock.want < FLOCK_MAX) {
      flock.timer = 0;
      flock.want++;
    }
  } else {
    flock.timer = 0;
  }
  if (flock.want < before && before === FLOCK_MAX) {
    showToast(fogged ? 'THE FLOCK IS SCATTERING IN THE FOG' : 'A BIRD DROPS BACK — PULL TO KEEP THEM');
  }
  if (flock.want === FLOCK_MAX && !flock.fullToasted) {
    flock.fullToasted = true;
    showToast('FULL FLOCK — +' + Math.round(FLOCK_MAX * FLOCK_DRAFT * 100) + '% DRAFT');
  } else if (flock.want < FLOCK_MAX - 1) {
    flock.fullToasted = false;
  }
  var beat = state.hovering ? 0 : state.driveShown;
  var inSlot = 0;
  for (var i = 0; i < flock.birds.length; i++) {
    var b = flock.birds[i];
    var target = i < flock.want ? 1 : 0;
    b.pres += (target - b.pres) * Math.min(1, dt / (target > b.pres ? 1.4 : 2.0));
    if (b.pres > 0.9) {
      inSlot++;
    }
    // Each bird beats a little out of step with you, which is what makes it read as a flock.
    b.phase += dt * Math.PI * 2 * (0.5 + 1.9 * beat) * (0.94 + 0.03 * i);
  }
  flock.inSlot = inSlot;
}

/* ---- 2. ridge lift over the cliffs ----

   Wind off the sea rides up the sea cliffs. Stretches of high cliff coast (the regions marked
   `lift`) are broken into columns 1.4 km long that you can see coming. */

var UPDRAFT_HALF = 700;
var UPDRAFT_SPACING = 3500;
var LIFT_FREE = 1.0;
var LIFT_PULL = 3.5;
var LIFT_CEILING = 200;      // lift can carry you this far above the 380 m ceiling - into the clouds
var ALOFT_SETTLE = 2.0;
var ALOFT_BONUS = 0.15;
var UPDRAFTS = [];

function aloft() {
  return clamp((state.agl - MAX_AGL) / LIFT_CEILING, 0, 1);
}

function buildUpdrafts() {
  var PI_LIFT = PNUM.indexOf('lift');
  var PI_CLIFF = PNUM.indexOf('cliffH');
  var runStart = -1;
  for (var z = 0; z <= ROUTE_LENGTH; z += 250) {
    var on = z < ROUTE_LENGTH && z > 9000 && param1(z, PI_LIFT) > 0.5 && param1(z, PI_CLIFF) > 45;
    if (on && runStart < 0) {
      runStart = z;
    } else if (!on && runStart >= 0) {
      var name = REGIONS[regionAt((runStart + z) / 2)].name;
      if (z - runStart < UPDRAFT_HALF * 2 + 200) {
        var mid = (runStart + z) / 2;
        UPDRAFTS.push({ start: mid - UPDRAFT_HALF, end: mid + UPDRAFT_HALF, name: name });
      } else {
        for (var m = runStart + UPDRAFT_HALF; m <= z - UPDRAFT_HALF; m += UPDRAFT_SPACING) {
          UPDRAFTS.push({ start: m - UPDRAFT_HALF, end: m + UPDRAFT_HALF, name: name });
        }
      }
      runStart = -1;
    }
  }
}

var lifting = { strength: 0, rate: 0, gained: 0, inside: null, next: null, nextIn: Infinity,
  colGain: 0, quickWatts: 0 };

/** The extra climb (m/s) from ridge lift this frame. Called only while flying. */
function updateLift(dt, typical, watts) {
  lifting.quickWatts += (watts - lifting.quickWatts) * Math.min(1, dt / 1.2);
  var m = modRoute(state.along);
  var inside = null;
  var next = null;
  var nextIn = Infinity;
  for (var i = 0; i < UPDRAFTS.length; i++) {
    var u = UPDRAFTS[i];
    if (m >= u.start && m < u.end) {
      inside = u;
    } else if (u.start > m && u.start - m < nextIn) {
      nextIn = u.start - m;
      next = u;
    }
  }
  if (!next && UPDRAFTS.length > 0) {
    next = UPDRAFTS[0];
    nextIn = UPDRAFTS[0].start + ROUTE_LENGTH - m;
  }
  if (lifting.inside && inside !== lifting.inside) {
    if (lifting.colGain >= 8) {
      showToast('+' + Math.round(lifting.colGain) + ' m OF RIDGE LIFT');
    }
    lifting.colGain = 0;
  }
  lifting.inside = inside;
  lifting.next = next;
  lifting.nextIn = nextIn;
  var target = inside ? clamp(Math.min(m - inside.start, inside.end - m) / 250, 0, 1) : 0;
  lifting.strength += (target - lifting.strength) * Math.min(1, dt * 3);
  var level = typical * LEVEL_SHARE;
  var effort = clamp((lifting.quickWatts - level) / (typical * 0.5), 0, 1);
  lifting.rate = lifting.strength * (LIFT_FREE + LIFT_PULL * effort);
  if (state.agl < MAX_AGL + LIFT_CEILING) {
    lifting.gained += lifting.rate * dt;
    lifting.colGain += lifting.rate * dt;
  }
  return lifting.rate;
}

function saveLift() {
  if (bridge && bridge.saveLift && lifting.gained >= 1) {
    try {
      bridge.saveLift(Math.round(lifting.gained));
    } catch (e) { /* a record is a nicety */ }
  }
}

/* ---- 3. fog banks ----

   The marine layer lies over the sea where world.js puts it (fogTopAt), 150-260 m deep. Rowing at
   typical power holds you above it; ease off for fifteen seconds and you sink into the white. */

var FOG_DRAG = 0.2;
var fogState = { top: 0, inFog: false, aheadIn: Infinity, aheadTop: 0 };

function updateFog(dt, fresh) {
  var top = state.hovering ? 0 : fogTopAt(state.along);
  var inFog = top > 0 && state.y < (fogState.inFog ? top + 8 : top);
  var depth = inFog ? clamp((top - state.y) / 20 + 0.45, 0.3, 1) : 0;
  state.fog += (depth - state.fog) * Math.min(1, dt * (depth > state.fog ? 1.8 : 1.2));
  if (inFog && !fogState.inFog) {
    showToast('INTO THE FOG — PULL TO CLIMB OUT');
  } else if (!inFog && fogState.inFog && fresh) {
    showToast('BROKE OUT OF THE FOG');
  }
  fogState.inFog = inFog;
  fogState.top = top;
  fogState.aheadIn = Infinity;
  if (!inFog && !state.hovering) {
    for (var d = 250; d <= 2000; d += 250) {
      var t = fogTopAt(state.along + d);
      if (t > 0 && state.y < t + 15) {
        fogState.aheadIn = d;
        fogState.aheadTop = t;
        break;
      }
    }
  }
}

/* ---- 4. postcard stops ----

   Three landmarks are postcards: the camera swings round for the picture, graded on your height
   in a window and the flock in the shot. The ids are what WakeNative.saveCard stores. */

var CARD_WINDOWS = { gullgate: [120, 260], higharch: [90, 220], silverfall: [70, 190] };
var POSTCARDS = [];
var POSTCARD_APPROACH = 6800;
var LOOK_IN = 1300;
var LOOK_HOLD = 1500;
var LOOK_OUT = 1300;
var CARD_SHOW_MS = 9000;

var pc = { active: null, t0: 0, captured: false, pending: false, prevAlong: -1, next: null, nextIn: Infinity,
  stars: 0, total: 0, hideAt: 0, alt: 0, look: { x: 0, y: 0, z: 0, w: 0 }, pos: { x: 0, y: 0, z: 0 } };

function initPostcards() {
  for (var i = 0; i < LANDMARKS.length; i++) {
    var L = LANDMARKS[i];
    if (L.card) {
      var w = CARD_WINDOWS[L.card] || [100, 240];
      POSTCARDS.push({ id: L.card, name: L.name, L: L, lo: w[0], hi: w[1], shotAt: L.z - 500 });
    }
  }
  pc.total = storedStars();
  setText('stars', pc.total + '/' + (POSTCARDS.length * 3));
}

/** Stars on this coast's postcards only: the Cesium page's cards (other ids) are not counted. */
function storedStars() {
  if (!bridge || !bridge.cards) {
    return 0;
  }
  var total = 0;
  try {
    var parts = String(bridge.cards() || '').split(',');
    for (var i = 0; i < parts.length; i++) {
      var bits = parts[i].split(':');
      if (CARD_WINDOWS[bits[0]]) {
        var n = Number(bits[1]);
        if (isFinite(n)) {
          total += clamp(n, 0, 3);
        }
      }
    }
  } catch (e) { /* no cards yet */ }
  return total;
}

function updatePostcards(now) {
  if (pc.hideAt && Date.now() > pc.hideAt) {
    pc.hideAt = 0;
    el('postcard').className = 'overlay hidden';
  }
  if (pc.active && now - pc.t0 > LOOK_IN + LOOK_HOLD + LOOK_OUT) {
    pc.active = null;
  }
  pc.next = null;
  pc.nextIn = Infinity;
  if (state.hovering) {
    pc.prevAlong = state.along;
    return;
  }
  var lap = Math.floor(state.along / ROUTE_LENGTH);
  for (var i = 0; i < POSTCARDS.length; i++) {
    var card = POSTCARDS[i];
    var at = lap * ROUTE_LENGTH + card.shotAt;
    if (!pc.active && pc.prevAlong >= 0 && pc.prevAlong < at && state.along >= at) {
      takePostcard(card, now);
    }
    var ahead = at > state.along ? at - state.along : at + ROUTE_LENGTH - state.along;
    if (ahead < pc.nextIn) {
      pc.nextIn = ahead;
      pc.next = card;
    }
  }
  pc.prevAlong = state.along;
}

function takePostcard(card, now) {
  var alt = state.agl;
  var inWindow = alt >= card.lo && alt <= card.hi;
  var stars = 1;
  if (state.fog < 0.5) {
    if (inWindow) {
      stars++;
    }
    if (inWindow && flock.inSlot >= 4) {
      stars++;
    }
  }
  pc.active = card;
  pc.t0 = now;
  pc.captured = false;
  pc.pending = false;
  pc.stars = stars;
  pc.alt = alt;
}

/** Where the camera turns for a postcard, as a world point and a weight, or null. */
function postcardLook(now) {
  if (!pc.active) {
    return null;
  }
  var e = now - pc.t0;
  var w = e < LOOK_IN ? ease(e / LOOK_IN)
    : e < LOOK_IN + LOOK_HOLD ? 1
      : ease(1 - (e - LOOK_IN - LOOK_HOLD) / LOOK_OUT);
  if (e >= LOOK_IN + 300 && !pc.captured && !pc.pending) {
    pc.pending = true;   // taken straight after the next frame is drawn
  }
  var lapZ = state.along - modRoute(state.along);
  landmarkPos(pc.active.L, lapZ, pc.pos);
  pc.look.x = pc.pos.x;
  pc.look.y = pc.pos.y;
  pc.look.z = pc.pos.z;
  pc.look.w = w;
  pc.look.full = true;
  return pc.look;
}

/** Copies the frame just drawn into the postcard. Called by fly.js right after rendering. */
function capturePostcard(src) {
  pc.pending = false;
  pc.captured = true;
  var card = pc.active;
  if (!card) {
    return;
  }
  printFrame(el('pcCanvas'), src, 0);
  var newBest = false;
  if (bridge && bridge.saveCard) {
    try {
      newBest = !!bridge.saveCard(card.id, pc.stars);
    } catch (e) { /* the card still shows */ }
  }
  pc.total = storedStars();
  setText('stars', pc.total + '/' + (POSTCARDS.length * 3));
  el('pcTitle').textContent = 'Greetings from ' + card.name;
  el('pcStars').textContent = starText(pc.stars);
  el('pcLine').textContent = Math.round(pc.alt) + ' m (window ' + card.lo + '–' + card.hi + ' m) · '
    + Math.round(state.airspeed * 3.6) + ' km/h · flock ' + flock.inSlot + '/' + FLOCK_MAX
    + (state.fog >= 0.5 ? ' · lost in the fog' : '')
    + (newBest ? ' · NEW BEST' : '');
  el('postcard').className = 'overlay';
  pc.hideAt = Date.now() + CARD_SHOW_MS;
  stampLandmark(card.L, pc.stars, 'POSTCARD');
}

/** Copy the centre of the WebGL canvas into a 2D one. Same task as the draw, so the buffer is live. */
function printFrame(cv, src, haze) {
  var ctx = cv.getContext('2d');
  try {
    var aspect = cv.width / cv.height;
    var cw = src.width;
    var chh = cw / aspect;
    if (chh > src.height) {
      chh = src.height;
      cw = chh * aspect;
    }
    ctx.drawImage(src, (src.width - cw) / 2, Math.max(0, (src.height - chh) * 0.45), cw, chh,
      0, 0, cv.width, cv.height);
  } catch (e) {
    var sky = ctx.createLinearGradient(0, 0, 0, cv.height);
    sky.addColorStop(0, '#8fb3cf');
    sky.addColorStop(1, '#3f6a86');
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, cv.width, cv.height);
  }
  if (haze > 0.05) {
    ctx.fillStyle = 'rgba(214,224,234,' + clamp(haze, 0, 0.9).toFixed(2) + ')';
    ctx.fillRect(0, 0, cv.width, cv.height);
  }
}

/* ---- 5. the ghost of your last flight ---- */

var GHOST_MIN_SAMPLES = 30;
var GHOST_MAX_SAMPLES = 3600;
var race = { clockAtStart: -1, lastClock: 0, flown: 0, rec: [], recAgl: [], ghost: null, ghostAgl: null,
  gap: 0, sign: 0, lastBehind: '', visible: false, ahead: 0, agl: 0 };

function parseGhost(text) {
  var parts = String(text || '').split(';');
  // v1 ghosts were flown at the Cesium page's ~390 km/h; racing one at 245 would be hopeless.
  if (parts.length !== 3 || parts[0] !== 'v2') {
    return false;
  }
  var flown = parts[1].split(',').map(Number);
  var agl = parts[2].split(',').map(Number);
  if (flown.length < GHOST_MIN_SAMPLES || agl.length !== flown.length) {
    return false;
  }
  for (var i = 0; i < flown.length; i++) {
    if (!isFinite(flown[i]) || !isFinite(agl[i])) {
      return false;
    }
  }
  race.ghost = flown;
  race.ghostAgl = agl;
  return true;
}

function loadGhost() {
  if (!bridge || !bridge.ghost) {
    return;
  }
  try {
    parseGhost(bridge.ghost());
  } catch (e) { /* no ghost this time */ }
}

function saveGhost() {
  if (!bridge || !bridge.saveGhost || race.rec.length < GHOST_MIN_SAMPLES) {
    return;
  }
  try {
    bridge.saveGhost('v2;' + race.rec.join(',') + ';' + race.recAgl.join(','));
  } catch (e) { /* the next session just races the older ghost */ }
}

function restartRace() {
  if (race.rec.length >= GHOST_MIN_SAMPLES) {
    race.ghost = race.rec;
    race.ghostAgl = race.recAgl;
  }
  race.rec = [];
  race.recAgl = [];
  race.flown = 0;
  race.sign = 0;
  race.clockAtStart = state.clock;
}

function raceT() {
  return race.clockAtStart < 0 ? 0 : Math.max(0, state.clock - race.clockAtStart);
}

function ghostAt(series, t) {
  if (t >= series.length - 1) {
    return series[series.length - 1];
  }
  var i = Math.floor(t);
  return series[i] + (series[i + 1] - series[i]) * (t - i);
}

function updateGhost() {
  race.visible = false;
  if (!state.started) {
    return;
  }
  if (state.clock + 1 < race.lastClock) {
    restartRace();
  }
  race.lastClock = state.clock;
  var t = raceT();
  var sec = Math.floor(t);
  while (race.rec.length <= sec && race.rec.length < GHOST_MAX_SAMPLES) {
    race.rec.push(Math.round(race.flown));
    race.recAgl.push(Math.round(state.agl));
  }
  if (!race.ghost) {
    setClass('ghostStat', 'stat off');
    setText('ghostGap', '—');
    setText('ghostCap', 'Ghost next time');
    return;
  }
  var ghostFlown = ghostAt(race.ghost, t);
  var landed = t >= race.ghost.length - 1;
  race.gap = race.flown - ghostFlown;
  setClass('ghostStat', 'stat');
  setText('ghostGap', (race.gap >= 0 ? '+' : '−') + Math.abs(Math.round(race.gap)) + ' m');
  setText('ghostCap', landed ? 'Ghost landed' : 'vs ghost');
  if (!state.hovering && Math.abs(race.gap) > 15) {
    var sign = race.gap > 0 ? 1 : -1;
    if (race.sign !== 0 && sign !== race.sign) {
      showToast(sign > 0 ? 'YOU PASSED YOUR GHOST' : 'YOUR GHOST PASSED YOU');
    }
    race.sign = sign;
  }
  race.ahead = -race.gap;
  race.agl = clamp(ghostAt(race.ghostAgl, t), MIN_AGL, MAX_AGL + LIFT_CEILING);
  race.visible = !state.hovering && race.ahead > -12 && race.ahead < 4000;
  var note = '';
  if (!state.hovering) {
    if (race.ahead > 4000) {
      note = 'Ghost ' + (race.ahead / 1000).toFixed(1) + ' km ahead';
    } else if (race.ahead > 40) {
      note = 'Ghost ' + Math.round(race.ahead) + ' m ahead — catch it';
    } else if (race.ahead < -40) {
      note = 'Ghost ' + Math.round(-race.ahead) + ' m behind ▼';
    }
  }
  if (note !== race.lastBehind) {
    race.lastBehind = note;
    el('ghostBehind').textContent = note;
  }
}

/* ---- 6. legs: every landmark is a destination with an ETA at your pace ----

   Leg k runs from landmark k-1 to landmark k (leg 0 from the start of the coast). Times are
   stored as "l<k>:<seconds>": the letter keeps the Cesium page's numeric leg indices, which
   meant other places, from being read as these. */

var LEGS = [];
var LEG_ETA_SMOOTH = 8;
var legNav = { idx: -1, startClock: 0, clean: false, done: 0, best: {}, air: 0, bar: -1 };

function buildLegs() {
  var prev = 0;
  for (var i = 0; i < LANDMARKS.length; i++) {
    LEGS.push({ start: prev, length: LANDMARKS[i].z - prev, to: LANDMARKS[i] });
    prev = LANDMARKS[i].z;
  }
  LEGS.push({ start: prev, length: ROUTE_LENGTH - prev, to: { name: 'Gull Gate Harbour', z: 0, end: true } });
}

function legIndexAt(m) {
  for (var i = 0; i < LEGS.length; i++) {
    if (m >= LEGS[i].start && m < LEGS[i].start + LEGS[i].length) {
      return i;
    }
  }
  return LEGS.length - 1;
}

function loadLegTimes() {
  if (!bridge || !bridge.legTimes) {
    return;
  }
  try {
    var parts = String(bridge.legTimes() || '').split(',');
    for (var i = 0; i < parts.length; i++) {
      var bits = parts[i].split(':');
      if (!bits[0] || bits[0].charAt(0) !== 'l') {
        continue;
      }
      var k = Number(bits[0].substring(1));
      var v = Number(bits[1]);
      if (isFinite(k) && isFinite(v) && v > 0 && k >= 0 && k < LEGS.length) {
        legNav.best[k] = v;
      }
    }
  } catch (e) { /* no times yet */ }
}

function saveLegTimes() {
  if (!bridge || !bridge.saveLegTimes) {
    return;
  }
  var out = [];
  for (var k in legNav.best) {
    if (Object.prototype.hasOwnProperty.call(legNav.best, k)) {
      out.push('l' + k + ':' + Math.round(legNav.best[k]));
    }
  }
  if (out.length === 0) {
    return;
  }
  try {
    bridge.saveLegTimes(out.join(','));
  } catch (e) { /* the table is a nicety */ }
}

function updateLegs(dt) {
  var m = modRoute(state.along);
  var i = legIndexAt(m);
  if (state.clock + 1 < legNav.startClock) {
    legNav.startClock = state.clock;
    legNav.clean = false;
  }
  if (legNav.idx < 0) {
    legNav.idx = i;
    legNav.startClock = state.clock;
    legNav.clean = m - LEGS[i].start < 200;
  } else if (i !== legNav.idx) {
    if (i === (legNav.idx + 1) % LEGS.length && !state.hovering) {
      arriveAtLeg(legNav.idx);
    }
    legNav.idx = i;
    legNav.startClock = state.clock;
    legNav.clean = m - LEGS[i].start < 200;
  }
  legNav.air += (state.airspeed - legNav.air) * Math.min(1, dt / LEG_ETA_SMOOTH);
  var leg = LEGS[legNav.idx];
  var flown = clamp(m - leg.start, 0, leg.length);
  var remain = Math.max(0, leg.length - flown);
  var eta = legNav.air > 1.5 ? remain / legNav.air : -1;
  var elapsed = Math.max(0, state.clock - legNav.startClock);
  var best = legNav.best[legNav.idx];
  setText('legDest', leg.to.name);
  setText('legLine', (remain / 1000).toFixed(1) + ' km · ETA ' + (eta < 0 ? '—' : fmtClock(eta)));
  setText('legBest', best ? 'best ' + fmtClock(best) : 'no time yet');
  var cls = '';
  if (best && eta >= 0 && legNav.clean && !state.hovering) {
    cls = elapsed + eta < best ? 'ahead' : 'behind';
  }
  setClass('legLine', cls);
  var frac = leg.length > 0 ? flown / leg.length : 0;
  if (Math.abs(frac - legNav.bar) > 0.003) {
    legNav.bar = frac;
    el('legBarFill').style.width = (frac * 100).toFixed(1) + '%';
  }
}

function arriveAtLeg(idx) {
  var secs = state.clock - legNav.startClock;
  var timed = legNav.clean && secs > 20;
  var beat = false;
  if (timed) {
    var old = legNav.best[idx];
    if (!old || secs < old) {
      legNav.best[idx] = secs;
      beat = true;
      saveLegTimes();
    }
  }
  legNav.done++;
  if (bridge && bridge.recordLegs) {
    try {
      bridge.recordLegs(legNav.done);
    } catch (e) { /* a record is a nicety */ }
  }
  var to = LEGS[idx].to;
  showToast((beat ? 'NEW BEST LEG — ' : 'REACHED ') + to.name.toUpperCase()
    + (timed ? ' · ' + fmtClock(secs) : ''));
  if (!to.end) {
    stampLandmark(to, 0, beat ? 'BEST LEG ' + fmtClock(secs) : 'LANDMARK REACHED');
  }
}

/* ---- 7. the passport: one stamp per landmark ---- */

var MONTHS = ['JAN', 'FEB', 'MAR', 'APR', 'MAY', 'JUN', 'JUL', 'AUG', 'SEP', 'OCT', 'NOV', 'DEC'];
var book = { entries: {}, count: 0, stars: 0, lastSlug: '', lastMs: 0 };
var passPage = { shown: false, hideAt: 0 };
var KNOWN_SLUGS = {};

function slugOf(name) {
  var s = String(name).toLowerCase().replace(/[^a-z]/g, '');
  return s.length > 18 ? s.substring(0, 18) : s;
}

function pad2(n) {
  return n < 10 ? '0' + n : String(n);
}

function todayCode() {
  var d = new Date();
  return String(d.getFullYear()) + pad2(d.getMonth() + 1) + pad2(d.getDate());
}

function prettyDay(code) {
  if (!code || code.length !== 8) {
    return 'STAMPED';
  }
  var mo = Number(code.substring(4, 6));
  return Number(code.substring(6, 8)) + ' ' + (MONTHS[mo - 1] || '');
}

/** Only this coast's landmarks can be in the book. The Cesium page's real-place stamps are not. */
function loadPassport() {
  for (var i = 0; i < LANDMARKS.length; i++) {
    KNOWN_SLUGS[slugOf(LANDMARKS[i].name)] = true;
  }
  if (bridge && bridge.passport) {
    try {
      var parts = String(bridge.passport() || '').split(',');
      for (var j = 0; j < parts.length; j++) {
        var bits = parts[j].split(':');
        if (bits[0] && KNOWN_SLUGS[bits[0]] === true) {
          book.entries[bits[0]] = { stars: clamp(Number(bits[1]) || 0, 0, 3), day: bits[2] || '' };
        }
      }
    } catch (e) { /* an empty book is a fine place to start */ }
  }
  countBook();
  showPassportCount();
}

function countBook() {
  book.count = 0;
  book.stars = 0;
  for (var k in book.entries) {
    if (Object.prototype.hasOwnProperty.call(book.entries, k)) {
      book.count++;
      book.stars += book.entries[k].stars;
    }
  }
}

function showPassportCount() {
  setText('passN', book.count + '/' + LANDMARKS.length + ' ★' + book.stars);
}

function stampLandmark(place, stars, note) {
  var slug = slugOf(place.name);
  if (!slug || KNOWN_SLUGS[slug] !== true) {
    return;
  }
  var entry = book.entries[slug];
  var isNew = !entry;
  if (!entry) {
    entry = { stars: 0, day: '' };
    book.entries[slug] = entry;
  }
  if (stars > entry.stars) {
    entry.stars = stars;
  }
  entry.day = todayCode();
  countBook();
  if (bridge && bridge.savePassport) {
    try {
      bridge.savePassport(serializeBook());
    } catch (e) { /* the stamp still shows this flight */ }
  }
  showPassportCount();
  var now = Date.now();
  if (book.lastSlug === slug && now - book.lastMs < 30000) {
    return;
  }
  book.lastSlug = slug;
  book.lastMs = now;
  thumpStamp(place.name, isNew ? 'NEW STAMP' : (note || 'STAMPED'), entry.stars);
}

function serializeBook() {
  var out = [];
  for (var k in book.entries) {
    if (Object.prototype.hasOwnProperty.call(book.entries, k)) {
      out.push(k + ':' + clamp(Math.round(book.entries[k].stars), 0, 3) + ':' + (book.entries[k].day || ''));
    }
  }
  return out.join(',');
}

function thumpStamp(name, sub, stars) {
  var e = el('stamp');
  el('stampName').textContent = String(name).toUpperCase();
  el('stampSub').textContent = sub + (stars > 0 ? ' · ' + starText(stars) : '');
  e.className = 'overlay';
  // Reading a layout property restarts the animation; without it a second stamp does nothing.
  var restart = e.offsetWidth;
  if (restart >= 0) {
    e.className = 'overlay go';
  }
}

function togglePassport() {
  if (passPage.shown) {
    closePassport();
    return;
  }
  buildPassport();
  el('passport').className = 'overlay';
  passPage.shown = true;
  passPage.hideAt = Date.now() + 16000;
}

function closePassport() {
  el('passport').className = 'overlay hidden';
  passPage.shown = false;
  passPage.hideAt = 0;
}

function updatePassportPage() {
  if (passPage.hideAt && Date.now() > passPage.hideAt) {
    closePassport();
  }
}

function buildPassport() {
  var grid = el('passGrid');
  grid.innerHTML = '';
  var cells = [];
  for (var i = 0; i < LANDMARKS.length; i++) {
    var entry = book.entries[slugOf(LANDMARKS[i].name)];
    var cell = document.createElement('div');
    cell.className = 'pcell ' + (entry ? 'got' : 'miss');
    var n = document.createElement('div');
    n.className = 'pn';
    n.textContent = LANDMARKS[i].name;
    cell.appendChild(n);
    var s = document.createElement('div');
    s.className = 'ps';
    s.textContent = entry ? starText(entry.stars) : '';
    cell.appendChild(s);
    var d = document.createElement('div');
    d.className = 'pd';
    d.textContent = entry ? prettyDay(entry.day) : 'NOT YET';
    cell.appendChild(d);
    cell.style.transitionDelay = i * 22 + 'ms';
    grid.appendChild(cell);
    cells.push(cell);
  }
  el('passSub').textContent = book.count + ' of ' + LANDMARKS.length + ' landmarks stamped · '
    + book.stars + ' photo stars · ' + legNav.done + ' legs this flight · '
    + fronts.count + ' fronts beaten';
  window.setTimeout(function () {
    for (var j = 0; j < cells.length; j++) {
      cells[j].className += ' in';
    }
  }, 24);
}

/* ---- 8. migration: a leader bird that sets the pace ---- */

var MIG_DRAFT = 0.08;
var MIG_SLOT_AHEAD = 30;
var MIG_SLOT_BACK = 150;
var MIG_ALT_BAND = 70;
var MIG_LOST = 1500;
var MIG_RAMP_S = 300;
var mig = { armed: false, flying: false, lost: false, along: 0, agl: 120, held: 0, gap: 0,
  draft: 0, speed: 0, flownS: 0, you: -1, visible: false };

function leaderPace() {
  return TYPICAL_AIRSPEED * (0.95 + 0.13 * clamp(mig.flownS / MIG_RAMP_S, 0, 1));
}

function leaderSplit() {
  var boatNeeded = boatFor(mig.speed);
  if (boatNeeded < 0.5) {
    return '--:--';
  }
  var secs = Math.round(500 / boatNeeded);
  return Math.floor(secs / 60) + ':' + (secs % 60 < 10 ? '0' : '') + (secs % 60) + ' /500m';
}

function loadMigration() {
  if (bridge && bridge.migrateMode) {
    try {
      mig.armed = bridge.migrateMode() === '1';
    } catch (e) { /* off is the safe default */ }
  }
}

function saveMigrationMode() {
  if (bridge && bridge.setMigrateMode) {
    try {
      bridge.setMigrateMode(mig.armed ? '1' : '');
    } catch (e) { /* remembered next time, or not */ }
  }
}

function tapMigration() {
  if (!mig.armed) {
    mig.armed = true;
    mig.lost = false;
    mig.flying = false;
    saveMigrationMode();
    showToast('MIGRATION ON — HOLD THE LEADER’S SLIPSTREAM');
  } else if (mig.lost) {
    callLeader();
  } else {
    mig.armed = false;
    mig.flying = false;
    saveMigrationMode();
    recordMigration();
    showToast('MIGRATION OFF');
  }
}

function callLeader() {
  mig.lost = false;
  mig.flying = true;
  mig.flownS = 0;
  mig.along = state.along + 80;
  mig.agl = state.agl;
  showToast('THE LEADER CIRCLES BACK — GO');
}

function recordMigration() {
  if (bridge && bridge.recordMigration && mig.held >= 100) {
    try {
      bridge.recordMigration(Math.round(mig.held));
    } catch (e) { /* a record is a nicety */ }
  }
}

function updateMigration(dt) {
  setClass('migCard', mig.armed ? 'seg tap on' : 'seg tap');
  mig.visible = false;
  if (!mig.armed) {
    mig.draft = 0;
    setText('migState', 'MIGRATION OFF');
    setText('migCap', 'Tap to follow a leader');
    return;
  }
  if (state.hovering || !state.started) {
    mig.along = state.along + 80;
    mig.agl = state.agl;
    mig.flying = false;
    mig.draft = 0;
    setText('migState', 'LEADER WAITING');
    setText('migCap', 'It leaves when you do');
    return;
  }
  if (mig.lost) {
    mig.draft = 0;
    setText('migState', 'LEADER GONE');
    setText('migCap', 'Tap to call it back');
    return;
  }
  if (!mig.flying) {
    mig.flying = true;
    mig.flownS = 0;
    mig.along = state.along + 80;
    mig.agl = state.agl;
  }
  mig.flownS += dt;
  // Same air as you - flock, fog and wind aloft - but not the fronts: pushing through one is
  // exactly how you gain on it.
  mig.speed = leaderPace() * (1 + FLOCK_DRAFT * flock.inSlot + ALOFT_BONUS * aloft())
    * (1 - FOG_DRAG * state.fog);
  mig.along += mig.speed * dt;
  var want = clamp(state.agl, MIN_AGL + 20, MAX_AGL);
  var fogAhead = fogTopAt(mig.along + 1200);
  if (fogAhead > 0) {
    want = Math.max(want, fogAhead + 35);
  }
  want = clamp(want, MIN_AGL + 20, MAX_AGL);
  mig.agl += (want - mig.agl) * Math.min(1, dt * 0.5);
  mig.gap = mig.along - state.along;
  var offAlt = Math.abs(state.agl - mig.agl);
  var inSlot = mig.gap > -MIG_SLOT_AHEAD && mig.gap < MIG_SLOT_BACK && offAlt < MIG_ALT_BAND;
  var was = mig.draft;
  mig.draft += ((inSlot ? 1 : 0) - mig.draft) * Math.min(1, dt * 3);
  if (inSlot) {
    mig.held += state.airspeed * dt;
  }
  if (was < 0.5 && mig.draft >= 0.5) {
    showToast('IN THE SLIPSTREAM — +' + Math.round(MIG_DRAFT * 100) + '%');
  }
  if (Math.abs(mig.gap) > MIG_LOST) {
    mig.lost = true;
    recordMigration();
    showToast((mig.gap > 0 ? 'THE LEADER LEFT YOU — ' : 'YOU LEFT THE LEADER — ')
      + (mig.held / 1000).toFixed(1) + ' km TOGETHER');
  }
  setText('migState', inSlot ? 'IN THE DRAFT'
    : mig.gap >= 0 ? Math.round(mig.gap) + ' m BEHIND' : Math.round(-mig.gap) + ' m AHEAD');
  setText('migCap', (mig.held / 1000).toFixed(1) + ' km drafted · hold ' + leaderSplit());
  var x = clamp((1200 - mig.gap) / 1600, 0, 1) * 100;
  if (Math.abs(x - mig.you) > 0.4) {
    mig.you = x;
    el('migYou').style.left = x.toFixed(1) + '%';
  }
  setClass('migYou', inSlot ? 'draft' : '');
  mig.visible = mig.gap > 6 && mig.gap < 6000;
}

/* ---- 9. weather fronts: a headwind and a downdraught you can wallow in or pull through ---- */

var FRONT_DRAG = 0.34;
var FRONT_SINK = 2.0;
var FRONT_TAIL = 0.18;
var FRONT_TAIL_S = 20;
var FRONT_THROUGH = 0.45;
var fronts = { quickW: 0, strength: 0, inside: null, next: null, nextIn: Infinity, pushSum: 0,
  time: 0, drag: 0, tail: 0, count: 0, push: 0 };

function frontLevel(typical) {
  return typical * LEVEL_SHARE;
}

function frontSpan(typical) {
  var high = Math.max(typical * 1.15, state.highWatts || 0);
  return Math.max(25, high - frontLevel(typical));
}

function frontPush(typical) {
  return clamp((fronts.quickW - frontLevel(typical)) / frontSpan(typical), 0, 1);
}

function frontWatts(typical) {
  return Math.round(frontLevel(typical) + frontSpan(typical) * FRONT_THROUGH);
}

/** The downdraught (m/s, negative) this frame. Called only while flying. */
function updateFronts(dt, typical, watts) {
  fronts.quickW += (watts - fronts.quickW) * Math.min(1, dt / 2.5);
  var m = modRoute(state.along);
  var inside = null;
  var next = null;
  var nextIn = Infinity;
  for (var i = 0; i < FRONT_LIST.length; i++) {
    var f = FRONT_LIST[i];
    if (m >= f.start && m < f.end) {
      inside = f;
    } else if (f.start > m && f.start - m < nextIn) {
      nextIn = f.start - m;
      next = f;
    }
  }
  if (!next && FRONT_LIST.length > 0) {
    next = FRONT_LIST[0];
    nextIn = FRONT_LIST[0].start + ROUTE_LENGTH - m;
  }
  fronts.push = frontPush(typical);
  if (inside !== fronts.inside) {
    if (fronts.inside && fronts.time > 3) {
      if (fronts.pushSum / fronts.time > FRONT_THROUGH) {
        fronts.count++;
        fronts.tail = FRONT_TAIL_S;
        showToast('PUNCHED THROUGH — TAILWIND FOR ' + FRONT_TAIL_S + ' s');
        if (bridge && bridge.recordFronts) {
          try {
            bridge.recordFronts(fronts.count);
          } catch (e) { /* a record is a nicety */ }
        }
      } else {
        showToast('THE FRONT PUSHED YOU BACK');
      }
    }
    if (inside) {
      showToast('INTO ' + inside.name.toUpperCase() + ' — PUSH THROUGH IT');
    }
    fronts.pushSum = 0;
    fronts.time = 0;
  }
  fronts.inside = inside;
  fronts.next = next;
  fronts.nextIn = nextIn;
  var target = inside ? clamp(Math.min(m - inside.start, inside.end - m) / 300, 0, 1) : 0;
  fronts.strength += (target - fronts.strength) * Math.min(1, dt * 2.5);
  if (fronts.strength < 0.004 && !inside) {
    fronts.strength = 0;
  }
  if (inside) {
    fronts.pushSum += fronts.push * dt;
    fronts.time += dt;
  }
  fronts.tail = Math.max(0, fronts.tail - dt);
  fronts.drag = FRONT_DRAG * fronts.strength * (1 - fronts.push);
  return -FRONT_SINK * fronts.strength * (1 - fronts.push);
}

function frontTailBonus() {
  return FRONT_TAIL * (fronts.tail / FRONT_TAIL_S);
}

/* ---- 10. photo challenges: be at a given height as a landmark goes by ---- */

var PHOTO_APPROACH = 7000;
var PHOTO_LEAD = 300;
var PHOTO_FINAL = 900;
var PHOTO_SHOW_MS = 7000;
var PHOTO_TARGETS = [];
var photo = { target: null, at: 0, ahead: Infinity, prevAlong: -1, finalM: 0, finalIn: 0,
  pending: false, shotTarget: null, stars: 0, shotAlt: 0, steadyPct: 0, hideAt: 0, count: 0,
  lookAt: 0, lookPlace: null, look: { x: 0, y: 0, z: 0, w: 0, full: false }, pos: { x: 0, y: 0, z: 0 },
  gaugeOn: -1, winShown: '', youShown: -1 };

function buildPhotoTargets() {
  var taken = [];
  for (var j = 0; j < POSTCARDS.length; j++) {
    taken.push(POSTCARDS[j].shotAt);
  }
  for (var i = 0; i < LANDMARKS.length; i++) {
    var L = LANDMARKS[i];
    if (L.card) {
      continue;
    }
    var at = L.z - PHOTO_LEAD;
    if (at < 3000) {
      continue;
    }
    var clash = false;
    for (var t = 0; t < taken.length; t++) {
      if (Math.abs(taken[t] - at) < 4000) {
        clash = true;
      }
    }
    if (clash) {
      continue;
    }
    // Five windows round the coast, the same every time for a given landmark. All of them are
    // reached by easing off from the ceiling; none needs a dive to the deck.
    var lo = 50 + ((i * 137) % 5) * 45;
    taken.push(at);
    PHOTO_TARGETS.push({ place: L, at: at, lo: lo, hi: lo + 110 });
  }
  PHOTO_TARGETS.sort(function (a, b) { return a.at - b.at; });
}

function photoTopPct(metres) {
  return clamp((420 - metres) / 400, 0, 1) * 100;
}

function updatePhoto() {
  if (photo.hideAt && Date.now() > photo.hideAt) {
    photo.hideAt = 0;
    el('photo').className = 'overlay hidden';
  }
  if (state.hovering || PHOTO_TARGETS.length === 0 || !state.started) {
    photo.prevAlong = state.along;
    setGauge(false);
    return;
  }
  var lap = Math.floor(state.along / ROUTE_LENGTH);
  var nearest = null;
  var nearestAt = 0;
  var nearestAhead = Infinity;
  for (var i = 0; i < PHOTO_TARGETS.length; i++) {
    var t = PHOTO_TARGETS[i];
    var at = lap * ROUTE_LENGTH + t.at;
    if (photo.prevAlong >= 0 && photo.prevAlong < at && state.along >= at) {
      shootPhoto(t);
    }
    var ahead = at > state.along ? at - state.along : at + ROUTE_LENGTH - state.along;
    if (ahead < nearestAhead) {
      nearestAhead = ahead;
      nearest = t;
      nearestAt = at > state.along ? at : at + ROUTE_LENGTH;
    }
  }
  if (nearest !== photo.target) {
    photo.target = nearest;
    photo.finalM = 0;
    photo.finalIn = 0;
  }
  photo.at = nearestAt;
  photo.ahead = nearestAhead;
  var inWin = nearest && state.agl >= nearest.lo && state.agl <= nearest.hi;
  var moved = Math.max(0, state.along - photo.prevAlong);
  if (nearest && nearestAhead < PHOTO_FINAL) {
    photo.finalM += moved;
    if (inWin) {
      photo.finalIn += moved;
    }
  }
  if (nearest && nearestAhead < 900) {
    photo.lookAt = nearestAt;
    photo.lookPlace = nearest.place;
  }
  photo.prevAlong = state.along;
  if (!nearest || nearestAhead > PHOTO_APPROACH) {
    setGauge(false);
    return;
  }
  setGauge(true);
  var win = photoTopPct(nearest.hi).toFixed(1) + '|' + photoTopPct(nearest.lo).toFixed(1);
  if (win !== photo.winShown) {
    photo.winShown = win;
    el('frameWin').style.top = photoTopPct(nearest.hi).toFixed(1) + '%';
    el('frameWin').style.height = (photoTopPct(nearest.lo) - photoTopPct(nearest.hi)).toFixed(1) + '%';
  }
  var you = photoTopPct(state.agl);
  if (Math.abs(you - photo.youShown) > 0.3) {
    photo.youShown = you;
    el('frameYou').style.top = you.toFixed(1) + '%';
  }
  setClass('frameYou', inWin ? 'hit' : '');
  setText('frameCap', nearestAhead < 400 ? 'SHUTTER' : nearest.lo + '–' + nearest.hi + ' m');
}

function setGauge(on) {
  var v = on ? 1 : 0;
  if (v !== photo.gaugeOn) {
    photo.gaugeOn = v;
    el('frame').style.opacity = on ? '1' : '0';
  }
}

function shootPhoto(target) {
  photo.shotTarget = target;
  photo.shotAlt = state.agl;
  var inWin = state.agl >= target.lo && state.agl <= target.hi;
  var steady = photo.finalM > 100 ? photo.finalIn / photo.finalM : 0;
  photo.steadyPct = Math.round(steady * 100);
  var stars = 1;
  if (inWin && state.fog < 0.5) {
    stars++;
    if (steady > 0.75 && state.fog < 0.4) {
      stars++;
    }
  }
  photo.stars = stars;
  photo.pending = true;   // printed straight after the next frame is drawn
}

/** A glance at the landmark either side of the shutter, as a world point and weight, or null. */
function photoLook() {
  if (!photo.lookPlace || photo.lookAt <= 0 || pc.active) {
    return null;
  }
  var d = photo.lookAt - state.along;
  var w = 1 - clamp(Math.abs(d) / 750, 0, 1);
  if (w <= 0.02) {
    return null;
  }
  var lapZ = state.along - modRoute(state.along);
  landmarkPos(photo.lookPlace, lapZ, photo.pos);
  // A landmark just past the lap boundary belongs to the next lap.
  if (photo.pos.z < state.along - 5000) {
    landmarkPos(photo.lookPlace, lapZ + ROUTE_LENGTH, photo.pos);
  }
  photo.look.x = photo.pos.x;
  photo.look.y = Math.min(photo.pos.y, 40);
  photo.look.z = photo.pos.z;
  photo.look.w = w * 0.8;
  photo.look.full = false;
  return photo.look;
}

function capturePhoto(src) {
  photo.pending = false;
  var target = photo.shotTarget;
  if (!target) {
    return;
  }
  printFrame(el('phCanvas'), src, fronts.strength * 0.4);
  photo.count++;
  el('phTitle').textContent = target.place.name;
  el('phStars').textContent = starText(photo.stars);
  el('phLine').textContent = Math.round(photo.shotAlt) + ' m · window ' + target.lo + '–' + target.hi
    + ' m · ' + photo.steadyPct + '% framed';
  el('photo').className = 'overlay';
  photo.hideAt = Date.now() + PHOTO_SHOW_MS;
  shutterFlash();
  stampLandmark(target.place, photo.stars, 'PHOTO ' + starText(photo.stars));
}

function shutterFlash() {
  var f = el('flash');
  f.className = 'overlay';
  var restart = f.offsetWidth;
  if (restart >= 0) {
    f.className = 'overlay go';
  }
}

/* ---- what they save on the way out ---- */

function saveFlightRecords() {
  saveLegTimes();
  recordMigration();
  if (bridge && bridge.recordFronts && fronts.count > 0) {
    try {
      bridge.recordFronts(fronts.count);
    } catch (e) { /* a record is a nicety */ }
  }
}

/* ---- the one line that says what matters in the next few seconds ---- */

function updateBanner() {
  if (toastUntil && Date.now() > toastUntil) {
    toastUntil = 0;
    el('toast').className = 'overlay hidden';
  }
  setText('flockN', flock.inSlot + '/' + FLOCK_MAX);
  setClass('liftStat', lifting.gained >= 1 ? 'stat' : 'stat off');
  setText('liftM', String(Math.round(lifting.gained)));
  var text = '';
  var cls = '';
  if (!state.hovering) {
    var typical = Math.max(40, state.typicalWatts);
    if (pc.active) {
      text = 'Postcard from ' + pc.active.name + '!';
      cls = 'card good';
    } else if (photo.target && photo.ahead < 1000) {
      var shot = state.agl >= photo.target.lo && state.agl <= photo.target.hi;
      text = 'PHOTO · ' + photo.target.place.name + ' in ' + Math.round(photo.ahead) + ' m · '
        + photo.target.lo + '–' + photo.target.hi + ' m'
        + (shot ? ' ✔ hold it' : state.agl < photo.target.lo ? ' ↑ climb' : ' ↓ ease off');
      cls = shot ? 'card good' : 'card';
    } else if (fronts.inside && fronts.strength > 0.1) {
      text = 'PUSH THROUGH · ' + fronts.inside.name + ' · ' + frontWatts(typical) + ' W gets you out · '
        + Math.round(fronts.push * 100) + '%';
      cls = 'front';
    } else if (mig.armed && mig.flying && !mig.lost && mig.gap > 300) {
      text = 'THE LEADER IS PULLING AWAY · ' + Math.round(mig.gap) + ' m · ' + Math.round(mig.speed * 3.6) + ' km/h';
      cls = 'lift';
    } else if (mig.armed && mig.flying && !mig.lost && mig.gap < -300) {
      text = 'YOU ARE AHEAD OF THE LEADER · ' + Math.round(-mig.gap) + ' m · ease back into its draft';
      cls = 'lift';
    } else if (pc.next && pc.nextIn < POSTCARD_APPROACH) {
      var win = state.agl >= pc.next.lo && state.agl <= pc.next.hi;
      text = 'POSTCARD · ' + pc.next.name + ' in ' + (pc.nextIn / 1000).toFixed(1) + ' km · frame it at '
        + pc.next.lo + '–' + pc.next.hi + ' m' + (win ? ' ✔' : state.agl < pc.next.lo ? ' ↑ climb' : ' ↓ ease off');
      cls = win ? 'card good' : 'card';
    } else if (lifting.strength > 0.1 && lifting.inside) {
      text = 'RIDGE LIFT over ' + lifting.inside.name + ' · +' + lifting.rate.toFixed(1) + ' m/s · pull to ride it';
      cls = 'lift';
    } else if (fogState.inFog) {
      text = 'IN THE FOG · climb above ' + Math.round(fogState.top) + ' m to break out';
      cls = 'fog';
    } else if (lifting.next && lifting.nextIn < 1200) {
      text = 'Rising air over ' + lifting.next.name + ' in ' + (lifting.nextIn / 1000).toFixed(1) + ' km — pull through it';
      cls = 'lift';
    } else if (fronts.next && fronts.nextIn < 1800) {
      text = fronts.next.name.charAt(0).toUpperCase() + fronts.next.name.substring(1) + ' in '
        + (fronts.nextIn / 1000).toFixed(1) + ' km — wind up to ' + frontWatts(typical) + ' W';
      cls = 'front';
    } else if (fogState.aheadIn < 2000) {
      text = 'Fog bank ahead in ' + (fogState.aheadIn / 1000).toFixed(1) + ' km — stay above '
        + Math.round(fogState.aheadTop) + ' m';
      cls = 'fog';
    } else if (photo.target && photo.ahead < PHOTO_APPROACH) {
      text = 'Photo challenge · ' + photo.target.place.name + ' in ' + (photo.ahead / 1000).toFixed(1)
        + ' km · be at ' + photo.target.lo + '–' + photo.target.hi + ' m';
      cls = 'card';
    }
  }
  setText('bannerText', text);
  setClass('banner', text ? 'overlay ' + cls : 'overlay hidden');
}

/* ---- the region you are over: a quiet card when it changes ---- */

var place = { region: -1, hideAt: 0 };

function updatePlace() {
  var r = regionAt(state.along);
  if (r !== place.region) {
    var first = place.region < 0;
    place.region = r;
    setText('regionName', REGIONS[r].name);
    if (!first || state.hovering) {
      el('placeName').textContent = REGIONS[r].name;
      el('placeSub').textContent = REGIONS[r].sub;
      el('place').className = 'overlay show';
      place.hideAt = Date.now() + 6000;
    }
  }
  if (place.hideAt && Date.now() > place.hideAt) {
    place.hideAt = 0;
    el('place').className = 'overlay';
  }
}

function initGame() {
  state.along = loadTrip();
  initFlock();
  buildUpdrafts();
  initPostcards();
  loadGhost();
  buildLegs();
  loadLegTimes();
  loadPassport();
  loadMigration();
  buildPhotoTargets();   // after initPostcards: it skips the landmarks that have a postcard
  el('migCard').addEventListener('click', tapMigration);
  el('passCard').addEventListener('click', togglePassport);
  el('passport').addEventListener('click', closePassport);
}
