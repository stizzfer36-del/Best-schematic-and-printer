// What each climb was for: every pillar, what was placed from up there, and the digging after. usage: node logs/climbs.mjs <folder with decisions.jsonl and placements.jsonl>
import fs from 'node:fs';const d=process.argv[2];const rd=f=>fs.readFileSync(d+'/'+f,'utf8').trim().split('\n').flatMap(x=>{try{return [JSON.parse(x)]}catch{return []}});
const L=rd('decisions.jsonl'),P=rd('placements.jsonl');const s=L.findLastIndex(o=>o.seed!==undefined);const t0=(L[Math.max(s,0)]||{}).t||0;const ev=[];
for(const o of L.slice(Math.max(s,0)))if(/pillar|dig|stair|jump|way up|bridge/.test(o.do||o.check||'')||/scaffold|way up/.test(o.check||''))ev.push([o.t,(o.do?o.do+': '+o.why:o.check+' '+o.block+': '+o.what)+' @'+(o.at||'')]);
for(const p of P)if(p.t>=t0&&!p.failure)ev.push([p.t,'   + '+p.intended.replace(/Block\{minecraft:(\w+)\}.*/,'$1')+' '+p.pos+' from '+p.stance+(p.y%1?'':' y'+p.y)]);
ev.sort((a,b)=>a[0]-b[0]);for(const e of ev)console.log(((e[0]-t0)/1000).toFixed(1).padStart(6),e[1].slice(0,140));
