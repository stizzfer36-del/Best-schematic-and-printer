// node logs/slant.mjs <folder>... : at what angle the clicked faces were seen (90 = straight on, 0 = along the surface)
import fs from 'node:fs';
for (const d of process.argv.slice(2)) { const P = fs.readFileSync(d + '/placements.jsonl', 'utf8').trim().split('\n').map(JSON.parse).filter(p => !p.failure && p.hit), F = { up: [0, 1, 0], down: [0, -1, 0], east: [1, 0, 0], west: [-1, 0, 0], south: [0, 0, 1], north: [0, 0, -1] };
  const r = P.map(p => { const y = p.yaw * Math.PI / 180, t = p.pitch * Math.PI / 180, v = [-Math.sin(y) * Math.cos(t), -Math.sin(t), Math.cos(y) * Math.cos(t)]; return { p, a: Math.asin(-(v[0] * F[p.face][0] + v[1] * F[p.face][1] + v[2] * F[p.face][2])) * 180 / Math.PI }; });
  const h = {}; r.forEach(x => { const k = Math.min(60, Math.floor(x.a / 4) * 4); h[k] = (h[k] ?? 0) + 1; }); console.log(d.split('/').slice(-2).join('/'), 'clicks per angle', JSON.stringify(h));
  r.filter(x => x.a < 14).slice(0, 14).forEach(x => console.log('  ', x.a.toFixed(1), x.p.pos, x.p.intended.slice(16, 40), x.p.face, 'of', x.p.clicked, 'from', x.p.stance, 'eye-dist', x.p.reach.toFixed(1))); }
