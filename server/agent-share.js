'use strict';
// Row data for the rower's own AI agent, at one link (3.29).
//
// The tablet sends its whole session log to the laptop in every backup (end of each session).
// This turns that log into three agent-friendly files - sessions.json (everything, including the
// 30 s power and split series), sessions.csv (one line a row) and README.md (what the fields mean
// plus a recent summary) - and keeps them in a SECRET GitHub gist under the rower's account, so a
// cloud agent can fetch them from a stable URL.
//
// Off unless server/agent-share.local.json exists (gitignored). Set up once with:
//   node server/agent-share.js --create      makes the secret gist, writes the config, pushes
//   node server/agent-share.js --push        rebuilds and pushes now
//   node server/agent-share.js --print       prints the README that would be pushed, sends nothing
//   node server/agent-share.js --off         stops pushing (the gist stays; delete it on GitHub)
//
// What is shared: session dates/times, rowing minutes, metres, watts, split, strokes, work, and the
// per-30 s series. Not shared: names, device ids, addresses, app settings, demo-rower rows.
// A secret gist is unlisted, not private: anyone holding the link can read it.

const fs = require('fs');
const fsp = fs.promises;
const path = require('path');
const crypto = require('crypto');
const { execFile } = require('child_process');

const SERVER_DIR = __dirname;
const DATA_DIR = path.join(SERVER_DIR, 'data');
const BACKUP_DIR = path.join(DATA_DIR, 'backups');
const HISTORY_DIR = path.join(DATA_DIR, 'history');
// Rows from before the tablet kept a session log, rebuilt from the laptop's raw link captures.
const REBUILT_DIR = path.join(DATA_DIR, 'rebuilt');
const CONFIG_FILE = path.join(SERVER_DIR, 'agent-share.local.json');
const TZ = 'America/Los_Angeles';
const DEBOUNCE_MS = 8000;
// A stroke count this far above human cadence is the monitor's lifetime counter leaking into an
// early session (fixed in 3.25), not strokes. Blank it rather than hand an agent a 165 spm row.
const MAX_PLAUSIBLE_SPM = 45;
const COUNTED_ROW_SECONDS = 180; // STRONGER's rule: a "row" is 3+ minutes of rowing
// Before 2015 is a tablet whose clock was never set (SessionLog.MIN_EPOCH).
const MIN_EPOCH = 1420070400000;
// app/src/main/java/.../GistExport.java is a port of everything from here to toReadme, so the tablet
// can keep the gist current by itself (3.30). Change one, change both - tools/gist-export-check.js.
const SOURCE_LOG = 'tablet session log';
const SOURCE_REBUILT = 'rebuilt from link capture';
const SOURCE_HISTORY = 'laptop session history';

function ghPath() {
  for (const p of ['/opt/homebrew/bin/gh', '/usr/local/bin/gh']) {
    try {
      fs.accessSync(p, fs.constants.X_OK);
      return p;
    } catch {
      // try the next one
    }
  }
  return 'gh';
}

function readConfig() {
  try {
    return JSON.parse(fs.readFileSync(CONFIG_FILE, 'utf8'));
  } catch {
    return null;
  }
}

function writeConfig(cfg) {
  fs.writeFileSync(CONFIG_FILE, JSON.stringify(cfg, null, 2) + '\n');
}

function round(x, places) {
  const k = Math.pow(10, places || 0);
  return Math.round(x * k) / k;
}

function splitText(seconds) {
  if (!(seconds > 0)) return null;
  // Round first, or 129.96 s prints as 2:010.0.
  const t = Math.round(seconds * 10) / 10;
  const m = Math.floor(t / 60);
  const s = t - m * 60;
  return `${m}:${s < 10 ? '0' : ''}${s.toFixed(1)}`;
}

