'use strict';

/**
 * What flies: spray off the bows, drops off the blades, confetti, haze (from river/life.js). Two lists, one laid over the picture
 * and one added to it as light, that go to the card in one buffer and one draw.
 */
var Air = (function () {
  var AIR = null;
  var GLOW = null;
  var airB = null;
  var glowB = null;
  var NA = 700;
  var NG = 160;

  /* loose drops: x, y, z (world), vx, vy, vz, age, life, size, kind */
  var NP = 260;
  var PV = new Float32Array(NP * 10);
  var pn = 0;

  function init() {
    AIR = new R3.DynBuffer(6 * NA);
    GLOW = new R3.DynBuffer(6 * NG);
    // The byte after a corner's place in the picture says which list it is on.
    for (var q = 0; q < 6 * NG; q++) {
      GLOW.mb.u[q * 20 + 14] = 255;
    }
    airB = new Uint8Array(AIR.mb.buf);
    glowB = new Uint8Array(GLOW.mb.buf);
    gl.bindBuffer(gl.ARRAY_BUFFER, AIR.vbo);
    gl.bufferData(gl.ARRAY_BUFFER, 6 * (NA + NG) * 20, gl.DYNAMIC_DRAW);
    P.air = R3.program(VS_HP + 'attribute vec3 aPos;\nattribute vec4 aUV;\nattribute vec4 aCol;\nuniform mat4 uVP;\n' + R3.FOG_GLSL + 'varying vec3 vUV;\nvarying vec4 vCol;\n'
      + 'void main() {\n  gl_Position = uVP * vec4(aPos, 1.0);\n  vUV = aUV.xyz;\n  vCol = vec4(aCol.rgb, aCol.a * (1.0 - fogAmt(aPos)));\n}\n',
      FS_HP + 'uniform sampler2D uTex;\nvarying vec3 vUV;\nvarying vec4 vCol;\nvoid main() {\n  vec4 t = texture2D(uTex, vUV.xy);\n  float a = vCol.a * t.a;\n  gl_FragColor = vec4(vCol.rgb * t.rgb * a, a * (1.0 - vUV.z));\n}\n',
      ['aPos', 'aUV', 'aCol'], ['uVP', 'uTex'].concat(R3.FOG_U));
  }

  function spawn(x, y, z, vx, vy, vz, life, size, kind) {
    var o = pn * 10;
    pn = (pn + 1) % NP;
    PV[o] = x; PV[o + 1] = y; PV[o + 2] = z;
    PV[o + 3] = vx; PV[o + 4] = vy; PV[o + 5] = vz;
    PV[o + 6] = 0; PV[o + 7] = life; PV[o + 8] = size; PV[o + 9] = kind;
  }
  /** Water thrown up at a world place: n drops, up to v metres a second. */
  function splash(x, y, z, n, v, spread, size) {
    for (var i = 0; i < n; i++) {
      var a = Math.random() * 6.283;
      var k = 0.35 + 0.65 * Math.random();
      spawn(x + Math.cos(a) * spread * 0.4, y + 0.03, z + Math.sin(a) * spread * 0.4, Math.cos(a) * v * 0.55 * k, v * (0.55 + 0.6 * Math.random()), Math.sin(a) * v * 0.55 * k, 0.5 + 0.55 * Math.random(), size * (0.5 + Math.random()), 0);
    }
    spawn(x, y + 0.15, z, 0, v * 0.22, 0, 0.7, size * 16, 1);
  }

  /** White water thrown up in a sheet, away from (dx, dz) the way the boat was going: a rock, or the lip of the weir. */
  function burst(x, y, z, dx, dz, n, v) {
    for (var i = 0; i < n; i++) {
      var a = (Math.random() - 0.5) * 2.6;
      var k = v * (0.45 + 0.6 * Math.random());
      var ca = Math.cos(a);
      var sa = Math.sin(a);
      spawn(x + (Math.random() - 0.5) * 1.2, y + 0.05, z + (Math.random() - 0.5) * 1.2, (dx * ca - dz * sa) * k * 0.55, k * (0.75 + 0.5 * Math.random()), (dx * sa + dz * ca) * k * 0.55,
        0.55 + 0.6 * Math.random(), 0.16 + 0.26 * Math.random(), i % 3 === 0 ? 0 : 2);
    }
  }

  /** Water thrown off the bow as a sheet: many fine drops and a little mist, for `amount` seconds' worth. (ox, oz) is out from the hull, (ax, az) ahead, `carry` the speed of the boat. */
  function sheet(x, y, z, ox, oz, ax, az, amount, carry) {
    for (var q = 0; q < 2; q++) {
      var n = amount * (q ? 44 : 190);
      n = Math.floor(n) + (Math.random() < n % 1 ? 1 : 0);
      for (var i = 0; i < n; i++) {
        var out = (q ? 1.0 : 1.4) + 3.6 * Math.random();
        var on = carry * (0.84 + 0.2 * Math.random());
        var b = Math.random() * 1.6;
        spawn(x - ax * b + ox * b * 0.3, y + 0.05, z - az * b + oz * b * 0.3, ox * out + ax * on, q ? 0.9 + 1.2 * Math.random() : 2.2 + 3.0 * Math.random(), oz * out + az * on,
          q ? 0.5 + 0.35 * Math.random() : 0.35 + 0.3 * Math.random(), q ? 0.4 + 0.4 * Math.random() : 0.035 + 0.05 * Math.random(), q ? 3 : 4);
      }
    }
  }

  /* ---------------- soft pictures in the air ---------------- */

  /** A square that faces the camera. */
  function puff(buf, x, y, z, hw, hh, cell, r, g, b, a, spin) {
    if (buf.mb.nv + 6 > buf.mb.maxVerts || a < 2) {
      return;
    }
    var l = Math.sqrt(x * x + z * z) || 1;
    var rx = -z / l;
    var rz = x / l;
    var c = Math.cos(spin || 0);
    var s = Math.sin(spin || 0);
    var u0 = cell[0] * 255 + 0.6;
    var u1 = cell[2] * 255 - 0.6;
    var v0 = cell[1] * 255 + 0.6;
    var v1 = cell[3] * 255 - 0.6;
    for (var k = 0; k < 6; k++) {
      var sx = k === 0 || k === 3 || k === 5 ? -1 : 1;
      var sy = k === 0 || k === 1 || k === 3 ? -1 : 1;
      var qx = (sx * c - sy * s) * hw;
      var qy = (sx * s + sy * c) * hh;
      buf.fxVert(x + rx * qx, y + qy, z + rz * qx, sx < 0 ? u0 : u1, sy < 0 ? v1 : v0, r, g, b, a);
    }
  }
  /** A thin streak between two points, w wide, seen from the camera. */
  function streak(buf, x0, y0, z0, x1, y1, z1, w, r, g, b, a) {
    if (buf.mb.nv + 6 > buf.mb.maxVerts) {
      return;
    }
    var l = Math.sqrt(x0 * x0 + z0 * z0) || 1;
    var rx = -z0 / l * w;
    var rz = x0 / l * w;
    var C = FOLK.white;
    var u = (C[0] + C[2]) * 127;
    var v = (C[1] + C[3]) * 127;
    buf.fxVert(x0 - rx, y0, z0 - rz, u, v, r, g, b, a);
    buf.fxVert(x0 + rx, y0, z0 + rz, u, v, r, g, b, a);
    buf.fxVert(x1 + rx, y1, z1 + rz, u, v, r, g, b, 0);
    buf.fxVert(x0 - rx, y0, z0 - rz, u, v, r, g, b, a);
    buf.fxVert(x1 + rx, y1, z1 + rz, u, v, r, g, b, 0);
    buf.fxVert(x1 - rx, y1, z1 - rz, u, v, r, g, b, 0);
  }

  function drops(dt) {
    var fr = Math.min(255, lum.foam[0] * 245);
    var fg = Math.min(255, lum.foam[1] * 245);
    var fb = Math.min(255, lum.foam[2] * 250);
    for (var i = 0; i < NP; i++) {
      var o = i * 10;
      if (PV[o + 6] >= PV[o + 7]) {
        continue;
      }
      var a = PV[o + 6] += dt;
      var life = PV[o + 7];
      if (a >= life) {
        continue;
      }
      if (PV[o + 9] !== 1) {
        PV[o + 4] -= (PV[o + 9] === 3 ? 4 : 9.8) * dt;
      } else {
        PV[o + 4] *= 1 - 1.5 * dt;
      }
      PV[o] += PV[o + 3] * dt;
      PV[o + 1] += PV[o + 4] * dt;
      PV[o + 2] += PV[o + 5] * dt;
      if (PV[o + 9] !== 1 && PV[o + 1] < -(PV[o + 9] >= 2 ? 2.2 : 0.02)) {
        PV[o + 6] = life;
        continue;
      }
      var x = PV[o] - cam.x;
      var y = PV[o + 1] - cam.y;
      var z = PV[o + 2] - cam.z;
      if (x * cam.fwd[0] + z * cam.fwd[2] < 0.8) {
        continue;
      }
      var k = a / life;
      if (PV[o + 9] === 0 || PV[o + 9] === 4) {
        var s = PV[o + 8] * (PV[o + 8] > 0.12 ? 0.3 : 1);
        // Drawn out the way it flies.
        var l = Math.sqrt(x * x + z * z) || 1;
        var vr = (PV[o + 5] * x - PV[o + 3] * z) / l;
        var vy = PV[o + 4];
        var sp = Math.sqrt(vr * vr + vy * vy);
        puff(AIR, x, y, z, s * 0.72, s * (0.8 + 0.42 * sp), FOLK.spark, fr, fg, fb, 235 * (1 - k * k), Math.atan2(-vr, vy));
      } else if (PV[o + 9] === 2) {
        s = PV[o + 8] * (0.7 + 1.5 * k);
        puff(AIR, x, y, z, s, s * 1.25, FOLK.spray, fr, fg, fb, 250 * (1 - k) * Math.min(1, k * 12), i + a * 2);
      } else if (PV[o + 9] === 3) {
        s = PV[o + 8] * (0.8 + 1.1 * k);
        puff(AIR, x, y, z, s * 1.2, s * 0.8, FOLK.mist, fr, fg, fb, 125 * (1 - k) * Math.min(1, k * 8), i + a);
      } else {
        s = PV[o + 8] * (0.6 + 0.9 * k);
        puff(AIR, x, y, z, s, s * 0.8, FOLK.mist, fr, fg, fb, 90 * (1 - k), i);
      }
    }
  }


  /** Start a frame's lists; drops move and are laid down first. */
  function begin(dt) {
    AIR.mb.nv = 0;
    GLOW.mb.nv = 0;
    drops(dt);
  }
  function upload() {
    var n = AIR.mb.nv * 20;
    gl.bindBuffer(gl.ARRAY_BUFFER, AIR.vbo);
    if (n) {
      gl.bufferSubData(gl.ARRAY_BUFFER, 0, airB.subarray(0, n));
    }
    if (GLOW.mb.nv) {
      gl.bufferSubData(gl.ARRAY_BUFFER, n, glowB.subarray(0, GLOW.mb.nv * 20));
    }
  }

  function drawAir(vp) {
    var n = AIR.mb.nv + GLOW.mb.nv;
    if (!n) {
      return;
    }
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    var pr = R3.use(P.air);
    gl.uniformMatrix4fv(pr.u.uVP, false, vp);
    setFog(pr);
    bindTex(0, Tex.folk, pr.u.uTex);
    gl.bindBuffer(gl.ARRAY_BUFFER, AIR.vbo);
    gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 20, 0);
    gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 20, 12);
    gl.vertexAttribPointer(2, 4, gl.UNSIGNED_BYTE, true, 20, 16);
    gl.drawArrays(gl.TRIANGLES, 0, n);
    frameStats.draws++;
    frameStats.tris += n / 3;
  }

  return { init: init, begin: begin, upload: upload, draw: drawAir, spawn: spawn, splash: splash, burst: burst, sheet: sheet,
    puff: function (glow, x, y, z, hw, hh, cell, r, g, b, a, spin) { puff(glow ? GLOW : AIR, x, y, z, hw, hh, cell, r, g, b, a, spin); },
    streak: function (glow, x0, y0, z0, x1, y1, z1, w, r, g, b, a) { streak(glow ? GLOW : AIR, x0, y0, z0, x1, y1, z1, w, r, g, b, a); } };
})();
