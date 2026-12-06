'use strict';
// Hands the rower's gist token to the tablet once, so WAKE can refresh the agent link after every row
// with the laptop off (3.30).
//
// The rower makes a GitHub token that can only edit gists and pastes it into the dashboard. This
// module checks it against GitHub, holds it in ~/.wake/tablet-gist.json (mode 0600 - outside the
// repo, and outside ~/Documents, which iCloud Drive syncs) for at most HOLD_MS, and gives it to the
// first request from the Ergatta tablet's address. It is
// deleted from the laptop the moment it is handed over. When the tablet reports its first good
// push, the laptop stops pushing (agent-share tabletOwns), so the two never fight over the gist.
//
// Gates, and why each is there:
// - Paste: only from this machine (socket address, never X-Forwarded-For, which anyone can send).
// - Hand-over: only to the socket address that last sent events from a device calling itself an
//   Ergatta Rower, only within HOLD_MS of the paste, only once. The emulator reaches the laptop from
//   127.0.0.1 and reports sdk_gphone, so it is never that address.
// - The token is never logged, never put in an event and never sent back to the browser.
// The hand-over itself is plain HTTP on the home network, like everything else the tablet sends here.

const fs = require('fs');
const os = require('os');
const path = require('path');
const https = require('https');
const agentShare = require('./agent-share');

const DIR = path.join(os.homedir(), '.wake');
const FILE = path.join(DIR, 'tablet-gist.json');
const OLD_FILE = path.join(__dirname, 'tablet-gist.local.json'); // 3.30 before this: inside iCloud
// Long enough to paste the token before the tablet has the build that collects it.
const HOLD_MS = 24 * 60 * 60 * 1000;
// Two addresses claiming to be the tablet inside this window means one is pretending.
const CLAIM_WINDOW_MS = 30 * 60 * 1000;

(function moveOutOfDocuments() {
  try {
    if (!fs.existsSync(OLD_FILE)) return;
    fs.mkdirSync(DIR, { recursive: true, mode: 0o700 });
    fs.writeFileSync(FILE, fs.readFileSync(OLD_FILE), { mode: 0o600 });
    fs.unlinkSync(OLD_FILE);
  } catch {
    // leave it; readPending looks only at FILE, so an unmovable old file is simply never used
  }
}());
const TOKEN_SHAPE = /^(gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,})$/;

const state = {
  // Every address that has claimed to be an Ergatta tablet, with when. More than one inside the hold
  // window means something on the network is pretending, and nothing is handed over.
  claims: new Map(),
  conflict: null,
  tabletAddress: null,
  tabletSeenAt: null,
  lastSync: null,
  handedAt: null,
  ackAt: null,
};

function socketAddress(req) {
  return String((req.socket && req.socket.remoteAddress) || '');
}

function isLocal(address) {
  return address === '127.0.0.1' || address === '::1' || address === '::ffff:127.0.0.1';
}

function readPending() {
  try {
    const held = JSON.parse(fs.readFileSync(FILE, 'utf8'));
    if (!held.token || !(Date.now() - Date.parse(held.savedAt) < HOLD_MS)) {
      forget();
      return null;
    }
    return held;
  } catch {
    return null;
  }
}

function forget() {
  try {
    fs.unlinkSync(FILE);
  } catch {
    // nothing held
  }
}

/** Called for every /api/event: remembers where the tablet is and what its last gist push said. */
function noteEvent(req, body) {
  if (!body || typeof body !== 'object') return;
  const model = String(body.deviceModel || '');
  if (!/Ergatta/i.test(model) || /sdk_gphone|emulator/i.test(model)) return;
  const address = socketAddress(req);
  if (!address || isLocal(address)) return;
  state.tabletAddress = address;
  state.tabletSeenAt = new Date().toISOString();
  state.claims.set(address, Date.now());
  if (body.type === 'gist-sync' && body.payload && typeof body.payload === 'object') {
    const p = body.payload;
    state.lastSync = {
      at: state.tabletSeenAt,
      ok: Boolean(p.ok),
      rows: typeof p.rows === 'number' ? p.rows : null,
      http: typeof p.http === 'number' ? p.http : null,
      error: typeof p.error === 'string' ? p.error.slice(0, 200) : null,
      reason: typeof p.reason === 'string' ? p.reason.slice(0, 40) : null,
    };
  }
}

function githubUpdate(token, gistId, files) {
  return new Promise((resolve) => {
    const body = JSON.stringify({ files });
    const req = https.request({
      host: 'api.github.com',
      path: `/gists/${encodeURIComponent(gistId)}`,
      method: 'PATCH',
      headers: {
        Authorization: `Bearer ${token}`,
        Accept: 'application/vnd.github+json',
        'X-GitHub-Api-Version': '2022-11-28',
        'User-Agent': 'WAKE-rowing-dashboard',
        'Content-Type': 'application/json',
        'Content-Length': Buffer.byteLength(body),
      },
      timeout: 20000,
    }, (res) => {
      let text = '';
      res.setEncoding('utf8');
      res.on('data', (c) => { if (text.length < 4000) text += c; });
      res.on('end', () => {
        let message = '';
        try {
          message = JSON.parse(text).message || '';
        } catch {
          message = '';
        }
        resolve({ status: res.statusCode, message });
      });
    });
    req.on('timeout', () => req.destroy(new Error('timed out')));
    req.on('error', (e) => resolve({ status: 0, message: e.message }));
    req.end(body);
  });
}

