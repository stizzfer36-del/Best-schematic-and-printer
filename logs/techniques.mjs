// How often each way of moving and placing was really used, with one time in the film and one log line for each.
// usage: node logs/techniques.mjs runs/<run> [tsv out]   Counts only what the logs hold; "0" means never seen in this run.
import fs from 'node:fs';const R=process.argv[2].replace(/\/$/,'')+'/',rd=f=>fs.existsSync(R+f)?fs.readFileSync(R+f,'utf8').trim().split('\n').filter(Boolean):[];
const D=rd('decisions.jsonl').map(JSON.parse),P=rd('placements.jsonl').map(JSON.parse),log=rd('client.log'),wrap=a=>((a+180)%360+360)%360-180;
const T=rd('ticks.tsv').map(l=>{const c=l.split('\t');return{n:+c[0],x:+c[1],y:+c[2],z:+c[3],yaw:+c[4],pitch:+c[5],g:+c[6],menu:+c[7],k:c[8]??'',t:+c[9],slot:+c[10],pic:+c[11]}});
for(let i=1;i<T.length;i++){const a=T[i-1],b=T[i];b.v=Math.hypot(b.x-a.x,b.z-a.z);if(b.v>3)b.v=0;b.turn=Math.hypot(wrap(b.yaw-a.yaw),b.pitch-a.pitch)}if(T[0])T[0].v=T[0].turn=0;
// the film holds one picture every so many ticks; "pic" counts pictures taken, so a dropped one does not shift the time
const last=T.at(-1),every=last?.pic?Math.max(1,Math.round(T.length/last.pic)):0,film=last?.pic>0;
const at=t=>{let lo=0,hi=T.length-1;while(lo<hi){const m=lo+hi>>1;T[m].t<t?lo=m+1:hi=m}return T[lo]};
const clock=k=>{if(!k)return'-';const s=film?(k.pic-1)*every/20:k.n/20;return String(Math.floor(s/60)).padStart(2,'0')+':'+(s%60).toFixed(1).padStart(4,'0')+' (tick '+k.n+')'};
const out=[];const add=(name,count,ev,line)=>out.push([name,count,ev?clock(typeof ev.k==='object'?ev.k:ev):'-',line??'-']);const mid=a=>a[a.length>>1];
const fromD=(name,l,extra='')=>{const e=mid(l);add(name,l.length+(extra?'; '+extra:''),e&&T.length&&{k:at(e.t)},e&&JSON.stringify(e))};
const brief=p=>JSON.stringify(Object.fromEntries(['pos','observed','clicked','face','stance','walkingBlocksPerS','cameraDegPerS','slotSwapSameTick','crouched','inAir','rimClosed'].filter(k=>k in p).map(k=>[k,k==='observed'?String(p[k]).slice(6,60):p[k]])));
const fromP=(name,l,extra='')=>{const e=mid(l);add(name,l.length+(extra?'; '+extra:''),e&&T.length&&{k:at(e.t)},e&&brief(e))};
const fromT=(name,l,extra='')=>{const e=mid(l);add(name,(l.length/20).toFixed(0)+' s'+(extra?'; '+extra:''),e,e&&`ticks.tsv ${e.n}: keys ${e.k||'none'}, ${(e.v*20).toFixed(1)} blocks/s, camera ${(e.turn*20).toFixed(0)} deg/s`)};
const doing=(...w)=>D.filter(d=>w.includes(d.do)),check=w=>D.filter(d=>d.check===w),ok=P.filter(p=>!p.failure),pours=ok.filter(p=>'rimClosed'in p),blocks=ok.filter(p=>!('rimClosed'in p));
const total=Math.max(1,blocks.length),pc=n=>Math.round(100*n/total)+'%';
fromD('walking short steps',doing('walk'));
fromD('sprinting clear corridors',doing('sprint'),(T.filter(k=>k.g&&k.v>.24).length/20).toFixed(0)+' s at sprint speed on the ground');
{const j=doing('sprint and jump');let air=0;for(let i=1;i<T.length;i++)if(T[i-1].g&&!T[i].g&&T[i].k.includes('J')&&T[i].k.includes('C'))air++;fromD('sprint-jumping on long stretches',j,air+' take-offs with sprint and jump down')}
{const c=doing('crouch');const by={};c.forEach(x=>{const k=/edge/.test(x.why)?'at an edge':'to see lower or because the block opens';by[k]=(by[k]??0)+1});fromD('crouching at edges',c.filter(x=>/edge/.test(x.why)));const o=blocks.filter(p=>p.crouched&&/hopper|chest|lever|repeater|comparator|dispenser|note_block|crafting|furnace|door|bed|barrel/.test(p.observed+p.intended));fromD('crouching to see lower, or at blocks that open',c.filter(x=>!/edge/.test(x.why)),blocks.filter(p=>p.crouched).length+' crouched clicks in all');}
fromP('standing for buckets',pours.filter(p=>!p.crouched),pours.filter(p=>p.crouched).length+' poured crouched');
fromT('looking while moving',T.filter(k=>k.v>.08&&k.turn>1),'of '+(T.filter(k=>k.v>.08).length/20).toFixed(0)+' s moving');
{const m=blocks.filter(p=>p.walkingBlocksPerS>.5);fromP('placing while moving',m,pc(m.length)+' of the block clicks, fastest '+Math.max(0,...m.map(p=>p.walkingBlocksPerS))+' blocks/s')}
fromD('jumping and placing',doing('jump and place'),blocks.filter(p=>p.inAir).length+' blocks clicked in the air');
{const g=[];for(const p of ok){const l=g.at(-1);if(l&&l[0].stance===p.stance)l.push(p);else g.push([p])}g.sort((a,b)=>b.length-a.length);const e=g[0];add('many blocks from one spot',g.length+' spots, '+(ok.length/Math.max(1,g.length)).toFixed(1)+' clicks each, most '+(e?.length??0)+'; '+g.filter(x=>x.length>=5).length+' spots with 5 or more',e&&T.length&&{k:at(e[0].t)},e&&`${e.length} clicks at ${e[0].stance}, first ${e[0].pos}, last ${e.at(-1).pos}`)}
{const f=d=>blocks.filter(p=>d.includes(p.face));const s=f(['north','south','east','west']),u=f(['down']);fromP('clicking side faces',s,pc(s.length)+' of the block clicks');fromP('clicking undersides',u);fromP('(clicking tops)',f(['up']))}
{const s=ok.filter(p=>p.slotSwapSameTick),m=s.filter(p=>p.walkingBlocksPerS>.5);fromP('hotbar swap in the click tick',s);fromP('hotbar swap while travelling',m);}
{let held=0,e=null,run=0,eat=D.filter(d=>d.do==='eat').map(d=>at(d.t).n);for(const k of T){if(k.k.includes('U'))run++;else{if(run>=4&&!eat.some(n=>k.n>=n&&k.n-n<1500)){held++;e=k}run=0}}add('held right-click (not in the mod)',held,e,e&&`use key down for 4 ticks or more`);fromP('separate clicks',ok)}
fromD('sneak-bridging',doing('bridge'));fromD('pillaring',doing('pillar'));
{const w=check('way up');fromD('reusing a way up',w.filter(x=>!x.what.startsWith('builds')),w.filter(x=>x.what.startsWith('builds')).length+' stairs built');let up=[],y0=T[0]?.y,low=T[0];for(const k of T){if(!k.g)continue;if(k.y<y0+.6)low=k;else if(low&&k.y>y0+1.9){up.push(k);low=null}}add('climbs from the ground to 2 or higher',up.length,mid(up),mid(up)&&`at y ${mid(up).y} near ${mid(up).x} ${mid(up).z}`)}
{const l=check('looked ahead');const n=l.map(x=>+x.what.split(' ')[0]);fromD('looking ahead: spot chosen by the work around it',l,'on average '+(n.reduce((a,b)=>a+b,0)/Math.max(1,n.length)).toFixed(1)+' missing blocks near the spot')}
fromD('checking the rim before water',check('rim open'),pours.filter(p=>p.rimClosed).length+' of '+pours.length+' pours with a closed rim');
fromD('keeping an exit open',check('exit kept'),log.filter(l=>/shut in/.test(l)).length+' times shut in');
fromD('braking before a stop',doing('brake'));
{const q=rd('frames.tsv').map(l=>l.split('\t').map(Number));let v=[],big=0;for(let i=1;i<q.length;i++){const dt=q[i][0]-q[i-1][0],m=Math.hypot(wrap(q[i][1]-q[i-1][1]),q[i][2]-q[i-1][2]);if(dt>0&&dt<200&&m>.05){v.push(m/dt*1000);if(m>20)big++}}v.sort((a,b)=>a-b);const e=mid(T.filter(k=>k.turn>10));add('smooth camera turns',q.length?`${q.length} frames, median ${v[v.length>>1]?.toFixed(0)} deg/s, 99% under ${v[Math.floor(v.length*.99)]?.toFixed(0)}, ${big} frames turned over 20 deg`:'no frames recorded',e,e&&`ticks.tsv ${e.n}: ${e.turn.toFixed(1)} deg in this tick`)}
console.log(R,ok.length,'clicks that worked,',P.length-ok.length,'failed;',(T.length/20).toFixed(0),'s recorded; film',film?last.pic+' pictures, one every '+every+' ticks':'none');
for(const o of out)console.log(`${o[0]} | ${o[1]} | ${o[2]} | ${o[3].slice(0,260)}`);if(process.argv[3])fs.writeFileSync(process.argv[3],out.map(o=>o.join('\t')).join('\n')+'\n');
