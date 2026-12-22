'use strict';

/**
 * What lives in the canyon (3.39). Plants are cards, a buffer and a draw a chunk. Everything else is a
 * mesh made once with the plane's own kit and set down at a place along the run: rafts on the river, goods
 * trains on an arch between two tunnels, riders and sheep on the ledges, birds, balloons, a camp, falls.
 * None of it touches a rule, and none of it may stand in the air the planes use: over |s| < 16 nothing
 * reaches between 11 and 107 metres.
 */

/* ---------------- plants ---------------- */

var VEG_V = 28;
var VEG_N = 540;
var vgBuf = new ArrayBuffer(VEG_N * 4 * VEG_V);
var vgF = new Float32Array(vgBuf);
var vgU = new Uint8Array(vgBuf);
var vg16 = new Uint16Array(vgBuf);
var vegProg = null;
var vegIbo = null;
var vegTex = null;
var P_TREE = ['cotton0', 'cotton1', 'cotton2'];
var P_JUN = ['juniper0', 'juniper1', 'juniper2'];
var P_LOW = ['sage0', 'sage1', 'sage2', 'grass0', 'grass1', 'yucca0'];

function vegInit() {
  vegProg = R3.program('#define HP highp\nattribute vec3 aPos;\nattribute vec2 aOff;\nattribute vec2 aUV;\nattribute vec4 aLit;\nuniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec3 uRt;\nuniform vec3 uSunC;\nuniform vec3 uAmb;\nuniform vec3 uGl;\nuniform float uT;\n' + R3.FOG_GLSL
    + 'varying vec2 vUV;\nvarying vec3 vL;\nvarying vec4 vF;\nvoid main() {\n  vec3 p = aPos + uOff;\n  float s = sin(uT * 1.7 + aPos.x * 0.7 + aPos.z) * aOff.y * 0.018;\n  p += uRt * (aOff.x + s);\n  p.y += aOff.y;\n  gl_Position = uVP * vec4(p, 1.0);\n  vUV = aUV;\n'
    + '  vec3 v = p / max(length(p), 0.01);\n  float b = max(dot(v, uSun), 0.0);\n  b *= b;\n'
    + '  vL = (uAmb * (0.62 + 0.70 * aLit.y) + uSunC * aLit.x * (0.78 + 0.62 * b * b)) * (0.80 + 0.40 * aLit.z);\n  vF = vec4(fogCol(v), fogAmt(p));\n}\n',
  'precision mediump float;\nuniform sampler2D uTex;\nvarying vec2 vUV;\nvarying vec3 vL;\nvarying vec4 vF;\nvoid main() {\n  vec4 t = texture2D(uTex, vUV, -0.6);\n  if (t.a < 0.42) { discard; }\n  vec3 c = t.rgb * vL;\n  c /= 1.0 + max(max(c.r, c.g) - 0.36, 0.0) * 1.1;\n  gl_FragColor = vec4(mix(c, vF.rgb, vF.a), 1.0);\n}\n',
  ['aPos', 'aOff', 'aUV', 'aLit'], ['uVP', 'uOff', 'uRt', 'uSunC', 'uAmb', 'uGl', 'uT', 'uTex'].concat(R3.FOG_U));
  var idx = new Uint16Array(VEG_N * 6);
  for (var i = 0; i < VEG_N; i++) { idx.set([i * 4, i * 4 + 1, i * 4 + 2, i * 4, i * 4 + 2, i * 4 + 3], i * 6); }
  vegIbo = buffer(gl.ELEMENT_ARRAY_BUFFER, idx);
  vegTex = flatTex([0, 0, 0, 0]);
  picture(TEXC_PLANTS, function (im) { vegTex = uploadPlain(im, gl.RGBA, 0, gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_NEAREST); });
}

function plant(C, name, s, z, y, k, r) {
  if (C.vn >= VEG_N) { return; }
  var A = PLANTS[name];
  var x = PX[clamp(Math.round(z / DZ) - PX0, 0, PXN - 1)] - s;
  var w = A[4] * k / 2;
  var h = A[5] * k;
  var sun = C.sun[1] < 0.02 ? 1 : sunAt(x, y + h * 0.6, z, C.sun);
  var flip = r() < 0.25 ? -1 : 1;              // mostly the way it was lit
  var tint = r();
  for (var i = 0; i < 4; i++) {
    var o = (C.vn * 4 + i) * VEG_V;
    var e = i === 0 || i === 3 ? -1 : 1;
    var t = i > 1 ? 1 : 0;
    vgF[o / 4] = x - C.x0; vgF[o / 4 + 1] = y - 0.12 * k; vgF[o / 4 + 2] = z - C.z0;
    vgF[o / 4 + 3] = e * w; vgF[o / 4 + 4] = t * h;
    vg16[o / 2 + 10] = (A[0] + (e * flip < 0 ? 0.5 : A[2] - 0.5)) * 128; vg16[o / 2 + 11] = (A[1] + (t ? 0.5 : A[3] - 0.5)) * 128;
    vgU[o + 24] = sun * 255; vgU[o + 25] = (t ? 1 : 0.35) * 255; vgU[o + 26] = tint * 255; vgU[o + 27] = 0;
  }
  C.vn++;
}

function pick(list, r) { return list[Math.floor(r() * list.length)]; }

/** Plants for a chunk, big ones first so that far away only they are drawn. */
function lifeSlice(C) {
  if (C.vstep === undefined || C.vstep < 0) { C.vstep = 0; C.vn = 0; }
  var step = C.vstep++;
  var r = seeded(C.k * 7919 + step * 101 + 17);
  var i;
  var q;
  var z;
  var s;
  if (C.z0 > EXIT_Z + 200) { C.vstep = -1; return false; }
  if (step < 4) {
    // Cottonwoods, in groves along both banks. Over the flight line only young ones.
    for (i = 0; i < 9; i++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      var left = r() < 0.55;
      if (vnoise(z / 105, left ? 401.5 : 431.5) < 0.42) { continue; }
      s = left ? rowRC[q] - rowRW[q] - 5 - 15 * r() * r() : rowRC[q] + rowRW[q] + 5 + 13 * r() * r();
      if (rowBK[q] > 0.15 && s > rowFS[q * NF + FIN_L] - 1) {
        // Not on the fin: down in the gulch on its other side.
        s = lerp(rowFS[q * NF + FIN_R + 1], rowFS[q * NF + 20], 0.15 + 0.7 * r());
      }
      var k = 0.62 + 0.55 * r();
      var y = groundAt(s, z);
      if (Math.abs(s) < 17) { k = Math.min(k, (9.6 - y) / 17); }
      if (k > 0.25 && y < 12) { plant(C, r() < 0.22 ? 'cotton2' : pick(P_TREE, r), s, z, y, k, r); }
    }
    return true;
  }
  if (step < 8) {
    // Junipers and cactus: benches, ledges, terraces, the rim against the sky.
    for (i = 0; i < 13; i++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      var side = r() < 0.5 ? 0 : 1;
      var o = q * (NW + NR);
      var c = r() < 0.45 ? 12 : r() < 0.5 ? NW - 1 + Math.floor(r() * 2) : r() < 0.5 ? 23 : 31;   // the slope over the first cliff; the rim; the upper terraces
      c += Math.floor(r() * 2);
      if (c > NW + 1) { c = NW + 1; }
      var f = r();
      s = lerp(rowS[side][o + c], rowS[side][o + c + 1], f);
      var y2 = lerp(rowH[side][o + c], rowH[side][o + c + 1], f);
      if (rowS[side][o + c + 1] - rowS[side][o + c] < 0.5) { continue; }
      if (Math.abs(rowH[side][o + c + 1] - rowH[side][o + c]) > 1.6 * Math.abs(rowS[side][o + c + 1] - rowS[side][o + c])) { continue; }
      plant(C, r() < 0.12 ? 'snag0' : pick(P_JUN, r), side ? s : -s, z, y2, 0.8 + 0.7 * r(), r);
    }
    return true;
  }
  if (step < 12) {
    // Tamarisk on the banks, cactus and ocotillo on the terraces of the floor.
    for (i = 0; i < 12; i++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      var t = r();
      if (t < 0.6) {
        s = r() < 0.5 ? rowRC[q] - rowRW[q] - 3.5 - 4 * r() : rowRC[q] + rowRW[q] + 3.5 + 4 * r();
        if (vnoise(z / 40, 451.5) < 0.35) { continue; }
        plant(C, r() < 0.7 ? 'willow0' : 'willow1', s, z, groundAt(s, z), 0.55 + 0.6 * r(), r);
      } else {
        var bank = q * NF + (r() < 0.5 ? 0 : rowBK[q] > 0.3 ? 17 : 13);
        s = lerp(rowFS[bank], rowFS[bank + 3], r());
        if (Math.abs(s) < 17) { continue; }
        plant(C, r() < 0.55 ? pick(['cactus0', 'cactus1'], r) : 'ocotillo0', s, z, groundAt(s, z), 0.75 + 0.5 * r(), r);
      }
    }
    return true;
  }
  if (step >= 26 && step < 38) {
    // On top of a fork's rock: what grows and lies on slickrock, so that the high road is a place too.
    for (i = 0; i < 22; i++) {
      z = C.z0 + CHUNK * r();
      var fk = forkAt(z / STRETCH);
      if (!fk) { continue; }
      q = row(Math.round(z / DZ));
      var b = fk.slot && r() < 0.62 ? 1 : 0;
      if (!rowSN[q * NSL + b]) { continue; }
      s = lerp(rowSL[q * NSL + b] + 3, Math.min(58, slabRoot(q, b, z) - 2.5), r());
      if (vnoise(z / 21 + s / 17, s / 23 + 510) < 0.50) { continue; }
      var tree = r() < 0.16 && Math.abs(s) > 17 && (b || !fk.slot);
      plant(C, tree ? pick(P_JUN, r) : pick(P_LOW, r), s, z, slabTopAt(q, b, s), tree ? 0.7 + 0.6 * r() : Math.abs(s) < 14 ? 0.8 + 0.6 * r() : 1.0 + 1.1 * r(), r);
    }
    return true;
  }
  if (step < 26) {
    if (step === 12) { C.vbig = C.vn; }
    // Low scrub over everything flat, in drifts; it is what makes the ground go by.
    for (i = 0; i < 26; i++) {
      z = C.z0 + CHUNK * r();
      q = row(Math.round(z / DZ));
      s = r() < 0.62 && rowBK[q] > 0.4 ? (r() < 0.45 ? lerp(rowBench[q] + 1, rowBenR[q] - 1, r()) : lerp(rowFS[q * NF + 17], rowFS[q * NF + 20], r())) : lerp(rowFS[q * NF], rowFS[q * NF + 20], r());
      if (Math.abs(s - rowRC[q]) < rowRW[q] + 2.5 || (forkAt(z / STRETCH) && s > 0) || vnoise(z / 26 + s / 15, s / 19 + 480) < 0.46) { continue; }
      var bush = r() < 0.08 && Math.abs(s) > 18;
      plant(C, bush ? pick(P_JUN, r) : pick(P_LOW, r), s, z, groundAt(s, z), bush ? 0.6 + 0.6 * r() : Math.abs(s) < 14 ? 0.9 + 0.6 * r() : 1.1 + 1.2 * r(), r);
    }
    return true;
  }
  C.vstep = -1;
  return false;
}

