'use strict';
// COMICS (3.31): hands comic issues to the tablet so a new story or this week's news arrives
// without a rebuild, and keeps the rower's "want more" taps for whoever writes the next batch.
//
//   GET /api/comics            -> { issues: [{ id, title, kind, date, sha1, bytes }] }
//   GET /api/comics/<id>.json  -> the issue
//
// Issues come from the APK's own folder (app/src/main/assets/comics) and from server/comics; a file
// in server/comics wins for the same id. Daily news issues (daily-YYYY-MM-DD.json, written each
// morning by a scheduled agent) are gitignored - they carry local news - and offered for 30 days. The tablet validates every issue before showing it.
//
//   node server/comics.js            list issues and the rower's requests
//
// Local network only, like everything the tablet talks to.

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const ROOT = path.join(__dirname, '..');
const DIRS = [path.join(ROOT, 'app', 'src', 'main', 'assets', 'comics'), path.join(__dirname, 'comics')];
const REQUESTS = path.join(__dirname, 'data', 'comic-requests.jsonl');
const ID = /^[a-z0-9][a-z0-9-]{0,39}$/;

const DAILY_DAYS = 30;

// YYYY-MM-DD of the oldest daily still offered, on the Pacific calendar the tablet shows.
function dailyCutoff() {
  const d = new Date(Date.now() - DAILY_DAYS * 86400000);
  return d.toLocaleDateString('en-CA', { timeZone: 'America/Los_Angeles' });
}

function issues() {
  const byId = new Map();
  for (const dir of DIRS) {
    let names = [];
    try {
      names = fs.readdirSync(dir).filter((n) => n.endsWith('.json'));
    } catch {
      continue;
    }
    for (const name of names) {
      const file = path.join(dir, name);
      try {
        const bytes = fs.readFileSync(file);
        const o = JSON.parse(bytes.toString('utf8'));
        if (!ID.test(String(o.id || '')) || `${o.id}.json` !== name) continue;
        // A daily is offered for DAILY_DAYS only. The tablet prunes downloaded dailies after 45 days;
        // offering older ones would make it fetch them straight back on every launch.
        if (o.kind === 'daily' && !(String(o.date || '') >= dailyCutoff())) continue;
        byId.set(o.id, {
          id: o.id,
          title: String(o.title || ''),
          kind: o.kind === 'news' || o.kind === 'daily' ? o.kind : 'story',
          date: String(o.date || ''),
          sha1: crypto.createHash('sha1').update(bytes).digest('hex'),
          bytes: bytes.length,
          file,
        });
      } catch {
        // a broken file is skipped; the harness validator says why
      }
    }
  }
  return [...byId.values()];
}

function noteEvent(body) {
  if (!body || body.type !== 'comic-request' || !body.payload) return;
  // The wish list is the rower's: nothing from the demo rower or an emulator (the 3.26 lesson).
  if (body.payload.sim || /sdk_gphone|emulator|goldfish|ranchu/i.test(String(body.deviceModel || ''))) return;
  const kind = String(body.payload.kind || '').slice(0, 20).replace(/[^A-Z]/g, '');
  if (!kind) return;
  try {
    fs.mkdirSync(path.dirname(REQUESTS), { recursive: true });
    fs.appendFileSync(REQUESTS, JSON.stringify({ at: new Date().toISOString(), kind }) + '\n');
  } catch {
    // requests are a nicety
  }
}

function requests() {
  try {
    return fs.readFileSync(REQUESTS, 'utf8').trim().split('\n').filter(Boolean).map((l) => JSON.parse(l));
  } catch {
    return [];
  }
}

function handle(req, res, pathname, h) {
  if (req.method !== 'GET') return false;
  if (pathname === '/api/comics') {
    h.sendJson(res, 200, { issues: issues().map(({ file, ...rest }) => rest), requests: requests().slice(-50) });
    return true;
  }
  const m = /^\/api\/comics\/([a-z0-9][a-z0-9-]{0,39})\.json$/.exec(pathname);
  if (m) {
    const found = issues().find((i) => i.id === m[1]);
    if (!found) {
      h.sendJson(res, 404, { ok: false });
      return true;
    }
    const bytes = fs.readFileSync(found.file);
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8', 'Content-Length': bytes.length,
      'Cache-Control': 'no-store' });
    res.end(bytes);
    return true;
  }
  return false;
}

module.exports = { handle, noteEvent, issues, requests };

if (require.main === module) {
  for (const i of issues()) console.log(`${i.id.padEnd(28)} ${i.kind.padEnd(5)} ${i.date.padEnd(10)} ${i.bytes} B  ${path.relative(ROOT, i.file)}`);
  const asked = requests();
  const counts = {};
  for (const r of asked) counts[r.kind] = (counts[r.kind] || 0) + 1;
  console.log(asked.length ? `\nrequests: ${JSON.stringify(counts)} (last ${asked[asked.length - 1].at})` : '\nno requests yet');
}
