'use strict';

/**
 * Everybody: you, the survivors and the horde. The bodies are sculpted by tools/scene/zombie/people.py
 * (texbody.js, texfolk.js); here they get a skeleton of thirteen bones, bent on the GPU, and a gait.
 *
 * A gait is feet first. Each foot is put down at a place on the road and stays there until it is lifted,
 * so nobody skates whatever the speed does; the legs are bent to reach (two bones, one knee), and the
 * body rides on top. You run; walkers lurch on uneven legs with their arms out; the dasher sprints; the
 * brute stamps.
 */

var SKIN_VS =
  'attribute vec4 aPos;\n' +
  'attribute vec4 aNor;\n' +
  'attribute vec2 aUV;\n' +
  'attribute vec4 aBon;\n' +
  'uniform mat4 uVP;\n' +
  'uniform vec4 uM[42];\n' +
  AIR_VS +
  'varying vec2 vUV;\n' +
  'varying vec3 vN;\n' +
  'varying vec3 vE;\n' +
  'void main() {\n' +
  '  vec4 q = vec4(aPos.xyz * 0.0001220703125, 1.0);\n' +
  '  int i = int(aBon.x) * 3;\n' +
  '  int j = int(aBon.y) * 3;\n' +
  '  float w = aBon.z * 0.00392156863;\n' +
  '  vec4 a = uM[i] * w + uM[j] * (1.0 - w);\n' +
  '  vec4 b = uM[i + 1] * w + uM[j + 1] * (1.0 - w);\n' +
  '  vec4 c = uM[i + 2] * w + uM[j + 2] * (1.0 - w);\n' +
  '  vec3 p = vec3(dot(a, q), dot(b, q), dot(c, q));\n' +
  '  vN = vec3(dot(a.xyz, aNor.xyz), dot(b.xyz, aNor.xyz), dot(c.xyz, aNor.xyz));\n' +
  '  vE = -normalize(p);\n' +
  '  vUV = aUV;\n' +
  '  air(p);\n' +
  '  gl_Position = uVP * vec4(p, 1.0);\n' +
  '}\n';

var SKIN_FS =
  'precision mediump float;\n' +
  'uniform sampler2D uTex;\n' +
  'uniform vec3 uKey;\n' +
  'uniform vec3 uKeyC;\n' +
  'uniform vec3 uSky;\n' +
  'uniform vec3 uGnd;\n' +
  'uniform vec3 uWarm;\n' +         // towards the nearest lamp, or the torch
  'uniform vec3 uWarmC;\n' +
  'uniform vec4 uRim;\n' +          // the moon round the edge of them; w how much the eyes and lamps shine
  'uniform vec4 uTint;\n' +         // cloth that takes a colour; w a wash over the whole figure
  'uniform vec3 uWash;\n' +
  'varying vec2 vUV;\n' +
  'varying vec3 vN;\n' +
  'varying vec3 vE;\n' +
  SHOW_FS +
  'void main() {\n' +
  '  vec4 t = texture2D(uTex, vUV);\n' +
  '  vec3 al = t.rgb * t.rgb;\n' +
  '  float ta = (t.a - 0.15) * 1.176;\n' +
  '  float m = max(1.0 - abs(ta - 0.5) * 5.0, 0.0);\n' +
  '  al *= mix(vec3(1.0), uTint.rgb, m);\n' +
  '  vec3 n = normalize(vN);\n' +
  '  float k = max(dot(n, uKey), 0.0);\n' +
  '  float w = max(dot(n, uWarm) * 0.75 + 0.25, 0.0);\n' +
  '  float e = 1.0 - max(dot(n, vE), 0.0);\n' +
  '  e *= e * e;\n' +
  '  vec3 l = mix(uGnd, uSky, n.y * 0.5 + 0.5) + uKeyC * k + uWarmC * (w * w);\n' +
  '  vec3 c = al * l + uRim.rgb * (e * (0.30 + 0.70 * max(dot(n, uKey) + 0.35, 0.0)) * (0.25 + al * 1.6));\n' +
  '  float g = clamp(1.0 - ta * 2.2, 0.0, 1.0);\n' +
  '  c = mix(c, t.rgb * t.rgb * uRim.w, g * step(0.01, uRim.w));\n' +
  '  c = mix(c, uWash, uTint.w);\n' +
  '  gl_FragColor = vec4(show(c), 1.0);\n' +
  '}\n';

