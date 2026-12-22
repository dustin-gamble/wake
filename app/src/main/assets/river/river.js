'use strict';

/**
 * RIVER EXPLORER, the scene (3.39): what the game sends in, where the lens is, what is built when, and the
 * order it is all drawn in. Every rule is in RiverExplorerGame.java; this page only shows its numbers.
 */
var FOV = 2 * Math.atan(0.5 / 0.9);  // the flat game's lens: focal length nine tenths of the height
var DOWN = Math.atan(0.1 / 0.9);     // and its horizon, a tenth of the height above the middle
var EYE = 2.4;
var FOCAL = 730;                     // pixels: turns the game's camera pitch into an angle

var cam = { x: 0, y: EYE, z: 0, yaw: 0, river: 0, level: 0, fwd: [0, 0, -1], up: [0, 1, 0], vp: new Float32Array(16), planes: new Float32Array(24), sy: 0, cy: 1, half: 1, s: 0, lat: 0, reach: null, bow: 0 };
var G = { d: 1, on: 0, nx: 0, u: 0, w: 0.8, e: 1, q: 0, ry: 1, go: 0, W: null, D: null, T: [], tAt: 0, m: 0, k: 0.1, n: 0, i: 0, h: 0, cv: 0 };
var F = { a: new Follow(0.18, 30), l: new Follow(0.12, 6), c: new Follow(0.05, 4), b: new Follow(0.05, 9), r: new Follow(0.1, 9), o: new Follow(0.08, 99), p: new Follow(0.05, 9), f: new Follow(0.04, 9), s: new Follow(0.05, 9), h: new Follow(0.05, 9), W: new Follow(0.10, 0.6), lift: new Follow(0.05, 9) };
var sky4 = { m: -1, k: 0.1, n: 0, i: 0 };

