'use strict';

/**
 * The far layer and the sky: the nebula cube, the stars, the lava planet with its halo and ring,
 * and the moon - and the baking that feeds them. Drawn first each frame with its own projection
 * (near 20 km, far 300 km) into the back 30% of the depth range, so it never fights the station
 * and the ships for depth precision.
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
  var RING = { inner: 1.38, outer: 2.05 };

  var LIGHT = {
    sun: new Float32Array(SUN),
    sunCol: new Float32Array([1.18, 1.06, 0.92]),
    // the planet's lava lights everything from below and behind it, warm and dim
    fill: new Float32Array(norm3([0.34, -0.7, 0.62])),
    fillCol: new Float32Array([0.26, 0.1, 0.045]),
    // starlight and nebula glow: enough that a face turned from the sun still shows its plating
    amb: new Float32Array([0.13, 0.13, 0.19]),
    rim: new Float32Array([0.16, 0.2, 0.42])
  };

  var tex = { sky: null, planet: null, moon: null, ring: null, panel: null, atlas: null };
  var mesh = { sky: null, stars: null, starCount: 0, planet: null, moon: null, ring: null, halo: null, shield: null };
  var jobs = [];
  var stats = { bakeMs: 0, quickMs: 0, fullAt: 0 };
  var ready = false;
  var full = false;
  var planetRot = new Float32Array(9);
  var moonRot = new Float32Array(9);
  var ringRot = new Float32Array(9);
  var planetOff = new Float32Array(3);
  var moonOff = new Float32Array(3);
  var tmp3 = [0, 0, 0];

  var SKY_FULL = 256;
  var SKY_QUICK = 32;
  var PLANET_W = 1024;
  var PLANET_QUICK_W = 256;   // power of two: WebGL1 cannot sample a REPEAT texture that is not (it draws black)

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

  /** The ring: an annulus in the planet's equatorial plane (y up), radii in planet radii. */
  function ringMesh(seg) {
    var verts = new Float32Array((seg + 1) * 2 * 5);
    var o = 0;
    for (var s = 0; s <= seg; s++) {
      var a = (s / seg) * Math.PI * 2;
      var c = Math.cos(a);
      var n = Math.sin(a);
      verts[o++] = c * RING.inner; verts[o++] = 0; verts[o++] = n * RING.inner; verts[o++] = 0; verts[o++] = 0;
      verts[o++] = c * RING.outer; verts[o++] = 0; verts[o++] = n * RING.outer; verts[o++] = 1; verts[o++] = 0;
    }
    var idx = new Uint16Array(seg * 6);
    var k = 0;
    for (var s2 = 0; s2 < seg; s2++) {
      var i0 = s2 * 2;
      idx[k++] = i0; idx[k++] = i0 + 1; idx[k++] = i0 + 3;
      idx[k++] = i0; idx[k++] = i0 + 3; idx[k++] = i0 + 2;
    }
    var m = R3.uploadRaw(verts, idx);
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
    var st = Bake.stars(3600);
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

  /** Quick textures (a fraction of a second even on the tablet) so the first frame is a real sky. */
  function bakeQuick() {
    var t0 = now();
    var faces = [];
    for (var f = 0; f < 6; f++) {
      faces.push(Bake.nebulaJob(f, SKY_QUICK).finish(now));
    }
    tex.sky = R3.cubeTexture(SKY_QUICK, faces, null);
    var pq = Bake.planetJob(PLANET_QUICK_W, PLANET_QUICK_W / 2).finish(now);
    tex.planet = R3.dataTexture(PLANET_QUICK_W, PLANET_QUICK_W / 2, pq, { mip: false, repeatS: true });
    var mq = Bake.moonJob(256, 128).finish(now);
    tex.moon = R3.dataTexture(256, 128, mq, { mip: true, repeatS: true });
    var rg = Bake.ringBytes();
    tex.ring = R3.dataTexture(rg.w, rg.h, rg.bytes, {});
    var pn = Bake.panelBytes();
    tex.panel = R3.dataTexture(pn.w, pn.h, pn.bytes, { mip: true, repeatS: true, repeatT: true });
    var at = Bake.atlasBytes();
    tex.atlas = R3.dataTexture(at.w, at.h, at.bytes, {});
    stats.quickMs = Math.round(now() - t0);
  }

  /** Queue the full-detail bakes; pump() runs them a few milliseconds a frame. */
  function queueFull() {
    jobs.length = 0;
    var faceBytes = [];
    for (var f = 0; f < 6; f++) {
      (function (face) {
        var j = Bake.nebulaJob(face, SKY_FULL);
        j.onDone = function () {
          faceBytes[face] = j.bytes;
          var all = true;
          for (var k = 0; k < 6; k++) {
            if (!faceBytes[k]) {
              all = false;
            }
          }
          if (all) {
            // a new texture object, so a sky drawn mid-swap never samples a half-sized face
            var old = tex.sky;
            tex.sky = R3.cubeTexture(SKY_FULL, faceBytes, null);
            if (old) {
              R3.gl.deleteTexture(old);
            }
          }
        };
        jobs.push(j);
      })(f);
    }
    var pj = Bake.planetJob(PLANET_W, PLANET_W / 2);
    pj.onDone = function () {
      var old = tex.planet;
      tex.planet = R3.dataTexture(PLANET_W, PLANET_W / 2, pj.bytes, { mip: true, repeatS: true });
      if (old) {
        R3.gl.deleteTexture(old);
      }
    };
    // The planet first: it is the bigger visible upgrade.
    jobs.unshift(pj);
  }

  /** Run queued bakes for up to `budget` ms. True once everything is at full detail. */
  function pump(budget) {
    var t0 = now();
    while (jobs.length && now() - t0 < budget) {
      var j = jobs[0];
      j.step(Math.max(0.5, budget - (now() - t0)), now);
      if (j.done) {
        jobs.shift();
        if (j.onDone) {
          j.onDone();
        }
      }
    }
    stats.bakeMs += now() - t0;
    if (!jobs.length && !full) {
      full = true;
      stats.fullAt = now();
    }
    return full;
  }

  /** Bake progress 0..1 for the splash. */
  function progress() {
    var total = 7;
    var left = 0;
    for (var i = 0; i < jobs.length; i++) {
      left += 1 - jobs[i].row / jobs[i].h;
    }
    return 1 - left / total;
  }

  /* ---------------- set-up ---------------- */

  function init() {
    bakeQuick();
    mesh.sky = skyCube();
    mesh.stars = starMesh();
    mesh.planet = sphere(80, 44);
    mesh.moon = sphere(36, 18);
    mesh.shield = sphere(28, 14);
    mesh.ring = ringMesh(160);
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
   * Sky, stars, planet, moon, ring, halo. `vp` is the far projection x view rotation. Returns the
   * draw calls and triangles it submitted into `fs`.
   */
  function drawFar(vp, t, pxScale, fs) {
    var gl = R3.gl;
    spinPlanet(t);
    gl.depthRange(0.7, 1.0);
    // ---- sky ----
    gl.disable(gl.DEPTH_TEST);
    gl.depthMask(false);
    gl.disable(gl.CULL_FACE);
    gl.disable(gl.BLEND);
    var pr = R3.use(R3.progs.sky);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    gl.uniform1i(pr.u.uSky, 0);
    gl.activeTexture(gl.TEXTURE0);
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
    // ---- planet and moon ----
    gl.disable(gl.BLEND);
    gl.enable(gl.DEPTH_TEST);
    gl.depthMask(true);
    gl.enable(gl.CULL_FACE);
    pr = R3.use(R3.progs.planet);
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
    gl.bindTexture(gl.TEXTURE_2D, tex.planet);
    gl.bindBuffer(gl.ARRAY_BUFFER, mesh.planet.vbo);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.planet.ibo);
    R3.bindPosUV();
    gl.drawElements(gl.TRIANGLES, mesh.planet.count, gl.UNSIGNED_SHORT, 0);
    fs.draws++;
    fs.tris += mesh.planet.tris;
    // the moon: grey rock, no lava, no air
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
    // ---- ring and halo: blended, tested against the planet, not written ----
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.depthMask(false);
    gl.disable(gl.CULL_FACE);
    pr = R3.use(R3.progs.ring);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    gl.uniformMatrix3fv(pr.u.uRot, false, ringRot);
    gl.uniform3fv(pr.u.uOff, planetOff);
    gl.uniform3fv(pr.u.uSun, LIGHT.sun);
    gl.uniform3fv(pr.u.uSunF, LIGHT.sun);
    gl.uniform3f(pr.u.uSunCol, 1.1, 1.0, 0.92);
    gl.uniform1f(pr.u.uR2, PLANET.R * PLANET.R);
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
