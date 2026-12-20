// One picture out of a film, by game tick as techniques.mjs prints it. usage: node logs/frame.mjs runs/<run> <tick> <out.jpg>
import fs from 'node:fs';const [R,tick,out]=process.argv.slice(2),T=fs.readFileSync(R+'/ticks.tsv','utf8').trim().split('\n').map(l=>l.split('\t'));const pic=+T[+tick][11]||Math.floor(+tick/4)+1;
const f=fs.openSync(R+'/film.avi','r'),size=fs.fstatSync(f).size,b=Buffer.alloc(24);fs.readSync(f,b,0,24,0);let at=224,h=Buffer.alloc(8),n=0;
while(at<size){fs.readSync(f,h,0,8,at);const len=h.readUInt32LE(4);if(h.toString('latin1',0,4)!=='00dc')break;if(++n===pic){const j=Buffer.alloc(len);fs.readSync(f,j,0,len,at+8);fs.writeFileSync(out,j);console.log('picture',n,'->',out);break}at+=8+len+(len&1)}