var Folk = (function () {
  var pr = null;
  var vb = null;
  var ib = null;
  var tex = {};
  var bytes = null;
  var plain = [1, 1, 1, 0];

  function init() {
    pr = R3.program(SKIN_VS, SKIN_FS, ['aPos', 'aNor', 'aUV', 'aBon'],
      ['uVP', 'uM', 'uTex', 'uKey', 'uKeyC', 'uSky', 'uGnd', 'uWarm', 'uWarmC', 'uRim', 'uTint', 'uWash'].concat(AIR_U));
    if (!bytes) {
      var s = window.atob(FOLK_DATA);
      bytes = new Uint8Array(s.length);
      for (var i = 0; i < s.length; i++) { bytes[i] = s.charCodeAt(i); }
      window.FOLK_DATA = '';
      Object.keys(FOLK_MESH).forEach(prepare);
    }
    vb = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vb);
    gl.bufferData(gl.ARRAY_BUFFER, bytes, gl.STATIC_DRAW);
    ib = gl.createBuffer();
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ib);
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, bytes, gl.STATIC_DRAW);
    Object.keys(FOLK_PIC).forEach(function (n) {
      tex[n] = dotTex(120, 120, 130, 255);
      picture(FOLK_PIC[n], function (im) { tex[n] = texFrom(im, false, true); });
    });
  }

  /** The skeleton in the shape the gaits want: lengths, and which way each limb points at rest. */
  function prepare(n) {
    var m = FOLK_MESH[n];
    var p = m.piv;
    function at(i) { return [p[i * 3], p[i * 3 + 1], p[i * 3 + 2]]; }
    function dir(a, b) {
      var d = [b[0] - a[0], b[1] - a[1], b[2] - a[2]];
      var l = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
      return [d[0] / l, d[1] / l, d[2] / l, l];
    }
    m.name = n;
    m.idx = m.at + m.v * 20;
    m.arm = [dir(at(3), at(4)), dir(at(5), at(6))];
    m.fore = [dir(at(4), [m.hand[0], m.hand[1], m.hand[2]]), dir(at(6), [m.hand[3], m.hand[4], m.hand[5]])];
    m.thigh = [dir(at(7), at(8)), dir(at(10), at(11))];
    m.shin = [dir(at(8), at(9)), dir(at(11), at(12))];
    m.ank = p[9 * 3 + 1];
    m.leg = m.thigh[0][3] + m.shin[0][3];
    m.hipY = p[7 * 3 + 1];
  }

  /** Once a pass: the light that is the same for all of them. */
  function begin(vp, rim) {
    R3.use(pr);
    var u = pr.u;
    gl.uniformMatrix4fv(u.uVP, false, vp);
    setAir(pr);
    gl.uniform1i(u.uTex, 0);
    gl.uniform3fv(u.uKey, night.key);
    gl.uniform3fv(u.uKeyC, night.keyCol);
    gl.uniform3fv(u.uSky, night.sky);
    gl.uniform3fv(u.uGnd, night.gnd);
    var r = rim === undefined ? 1 : rim;
    gl.uniform4f(u.uRim, night.keyCol[0] * r, night.keyCol[1] * r, night.keyCol[2] * r, 2.6);
    gl.uniform3f(u.uWash, 0, 0, 0);
    gl.uniform4fv(u.uTint, plain);
    gl.bindBuffer(gl.ARRAY_BUFFER, vb);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ib);
    gl.enable(gl.CULL_FACE);
    gl.disable(gl.BLEND);
    gl.depthMask(true);
  }

  /** One figure. f.bones is its matrices relative to the lens; f.warm / f.warmCol the lamp nearest to it. */
  function draw(f) {
    var m = f.mesh;
    var u = pr.u;
    gl.uniform4fv(u.uM, f.bones);
    gl.uniform3fv(u.uWarm, f.warm);
    gl.uniform3fv(u.uWarmC, f.warmCol);
    gl.uniform4fv(u.uTint, f.tint);
    bindTex(0, tex[m.name]);
    gl.vertexAttribPointer(0, 4, gl.SHORT, false, 20, m.at);
    gl.vertexAttribPointer(1, 4, gl.BYTE, true, 20, m.at + 8);
    gl.vertexAttribPointer(2, 2, gl.UNSIGNED_SHORT, true, 20, m.at + 12);
    gl.vertexAttribPointer(3, 4, gl.UNSIGNED_BYTE, false, 20, m.at + 16);
    gl.drawElements(gl.TRIANGLES, m.t * 3, gl.UNSIGNED_SHORT, m.idx);
    drew(m.t);
  }

  return { init: init, begin: begin, draw: draw, program: function () { return pr; } };
})();

