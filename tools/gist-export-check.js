#!/usr/bin/env node
'use strict';
// Proves the tablet's agent-link export (GistExport.java) and the laptop's (server/agent-share.js)
// produce the same files from the same rows. Run after changing either:
//
//   node tools/gist-export-check.js
//
// Uses the laptop's real rows (server/data, gitignored) when present, plus synthetic edge cases.
// sessions.json is compared as parsed data (the two indent differently); the CSV and README must
// match byte for byte. Needs javac/java on PATH.

const fs = require('fs');
const os = require('os');
const path = require('path');
const { execFileSync } = require('child_process');

const ROOT = path.join(__dirname, '..');
const share = require(path.join(ROOT, 'server', 'agent-share.js'));
const NOW = Date.UTC(2026, 11, 6, 3, 0, 0);
const LINKS = { json: 'https://example.invalid/raw/sessions.json', csv: 'https://example.invalid/raw/sessions.csv' };

function synthetic() {
  const base = Date.UTC(2026, 10, 1, 16, 0, 0);
  const mk = (i, o, source) => ({ ...o, t: base + i * 86400e3, source });
  return [
    mk(0, { d: 600, m: 2000.4, w: 120.3, sp: 149.96, st: 250, pw: 201.5, j: 72000, g: 'HEAD RACE', bs: 30, ss: [150, 149], ws: [120, 121] }, 'tablet session log'),
    mk(1, { d: 120, m: 400, w: 100, sp: 150, st: 600, pw: 0, j: 0, g: 'SHUFFLE +7', bs: 30, ss: [], ws: [] }, 'tablet session log'),
    mk(2, { d: 1260, m: 4100, w: 110.05, sp: 153.65, st: 520, pw: 180, j: 0, g: 'RACE, "BEST"', bs: 60, ss: [154], ws: [110] }, 'tablet session log'),
    mk(3, { d: 30, m: 90, w: 0, sp: 0, st: 9, pw: 0, j: 0, g: '', bs: 30, ss: [], ws: [] }, 'tablet session log'),
    mk(-40, { d: 285, m: 991, w: 117.1, sp: 143.7, st: 107, pw: 190, j: 0, g: 'CANYON +1', bs: 30, ss: [144], ws: [117] }, 'rebuilt from link capture'),
    // The same piece as row 0, two minutes off: must be dropped on both sides.
    { t: base + 120e3, d: 600, m: 2010, w: 120, sp: 149, st: 250, pw: 0, j: 0, g: 'GAUGES', bs: 30, ss: [], ws: [], source: 'rebuilt from link capture' },
  ];
}

async function logRowsFromBackup() {
  const dir = path.join(ROOT, 'server', 'data', 'backups');
  let blob;
  try {
    blob = JSON.parse(fs.readFileSync(path.join(dir, 'rower-latest.json'), 'utf8'));
  } catch {
    return [];
  }
  return (blob.sessions || []).filter((o) => o && !o.sim && o.t >= 1420070400000)
    .map((o) => ({ ...o, source: 'tablet session log' }));
}

function jsBuild(rows) {
  // Mirror loadSessions: log rows first, then archive rows that are not the same piece as a log row.
  const internal = require(path.join(ROOT, 'server', 'agent-share.js'));
  const sessions = [];
  const fromLog = internal._fromLog;
  for (const o of rows.filter((r) => r.source === 'tablet session log')) sessions.push(fromLog(o, 'rower', o.source));
  for (const o of rows.filter((r) => r.source !== 'tablet session log')) {
    const r = fromLog(o, 'rower', o.source);
    const dup = sessions.some((s) => Math.abs(s._t - r._t) < 5 * 60e3 && Math.abs(s.meters - r.meters) <= Math.max(20, r.meters * 0.05));
    if (!dup) sessions.push(r);
  }
  sessions.sort((a, b) => b._t - a._t);
  return internal.buildFromSessions(sessions, NOW, LINKS);
}

function tsv(rows) {
  return rows.map((o) => [o.t, o.d, o.m, o.w, o.sp || 0, o.st || 0, o.pw || 0, o.j || 0, o.bs || 30, 'rower', o.source,
    String(o.g || ''), (o.ss || []).join(','), (o.ws || []).join(',')].join('\t')).join('\n') + '\n';
}

function javaBuild(rows, work) {
  const classes = path.join(work, 'classes');
  fs.mkdirSync(classes, { recursive: true });
  execFileSync('javac', ['-d', classes,
    path.join(ROOT, 'app/src/main/java/com/codex/waterrowerdiagnostic/GistExport.java'),
    path.join(ROOT, 'tools/prototest/com/codex/waterrowerdiagnostic/GistExportTest.java')], { stdio: 'inherit' });
  const input = path.join(work, 'rows.tsv');
  fs.writeFileSync(input, tsv(rows));
  const outDir = path.join(work, 'out');
  execFileSync('java', ['-cp', classes, 'com.codex.waterrowerdiagnostic.GistExportTest', input, String(NOW), outDir],
    { stdio: 'inherit', env: { ...process.env, TZ: 'UTC' } });
  const files = {};
  for (const name of ['README.md', 'sessions.json', 'sessions.csv']) files[name] = fs.readFileSync(path.join(outDir, name), 'utf8');
  return files;
}

function firstDiff(a, b) {
  const al = a.split('\n');
  const bl = b.split('\n');
  for (let i = 0; i < Math.max(al.length, bl.length); i++) {
    if (al[i] !== bl[i]) return `line ${i + 1}\n  js:   ${JSON.stringify(al[i])}\n  java: ${JSON.stringify(bl[i])}`;
  }
  return null;
}

function compare(label, js, java) {
  let bad = 0;
  for (const name of ['README.md', 'sessions.csv']) {
    const d = firstDiff(js.files[name], java[name]);
    if (d) {
      bad++;
      console.log(`  FAIL ${label} ${name} differs at ${d}`);
    }
  }
  const a = JSON.parse(js.files['sessions.json']);
  const b = JSON.parse(java['sessions.json']);
  const sa = JSON.stringify(a);
  const sb = JSON.stringify(b);
  if (sa !== sb) {
    bad++;
    let i = 0;
    while (i < sa.length && sa[i] === sb[i]) i++;
    console.log(`  FAIL ${label} sessions.json differs at char ${i}\n  js:   ${sa.slice(Math.max(0, i - 80), i + 80)}\n  java: ${sb.slice(Math.max(0, i - 80), i + 80)}`);
  }
  if (!bad) console.log(`  ok   ${label}: ${js.rows} rows, all three files agree`);
  return bad;
}

(async () => {
  if (typeof share._fromLog !== 'function') {
    console.error('agent-share.js does not export _fromLog');
    process.exit(2);
  }
  const work = fs.mkdtempSync(path.join(os.tmpdir(), 'gist-check-'));
  let bad = 0;
  const syn = synthetic();
  bad += compare('synthetic', jsBuild(syn), javaBuild(syn, path.join(work, 'syn')));
  const real = (await logRowsFromBackup()).concat(await share.archive('rower'));
  if (real.length) {
    bad += compare('laptop rows', jsBuild(real.map((r) => ({ ...r, source: r.src || r.source }))),
      javaBuild(real.map((r) => ({ ...r, source: r.src || r.source })), path.join(work, 'real')));
  } else {
    console.log('  (no laptop rows here; synthetic only)');
  }
  fs.rmSync(work, { recursive: true, force: true });
  if (bad) {
    console.log(`\n${bad} difference(s)`);
    process.exit(1);
  }
  console.log('\nGistExport.java and agent-share.js agree');
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