/** Called once the chunk's old buffers are gone: put the new plants on the GPU. */
function lifeDone(C) {
  C.veg = C.vn ? { vbo: buffer(gl.ARRAY_BUFFER, new Uint8Array(vgBuf, 0, C.vn * 4 * VEG_V)), n: C.vn, big: C.vbig || C.vn } : null;
}
function freeLife(C) {
  if (C.veg) { gl.deleteBuffer(C.veg.vbo); C.veg = null; }
}

var VEG_FAR = 1100;              // beyond this no plants at all
var VEG_ROOM = 23;               // nor past this many draws, when a fork, a bridge and a gate all stand in one picture
var VEG_NEAR = 420;              // metres within which the low scrub is drawn too
function vegDraw(cam, t) {
  var pr = R3.use(vegProg);
  var u = pr.u;
  gl.disable(gl.CULL_FACE);
  gl.uniformMatrix4fv(u.uVP, false, cam.vp);
  setFog(pr);
  var fl = Math.sqrt(cam.fwd[0] * cam.fwd[0] + cam.fwd[2] * cam.fwd[2]) || 1;
  gl.uniform3f(u.uRt, -cam.fwd[2] / fl, 0, cam.fwd[0] / fl);
  // A leaf is pale: by the moon it would glow.
  var k = lerp(1, 0.55, light.night);
  gl.uniform3f(u.uSunC, light.sunCol[0] * k, light.sunCol[1] * k, light.sunCol[2] * k);
  gl.uniform3f(u.uAmb, light.sky[0] + light.bounce[0] * 0.5, light.sky[1] + light.bounce[1] * 0.5, light.sky[2] + light.bounce[2] * 0.5);
  gl.uniform1f(u.uT, t % 628.3185);
  gl.uniform1i(u.uTex, 0);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, vegTex);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, vegIbo);
  for (var i = 0; i < chunks.length; i++) {
    var C = chunks[i];
    if (!C.seen || !C.veg) { continue; }
    var z = C.z0 - cam.z;
    if (z > VEG_FAR * lodBias * thrift || (frameStats.draws >= VEG_ROOM && z > VEG_NEAR)) { continue; }
    gl.uniform3f(u.uOff, C.x0 - cam.x, -cam.y, z);
    gl.bindBuffer(gl.ARRAY_BUFFER, C.veg.vbo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, VEG_V, 0);
    gl.vertexAttribPointer(1, 2, gl.FLOAT, false, VEG_V, 12);
    gl.vertexAttribPointer(2, 2, gl.UNSIGNED_SHORT, true, VEG_V, 20);
    gl.vertexAttribPointer(3, 4, gl.UNSIGNED_BYTE, true, VEG_V, 24);
    var n = z > VEG_NEAR * lodBias * thrift ? C.veg.big : C.veg.n;
    gl.drawElements(gl.TRIANGLES, n * 6, gl.UNSIGNED_SHORT, 0);
    frameStats.draws++;
    frameStats.tris += n * 2;
  }
}

/* ---------------- the meshes ---------------- */

var kinds = {};

function person(k, x, y, z, coat, hat, s) {
  // Seated, or from the waist up: a coat, a head, a hat or a helmet.
  k.ball([x, y + 0.32 * s, z], [0.24 * s, 0.36 * s, 0.19 * s], { col: coat, gloss: 0.1, n: 5 });
  k.ball([x, y + 0.80 * s, z], [0.13 * s, 0.16 * s, 0.14 * s], { col: [206, 150, 114], gloss: 0.1, n: 5 });
  k.ball([x, y + 0.90 * s, z], [0.17 * s, 0.11 * s, 0.18 * s], { col: hat, gloss: 0.4, n: 5 });
}

function beast(k, x, z, s, coat, dark, horns) {
  // Heading +z: barrel, neck, head, four legs mid-step.
  k.ball([x, 1.02 * s, z], [0.29 * s, 0.34 * s, 0.72 * s], { col: coat, gloss: 0.12, n: 6 });
  k.stick([x, 1.15 * s, z + 0.55 * s], [x, 1.62 * s, z + 0.98 * s], 0.30 * s, 0.20 * s, { col: coat });
  k.ball([x, 1.66 * s, z + 1.14 * s], [0.12 * s, 0.14 * s, 0.30 * s], { col: coat, gloss: 0.1, n: 5 });
  [[-0.16, 0.48, 0.12], [0.16, 0.44, -0.10], [-0.16, -0.50, -0.12], [0.16, -0.46, 0.12]].forEach(function (l) { k.stick([x + l[0] * s, 0.95 * s, z + l[1] * s], [x + l[0] * s, 0, z + (l[1] + l[2]) * s], 0.13 * s, 0.12 * s, { col: dark }); });
  if (horns) {
    for (var h = -1; h <= 1; h += 2) {
      for (var i = 0; i < 5; i++) {
        var a = i * 0.85;
        var b = a + 0.9;
        k.stick([x + h * (0.10 + 0.05 * i) * s, (1.66 + 0.20 * Math.sin(a + 0.6)) * s, z + (1.02 - 0.20 * Math.cos(a + 0.6) * -1 - 0.2) * s], [x + h * (0.14 + 0.05 * i) * s, (1.66 + 0.20 * Math.sin(b + 0.6)) * s, z + (1.02 + 0.20 * Math.cos(b + 0.6) - 0.2) * s], 0.09 * s, 0.09 * s, { col: [168, 138, 96] });
      }
    }
    k.ball([x, 1.02 * s, z - 0.70 * s], [0.16 * s, 0.18 * s, 0.10 * s], { col: [240, 230, 210], n: 4 });
  } else {
    k.stick([x - 0.07 * s, 1.74 * s, z + 1.0 * s], [x - 0.10 * s, 2.02 * s, z + 0.94 * s], 0.07 * s, 0.05 * s, { col: dark });
    k.stick([x + 0.07 * s, 1.74 * s, z + 1.0 * s], [x + 0.10 * s, 2.02 * s, z + 0.94 * s], 0.07 * s, 0.05 * s, { col: dark });
    k.stick([x, 1.18 * s, z - 0.68 * s], [x, 0.55 * s, z - 0.82 * s], 0.08 * s, 0.07 * s, { col: dark });
  }
}

