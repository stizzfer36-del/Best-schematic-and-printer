// node stands.mjs <run dir> <world index>: each place it stood at: tick, where, how long the way there took, what was set from there
import fs from 'fs';const [,,dir,wi]=process.argv;const T=fs.readFileSync(`${dir}/trace-${+wi+1}.tsv`,'utf8').trim().split('\n').slice(1).map(x=>x.split('\t'));
let st=[],cur=null,lastPlaced=0;const D=fs.readFileSync(dir+'/decisions.jsonl','utf8').trim().split('\n');
for(let i=1;i<T.length;i++){const a=T[i-1],b=T[i];const go=Math.hypot(b[1]-a[1],b[3]-a[3])>.05;const n=Math.max(0,b[11]-a[11]);
 if(!cur||Math.hypot(b[1]-cur.x,b[3]-cur.z)>1.0||Math.abs(b[2]-cur.y)>1.3){cur={from:+b[0],x:+b[1],y:+b[2],z:+b[3],n:0,still:0,what:{}};st.push(cur)}cur.to=+b[0];cur.n+=n;if(!go)cur.still++;const d=(b[13]||'').slice(0,46);cur.what[d]=(cur.what[d]||0)+1;}
let move=0;for(const s of st){if(s.n===0&&s.still<4){move+=s.to-s.from+1;continue}console.log(`${String(s.from).padStart(5)}-${String(s.to).padEnd(5)} way ${String(move).padStart(3)}  at ${s.x.toFixed(1)} ${s.y.toFixed(0)} ${s.z.toFixed(1)}  blocks ${String(s.n).padStart(2)} in ${s.to-s.from+1}  ${Object.entries(s.what).sort((a,b)=>b[1]-a[1]).slice(0,3).map(x=>x[0]+' x'+x[1]).join(' | ')}`);move=0}
