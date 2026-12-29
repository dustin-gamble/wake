// node parts.mjs DIR "km[:agl],km..." [level=2]   what each part of the picture costs: draws, triangles, vertex-shader runs and bytes sent, by shader
import { open } from './cdp.mjs';
const [, , dir, kms, level = '2'] = process.argv; const b = await open(dir);
try {
  await b.ev(`quality.fixed = true; setLevel(${level}); __go(9); 1`);
  await b.ev(`(function(){
    var names = new Map(); for (var k in R3.progs) names.set(R3.progs[k].p || R3.progs[k].prog || R3.progs[k].program || R3.progs[k], k);
    window.__T = null; var cur = '?'; var use = gl.useProgram.bind(gl), de = gl.drawElements.bind(gl), da = gl.drawArrays.bind(gl), bs = gl.bufferSubData.bind(gl), bd = gl.bufferData.bind(gl);
    function add(n, tri, kb) { if (!__T) return; var t = __T[cur] || (__T[cur] = [0, 0, 0]); t[0] += n; t[1] += tri; t[2] += kb; }
    gl.useProgram = function (p) { cur = names.get(p) || 'other'; use(p); };
    gl.drawElements = function (m, n, t, o) { add(1, n / 3, 0); de(m, n, t, o); };
    gl.drawArrays = function (m, s, n) { add(1, m === gl.TRIANGLES ? n / 3 : n - 2, 0); da(m, s, n); };
    gl.bufferSubData = function (t, o, d) { add(0, 0, (d.byteLength || 0) / 1024); bs(t, o, d); };
    gl.bufferData = function (t, d, u) { add(0, 0, (d.byteLength || (typeof d === 'number' ? 0 : 0)) / 1024); bd(t, d, u); };
  })(); 1`);
  for (const s of kms.split(',')) {
    const [km, agl] = s.split(':');
    const r = JSON.parse(await b.ev(`(function(){ wakeDebug.jump(${km}); ${agl ? `wakeDebug.agl(${agl});` : ''} var n=0; while(!wakeDebug.ready(9000)&&n++<60) __go(0.2); ${agl ? `wakeDebug.agl(${agl});` : ''} __go(3); __T = {}; render(); var t = __T; __T = null; return JSON.stringify({ t: t, f: wakeDebug.frame(), agl: Math.round(state.agl), fog: +fogView.amount.toFixed(2) }); })()`));
    console.log(`km ${km} agl ${r.agl} fog ${r.fog} draws ${r.f.draws} tris ${r.f.tris}`);
    for (const [k, v] of Object.entries(r.t).sort((p, q) => q[1][1] - p[1][1])) console.log(`   ${k.padEnd(10)} ${String(v[0]).padStart(3)} draws ${String(Math.round(v[1])).padStart(7)} tris ${v[2].toFixed(0).padStart(6)} KB`);
  }
  if (b.logs.length) console.log(b.logs.slice(0, 5).join('\n'));
} finally { await b.close(); }
