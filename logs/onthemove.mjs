// How the feet moved at each click: keys held in the tick of the click. usage: node logs/onthemove.mjs <folder with ticks.tsv, placements.jsonl>...
// back: the S key (backing up), side: A or D without W or S, ahead: W. held: the use key was already down in the tick before.
import fs from 'node:fs';
for(const d0 of process.argv.slice(2)){const d=d0.replace(/[\/\\]+$/,'')+'/';if(!fs.existsSync(d+'ticks.tsv')||!fs.existsSync(d+'placements.jsonl'))continue;
 const T=fs.readFileSync(d+'ticks.tsv','utf8').trim().split('\n').map(l=>l.split('\t')),ms=T.map(x=>+x[9]);const P=fs.readFileSync(d+'placements.jsonl','utf8').trim().split('\n').map(JSON.parse).filter(p=>!p.failure&&p.input==='use');
 const n={back:0,side:0,ahead:0,still:0,crouched:0,held:0,platform:0};let near=0;
 for(const p of P){const at=[p.x,p.y,p.z];let b=-1,bd=1e9;for(let i=0;i<T.length;i++){if(Math.abs(ms[i]-p.t)>3000)continue;const e=Math.hypot(T[i][1]-at[0],T[i][2]-at[1],T[i][3]-at[2])*1000+Math.abs(ms[i]-p.t)/1000;if(e<bd){bd=e;b=i}}
  if(b<0)continue;near++;const k=T[b][8]??'',v=p.walkingBlocksPerS??0;if(v<.3)n.still++;else if(k.includes('B'))n.back++;else if(k.includes('F'))n.ahead++;else if(/[LR]/.test(k))n.side++;else n.still++;if(p.crouched)n.crouched++;if((T[b-1]?.[8]??'').includes('U')&&k.includes('U'))n.held++}
 console.log(d.split('/').slice(-2,-1)[0].padEnd(26),`${P.length} clicks: ${n.side} while strafing, ${n.back} backing up, ${n.ahead} going ahead, ${n.still} standing (or sliding out), ${n.crouched} crouched, ${n.held} with the button held`)}
