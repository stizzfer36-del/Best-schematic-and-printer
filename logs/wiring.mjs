// node logs/wiring.mjs <expected.tsv>: what the observers watch, what they power, and what the pistons would push if they fired once
import fs from 'node:fs';const m=new Map(fs.readFileSync(process.argv[2],'utf8').trim().split('\n').map(l=>{const[x,y,z,s]=l.split('\t');return[[x,y,z].join(),s]}));
const D={up:[0,1,0],down:[0,-1,0],north:[0,0,-1],south:[0,0,1],west:[-1,0,0],east:[1,0,0]},O={up:'down',down:'up',north:'south',south:'north',east:'west',west:'east'};
const b=s=>(s??'air').replace(/\[.*/,''),f=s=>/facing=(\w+)/.exec(s)?.[1],go=(p,d,n=1)=>{const q=p.split(',').map(Number);return q.map((v,i)=>v+n*D[d][i]).join()};
const t={};const add=k=>t[k]=(t[k]??0)+1;
for(const[p,s]of m){if(b(s)==='observer'){add('observer watches '+b(m.get(go(p,f(s)))));add('observer powers '+b(m.get(go(p,O[f(s)]))))}
if(/piston$/.test(b(s))){const d=f(s),a=b(m.get(go(p,d))),c=b(m.get(go(p,d,2)));add(b(s)+' in front '+a+', then '+c)}}
for(const[k,n]of Object.entries(t).sort((a,b)=>a[0]<b[0]?-1:1))if(n>8)console.log(n,k);
