// node strip.mjs DIR OUT.png km agl N dt [cols] [scale] [setup js] [w h]   N frames dt apart
import { open, TMP } from './cdp.mjs'; import { execFileSync } from 'node:child_process'; import fs from 'node:fs';
const [, , dir, out, km, agl, N, dt, cols = '3', scale = '0.5', setup = '1', hud = ''] = process.argv;
const b = await open(dir); const tmp = fs.mkdtempSync(TMP + '/coast-t-');
try {
  await b.ev(`wakeDebug.quality(${scale}); __go(9); wakeDebug.jump(${km}); wakeDebug.agl(${agl}); (function(){var n=0; while(!wakeDebug.ready(9000)&&n++<60) __go(0.2);})(); wakeDebug.agl(${agl}); __go(6); wakeDebug.agl(${agl}); ${setup}; 1`);
  for (let i = 1; i <= +N; i++) { await b.ev(`__go(${dt}); 1`); await b.shot(`${tmp}/${String(i).padStart(2, '0')}.png`, { hud: !!hud }); }
  execFileSync('ffmpeg', ['-nostdin', '-v', 'error', '-y', '-i', `${tmp}/%02d.png`, '-vf', `scale=${Math.floor(2000 / cols)}:-2,tile=${cols}x${Math.ceil(N / cols)}:padding=4`, '-frames:v', '1', out]);
  if (b.logs.length) console.log(b.logs.join('\n')); console.log('gl', await b.ev('gl.getError()'), await b.ev('wakeDebug.stats()'));
} finally { await b.close(); fs.rmSync(tmp, { recursive: true, force: true }); }
