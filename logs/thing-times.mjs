// What took how long: one line per thing, climb and failure. usage: node logs/thing-times.mjs <folder with decisions.jsonl>
import fs from 'node:fs';const L=fs.readFileSync(process.argv[2]+'/decisions.jsonl','utf8').trim().split('\n').map(x=>JSON.parse(x)),t0=L[0].t;
for(const o of L){const s=((o.t-t0)/1000).toFixed(1).padStart(6);if(o.do==='thing'||o.do==='pillar'||o.do==='bridge'||o.check==='way up'||o.do==='jump and place')console.log(s,o.do??o.check,o.why??o.what,o.at??o.block);if(o.failed)console.log(s,'FAILED STEP',o.failed,'stuck at',o.stuck)}
console.log(((L.at(-1).t-t0)/1000).toFixed(1).padStart(6),'end',L.at(-1).do??'');
