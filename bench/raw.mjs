import fs from 'fs';const [f,w,a,b,skip,n]=process.argv.slice(2);const L=fs.readFileSync(f,"utf8").trim().split("\n").map(x=>{try{return JSON.parse(x)}catch{return null}}).filter(Boolean);
let prev=0,W=[[]];for(const o of L){if(o.tick==null)continue;if(o.tick<prev-500)W.push([]);prev=o.tick;W[W.length-1].push(o)}
const re=skip?new RegExp(skip):null;let c=0;for(const o of W[w<0?W.length+ +w:w]){if(o.tick<+a||o.tick>+b)continue;const s=JSON.stringify(o);if(re&&re.test(s))continue;delete o.t;console.log(JSON.stringify(o).slice(0,300));if(++c>=(+n||80))break}