function localStamp(ms) {
  const parts = {};
  for (const p of new Intl.DateTimeFormat('en-US', {
    timeZone: TZ, year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', hour12: false, timeZoneName: 'short',
  }).formatToParts(new Date(ms))) {
    parts[p.type] = p.value;
  }
  const hour = parts.hour === '24' ? '00' : parts.hour;
  return `${parts.year}-${parts.month}-${parts.day} ${hour}:${parts.minute} ${parts.timeZoneName}`;
}

function median(sortedPairs) {
  // [[value, weight], ...] sorted by value -> weighted median
  const total = sortedPairs.reduce((a, p) => a + p[1], 0);
  let run = 0;
  for (const [v, w] of sortedPairs) {
    run += w;
    if (run >= total / 2) return v;
  }
  return null;
}

function fromLog(o, profile, source) {
  const seconds = Number(o.d) || 0;
  const strokes = Number(o.st) || 0;
  const rate = seconds > 0 ? strokes / (seconds / 60) : 0;
  const plausible = rate > 0 && rate <= MAX_PLAUSIBLE_SPM;
  const joules = Number(o.j) || 0;
  const split = Number(o.sp) || 0;
  return {
    start: new Date(o.t).toISOString().replace(/\.\d{3}Z$/, 'Z'),
    startLocal: localStamp(o.t),
    profile,
    rowingMinutes: round(seconds / 60, 1),
    meters: Math.round(Number(o.m) || 0),
    avgWatts: round(Number(o.w) || 0, 1),
    peakWatts: Math.round(Number(o.pw) || 0) || null,
    split500: splitText(split),
    splitSeconds: split > 0 ? round(split, 1) : null,
    strokes: plausible ? strokes : null,
    strokeRate: plausible ? round(rate, 1) : null,
    workKJ: joules > 0 ? round(joules / 1000, 1) : null,
    kcalEstimate: joules > 0 ? Math.round(joules / 4184 / 0.25) : null,
    games: String(o.g || '').replace(/\s+/g, ' ').trim(),
    series: {
      bucketSeconds: Number(o.bs) || 30,
      watts: Array.isArray(o.ws) ? o.ws : [],
      splitSeconds: Array.isArray(o.ss) ? o.ss : [],
    },
    source: source || SOURCE_LOG,
    _t: o.t,
  };
}

function fromHistory(r, profile) {
  const t = Date.parse(r.at);
  const seconds = Number(r.seconds) || 0;
  const spm = Number(r.spm) || 0;
  const plausible = spm > 0 && spm <= MAX_PLAUSIBLE_SPM;
  const joules = Number(r.joules) || 0;
  const split = Number(r.splitSeconds) || 0;
  return {
    start: new Date(t).toISOString().replace(/\.\d{3}Z$/, 'Z'),
    startLocal: localStamp(t),
    profile,
    rowingMinutes: round(seconds / 60, 1),
    meters: Math.round(Number(r.meters) || 0),
    avgWatts: round(Number(r.avgWatts) || 0, 1),
    peakWatts: Math.round(Number(r.peakWatts) || 0) || null,
    split500: splitText(split),
    splitSeconds: split > 0 ? round(split, 1) : null,
    strokes: plausible ? Number(r.strokes) || null : null,
    strokeRate: plausible ? round(spm, 1) : null,
    workKJ: joules > 0 ? round(joules / 1000, 1) : null,
    kcalEstimate: joules > 0 ? Math.round(joules / 4184 / 0.25) : (Number(r.calories) || null),
    games: String(r.game || '').replace(/\s+/g, ' ').trim(),
    series: { bucketSeconds: 30, watts: [], splitSeconds: [] },
    source: SOURCE_HISTORY,
    _t: t,
    _raw: r,
  };
}

/**
 * The health-log rower: the tablet's primary profile, as its newest backup lists it. The tablet
 * holds a household (3.32) and only one person's rows belong in their health log - the gist says
 * "rowing sessions from one person". Falls back to 'rower', the id the primary has always had.
 */
