// node fixtures/cut.mjs <name> x0,y0,z0,x1,y1,z1 <out>   cuts a box out of fixtures/<name>-expected.tsv and writes <out>.litematic and <out>-expected.tsv
// node fixtures/cut.mjs --list <file.tsv> <out>          the same for a hand-written list "x y z state"
import { gzipSync } from 'node:zlib'; import { readFileSync, writeFileSync } from 'node:fs'; import { fileURLToPath } from 'node:url';
import { writeNbt, tag as T } from 'file:///C:/Users/levi/Documents/Default%20Project/bedrock-litematica/tool/nbt.mjs';
const DIR = fileURLToPath(new URL('.', import.meta.url)), [a, b, out] = process.argv.slice(2); let cells;
const rows = f => readFileSync(f, 'utf8').split(/\r?\n/).filter(l => l && !l.startsWith('#')).map(l => l.split(/[\t ]+/)).map(([x, y, z, s]) => [+x, +y, +z, s]);
if (a === '--list') cells = rows(b); else { const [x0, y0, z0, x1, y1, z1] = b.split(',').map(Number); cells = rows(DIR + a + '-expected.tsv').filter(([x, y, z]) => x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1); }
const lo = [0, 1, 2].map(i => cells.reduce((m, c) => Math.min(m, c[i]), 1e9)), hi = [0, 1, 2].map(i => cells.reduce((m, c) => Math.max(m, c[i]), -1e9)), S = lo.map((n, i) => hi[i] - n + 1);
cells = cells.map(([x, y, z, s]) => [x - lo[0], y - lo[1], z - lo[2], s]); const pal = ['air'], ix = new Map([['air', 0]]), grid = new Array(S[0] * S[1] * S[2]).fill(0);
for (const [x, y, z, s] of cells) { if (!ix.has(s)) { ix.set(s, pal.length); pal.push(s); } grid[(y * S[2] + z) * S[0] + x] = ix.get(s); }
const bits = Math.max(2, Math.ceil(Math.log2(pal.length))), longs = new Array(Math.ceil(grid.length * bits / 64)).fill(0n);
grid.forEach((i, k) => { const at = k * bits, w = Math.floor(at / 64), s = BigInt(at % 64); longs[w] |= BigInt(i) << s; if (at % 64 + bits > 64) longs[w + 1] |= BigInt(i) >> (64n - s); });
const v = q => T.compound({ x: T.int(q[0]), y: T.int(q[1]), z: T.int(q[2]) }), entry = s => { const m = /^([^\[]*)(?:\[(.*)\])?$/.exec(s), e = { Name: T.string('minecraft:' + m[1]) }; if (m[2]) e.Properties = T.compound(Object.fromEntries(m[2].split(',').map(p => p.split('=')).map(([k, w]) => [k, T.string(w)]))); return e; };
writeFileSync(DIR + out + '.litematic', gzipSync(writeNbt(T.compound({ MinecraftDataVersion: T.int(4189), Version: T.int(7), Metadata: T.compound({ Name: T.string(out), RegionCount: T.int(1), EnclosingSize: v(S) }),
  Regions: T.compound({ Main: T.compound({ Position: v([0, 0, 0]), Size: v(S), BlockStatePalette: T.list(10, pal.map(entry)), BlockStates: T.longs(longs.map(n => BigInt.asIntN(64, n & 0xffffffffffffffffn))), Entities: T.list(10, []), TileEntities: T.list(10, []) }) }) }), false, '')));
writeFileSync(DIR + out + '-expected.tsv', cells.map(c => c.join('\t')).join('\n') + '\n'); console.log(out, cells.length, 'blocks', S.join('x'), 'cut from', lo.join());
