// node rough.mjs PAGE FEED.json [FEED2.json ...] [--level 3] [--slice 1] [--from 100] [--to 400] [--assets DIR]
// The bench's own frames are even and its clock stands still inside one, so a page always finishes building between two pictures. The
// tablet does not: it draws while things are half built. This plays the recordings one after the other in one page, as one visit, with
// uneven frames of 100 to 400 ms and only one slice of building work in each, and fails if a single frame throws. Two recordings of
// different distances are a change of distance; tap the recordings themselves for lanes and second races.
// (The stop each recording ends with is left out, or the page would sleep through the next; and the frames it really drew are counted.)
// --slice N: how many times a frame the page may look at the clock before its time is up. Exit code 1 on any error.
import { open } from '../../coast/bench/cdp.mjs'; import fs from 'node:fs'; import path from 'node:path';
const HERE = path.dirname(new URL(import.meta.url).pathname); const pos = [], opt = {};
for (let i = 2; i < process.argv.length; i++) { const a = process.argv[i]; if (a.startsWith('--')) opt[a.slice(2)] = process.argv[++i]; else pos.push(a); }
const [page, ...feeds] = pos; const file = path.join(opt.assets || path.resolve(HERE, '../../../app/src/main/assets'), page);
const from = +(opt.from || 100), to = +(opt.to || 400), slice = +(opt.slice || 1);
const b = await open(path.dirname(file), { w: 1896, h: 811, page: path.basename(file), mock: path.join(HERE, '../mock.js'), up: 'window.__booted || !!window.__fail' });
let bad = false; const all = [];
for (const f of feeds) { const base = all.length ? all[all.length - 1][0] + 0.5 : 0; for (const [t, s] of JSON.parse(fs.readFileSync(f, 'utf8'))) if (!/wakeStop/.test(s)) all.push([t + base, s]); }
const end = all[all.length - 1][0];
try {
  await b.ev(`wakeDebug.level(${opt.level || 3}); window.__feed = ${JSON.stringify(all)}; 1`);
  // Every look at the clock inside a frame costs 40 ms of it, after the first few: one slice, and the time is up.
  await b.ev(`(function () { var now = performance.now, looks = 0; performance.now = function () { return now() + 40 * Math.floor(++looks / ${slice}); };
    window.__R = { n: 0, drawn: 0 };
    var game = wakeDebug.game(), render = game.render; game.render = function () { render.call(game); if (frameStats.draws > 5) __R.drawn++; };
    window.__rough = function (secs) { var stop = __real() + secs * 1000; while (__at < ${end} && __real() < stop && !__fail) { looks = 0; var ms = ${from} + ${to - from} * Math.random(); __play(__at + ms / 1000 - 1e-4, 1000 / ms); __R.n++; } return __at; }; })(); 1`);
  // Pictures still being decoded need real time; give it to them between bursts.
  for (let at = 0; at < end && !(await b.ev('__fail'));) { at = await b.ev('__rough(4)'); await new Promise(r => setTimeout(r, 30)); }
  const rep = await b.ev('__rep'), errs = rep.filter(x => /error|FAIL/.test(x)); const gle = await b.ev('gl.getError()');
  console.log(`${path.basename(file)} level ${opt.level || 3}: ${await b.ev('__R.n')} uneven frames, ${await b.ev('__R.drawn')} of them drawn whole, of ${from}-${to} ms over ${end.toFixed(0)} s, ${feeds.length} recording(s), ready ${await b.ev('__ready >= 0')}; frame errors ${errs.length}, gl ${gle}, console ${b.logs.length}`);
  [...new Set([...errs, ...b.logs])].slice(0, 6).forEach(x => console.log('  ' + x.slice(0, 400)));
  if (await b.ev('__R.drawn') < 0.7 * await b.ev('__R.n')) { bad = true; console.log('  the page was not drawing for much of it: this proves nothing'); }
  bad = bad || !!(errs.length || gle || b.logs.some(x => /EXC|error/i.test(x)));
} finally { await b.close(); }
process.exit(bad ? 1 : 0);
