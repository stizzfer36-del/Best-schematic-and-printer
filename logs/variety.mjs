// Repeated trips between two places: how many different ways, jump spots, and what it costs. usage: node logs/variety.mjs <run folder of --test trips>
import fs from 'node:fs';const R=process.argv[2].replace(/[\/\\]+$/,'')+'/';let base=null;const seen={};
for(const d of fs.readdirSync(R).filter(x=>x.includes('-trips-')).sort()){
 const L=fs.readFileSync(R+d+'/decisions.jsonl','utf8').trim().split('\n').map(x=>JSON.parse(x)),c=L.filter(o=>o.choice==='route'),t=L.filter(o=>o.trip),w=L.filter(o=>o.walked!==undefined);
 const ways=new Set(c.map(o=>o.corners)),jumps=new Set(c.flatMap(o=>o.jumps.match(/-?\d+, -?\d+, -?\d+/g)??[])),cnt={};for(const o of c)cnt[o.corners]=(cnt[o.corners]??0)+1;
 const s=t.map(o=>o.ticks/20),avg=s.reduce((a,b)=>a+b,0)/s.length,best=c.map(o=>o.seconds[0]),took=c.map(o=>o.seconds[o.taken]),sig=JSON.stringify(c.map(o=>o.corners));
 // against always-best: the same direction is compared with the same direction
 const dir=k=>s.filter((_,i)=>i%2===k),mean=v=>v.reduce((a,b)=>a+b,0)/v.length;const extra=base&&s.map((x,i)=>x/mean(base.filter((_,j)=>j%2===i%2))*100-100);base??=s;
 console.log(d,`| ${t.filter(o=>o.ok).length}/${t.length} arrived, ${L.filter(o=>o.failed).length} failed steps | ${ways.size} different ways (most used ${Math.max(...Object.values(cnt))} times), ${jumps.size} jump spots | ${avg.toFixed(2)} s a trip`,extra?`, extra against always-best: average ${mean(extra).toFixed(1)}%, worst ${Math.max(...extra).toFixed(1)}%`:'',`| expected extra ${(mean(took.map((x,i)=>x/best[i]*100-100))).toFixed(1)}%, walked/expected ${mean(w.map(o=>o.walked/o.expected)).toFixed(2)}`,seen[d.replace(/^\d+-/,'')]!==undefined?`| same choices as the run before with this seed: ${seen[d.replace(/^\d+-/,'')]===sig}`:'');seen[d.replace(/^\d+-/,'')]=sig}
