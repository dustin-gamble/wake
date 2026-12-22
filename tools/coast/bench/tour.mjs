// node tour.mjs DIR OUT.png "km[:agl[:secs]],km..." [scale=0.6] [cols=3] [hud]   one sheet, one picture per km; prints cost per stop
import { open, TMP } from './cdp.mjs'; import { execFileSync } from 'node:child_process'; import fs from 'node:fs';
const [, , dir, out, kms, scale = '0.6', cols = '3', hud = ''] = process.argv;
const b = await open(dir); const tmp = fs.mkdtempSync(TMP + '/coast-t-'); let i = 0;
try {
  await b.ev(`wakeDebug.quality && wakeDebug.quality(${scale}); __go(9); 1`);
  for (const s of kms.split(',')) {
    const [km, agl, secs = '3'] = s.split(':');
    const r = await b.ev(`(function(){ wakeDebug.jump(${km}); ${agl ? `wakeDebug.agl(${agl});` : ''} var n=0; while(!wakeDebug.ready(9000)&&n++<60) __go(0.2); ${agl ? `wakeDebug.agl(${agl});` : ''} __go(${secs}); var f=wakeDebug.frame(); return ${km}+' km draws '+f.draws+' tris '+f.tris+' actors '+f.actors+' fx '+f.fx; })()`);
    console.log(r); await b.shot(`${tmp}/${String(++i).padStart(2, '0')}.png`, { hud: !!hud });
  }
  const rows = Math.ceil(i / cols);
  execFileSync('ffmpeg', ['-nostdin', '-v', 'error', '-y', '-i', `${tmp}/%02d.png`, '-vf', `scale=${cols > 1 ? Math.floor(2000 / cols) : 1500}:-2,tile=${cols}x${rows}:padding=4`, '-frames:v', '1', out]);
  console.log((await b.ev('__rep')).filter(x => !/^perf/.test(x)).join('\n')); if (b.logs.length) console.log(b.logs.join('\n')); console.log('gl error', await b.ev('gl.getError()'));
} finally { await b.close(); fs.rmSync(tmp, { recursive: true, force: true }); }
