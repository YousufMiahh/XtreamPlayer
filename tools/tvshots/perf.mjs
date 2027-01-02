// Sums up perf.sh's run: node perf.mjs out
import { readdirSync, readFileSync } from 'node:fs';
const dir = process.argv[2] || 'out'; const files = readdirSync(dir);
const scenes = [...new Set(files.filter((f) => f.endsWith('.gfx')).map((f) => f.slice(5, -4)))];
const read = (f) => { try { return readFileSync(`${dir}/${f}`, 'utf8'); } catch { return ''; } };
function frames(text) { // main thread's part of each frame: from when it was due to start until handed to the render thread, and the work alone
  const out = [];
  for (const block of text.split('---PROFILEDATA---').filter((_, i) => i % 2)) {
    const [head, ...rows] = block.trim().split('\n'); const h = head.split(',');
    const at = (r, n) => Number(r[h.indexOf(n)]);
    for (const l of rows) { const r = l.split(','); if (r.length < h.length - 1 || at(r, 'Flags') & 1) continue; const a = at(r, 'HandleInputStart'); const b = at(r, 'SyncQueued'); if (a > 0 && b > a) out.push((b - a) / 1e6); }
  }
  return out;
}
const pct = (l, p) => { const s = [...l].sort((a, b) => a - b); return s.length ? s[Math.min(s.length - 1, Math.floor(s.length * p))] : 0; };
const holds = (text) => [...text.matchAll(/Slow (?:dispatch|Dispatch) took (\d+)ms (.*)/g)].map((m) => [Number(m[1]), m[2]]);
console.log('scene            run    frames  UI ms per frame: median   p90   worst  over16ms | holds over 16 ms: how many  worst  total');
for (const s of ['start', ...scenes]) for (const t of ['old1', 'old2', 'new1', 'new2']) {
  const f = frames(read(`${t}-${s}.gfx`)); const h = holds(read(`${t}-${s}.log`)).map((x) => x[0]);
  const sum = h.reduce((a, b) => a + b, 0); const n = (v, w, d = 1) => v.toFixed(d).padStart(w);
  console.log(s.padEnd(16), t, n(f.length, 8, 0), n(pct(f, 0.5), 24), n(pct(f, 0.9), 7), n(Math.max(0, ...f), 7), n(f.filter((x) => x > 16).length, 9, 0), ' |', n(h.length, 24, 0), n(Math.max(0, ...h), 7, 0), n(sum, 7, 0));
}
console.log('\nWhat held the main thread longest (new app):');
const by = {}; for (const f of files.filter((x) => /^new.*\.log$/.test(x))) for (const [ms, what] of holds(read(f))) { const k = `${f.slice(5, -4)}  ${what.replace(/\{[0-9a-f]+\}|@[0-9a-f]+/g, '').replace(/ c=null/, '').slice(0, 130)}`; (by[k] ||= []).push(ms); }
for (const [k, l] of Object.entries(by).sort((a, b) => b[1].reduce((x, y) => x + y, 0) - a[1].reduce((x, y) => x + y, 0)).slice(0, 30)) console.log(`  ${l.reduce((x, y) => x + y, 0)}ms in ${l.length}, worst ${Math.max(...l)}  ${k}`);
for (const f of files.filter((x) => /start.*\.txt$|mem\.txt$/.test(x)).sort()) console.log(f, read(f).split('\n').filter((l) => /TotalTime|TOTAL PSS|TOTAL:|TOTAL  /.test(l)).map((l) => l.trim()).join(' '));