function balloon(k, x, y, z, s, cols) {
  // Envelope in gores, a skirt, four lines, a basket with two aboard.
  var prof = [[-8.6, 1.15], [-7.6, 2.1], [-5.6, 4.0], [-3.2, 5.9], [-0.4, 7.2], [2.4, 7.3], [4.8, 6.1], [6.6, 4.1], [7.6, 2.1], [8.0, 0.02]];
  var us = [];
  for (var i = 0; i < prof.length; i++) { us.push(i); }
  k.sheet(us, k.steps(0, 1, 32), function (u, v) {
    var a = Math.min(prof.length - 2, Math.floor(u));
    var f = u - a;
    var r = lerp(prof[a][1], prof[a + 1][1], f) * (1 - 0.035 * Math.abs(Math.sin(v * Math.PI * 16)));
    return [x + Math.cos(v * 6.2832) * r * s, y + lerp(prof[a][0], prof[a + 1][0], f) * s, z + Math.sin(v * 6.2832) * r * s];
  }, function (u) { return [x, y + u * 0.6 * s, z]; }, { col: function (u, v) { var g = Math.floor(v * 16 + 0.01); return u > 3.5 && u < 5.5 && cols[2] ? cols[2] : cols[g & 1]; }, gloss: 0.25, glow: 0.10 });
  k.box([x, y - 12.2 * s, z], [0.85 * s, 0.62 * s, 0.85 * s], { col: [134, 88, 48], gloss: 0.1 });
  for (i = 0; i < 4; i++) { var e = i & 1 ? 1 : -1; var g = i & 2 ? 1 : -1; k.stick([x + e * 0.8 * s, y - 11.6 * s, z + g * 0.8 * s], [x + e * 0.95 * s, y - 8.6 * s, z + g * 0.95 * s], 0.09 * s, 0.09 * s, { col: [60, 50, 44] }); }
  person(k, x - 0.3 * s, y - 11.8 * s, z, [180, 60, 50], [60, 46, 40], s);
  person(k, x + 0.35 * s, y - 11.8 * s, z + 0.2 * s, [60, 90, 130], [230, 220, 190], s);
}

