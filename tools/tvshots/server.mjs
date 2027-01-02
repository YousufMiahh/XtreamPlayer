// A pretend provider for the screenshots: the Xtream API, artwork as JPEGs, and a video.
import http from 'node:http';
import { createReadStream, statSync } from 'node:fs';
import sharp from 'sharp';
import * as fx from './fixtures.mjs';

process.on('uncaughtException', (e) => console.log('!', e.message)); // the player hangs up part way through a file: carry on
const art = new Map();
const picture = async (kind, id) => {
  const k = `${kind}/${id}`;
  if (!art.has(k)) art.set(k, sharp(Buffer.from({ poster: fx.posterSvg, backdrop: fx.backdropSvg, still: fx.stillSvg, logo: fx.logoSvg }[kind](Number(id)))).png().toBuffer());
  return art.get(k);
};
// BIG=1: a library the size a real provider's is, made of the same titles under new names and ids
const grow = (list, total, id) => {
  if (!process.env.BIG) return list;
  const out = list.slice();
  for (let i = list.length; i < total; i++) { const s = list[i % list.length]; out.push({ ...s, [id]: 2000000 + i, num: i + 1, name: `${s.name} ${Math.floor(i / list.length)}`, added: String(1700000000 - i * 60) }); }
  return out;
};
const big = { live: grow(fx.live, 15000, 'stream_id'), movies: grow(fx.movies, 40000, 'stream_id'), series: grow(fx.series, 10000, 'series_id') };
function api(q) {
  const cat = q.get('category_id'); const inCat = (l) => (cat ? l.filter((s) => s.category_id === cat) : l);
  switch (q.get('action')) {
    case null: case '': return { user_info: { username: 'demo', password: 'demo', auth: 1, status: 'Active', exp_date: '1893456000', is_trial: '0', active_cons: '0', max_connections: '2', allowed_output_formats: ['m3u8', 'ts'] }, server_info: { url: '10.0.2.2', port: '8090', server_protocol: 'http' } };
    case 'get_live_categories': return fx.liveCats;
    case 'get_vod_categories': return fx.vodCats;
    case 'get_series_categories': return fx.seriesCats;
    case 'get_live_streams': return inCat(big.live);
    case 'get_vod_streams': return inCat(big.movies);
    case 'get_series': return inCat(big.series);
    case 'get_series_info': return fx.seriesInfo(Number(q.get('series_id')));
    case 'get_vod_info': return fx.vodInfo(Number(q.get('vod_id')));
    case 'get_short_epg': return fx.shortEpg(Number(q.get('stream_id')), Number(q.get('limit')) || 4);
    default: return [];
  }
}
http.createServer(async (req, res) => {
  const origin = `http://${req.headers.host}`; const url = new URL(req.url, origin);
  try {
    if (url.pathname === '/player_api.php') { res.writeHead(200, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(api(url.searchParams)).replaceAll('"/art/', `"${origin}/art/`)); return; }
    const m = url.pathname.match(/^\/art\/(poster|backdrop|still|logo)\/(\d+)\.svg$/);
    if (m) { const b = await picture(m[1], m[2]); if (process.env.BIG) await new Promise((r) => setTimeout(r, 120)); /* a picture server is some way off */ res.writeHead(200, { 'Content-Type': 'image/png' }); res.end(b); return; }
    const vod = /\.(mp4|mkv|avi)$/.test(url.pathname); const file = vod ? 'film.mp4' : 'live.ts';
    const size = statSync(file).size; const r = /bytes=(\d+)-(\d*)/.exec(req.headers.range || '');
    const from = r ? Number(r[1]) : 0; const to = r && r[2] ? Number(r[2]) : size - 1;
    res.writeHead(r ? 206 : 200, { 'Content-Type': vod ? 'video/mp4' : 'video/mp2t', 'Content-Length': to - from + 1, 'Accept-Ranges': 'bytes', ...(r ? { 'Content-Range': `bytes ${from}-${to}/${size}` } : {}) });
    createReadStream(file, { start: from, end: to }).pipe(res);
  } catch (e) { console.log(req.url, e.message); if (!res.headersSent) res.writeHead(404); res.end(); }
}).listen(8090, '0.0.0.0', () => console.log('provider ready'));
