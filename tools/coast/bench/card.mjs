// card.mjs OUT.mp4 km agl [secs] : a clean close loop for the home card, no display on top
import { open, PAGE, TMP } from './cdp.mjs'; import { execFileSync } from 'node:child_process'; import fs from 'node:fs';
const [, , out, km, agl, secs = '6'] = process.argv; const b = await open(PAGE, { w: 960, h: 600 }); const tmp = fs.mkdtempSync(TMP + '/coast-t-');
try {
  await b.ev(`wakeDebug.quality(1); __go(9); wakeDebug.jump(${km}); wakeDebug.agl(${agl}); (function(){var n=0; while(!wakeDebug.ready(9000)&&n++<60) __go(0.2);})(); wakeDebug.agl(${agl}); __go(4); SWEEP_LAST = 1e6; sweep.t = SWEEP_EVERY + 1; sweep.side = 1; __go(16); 1`);
  const N = Math.round(secs * 15);
  for (let i = 1; i <= N; i++) { await b.ev(`__go(1/15); 1`); await b.shot(`${tmp}/${String(i).padStart(3, '0')}.png`, { hud: false }); }
  execFileSync('ffmpeg', ['-nostdin', '-v', 'error', '-y', '-framerate', '15', '-i', `${tmp}/%03d.png`, '-c:v', 'libx264', '-crf', '14', '-pix_fmt', 'yuv420p', out]);
  if (b.logs.length) console.log(b.logs.join('\n'));
} finally { await b.close(); fs.rmSync(tmp, { recursive: true, force: true }); }