function kindsInit() {
  kinds.raft = Plane.make(1, function (k) {
    var o = { col: [226, 96, 38], gloss: 0.6 };
    for (var s = -1; s <= 1; s += 2) {
      k.lathe([s * 1.02, 0.30, -2.4], 2, [[-0.5, 0.05], [-0.3, 0.26], [0, 0.34], [4.8, 0.34], [5.1, 0.28], [5.4, 0.06]], 9, o);
      k.stick([s * 1.02, 0.34, 2.3], [0, 0.62, 3.05], 0.6, 0.55, o);
      k.stick([s * 1.02, 0.34, -2.4], [0, 0.55, -3.0], 0.6, 0.55, o);
      person(k, s * 0.95, 0.52, 1.3, [246, 200, 40], [220, 50, 50], 1.15);
      person(k, s * 0.95, 0.52, -0.2, [246, 200, 40], [60, 120, 200], 1.15);
      k.stick([s * 0.7, 1.35, 1.5], [s * 1.9, 0.05, 1.8], 0.10, 0.07, { col: [240, 232, 210] });
      k.stick([s * 0.7, 1.35, 0], [s * 1.9, 0.05, 0.3], 0.10, 0.07, { col: [240, 232, 210] });
    }
    person(k, 0, 0.62, -1.9, [40, 150, 140], [240, 240, 240], 1.25);
    k.stick([0.2, 1.4, -2.0], [0.7, 0.05, -3.6], 0.12, 0.08, { col: [240, 232, 210] });
    for (var i = 0; i < 3; i++) { k.stick([-1, 0.35, -1.3 + i * 1.4], [1, 0.35, -1.3 + i * 1.4], 0.45, 0.4, { col: [90, 96, 104], gloss: 0.5 }); }
    k.box([0, 0.12, 0], [0.9, 0.05, 2.4], { col: [70, 74, 80] });
  });
  // An arch across the canyon, x from wall to wall, its rails at y = 0.
  kinds.bridge = Plane.make(1, function (k) {
    var L = 150;
    var N = 24;
    var steel = { col: [128, 62, 46], gloss: 0.35 };
    function arc(x) { return -7.5 - 46 * Math.pow(Math.abs(x) / L, 2); }
    k.box([0, -0.55, 0], [L, 0.45, 2.5], { col: [84, 66, 58], gloss: 0.15 });
    for (var s = -1; s <= 1; s += 2) {
      k.box([0, 0.15, s * 2.45], [L, 0.32, 0.16], steel);
      k.box([0, 1.25, s * 2.45], [L, 0.09, 0.09], steel);
      for (var i = 0; i < N; i++) {
        var a = -L + 2 * L * i / N;
        var b = -L + 2 * L * (i + 1) / N;
        k.stick([a, arc(a), s * 2.9], [b, arc(b), s * 2.9], 0.9, 1.0, steel);
        k.stick([a, arc(a), s * 2.9], [a, -0.9, s * 2.3], 0.42, 0.42, steel);
        if (Math.abs(a + b) > 60) { k.stick([a, a < 0 ? -0.9 : arc(a), s * 2.6], [b, a < 0 ? arc(b) : -0.9, s * 2.6], 0.26, 0.26, steel); }
        k.stick([a, 0.1, s * 2.45], [a, 1.25, s * 2.45], 0.10, 0.10, steel);
      }
    }
  });
  // The goods: an engine and eight cars, nose toward +x.
  kinds.train = Plane.make(1, function (k) {
    var iron = { col: [44, 46, 52], gloss: 0.8 };
    k.box([-3.2, 2.35, 0], [1.6, 1.55, 1.45], { col: [34, 104, 98], gloss: 0.6 });
    k.box([-3.2, 4.0, 0], [1.9, 0.14, 1.65], iron);
    k.box([0.4, 0.95, 0], [5.2, 0.30, 1.35], { col: [150, 40, 34], gloss: 0.5 });
    k.lathe([-1.8, 2.35, 0], 0, [[0, 0.02], [0.01, 1.12], [6.4, 1.12], [6.8, 1.0], [6.85, 0.02]], 16, iron);
    k.lathe([-0.6, 2.35, 0], 0, [[0, 1.14], [0.18, 1.14]], 14, { col: [190, 150, 60], gloss: 1 });
    k.lathe([2.4, 2.35, 0], 0, [[0, 1.14], [0.18, 1.14]], 14, { col: [190, 150, 60], gloss: 1 });
    k.stick([3.9, 3.3, 0], [3.9, 4.9, 0], 0.62, 0.62, iron);
    k.stick([3.9, 4.7, 0], [3.9, 5.1, 0], 0.95, 0.95, iron);
    k.ball([1.4, 3.6, 0], [0.45, 0.5, 0.45], { col: [190, 150, 60], gloss: 1, n: 5 });
    k.ball([5.1, 3.1, 0], [0.25, 0.32, 0.32], { col: [255, 236, 180], glow: 1, n: 5 });
    for (var s = -1; s <= 1; s += 2) {
      for (var i = 0; i < 4; i++) { k.lathe([-1.6 + i * 1.7, 0.75, s * 1.2 - 0.08], 2, [[0, 0.02], [0.01, 0.74], [0.16, 0.74], [0.17, 0.02]], 12, { col: i & 1 ? [60, 60, 66] : [120, 40, 36], gloss: 0.5 }); }
    }
    var cols = [[60, 54, 50], [176, 76, 44], [206, 158, 66], [70, 112, 116], [150, 58, 44], [196, 186, 160], [96, 84, 66], [140, 48, 40]];
    for (i = 0; i < 8; i++) {
      var x = -11.6 - i * 11.4;
      if (i === 0) { k.box([x + 1.6, 1.9, 0], [3.4, 1.2, 1.4], { col: [36, 38, 42], gloss: 0.4 }); k.ball([x + 1.6, 3.0, 0], [3.0, 0.6, 1.2], { col: [26, 24, 24], n: 6 }); }
      else if (i % 3 === 2) { k.lathe([x - 5, 2.4, 0], 0, [[0, 0.02], [0.05, 1.25], [10, 1.25], [10.05, 0.02]], 14, { col: cols[i], gloss: 0.7 }); k.ball([x, 3.7, 0], [0.7, 0.45, 0.7], { col: cols[i], n: 5 }); }
      else { k.box([x, 2.55, 0], [5.0, 1.65, 1.45], { col: cols[i], gloss: 0.25 }); k.box([x, 4.25, 0], [5.15, 0.10, 1.55], { col: [70, 62, 58] }); k.box([x, 2.45, 0], [0.9, 1.45, 1.50], { col: [cols[i][0] * 0.72, cols[i][1] * 0.72, cols[i][2] * 0.72] }); }
      k.box([x, 0.75, 0], [4.9, 0.22, 1.1], iron);
      for (s = -1; s <= 1; s += 2) { k.stick([x + s * 3.4 - 0.9, 0.42, 0], [x + s * 3.4 + 0.9, 0.42, 0], 0.9, 2.4, iron); }
    }
  });
  kinds.balloon = Plane.make(1, function (k) { balloon(k, 0, 0, 0, 1, [[236, 74, 52], [250, 214, 92]]); });
  kinds.fleet = Plane.make(1, function (k) {
    balloon(k, 0, 0, 0, 1.5, [[40, 168, 160], [246, 238, 214]]);
    balloon(k, -76, -34, 60, 1.35, [[238, 80, 60], [252, 206, 80]]);
    balloon(k, 70, 26, 110, 1.3, [[246, 238, 214], [232, 90, 130], [60, 60, 96]]);
    balloon(k, -150, 22, 210, 1.3, [[96, 84, 170], [250, 190, 80]]);
    balloon(k, 128, -28, 40, 1.2, [[252, 160, 60], [70, 60, 110]]);
  });
  // A condor, wings held out: x across, 3 m a side, fingers at the tips.
  kinds.bird = Plane.make(1, function (k) {
    var black = [34, 28, 30];
    var wing = { col: black, gloss: 0.02 };
    k.ball([0, 0, 0.1], [0.24, 0.22, 0.75], { col: black, gloss: 0.3, n: 6 });
    k.ball([0, 0.04, 0.95], [0.10, 0.10, 0.17], { col: [226, 120, 90], n: 5 });
    k.ball([0, 0.02, 0.72], [0.17, 0.14, 0.10], { col: [232, 226, 214], n: 5 });
    k.facet([[-0.16, 0, -0.5], [0.16, 0, -0.5], [0.40, 0.03, -1.35], [-0.40, 0.03, -1.35]], [0, -5, 0], wing);
    for (var s = -1; s <= 1; s += 2) {
      k.facet([[s * 0.15, 0.05, 0.45], [s * 1.5, 0.22, 0.56], [s * 1.5, 0.20, -0.42], [s * 0.15, 0.03, -0.42]], [0, -5, 0], wing);
      k.facet([[s * 1.5, 0.22, 0.56], [s * 2.5, 0.42, 0.36], [s * 2.45, 0.40, -0.34], [s * 1.5, 0.20, -0.42]], [0, -5, 0], wing);
      k.facet([[s * 0.4, 0.00, 0.40], [s * 2.2, 0.26, 0.34], [s * 1.9, 0.20, 0.10], [s * 0.5, 0.00, 0.08]], [0, 9, 0], { col: [226, 220, 208], gloss: 0.02 });
      for (var f = 0; f < 5; f++) { var z = 0.34 - f * 0.15; k.facet([[s * 2.42, 0.40, z + 0.06], [s * (3.2 - Math.abs(f - 1.5) * 0.12), 0.68, z + 0.10 - f * 0.05], [s * 2.42, 0.40, z - 0.06]], [0, -5, 0], wing); }
    }
  });
  // Seven geese in a slant line, heading +z, each behind and to one side of the last.
  kinds.skein = Plane.make(1, function (k) {
    for (var i = 0; i < 7; i++) {
      (function (i) {
        var x = (i < 3 ? i - 2 : -(i - 2) * 0.35) * 2.1;
        var z = -Math.abs(i - 2) * 2.5 + 0.7 * Math.sin(i * 5.1);
        var y = 0.7 * Math.sin(i * 2.7);
        var m = (i * 0.37) % 1;
        var back = { col: [104, 84, 66], gloss: 0.05 };
        k.ball([x, y, z], [0.17, 0.17, 0.52], { col: [150, 128, 106], gloss: 0.1, n: 5 });
        k.stick([x, y + 0.03, z + 0.42], [x, y + 0.12, z + 1.0], 0.10, 0.09, { col: [44, 36, 34] });
        k.ball([x, y + 0.13, z + 1.06], [0.08, 0.08, 0.14], { col: [44, 36, 34], n: 4 });
        k.facet([[x - 0.12, y, z - 0.42], [x + 0.12, y, z - 0.42], [x + 0.2, y, z - 0.80], [x - 0.2, y, z - 0.80]], [0, -9, 0], { col: [228, 220, 208], gloss: 0 });
        for (var s = -1; s <= 1; s += 2) {
          k.facet([[x + s * 0.10, y + 0.05, z + 0.28], [x + s * 0.78, y + 0.10, z + 0.34], [x + s * 0.74, y + 0.09, z - 0.16], [x + s * 0.10, y + 0.04, z - 0.26]], [0, -9, 0], { col: back.col, gloss: 0, g: 6, k: [0, 0.45, 0.45, 0], m: m });
          k.facet([[x + s * 0.78, y + 0.10, z + 0.34], [x + s * 1.55, y + 0.12, z + 0.04], [x + s * 1.40, y + 0.12, z - 0.12], [x + s * 0.74, y + 0.09, z - 0.16]], [0, -9, 0], { col: [52, 42, 38], gloss: 0, g: 6, k: [0.45, 1, 0.95, 0.45], m: m });
        }
      })(i);
    }
  });
  kinds.riders = Plane.make(1, function (k) {
    var coats = [[120, 84, 58], [92, 66, 50], [150, 118, 86], [104, 80, 70]];
    var shirts = [[196, 60, 48], [58, 104, 150], [226, 190, 90], [90, 130, 90]];
    for (var i = 0; i < 4; i++) {
      var z = 6 - i * 4.1;
      beast(k, (i % 2) * 0.3, z, 1, coats[i], [60, 44, 36], false);
      person(k, (i % 2) * 0.3, 1.32, z - 0.05, shirts[i], [214, 190, 140], 1.1);
      k.sheet([0.02, 1], k.steps(0, 1, 10), function (u, v) { return [(i % 2) * 0.3 + Math.sin(v * 6.2832) * 0.36 * u, 2.28, z - 0.05 + Math.cos(v * 6.2832) * 0.36 * u]; }, function () { return [0, 0, z]; }, { col: [206, 180, 128] });
      k.stick([(i % 2) * 0.3 - 0.28, 1.5, z], [(i % 2) * 0.3 - 0.36, 0.75, z + 0.1], 0.18, 0.16, { col: [50, 60, 90] });
      k.stick([(i % 2) * 0.3 + 0.28, 1.5, z], [(i % 2) * 0.3 + 0.36, 0.75, z + 0.1], 0.18, 0.16, { col: [50, 60, 90] });
    }
  });
  kinds.sheep = Plane.make(1, function (k) {
    beast(k, 0, 0, 0.9, [158, 122, 86], [110, 82, 60], true);
    beast(k, 0.9, 2.7, 0.8, [170, 134, 96], [120, 90, 66], true);
    beast(k, -0.6, -2.6, 0.7, [176, 142, 104], [120, 92, 70], false);
    beast(k, 0.8, -4.2, 0.45, [184, 150, 112], [130, 100, 76], false);
  });
  kinds.camp = Plane.make(1, function (k) {
    [[-4.5, 1.5, [226, 120, 50]], [0.2, 4.6, [44, 150, 142]], [5, 1.6, [226, 190, 80]]].forEach(function (t) {
      var w = 1.7;
      var a = Math.atan2(-t[0], -t[1]);
      var c = Math.cos(a);
      var s = Math.sin(a);
      function P(x, y, z) { return [t[0] + x * c + z * s, y, t[1] - x * s + z * c]; }
      var o = { col: t[2], gloss: 0.3, glow: 0.22 };
      var m = P(0, 0.4, 0);
      k.facet([P(-w, 0, 2), P(0, 2.1, 1.8), P(0, 2.1, -1.8), P(-w, 0, -2)], m, o);
      k.facet([P(w, 0, 2), P(0, 2.1, 1.8), P(0, 2.1, -1.8), P(w, 0, -2)], m, o);
      k.facet([P(-w, 0, -2), P(w, 0, -2), P(0, 2.1, -1.8)], m, o);
      k.facet([P(-w, 0, 2), P(0, 2.1, 1.8), P(-0.15, 0, 1.9)], m, o);
      k.facet([P(w, 0, 2), P(0, 2.1, 1.8), P(0.5, 0, 1.9)], m, o);
      k.facet([P(-0.15, 0, 1.7), P(0.5, 0, 1.7), P(0, 1.9, 1.7)], P(0, 0, 3), { col: [255, 200, 110], glow: 0.9 });
    });
    for (var i = 0; i < 7; i++) { var a = i * 0.9; k.stick([Math.cos(a) * 0.8, 0.05, Math.sin(a) * 0.8], [0, 0.6, 0], 0.17, 0.17, { col: [70, 48, 34] }); k.ball([Math.cos(a) * 1.1, 0.12, Math.sin(a) * 1.1], [0.28, 0.2, 0.26], { col: [120, 100, 90], n: 4 }); }
    k.ball([0, 0.25, 0], [0.5, 0.3, 0.5], { col: [255, 130, 40], glow: 1, n: 5 });
    [[2.2, 0.4], [1.2, -2.0], [-1.8, -1.4], [-2.3, 0.6]].forEach(function (p, j) { person(k, p[0], 0.15, p[1], [[190, 60, 50], [60, 90, 130], [210, 180, 90], [80, 120, 80]][j], [[60, 50, 44], [220, 200, 150], [90, 60, 50], [40, 60, 80]][j], 1.2); });
  });
}

