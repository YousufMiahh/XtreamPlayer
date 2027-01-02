// Sums up perf.sh's run: node perf.mjs out
import { readdirSync, readFileSync } from 'node:fs';
const dir = process.argv[2] || 'out'; const files = readdirSync(dir);
const read = (f) => { try { return readFileSync(`${dir}/${f}`, 'utf8'); } catch { return ''; } };
const order = ['first', 'launch', 'start', 'down', 'up', 'along', 'along-held', 'back-held', 'tabs', 'tabs-again', 'played', 'movies-held', 'movies-step', 'live-held', 'live-step', 'search', 'search2'];
const runs = [...new Set(files.filter((f) => f.endsWith('.log')).map((f) => f.slice(0, 4)))].sort().sort((a, b) => b.startsWith('old') - a.startsWith('old'));
const lines = (t, s) => read(`${t}-${s}.log`).split('\n').map((l) => l.match(/YMWATCH\s*\(\s*\d+\): (.*)/)?.[1]).filter(Boolean);
const pct = (l, p) => { const s = [...l].sort((a, b) => a - b); return s.length ? s[Math.min(s.length - 1, Math.floor(s.length * p))] : 0; };
const sum = (l) => l.reduce((a, b) => a + b, 0);
const n = (v, w, d = 0) => (Number.isFinite(v) ? v.toFixed(d) : '-').padStart(w);
// "held 45ms ;; 5/7 a ;; 2/7 b": its time shared out over what it was seen in. Waiting for the (software) drawing doesn't count
const holds = (ls) => ls.filter((l) => l.startsWith('held ')).map((l) => {
  const [h, ...w] = l.split(' ;; '); const ms = Number(h.match(/\d+/)[0]);
  const parts = w.map((x) => { const m = x.match(/^(\d+)\/(\d+) (.*)$/); return m && [ms * m[1] / m[2], m[3]]; }).filter(Boolean);
  return { ms: ms - sum(parts.filter((p) => p[1] === 'drawing').map((p) => p[0])), parts: parts.filter((p) => p[1] !== 'drawing') };
}).filter((h) => h.ms >= 16);

console.log('scene         run    main thread per frame: frames  median    p90  worst  over16ms | held over 16 ms: times  worst  total ms');
for (const s of order) for (const t of runs) {
  const ls = lines(t, s); const f = ls.filter((l) => l.startsWith('frames')).flatMap((l) => l.split(' ').slice(1).map(Number)); const h = holds(ls).map((x) => x.ms);
  console.log(s.padEnd(13), t, n(f.length, 29), n(pct(f, 0.5), 7, 1), n(pct(f, 0.9), 6, 1), n(Math.max(0, ...f), 6, 0), n(f.filter((x) => x > 16).length, 9), ' |', n(h.length, 21), n(Math.max(0, ...h), 6), n(sum(h), 9), read(`${t}-${s}.log`).includes('FATAL') ? '  CRASHED' : '');
}

console.log('\nHome with its pictures (ms from the process starting / from Home itself):');
for (const s of ['first', 'launch', 'start', 'tabs', 'played']) for (const t of runs) {
  const h = lines(t, s).map((l) => l.match(/^home (\d+) \+(\d+) (\d+)\/(\d+) of all (\d+)\/(\d+)/)?.slice(1).map(Number)).filter(Boolean);
  if (!h.length) continue;
  const out = []; let cur = null; for (const x of h) { if (!cur || x[1] < cur.at(-1)[1]) out.push(cur = []); cur.push(x); } // one for each time Home came up
  for (const c of out) {
    const drawn = c.find((x) => x[3] > 0) || c[0]; const full = c.find((x) => x[3] >= 4 && x[2] === x[3]); const last = c.at(-1); let gap = 0; for (const x of c) if (full && x[1] > full[1]) gap = Math.max(gap, x[3] - x[2]);
    console.log(' ', s.padEnd(8), t, `first drawn ${drawn[0]} / ${drawn[1]} with ${drawn[2]} of ${drawn[3]};`, full ? `all there ${full[0]} / ${full[1]};` : 'never all there;', `last change ${last[0]} / ${last[1]} (whole page ${last[4]} of ${last[5]})`, gap ? `went blank again: ${gap}` : '');
  }
}

for (const who of ['new', 'old']) {
  console.log(`\nWhat held the main thread (${who} app), ms in all, by scene: the app's code < who called it (stage) [the very top]`);
  const by = {}; let total = 0;
  for (const t of runs.filter((r) => r.startsWith(who))) for (const s of order) for (const h of holds(lines(t, s))) for (const [ms, k] of h.parts) { const b = by[k] ||= { ms: 0, scenes: new Set(), worst: 0 }; b.ms += ms; b.scenes.add(s); b.worst = Math.max(b.worst, h.ms); total += ms; }
  // the same code under another top is the same thing: gathered, with the tops it was seen in
  const code = {}; for (const [k, b] of Object.entries(by)) { const at = k.lastIndexOf(' ['); const key = k.slice(0, at) || '(system)'; const c = code[key] ||= { ms: 0, scenes: new Set(), worst: 0, tops: {} }; c.ms += b.ms; b.scenes.forEach((x) => c.scenes.add(x)); c.worst = Math.max(c.worst, b.worst); const top = k.slice(at + 2, -1); c.tops[top] = (c.tops[top] || 0) + b.ms; }
  for (const [k, c] of Object.entries(code).sort((a, b) => b[1].ms - a[1].ms).slice(0, 45)) console.log(`  ${n(c.ms, 6)}  worst ${n(c.worst, 4)}  ${k}  [${Object.entries(c.tops).sort((a, b) => b[1] - a[1]).slice(0, 3).map((x) => x[0]).join(', ')}]  ${[...c.scenes].join(' ')}`);
  console.log(`  ${n(total, 6)}  in all`);
}

console.log('\nMemory and garbage collection (KB; collections, their ms, ms everything stood still):');
for (const s of ['first', 'launch', 'start', 'tabs-again', 'movies-step', 'live-step', 'search2']) for (const t of runs) { const l = lines(t, s).filter((x) => x.startsWith('stats')).at(-1); if (l) console.log(' ', s.padEnd(12), t, l.slice(6)); }
for (const t of runs) console.log(' ', t, read(`${t}-mem.txt`).split('\n').filter((l) => /TOTAL|Java Heap|Native Heap:|Graphics:|Vm/.test(l)).map((l) => l.trim().replace(/\s+/g, ' ')).join(' | '));
for (const s of ['first', 'launch', 'start']) for (const t of runs) console.log(' ', s, t, read(`${t}-${s}.txt`).match(/TotalTime: \d+/)?.[0]);
