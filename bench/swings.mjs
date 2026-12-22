// node swings.mjs <trace.tsv> [max]: every swing back: tick, how far each way, where it stood, what it did
import fs from 'fs';const [,,f,max=60]=process.argv;const L=fs.readFileSync(f,'utf8').trim().split('\n').slice(1).map(x=>x.split('\t'));
let legs=[],cur=null;for(let i=1;i<L.length;i++){const d=+L[i][4]-+L[i-1][4];if(Math.abs(d)<1||Math.abs(d)>200)continue;const s=Math.sign(d);if(cur&&cur.s===s&&+L[i][0]-cur.to<6){cur.a+=Math.abs(d);cur.to=+L[i][0]}else{if(cur)legs.push(cur);cur={s,a:Math.abs(d),from:+L[i][0],to:+L[i][0]}}}
if(cur)legs.push(cur);const big=legs.filter(x=>x.a>35);let n=0;const row=t=>L.find(x=>+x[0]>=t);
for(let i=1;i<big.length;i++){const p=big[i-1],q=big[i];if(p.s!==q.s&&q.from-p.to<20){if(n++<+max){const a=row(p.to),b=row(q.to);console.log(`${p.from}-${q.to} ${(p.a*p.s).toFixed(0)} then ${(q.a*q.s).toFixed(0)}, pause ${q.from-p.to}; at ${a[1]} ${a[2]} ${a[3]}: ${a[13].slice(0,60)} [${a[9]}] -> ${b[1]} ${b[3]}: ${b[13].slice(0,60)} [${b[9]}]`)}}}
console.log('swings',n,'big turns',big.length,'degrees in all',legs.reduce((s,x)=>s+x.a,0).toFixed(0));