/*
 * Where they are: metres of run, and how each finds its own place there. `t0` is when it first came near, so
 * that what moves is always about to do something when you arrive.
 */
var cast = [
  { k: 'balloon', m: 78, s: -58, y: 128, big: 1.15 }, { k: 'raft', m: 62 }, { k: 'bird', m: 108, s: -30, y: 118 }, { k: 'riders', m: 176, s: 30 },
  { k: 'raft', m: 236 }, { k: 'bird', m: 262, s: 26, y: 96 }, { k: 'sheep', m: 318, side: 1 }, { k: 'raft', m: 476 }, { k: 'bird', m: 540, s: -44, y: 100 },
  { k: 'train', m: 612 }, { k: 'riders', m: 708, s: 27 }, { k: 'raft', m: 772 }, { k: 'balloon', m: 905, s: -70, y: 132, big: 1.25 }, { k: 'bird', m: 850, s: -36, y: 92 },
  { k: 'sheep', m: 985, side: 1 }, { k: 'riders', m: 1112, s: 24 }, { k: 'raft', m: 1064 }, { k: 'train', m: 1168 }, { k: 'bird', m: 1255, s: -52, y: 104 }, { k: 'raft', m: 1330 }, { k: 'camp', m: 1452, s: 27 },
  { k: 'raft', m: 1580 }, { k: 'camp', m: 1742, s: 30 }, { k: 'raft', m: 1850 }, { k: 'fleet', m: 2048, s: -40, y: 118 },
  // Birds going your way at half your speed: you come up on them and go by.
  { k: 'skein', m: 92, s: -10 }, { k: 'skein', m: 372, s: 10 }, { k: 'skein', m: 655, s: -10 }, { k: 'skein', m: 902, s: 10 }, { k: 'skein', m: 1130, s: -10 },
  { k: 'skein', m: 1405, s: -10 }, { k: 'skein', m: 1660, s: -10 }, { k: 'skein', m: 1905, s: -10 }
];
/** Is anything of theirs about here? Needles keep out of its way. */
function nearCast(z) {
  for (var i = 0; i < cast.length; i++) {
    var k = cast[i].k;
    if (Math.abs(cast[i].m * STRETCH - z) < (k === 'train' ? 16 : k === 'camp' ? 20 : k === 'riders' || k === 'raft' ? 0 : 0)) { return true; }
  }
  return false;
}
var actor = null;
var SCALE = { raft: 2.0, bird: 2.3, riders: 2.2, sheep: 2.9, train: 1.15, bridge: 1, balloon: 1, fleet: 1, camp: 1.5, skein: 1.25 };
var REACH = { raft: 620, bird: 520, riders: 480, sheep: 420, train: 1250, balloon: 1400, fleet: 2600, camp: 700, skein: 330 };

function setActor(x, y, z, yaw, pitch, roll, s) {
  actor.at[0] = x - cam.x; actor.at[1] = y - cam.y; actor.at[2] = z - cam.z;
  Plane.aim(actor, yaw, pitch, roll);
  for (var c = 0; c < 3; c++) { actor.R[c] *= s; actor.U[c] *= s; actor.F[c] *= s; }
}

function lifeDraw(cam, t) {
  actor.lamp = light.lamp;
  actor.wave = t;
  actor.haze = 1;
  for (var i = 0; i < cast.length; i++) {
    var A = cast[i];
    var z = A.m * STRETCH;
    var d = z - cam.z;
    if (d < (A.k === 'skein' ? -640 : -140) || d > REACH[A.k] * (0.6 + 0.4 * lodBias)) { A.t0 = -1; continue; }
    if (!(A.t0 >= 0)) { A.t0 = t; }
    if (A.k === 'skein') { skein(A, z, t, cam); continue; }
    var age = t - A.t0;
    var S = SCALE[A.k] * (A.big || 1);
    var q;
    actor.sun = 1;
    if (A.k === 'raft') {
      z += age * 2.7;
      q = row(Math.round(z / DZ));
      var s = rowRC[q] + rowRW[q] * 0.32 * Math.sin(z / 37 + i);
      var x = pathX(z) - s;
      if (!R3.sphereVisible(cam.planes, x - cam.x, -cam.y, z - cam.z, 7)) { continue; }
      actor.sun = litAt(x, 2, z);
      setActor(x, 0.05 + 0.12 * Math.sin(t * 1.9 + i), z, Math.atan(pathSlope(z, 20)) + 0.25 * Math.sin(t * 0.4 + i), 0.05 * Math.sin(t * 2.3 + i), 0.05 * Math.sin(t * 1.7), S);
      Plane.drawMesh(cam.vp, actor, kinds.raft);
    } else if (A.k === 'bird') {
      for (var b = 0; b < 2; b++) {
        var a = t * (0.26 + 0.03 * b) + b * 2.6 + i;
        var R = 24 + 10 * b;
        var bx = pathX(z) - A.s + Math.cos(a) * R;
        var bz = z + Math.sin(a) * R;
        var by = A.y + b * 9 + 3 * Math.sin(t * 0.3 + b);
        if (!R3.sphereVisible(cam.planes, bx - cam.x, by - cam.y, bz - cam.z, 7)) { continue; }
        // Round it goes, leaning in: heading along the circle.
        setActor(bx, by, bz, Math.atan2(-Math.sin(a), Math.cos(a)), 0.02, 0.34 + 0.06 * Math.sin(t * 1.3 + b), S);
        Plane.drawMesh(cam.vp, actor, kinds.bird);
      }
    } else if (A.k === 'train') {
      A.y = 118;
      var cx = pathX(z) + 8;
      if (!R3.sphereVisible(cam.planes, cx - cam.x, 100 - cam.y, d, 155)) { continue; }
      setActor(cx, 118, z, 0, 0, 0, 1);
      Plane.drawMesh(cam.vp, actor, kinds.bridge);
      // Out of one tunnel and into the other. The mesh's nose is +x, which is right as you fly.
      var run = -150 + (age * 12.5) % 430;
      setActor(cx - run, 118.2, z, 0, 0, 0, S);
      A.nose = cx - run;
      if (run < 260) { Plane.drawMesh(cam.vp, actor, kinds.train); }
      if (run > -120 && run < 130) {
        owed.steam = (owed.steam || 0) + 0.22;
        if (owed.steam > 1) { owed.steam = 0; emit(DUST, cx - run - 4.5, 124.6, z, 3 + 2 * Math.random(), 5, 1, 2.6, 1.3, 3.2, 236, 230, 226, 150); }
      }
    } else if (A.k === 'balloon' || A.k === 'fleet') {
      var yb = A.y + 4 * Math.sin(t * 0.13 + i) + (A.k === 'fleet' ? 0 : age * 0.5);
      if (!R3.sphereVisible(cam.planes, pathX(z) - A.s - cam.x, yb - cam.y, d, A.k === 'fleet' ? 280 : 24)) { continue; }
      setActor(pathX(z) - A.s, yb, z, t * 0.03, 0, 0.012 * Math.sin(t * 0.7), S);
      actor.lamp = light.lamp * (2.2 + 1.2 * Math.max(0, Math.sin(t * 0.9 + i)));
      Plane.drawMesh(cam.vp, actor, kinds[A.k]);
      actor.lamp = light.lamp;
    } else {
      var yy;
      var sx;
      var yaw = Math.atan(pathSlope(z, 14));
      if (A.k === 'camp') { sx = A.s; yy = groundAt(sx, z); yaw = 0.4; }
      else if (A.k === 'riders') { z += age * 1.9; sx = A.s + 2 * Math.sin(z / 23); yy = groundAt(sx, z) - 0.1; }
      else {
        // On the ledge over the first cliff, walking.
        z += age * 0.25;
        q = row(Math.round(z / DZ));
        var o = q * (NW + NR) + 12;
        sx = rowS[A.side][o] + 0.4;
        yy = rowH[A.side][o] - 0.1;
        yaw = Math.atan((pathX(z + 7) - rowSAt(A.side, z + 7) - pathX(z - 7) + rowSAt(A.side, z - 7)) / 14);
      }
      x = pathX(z) - sx;
      if (!R3.sphereVisible(cam.planes, x - cam.x, yy + 2 - cam.y, z - cam.z, 13)) { continue; }
      actor.sun = litAt(x + (A.side ? 3 : 0), yy + 3, z);
      setActor(x, yy, z, yaw, 0, 0, S);
      if (A.k === 'camp') { actor.lamp = 0.3 + light.lamp * 1.1; }
      Plane.drawMesh(cam.vp, actor, kinds[A.k]);
      actor.lamp = light.lamp;
    }
  }
}
/** The geese: beside the line at your height, never where the rock leaves no room, up and away as you draw level. */
function skein(A, z0, t, cam) {
  if (A.t0 === t || !(A.z > 0)) { A.z = z0; A.y = 0; A.out = 0; A.was = t; A.here = !forkAt(A.m) && !forkAt(A.m + 32) && !forkAt(A.m + 62); }
  var dt = Math.min(0.1, t - A.was);
  A.was = t;
  if (!A.here) { return; }
  var gap = A.z - me.z;
  if (gap < -60) { A.here = false; return; }
  A.z += dt * (fv.v > 0.3 ? 15.5 : 8);
  var side = A.s < 0 ? -1 : 1;
  A.out += dt * smoothstep(34, 4, gap) * 7;
  gapAt(A.z, me.y);
  var want = clamp(me.y + 2.2 + A.out * 0.9, gapLo + 4, Math.max(gapLo + 4, gapHi - 5));
  A.y = A.y ? A.y + (want - A.y) * ease(dt, 0.9) : want;
  var x = pathX(A.z) - A.s - side * A.out;
  if (!R3.sphereVisible(cam.planes, x - cam.x, A.y - cam.y, A.z - cam.z, 12)) { return; }
  actor.sun = litAt(x, A.y + 1, A.z);
  setActor(x, A.y, A.z, Math.atan(pathSlope(A.z + 6, 12)) - side * 0.10 * smoothstep(34, 4, gap), 0.04, side * 0.30 * smoothstep(34, 4, gap), SCALE.skein);
  Plane.drawMesh(cam.vp, actor, kinds.skein);
}
function rowSAt(side, z) { return rowS[side][row(Math.round(z / DZ)) * (NW + NR) + 12]; }