function status() {
  const cfg = agentShare.readConfig();
  const held = readPending();
  return {
    gistReady: Boolean(cfg && cfg.gistId),
    waitingForTablet: Boolean(held),
    waitingSince: held ? held.savedAt : null,
    tabletSeenAt: state.tabletSeenAt,
    handedAt: state.handedAt,
    ackAt: state.ackAt,
    tabletOwns: Boolean(cfg && cfg.tabletOwns),
    lastSync: state.lastSync,
    conflict: state.conflict,
  };
}

async function acceptToken(token, res, h) {
  const cfg = agentShare.readConfig();
  if (!cfg || !cfg.gistId) {
    h.sendJson(res, 409, { ok: false, error: 'no gist yet - run node server/agent-share.js --create' });
    return;
  }
  if (!TOKEN_SHAPE.test(token)) {
    h.sendJson(res, 400, { ok: false, error: 'that does not look like a GitHub token (ghp_... or github_pat_...)' });
    return;
  }
  // Prove it can edit this gist by doing exactly what the tablet will do: write the current files.
  const built = await agentShare.buildFiles(agentShare.rawLinks(cfg));
  const files = {};
  for (const [name, content] of Object.entries(built.files)) files[name] = { content };
  const result = await githubUpdate(token, cfg.gistId, files);
  if (result.status !== 200) {
    const why = result.status === 401 ? 'GitHub refused the token (401) - check it was copied whole and has not expired'
      : result.status === 403 || result.status === 404
        ? `GitHub would not let this token edit the gist (${result.status}) - it needs Gists: Read and write (or the classic "gist" scope)`
        : `GitHub answered ${result.status || 'nothing'}${result.message ? ': ' + result.message : ''}`;
    h.sendJson(res, 200, { ok: false, error: why });
    return;
  }
  fs.mkdirSync(DIR, { recursive: true, mode: 0o700 });
  fs.writeFileSync(FILE, JSON.stringify({ token, gistId: cfg.gistId, owner: cfg.owner, savedAt: new Date().toISOString() }) + '\n',
    { mode: 0o600 });
  state.handedAt = null;
  state.ackAt = null;
  state.conflict = null;
  console.log('tablet gist: token checked against GitHub; waiting for the tablet to collect it');
  h.sendJson(res, 200, { ok: true, rows: built.rows, holdHours: HOLD_MS / 3600000, tabletSeenAt: state.tabletSeenAt });
}

function handle(req, res, pathname, query, h) {
  if (pathname === '/api/tablet-gist/status' && req.method === 'GET') {
    h.sendJson(res, 200, status());
    return true;
  }

  if (pathname === '/api/tablet-gist/token' && req.method === 'POST') {
    if (!isLocal(socketAddress(req))) {
      h.sendJson(res, 403, { ok: false, error: 'paste the token on the laptop itself' });
      req.resume();
      return true;
    }
    h.readJsonBody(req, res, 4096, (body) => {
      acceptToken(String(body.token || '').trim(), res, h).catch((error) => {
        h.sendJson(res, 500, { ok: false, error: String(error && error.message ? error.message : error) });
      });
    });
    return true;
  }

  if (pathname === '/api/tablet-gist/setup' && req.method === 'GET') {
    const address = socketAddress(req);
    const held = readPending();
    if (!held || !state.tabletAddress || address !== state.tabletAddress) {
      h.sendJson(res, 404, { ok: false, pending: false });
      return true;
    }
    const others = [...state.claims].filter(([a, at]) => a !== address && Date.now() - at < CLAIM_WINDOW_MS);
    if (others.length) {
      // Two "tablets" at once: refuse, drop the token, and say so on the dashboard.
      forget();
      state.conflict = `${others.length + 1} devices claimed to be the tablet within ${CLAIM_WINDOW_MS / 60000} min, `
        + 'so the token was not handed over and has been dropped. Paste it again once only the tablet is on.';
      console.log('tablet gist: refused - more than one address claims to be the tablet');
      h.sendJson(res, 409, { ok: false, error: 'conflict' });
      return true;
    }
    const asked = String((query && query.get('profile')) || '');
    const profile = /^[A-Za-z0-9_-]{1,40}$/.test(asked) ? asked : 'rower';
    agentShare.archive(profile).then((archive) => {
      forget(); // one hand-over only: from here the token lives on the tablet alone
      state.handedAt = new Date().toISOString();
      console.log(`tablet gist: token handed to the tablet with ${archive.length} archive rows`);
      h.sendJson(res, 200, { ok: true, token: held.token, gistId: held.gistId, owner: held.owner, archive });
    }).catch((error) => {
      h.sendJson(res, 500, { ok: false, error: String(error && error.message ? error.message : error) });
    });
    return true;
  }

  if (pathname === '/api/tablet-gist/ack' && req.method === 'POST') {
    const address = socketAddress(req);
    if (!state.tabletAddress || address !== state.tabletAddress) {
      h.sendJson(res, 403, { ok: false });
      req.resume();
      return true;
    }
    h.readJsonBody(req, res, 4096, (body) => {
      if (body.ok) {
        agentShare.setTabletOwns(true);
        state.ackAt = new Date().toISOString();
        console.log(`tablet gist: the tablet pushed ${Number(body.rows) || 0} rows itself; the laptop stops pushing`);
      }
      h.sendJson(res, 200, { ok: true });
    });
    return true;
  }

  return false;
}

module.exports = { handle, noteEvent, status };