/* ---------------- rotations, as rows of three ---------------- */

/** The turn that takes direction a to direction b by the shortest way, times s. */
function arcTo(o, a, bx, by, bz) {
  var ax = a[0];
  var ay = a[1];
  var az = a[2];
  var x = ay * bz - az * by;
  var y = az * bx - ax * bz;
  var z = ax * by - ay * bx;
  var c = ax * bx + ay * by + az * bz;
  var k = 1 / Math.max(1 + c, 0.02);
  o[0] = c + k * x * x; o[1] = k * x * y - z; o[2] = k * x * z + y;
  o[3] = k * x * y + z; o[4] = c + k * y * y; o[5] = k * y * z - x;
  o[6] = k * x * z - y; o[7] = k * y * z + x; o[8] = c + k * z * z;
  return o;
}

/** Turn (about up), then lean (forward positive), then roll (to their left positive). */
function turnOf(o, yaw, lean, roll) {
  var cy = Math.cos(yaw), sy = Math.sin(yaw), cx = Math.cos(lean), sx = Math.sin(lean), cz = Math.cos(roll), sz = Math.sin(roll);
  // Ry * Rx * Rz
  o[0] = cy * cz + sy * sx * sz; o[1] = -cy * sz + sy * sx * cz; o[2] = sy * cx;
  o[3] = cx * sz; o[4] = cx * cz; o[5] = -sx;
  o[6] = -sy * cz + cy * sx * sz; o[7] = sy * sz + cy * sx * cz; o[8] = cy * cx;
  return o;
}

function mul3(o, a, b) {
  for (var r = 0; r < 9; r += 3) {
    var x = a[r], y = a[r + 1], z = a[r + 2];
    o[r] = x * b[0] + y * b[3] + z * b[6];
    o[r + 1] = x * b[1] + y * b[4] + z * b[7];
    o[r + 2] = x * b[2] + y * b[5] + z * b[8];
  }
  return o;
}

/* ---------------- a figure ---------------- */

/** How each kind moves. cyc: metres to a pair of strides at speed; duty: the share of it a foot is down. */
var GAITS = {
  you: { cyc: 2.75, duty: 0.32, lift: 0.22, kick: 0.38, bob: 0.055, lean: 0.23, sway: 0.012, twist: 0.16, wide: 0.06, slow: 0.5 },
  survivor: { cyc: 2.35, duty: 0.36, lift: 0.14, kick: 0.24, bob: 0.045, lean: 0.10, sway: 0.02, twist: 0.12, wide: 0.08, slow: 0.4 },
  walker: { cyc: 2.05, duty: 0.44, lift: 0.10, kick: 0.10, bob: 0.050, lean: 0.20, sway: 0.055, twist: 0.10, wide: 0.13, slow: 0.35 },
  dasher: { cyc: 3.10, duty: 0.28, lift: 0.22, kick: 0.40, bob: 0.060, lean: 0.34, sway: 0.02, twist: 0.20, wide: 0.05, slow: 0.4 },
  brute: { cyc: 2.90, duty: 0.46, lift: 0.20, kick: 0.10, bob: 0.075, lean: 0.24, sway: 0.075, twist: 0.12, wide: 0.24, slow: 0.4 }
};

function Figure(name, gait, seed) {
  var r = seeded(seed || 1);
  this.mesh = FOLK_MESH[name];
  this.g = GAITS[gait];
  this.kind = gait;
  this.scale = 1;
  this.s = 0;                       // metres along the road
  this.lat = 0;                     // and to the side
  this.yaw = 0;                     // turned from the way the road goes
  this.v = 0;
  this.ph = r();                    // where in the stride: the left foot lands at 0, the right at one half
  this.bones = new Float32Array(168);
  this.warm = [0, 0.7, -0.7];
  this.warmCol = [0, 0, 0];
  this.tint = [1, 1, 1, 0];
  this.odd = [r(), r(), r(), r(), r(), r()];
  this.foot = [new Step(), new Step()];
  // what the pose is given from outside
  this.push = 0;                    // you: the drive, 0..1
  this.back = 0;                    // you: looking over your shoulder
  this.hurt = 0;                    // a limp
  this.reach = 0;                   // arms out, 0..1
  this.loom = 0;                    // bent right over somebody
  this.beat = 0;                    // pounding on something
  this.wave = 0;                    // waving for help
  this.fall = 0;                    // on their back, 0..1
  this.wind = 0;                    // the brute: drawing itself up
  this.charge = 0;
  this.up = 0;                      // off the ground
  this.dazed = 0;
  this.lookX = 0;                   // head turned towards, on top of everything
  this.lookY = 0;
  this.t = r() * 20;
  this.land = 0;                    // since a foot last came down, for thumps
  this.head = [0, 0, 0];
  this.handL = [0, 0, 0];
  this.handR = [0, 0, 0];
  this.hips = [0, 0, 0];
}