async function primaryProfile(names) {
  let best = null;
  for (const name of names) {
    try {
      const blob = JSON.parse(await fsp.readFile(path.join(BACKUP_DIR, name), 'utf8'));
      const p = (Array.isArray(blob.profiles) ? blob.profiles : []).find((x) => x && x.primary);
      if (p && typeof p.id === 'string' && (!best || (blob.savedAt || 0) > best.savedAt)) {
        best = { id: p.id, savedAt: blob.savedAt || 0 };
      }
    } catch {
      // an unreadable backup says nothing about who is primary
    }
  }
  return best ? best.id : 'rower';
}

async function loadSessions() {
  const sessions = [];
  let names = [];
  try {
    names = (await fsp.readdir(BACKUP_DIR)).filter((n) => n.endsWith('-latest.json'));
  } catch {
    names = [];
  }
  const primary = await primaryProfile(names);
  const mine = (profile) => profile === primary;
  for (const name of names) {
    const profile = name.slice(0, -'-latest.json'.length);
    if (!mine(profile)) continue;
    let blob;
    try {
      blob = JSON.parse(await fsp.readFile(path.join(BACKUP_DIR, name), 'utf8'));
    } catch {
      continue;
    }
    for (const o of Array.isArray(blob.sessions) ? blob.sessions : []) {
      if (!o || o.sim || !(o.t >= MIN_EPOCH)) continue; // demo-rower rows never leave the laptop
      sessions.push(fromLog(o, profile));
    }
  }
  const isDup = (h) => sessions.some((s) => s.profile === h.profile && Math.abs(s._t - h._t) < 5 * 60e3
    && Math.abs(s.meters - h.meters) <= Math.max(20, h.meters * 0.05));
  // Rows rebuilt from old link captures (server/data/rebuilt/<profile>.json, gitignored).
  let rebuilt = [];
  try {
    rebuilt = (await fsp.readdir(REBUILT_DIR)).filter((n) => n.endsWith('.json'));
  } catch {
    rebuilt = [];
  }
  for (const name of rebuilt) {
    const profile = name.slice(0, -'.json'.length);
    if (!mine(profile)) continue;
    let blob;
    try {
      blob = JSON.parse(await fsp.readFile(path.join(REBUILT_DIR, name), 'utf8'));
    } catch {
      continue;
    }
    for (const o of Array.isArray(blob.sessions) ? blob.sessions : []) {
      if (!o || o.sim || !(o.t >= MIN_EPOCH)) continue;
      const r = fromLog(o, profile, SOURCE_REBUILT);
      r._raw = o;
      if (!isDup(r)) sessions.push(r);
    }
  }
  // Rows the laptop received one by one but the log does not hold (older tablets, a lost log).
  let histories = [];
  try {
    histories = (await fsp.readdir(HISTORY_DIR)).filter((n) => n.endsWith('.jsonl'));
  } catch {
    histories = [];
  }
  for (const name of histories) {
    const profile = name.slice(0, -'.jsonl'.length);
    if (!mine(profile)) continue;
    let text = '';
    try {
      text = await fsp.readFile(path.join(HISTORY_DIR, name), 'utf8');
    } catch {
      continue;
    }
    for (const line of text.split('\n')) {
      if (!line.trim()) continue;
      let r;
      try {
        r = JSON.parse(line);
      } catch {
        continue;
      }
      if (r.sim) continue;
      const h = fromHistory(r, profile);
      if (!(h._t >= MIN_EPOCH)) continue;
      if (!isDup(h)) sessions.push(h);
    }
  }
  sessions.sort((a, b) => b._t - a._t);
  return sessions;
}

