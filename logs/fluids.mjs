// node logs/fluids.mjs <expected.tsv>: would the stored fluids stay as they are? Uses the game's own rules (LiquidBlock.shouldSpreadLiquid), plus open sides where they could run out.
import fs from 'node:fs';const m=new Map(fs.readFileSync(process.argv[2],'utf8').trim().split('\n').map(l=>{const[x,y,z,s]=l.split('\t');return[[x,y,z].join(),s]}));
const D={up:[0,1,0],down:[0,-1,0],north:[0,0,-1],south:[0,0,1],west:[-1,0,0],east:[1,0,0]},c={},ex={};const add=(k,p)=>{c[k]=(c[k]??0)+1;(ex[k]??=[]).length<4&&ex[k].push(p)};
for(const[p,s]of m){const lava=s.startsWith('lava'),water=s.startsWith('water')||s.startsWith('bubble');if(!lava&&!water)continue;const q=p.split(',').map(Number),at=d=>m.get(q.map((v,i)=>v+D[d][i]).join());
const src=/level=0|bubble/.test(s)?'source':'flow';add((lava?'lava ':'water ')+src,p);
for(const d in D){const n=at(d)??'air';const wet=/^water|^bubble|waterlogged=true/.test(n);
if(lava&&d!=='down'&&wet)add('LAVA TOUCHES WATER '+d+' '+src,p);if(lava&&d!=='down'&&n==='blue_ice'&&at('down')==='soul_soil')add('LAVA TURNS TO BASALT',p);
if(water&&!['up','down'].includes(d)&&n==='blue_ice')add('WATER TURNS TO BRITTLE ICE',p);if(d!=='up'&&src==='source'&&(n==='air'))add((lava?'lava':'water')+' open '+(d==='down'?'below':'side'),p)}
add((lava?'lava':'water')+' '+src+' under '+(at('up')??'air').replace(/\[.*/,''),p)}
for(const k of Object.keys(c).sort())console.log(c[k],k,ex[k].join(' '));
// basalt cells the lava would make by itself: above soul soil, beside blue ice, beside a lava source
let self=0;for(const[p,s]of m)if(s.startsWith('basalt')){const q=p.split(',').map(Number),at=d=>m.get(q.map((v,i)=>v+D[d][i]).join())??'';if(at('down')==='soul_soil'&&Object.keys(D).some(d=>d!=='down'&&at(d)==='blue_ice')&&['north','south','east','west','up'].some(d=>at(d).startsWith('lava')))self++}console.log(self,'basalt cells the lava makes by itself');
