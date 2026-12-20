// node logs/round2/census.mjs <file.litematic> [tsv out]: own reader, independent of the mod. Counts per type and per state, contents, entities.
import fs from 'node:fs';import * as N from 'file:///C:/Users/levi/Documents/Default%20Project/blueprint-mod/bedrock/tool/nbt.mjs';
const R=N.plain(N.readNbt(N.gunzipMaybe(fs.readFileSync(process.argv[2]))).root);
let tsv='';const lo={},low=(g,k)=>g.Position[k]+(g.Size[k]<0?g.Size[k]+1:0);for(const k of 'xyz')lo[k]=Math.min(...Object.values(R.Regions).map(g=>low(g,k)));console.log('FILE',process.argv[2].split('/').pop(),'data version',R.MinecraftDataVersion,'version',R.Version);
for(const [name,g] of Object.entries(R.Regions)){const S=['x','y','z'].map(k=>Math.abs(g.Size[k])),pal=g.BlockStatePalette.map(p=>p.Name.replace('minecraft:','')+(p.Properties?'['+Object.entries(p.Properties).map(([k,v])=>k+'='+v).sort().join()+']':''));
const bits=Math.max(2,Math.ceil(Math.log2(pal.length))),L=[...g.BlockStates].map(v=>BigInt.asUintN(64,BigInt(v))),n=S[0]*S[1]*S[2],c={},types={};
for(let i=0;i<n;i++){const b=i*bits,w=Math.floor(b/64),s=b%64;let v=L[w]>>BigInt(s);if(s+bits>64)v|=L[w+1]<<BigInt(64-s);const p=pal[Number(v&((1n<<BigInt(bits))-1n))];c[p]=(c[p]??0)+1;if(p!=='air')tsv+=[i%S[0]+low(g,'x')-lo.x,Math.floor(i/(S[0]*S[2]))+low(g,'y')-lo.y,Math.floor(i/S[0])%S[2]+low(g,'z')-lo.z,p].join('\t')+'\n';const t=p.replace(/\[.*/,'');types[t]=(types[t]??0)+1}
console.log('REGION',name,'size',S.join('x'),'pos',JSON.stringify(g.Position),'contents',g.TileEntities?.length??0,'entities',(g.Entities??[]).map(e=>e.id).reduce((a,x)=>(a[x]=(a[x]??0)+1,a),{}));
console.log('non-air',n-(types.air??0),JSON.stringify(Object.fromEntries(Object.entries(types).filter(([k])=>k!=='air').sort((a,b)=>b[1]-a[1]))));
const odd=Object.entries(c).filter(([k])=>/extended=true|piston_head|moving|tnt|lava|water\b|waterlogged=true|ice|portal|fire|bed|scaff|observer|trapdoor|rail/.test(k)).sort((a,b)=>b[1]-a[1]);console.log('watch:',odd.slice(0,45).map(([k,v])=>v+' '+k).join(' | '))}
if(process.argv[3])fs.writeFileSync(process.argv[3],tsv);
