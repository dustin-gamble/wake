'use strict';

/**
 * Lettering. SIGNS: the banners and distance boards, painted once for a course into a picture of their own. Tags: the names over the
 * boats and what a crew calls out, each on a dark plate, placed so that none lies on another, on a hull, or under the game's panels.
 */
var SIGNS = {};

var Signs = (function () {
  var W = 1024;
  var H = 256;
  var FONT = '-apple-system, Roboto, "Segoe UI", sans-serif';

  function cell(name, x, y, w, h) { SIGNS[name] = [x / W, y / H, (x + w) / W, (y + h) / H]; }

  /** The picture for a course of R metres. It belongs to the course: the one on show keeps its own until it goes. */
  function paint(R, bridges) {
    H = bridges ? 512 : 256;
    var c = document.createElement('canvas');
    c.width = W;
    c.height = H;
    var g = c.getContext('2d');
    g.fillStyle = '#f7f4ea';
    g.fillRect(0, 0, W, H);
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    // The finish: black and white squares at each end.
    cell('finish', 0, 0, 512, 64);
    for (var i = 0; i < 4; i++) {
      for (var k = 0; k < 4; k++) {
        g.fillStyle = (i + k) % 2 ? '#15181d' : '#f7f4ea';
        g.fillRect(i * 16, k * 16, 16, 16);
        g.fillRect(448 + i * 16, k * 16, 16, 16);
      }
    }
    g.fillStyle = '#c8322e';
    g.font = '900 58px ' + FONT;
    g.fillText('F I N I S H', 256, 35, 372);
    cell('start', 512, 0, 512, 64);
    g.fillStyle = '#117a6d';
    g.fillRect(512, 0, 512, 64);
    g.fillStyle = '#ffffff';
    g.fillText('S T A R T', 768, 35, 400);
    // The metres: white on blue.
    var n = 0;
    for (var m = 250; m < R && n < 24; m += 250, n++) {
      var x = (n % 8) * 128;
      var y = 64 + Math.floor(n / 8) * 64;
      g.fillStyle = '#173a63';
      g.fillRect(x, y, 128, 64);
      g.strokeStyle = '#ffffff';
      g.lineWidth = 3;
      g.strokeRect(x + 5, y + 5, 118, 54);
      g.fillStyle = '#ffffff';
      g.font = '900 50px ' + FONT;
      // PACK counts down to the line.
      g.fillText(bridges ? R - m + ' m' : String(m), x + 64, y + 35, 106);
      cell('m' + m, x, y, 128, 64);
    }
    if (bridges) {
      // The bridges' names, white on their own dark boards, and which side of a bend is the short one.
      for (i = 0; i < 4; i++) {
        x = (i % 2) * 512;
        y = 256 + Math.floor(i / 2) * 64;
        g.fillStyle = '#1b2430';
        g.fillRect(x, y, 512, 64);
        g.fillStyle = '#ffffff';
        g.font = '900 52px ' + FONT;
        g.fillText(bridges[i] ? bridges[i][1] : '', x + 256, y + 35, 480);
        cell('b' + i, x, y, 512, 64);
      }
      for (i = 0; i < 2; i++) {
        g.fillStyle = '#fac422';
        g.fillRect(i * 512, 384, 512, 128);
        g.fillStyle = '#16181c';
        g.font = '900 84px ' + FONT;
        g.fillText(i ? 'KEEP RIGHT' : 'KEEP LEFT', i ? 512 + 200 : 312, 452, 384);
        // An arrow, solid, the height of the letters.
        var ax = i ? 1010 : 14;
        var d = i ? -1 : 1;
        g.beginPath();
        g.moveTo(ax, 448);
        g.lineTo(ax + d * 58, 400);
        g.lineTo(ax + d * 58, 430);
        g.lineTo(ax + d * 96, 430);
        g.lineTo(ax + d * 96, 466);
        g.lineTo(ax + d * 58, 466);
        g.lineTo(ax + d * 58, 496);
        g.closePath();
        g.fill();
        cell(i ? 'keepR' : 'keepL', i * 512, 384, 512, 128);
      }
    }
    var t = gl.createTexture();
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, c);
    gl.generateMipmap(gl.TEXTURE_2D);
    wrapTex(gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR_MIPMAP_LINEAR);
    return t;
  }

  return { paint: paint };
})();

