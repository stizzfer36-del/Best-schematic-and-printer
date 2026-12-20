// node logs/things.mjs <folder with placements.jsonl>... : in which order the things were built, how closely each block followed the last one, how far the camera turned
import fs from 'node:fs';
for (const d of process.argv.slice(2)) {
  const rd = f => fs.readFileSync(d + '/' + f, 'utf8').trim().split('\n').map(JSON.parse), P = rd('placements.jsonl').filter(p => !p.failure), T = rd('decisions.jsonl').filter(x => x.check === 'thing').map(x => x.what), now = rd('decisions.jsonl').filter(x => x.do === 'thing');
  let turn = 0, next = 0, air = 0; const q = P.map(p => p.pos.split(',').map(Number)); for (let i = 1; i < P.length; i++) { turn += Math.hypot(((P[i].yaw - P[i - 1].yaw + 540) % 360 + 360) % 360 - 180, P[i].pitch - P[i - 1].pitch); const m = q[i].reduce((a, v, k) => a + Math.abs(v - q[i - 1][k]), 0); if (m === 1) next++; if ((P[i].walkingBlocksPerS ?? 0) > .5) air++; }
  console.log(`\n${d}\n${P.length} clicks in ${((P.at(-1).t - P[0].t) / 1000).toFixed(1)} s, next to the last one ${next}/${P.length - 1}, turned per block ${(turn / (P.length - 1)).toFixed(0)} deg, clicked while moving ${air}`);
  T.forEach(t => console.log('  ' + t)); console.log('  worked on: ' + now.map(x => x.why.replace(/ of \d+/, '')).filter((x, i, a) => x !== a[i - 1]).join(' > '));
}
