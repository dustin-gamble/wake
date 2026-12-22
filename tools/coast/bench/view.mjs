// node view.mjs OUT.png '[[az,el,dist,{pose overrides},scale?],...]' [cols] [w] [h]   az 0 = from behind, sun as at the start of the route
import { open, PAGE } from './cdp.mjs';
const [, , out, spec, cols = '3', w = '1896', h = '1100', km = '0'] = process.argv;
const b = await open(PAGE, { w: +w, h: +h });
try {
  await b.ev(`wakeDebug.jump(${km}); __go(4); [...document.body.children].forEach(e => { if (e.id !== 'gl' && e.tagName !== 'SCRIPT') e.style.display = 'none'; }); wakeDebug.quality(1); if (!window.__birdUp) { Bird.init(); window.__birdUp = 1; } 1`);
  await new Promise(r => setTimeout(r, 200));
  await b.ev(`render = function () {
    var V = ${spec}, C = ${cols}, Rw = Math.ceil(V.length / C), W = canvas.width / C | 0, H = canvas.height / Rw | 0, vp = new Float32Array(16);
    gl.clearColor(0.42, 0.58, 0.74, 1); gl.viewport(0, 0, canvas.width, canvas.height); gl.depthMask(true); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    V.forEach(function (v, i) {
      gl.viewport((i % C) * W, canvas.height - (Math.floor(i / C) + 1) * H, W, H);
      var a = v[0] * Math.PI / 180, e = v[1] * Math.PI / 180, D = v[2];
      var d = [-Math.sin(a) * Math.cos(e), Math.sin(e), -Math.cos(a) * Math.cos(e)];
      R3.viewProj(vp, 0.75, W / H, 0.1, 400, [-d[0], -d[1], -d[2]], [0, 1, 0]);
      Bird.begin(vp, setFog);
      var p = Object.assign({ phase: 0, beat: 0, amp: 0.6, bank: 0, roll: 0, fast: 0.4, climb: 0, hover: 0, look: 0, nod: 0, t: 3, seed: 1 }, v[3] || {});
      Bird.pose(p); Bird.draw(-d[0] * D, -d[1] * D, -d[2] * D, [0, 0, 1], [0, 1, 0], [-1, 0, 0], 1, v[4] || 0, v[5]);
    });
  }; 1`);
  await b.shot(out);
  console.log(await b.ev(`JSON.stringify(Bird.meshes().map(function (m) { return [m.count / 3, m.verts]; })) + ' gl ' + gl.getError()`)); console.log(b.logs.slice(0, 6).join('\n'));
} finally { await b.close(); }