function Step() {
  this.down = false;
  this.s = 0;                       // where it stands, metres along and to the side
  this.lat = 0;
  this.from = 0;                    // while it is in the air: where it left
  this.fromLat = 0;
  this.y = 0;
  this.tip = 0;                     // the heel up, radians
  this.z = 0;                       // ahead of the hips
  this.x = 0;
}

var P_ROT = [];
(function () { for (var i = 0; i < 24; i++) { P_ROT.push(new Float64Array(9)); } })();
var P_AT = new Float64Array(42);
var P_ROOT = new Float64Array(9);
var P_TMP = new Float64Array(9);

/** Moves the legs on by dt. The body's place (s, lat, v) is set already. */
Figure.prototype.walk = function (dt) {
  var g = this.g;
  var v = Math.max(0, this.v);
  var fast = smooth01(v / 2.6);
  var cyc = Math.max(0.10, g.cyc * (0.25 + 0.75 * smooth01(v / 3.4)) * (1 + 0.30 * this.push) * fast * this.scale);
  var rate = Math.max(v / cyc, 0.42 * g.slow * (1 - fast));
  rate = Math.min(rate, 2.6);
  this.t += dt;
  this.fast = fast;
  this.cyc = cyc;
  this.ph += rate * dt;
  this.rate = rate;
  if (this.ph > 1e4) { this.ph -= 1e4; }
  this.land += dt;
  var duty = g.duty + (0.62 - g.duty) * (1 - fast);
  for (var i = 0; i < 2; i++) {
    var f = this.foot[i];
    var sg = i ? -1 : 1;
    var lame = this.kind === 'walker' ? (i ? 0.06 : -0.02) : 0;
    var d = duty + lame + (i === 0 ? this.hurt * -0.10 : this.hurt * 0.08);
    var u = this.ph + (i ? 0.5 : 0);
    u -= Math.floor(u);
    var reachOut = cyc * d * (this.kind === 'you' ? 0.40 : 0.46);
    var wide = g.wide * this.scale * sg;
    if (u < d) {
      if (!f.down) {
        f.down = true;
        f.s = this.s + reachOut * (1 - u / d) - v * 0 + (u * cyc) * 0;
        f.lat = this.lat + wide;
        f.hit = true;
        this.land = 0;
      }
      // A planted foot stays where it is, until the leg cannot reach it: after a long frame, or when the
      // app has been quiet and the body has caught up, it is brought along. (Before, the hips were let
      // down to reach it, and you ran waist-deep in the road.)
      f.z = clamp(f.s - this.s, -0.64 * this.mesh.leg * this.scale, 0.50 * this.mesh.leg * this.scale);
      f.x = clamp(f.lat - this.lat, wide - 0.22 * this.scale, wide + 0.22 * this.scale);
      f.s = this.s + f.z;
      f.lat = this.lat + f.x;
      var k = u / d;
      f.y = 0;
      f.tip = fast * smooth01((k - 0.55) / 0.45) * 0.95 - fast * 0.18 * (1 - smooth01(k / 0.18));
    } else {
      if (f.down) {
        f.down = false;
        f.from = clamp(f.s - this.s, -0.75 * this.mesh.leg * this.scale, 0.50 * this.mesh.leg * this.scale);
        f.fromLat = clamp(f.lat - this.lat, wide - 0.22 * this.scale, wide + 0.22 * this.scale);
      }
      var a = (u - d) / (1 - d);
      var e = a * a * (3 - 2 * a);
      f.z = f.from + (reachOut - f.from) * e;
      f.x = f.fromLat + (wide - f.fromLat) * e;
      var lift = g.lift * (0.35 + 0.65 * fast);
      f.y = lift * Math.sin(Math.PI * Math.pow(a, 0.85)) + g.kick * fast * Math.pow(Math.sin(Math.PI * Math.min(1, a * 1.35)), 2) * (1 + 0.25 * this.push);
      f.y *= this.scale;
      f.tip = fast * (0.95 * (1 - smooth01(a / 0.75)) + 0.55 * Math.sin(Math.PI * Math.min(1, a * 1.5)) - 0.18 * smooth01((a - 0.7) / 0.3)) * (this.kind === 'walker' ? 0.7 : 1);
    }
  }
};

