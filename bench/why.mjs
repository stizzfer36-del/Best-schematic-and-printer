import fs from 'fs';const L=fs.readFileSync(process.argv[2]+'/placements.jsonl','utf8').trim().split('\n').map(JSON.parse);
let w=[[]];for(let i=0;i<L.length;i++){if(i&&(L[i].t<L[i-1].t||L[i].t-L[i-1].t>30000))w.push([]);w[w.length-1].push(L[i])}
const nd=d=>((d%360)+540)%360-180;const P=s=>s.split(',').map(Number);const kind=b=>b.intended.replace(/Block\{minecraft:|\}.*|\[.*/g,'');const tot={};
for(const g of w){if(g.length<100)continue;const done=new Set();
 for(let i=0;i<g.length-1;i++){done.add(g[i].pos);const a=g[i],b=g[i+1];if(Math.hypot(a.x-b.x,a.z-b.z)>=.6)continue;const t=Math.abs(nd(b.yaw-a.yaw));if(t<=60)continue;
  let alt=[];for(let k=i+2;k<g.length&&Math.hypot(g[k].x-b.x,g[k].z-b.z)<.6;k++){const c=g[k],d=Math.abs(nd(c.yaw-a.yaw));if(d>t-30)continue;const [x,y,z]=P(c.pos),bel=[x,y-1,z].join(', ');const later=g.slice(i+1,k).map(q=>q.pos);const side=[[1,0],[-1,0],[0,1],[0,-1]].map(([u,v])=>[x+u,y,z+v].join(', '));
   let r=later.includes(bel)?'below missing':!side.some(s=>done.has(s))?'nothing beside it':kind(c)!==kind(a)&&kind(b)===kind(a)?'other kind':P(c.pos)[1]>P(b.pos)[1]?'higher':'free, not taken';alt.push(c.pos+' '+r);tot[r]=(tot[r]||0);}
  const r=alt.length?(alt.find(x=>/free|kind|higher/.test(x))||alt[0]).replace(/^[-\d, ]+/,''):'none nearer';tot[r]=(tot[r]||0)+1;tot['deg '+r]=(tot['deg '+r]||0)+(t|0);
  if(process.argv[3])console.log(Math.round(t),a.pos,kind(a),'->',b.pos,kind(b),'| instead:',alt.slice(0,3).join(' ; '));}}
console.log(tot);
