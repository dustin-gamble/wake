// node --expose-internals scan70.js files... : ES2019 parse plus APIs and syntax Chrome 70 lacks
const acorn = require('internal/deps/acorn/acorn/dist/acorn'), fs = require('fs'); let bad = 0;
const api = /\?\.[A-Za-z_(\[]|\?\?|\.(flat|flatMap|at|replaceAll|matchAll|allSettled|any|findLast|hasOwn|fromEntries|toSorted|arrayBuffer\(\)\s*\.then)\(|globalThis|structuredClone|queueMicrotask|OffscreenCanvas|createImageBitmap|WeakRef|BigInt|static\s*\{|#[a-z_]+\s*[=;(]|AggregateError|ResizeObserver\(/;
for (const f of process.argv.slice(2)) {
  const s = fs.readFileSync(f, 'utf8');
  if (f.endsWith('.js')) { try { acorn.parse(s, { ecmaVersion: 2019, sourceType: 'script' }); } catch (e) { bad++; console.log('PARSE', f, e.message); } }
  else if (/\binset\s*:|\bgap\s*:|backdrop-filter|aspect-ratio|:is\(|:where\(|clamp\(|min\(|max\(|\bdvh\b/.test(s)) { console.log('CSS?', f, s.match(/.*(\binset\s*:|\bgap\s*:|backdrop-filter|aspect-ratio|:is\(|:where\(|clamp\(|min\(|max\().*/)[0]); }
  s.split('\n').forEach((l, i) => { const c = l.replace(/\/\/.*$/, ''); if (api.test(c) && f.endsWith('.js') && !/^\s*\*/.test(l)) { bad++; console.log('API', f + ':' + (i + 1), l.trim().slice(0, 120)); } });
}
console.log(bad ? bad + ' problems' : 'clean');
