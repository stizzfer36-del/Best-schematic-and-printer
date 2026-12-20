// Scaffolding in one line: climbs and digs (count, seconds), the same climb at the same place again, temporary blocks, the whole time. usage: node logs/scaf.mjs <folder> [...]
import fs from 'node:fs';
for (const d of process.argv.slice(2)) {
  const rd = f => fs.existsSync(d + '/' + f) ? fs.readFileSync(d + '/' + f, 'utf8').trim().split('\n').flatMap(x => { try { return [JSON.parse(x)] } catch { return [] } }) : [];
  let L = rd('decisions.jsonl'); const s = L.findLastIndex(o => o.seed !== undefined); if (s > 0) L = L.slice(s); const P = rd('placements.jsonl').filter(p => p.t >= (L[0] || {}).t);
  const ac = L.filter(x => x.do); let up = 0, upS = 0, dig = 0, digS = 0; const at = {};
  for (let i = 0; i < ac.length - 1; i++) { const dt = (ac[i + 1].t - ac[i].t) / 1000; if (/pillar/.test(ac[i].do) && /^up/.test(ac[i].why)) { up++; upS += dt; const k = ac[i].at.split(' ').map(v => Math.floor(v)).join(' '); at[k] = (at[k] || 0) + 1; } if (/^dig/.test(ac[i].do)) { dig++; digS += dt; } }
  const again = Object.values(at).reduce((a, n) => a + n - 1, 0), temp = P.filter(p => p.helper && !p.failure).length, all = ((L.at(-1) || {}).t - (L[0] || {}).t) / 1000;
  console.log(`${d.split(/[\\/]/).filter(Boolean).slice(-1)[0]}: climbs ${up} ${upS.toFixed(0)} s, digs ${dig} ${digS.toFixed(0)} s, together ${(upS + digS).toFixed(0)} s, climbs again at the same place ${again}, temporary blocks ${temp}, whole ${all.toFixed(0)} s`);
}
