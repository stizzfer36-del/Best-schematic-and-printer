// node turnsrc.mjs <run dir>: where the turning between clicks comes from: within one standing place (against the least a sweep there needs) or between two
import fs from 'fs';const L=fs.readFileSync(process.argv[2]+'/placements.jsonl','utf8').trim().split('\n').map(JSON.parse);
let w=[[]];for(let i=0;i<L.length;i++){if(i&&(L[i].t<L[i-1].t||L[i].t-L[i-1].t>30000))w.push([]);w[w.length-1].push(L[i])}
const nd=d=>((d%360)+540)%360-180;
for(const g of w){if(g.length<100)continue;let st=[],cur=null;for(const b of g){if(cur&&Math.hypot(b.x-cur.x,b.z-cur.z)<.6)cur.l.push(b);else{cur={x:b.x,z:b.z,l:[b]};st.push(cur)}cur.x=b.x;cur.z=b.z}
let inn=0,least=0,btw=0,n1=0;for(let i=0;i<st.length;i++){const l=st[i].l;let u=[l[0].yaw];for(let k=1;k<l.length;k++)u.push(u[k-1]+nd(l[k].yaw-l[k-1].yaw));let s=0;for(let k=1;k<u.length;k++)s+=Math.abs(u[k]-u[k-1]);inn+=s;const lo=Math.min(...u),hi=Math.max(...u);least+=Math.min(360,hi-lo)+0;if(l.length<=2)n1++;if(i){const a=st[i-1].l.at(-1);btw+=Math.abs(nd(l[0].yaw-a.yaw))}}
console.log({blocks:g.length,stands:st.length,standsWith1or2:n1,turnWithin:inn|0,leastWithin:least|0,turnBetween:btw|0,perStand:(btw/(st.length-1))|0})}
