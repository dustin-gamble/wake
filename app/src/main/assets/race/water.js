'use strict';

/**
 * The water, from RIVER EXPLORER's (river/water.js). A low-resolution mirror picture (sky, hills, banks and the big trees) is drawn first,
 * upside down through the same lens, and the water looks it up where it is on the screen, pushed about by
 * two layers of ripples. Each lane has its own wind and current, and shows them. The lower the quality level, the smaller the mirror and
 * the less is drawn in it; looking it up costs the water less than working the reflection out would.
 */
var Water = (function () {
  var mir = null;                    // the mirror's target
  var run = 0;                       // metres the current has carried the water since the page opened
  var flow = 0.6;
  var decal = null;
  var DECALS = 130;

  var VS = VS_HP + 'attribute vec3 aPos;\nattribute vec4 aNor;\nattribute vec4 aS;\nattribute vec2 aT;\n'
    + 'uniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec4 uRun;\nuniform vec4 uRough;\nuniform vec4 uSunR;\n' + 'FOG_HERE'
    + 'varying HP vec4 vUV;\nvarying HP vec4 vFo;\nvarying HP vec4 vP;\nvarying HP vec3 vScr;\nvarying vec4 vS;\nvarying vec4 vFog;\nvarying HP vec4 vL;\n'
    // aNor: how steep the surface is up the river and across it, how much it heaves, and 1 on the fall of a weir.
    + 'void main() {\n  vec3 p = aPos + uOff;\n  vec2 q = aT * vec2(0.03125, 0.0078125);\n'
    + '  p.y += aNor.z * 0.5 * sin(uRough.x + q.x * 1.7 + q.y * 1.3);\n  gl_Position = uVP * vec4(p, 1.0);\n  vec2 sl = aNor.xy * 1.6;\n'
    // q: metres up the stretch, metres across. Every factor of q.x times 400 is a whole number, so stretches join.
    + '  vUV = vec4(q.x * 0.145 + q.y * 0.055 + uRun.x, q.y * 0.105 - q.x * 0.0225, q.x * 0.31 - q.y * 0.17 + uRun.y, q.y * 0.24 + q.x * 0.10 + uRun.y * 0.3);\n'
    + '  vFo = vec4(q.y * 0.13, q.x * 0.0525 + uRun.z, q.y * 0.045 + 0.3, q.x * 0.0125 + uRun.w);\n'
    // On a fall the picture hangs in long streaks and drops.
    + '  if (aNor.w > 0.5) { vFo.xy = vec2(q.y * 0.31, q.x * 0.085 + uRough.y); }\n'
    // White water is a heap of something, not paint: the side away from the light is in shade.
    + '  float li = (uSunR.y - sl.x * uSunR.x - sl.y * uSunR.z) / sqrt(1.0 + dot(sl, sl));\n'
    + '  vP = vec4(p, 1.0 + uSunR.w * clamp(li - uSunR.y, -0.5, 0.5) - 0.10 * clamp(length(sl), 0.0, 1.0));\n'
    + '  vScr = gl_Position.xyw;\n  vS = aS;\n  vL = vec4(q, sl);\n'
    + '  vFog = vec4(fogCol(p / max(length(p), 0.01)), fogAmt(p));\n}\n';

  var FS = FS_HP + 'uniform sampler2D uTex;\nuniform sampler2D uFoamT;\nuniform sampler2D uMir;\nuniform sampler2D uSh;\n'
    + 'uniform vec3 fSun;\nuniform vec3 fSunC;\nuniform vec3 fDeep;\nuniform vec3 fBed;\nuniform vec3 fFoam;\nuniform vec4 fK;\nuniform vec4 fDir;\nuniform vec4 fIce;\n'
    + 'varying HP vec4 vUV;\nvarying HP vec4 vFo;\nvarying HP vec4 vP;\nvarying HP vec3 vScr;\nvarying vec4 vS;\nvarying vec4 vFog;\nvarying HP vec4 vL;\n'
    + 'void main() {\n'
    + '  vec3 a = texture2D(uTex, vUV.xy).rgb - 0.5;\n  vec3 b = texture2D(uTex, vUV.zw).rgb - 0.5;\n  vec3 w = texture2D(uSh, vFo.zw).rgb;\n'
    + '  HP float d = length(vP.xyz);\n  vec3 v = vP.xyz / d;\n'
    // Slicks and cat's-paws: long lanes where the ripples lie down or stand up.
    + '  float rough = fK.x * (0.35 + 1.5 * w.g) + vS.g * 1.2;\n'
    + '  float up = (a.r + b.r * 0.8) * rough;\n  float ac = (a.g * 0.9 + b.g * 1.1) * rough;\n'
    + '  float tilt = vL.z * fIce.y;\n  float down = -v.y;\n  float c = clamp(down + up * 0.34 + tilt * 0.9, 0.02, 1.0);\n  float x = 1.0 - c;\n  float x2 = x * x;\n  float fr = 0.035 + 0.90 * x2 * x2 * x;\n'
    + '  float near = clamp(1.0 - d * 0.02, 0.0, 1.0);\n'
    + '  vec3 sky;\n'
    + '  HP vec2 m = vScr.xy / vScr.z * 0.5 + 0.5;\n'
    + '  float k = 0.22 + 0.78 * clamp(d * 0.05, 0.0, 1.0);\n'
    + '  m += vec2(ac * 0.055 * k, ((up + clamp(tilt, -0.35, 0.35)) * 0.17 - 0.018 * rough) * k * fK.y);\n  sky = texture2D(uMir, clamp(m, 0.003, 0.997), 2.4 * clamp(1.15 - d * 0.035, 0.0, 1.0)).rgb;\n'
    // The water: brown-green and clear at your feet, the bed showing through where it is shallow.
    + '  float deep = vS.r;\n  vec3 body = mix(fBed * (0.75 + 0.9 * w.b * w.r + (a.b + b.b) * 0.5), fDeep, clamp(deep * 2.4 + 0.12 - near * 0.10, 0.0, 1.0));\n'
    + '  body *= 1.0 + 0.55 * b.b + 0.35 * a.b;\n'
    + '  vec3 col = mix(body, sky, fr);\n'
    // The sun, or the moon, broken up in it.
    + '  vec3 h = fSun - v;\n  vec2 need = h.xz / max(h.y, 0.02);\n  vec2 sl = fDir.zw * up + fDir.xy * ac;\n  vec2 q = need + sl * 1.7;\n  float mm = dot(need, need);\n'
    // (Close to the lens a ripple is wider than a glint: a narrow one would draw round its edge, in loops. There it is a soft patch.)
    + '  float nr = clamp(1.30 - d * 0.075, 0.0, 1.0);\n  float gl1 = clamp(1.0 - dot(q, q) * (15.0 - 10.5 * nr), 0.0, 1.0) * (1.0 - 0.45 * nr);\n  float broad = 1.0 / (1.0 + 7.0 * mm);\n'
    + '  float crest = clamp((a.b + b.b) * 2.4 + 0.05, 0.0, 1.0);\n'
    + '  col += fSunC * (gl1 * gl1 * (0.35 + 0.15 * nr + (1.5 - 1.15 * nr) * crest) * broad + broad * broad * 0.05);\n'
    // White water: lace where it is thin, solid where it is thick, dragged out along the current.
    + '  vec3 f = texture2D(uFoamT, vFo.xy).rgb;\n'
    // Broken water churns in clots; elsewhere what foam there is is drawn out along the current.
    + '  if (vS.g > 0.01) { f = mix(f, texture2D(uFoamT, vec2(vL.y * 0.19 + 0.13, vFo.y * 3.0)).rgb, vS.g * 0.85); }\n'
    + '  float str = clamp((w.r - 0.70) * 2.4, 0.0, 1.0) * 0.20 * fK.z;\n'
    + '  float dens = vS.b * (0.72 + 0.60 * w.b) + str * clamp(1.0 - abs(deep - 0.5) * 1.6, 0.0, 1.0);\n'
    + '  float lace = mix(f.r, f.g, clamp(dens * 1.2 - 0.3, 0.0, 1.0));\n'
    + '  float foam = clamp((lace - 1.0 + dens * 1.45) * 2.2, 0.0, 1.0);\n'
    + '  col = mix(col, fFoam * (0.70 + 0.38 * f.g + 0.25 * b.b) * vP.w, foam * 0.95);\n'
    // Falling: glass where it bends over the sill, then streaks, then white.
    + '  col = mix(col, fFoam * (0.46 + 0.38 * f.r + 0.34 * f.g + 0.14 * vS.a), clamp((f.r * 0.8 + f.g * 0.4 - 1.05 + vS.a * 1.75) * 1.7, 0.0, 1.0) * step(0.004, vS.a));\n'
    // Ice grows out from the banks: a shelf that follows them, its edge broken by the lace. (Big soft noise made spilt milk.)
    + '  if (fIce.x > 0.0) {\n    float ed = fIce.x * (1.0 - deep) * 0.86 + (w.r - 0.60) * 0.30 + (w.b - 0.5) * 0.16 + (f.r - 0.45) * 0.34 - vS.g;\n'
    + '    float pl = clamp((ed - 0.66) * 14.0, 0.0, 1.0);\n    float rim = pl * clamp(1.0 - (ed - 0.70) * 9.0, 0.0, 1.0);\n'
    + '    vec3 ice = fFoam * (0.60 + 0.24 * f.g - 0.22 * clamp(f.r * 2.4 - 1.5, 0.0, 1.0)) * vec3(0.90, 0.97, 1.0);\n    ice = mix(ice, sky, 0.22 * x2 * x2);\n    col = mix(col, ice + rim * 0.14, pl * 0.95);\n  }\n'
    + '  gl_FragColor = vec4(mix(col, vFog.rgb, vFog.a), 1.0);\n}\n';

  /* White water lying on the river: wakes, puddles, the boil under a fall. uv runs over the patch; the lace runs over the river. */
  var DVS = VS_HP + 'attribute vec3 aPos;\nattribute vec4 aUV;\nattribute vec4 aCol;\nuniform mat4 uVP;\nuniform vec4 uRun;\nFOG_HERE'
    + 'varying HP vec4 vUV;\nvarying vec4 vCol;\nvarying vec4 vFog;\n'
    + 'void main() {\n  gl_Position = uVP * vec4(aPos, 1.0);\n  vUV = aUV;\n  vCol = aCol;\n  vFog = vec4(fogCol(aPos / max(length(aPos), 0.01)), fogAmt(aPos));\n}\n';
  var DFS = FS_HP + 'uniform sampler2D uFoamT;\nuniform vec3 fFoam;\nvarying HP vec4 vUV;\nvarying vec4 vCol;\nvarying vec4 vFog;\n'
    + 'void main() {\n  vec3 f = texture2D(uFoamT, vUV.zw).rgb;\n  vec2 c = vUV.xy;\n  float k;\n'
    // vCol.r picks the shape: 0 a soft round patch, 0.25 a V of wake opening down the patch, 0.5 a ring, 0.75 a long wedge along one side.
    + '  if (vCol.r < 0.12) {\n    float r = length(c);\n    k = clamp(1.25 - r * 1.25, 0.0, 1.0);\n'
    + '  } else if (vCol.r < 0.37) {\n    float y = c.y * 0.5 + 0.5;\n    float arm = abs(abs(c.x) - (0.16 + 0.70 * y));\n    k = clamp(1.0 - arm * (7.0 - 4.2 * y), 0.0, 1.0) * (1.0 - y * y) + clamp(1.0 - abs(c.x) * (3.2 - y), 0.0, 1.0) * (1.0 - y) * 0.9;\n    k *= smoothstep(-1.0, -0.82, c.y);\n'
    + '  } else if (vCol.r < 0.62) {\n    float r = length(c);\n    k = clamp(1.0 - abs(r - 0.80) * 6.0, 0.0, 1.0) * (0.50 + 0.42 * f.g);\n'
    + '  } else {\n    k = clamp(1.0 - abs(c.x) * 1.1, 0.0, 1.0) * clamp(1.0 - abs(c.y), 0.0, 1.0) * 1.5;\n  }\n'
    + '  float dens = k * vCol.g * 1.25;\n  float lace = mix(f.r, f.g, clamp(dens * 1.2 - 0.42, 0.0, 1.0));\n  float al = clamp((lace - 1.0 + dens * 1.6) * 2.2, 0.0, 1.0);\n'
    + '  vec3 col = fFoam * (0.70 + 0.36 * f.g);\n'
    // vCol.b: paint on the water, for what the game has to say there (0 none, 1/2 the way is clear, 3/4 the short water, 1 keep off).
    + '  if (vCol.b > 0.25) { al = k * vCol.g * (0.35 + 0.75 * f.g); col = vCol.b > 0.9 ? vec3(1.0, 0.36, 0.26) : vCol.b > 0.65 ? vec3(1.0, 0.78, 0.20) : vec3(0.20, 0.86, 0.74); }\n'
    + '  gl_FragColor = vec4(mix(col, vFog.rgb, vFog.a), al * vCol.a * (1.0 - 0.6 * vFog.a));\n}\n';

  function init() {
    var F = R3.FOG_U;
    var U = ['uVP', 'uOff', 'uRun', 'uRough', 'uSunR', 'uTex', 'uFoamT', 'uMir', 'uSh', 'fSun', 'fSunC', 'fDeep', 'fBed', 'fFoam', 'fK', 'fDir', 'fIce'].concat(F);
    var vs = VS.replace('FOG_HERE', R3.FOG_GLSL);
    P.water = R3.program(vs, FS, ['aPos', 'aNor', 'aS', 'aT'], U);
    P.foam = R3.program(DVS.replace('FOG_HERE', R3.FOG_GLSL), DFS, ['aPos', 'aUV', 'aCol'], ['uVP', 'uRun', 'uFoamT', 'fFoam'].concat(F));
    mir = null;
    decal = { f: new Float32Array(DECALS * 6 * 8), b: null, n: 0, vbo: gl.createBuffer() };
    decal.b = new Uint8Array(decal.f.buffer);
    gl.bindBuffer(gl.ARRAY_BUFFER, decal.vbo);
    gl.bufferData(gl.ARRAY_BUFFER, decal.f.byteLength, gl.DYNAMIC_DRAW);
  }

  function step(dt, current) {
    flow = current;
    run += (current * 1.0 + 0.10) * dt;
    if (run > 40000) {
      run -= 40000;
    }
    decal.n = 0;
  }

  /* ---------------- the mirror ---------------- */

  function target() {
    // Powers of two, for the smaller sizes. A reflection is drawn out down the water, so it is its height that can be spared.
    var w = quality.level >= 5 ? 1024 : quality.level >= 2 ? 512 : 256;
    var h = quality.level === 2 ? 128 : w >> 1;
    mir = Picture.target(w, h, mir, true);
    if (!mir.soft) {
      // Close by, a thin thing (an oar, the line along a hull) in a mirror that ripples is a tangle of outlines: there the smaller sizes of the picture are read.
      mir.soft = true;
      gl.bindTexture(gl.TEXTURE_2D, mir.tex);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
    }
  }

  var vpm = new Float32Array(16);
  var vps = new Float32Array(16);
  /** Draws the world upside down about the water into the mirror; `scene(vp, vpSky)` does the drawing. */
  function mirror(vp, level, scene) {
    target();
    for (var i = 0; i < 4; i++) {
      // y -> 2 * level - y, for a camera at the origin.
      vpm[i] = vps[i] = vp[i];
      vpm[4 + i] = vps[4 + i] = -vp[4 + i];
      vpm[8 + i] = vps[8 + i] = vp[8 + i];
      vpm[12 + i] = vp[12 + i] + vp[4 + i] * 2 * level;
      vps[12 + i] = vp[12 + i];
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, mir.fb);
    gl.viewport(0, 0, mir.w, mir.h);
    gl.depthMask(true);
    gl.clear(gl.DEPTH_BUFFER_BIT | gl.COLOR_BUFFER_BIT);
    scene(vpm, vps);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, mir.tex);
    gl.generateMipmap(gl.TEXTURE_2D);
  }

  /* ---------------- the surface ---------------- */

  var lit = 1;

  function shade(C, k) {
    tmp[0] = C[0] * lit * k;
    tmp[1] = C[1] * lit * k;
    tmp[2] = C[2] * (lit * 0.8 + lum.sky[2] * 0.3) * k;
    return tmp;
  }

  var deepC = [[0.045, 0.085, 0.060], [0.040, 0.075, 0.048], [0.058, 0.066, 0.036], [0.024, 0.060, 0.078]];
  var bedC = [[0.34, 0.30, 0.17], [0.32, 0.29, 0.16], [0.36, 0.25, 0.12], [0.26, 0.27, 0.25]];
  var tmp = [0, 0, 0];

  function begin(vp) {
    var pr = R3.use(P.water);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    setFog(pr);
    gl.uniform4f(u.uRun, (run * 0.145) % 1, (run * 0.31 + Stage.seconds * 0.06) % 1, (run * 0.0525) % 1, (run * 0.0125) % 1);
    gl.uniform4f(u.uRough, (Stage.seconds * 3.4) % 6.2832, (Stage.seconds * 0.42) % 1, 0, 0);
    var rs = Math.sin(cam.river) * G.d;
    var rc = Math.cos(cam.river) * G.d;
    gl.uniform4f(u.uSunR, light.sun[0] * rs - light.sun[2] * rc, light.sun[1], light.sun[0] * rc + light.sun[2] * rs, 0.75 * (1 - 0.8 * smoothstep(0.3, 0.9, lum.cover)));
    bindTex(1, Tex.foam, u.uFoamT);
    bindTex(3, Tex.shade, u.uSh);
    bindTex(2, mir.tex, u.uMir);
    bindTex(0, Tex.sea, u.uTex);
    gl.uniform3fv(u.fSun, light.sun);
    var gk = (lum.moon ? 1.5 : 1.15 + 0.6 * lum.low) * (1 - smoothstep(0.3, 0.9, lum.cover) * 0.9) * (1 - fogView.amount * 0.6);
    gl.uniform3f(u.fSunC, lum.sun[0] * gk, lum.sun[1] * gk, lum.sun[2] * gk);
    lit = lum.sky[0] * 0.7 + lum.sky[1] * 0.7 + (lum.sun[0] + lum.sun[1]) * 0.35 * Math.max(0.25, light.sun[1]);
    gl.uniform3fv(u.fDeep, shade(deepC[season], 1.9));
    gl.uniform3fv(u.fBed, shade(bedC[season], 0.85));
    gl.uniform3fv(u.fFoam, lum.foam);
    gl.uniform4f(u.fK, lum.wind, 1, clamp(0.35 + flow * 0.9, 0, 1.2), 0);
    gl.uniform4f(u.fDir, Math.cos(cam.river), Math.sin(cam.river), Math.sin(cam.river), -Math.cos(cam.river));
    gl.uniform4f(u.fIce, SE.ice, G.d, 0, 0);
    return pr;
  }

  /* ---------------- foam patches ---------------- */

  /**
   * One patch of white water, camera-relative: middle, half width along (ax, az), half length along (bx, bz).
   * shape 0 round, 1 wake V (opening along +b), 2 ring, 3 streak. key: 0 white, 1 clear way, 2 danger.
   */
  function patch(x, y, z, ax, az, bx, bz, shape, dens, alpha, key, roll) {
    var n = decal.n;
    if (n >= DECALS || alpha < 0.01) {
      return;
    }
    decal.n = n + 1;
    var f = decal.f;
    var b = decal.b;
    var la = Math.sqrt(ax * ax + az * az);
    var lb = Math.sqrt(bx * bx + bz * bz);
    for (var k = 0; k < 6; k++) {
      var sx = k === 0 || k === 3 || k === 5 ? -1 : 1;
      var sy = k === 0 || k === 1 || k === 3 ? -1 : 1;
      var o = (n * 6 + k) * 8;
      f[o] = x + ax * sx + bx * sy;
      f[o + 1] = y;
      f[o + 2] = z + az * sx + bz * sy;
      f[o + 3] = sx;
      f[o + 4] = sy;
      f[o + 5] = sx * la * 0.16 + roll * 0.37;
      f[o + 6] = sy * lb * 0.11 - roll;
      b[o * 4 + 28] = shape * 64;
      b[o * 4 + 29] = clamp(dens, 0, 1) * 255;
      b[o * 4 + 30] = key * 127;
      b[o * 4 + 31] = clamp(alpha, 0, 1) * 255;
    }
  }

  function drawPatches(vp) {
    if (!decal.n) {
      return;
    }
    var pr = R3.use(P.foam);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    setFog(pr);
    gl.uniform3fv(u.fFoam, lum.foam);
    bindTex(0, Tex.foam, u.uFoamT);
    gl.bindBuffer(gl.ARRAY_BUFFER, decal.vbo);
    gl.bufferSubData(gl.ARRAY_BUFFER, 0, decal.f.subarray(0, decal.n * 48));
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 32, 0);
    gl.vertexAttribPointer(1, 4, gl.FLOAT, false, 32, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 32, 28);
    gl.drawArrays(gl.TRIANGLES, 0, decal.n * 6);
    frameStats.draws++;
    frameStats.tris += decal.n * 2;
  }

  return { init: init, step: step, mirror: mirror, begin: begin, patch: patch, drawPatches: drawPatches, run: function () { return run; } };
})();
