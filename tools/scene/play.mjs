// node play.mjs PAGE FEED.json OUT.png "20,40.5,60" [--hud DIR] [--cols 2] [--scale 0.5|--level 3] [--warm 10] [--fps 30] [--size 1896x811]
// node play.mjs PAGE FEED.json OUT.mp4 "20:8"        film 8 seconds from 20 s (no panels)
// node play.mjs PAGE FEED.json OUT.png "strip:20:2.4:12"   twelve frames across 2.4 s from 20 s
// PAGE is inside app/src/main/assets, e.g. canyon/canyon.html. FEED comes from replay/run.sh go ... --feed; HUD pictures (hud-0020.0.png) from --hud.
import { open, TMP } from '../coast/bench/cdp.mjs'; import { execFileSync } from 'node:child_process'; import fs from 'node:fs'; import path from 'node:path';
const HERE = path.dirname(new URL(import.meta.url).pathname), ASSETS = path.resolve(HERE, '../../app/src/main/assets');
const pos = [], opt = {}; for (let i = 2; i < process.argv.length; i++) { const a = process.argv[i]; if (a.startsWith('--')) opt[a.slice(2)] = process.argv[++i]; else pos.push(a); }
const [page, feed, out, what] = pos; const [w, h] = (opt.size || '1896x811').split('x').map(Number); const fps = +(opt.fps || 30), warm = +(opt.warm || 10);
const file = path.isAbsolute(page) ? page : path.join(ASSETS, page);
const b = await open(path.dirname(file), { w, h, page: path.basename(file), mock: HERE + '/mock.js', up: 'window.__booted || !!window.__fail' }); const tmp = fs.mkdtempSync(TMP + '/scene-');
let bad = false;
try {
  await b.ev(`window.__feed = ${fs.readFileSync(feed, 'utf8')}; __feed.length`);
  await b.ev(opt.scale ? `wakeDebug.quality(${opt.scale})` : `wakeDebug.level(${opt.level || 3})`);
  const grab = async f => { const jpg = f.endsWith('.jpg'); const d = await b.ev(`(function(){ wakeDebug.game().render(); return canvas.toDataURL('image/${jpg ? 'jpeg' : 'png'}', 0.93); })()`); fs.writeFileSync(f, Buffer.from(d.split(',')[1], 'base64')); };
  const start = async t => { const t0 = Math.max(0, t - warm); const r = await b.ev(`(function(){ __seek(${t0}); var a = __real(); __play(${t}, ${fps}); for (var n = 0; !wakeDebug.shown() && n < 300 && !__fail; n++) __play(__at + 0.1, ${fps}); return [__at, wakeDebug.shown(), (__real() - a) / 1000]; })()`); if (!r[1]) { bad = true; console.log('NOT READY by', r[0].toFixed(1), 's', await b.ev('__fail')); } return r; };
  const cost = `(function(){ var w = __work.slice().sort(function (a, b) { return a - b; }); __work.length = 0; return 'script p50 ' + w[w.length >> 1].toFixed(1) + ' p95 ' + w[Math.floor(w.length * 0.95)].toFixed(1) + ' max ' + w[w.length - 1].toFixed(1) + ' ms | ' + wakeDebug.stats().replace(/^.*draws/, 'draws'); })()`;
  if (out.endsWith('.mp4')) {
    const [t, secs] = what.split(':').map(Number); await start(t); const n = Math.round(secs * fps);
    for (let i = 0; i < n; i++) { await b.ev(`__play(__at + ${1 / fps}, ${fps})`); await grab(`${tmp}/${String(i).padStart(4, '0')}.jpg`); }
    execFileSync('ffmpeg', ['-nostdin', '-v', 'error', '-y', '-framerate', String(fps), '-i', `${tmp}/%04d.jpg`, '-c:v', 'libx264', '-crf', '20', '-pix_fmt', 'yuv420p', '-vf', 'scale=1280:-2', out]); console.log(await b.ev(cost));
  } else {
    let times; if (what.startsWith('strip:')) { const [, t, span, n] = what.split(':').map(Number); times = Array.from({ length: n }, (_, i) => t + span * i / n); } else times = what.split(',').map(Number);
    let at = -1, i = 0;
    for (const t of times) {
      if (at < 0 || t < at || t - at > 25) await start(t); else await b.ev(`__play(${t}, ${fps})`); at = t;
      const f = `${tmp}/${String(++i).padStart(3, '0')}.png`; await grab(f); console.log(t.toFixed(1) + ' s', await b.ev(cost));
      const hud = opt.hud && path.join(opt.hud, `hud-${t.toFixed(1).padStart(6, '0')}.png`);
      if (hud && fs.existsSync(hud)) { execFileSync('ffmpeg', ['-nostdin', '-v', 'error', '-y', '-i', f, '-i', hud, '-filter_complex', `[0]scale=${w}:${h}[a];[a][1]overlay`, f + '.o.png']); fs.renameSync(f + '.o.png', f); }
    }
    const cols = Math.min(i, +(opt.cols || (i > 4 ? 3 : i > 1 ? 2 : 1))), rows = Math.ceil(i / cols);
    execFileSync('ffmpeg', ['-nostdin', '-v', 'error', '-y', '-i', `${tmp}/%03d.png`, '-vf', `scale=${cols > 1 ? Math.floor(2000 / cols) : w}:-2,tile=${cols}x${rows}:padding=4`, '-frames:v', '1', out]);
  }
  const rep = (await b.ev('__rep')).filter(x => !/^(perf|quality)/.test(x)); console.log(rep.join('\n')); if (b.logs.length) console.log(b.logs.slice(0, 20).join('\n')); const e = await b.ev('gl ? gl.getError() : -1'); console.log('gl error', e);
  if (e || b.logs.some(x => /EXC|error/i.test(x)) || rep.some(x => /error|FAIL/.test(x))) bad = true;
} finally { await b.close(); fs.rmSync(tmp, { recursive: true, force: true }); }
process.exit(bad ? 1 : 0);