function summarise(sessions, now) {
  const day = 86400e3;
  const within = (ms) => sessions.filter((s) => now - s._t <= ms);
  const total = (list, k) => list.reduce((a, s) => a + (s[k] || 0), 0);
  const counted = sessions.filter((s) => s.rowingMinutes * 60 >= COUNTED_ROW_SECONDS && s.avgWatts > 0);
  const typical = (list) => {
    const pairs = list.map((s) => [s.avgWatts, s.rowingMinutes]).sort((a, b) => a[0] - b[0]);
    return pairs.length ? round(median(pairs), 0) : null;
  };
  const recentCounted = counted.filter((s) => now - s._t <= 30 * day);
  const best = counted.slice().sort((a, b) => b.avgWatts - a.avgWatts)[0];
  const longest = sessions.slice().sort((a, b) => b.meters - a.meters)[0];
  const week = within(7 * day);
  const month = within(30 * day);
  return {
    rows: sessions.length,
    firstRow: sessions.length ? sessions[sessions.length - 1].startLocal : null,
    lastRow: sessions.length ? sessions[0].startLocal : null,
    totalMeters: total(sessions, 'meters'),
    totalRowingMinutes: round(total(sessions, 'rowingMinutes'), 1),
    last7Days: { rows: week.length, meters: total(week, 'meters'), rowingMinutes: round(total(week, 'rowingMinutes'), 1) },
    last30Days: { rows: month.length, meters: total(month, 'meters'), rowingMinutes: round(total(month, 'rowingMinutes'), 1) },
    typicalWatts: typical(counted),
    typicalWattsLast30Days: typical(recentCounted),
    typicalWattsNote: 'minutes-weighted median of average watts over rows of 3+ minutes',
    bestAvgWatts3MinPlus: best ? { avgWatts: best.avgWatts, rowingMinutes: best.rowingMinutes, when: best.startLocal } : null,
    longestRow: longest ? { meters: longest.meters, rowingMinutes: longest.rowingMinutes, when: longest.startLocal } : null,
  };
}

const ABOUT = {
  what: 'Rowing sessions from one person on an Ergatta (WaterRower) water rower, recorded by WAKE, '
    + 'a home-made Android app that reads the rower\'s S4 monitor over USB. Newest first.',
  units: {
    rowingMinutes: 'minutes of rowing; pauses longer than 15 s without a stroke are not counted',
    meters: 'boat metres from the S4 monitor',
    avgWatts: 'average power over the row, watts (S4 monitor, or the app\'s paddle meter once calibrated)',
    peakWatts: 'highest power reading in the row, watts',
    split500: 'average time per 500 m, m:ss.s; splitSeconds is the same in seconds',
    strokes: 'strokes in the row; null where an early app version recorded the monitor\'s lifetime counter',
    strokeRate: 'strokes per minute of rowing',
    workKJ: 'mechanical work, kilojoules',
    kcalEstimate: 'workKJ converted at 25% muscle efficiency (a gross estimate, resting metabolism excluded)',
    games: 'the WAKE screen(s) rowed on; "SHUFFLE +7" means a shuffle across eight games',
    series: 'per-bucket average watts and split seconds, bucketSeconds long each (30 s; longer rows are '
      + 'decimated to 60 s, 120 s...). Index 0 is the start of the row.',
    start: 'UTC time of the first stroke; startLocal is the same in US Pacific time',
    source: '"tablet session log" for rows the app logged; "rebuilt from link capture" for rows before '
      + '2026-09-20, reconstructed from the laptop\'s raw link data (checked against logged rows: strokes '
      + 'exact, watts within 1%, metres within ~3%)',
  },
  machineEnvelope: 'For scale: this rower\'s steady rowing is typically ~95-160 W at 23-27 strokes/min, '
    + 'about 2:00-2:20 per 500 m. Heart rate is not recorded (no strap).',
  caveats: [
    'Games pace the rower differently - a game row is not always a steady piece.',
    'Rows shorter than 3 minutes are warm-ups, game visits or false starts; judge fitness on 3+ minute rows.',
    'Demo/emulator rows are excluded.',
  ],
};

