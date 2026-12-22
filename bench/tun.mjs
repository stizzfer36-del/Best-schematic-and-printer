// node tun.mjs <decisions> <run> <from> <to>: how the ticks of a tunnel are spent
import fs from 'fs';const [,,f,i,a,b]=process.argv;let runs=[],cur=null,last=1e9;for(const s of fs.readFileSync(f,'utf8').split('\n')){const m=s.match(/"tick":(\d+)/);if(!m)continue;const t=+m[1];if(t<last-200){cur=[];runs.push(cur)}last=t;cur.push([t,s])}
const r=runs.at(+i).filter(([t])=>t>=+a&&t<=+b);const br=r.filter(([,s])=>s.includes('"broke"')).map(([t,s])=>({t,...JSON.parse(s)}));const c={};br.forEach(x=>c[x.id]=(c[x.id]||0)+1);
const cells=new Set(br.map(x=>x.broke));console.log('ticks',b-a,'broken',br.length,'different cells',cells.size,'ticks/block',((b-a)/br.length).toFixed(1));console.log(Object.entries(c).sort((x,y)=>y[1]-x[1]).slice(0,10).map(x=>x.join(' ')).join(', '));
const feet=new Set(br.map(x=>[Math.floor(x.x),Math.floor(x.y),Math.floor(x.z)].join()));console.log('places stood while digging',feet.size);
const gap={};let prev=null;for(const x of br){if(prev){const g=Math.min(200,Math.round((x.t-prev.t)/10)*10);gap[g]=(gap[g]||0)+1}prev=x}console.log('gaps between blocks',Object.entries(gap).map(x=>x.join(':')).join(' '));
let big=[];prev=null;for(const x of br){if(prev&&x.t-prev.t>90)big.push([prev.t,x.t]);prev=x}console.log('longer than 90:',big.length,big.slice(0,12).map(x=>x.join('-')).join(' '),'sum',big.reduce((s,x)=>s+x[1]-x[0],0));
