'use strict';

/**
 * The far layer and the sky: the nebula cube, the stars, the lava planet with its halo and ring,
 * and the moon - and the baking that feeds them. It has its own projection (near 15 km, far 320 km)
 * and the back 30% of the depth range, so it never fights the station and the ships for depth
 * precision, and it is drawn AFTER them: planet and moon first, then the sky at the far plane, which
 * only shades the pixels nothing else has taken. Sky first cost a full screen of cube lookups under
 * a planet that covers a third of it.
 *
 * The far objects ignore the camera's position: it moves a few kilometres around the station while
 * the planet is 90 km away, so the parallax would be under a degree. They are placed relative to
 * the camera at fixed offsets and only the view rotation moves them.
 */

var Scene = (function () {
  function norm3(v) {
    var l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) || 1;
    return [v[0] / l, v[1] / l, v[2] / l];
  }

  function cross(a, b) {
    return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
  }

  var SUN = Bake.SUN;
  // The planet sits low ahead of the station's long axis, with the sun behind and above it, so the
  // view toward it is mostly its night side: a lit crescent and a web of glowing lava.
  var PLANET = { dir: norm3([0.34, -0.36, 0.87]), dist: 90000, R: 30000, axis: norm3([0.22, 1, -0.3]) };
  var MOON = { dir: norm3([0.82, -0.02, 0.57]), dist: 70000, R: 2600 };
  // gone, whole: metres from the camera at which the ring has faded out, and is all there
  var RING = { inner: 1.38, outer: 2.05, gone: 44000, whole: 82000 };

  var LIGHT = {
    sun: new Float32Array(SUN),
    sunCol: new Float32Array([1.18, 1.06, 0.92]),
    // the planet's lava lights everything from below and behind it, warm and dim
    fill: new Float32Array(norm3([0.34, -0.7, 0.62])),
    fillCol: new Float32Array([0.26, 0.1, 0.045]),
    // starlight and nebula glow: enough that a face turned from the sun still shows its plating
    amb: new Float32Array([0.15, 0.15, 0.22]),
    rim: new Float32Array([0.16, 0.2, 0.42])
  };

  var tex = { sky: null, planet: null, moon: null, ring: null, panel: null, atlas: null };
  var mesh = { sky: null, stars: null, starCount: 0, planet: null, moon: null, ring: null, halo: null, shield: null };
  var jobs = [];
  var stats = { bakeMs: 0, quickMs: 0, fullAt: 0, by: 'main', workMs: 0 };
  var ready = false;
  var full = false;
  var planetRot = new Float32Array(9);
  var moonRot = new Float32Array(9);
  var ringRot = new Float32Array(9);
  var planetOff = new Float32Array(3);
  var moonOff = new Float32Array(3);
  var farPlanes = new Float32Array(24);

  var SKY_FULL = 512;         // baked in a worker, where the time costs no frames
  var SKY_MAIN = 256;         // if it has to be the main thread
  var SKY_QUICK = 32;
  var PLANET_W = 1024;
  var MOON_W = 256;
  // Quick ones are power-of-two sizes: WebGL1 cannot sample a REPEAT texture that is not (it draws black).
  var PLANET_QUICK_W = 128;
  var MOON_QUICK_W = 64;

  /* ---------------- meshes ---------------- */

  function skyCube() {
    var v = new Float32Array([-1, -1, -1, 1, -1, -1, 1, 1, -1, -1, 1, -1, -1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1, 1]);
    var i = new Uint16Array([0, 1, 2, 0, 2, 3, 4, 6, 5, 4, 7, 6, 0, 4, 5, 0, 5, 1, 1, 5, 6, 1, 6, 2, 2, 6, 7, 2, 7, 3,
      3, 7, 4, 3, 4, 0]);
    var gl = R3.gl;
    var vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, v, gl.STATIC_DRAW);
    var ibo = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, i, gl.STATIC_DRAW);
    return { vbo: vbo, ibo: ibo, count: 36 };
  }

  /** A unit sphere, position + equirectangular uv, wound outward. Matches bake.js's mapping. */
  function sphere(seg, rings) {
    var verts = new Float32Array((seg + 1) * (rings + 1) * 5);
    var o = 0;
    for (var r = 0; r <= rings; r++) {
      var v = r / rings;
      var lat = (0.5 - v) * Math.PI;
      var cl = Math.cos(lat);
      var sl = Math.sin(lat);
      for (var s = 0; s <= seg; s++) {
        var u = s / seg;
        var lon = u * Math.PI * 2;
        verts[o++] = cl * Math.cos(lon);
        verts[o++] = sl;
        verts[o++] = cl * Math.sin(lon);
        verts[o++] = u;
        verts[o++] = v;
      }
    }
    var idx = new Uint16Array(seg * rings * 6);
    var k = 0;
    for (var r2 = 0; r2 < rings; r2++) {
      for (var s2 = 0; s2 < seg; s2++) {
        var a = r2 * (seg + 1) + s2;
        var b = a + 1;
        var c = b + seg + 1;
        var d = a + seg + 1;
        idx[k++] = a; idx[k++] = b; idx[k++] = c;
        idx[k++] = a; idx[k++] = c; idx[k++] = d;
      }
    }
    var m = R3.uploadRaw(verts, idx);
    m.tris = idx.length / 3;
    return m;
  }

  /**
   * The ring: an annulus in the planet's equatorial plane (y up), radii in planet radii. Where it
   * sweeps in toward the camera it thins out to nothing (uv.y), as a sheet of dust does close to; the
   * part that is gone is not in the mesh at all, so it costs no pixels. The camera never moves against
   * the far layer, so this is worked out once. Needs planetOff and ringRot.
   */
  function ringMesh(seg) {
    var ACROSS = 4;
    var row = ACROSS + 1;
    var verts = new Float32Array((seg + 1) * row * 5);
    var left = new Float32Array((seg + 1) * row);
    var o = 0;
    for (var s = 0; s <= seg; s++) {
      var a = (s / seg) * Math.PI * 2;
      var c = Math.cos(a);
      var n = Math.sin(a);
      for (var k0 = 0; k0 < row; k0++) {
        var u = k0 / ACROSS;
        var r = RING.inner + (RING.outer - RING.inner) * u;
        var x = c * r;
        var z = n * r;
        var px = ringRot[0] * x + ringRot[6] * z + planetOff[0];
        var py = ringRot[1] * x + ringRot[7] * z + planetOff[1];
        var pz = ringRot[2] * x + ringRot[8] * z + planetOff[2];
        var d = (Math.sqrt(px * px + py * py + pz * pz) - RING.gone) / (RING.whole - RING.gone);
        d = Math.max(0, Math.min(1, d));
        left[s * row + k0] = d * d * (3 - 2 * d);
        verts[o++] = x; verts[o++] = 0; verts[o++] = z; verts[o++] = u; verts[o++] = left[s * row + k0];
      }
    }
    var idx = [];
    for (var s2 = 0; s2 < seg; s2++) {
      for (var k1 = 0; k1 < ACROSS; k1++) {
        var i0 = s2 * row + k1;
        if (left[i0] + left[i0 + 1] + left[i0 + row] + left[i0 + row + 1] > 0.01) {
          idx.push(i0, i0 + 1, i0 + row + 1, i0, i0 + row + 1, i0 + row);
        }
      }
    }
    var m = R3.uploadRaw(verts, new Uint16Array(idx));
    m.tris = idx.length / 3;
    return m;
  }

  /**
   * The halo: an annulus around the planet's limb, square to the line of sight, vertex-coloured.
   * Bright and warm on the sun's side, a dim lava red round the night side, fading out into space.
   * It sits at the planet's centre, so the half inside the limb is hidden behind the planet by depth.
   */
  function haloMesh() {
    var seg = 96;
    var radii = [0.985, 1.025, 1.09, 1.2];
    var alpha = [1.0, 0.7, 0.24, 0.0];
    var P = PLANET.dir;
    var e1 = norm3(cross(P, [0, 1, 0]));
    var e2 = cross(e1, P);
    var rl = PLANET.R / Math.sqrt(1 - (PLANET.R / PLANET.dist) * (PLANET.R / PLANET.dist));
    // the sun's direction across the disc
    var sd = SUN[0] * P[0] + SUN[1] * P[1] + SUN[2] * P[2];
    var sp = norm3([SUN[0] - P[0] * sd, SUN[1] - P[1] * sd, SUN[2] - P[2] * sd]);
    var cx = P[0] * PLANET.dist;
    var cy = P[1] * PLANET.dist;
    var cz = P[2] * PLANET.dist;
    var buf = new ArrayBuffer((seg + 1) * radii.length * 20);
    var f = new Float32Array(buf);
    var u = new Uint8Array(buf);
    var n = 0;
    for (var s = 0; s <= seg; s++) {
      var a = (s / seg) * Math.PI * 2;
      var dx = e1[0] * Math.cos(a) + e2[0] * Math.sin(a);
      var dy = e1[1] * Math.cos(a) + e2[1] * Math.sin(a);
      var dz = e1[2] * Math.cos(a) + e2[2] * Math.sin(a);
      var lit = dx * sp[0] + dy * sp[1] + dz * sp[2];
      var day = Math.max(0, Math.min(1, (lit + 0.35) / 1.2));
      day = day * day * (3 - 2 * day);
      var R = 70 + 185 * day;
      var G = 14 + 130 * day;
      var B = 8 + 90 * day;
      var gain = 0.4 + 0.6 * day;
      for (var k = 0; k < radii.length; k++) {
        var rr = rl * radii[k];
        f[n * 5] = cx + dx * rr;
        f[n * 5 + 1] = cy + dy * rr;
        f[n * 5 + 2] = cz + dz * rr;
        var co = n * 20 + 16;
        u[co] = R;
        u[co + 1] = G;
        u[co + 2] = B;
        u[co + 3] = Math.round(255 * alpha[k] * gain);
        n++;
      }
    }
    var idx = new Uint16Array(seg * (radii.length - 1) * 6);
    var q = 0;
    for (var s2 = 0; s2 < seg; s2++) {
      for (var k2 = 0; k2 < radii.length - 1; k2++) {
        var i0 = s2 * radii.length + k2;
        var i1 = i0 + radii.length;
        idx[q++] = i0; idx[q++] = i1; idx[q++] = i1 + 1;
        idx[q++] = i0; idx[q++] = i1 + 1; idx[q++] = i0 + 1;
      }
    }
    var m = R3.uploadRaw(new Uint8Array(buf), idx);
    m.tris = idx.length / 3;
    return m;
  }

  function starMesh() {
    // 3600 before: the faint two thirds are painted into the sky now (Bake.starDust)
    var st = Bake.stars(1300);
    var gl = R3.gl;
    var vbo = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
    gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array(st.buf, 0, st.count * 20), gl.STATIC_DRAW);
    return { vbo: vbo, count: st.count };
  }

  /* ---------------- baking ---------------- */

  function now() {
    return performance.now();
  }

  function setPlanet(w, bytes, mip) {
    var old = tex.planet;
    tex.planet = R3.dataTexture(w, w / 2, bytes, { mip: mip, repeatS: true });
    if (old) {
      R3.gl.deleteTexture(old);
    }
  }

  function setMoon(w, bytes) {
    var old = tex.moon;
    tex.moon = R3.dataTexture(w, w / 2, bytes, { mip: true, repeatS: true });
    if (old) {
      R3.gl.deleteTexture(old);
    }
  }

  /** Quick textures (about half a second on the tablet) so the first frame is a real sky. */
  function bakeQuick() {
    var t0 = now();
    var faces = [];
    for (var f = 0; f < 6; f++) {
      faces.push(Bake.nebulaJob(f, SKY_QUICK, false).finish(now));
    }
    tex.sky = R3.cubeTexture(SKY_QUICK, faces, null);
    tex.planet = null;
    tex.moon = null;
    setPlanet(PLANET_QUICK_W, Bake.planetJob(PLANET_QUICK_W, PLANET_QUICK_W / 2).finish(now), false);
    setMoon(MOON_QUICK_W, Bake.moonJob(MOON_QUICK_W, MOON_QUICK_W / 2).finish(now));
    var rg = Bake.ringBytes();
    tex.ring = R3.dataTexture(rg.w, rg.h, rg.bytes, { mip: true });
    var pn = Bake.panelBytes();
    tex.panel = R3.dataTexture(pn.w, pn.h, pn.bytes, { mip: true, repeatS: true, repeatT: true });
    var rk = Bake.rockBytes();
    tex.rock = R3.dataTexture(rk.w, rk.h, rk.bytes, { mip: true, repeatS: true, repeatT: true });
    var at = Bake.atlasBytes();
    tex.atlas = R3.dataTexture(at.w, at.h, at.bytes, {});
    stats.quickMs = Math.round(now() - t0);
  }

  /*
   * The full-detail bakes: the planet and moon, then six faces of sky. Two workers take them off one
   * list; whatever arrives waits in `arrived` and goes to the GPU one texture a frame. If a worker
   * will not start, dies, or says nothing for longer than any one bake can take, the list goes to the
   * main thread instead, a few milliseconds a frame, at the smaller sky.
   */
  var arrived = [];
  var workers = [];
  var todo = [];
  var due = 0;                 // full-detail textures still to come
  var faceBytes = [];
  var bakeRun = 0;             // which init the workers belong to (a lost context starts another)
  var heardAt = 0;
  var SILENT_MS = 30000;

  function wanted(skySize) {
    var list = [{ kind: 'planet', size: PLANET_W }, { kind: 'sky', face: 4, size: skySize },
      { kind: 'moon', size: MOON_W }];
    var rest = [0, 5, 1, 2, 3];
    for (var i = 0; i < rest.length; i++) {
      list.push({ kind: 'sky', face: rest[i], size: skySize });
    }
    return list;
  }

  function stopWorkers() {
    for (var i = 0; i < workers.length; i++) {
      workers[i].terminate();
    }
    workers.length = 0;
  }

  /** Start the full-detail bakes. */
  function queueFull() {
    stopWorkers();
    jobs.length = 0;
    arrived.length = 0;
    faceBytes = [];
    full = false;
    bakeRun++;
    var run = bakeRun;
    var url = null;
    try {
      todo = wanted(SKY_FULL);
      due = todo.length;
      url = URL.createObjectURL(new Blob([Bake.workerSource()], { type: 'text/javascript' }));
      for (var i = 0; i < 2; i++) {
        startWorker(url, run);
      }
      stats.by = 'worker';
      heardAt = now();
    } catch (e) {
      bakeHere();
    }
  }

  function startWorker(url, run) {
    var w = new Worker(url);
    w.onmessage = function (e) {
      if (run !== bakeRun || stats.by !== 'worker') {
        return;
      }
      heardAt = now();
      stats.workMs += e.data.ms;
      arrived.push(e.data);
      if (todo.length) {
        w.postMessage([todo.shift()]);
      }
    };
    w.onerror = function () {
      if (run === bakeRun) {
        bakeHere();
      }
    };
    workers.push(w);
    w.postMessage([todo.shift()]);
  }

  /** The fallback: bake what has not arrived on this thread. */
  function bakeHere(skySize) {
    if (stats.by === 'main' && jobs.length) {
      return;
    }
    stopWorkers();
    stats.by = 'main';
    arrived.length = 0;
    faceBytes = [];
    jobs.length = 0;
    var list = wanted(skySize || SKY_MAIN);
    due = list.length;
    for (var i = 0; i < list.length; i++) {
      var q = list[i];
      var j = q.kind === 'sky' ? Bake.nebulaJob(q.face, q.size, true)
        : (q.kind === 'planet' ? Bake.planetJob(q.size, q.size / 2) : Bake.moonJob(q.size, q.size / 2));
      j.want = q;
      jobs.push(j);
    }
  }

  /** One finished bake to the GPU. The sky waits for all six faces, so it never shows half a swap. */
  function place(d) {
    due--;
    if (d.kind === 'planet') {
      setPlanet(d.size, d.bytes, true);
    } else if (d.kind === 'moon') {
      setMoon(d.size, d.bytes);
    } else {
      faceBytes[d.face] = d.bytes;
      for (var k = 0; k < 6; k++) {
        if (!faceBytes[k]) {
          return;
        }
      }
      var old = tex.sky;
      tex.sky = R3.cubeTexture(d.size, faceBytes, null);
      faceBytes = [];
      if (old) {
        R3.gl.deleteTexture(old);
      }
    }
  }

  /** Once a frame until isFull(): take in finished bakes, or run the fallback for up to `budget` ms. */
  function pump(budget) {
    var t0 = now();
    if (stats.by === 'worker') {
      if (arrived.length) {
        place(arrived.shift());
      } else if (due > 0 && t0 - heardAt > SILENT_MS) {
        bakeHere();
      }
    } else {
      while (jobs.length && now() - t0 < budget) {
        var j = jobs[0];
        j.step(Math.max(0.5, budget - (now() - t0)), now);
        if (j.done) {
          jobs.shift();
          place({ kind: j.want.kind, face: j.want.face, size: j.want.size, bytes: j.bytes });
        }
      }
      stats.bakeMs += now() - t0;
    }
    if (due <= 0 && !full) {
      full = true;
      stats.fullAt = now();
      stopWorkers();
    }
    return full;
  }

  /** For the harness: everything at full detail before this returns. */
  function finishNow() {
    if (!full) {
      bakeHere(SKY_FULL);
      pump(1e9);
    }
  }

  /** Bake progress 0..1 for the telemetry. */
  function progress() {
    return 1 - Math.max(0, due) / 8;
  }

  /* ---------------- set-up ---------------- */

  function init() {
    bakeQuick();
    mesh.sky = skyCube();
    mesh.stars = starMesh();
    mesh.planet = sphere(80, 44);
    mesh.moon = sphere(36, 18);
    mesh.shield = sphere(28, 14);
    mesh.halo = haloMesh();
    // Fixed placements.
    planetOff[0] = PLANET.dir[0] * PLANET.dist;
    planetOff[1] = PLANET.dir[1] * PLANET.dist;
    planetOff[2] = PLANET.dir[2] * PLANET.dist;
    moonOff[0] = MOON.dir[0] * MOON.dist;
    moonOff[1] = MOON.dir[1] * MOON.dist;
    moonOff[2] = MOON.dir[2] * MOON.dist;
    var up = PLANET.axis;
    var f0 = norm3(cross([1, 0, 0], up));
    var l0 = cross(up, f0);
    R3.basisMat3(ringRot, l0, up, f0, PLANET.R);
    mesh.ring = ringMesh(120);
    var mf = norm3(cross([1, 0, 0], [0, 1, 0.2]));
    R3.basisMat3(moonRot, norm3(cross([0, 1, 0.2], mf)), norm3([0, 1, 0.2]), mf, MOON.R);
    queueFull();
    ready = true;
  }

  /** The planet turns slowly about its axis (one turn in about 40 minutes). */
  function spinPlanet(t) {
    var a = (t / 2400) * Math.PI * 2;
    var up = PLANET.axis;
    var f0 = norm3(cross([1, 0, 0], up));
    var l0 = cross(up, f0);
    var c = Math.cos(a);
    var s = Math.sin(a);
    var f = [f0[0] * c + l0[0] * s, f0[1] * c + l0[1] * s, f0[2] * c + l0[2] * s];
    var l = [l0[0] * c - f0[0] * s, l0[1] * c - f0[1] * s, l0[2] * c - f0[2] * s];
    R3.basisMat3(planetRot, l, up, f, PLANET.R);
  }

  /* ---------------- drawing ---------------- */

  /**
   * Planet, moon, sky, stars, ring, halo - after the ships and the station, whose depth is already
   * there to hide them. `vp` is the far projection x view rotation. Adds its draws and triangles to
   * `fs`.
   */
  function drawFar(vp, t, pxScale, fs) {
    var gl = R3.gl;
    spinPlanet(t);
    gl.depthRange(0.7, 1.0);
    // ---- planet and moon ----
    gl.disable(gl.BLEND);
    gl.enable(gl.DEPTH_TEST);
    gl.depthMask(true);
    gl.enable(gl.CULL_FACE);
    gl.activeTexture(gl.TEXTURE0);
    var pr = R3.use(R3.progs.planet);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    gl.uniform3fv(pr.u.uSun, LIGHT.sun);
    gl.uniform3f(pr.u.uSunCol, 1.25, 1.12, 1.0);
    gl.uniform3f(pr.u.uAmb, 0.035, 0.012, 0.01);
    gl.uniform3f(pr.u.uAtmDay, 1.0, 0.66, 0.42);
    gl.uniform3f(pr.u.uAtmNight, 0.34, 0.06, 0.03);
    gl.uniform1f(pr.u.uLavaGain, 1);
    gl.uniform3f(pr.u.uLava, 2.4, 1.7, 1.25);
    gl.uniform1i(pr.u.uTex, 0);
    gl.uniformMatrix3fv(pr.u.uRot, false, planetRot);
    gl.uniform3fv(pr.u.uOff, planetOff);
    R3.frustum(farPlanes, vp);
    if (R3.sphereVisible(farPlanes, planetOff[0], planetOff[1], planetOff[2], PLANET.R)) {
      gl.bindTexture(gl.TEXTURE_2D, tex.planet);
      gl.bindBuffer(gl.ARRAY_BUFFER, mesh.planet.vbo);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.planet.ibo);
      R3.bindPosUV();
      gl.drawElements(gl.TRIANGLES, mesh.planet.count, gl.UNSIGNED_SHORT, 0);
      fs.draws++;
      fs.tris += mesh.planet.tris;
    }
    // the moon: grey rock, no lava, no air
    if (R3.sphereVisible(farPlanes, moonOff[0], moonOff[1], moonOff[2], MOON.R)) {
      gl.uniform3f(pr.u.uAmb, 0.03, 0.025, 0.035);
      gl.uniform3f(pr.u.uAtmDay, 0.06, 0.05, 0.05);
      gl.uniform3f(pr.u.uAtmNight, 0.0, 0.0, 0.0);
      gl.uniform1f(pr.u.uLavaGain, 0);
      gl.uniformMatrix3fv(pr.u.uRot, false, moonRot);
      gl.uniform3fv(pr.u.uOff, moonOff);
      gl.bindTexture(gl.TEXTURE_2D, tex.moon);
      gl.bindBuffer(gl.ARRAY_BUFFER, mesh.moon.vbo);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.moon.ibo);
      R3.bindPosUV();
      gl.drawElements(gl.TRIANGLES, mesh.moon.count, gl.UNSIGNED_SHORT, 0);
      fs.draws++;
      fs.tris += mesh.moon.tris;
    }
    // ---- sky: at the far plane exactly, so LEQUAL leaves it only the untouched pixels ----
    gl.depthMask(false);
    gl.disable(gl.CULL_FACE);
    gl.disable(gl.BLEND);
    pr = R3.use(R3.progs.sky);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    gl.uniform1i(pr.u.uSky, 0);
    gl.bindTexture(gl.TEXTURE_CUBE_MAP, tex.sky);
    gl.bindBuffer(gl.ARRAY_BUFFER, mesh.sky.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.sky.ibo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 12, 0);
    gl.drawElements(gl.TRIANGLES, mesh.sky.count, gl.UNSIGNED_SHORT, 0);
    fs.draws++;
    fs.tris += 12;
    // ---- stars ----
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE);
    pr = R3.use(R3.progs.star);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    gl.uniform1f(pr.u.uPx, pxScale);
    gl.uniform1f(pr.u.uT, t % 1000);
    gl.uniform1i(pr.u.uTex, 0);
    var fc = Bake.cellUV(Bake.CELL.FLARE);
    gl.uniform4f(pr.u.uCell, fc[0] / 255, fc[1] / 255, (fc[2] - fc[0]) / 255, (fc[3] - fc[1]) / 255);
    gl.bindTexture(gl.TEXTURE_2D, tex.atlas);
    gl.bindBuffer(gl.ARRAY_BUFFER, mesh.stars.vbo);
    R3.bindFx();
    gl.drawArrays(gl.POINTS, 0, mesh.stars.count);
    fs.draws++;
    // ---- ring and halo: blended, tested against the planet, not written ----
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    pr = R3.use(R3.progs.ring);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    gl.uniformMatrix3fv(pr.u.uRot, false, ringRot);
    gl.uniform3fv(pr.u.uOff, planetOff);
    gl.uniform3fv(pr.u.uSun, LIGHT.sun);
    gl.uniform3fv(pr.u.uSunF, LIGHT.sun);
    gl.uniform3f(pr.u.uSunCol, 1.1, 1.0, 0.92);
    gl.uniform1f(pr.u.uInvR, 1 / PLANET.R);
    gl.uniform1i(pr.u.uTex, 0);
    gl.bindTexture(gl.TEXTURE_2D, tex.ring);
    gl.bindBuffer(gl.ARRAY_BUFFER, mesh.ring.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.ring.ibo);
    R3.bindPosUV();
    gl.drawElements(gl.TRIANGLES, mesh.ring.count, gl.UNSIGNED_SHORT, 0);
    fs.draws++;
    fs.tris += mesh.ring.tris;
    pr = R3.use(R3.progs.glow);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    gl.uniform3f(pr.u.uOff, 0, 0, 0);
    gl.bindBuffer(gl.ARRAY_BUFFER, mesh.halo.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.halo.ibo);
    R3.bindFx();
    gl.drawElements(gl.TRIANGLES, mesh.halo.count, gl.UNSIGNED_SHORT, 0);
    fs.draws++;
    fs.tris += mesh.halo.tris;
    gl.depthMask(true);
    gl.disable(gl.BLEND);
  }

  /**
   * How much of the sun shows, 0..1: hidden behind the planet's disc (the sun never sits behind the
   * moon from anywhere the station's loop goes).
   */
  function sunVisible() {
    var d = SUN[0] * PLANET.dir[0] + SUN[1] * PLANET.dir[1] + SUN[2] * PLANET.dir[2];
    var ang = Math.acos(Math.max(-1, Math.min(1, d)));
    var limb = Math.asin(PLANET.R / PLANET.dist);
    return Math.max(0, Math.min(1, (ang - limb) / 0.02));
  }

  return {
    init: init,
    pump: pump,
    finishNow: finishNow,
    progress: progress,
    drawFar: drawFar,
    sunVisible: sunVisible,
    LIGHT: LIGHT,
    PLANET: PLANET,
    SUN: SUN,
    tex: tex,
    mesh: mesh,
    stats: stats,
    isReady: function () { return ready; },
    isFull: function () { return full; },
    farTris: function () {
      return 12 + mesh.planet.tris + mesh.moon.tris + mesh.ring.tris + mesh.halo.tris;
    }
  };
})();