/** Lights and mist that go with them. */
function lifeCards(cam, t) {
  for (var i = 0; i < cast.length; i++) {
    var A = cast[i];
    if (!(A.t0 >= 0)) { continue; }
    var z = A.m * STRETCH;
    if (A.k === 'camp') {
      var y = groundAt(A.s, z);
      var x = pathX(z) - A.s;
      if (y < 3 || !R3.sphereVisible(cam.planes, x - cam.x, y - cam.y, z - cam.z, 16)) { continue; }
      var f = 0.8 + 0.2 * Math.sin(t * 11) * Math.sin(t * 7.3);
      face(x - cam.x, y + 1.6 - cam.y, z - cam.z, 9 + 5 * light.lamp, 7, GLOW, 255, 255, 130, 46, (60 + 120 * light.lamp) * f, 3);
      face(x - cam.x, y + 1.3 - cam.y, z - cam.z, 1.5, 2.2 * f, GLOW, 255, 255, 190, 90, 255, 1);
      if (Math.random() < 0.05) { emit(SPARK, x, y + 2, z, 0.5 - Math.random(), 7 + 3 * Math.random(), 0.5 - Math.random(), 1.0, 0.12, 0, 255, 180, 90, 255); }
    } else if (A.k === 'train' && A.nose !== undefined && light.lamp > 0.1) {
      face(A.nose - 6 - cam.x, 121.6 - cam.y, z - cam.z, 5, 5, GLOW, 255, 255, 220, 150, 200 * light.lamp, 2);
      // Lit windows, coach after coach.
      for (var w = 1; w < 7; w++) { face(A.nose + 5 + w * 8.5 - cam.x, 121.2 - cam.y, z - cam.z - 1.8, 3.6, 1.3, GLOW, 255, 255, 196, 110, 210 * light.lamp, 3); }
    }
  }
  gateLamps(cam, t);
  shafts(cam);
  fallCards(cam, t);
}

/* ---------------- what lights the rock at dusk and after: see lamp() ---------------- */

function lampsSet(cam, t) {
  var L = light.lamp;
  var fl = 0.86 + 0.09 * Math.sin(t * 11) * Math.sin(t * 7.3) + 0.05 * Math.sin(t * 23);
  // The plane carries its own: it runs along the rock under the nose.
  var nt = light.night;
  lamp(0, me.x + hero.F[0] * 13, me.y - 2.5, me.z + 13 + 9 * nt, 17 + 15 * nt, 0.62 * L, 0.50 * L, 0.32 * L);
  lamp(1, cam.x, cam.y - 900, cam.z, 1, 0, 0, 0);
  lamp(2, cam.x, cam.y - 900, cam.z, 1, 0, 0, 0);
  var best = 1e9;
  for (var i = 0; i < cast.length; i++) {
    var A = cast[i];
    var d = A.m * STRETCH - cam.z;
    if (A.k === 'camp' && d > -30 && d < 760) {
      lamp(1, pathX(A.m * STRETCH) - A.s, groundAt(A.s, A.m * STRETCH) + 4, A.m * STRETCH, 24, (0.35 + 2.0 * L) * fl, (0.15 + 0.86 * L) * fl, (0.04 + 0.26 * L) * fl);
    } else if (A.k === 'train' && A.nose !== undefined && d > -20 && d < 1100 && d < best) {
      best = d;
      lamp(2, A.nose + 18, 119, A.m * STRETCH - 5, 30, 1.0 * L, 0.68 * L, 0.32 * L);
    }
  }
  for (var g = 0; g < 5; g++) {
    var z = (g + 1) * 400 * STRETCH;
    if (z - cam.z < -10 || z - cam.z > 1100 || z - cam.z > best) { continue; }
    best = z - cam.z;
    lamp(2, pathX(z), gateTop(z) - 16, z, 30, 1.15 * L, 0.76 * L, 0.34 * L);
  }
}

/** Lanterns on the checkpoints' towers and along the line between them. */
function gateLamps(cam, t) {
  if (light.lamp < 0.08) { return; }
  for (var g = 0; g < 5; g++) {
    var z = (g + 1) * 400 * STRETCH;
    var d = z - cam.z;
    if (d < 4 || d > 1300) { continue; }
    var top = gateTop(z);
    var wide = g === 4 ? EXIT_W : GATE_W;
    var x = pathX(z);
    var sl = Math.atan(pathSlope(z, 24));
    if (!R3.sphereVisible(cam.planes, x - cam.x, top - 30 - cam.y, d, 70)) { continue; }
    var a = 235 * light.lamp;
    var grow = 1 + d * 0.0022;
    for (var s = -1; s <= 1; s += 2) {
      var tx = x - Math.cos(sl) * wide * s - cam.x;
      var tz = d + Math.sin(sl) * wide * s;
      face(tx, top + 1.9 - cam.y, tz, 4.6 * grow, 4.6 * grow, GLOW, 255, 255, 190, 96, a, 2);
      for (var j = 1; j < 4; j++) { face(tx, top - j * 17 - cam.y, tz - 3, 2.2 * grow, 2.2 * grow, GLOW, 255, 255, 160, 70, a * 0.8, 2); }
    }
    for (j = 1; j < 8; j++) {
      var u = j / 8;
      if (j > 2 && j < 6 && g < 4) { continue; }
      var w = (u * 2 - 1);
      face(x - Math.cos(sl) * wide * w - cam.x, top - 6.0 * (1 - w * w) - 1.4 - cam.y, d + Math.sin(sl) * wide * w, 1.5 * grow, 1.5 * grow, GLOW, 255, 255, 206, 120, a * (0.75 + 0.25 * Math.sin(t * 3 + j * 2)), 2);
    }
  }
}

/*
 * Shafts of light where the sky gets in past a roof's edge. Whether the sun reaches a gap is worked out once for each
 * place, when it comes into view.
 */
