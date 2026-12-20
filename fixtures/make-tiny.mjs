// node make-tiny.mjs <out.nbt> <dataVersion> : compact fixture with axis, facing, support-dependent and two-part blocks
import { gzipSync } from 'node:zlib'; import { writeFileSync } from 'node:fs'; import { writeNbt, tag as T } from '../../bedrock-litematica/tool/nbt.mjs';
const B = [[0,0,0,'stone'],[1,0,0,'stone'],[2,0,0,'stone'],[0,0,2,'oak_log',{axis:'x'}],[1,1,0,'oak_stairs',{facing:'east',half:'bottom',shape:'straight',waterlogged:'false'}],
 [2,1,0,'torch'],[2,0,2,'oak_door',{facing:'south',half:'lower',hinge:'left',open:'false',powered:'false'}],[2,1,2,'oak_door',{facing:'south',half:'upper',hinge:'left',open:'false',powered:'false'}]];
const pal=[],key=new Map(); const blocks=B.map(([x,y,z,n,p])=>{const k=n+JSON.stringify(p??0); if(!key.has(k)){key.set(k,pal.length); const e={Name:T.string('minecraft:'+n)}; if(p) e.Properties=T.compound(Object.fromEntries(Object.entries(p).map(([a,b])=>[a,T.string(b)]))); pal.push(e);} return {pos:T.list(3,[x,y,z]),state:T.int(key.get(k))};});
writeFileSync(process.argv[2], gzipSync(writeNbt(T.compound({DataVersion:T.int(+process.argv[3]),size:T.list(3,[3,2,3]),palette:T.list(10,pal),blocks:T.list(10,blocks),entities:T.list(10,[])}))));