var Tags = (function () {
  var ROWS = 8;                      // four names, four calls
  var RH = 48;
  var W = 512;
  var tex = null;
  var pad = null;                    // one row's canvas
  var tags = [];
  var vb = null;
  var q = new Float32Array(ROWS * 48);
  var n = 0;
  var on = [];                       // the tags wanted this frame, in the order they are placed
  var taken = new Float32Array(4 * 24);
  var nt = 0;

  function init() {
    gl.activeTexture(gl.TEXTURE0);
    tex = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, W, ROWS * RH, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
    wrapTex(gl.CLAMP_TO_EDGE, gl.CLAMP_TO_EDGE, gl.LINEAR);
    pad = pad || document.createElement('canvas');
    pad.width = W;
    pad.height = RH;
    for (var i = 0; i < ROWS; i++) {
      tags[i] = { row: i, say: '', col: '', w: 0, show: 0, want: false, x: 0, y: 0, px: 0, py: 0, sx: 0, sy: 0, dy: 0, far: 0, fresh: true };
    }
    vb = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, vb);
    gl.bufferData(gl.ARRAY_BUFFER, q.byteLength, gl.DYNAMIC_DRAW);
    P.text = R3.program('attribute vec4 aP;\nvarying vec2 vUV;\nvoid main() { vUV = aP.zw; gl_Position = vec4(aP.xy, 0.0, 1.0); }\n',
      FS_HP + 'uniform sampler2D uTex;\nvarying vec2 vUV;\nvoid main() { gl_FragColor = texture2D(uTex, vUV); }\n', ['aP'], ['uTex']);
  }

  /** What tag i says; a name wears its boat's colour as a dot, a call is white on the boat's colour. */
  function set(i, say, rgb) {
    var t = tags[i];
    var col = 'rgb(' + rgb[0] + ',' + rgb[1] + ',' + rgb[2] + ')';
    if (t.say === say && t.col === col) {
      return;
    }
    t.say = say;
    t.col = col;
    var g = pad.getContext('2d');
    g.clearRect(0, 0, W, RH);
    g.font = '800 ' + (i < 4 ? 24 : 25) + 'px -apple-system, Roboto, "Segoe UI", sans-serif';
    g.textBaseline = 'middle';
    var lead = i < 4 ? 38 : 18;
    var tw = Math.min(W - lead - 24, Math.ceil(g.measureText(say).width));
    t.w = lead + tw + 20;
    var r = i < 4 ? 20 : 12;
    var y0 = 3;
    var y1 = RH - 5;
    g.beginPath();
    g.moveTo(1 + r, y0);
    g.arcTo(t.w - 1, y0, t.w - 1, y1, r);
    g.arcTo(t.w - 1, y1, 1, y1, r);
    g.arcTo(1, y1, 1, y0, r);
    g.arcTo(1, y0, t.w - 1, y0, r);
    g.closePath();
    g.fillStyle = 'rgba(13,19,29,0.92)';
    g.fill();
    g.lineWidth = 2;
    g.strokeStyle = i < 4 ? 'rgba(255,255,255,0.22)' : col;
    g.stroke();
    if (i < 4) {
      g.fillStyle = col;
      g.beginPath();
      g.arc(21, (y0 + y1) / 2, 7.5, 0, 6.2832);
      g.fill();
    }
    g.fillStyle = '#ffffff';
    g.fillText(say, lead, (y0 + y1) / 2 + 1.5, tw);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, i * RH, gl.RGBA, gl.UNSIGNED_BYTE, pad);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
  }

  function begin() {
    n = 0;
    nt = 0;
    on.length = 0;
    for (var i = 0; i < ROWS; i++) {
      tags[i].want = false;
    }
  }
  /** Ground no tag may cover, in pixels of the view. */
  function keep(x0, y0, x1, y1) {
    if (nt < 24) {
      taken[nt * 4] = x0;
      taken[nt * 4 + 1] = y0;
      taken[nt * 4 + 2] = x1;
      taken[nt * 4 + 3] = y1;
      nt++;
    }
  }
  /** Tag i wants to stand with its foot at (x, y), pointing down at (px, py). far: the nearer is placed first. */
  function put(i, x, y, px, py, far) {
    var t = tags[i];
    if (!t.say) {
      return;
    }
    t.want = true;
    t.x = x;
    t.y = y;
    t.px = px;
    t.py = py;
    t.far = far;
    var k = on.length;
    on.push(t);
    while (k > 0 && on[k - 1].far > far) {
      on[k] = on[k - 1];
      k--;
    }
    on[k] = t;
  }

  function hits(x0, y0, x1, y1) {
    for (var i = 0; i < nt; i++) {
      var o = i * 4;
      if (x0 < taken[o + 2] && x1 > taken[o] && y0 < taken[o + 3] && y1 > taken[o + 1]) {
        return i;
      }
    }
    return -1;
  }

  function quad(x0, y0, x1, y1, u0, v0, u1, v1) {
    var VW = window.innerWidth / 2;
    var VH = window.innerHeight / 2;
    x0 = x0 / VW - 1;
    x1 = x1 / VW - 1;
    y0 = 1 - y0 / VH;
    y1 = 1 - y1 / VH;
    q[n] = q[n + 12] = q[n + 20] = x0;
    q[n + 1] = q[n + 5] = q[n + 13] = y1;
    q[n + 4] = q[n + 8] = q[n + 16] = x1;
    q[n + 9] = q[n + 17] = q[n + 21] = y0;
    q[n + 2] = q[n + 14] = q[n + 22] = u0;
    q[n + 6] = q[n + 10] = q[n + 18] = u1;
    q[n + 3] = q[n + 7] = q[n + 15] = v1;
    q[n + 11] = q[n + 19] = q[n + 23] = v0;
    n += 24;
  }

  function draw(dt) {
    var VW = window.innerWidth;
    n = 0;
    for (var i = 0; i < on.length; i++) {
      var t = on[i];
      var w = t.w;
      var h = RH - 8;
      var x = clamp(t.x - w / 2, 14, VW - w - 70);
      var y = t.y - h;
      // Up, a little at a time, until it is clear of everything placed before it.
      var ok = false;
      for (var k = 0; k < 14; k++) {
        var b = hits(x - 6, y - 5, x + w + 6, y + h + 5);
        if (b < 0) {
          ok = true;
          break;
        }
        y = taken[b * 4 + 1] - h - 7;
        if (y < 60) {
          break;
        }
      }
      if (!ok) {
        t.want = false;
        continue;
      }
      keep(x, y, x + w, y + h);
      if (t.fresh || t.show < 0.02) {
        t.sx = x;
        t.sy = y;
        t.fresh = false;
      }
      t.sx += (x - t.sx) * ease(dt, 0.06);
      t.sy += (y - t.sy) * ease(dt, 0.22);
    }
    for (i = 0; i < ROWS; i++) {
      t = tags[i];
      t.show = clamp(t.show + (t.want ? dt : -dt) * 6, 0, 1);
      if (t.show < 0.05 || !t.w) {
        continue;
      }
      // It pops: always solid, only its size changes.
      var s = t.show < 1 ? t.show * (1.7 - 0.7 * t.show) : 1;
      var cx = t.sx + t.w / 2;
      var y1 = t.sy + RH - 8;
      quad(cx - t.w / 2 * s, y1 - (RH - 4) * s, cx + t.w / 2 * s, y1 + 4 * s, 0, i / ROWS, t.w / W, (i + 1) / ROWS);
    }
    if (!n) {
      return;
    }
    var pr = R3.use(P.text);
    bindTex(0, tex, pr.u.uTex);
    gl.bindBuffer(gl.ARRAY_BUFFER, vb);
    gl.bufferSubData(gl.ARRAY_BUFFER, 0, q.subarray(0, n));
    gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 16, 0);
    gl.disable(gl.DEPTH_TEST);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.drawArrays(gl.TRIANGLES, 0, n / 4);
    frameStats.draws++;
    frameStats.tris += n / 12;
    gl.disable(gl.BLEND);
    gl.enable(gl.DEPTH_TEST);
  }

  return { init: init, set: set, begin: begin, keep: keep, put: put, draw: draw, said: function (i) { return tags[i].say; } };
})();