var SHAFT_GAP = 46;
var shaftKey = new Int32Array(16).fill(-1);
var shaftLit = new Float32Array(16);
var shaftDir = [0, 1, 0];
function shafts(cam) {
  var first = Math.max(Math.ceil((cam.z + 24) / SHAFT_GAP), Math.floor((ROOF_Z + 260) / SHAFT_GAP));
  for (var i = first; i < first + 9; i++) {
    var z = (i + 0.7 * (hash2(i, 401) - 0.5)) * SHAFT_GAP;
    if (z > EXIT_Z - 30) { return; }
    var n = i % 16;
    var y = roofY(z);
    var x = pathX(z) + 13;
    if (shaftKey[n] !== i) {
      shaftKey[n] = i;
      roofAt(z);
      lightFor(z / STRETCH - 28, shaftDir);
      shaftLit[n] = roofOn < 0.4 || hash2(i, 402) < 0.25 || forkAt(z / STRETCH) ? 0 : sunAt(x + 6, y + 4, z, shaftDir);
      return;                                        // one a frame
    }
    if (shaftLit[n] < 0.2) { continue; }
    var D = light.key;
    var len = Math.min(74, (y - floorY(z) + 26) / Math.max(D[1], 0.12));
    var ax = x + D[0] * 14 - cam.x, ay = y + D[1] * 14 - cam.y, az = z + D[2] * 14 - cam.z;
    if (!R3.sphereVisible(cam.planes, ax - D[0] * len / 2, ay - D[1] * len / 2, az - D[2] * len / 2, len * 0.6)) { continue; }
    var al = 46 * shaftLit[n] * smoothstep(14, 60, az) * smoothstep(420, 240, az);
    var S = light.sunCol;
    var big = 120 / Math.max(S[0], S[1], S[2], 0.5);
    streak(ax, ay, az, ax - D[0] * len, ay - D[1] * len, az - D[2] * len, 3.4 + 3 * hash2(i, 403), GLOW, 255, S[0] * big, S[1] * big, S[2] * big, al * (light.night > 0.5 ? 0.6 : 1));
  }
}

/* ---------------- falls ---------------- */

var falls = [{ m: 296, side: 1 }, { m: 560, side: 0 }, { m: 948, side: 1 }, { m: 1228, side: 0 }];
var fallProg = null;
var fallN = 15;                  // rows of one

function fallsInit() {
  fallProg = R3.program('#define HP highp\nattribute vec3 aPos;\nattribute vec4 aT;\nuniform mat4 uVP;\nuniform vec3 uOff;\nuniform vec4 uK;\n' + R3.FOG_GLSL
    + 'varying vec4 vUV;\nvarying vec4 vF;\nvarying vec3 vE;\nvoid main() {\n  vec3 p = aPos + uOff;\n  gl_Position = uVP * vec4(p, 1.0);\n  vUV = vec4(aT.x * 0.30 + 0.1, aT.y * 0.009 - uK.x, aT.x * 0.7 + 0.4, aT.y * 0.022 - uK.y);\n  vE = vec3(aT.x * 2.0 - 1.0, aT.z, aT.w);\n  vec3 v = p / max(length(p), 0.01);\n  vF = vec4(fogCol(v), fogAmt(p));\n}\n',
  'precision mediump float;\nuniform sampler2D uTex;\nuniform vec3 fSun;\nuniform vec3 fAmb;\nvarying vec4 vUV;\nvarying vec4 vF;\nvarying vec3 vE;\nvoid main() {\n  float a = texture2D(uTex, vUV.xy).b;\n  float b = texture2D(uTex, vUV.zw).b;\n  float e = 1.0 - vE.x * vE.x;\n  float n = a * 0.9 + b * 0.8 - 0.35;\n'
    + '  float al = clamp(e * 1.25 - 0.42 + (n - 0.42) * 1.9, 0.0, 0.94) * vE.z;\n  vec3 c = (fAmb + fSun * vE.y) * (0.50 + 0.52 * n);\n  gl_FragColor = vec4(mix(c, vF.rgb, vF.a) * al, al);\n}\n',
  ['aPos', 'aT'], ['uVP', 'uOff', 'uK', 'uTex', 'fSun', 'fAmb'].concat(R3.FOG_U));
  for (var i = 0; i < falls.length; i++) { falls[i].vbo = null; }
}

/** The way the water takes: over the rim and down each cliff in its own fall, wider as it goes. */
function fallBuild(F) {
  // Where near the mark the wall stands most upright.
  var best = 1e9;
  for (var i = Math.round(F.m * STRETCH / DZ) - 8; i < F.m * STRETCH / DZ + 8; i++) {
    var q = row(i);
    var o = q * (NW + NR);
    var lean = rowS[F.side][o + 21] - rowS[F.side][o + 5] + (rowRim[F.side][q] < 140 ? 60 : 0);
    if (lean < best) { best = lean; F.i = i; }
  }
  q = row(F.i);
  o = q * (NW + NR);
  var z = F.i * DZ;
  F.z = z;
  F.x = pathX(z);
  var top = Math.min(rowRim[F.side][q], 152);
  var f = [];
  var along = 0;
  var d = [0, 1, 0];
  lightFor(z / STRETCH - 20, d);
  F.feet = [];
  function edge(s, h, half, al) {
    var sun = d[1] < 0.02 ? 1 : sunAt(F.x + (F.side ? -s : s), h + 2, z, d);
    for (var e = 0; e < 2; e++) { f.push(F.side ? -s : s, h, (e * 2 - 1) * half, e, along, sun, al); }
  }
  // Every cliff is a clear drop from its lip; over the benches between it runs back out of sight, and lands in its own spray.
  for (var b = BEDS.length - 1; b >= 0; b--) {
    if (BEDS[b].k !== 0) { continue; }
    var c0 = -1;
    var c1 = -1;
    for (var c = 0; c < NW; c++) { if (WCOL[c].b === b) { if (c0 < 0) { c0 = c; } c1 = c; } }
    var hi = rowH[F.side][o + c1];
    var lo = rowH[F.side][o + c0];
    if (hi > top + 6 || hi - lo < 8) { continue; }
    var s = Math.min(rowS[F.side][o + c1 - 1], rowS[F.side][o + c0]) - 1.4;
    edge(s + 2.5, hi + 0.9, 3.2, 0);
    edge(s + 2.5, hi + 0.9, 3.2, 0.8);
    edge(s + 0.2, hi - 1.2, 3.6, 0.95);
    for (var k = 1; k <= 4; k++) {
      along += (hi - lo) / 4;
      edge(s - k * 0.35, hi + (lo - hi) * k / 4, 3.8 + (hi - lo) * 0.055 * k / 4, 0.95 - 0.05 * k);
    }
    edge(s - 1.4, lo, 3.8 + (hi - lo) * 0.055, 0);
    F.feet.push(s - 1.4, lo, hi - lo);
    along += 20;
  }
  F.count = f.length / 7;
  F.vbo = buffer(gl.ARRAY_BUFFER, new Float32Array(f));
}

function fallsDraw(cam, t) {
  var pr = null;
  for (var i = 0; i < falls.length; i++) {
    var F = falls[i];
    var d = F.m * STRETCH - cam.z;
    if (d < -60 || d > 1000) { if (F.vbo) { gl.deleteBuffer(F.vbo); F.vbo = null; } continue; }
    if (!F.vbo) { if (d < 960) { fallBuild(F); } else { continue; } }
    if (!R3.sphereVisible(cam.planes, F.x - cam.x + (F.side ? -70 : 70), 80 - cam.y, F.z - cam.z, 95)) { continue; }
    if (!pr) {
      pr = R3.use(fallProg);
      gl.enable(gl.BLEND);
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      gl.depthMask(false);
      gl.disable(gl.CULL_FACE);
      gl.uniformMatrix4fv(pr.u.uVP, false, cam.vp);
      setFog(pr);
      gl.uniform4f(pr.u.uK, (t * 0.42) % 1, (t * 0.71) % 1, 0, 0);
      gl.uniform3f(pr.u.fSun, light.sunCol[0] * 0.62, light.sunCol[1] * 0.62, light.sunCol[2] * 0.62);
      gl.uniform3f(pr.u.fAmb, light.sky[0] * 1.0, light.sky[1] * 1.05, light.sky[2] * 1.1);
      gl.uniform1i(pr.u.uTex, 0);
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, skyTex.sea);
    }
    gl.uniform3f(pr.u.uOff, F.x - cam.x, -cam.y, F.z - cam.z);
    gl.bindBuffer(gl.ARRAY_BUFFER, F.vbo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 28, 0);
    gl.vertexAttribPointer(1, 4, gl.FLOAT, false, 28, 12);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, F.count);
    frameStats.draws++;
    frameStats.tris += F.count;
  }
  if (pr) { gl.disable(gl.BLEND); gl.depthMask(true); }
}

function fallCards(cam, t) {
  for (var i = 0; i < falls.length; i++) {
    var F = falls[i];
    if (!F.vbo) { continue; }
    for (var j = 0; j < F.feet.length; j += 3) {
      var x = F.x + (F.side ? -F.feet[j] : F.feet[j]);
      var y = F.feet[j + 1];
      if (!R3.sphereVisible(cam.planes, x - cam.x, y + 6 - cam.y, F.z - cam.z, 18)) { continue; }
      var big = 0.45 + F.feet[j + 2] * 0.013;
      for (var k = 0; k < 4; k++) {
        var p = (t * 0.18 + k / 4 + j * 0.13) % 1;
        face(x + (F.side ? 1 : -1) * p * 8 * big - cam.x, y + (1 + p * 11) * big - cam.y, F.z + Math.sin(k * 2.4 + j) * 6 * big - cam.z, (8 + 11 * p) * big, (6 + 9 * p) * big, PUFF, 0, 236, 240, 246, 150 * (1 - p) * Math.min(1, p * 5), 3);
      }
    }
  }
}