/** Bends the skeleton and writes the matrices, relative to the lens at (ex, ey, ez). */
Figure.prototype.pose = function (ex, ey, ez) {
  var m = this.mesh;
  var g = this.g;
  var piv = m.piv;
  var S = this.scale;
  var fast = this.fast || 0;
  var tau = Math.PI * 2;
  var w = this.ph * tau;
  var t = this.t;
  var o = this.odd;
  var you = this.kind === 'you';
  var dead = this.kind === 'walker' || this.kind === 'brute' || this.kind === 'dasher';
  var push = this.push;
  var R = P_ROT;
  var A = P_AT;
  var i;

  /* the body: down as each foot takes the weight, up as it leaves; over the foot that is down */
  var bob = -Math.cos(2 * w - 1.5) * g.bob * (0.25 + 0.75 * fast) * (1 + 0.35 * push);
  var sway = Math.sin(w + 0.5) * g.sway * (0.5 + 0.5 * fast);
  var lean = g.lean * (0.30 + 0.70 * fast) + push * 0.21 + this.charge * 0.30 * (1 - this.loom) - this.wind * 0.42 + this.loom * 0.78;
  var twist = Math.sin(w + 0.35) * g.twist * (0.3 + 0.7 * fast) * (1 + 0.4 * push);
  var roll = -Math.sin(w + 0.4) * g.sway * 1.6;
  var drop = 0.030 + 0.035 * fast + push * 0.045 + this.wind * 0.16 + this.beat * 0.05 + this.loom * 0.09;
  if (dead) {
    roll += (o[0] - 0.5) * 0.24 + Math.sin(t * 1.1 + o[1] * 9) * 0.05;
    lean += (o[2] - 0.4) * 0.14 + Math.sin(t * 0.8 + o[3] * 9) * 0.04 - this.dazed * 0.35;
    sway += Math.sin(t * 0.9 + o[4] * 9) * 0.04 * (1 - fast);
    bob -= 0.035 * fast * Math.max(0, Math.sin(w + 1.2));          // drops onto the bad leg
  }
  if (this.hurt > 0) {
    drop += 0.03 * this.hurt;
    bob -= 0.055 * this.hurt * Math.max(0, Math.sin(w + 0.9));
    roll += 0.10 * this.hurt * Math.sin(w + 0.9);
  }
  var hipY = m.hipY - drop + bob;
  // never so high that a planted foot cannot reach the ground
  for (i = 0; i < 2; i++) {
    var f0 = this.foot[i];
    if (f0.down) {
      var zz = f0.z / S;
      var hi = Math.sqrt(Math.max(0.04, m.leg * m.leg * 0.985 - zz * zz)) + m.ank + Math.sin(Math.max(0, f0.tip)) * 0.13;
      hipY = Math.min(hipY, Math.max(hi, m.hipY * 0.84));
    }
  }
  // pelvis
  turnOf(R[0], twist * 0.55, lean * 0.45, roll * 0.7);
  A[0] = sway;
  A[1] = hipY - m.hipY + piv[1];
  A[2] = -lean * 0.04;
  // chest: the shoulders swing against the hips
  turnOf(P_TMP, -twist * 1.45 + this.back * 0.55, lean * 0.62, -roll * 1.1);
  mul3(R[1], R[0], P_TMP);
  place(A, 1, 0, R[0], piv);
  // head: level again, looking where it is told
  var hy = this.lookX + this.back * 1.05 + twist * 0.7;
  var hx = this.lookY - lean * (dead ? 0.55 : 0.80) + (you ? -0.02 : 0) - this.loom * 0.42;
  var hr = 0;
  if (dead) {
    hy += (o[1] - 0.5) * 0.35 + Math.sin(w * 0.5 + o[5] * 9) * 0.10;
    hx += 0.05 + Math.sin(2 * w + 1) * 0.07 * fast;
    hr = (o[3] - 0.5) * 0.75 + Math.sin(w + o[2] * 6) * 0.12 + this.dazed * 0.5 * Math.sin(t * 5);
  }
  turnOf(P_TMP, hy, hx, hr);
  mul3(R[2], R[1], P_TMP);
  place(A, 2, 1, R[1], piv);

  /* arms, as directions seen from the chest: x to their left, y up, z ahead */
  for (i = 0; i < 2; i++) {
    var sg = i ? -1 : 1;
    var sw = -Math.sin(w + (i ? Math.PI : 0) + 0.15) * -1;          // the arm goes with the other leg
    var ux, uy, uz, fx, fy, fz;
    if (you || this.kind === 'survivor' || this.kind === 'dasher') {
      var amp = (0.28 + 0.62 * fast) * (1 + 0.70 * push);
      var up = -sw * amp - (this.kind === 'dasher' ? 0.1 : 0.12);      // forward positive
      ux = sg * (0.20 + 0.05 * push); uy = -Math.cos(up); uz = Math.sin(up);
      var bend = 0.35 + 1.25 * fast + 0.25 * sw * -fast;                // the elbow
      var fa = up + bend;
      fx = sg * (0.05 - 0.30 * fast * Math.max(0, Math.sin(up + 0.4))); fy = -Math.cos(fa); fz = Math.sin(fa);
      if (this.kind === 'dasher' && this.charge > 0) {
        // all arms: flung about like wet rope
        var fl = this.charge;
        var q = w + i * 2.6;
        ux = lerp(ux, sg * (0.7 + 0.3 * Math.sin(q * 1.0)), fl); uy = lerp(uy, 0.25 + 0.75 * Math.sin(q), fl * 0.8); uz = lerp(uz, 0.35 + 0.6 * Math.cos(q), fl * 0.8);
        fx = lerp(fx, sg * 0.35 * Math.sin(q * 1.0 + 1.3), fl); fy = lerp(fy, 0.5 + 0.7 * Math.sin(q - 1.0), fl * 0.8); fz = lerp(fz, 0.7 + 0.4 * Math.cos(q - 1.0), fl * 0.8);
      }
    } else if (this.kind === 'walker') {
      // out in front, never level, jolted by every step; at rest they hang
      var jolt = Math.sin(2 * w + 0.8 + i) * 0.14 * fast;
      var hg = (o[i] - 0.5) * 0.55 + jolt + Math.sin(t * 1.7 + o[4 + i] * 9) * 0.07;
      var rr = this.reach * (0.65 + 0.5 * o[2 + i]);
      rr = Math.min(1.15, rr);
      var an = -0.25 + 1.75 * rr + hg * 0.6;
      ux = sg * (0.24 + 0.18 * (1 - rr)) + (o[5] - 0.5) * 0.2; uy = -Math.cos(an); uz = Math.sin(an);
      var an2 = an + 0.25 + 0.45 * (1 - rr) - 0.15 * Math.sin(w + i * 2) * fast;
      fx = -sg * 0.12 * rr + sg * 0.05; fy = -Math.cos(an2); fz = Math.sin(an2);
    } else {
      // the brute: knuckles low and swinging, both fists up for the wind-up
      var sb = Math.sin(w + (i ? Math.PI : 0)) * 0.55 * fast;
      ux = sg * 0.55; uy = -0.86; uz = sb + 0.10;
      fx = sg * 0.02; fy = -0.80; fz = sb + 0.55;
      var wi = this.wind;
      if (wi > 0) {
        var sh = Math.sin(t * 34 + i) * 0.04 * wi;
        ux = lerp(ux, sg * 0.80, wi); uy = lerp(uy, 0.55 + sh, wi); uz = lerp(uz, -0.10, wi);
        fx = lerp(fx, -sg * 0.30, wi); fy = lerp(fy, 0.95 + sh, wi); fz = lerp(fz, 0.10, wi);
      }
      var ch = this.charge * (1 - wi);
      if (ch > 0) {
        ux = lerp(ux, sg * 0.62, ch); uy = lerp(uy, -0.30, ch); uz = lerp(uz, 0.72 + sb * 0.4, ch);
        fx = lerp(fx, -sg * 0.10, ch); fy = lerp(fy, 0.12 + sb * 0.3, ch); fz = lerp(fz, 1.0, ch);
      }
    }
    if (this.beat > 0) {
      // fists on planks, one after the other
      var b = Math.sin(t * 6.4 + o[0] * 20 + i * 2.6);
      var bk = this.beat;
      ux = lerp(ux, sg * 0.30, bk); uy = lerp(uy, 0.25 + 0.35 * b, bk); uz = lerp(uz, 0.80, bk);
      fx = lerp(fx, -sg * 0.05, bk); fy = lerp(fy, 0.35 + 0.95 * b, bk); fz = lerp(fz, 0.75 - 0.2 * b, bk);
    }
    if (this.wave > 0) {
      var wv = this.wave;
      var c = Math.sin(t * 7 + i * 0.4) * 0.45;
      ux = lerp(ux, sg * 0.62, wv); uy = lerp(uy, 0.78, wv); uz = lerp(uz, 0.05, wv);
      fx = lerp(fx, sg * 0.10 + c, wv); fy = lerp(fy, 1, wv); fz = lerp(fz, 0.05, wv);
    }
    if (this.fall > 0) {
      var fk = this.fall;
      var kk = Math.sin(t * 9 + i * 2 + o[1] * 9);
      ux = lerp(ux, sg * 0.9, fk); uy = lerp(uy, 0.30, fk); uz = lerp(uz, 0.45 + 0.2 * kk, fk);
      fx = lerp(fx, sg * 0.4, fk); fy = lerp(fy, 0.35 + 0.3 * kk, fk); fz = lerp(fz, 0.8, fk);
    }
    if (this.dazed > 0 && dead) {
      // an arm across the eyes
      var dz = this.dazed * (1 - this.fall);
      ux = lerp(ux, sg * 0.45, dz); uy = lerp(uy, 0.05 + 0.1 * Math.sin(t * 3 + i), dz); uz = lerp(uz, 0.8, dz);
      fx = lerp(fx, -sg * 0.75, dz); fy = lerp(fy, 0.62, dz); fz = lerp(fz, 0.15, dz);
    }
    var bu = 3 + i * 2;
    aim(R[bu], R[1], m.arm[i], ux, uy, uz);
    place(A, bu, 1, R[1], piv);
    aim(R[bu + 1], R[1], m.fore[i], fx, fy, fz);
    place(A, bu + 1, bu, R[bu], piv);
  }

  /* legs: from the hip to where the foot is */
  for (i = 0; i < 2; i++) {
    var f = this.foot[i];
    var bh = 7 + i * 3;
    place(A, bh, 0, R[0], piv);
    var tip = f.tip;
    var fall = this.fall;
    var gx = f.x / S;
    var gy = m.ank + f.y / S + Math.sin(Math.max(0, tip)) * 0.13 + (f.ground || 0) / S;
    var gz = f.z / S - 0.012 + (1 - Math.cos(tip)) * 0.10;
    if (fall > 0) {
      var kc = Math.sin(t * 8 + i * 3.1 + o[2] * 7);
      gx = lerp(gx, (i ? -1 : 1) * 0.20, fall); gy = lerp(gy, m.hipY - 0.62 + 0.10 * kc, fall); gz = lerp(gz, 0.42 + 0.12 * kc, fall);
    }
    var dx = gx - A[bh * 3];
    var dy = gy - A[bh * 3 + 1];
    var dz2 = gz - A[bh * 3 + 2];
    var L = Math.sqrt(dx * dx + dy * dy + dz2 * dz2);
    var l1 = m.thigh[i][3];
    var l2 = m.shin[i][3];
    var Lc = clamp(L, Math.abs(l1 - l2) + 0.05, (l1 + l2) * 0.999);
    var ca = clamp((l1 * l1 + Lc * Lc - l2 * l2) / (2 * l1 * Lc), -1, 1);
    var sa = Math.sqrt(1 - ca * ca);
    dx /= L; dy /= L; dz2 /= L;
    // the knee goes forward: ahead, made square to the line from hip to foot
    var kx = -dx * dz2 + (i ? -0.10 : 0.10);
    var ky = -dy * dz2;
    var kz = 1 - dz2 * dz2;
    var kl = Math.sqrt(kx * kx + ky * ky + kz * kz) || 1;
    var tx = dx * ca + kx / kl * sa;
    var ty = dy * ca + ky / kl * sa;
    var tz = dz2 * ca + kz / kl * sa;
    arcTo(R[bh], m.thigh[i], tx, ty, tz);
    place(A, bh + 1, bh, R[bh], piv);
    var ax = A[bh * 3] + dx * Lc - A[bh * 3 + 3];
    var ay = A[bh * 3 + 1] + dy * Lc - A[bh * 3 + 4];
    var az = A[bh * 3 + 2] + dz2 * Lc - A[bh * 3 + 5];
    var al = Math.sqrt(ax * ax + ay * ay + az * az) || 1;
    arcTo(R[bh + 1], m.shin[i], ax / al, ay / al, az / al);
    place(A, bh + 2, bh + 1, R[bh + 1], piv);
    turnOf(R[bh + 2], (i ? -1 : 1) * 0.10, tip + fall * -0.5, 0);
  }
  for (i = 0; i < 9; i++) { R[13][i] = R[1][i]; }
  place(A, 13, 1, R[1], piv);

  /* into the street: turned with the road, laid down if they have fallen, scaled, and seen from the lens */
  var yaw = Math.PI - roadTurn(this.s) - this.yaw;
  turnOf(P_ROOT, yaw, -this.fall * 1.45, 0);
  var wx = roadX(this.s) + this.lat - ex;
  var wy = roadY(this.s) + this.up - ey - this.fall * 0.02;
  var wz = -this.s - ez;
  var fz0 = this.fall * -0.35 * S;
  // laid down about the hips, not the feet
  var hipDrop = this.fall * (m.hipY - 0.20);
  var B = this.bones;
  for (i = 0; i < 14; i++) {
    var r = R[i];
    var px = piv[i * 3], py = piv[i * 3 + 1], pz = piv[i * 3 + 2];
    var qx = A[i * 3] - (r[0] * px + r[1] * py + r[2] * pz);
    var qy = A[i * 3 + 1] - (r[3] * px + r[4] * py + r[5] * pz) - (this.fall > 0 ? m.hipY * this.fall : 0);
    var qz = A[i * 3 + 2] - (r[6] * px + r[7] * py + r[8] * pz);
    for (var k = 0; k < 3; k++) {
      var a = P_ROOT[k * 3] * S, b2 = P_ROOT[k * 3 + 1] * S, c2 = P_ROOT[k * 3 + 2] * S;
      var n = i * 12 + k * 4;
      B[n] = a * r[0] + b2 * r[3] + c2 * r[6];
      B[n + 1] = a * r[1] + b2 * r[4] + c2 * r[7];
      B[n + 2] = a * r[2] + b2 * r[5] + c2 * r[8];
      B[n + 3] = a * qx + b2 * qy + c2 * qz + (k === 0 ? wx : k === 1 ? wy + (this.fall > 0 ? (m.hipY * S) * this.fall - hipDrop * S : 0) : wz + fz0 * P_ROOT[8] / S * 0);
    }
  }
  spot(this.head, B, 2, m.face);
  spot3(this.handL, B, 4, m.hand, 0);
  spot3(this.handR, B, 6, m.hand, 3);
  this.hips[0] = B[3] + B[1] * m.hipY;
  this.hips[1] = B[7] + B[5] * m.hipY;
  this.hips[2] = B[11] + B[9] * m.hipY;
};

