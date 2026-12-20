// time per activity from the decision log, and the longest single ones
import fs from 'node:fs';const R=process.argv[2];const d=fs.readFileSync(R+'/decisions.jsonl','utf8').trim().split('\n').map(JSON.parse).filter(x=>x.do);const m={},big=[];
for(let i=1;i<d.length;i++){const a=d[i-1],n=(d[i].tick-a.tick)/20;if(n<0||n>90)continue;(m[a.do]??=[0,0]);m[a.do][0]++;m[a.do][1]+=n;big.push([n,a,d[i]])}
console.log(Object.entries(m).sort((a,b)=>b[1][1]-a[1][1]).map(([k,v])=>k+' '+v[0]+'x '+v[1].toFixed(0)+' s').join(', '));big.sort((a,b)=>b[0]-a[0]);for(const [n,a,b] of big.slice(0,+process.argv[3]||10))console.log(n.toFixed(1),a.do,'|',a.why,'|',a.at,'->',b.do,'|',b.at);