function toCsv(sessions) {
  const cols = ['start', 'startLocal', 'rowingMinutes', 'meters', 'avgWatts', 'peakWatts', 'split500',
    'splitSeconds', 'strokes', 'strokeRate', 'workKJ', 'kcalEstimate', 'games', 'profile', 'source'];
  const esc = (v) => {
    if (v === null || v === undefined) return '';
    const s = String(v);
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  return [cols.join(',')].concat(sessions.map((s) => cols.map((c) => esc(s[c])).join(','))).join('\n') + '\n';
}

function toReadme(doc, links) {
  const s = doc.summary;
  const lines = [];
  lines.push('# WAKE rowing data');
  lines.push('');
  lines.push(ABOUT.what);
  lines.push('');
  lines.push(`Updated ${doc.generatedLocal}. ${s.rows} rows, ${s.totalMeters.toLocaleString('en-US')} m, `
    + `${s.totalRowingMinutes} min of rowing, ${s.firstRow ? s.firstRow.slice(0, 10) : '-'} to ${s.lastRow ? s.lastRow.slice(0, 10) : '-'}.`);
  lines.push('');
  lines.push('## Files');
  lines.push('');
  lines.push(`- \`sessions.json\` - every row with all fields and the 30 s power/split series, plus a summary.${links ? ' ' + links.json : ''}`);
  lines.push(`- \`sessions.csv\` - one line per row, no series.${links ? ' ' + links.csv : ''}`);
  lines.push('- `README.md` - this file.');
  lines.push('');
  lines.push('The links above always serve the newest copy, refreshed after every row.');
  lines.push('');
  lines.push('## Summary');
  lines.push('');
  const rows = (n) => `${n} row${n === 1 ? '' : 's'}`;
  lines.push(`- Last 7 days (as of the update): ${rows(s.last7Days.rows)}, ${s.last7Days.meters} m, ${s.last7Days.rowingMinutes} min`);
  lines.push(`- Last 30 days: ${rows(s.last30Days.rows)}, ${s.last30Days.meters} m, ${s.last30Days.rowingMinutes} min`);
  lines.push(`- Typical power (3+ min rows): ${s.typicalWatts === null ? '-' : s.typicalWatts + ' W'}; last 30 days: ${s.typicalWattsLast30Days === null ? '-' : s.typicalWattsLast30Days + ' W'}`);
  if (s.bestAvgWatts3MinPlus) {
    lines.push(`- Best average power over 3+ min: ${s.bestAvgWatts3MinPlus.avgWatts} W for ${s.bestAvgWatts3MinPlus.rowingMinutes} min (${s.bestAvgWatts3MinPlus.when})`);
  }
  if (s.longestRow) {
    lines.push(`- Longest row: ${s.longestRow.meters} m in ${s.longestRow.rowingMinutes} min (${s.longestRow.when})`);
  }
  lines.push('');
  lines.push('## Recent rows');
  lines.push('');
  lines.push('| When (Pacific) | Min | Metres | Avg W | Split /500 | Rate | Screen |');
  lines.push('|---|---:|---:|---:|---:|---:|---|');
  for (const r of doc.sessions.slice(0, 15)) {
    lines.push(`| ${r.startLocal} | ${r.rowingMinutes} | ${r.meters} | ${r.avgWatts} | ${r.split500 || '-'} | ${r.strokeRate === null ? '-' : r.strokeRate} | ${r.games} |`);
  }
  lines.push('');
  lines.push('## Fields');
  lines.push('');
  for (const [k, v] of Object.entries(ABOUT.units)) {
    lines.push(`- \`${k}\`: ${v}`);
  }
  lines.push('');
  lines.push(ABOUT.machineEnvelope);
  lines.push('');
  for (const c of ABOUT.caveats) lines.push(`- ${c}`);
  lines.push('');
  return lines.join('\n');
}

async function buildFiles(links) {
  return buildFromSessions(await loadSessions(), Date.now(), links);
}

function buildFromSessions(sessions, now, links) {
  const summary = summarise(sessions, now);
  const clean = sessions.map((s) => {
    const { _t, _raw, ...rest } = s;
    return rest;
  });
  const doc = {
    about: ABOUT,
    generatedAt: new Date(now).toISOString().replace(/\.\d{3}Z$/, 'Z'),
    generatedLocal: localStamp(now),
    summary,
    sessions: clean,
  };
  // Hash what matters, not the timestamp, so an unchanged log is not pushed again.
  const hash = crypto.createHash('sha256').update(JSON.stringify({ summary: { ...summary, last7Days: 0, last30Days: 0 }, clean })).digest('hex');
  return {
    hash,
    rows: clean.length,
    files: {
      'README.md': toReadme(doc, links),
      'sessions.json': JSON.stringify(doc, null, 1) + '\n',
      'sessions.csv': toCsv(clean),
    },
  };
}

function gh(args, input) {
  return new Promise((resolve, reject) => {
    const child = execFile(ghPath(), args, { maxBuffer: 16 * 1024 * 1024, timeout: 60000 }, (error, stdout, stderr) => {
      if (error) {
        reject(new Error((stderr || error.message || '').trim().slice(0, 300)));
        return;
      }
      resolve(stdout);
    });
    if (input !== undefined) {
      child.stdin.end(input);
    }
  });
}

function rawLinks(cfg) {
  if (!cfg || !cfg.owner || !cfg.gistId) return null;
  const base = `https://gist.githubusercontent.com/${cfg.owner}/${cfg.gistId}/raw`;
  return { json: `${base}/sessions.json`, csv: `${base}/sessions.csv`, readme: `${base}/README.md` };
}

const state = { lastPushAt: null, lastError: null, lastHash: null, rows: null, timer: null, busy: false };

async function push(reason, force) {
  const cfg = readConfig();
  if (!cfg || !cfg.enabled || !cfg.gistId) {
    return { ok: false, skipped: 'not set up' };
  }
  if (cfg.tabletOwns && !force) {
    // The tablet pushes after every row itself (3.30); two writers would only fight over formatting.
    return { ok: true, skipped: 'the tablet keeps the gist current' };
  }
  const built = await buildFiles(rawLinks(cfg));
  state.rows = built.rows;
  if (!force && (built.hash === state.lastHash || built.hash === cfg.lastHash)) {
    state.lastHash = built.hash;
    return { ok: true, unchanged: true, rows: built.rows };
  }
  const files = {};
  for (const [name, content] of Object.entries(built.files)) files[name] = { content };
  await gh(['api', '--method', 'PATCH', `/gists/${cfg.gistId}`, '--input', '-'], JSON.stringify({ files }));
  state.lastHash = built.hash;
  state.lastPushAt = new Date().toISOString();
  state.lastError = null;
  writeConfig({ ...cfg, lastHash: built.hash, lastPushAt: state.lastPushAt });
  console.log(`agent share: pushed ${built.rows} rows to the gist (${reason})`);
  return { ok: true, rows: built.rows };
}

// Called by server.js after a backup or a history row lands. Debounced: a session end posts the
// row and then the backup a moment apart, and one push covers both.
function schedule(reason) {
  const cfg = readConfig();
  if (!cfg || cfg.tabletOwns) return;
  clearTimeout(state.timer);
  state.timer = setTimeout(() => {
    if (state.busy) {
      schedule(reason);
      return;
    }
    state.busy = true;
    push(reason, false).catch((error) => {
      state.lastError = String(error.message || error);
      console.log(`agent share: push failed - ${state.lastError}`);
    }).finally(() => {
      state.busy = false;
    });
  }, DEBOUNCE_MS);
}

function status() {
  const cfg = readConfig();
  return {
    enabled: Boolean(cfg && cfg.enabled),
    gistUrl: cfg ? cfg.htmlUrl || null : null,
    links: rawLinks(cfg),
    lastPushAt: state.lastPushAt || (cfg && cfg.lastPushAt) || null,
    lastError: state.lastError,
    rows: state.rows,
    tabletOwns: Boolean(cfg && cfg.tabletOwns),
  };
}

// Rows the tablet's own log does not hold - rebuilt from old captures, or posted to the laptop one by
// one - in the log's compact format, for the tablet to keep alongside its log once it pushes itself.
async function archive(profile) {
  const out = [];
  for (const s of await loadSessions()) {
    if (s.profile !== profile || s.source === SOURCE_LOG) continue;
    if (s.source === SOURCE_REBUILT) {
      const o = s._raw;
      out.push({ t: o.t, d: o.d, m: o.m, w: o.w, sp: o.sp, st: o.st, pw: o.pw, j: o.j || 0, g: o.g || '',
        bs: o.bs || 30, ss: o.ss || [], ws: o.ws || [], src: SOURCE_REBUILT });
    } else {
      const r = s._raw;
      out.push({ t: s._t, d: Number(r.seconds) || 0, m: Number(r.meters) || 0, w: Number(r.avgWatts) || 0,
        sp: Number(r.splitSeconds) || 0, st: Number(r.strokes) || 0, pw: Number(r.peakWatts) || 0,
        j: Number(r.joules) || 0, g: String(r.game || ''), bs: 30, ss: [], ws: [], src: SOURCE_HISTORY });
    }
  }
  return out;
}

function setTabletOwns(on) {
  const cfg = readConfig();
  if (!cfg) return false;
  writeConfig({ ...cfg, tabletOwns: Boolean(on), tabletOwnsSince: on ? new Date().toISOString() : null });
  return true;
}

async function create() {
  const existing = readConfig();
  if (existing && existing.gistId) {
    console.log(`already set up: ${existing.htmlUrl}`);
    return existing;
  }
  const built = await buildFiles(null);
  const files = {};
  for (const [name, content] of Object.entries(built.files)) files[name] = { content };
  const out = JSON.parse(await gh(['api', '--method', 'POST', '/gists', '--input', '-'],
    JSON.stringify({ description: 'WAKE rowing data (updated after every row)', public: false, files })));
  const cfg = { enabled: true, gistId: out.id, owner: out.owner && out.owner.login, htmlUrl: out.html_url, createdAt: new Date().toISOString() };
  writeConfig(cfg);
  // Second push so the README carries its own raw links.
  await push('created', true);
  return cfg;
}

module.exports = { schedule, push, status, buildFiles, buildFromSessions, loadSessions, archive, rawLinks,
  readConfig, setTabletOwns, _fromLog: fromLog };

if (require.main === module) {
  const arg = process.argv[2];
  (async () => {
    if (arg === '--create') {
      const cfg = await create();
      const links = rawLinks(cfg);
      console.log(`gist:   ${cfg.htmlUrl}\njson:   ${links.json}\ncsv:    ${links.csv}\nreadme: ${links.readme}`);
    } else if (arg === '--push') {
      console.log(JSON.stringify(await push('manual', true)));
    } else if (arg === '--print') {
      const built = await buildFiles(rawLinks(readConfig()));
      process.stdout.write(built.files['README.md']);
      console.log(`\n(${built.rows} rows; sessions.json ${built.files['sessions.json'].length} bytes)`);
    } else if (arg === '--off') {
      const cfg = readConfig();
      if (cfg) writeConfig({ ...cfg, enabled: false });
      console.log('agent share off; the gist is unchanged - delete it on GitHub to take the data down');
    } else {
      console.log(JSON.stringify(status(), null, 2));
    }
  })().catch((error) => {
    console.error(String(error.message || error));
    process.exit(1);
  });
}
