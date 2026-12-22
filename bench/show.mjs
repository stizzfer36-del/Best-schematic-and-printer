// node show.mjs <decisions.jsonl> <run index, negative from the end> <from> <to> [max] [all]
import fs from 'fs'; const [,,f,i,a,b,n=60,all]=process.argv; let runs=[],cur=null,last=1e9;
for(const s of fs.readFileSync(f,'utf8').split('\n')){const m=s.match(/"tick":(\d+)/);if(!m)continue;const t=+m[1];if(t<last-200){cur=[];runs.push(cur)}last=t;cur.push([t,s])}
const skip=/"do":"(sprint|walk|strafe|brake|jump|dig|place|recipe book|backpack|break on the way)"/;
let c=0,prev='';for(const [t,s] of runs.at(+i)){if(t<+a||t>+b||(!all&&(!/"do"/.test(s)||skip.test(s)))||c>=+n)continue;const o=JSON.parse(s);const x=o.do?`${o.do} | ${String(o.why).slice(0,200)} @ ${o.at}`:s.slice(0,230);if(x===prev)continue;prev=x;c++;console.log(t,x)}
