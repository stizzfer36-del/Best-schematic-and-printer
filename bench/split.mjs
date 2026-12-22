// split.mjs <decisions.jsonl> [job n] : ticks per kind of action, per job of the Printer (tick starts again at 0)
import fs from 'fs'; const L=fs.readFileSync(process.argv[2],'utf8').split('\n').filter(Boolean).map(x=>{try{return JSON.parse(x)}catch{return null}}).filter(x=>x&&x.do!==undefined);
let jobs=[],cur=[]; for(const x of L){ if(cur.length&&x.tick<cur.at(-1).tick) {jobs.push(cur);cur=[]} cur.push(x);} jobs.push(cur);
const want=process.argv[3]; jobs.forEach((j,i)=>{ if(want!==undefined&&+want!==i) return; const m={}; for(let k=0;k+1<j.length;k++){ const d=j[k+1].tick-j[k].tick, n=j[k].do; (m[n]??=[0,0]); m[n][0]+=d; m[n][1]++; } const tot=j.at(-1).tick-j[0].tick;
 console.log(`job ${i}: ${tot} ticks, ${j.length} lines, starts "${j[0].do}: ${j[0].why}"`.slice(0,150)); if(tot>200) console.log('   '+Object.entries(m).sort((a,b)=>b[1][0]-a[1][0]).slice(0,16).map(([n,[t,c]])=>`${n} ${t}/${c}`).join(', ')); });