var River = (function () {
  var valley = 0;
  var valleySet = false;
  var job = null;
  var jobOf = null;
  var waited = 0;
  var seasonSet = -1;
  var pt = [0, 0, 0, 0];
  var pt2 = [0, 0, 0, 0];
  var tile = [0, 0, 0, 0];
  var wind = [0, 0];
  var bow = 0;                       // slope of the boat on the water under it
  var bowV = 0;
  var float0 = 0;                    // and how high it carries the lens
  var ro = [0, 0, 0];
  var firstM = true;

  function init(ctx) {
    if (seasonSet < 0) {
      // The month is known before the game has said so: its pictures can start to load.
      var mo = new Date().getMonth();
      season = seasonSet = mo < 2 || mo > 10 ? 3 : mo < 5 ? 0 : mo < 8 ? 1 : 2;
      SE = SEASONS[season];
    }
    initArt();
    Sky.init();
    Water.init();
    Bank.init();
    Hills.init();
    Places.init();
    Life.init();
    Skiff.init();
    if (seasonSet >= 0) {
      loadPlants(seasonSet);
    }
    job = null;
  }

  function feed(s, events) {
    if (s.t !== seasonSet) {
      seasonSet = season = s.t;
      SE = SEASONS[season];
      loadPlants(season);
    }
    F.a.set(s.a, s.v);
    F.l.set(s.l, 0);
    F.c.set(s.c, s.cv);
    F.b.set(s.b, 0);
    F.r.set(s.r, 0);
    F.o.set(s.o, 0);
    F.p.set(s.p, 0);
    F.f.set(s.f, 0);
    F.s.set(s.s, 0);
    F.h.set(s.h || 0, 0);
    G.d = s.d;
    G.on = s.on;
    G.nx = s.nx;
    G.u = s.u;
    G.w = s.w;
    G.e = s.e;
    G.q = s.q;
    G.go = s.go;
    G.cv = s.cv;
    G.m = s.m;
    G.k = s.k;
    G.n = s.n;
    G.i = s.i;
    if (s.ry !== undefined) {
      G.ry = s.ry;
    }
    G.W = s.W || null;
    if (s.W) {
      F.W.set(s.W[0], 0);
      F.lift.set(s.W[1], 0);
    }
    G.T = s.T || [];
    G.tAt = 0;
    if (s.g) {
      Chain.add(s.g);
    }
    if (s.D) {
      G.D = s.D;
    }
    for (var i = 0; i < events.length; i++) {
      Skiff.event(events[i]);
      Life.event(events[i]);
      Places.event(events[i]);
    }
  }

  /* ---------------- what is built when ---------------- */

  /** The place at the end of an expedition stands on its stretch, or on both arms while the fork is undecided. */
  function destinations() {
    var D = G.D;
    if (!D) {
      return;
    }
    var idx = Math.floor(D[0] / SEG);
    var all = Chain.all();
    for (var k in all) {
      var r = all[k];
      if (r.index === idx && !r.dest) {
        r.dest = { s: D[0] - idx * SEG, kind: D[1], name: D[2] };
        r.dirty = !!r.built;
      } else if (r.index === idx && r.dest && (Math.abs(r.dest.s - (D[0] - idx * SEG)) > 1 || r.dest.name !== D[2])) {
        r.dest = { s: D[0] - idx * SEG, kind: D[1], name: D[2] };
        r.dirty = true;
      }
    }
  }

  function pick(along) {
    var all = Chain.all();
    var best = null;
    var bd = 1e9;
    for (var k in all) {
      var r = all[k];
      if (!r.placed || (r.built && !r.dirty) || r === jobOf) {
        continue;
      }
      if (r.turn && !r.sib && (r.waits = (r.waits || 0) + 1) < 90) {
        continue;                    // the other arm's figures are on their way
      }
      var a = (r.index * SEG - along) * G.d;
      if (G.d < 0) {
        a -= SEG;
      }
      var gap = a > 0 ? a : a > -SEG ? 0 : (-a - SEG) + 420;
      if (r.id !== G.on && r.id !== G.nx) {
        gap += 130;
      }
      if (gap < bd && gap < 900) {
        bd = gap;
        best = r;
      }
    }
    return best;
  }

  function work(along, budget) {
    var end = performance.now() + budget;
    do {
      if (!job) {
        jobOf = null;
        jobOf = pick(along);
        if (!jobOf) {
          return;
        }
        jobOf.dirty = false;
        job = Bank.build(jobOf);
      }
      if (Chain.get(jobOf.id) !== jobOf || job.next().done) {
        job = null;
        jobOf = null;
      }
    } while (performance.now() < end);
  }

  /* ---------------- every frame ---------------- */

  var aside = 0;

  function step(dt, now) {
    for (var k in F) {
      F[k].step(dt);
    }
    G.tAt += dt;
    Chain.where(G.on, G.nx, dt);
    destinations();
    var r = Chain.here();
    var along = F.a.v;
    if (!r || !r.placed) {
      return;
    }
    waited += dt;
    var d = G.d;
    var w = Chain.walk(r, along - r.index * SEG);
    var home = w.r;
    var hs = w.s;
    cam.reach = home;
    cam.s = hs;
    aside += (scrape(home, hs, F.l.v) - aside) * ease(dt, 0.22);
    cam.lat = F.l.v + aside;
    home.pin(hs, 0, pt);
    var h0 = pt[2];
    var level = pt[3];
    w = Chain.walk(home, hs + d * 25);
    w.r.pin(clamp(w.s, 0, SEG), 0, pt2);
    var head = h0 + 0.6 * (pt2[2] - h0);
    // The boat lies along the water from a little behind the lens to its bow: up the face of a weir, over the waves.
    // It goes up on a spring, so it slaps down past level and comes back.
    var fore = afloat(home, hs + d * 5.4);
    var aft = afloat(home, hs - d * 1.4);
    var lean = Math.atan2(fore - aft, 6.8);
    level = aft + (fore - aft) * 1.4 / 6.8;
    if (Math.abs(level - float0) > 4) {
      float0 = level;
      bow = lean;
      bowV = 0;
    }
    float0 += (level - float0) * ease(dt, 0.09);
    level = float0;
    for (var n = Math.max(1, Math.ceil(dt / 0.02)), i = 0; i < n; i++) {
      bowV += ((lean - bow) * 64 - bowV * 7) * dt / n;
      bow += bowV * dt / n;
    }
    cam.bow = bow;
    if (d < 0) {
      head += Math.PI;
      h0 += Math.PI;
    }
    cam.river = h0;
    cam.yaw = head;
    // The lens: ahead of the boat by the surge of the stroke, across by its place on the river.
    w = Chain.walk(home, hs + d * F.c.v);
    w.r.pin(clamp(w.s, 0, SEG), d * cam.lat, pt2);
    cam.x = pt2[0];
    cam.z = pt2[1];
    cam.level = level;
    cam.y = level + EYE + F.o.v * 0.004;
    var pitch = -DOWN + (F.b.v * 22 + F.o.v) / FOCAL + bow * 0.52;
    if (F.h.v > 0.01) {
      pitch += Math.sin(now * 0.055) * 0.012 * F.h.v;
    }
    var roll = F.r.v * Math.PI / 180;
    var sy = cam.sy = Math.sin(head);
    var cy = cam.cy = Math.cos(head);
    var cp = Math.cos(pitch);
    var sp = Math.sin(pitch);
    cam.fwd[0] = sy * cp;
    cam.fwd[1] = sp;
    cam.fwd[2] = -cy * cp;
    // Up, then rolled: the picture turns clockwise for a positive roll.
    var ux = -sy * sp;
    var uz = cy * sp;
    var cr = Math.cos(roll);
    var sr = Math.sin(roll);
    cam.up[0] = ux * cr - cy * sr;
    cam.up[1] = cp * cr;
    cam.up[2] = uz * cr - sy * sr;
    var asp = canvas.width / Math.max(1, canvas.height);
    var fov = 2 * Math.atan(Math.tan(FOV / 2) / (1 + 0.045 * Math.max(0, F.b.v)));
    cam.half = Math.atan(Math.tan(fov / 2) * asp) + 0.06;
    R3.viewProj(cam.vp, fov, asp, 0.35, 9000, cam.fwd, cam.up);
    R3.frustum(cam.planes, cam.vp);

    if (sky4.m < 0) {
      sky4.m = G.m;
      sky4.k = G.k;
      sky4.n = G.n;
      sky4.i = G.i;
    } else {
      var dm = G.m - sky4.m;
      if (Math.abs(dm) > 5) {
        sky4.m = G.m;
      } else {
        sky4.m += dm * ease(dt, 0.6);
      }
      sky4.k += (G.k - sky4.k) * ease(dt, 0.4);
      sky4.n += (G.n - sky4.n) * ease(dt, 0.4);
      sky4.i += (G.i - sky4.i) * ease(dt, 0.4);
    }
    // The way the valley runs, slow, so the sun does not swing about with every bend.
    var vh = home.h[50];
    if (!valleySet) {
      valley = vh;
      valleySet = true;
    }
    valley += (vh - valley) * ease(dt, 45);
    stepLight(sky4.m, sky4.k, sky4.n, sky4.i, valley);
    fogView.top = level + fogView.top - cam.y;
    fogView.n[0] = (cam.x * 0.021 + now * 0.00003) % (Math.PI * 200);
    fogView.n[1] = (cam.z * 0.017 - now * 0.00002) % (Math.PI * 200);
    fogView.n[2] = ((cam.x + cam.z) * 0.011 + now * 0.00004) % (Math.PI * 200);
    wind[0] = (wind[0] + dt * (1.1 + lum.wind * 0.5)) % (Math.PI * 2);
    wind[1] = (wind[1] + dt * 2.3) % (Math.PI * 2);
    Sky.step(dt);
    Water.step(dt, G.w);
    work(along, splashShown ? 28 : quality.level >= 2 ? 3.2 : 2.4);
    if (home.built && home.built.ready) {
      Hills.step(cam.x, cam.z, level, dt, splashShown && !Hills.ready());
      Places.step(dt, now);
      Life.step(dt, now);
      Skiff.step(dt, now);
    }
  }

  /**
   * How far a rock shoulders the boat over, metres. The rules let a boat that is too close touch it and go on past; on
   * the screen it has to go round the stone and not through it, so it slides along its side and the jolt comes there.
   */
  function scrape(home, hs, lat) {
    if (home.rapidsAt < 0 || !home.rocks) {
      return 0;
    }
    for (var k = 0; k < 6; k++) {
      var gap = (home.rapidsAt + 20 + 22 * k - hs) * G.d;
      if (gap < 11 && gap > -5) {
        var L = lat - home.rocks[k] * G.d;
        var side = Math.abs(L) < 0.4 ? (home.rocks[k] * G.d > 0 ? -1 : 1) : L > 0 ? 1 : -1;
        return side * Math.max(0, 3.1 - Math.abs(L)) * smoothstep(11, 6, gap) * smoothstep(-5, -2, gap);
      }
    }
    return 0;
  }

  /** How high the water stands under a point of the boat. */
  function afloat(home, s) {
    var w = Chain.walk(home, s);
    var at = clamp(w.s, 0, SEG);
    return w.r.y[0] + w.r.climb(at) + 0.55 * w.r.rough(at, cam.lat, ro)[0];
  }

  function done(id) {
    var r = Chain.get(id);
    return !!(r && r.built && r.built.ready);
  }

  function ready() {
    if (texLeft > 0 && waited < 25) {
      return false;
    }
    return done(G.on) && Hills.ready() && (done(G.nx) || waited > 6);
  }

  /* ---------------- drawing ---------------- */

  /**
   * Runs of blocks in view at one level of detail, as [first index, count] into `lists[lod]`. The lists change
   * over at `a` and `b` metres. A list on its own is drawn as one run, from the first block seen to the last.
   */
  function blocks(r, lists, n, far, a, b2) {
    var half = -SEG / n / 2 - 14;
    var last = lists.length - 1;
    var run = -1;
    var lod = -1;
    var from = 0;
    var count = 0;
    for (var b = 0; b < n; b++) {
      var i = Math.round((b + 0.5) * ROWS / n);
      var x = r.x[i] - cam.x;
      var z = r.z[i] - cam.z;
      var y = r.y[i] - cam.y;
      var d = Math.sqrt(x * x + z * z);
      var L = Math.min(last, d < a ? 0 : d < b2 ? 1 : 2);
      // Blocks wholly behind the lens are not wanted, however near.
      var see = d < far + 60 && x * cam.fwd[0] + z * cam.fwd[2] > half && (d < 75 || R3.sphereVisible(cam.planes, x, y + 6, z, 60));
      var l = lists[L];
      if (see && run >= 0 && lod === L) {
        count = l[b * 2] + l[b * 2 + 1] - from;
      } else if (!see && run >= 0) {
        // A block out of sight between two that are seen goes along with them: one draw, not two.
        continue;
      } else {
        if (run >= 0 && count) {
          drawIdx(from, count);
        }
        run = see ? b : -1;
        lod = L;
        from = l[b * 2];
        count = see ? l[b * 2 + 1] : 0;
      }
    }
    if (run >= 0 && count) {
      drawIdx(from, count);
    }
  }

  /** The way a stretch runs, so that rock faces along it are read level and whole. */
  function along(u, r) {
    var dx = r.x[ROWS] - r.x[0];
    var dz = r.z[ROWS] - r.z[0];
    var l = Math.hypot(dx, dz) || 1;
    gl.uniform2f(u.uAlong, dx / l, dz / l);
  }

  function off(u, r) { gl.uniform3f(u.uOff, r.x[0] - cam.x, -cam.y, r.z[0] - cam.z); }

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
    gl.uniform3f(u.fGrav, 0.50, 0.46, 0.40);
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
  function frac(v) { return v - Math.floor(v); }

  function drawGround(vp, flat, bias) {
    var pr = useGround(vp, flat);
    var u = pr.u;
    var all = Chain.all();
    for (var k in all) {
      var r = all[k];
      var B = shown(r);
      if (B && B.ground) {
        bindMesh(B.ground, 'ground');
        off(u, r);
        along(u, r);
        tiles(u, r.x[0], r.z[0], 0.19);
        if (!bias) {
          one[0] = B.gl[2];
          blocks(r, one, Bank.BLOCKS, 220, 0, 0);
        } else if (r === cam.reach) {
          two[0] = B.gl[0];
          two[1] = B.gl[1];
          blocks(r, two, Bank.BLOCKS, 1100, 84 * bias, 1e9);
        } else {
          // A stretch you are not on is drawn all in one go, as fine as its near end needs.
          var gap = Math.min(Math.hypot(r.x[0] - cam.x, r.z[0] - cam.z), Math.hypot(r.x[ROWS] - cam.x, r.z[ROWS] - cam.z));
          one[0] = B.gl[gap < 60 * bias ? 0 : gap < 330 * bias ? 1 : 2];
          blocks(r, one, Bank.BLOCKS, 1100, 0, 0);
        }
      }
    }
    gl.uniform3f(u.uOff, Hills.at.x - cam.x, -cam.y, Hills.at.z - cam.z);
    tiles(u, Hills.at.x, Hills.at.z, 0.031);
    gl.uniform2f(u.uAlong, 0, 0);
    // The far hills stand against the sun's side of the sky, not in it: their haze stays blue and a little darker than the air behind.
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
    gl.uniform3fv(u.uFogA, light.fogA);
    gl.uniform3fv(u.uFogB, light.fogB);
  }

  function shown(r) { return !r.placed ? null : r.built && r.built.ready ? r.built : r.old || null; }

  function usePlants(vp, flat, seen) {
    var pr = R3.use(P.plant);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    gl.uniform1f(u.uFlat, flat);
    setLight(pr);
    gl.uniform4f(u.uWind, wind[0], wind[1], 0.05 * (0.5 + lum.wind), 0);
    gl.uniform1f(u.uSeen, seen);
    gl.uniform3fv(u.uBack, lum.wsky);
    bindTex(0, Tex.plants, u.uTex);
    return pr;
  }

  var one = [null];
  var ridge = [0, 0, 0];
  var HAZE = [0.84, 0.92, 1.0];
  var two = [null, null];
  /** Near blocks with everything that grows in them, in one run; far ones, and all in the mirror, the trees alone. */
  function drawPlants(vp, flat, near, far, seen) {
    var pr = usePlants(vp, flat, seen);
    var all = Chain.all();
    for (var k in all) {
      var r = all[k];
      var B = shown(r);
      if (B && B.plants) {
        bindMesh(B.plants, 'plant');
        off(pr.u, r);
        if (near && r !== cam.reach) {
          // As with the ground: a stretch you are not on goes in one draw, its undergrowth with it once its near end is close.
          one[0] = Math.min(Math.hypot(r.x[0] - cam.x, r.z[0] - cam.z), Math.hypot(r.x[ROWS] - cam.x, r.z[ROWS] - cam.z)) < near * 0.8 ? B.nearL : B.bigL;
          blocks(r, one, Bank.PB, far, 0, 0);
        } else if (near) {
          two[0] = B.nearL;
          two[1] = B.bigL;
          blocks(r, two, Bank.PB, far, near, 1e9);
        } else {
          one[0] = B.bigL;
          blocks(r, one, Bank.PB, far, 0, 0);
        }
      }
    }
  }

  function useSolid(vp, flat, tex) {
    var pr = R3.use(P.solid);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    gl.uniform1f(u.uFlat, flat);
    setLight(pr);
    gl.uniform1f(u.uGlow, lum.dark);
    gl.uniform1f(u.uFall, frac(Stage.seconds * 0.35));
    gl.uniform1f(u.uCut, 0.35);
    gl.uniform1f(u.uGloss, 0);
    bindTex(0, tex, u.uTex);
    return pr;
  }

  function mirrorScene(vp, vps) {
    var flat = cam.level - cam.y + 0.02;
    gl.disable(gl.CULL_FACE);
    gl.enable(gl.DEPTH_TEST);
    gl.depthFunc(gl.LEQUAL);
    // At the low levels only what is close and big: the banks, the trees by the water, the sky.
    var low = quality.level < 2;
    drawGround(vp, flat, 0);
    Places.draw(vp, flat, low ? 110 : 190);
    drawPlants(vp, flat, 0, low ? 150 : 220, 0.75);
    if (!low) {
      Life.drawMirror(vp, flat);
    }
    Sky.draw(vps);
    Sky.drawClouds(vps, true);
  }

  function render() {
    var vp = cam.vp;
    Sky.lay();
    Water.mirror(vp, cam.level - cam.y, mirrorScene);
    Picture.beginWorld();
    gl.clear(gl.DEPTH_BUFFER_BIT);
    gl.enable(gl.DEPTH_TEST);
    gl.depthFunc(gl.LEQUAL);
    gl.depthMask(true);
    gl.disable(gl.BLEND);
    gl.disable(gl.CULL_FACE);
    drawGround(vp, -1e6, lodBias);
    Places.draw(vp, -1e6, 0);
    // ---- the river ----
    var pr = Water.begin(vp);
    var all = Chain.all();
    for (var k in all) {
      var r = all[k];
      var B = shown(r);
      if (B && B.water) {
        bindMesh(B.water, 'water');
        off(pr.u, r);
        one[0] = B.wl;
        blocks(r, one, Bank.BLOCKS, 1100, 0, 0);
        var q = B.white && B.white.ball;
        if (q && Math.hypot(q[0] - cam.x, q[2] - cam.z) < 390 + q[3] && R3.sphereVisible(cam.planes, q[0] - cam.x, q[1] - cam.y, q[2] - cam.z, q[3])) {
          bindMesh(B.white, 'water');
          drawIdx(0, B.white.n);
        }
      }
    }
    drawPlants(vp, -1e6, 60 + 230 * lodBias, 660, lodBias < 0.6 ? 0.72 : 1);
    Life.draw(vp);
    Sky.draw(vp);
    Sky.drawClouds(vp, false);
    gl.enable(gl.BLEND);
    gl.depthMask(false);
    gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
    Water.drawPatches(vp);
    Places.drawFalls(vp, -1e6);
    gl.enable(gl.BLEND);
    gl.depthMask(false);
    gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
    Life.drawAir(vp);
    gl.depthMask(true);
    gl.disable(gl.BLEND);
    Picture.endWorld();
    Skiff.draw(vp);
    Places.labels(vp);
  }

  function progress() {
    return texLeft > 0 ? 'Painting the banks' : 'Finding the river';
  }

  return { init: init, feed: feed, step: step, ready: ready, render: render, progress: progress, level: 'river.level', useSolid: useSolid, useGround: useGround, tiles: tiles, off: off, shown: shown, note: function () { return 'm=' + G.m.toFixed(1); } };
})();
