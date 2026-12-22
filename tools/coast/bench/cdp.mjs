// open(dir) -> { ev, shot, close, logs }: one headless Chrome, closed and its profile deleted by close().
import { spawn, execSync } from 'node:child_process';
import fs from 'node:fs'; import path from 'node:path'; import os from 'node:os';
const HERE = path.dirname(new URL(import.meta.url).pathname);
export const TMP = fs.realpathSync(os.tmpdir());          // profiles and frames: never in the repo
export const PAGE = path.resolve(HERE, '../../../app/src/main/assets/coastflight');
const CH = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
// page/mock/up: another page of ours (tools/scene), the script that goes before it, and what says it has started
export async function open(dir, { w = 1896, h = 811, page = 'fly.html', mock = HERE + '/mock.js', up = '!!window.wakeDebug && !!window.__raf' } = {}) {
  const prof = fs.mkdtempSync(path.join(TMP, 'coast-prof-'));
  const p = spawn(CH, ['--headless=new', `--user-data-dir=${prof}`, '--remote-debugging-port=0', '--no-first-run', '--no-default-browser-check',
    '--hide-scrollbars', '--mute-audio', '--disable-background-networking', '--disable-extensions', `--window-size=${w},${h}`,
    '--force-device-scale-factor=1', '--ignore-gpu-blocklist', 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
  const url = await new Promise((res, rej) => { let b = ''; const t = setTimeout(() => rej(new Error('no devtools ' + b)), 20000);
    p.stderr.on('data', d => { b += d; const m = /ws:\/\/[^\s]+/.exec(b); if (m) { clearTimeout(t); res(m[0]); } }); });
  const list = await (await fetch(`http://127.0.0.1:${/:(\d+)\//.exec(url)[1]}/json`)).json();
  const ws = new WebSocket(list.find(x => x.type === 'page').webSocketDebuggerUrl); await new Promise(r => ws.onopen = r);
  let id = 0; const wait = new Map(), logs = [];
  ws.onmessage = m => { const d = JSON.parse(m.data);
    if (d.id && wait.has(d.id)) { const [a, b] = wait.get(d.id); wait.delete(d.id); d.error ? b(new Error(JSON.stringify(d.error))) : a(d.result); }
    if (d.method === 'Runtime.consoleAPICalled') logs.push(d.params.type + ': ' + d.params.args.map(a => a.value ?? a.description).join(' '));
    if (d.method === 'Runtime.exceptionThrown') logs.push('EXC: ' + (d.params.exceptionDetails.exception?.description || d.params.exceptionDetails.text));
    if (d.method === 'Log.entryAdded') logs.push('LOG: ' + d.params.entry.text); };
  const send = (method, params = {}) => new Promise((a, b) => { const i = ++id; wait.set(i, [a, b]); ws.send(JSON.stringify({ id: i, method, params })); });
  await send('Runtime.enable'); await send('Page.enable'); await send('Log.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 1, mobile: false });
  await send('Page.addScriptToEvaluateOnNewDocument', { source: fs.readFileSync(mock, 'utf8') });
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, awaitPromise: true, returnByValue: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description || r.exceptionDetails.text); return r.result.value; };
  await send('Page.navigate', { url: 'file://' + path.resolve(dir) + '/' + page });
  for (let i = 0; i < 200; i++) { await new Promise(r => setTimeout(r, 50)); try { if (await ev(up)) break; } catch (e) { /* loading */ } }
  // toDataURL straight after a frame, so nothing depends on the compositor; hud=true takes the page as shown
  const shot = async (file, { hud = false, q = 0.92 } = {}) => {
    if (hud) { await new Promise(r => setTimeout(r, 120)); const r = await send('Page.captureScreenshot', { format: 'png' }); fs.writeFileSync(file, Buffer.from(r.data, 'base64')); return; }
    const d = await ev(`(function(){render();return canvas.toDataURL('image/png');})()`); fs.writeFileSync(file, Buffer.from(d.split(',')[1], 'base64')); };
  const close = async () => { try { ws.close(); } catch (e) { /* gone */ } p.kill('SIGKILL'); try { execSync(`pkill -9 -f ${prof}`); } catch (e) { /* none */ }
    await new Promise(r => setTimeout(r, 300)); for (let i = 0; i < 3; i++) try { fs.rmSync(prof, { recursive: true, force: true }); } catch (e) { /* retry */ } };
  return { ev, shot, close, logs, send };
}