function spot(o, B, bone, p) {
  var n = bone * 12;
  o[0] = B[n] * p[0] + B[n + 1] * p[1] + B[n + 2] * p[2] + B[n + 3];
  o[1] = B[n + 4] * p[0] + B[n + 5] * p[1] + B[n + 6] * p[2] + B[n + 7];
  o[2] = B[n + 8] * p[0] + B[n + 9] * p[1] + B[n + 10] * p[2] + B[n + 11];
}

function spot3(o, B, bone, p, at) {
  var n = bone * 12;
  var x = p[at], y = p[at + 1], z = p[at + 2];
  o[0] = B[n] * x + B[n + 1] * y + B[n + 2] * z + B[n + 3];
  o[1] = B[n + 4] * x + B[n + 5] * y + B[n + 6] * z + B[n + 7];
  o[2] = B[n + 8] * x + B[n + 9] * y + B[n + 10] * z + B[n + 11];
}

/** Where a joint lands when its parent p has moved. */
function place(A, i, p, R, piv) {
  var x = piv[i * 3] - piv[p * 3], y = piv[i * 3 + 1] - piv[p * 3 + 1], z = piv[i * 3 + 2] - piv[p * 3 + 2];
  A[i * 3] = A[p * 3] + R[0] * x + R[1] * y + R[2] * z;
  A[i * 3 + 1] = A[p * 3 + 1] + R[3] * x + R[4] * y + R[5] * z;
  A[i * 3 + 2] = A[p * 3 + 2] + R[6] * x + R[7] * y + R[8] * z;
}

/** Points a limb along a direction given from the chest. */
function aim(o, chest, rest, x, y, z) {
  var l = Math.sqrt(x * x + y * y + z * z) || 1;
  arcTo(P_TMP, rest, x / l, y / l, z / l);
  mul3(o, chest, P_TMP);
}