/* ---------------- the country beyond, and the lake at the end ---------------- */

var farMesh = null;
var farProg = null;
var lake = null;

/** A table, a butte or a tower: broken plan, a skirt of fallen rock, then cliff, ledge, cliff, flat top. */
var BUTTE = [[-0.10, 2.05, 0.70, 0.55], [0.18, 1.52, 0.74, 0.60], [0.40, 1.10, 0.80, 0.55], [0.41, 1.0, 1.12, 0.05], [0.66, 0.95, 1.0, 0.05], [0.68, 0.87, 0.72, 0.5], [0.72, 0.86, 1.10, 0.05], [1.0, 0.82, 0.96, 0.10]];
function butte(f, idx, bear, dist, wide, h, seed) {
  var a = bear * Math.PI / 180;
  var x = Math.sin(a) * dist;                 // bearings are to the left of straight on
  var z = Math.cos(a) * dist;
  var N = 18;
  var base = f.length / 8;
  var long = 1 + 0.9 * hash2(seed, 5);
  for (var l = 0; l < BUTTE.length; l++) {
    var B = BUTTE[l];
    for (var i = 0; i <= N; i++) {
      var t = (i % N) / N * 6.2832;
      var r = wide * B[1] * (0.70 + 0.60 * vnoise((i % N) * 0.83 + seed * 5.1, 3 + (l < 3 ? 0 : 7)));
      if (B[1] > 1.05) { r = wide * (B[1] - 0.3) + r * 0.3; }
      var u = Math.cos(t) * r * long;
      var w = Math.sin(t) * r;
      var y = B[0] * h + (l === BUTTE.length - 1 ? -h * 0.10 * Math.floor(3 * vnoise((i % N) * 0.61 + seed, 9.3)) / 2 : 0);
      f.push(x + u * Math.cos(a) + w * Math.sin(a), y, z - u * Math.sin(a) + w * Math.cos(a), B[2] * (0.88 + 0.24 * hash2(i % N, seed + l)),
        Math.cos(t) * Math.cos(a) + Math.sin(t) * Math.sin(a), B[3], -Math.cos(t) * Math.sin(a) + Math.sin(t) * Math.cos(a), 0);
      if (l && i < N) { var o = base + l * (N + 1) + i; idx.push(o - N - 1, o, o - N, o - N, o, o + 1); }
    }
  }
  var c = f.length / 8;
  f.push(x, h * 0.97, z, 1.05, 0, 1, 0, 0);
  for (i = 0; i < N; i++) { idx.push(c - N - 1 + i, c, c - N + i); }
}

var bearings = new Float32Array(26);
function farInit() {
  farProg = R3.program('#define HP highp\nattribute vec4 aD;\nattribute vec4 aN;\nuniform mat4 uVP;\nuniform float uY;\nuniform vec3 uSunC;\nuniform vec3 uSky;\nuniform vec3 uBounce;\n' + R3.FOG_GLSL
    + 'varying vec3 vC;\nvoid main() {\n  vec3 p = vec3(aD.x, aD.y - uY, aD.z);\n  gl_Position = uVP * vec4(p, 1.0);\n  float D = length(p);\n  vec3 v = p / D;\n'
    + '  vec3 n = normalize(aN.xyz);\n  float l = max(dot(n, uSun), 0.0);\n  vec3 c = vec3(0.64, 0.35, 0.23) * aD.w * (uSky * 1.05 + uBounce * 0.6 + uSunC * l);\n'
    + '  float f = 1.0 - exp(-D * uFog.y * 0.80);\n  vC = mix(c, fogClear(v), clamp(f + (1.0 - f) * 0.35 * smoothstep(120.0, -10.0, aD.y), 0.0, 1.0));\n}\n',
  'precision mediump float;\nvarying vec3 vC;\nvoid main() { gl_FragColor = vec4(vC, 1.0); }\n', ['aD', 'aN'], ['uVP', 'uY', 'uSunC', 'uSky', 'uBounce'].concat(R3.FOG_U));
  var f = [];
  var idx = [];
  // Bearing, distance, half width, height. The ones to the left ahead stand in the afterglow behind the photo finish.
  [[74, 2500, 300, 330], [58, 3300, 70, 420], [53, 3500, 44, 350], [40, 4300, 420, 360], [27, 5200, 260, 430], [16, 3900, 90, 390], [6, 5600, 520, 330], [-7, 4700, 200, 460], [-13, 4900, 60, 400],
   [-24, 3300, 330, 340], [-38, 4400, 480, 420], [-52, 3000, 110, 430], [-66, 2800, 420, 360], [92, 3600, 520, 380], [108, 2900, 160, 420], [126, 4200, 600, 400], [-88, 3800, 420, 430], [-108, 3000, 200, 380],
   [148, 4600, 380, 420], [170, 4200, 520, 380], [-132, 4300, 560, 400], [-154, 5000, 420, 430], [33, 7200, 900, 420], [-18, 7600, 1000, 400], [66, 7000, 900, 430], [88, 7400, 900, 400]].sort(function (a, b) { return a[0] - b[0]; }).forEach(function (b, i) { bearings[i] = b[0]; butte(f, idx, b[0], b[1], b[2], b[3], i * 13 + 5); });
  farMesh = meshOf(new Float32Array(f), new Uint16Array(idx));
  farMesh.each = idx.length / 26;
  // The lake: rings of a fan, so that near water has vertices enough for its fog.
  var i;
  var k;
  var a;
  var o;
  var b = [];
  var li = [];
  var RR = [0, 60, 160, 400, 900, 2000, 4200, 9000];
  for (i = 0; i < RR.length; i++) {
    for (k = 0; k <= 16; k++) { a = -Math.PI / 2 + k / 16 * Math.PI; b.push(Math.sin(a) * (RR[i] + 40) * 1.5, 3, Math.cos(a) * RR[i], 0); }
    if (i) { for (k = 0; k < 16; k++) { o = (i - 1) * 17 + k; li.push(o, o + 17, o + 1, o + 1, o + 17, o + 18); } }
  }
  var lb = new ArrayBuffer(b.length / 4 * RIV_V);
  var lf = new Float32Array(lb);
  var l8 = new Uint8Array(lb);
  for (i = 0; i < b.length / 4; i++) { for (k = 0; k < 4; k++) { lf[i * 5 + k] = b[i * 4 + k]; } l8[i * RIV_V + 16] = 255; l8[i * RIV_V + 17] = 13; l8[i * RIV_V + 18] = 255; l8[i * RIV_V + 19] = 128; }
  lake = { x0: 0, z0: EXIT_Z + 150, seen: true, live: { vbo: buffer(gl.ARRAY_BUFFER, new Uint8Array(lb)), ibo: buffer(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(li)), count: li.length } };
}

function farDraw(cam) {
  var pr = R3.use(farProg);
  var u = pr.u;
  gl.disable(gl.CULL_FACE);
  gl.uniformMatrix4fv(u.uVP, false, cam.vp);
  setFog(pr);
  gl.uniform1f(u.uY, cam.y);
  gl.uniform3fv(u.uSunC, light.sunCol);
  gl.uniform3fv(u.uSky, light.sky);
  gl.uniform3fv(u.uBounce, light.bounce);
  gl.bindBuffer(gl.ARRAY_BUFFER, farMesh.vbo);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, farMesh.ibo);
  gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 32, 0);
  gl.vertexAttribPointer(1, 4, gl.FLOAT, false, 32, 16);
  // They are in order round the compass: draw the run of them that is in front.
  var look = Math.atan2(cam.fwd[0], cam.fwd[2]) * 57.2958;
  var from = -1;
  for (var i = 0; i <= 26; i++) {
    var on = i < 26 && Math.abs(((bearings[i] - look + 540) % 360) - 180) < 62;
    if (on && from < 0) { from = i; }
    if (!on && from >= 0) {
      gl.drawElements(gl.TRIANGLES, farMesh.each * (i - from), gl.UNSIGNED_SHORT, farMesh.each * from * 2);
      frameStats.draws++;
      frameStats.tris += farMesh.each * (i - from) / 3;
      from = -1;
    }
  }
}

function lifeInit() {
  vegInit();
  kindsInit();
  fallsInit();
  farInit();
  if (!actor) { actor = Plane.pose(); actor.paint = [0.10, 0.62, 0.57]; }
}
