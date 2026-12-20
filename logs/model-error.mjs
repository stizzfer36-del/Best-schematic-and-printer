// usage: node logs/model-error.mjs <folder with ticks.tsv> ...   predicted against actual, per kind of motion, from the last columns of ticks.tsv
// columns after the first twelve: kind, blocks/s, position error, speed error, moved from outside, promises that fell due (kind:ticks ahead:error)
import fs from 'node:fs';
const by = new Map(), add = (k, v, e) => { if (!by.has(k)) by.set(k, []); by.get(k).push([e, v]); }; let worst = [];
for (const d of process.argv.slice(2)) fs.readFileSync(d.replace(/[\\/]$/, '') + '/ticks.tsv', 'utf8').split('\n').forEach((l, i) => {
  const c = l.split('\t'); if (c.length < 17) return; const [kind, v, p, dv, out, due] = c.slice(12); if (kind === '-') return;
  add(kind + ' 1', +v, +p); if (+p > .01 || +out > .01) worst.push([+p, +out, d + ' tick ' + c[0] + ' ' + kind + ' at ' + c.slice(1, 4) + ' keys ' + c[8]]);
  for (const q of (due ?? '').trim().split(' ')) if (q) { const a = q.split(':'); add(a[0] + ' ' + a[1], +v, +a[2]); }
});
console.log('kind, ticks ahead\tn\taverage\t95 %\tworst\tmean blocks/s');
for (const [k, a] of [...by].sort()) { const e = a.map(x => x[0]).sort((x, y) => x - y); console.log([k, e.length, ...[e.reduce((x, y) => x + y, 0) / e.length, e[Math.floor(e.length * .95)], e.at(-1)].map(x => x.toFixed(5)), (a.reduce((x, y) => x + y[1], 0) / a.length).toFixed(2)].join('\t')); }
console.log(worst.length + ' ticks with more than 0.01 blocks of error or push from outside'); worst.sort((a, b) => Math.max(b[0], b[1]) - Math.max(a[0], a[1])).slice(0, 20).forEach(w => console.log(w[0].toFixed(3), w[1].toFixed(3), w[2]));
