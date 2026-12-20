// node fixtures/make-living.mjs : one small fixture per living-things skill (skill-<name>.nbt) and fixtures/living.json, which says how each is fed after the Printer is done and what is measured.
// Same form as skills.json: "feed" is commands, ticks to wait and checks, {x,y,z} a place in the fixture. skill-<name>-expected.tsv is for logs/designs.sh, which runs a placed copy without a client.
import { gzipSync } from 'node:zlib';
import { writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { writeNbt, tag as T } from 'file:///C:/Users/levi/Documents/Default%20Project/bedrock-litematica/tool/nbt.mjs';
const DIR = fileURLToPath(new URL('.', import.meta.url)), rows = [];
function skill(name, feed, make, more = {}) {
  const m = new Map(), s = (x, y, z, t) => m.set([x, y, z].join(), [x, y, z, t]), box = (x0, y0, z0, x1, y1, z1, t) => { for (let y = y0; y <= y1; y++) for (let x = x0; x <= x1; x++) for (let z = z0; z <= z1; z++) if (!m.has([x, y, z].join())) s(x, y, z, t); };
  make(s, box); const pal = [], id = t => { let i = pal.indexOf(t); if (i < 0) i = pal.push(t) - 1; return i; }, L = [...m.values()], size = [0, 1, 2].map(i => 1 + Math.max(...L.map(b => b[i])));
  const blocks = L.map(([x, y, z, t]) => ({ pos: T.list(3, [x, y, z]), state: T.int(id(t)) }));
  const palette = pal.map(t => { const [n, p] = t.replace(']', '').split('['); const o = { Name: T.string('minecraft:' + n) }; if (p) o.Properties = T.compound(Object.fromEntries(p.split(',').map(q => q.split('=')).map(([k, v]) => [k, T.string(v)]))); return o; });
  writeFileSync(DIR + `skill-${name}.nbt`, gzipSync(writeNbt(T.compound({ DataVersion: T.int(4671), size: T.list(3, size), palette: T.list(10, palette), blocks: T.list(10, blocks), entities: T.list(10, []) }), false, "")));
  writeFileSync(DIR + `skill-${name}-expected.tsv`, L.map(b => b.join('\t')).join('\n') + '\n'); rows.push({ name, feed, ...more }); console.log(name.padEnd(14), L.length, size.join('x'));
}
const GROW = 'gamerule random_tick_speed 1000', STOP = 'gamerule random_tick_speed 0', is = (p, s) => ({ block: p, is: s, ...(s.includes('age=') ? { exact: true } : {}) }), inside = (p, i, min, max) => ({ in: p, item: i, min, ...(max === undefined ? {} : { max }) }), mobs = (entity, box, min, max) => ({ entity, box, min, ...(max === undefined ? {} : { max }) }), drops = (item, box, min) => ({ entity: 'item', item, box, min });
const pit = (s, x, z, chest, side) => { s(x, 0, z, `hopper[enabled=true,facing=${side}]`); s(x, 1, z, 'campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]'); if (chest) s(...chest, 'chest[facing=north,type=single,waterlogged=false]'); };
// Farmland with a water channel, four crops.
skill('crops', [GROW, 1500, STOP, ...[0, 1, 2].map(x => is([x, 1, 0], 'wheat[age=7]')), ...[3, 4, 5, 6].map(x => is([x, 1, 0], 'carrots[age=7]')), ...[0, 1, 2, 3].map(x => is([x, 1, 2], 'potatoes[age=7]')), ...[4, 5, 6].map(x => is([x, 1, 2], 'beetroots[age=3]')), is([0, 0, 0], 'farmland[moisture=7]'), is([6, 0, 2], 'farmland[moisture=7]')], s => {
  for (let x = 0; x < 7; x++) for (let z = 0; z < 3; z++) s(x, 0, z, z === 1 && x > 0 && x < 6 ? 'water[level=0]' : 'farmland[moisture=0]');
  for (let x = 0; x < 7; x++) { s(x, 1, 0, x < 3 ? 'wheat[age=0]' : 'carrots[age=0]'); s(x, 1, 2, x < 4 ? 'potatoes[age=0]' : 'beetroots[age=0]'); }
});
// The observer sees the third piece of cane, the piston breaks the second, the hopper takes what falls.
skill('cane', [GROW, 1500, STOP, inside([2, 0, 0], 'sugar_cane', 2), is([2, 1, 2], 'sugar_cane')], (s, box) => {
  s(2, 0, 0, 'chest[facing=north,type=single,waterlogged=false]'); s(2, 0, 1, 'hopper[enabled=true,facing=north]'); s(2, 0, 2, 'dirt'); s(1, 0, 2, 'water[level=0]'); s(2, 1, 2, 'sugar_cane[age=0]');
  for (const [x, z] of [[0, 2], [1, 1], [1, 3], [3, 1], [3, 2], [2, 3], [2, 4]]) s(x, 0, z, 'stone'); s(2, 1, 3, 'stone'); s(2, 1, 4, 'stone'); s(2, 2, 4, 'stone'); s(2, 3, 4, 'redstone_wire[east=none,north=side,south=side,west=none,power=0]');
  s(2, 2, 3, 'piston[extended=false,facing=north]'); s(2, 3, 3, 'observer[facing=north,powered=false]'); for (let y = 1; y < 4; y++) { for (const [x, z] of [[1, 1], [1, 2], [3, 1], [3, 2], [2, 0]]) s(x, y, z, 'glass'); }
});
skill('stem', [GROW, 1500, STOP, drops('melon_slice', [-4, -1, -4, 9, 4, 8], 3), { watch: 'fruit', min: 1 }], s => {
  for (let x = 0; x < 5; x++) for (let z = 0; z < 4; z++) s(x, 0, z, 'stone'); s(1, 0, 1, 'water[level=0]'); s(1, 0, 2, 'farmland[moisture=0]'); s(2, 0, 2, 'dirt'); s(1, 1, 2, 'melon_stem[age=0]');
  s(2, 1, 3, 'piston[extended=false,facing=north]'); s(3, 1, 2, 'observer[facing=west,powered=false]'); s(4, 1, 2, 'redstone_wire[east=none,north=none,south=side,west=side,power=0]'); s(4, 1, 3, 'redstone_wire[east=none,north=side,south=none,west=side,power=0]'); s(3, 1, 3, 'redstone_wire[east=side,north=none,south=none,west=side,power=0]');
}, { watch: [{ id: 'fruit', block: [2, 1, 2], is: 'melon' }] });
// Each on the only ground or wall it accepts.
skill('plants', [GROW, 1500, STOP, is([0, 1, 0], 'cactus'), is([2, 1, 0], 'nether_wart[age=3]'), is([4, 1, 0], 'sweet_berry_bush[age=3]'), is([6, 1, 0], 'bamboo'), is([6, 3, 0], 'bamboo'), is([8, 1, 1], 'cocoa[age=2,facing=north]'), is([10, 1, 1], 'vine[north=true]')], s => {
  s(0, 0, 0, 'sand'); s(0, 1, 0, 'cactus[age=0]'); s(1, 0, 0, 'stone'); s(2, 0, 0, 'soul_sand'); s(2, 1, 0, 'nether_wart[age=0]'); s(3, 0, 0, 'stone'); s(4, 0, 0, 'dirt'); s(4, 1, 0, 'sweet_berry_bush[age=0]'); s(5, 0, 0, 'stone'); s(6, 0, 0, 'dirt'); s(6, 1, 0, 'bamboo_sapling');
  s(7, 0, 0, 'stone'); s(8, 0, 0, 'jungle_log[axis=y]'); s(8, 1, 0, 'jungle_log[axis=y]'); s(8, 1, 1, 'cocoa[age=0,facing=north]'); s(9, 0, 0, 'stone'); s(10, 0, 0, 'stone'); s(10, 1, 0, 'stone'); s(10, 1, 1, 'vine[east=false,north=true,south=false,up=false,west=false]');
});
skill('trees', [GROW, 600, STOP, is([0, 1, 0], 'oak_log'), is([7, 1, 0], 'birch_log')], s => { for (let x = 0; x < 8; x++) s(x, 0, 0, 'dirt'); s(0, 1, 0, 'oak_sapling[stage=0]'); s(7, 1, 0, 'birch_sapling[stage=0]'); });
skill('animals', ['summon cow {1.5,0,2.5} {InLove:600}', 'summon cow {3.5,0,2.5} {InLove:600}', 400, mobs('cow', [0, 0, 0, 5, 2, 5], 3, 3), mobs('cow', [-12, -1, -12, 17, 5, 17], 3, 3)], s => {
  for (let x = 0; x < 5; x++) for (let z = 0; z < 5; z++) if (x % 4 === 0 || z % 4 === 0) { const e = z % 4 === 0, f = d => ({ east: e && x < 4, west: e && x > 0, south: x % 4 === 0 && z < 4, north: x % 4 === 0 && z > 0 })[d]; s(x, 0, z, x === 2 && z === 0 ? 'oak_fence_gate[facing=north,in_wall=false,open=false,powered=false]' : `oak_fence[${['east', 'north', 'south', 'west'].map(d => d + '=' + f(d)).join()},waterlogged=false]`); }
});
// The comparator sees a full hive and sets off the dispenser, which shears it.
skill('honey', ['item replace block {0,1,0} container.0 with shears', 'setblock {1,1,0} beehive[facing=north,honey_level=5]', 60, drops('honeycomb', [-3, -1, -4, 7, 4, 6], 3), is([1, 1, 0], 'beehive[honey_level=0]')], (s, box) => {
  box(0, 0, 0, 3, 0, 1, 'stone'); s(0, 1, 0, 'dispenser[facing=east,triggered=false]'); s(1, 1, 0, 'beehive[facing=north,honey_level=0]'); s(2, 1, 0, 'comparator[facing=west,mode=compare,powered=false]'); s(3, 1, 0, 'redstone_wire[east=none,north=none,south=side,west=side,power=0]'); s(3, 1, 1, 'redstone_wire[east=none,north=side,south=none,west=side,power=0]'); s(2, 1, 1, 'redstone_wire[east=side,north=side,south=none,west=side,power=0]'); s(1, 1, 1, 'repeater[delay=1,facing=east,locked=false,powered=false]'); s(0, 1, 1, 'stone');
});
const pen = (s, X, Z, high = 1) => { for (let y = 0; y < high; y++) for (let x = 0; x < X; x++) for (let z = 0; z < Z; z++) { const ex = x === 0 || x === X - 1, ez = z === 0 || z === Z - 1; if (ex || ez) s(x, y, z, `oak_fence[east=${ez && x < X - 1},north=${ex && z > 0},south=${ex && z < Z - 1},west=${ez && x > 0},waterlogged=false]`); } };
const bed = (s, x, z) => { s(x, 0, z, 'red_bed[facing=south,occupied=false,part=foot]'); s(x, 0, z + 1, 'red_bed[facing=south,occupied=false,part=head]'); };
const FOOD = 'Inventory:[{id:"minecraft:bread",count:24}]';
skill('villagers', [`summon villager {1.5,0,1.5} {${FOOD}}`, `summon villager {5.5,0,1.5} {${FOOD}}`, 3600, mobs('villager', [0, 0, 0, 7, 2, 6], 3), mobs('villager', [-12, -1, -12, 18, 6, 18], 3)], s => { pen(s, 7, 6, 2); bed(s, 1, 3); bed(s, 3, 3); bed(s, 5, 3); // two high: from a bed they would jump over one
  });
skill('villager-farm', [GROW, 400, 'gamerule random_tick_speed 60', 'summon villager {1.5,1,1.5} {Inventory:[{id:"minecraft:wheat_seeds",count:16}],VillagerData:{profession:"minecraft:farmer",level:2,type:"minecraft:plains"}}', 12000, STOP, { any: [[1, 1], [2, 1], [3, 1], [1, 2], [3, 2], [1, 3], [2, 3]].map(q => ({ watch: 'sown' + q, min: 2 })) }, { watch: 'job', min: 1 }, mobs('villager', [0, 0, 0, 5, 4, 5], 1)], s => {
  for (let x = 0; x < 5; x++) for (let z = 0; z < 5; z++) { const e = x % 4 === 0 || z % 4 === 0; s(x, 0, z, e ? 'stone' : x === 2 && z === 2 ? 'water[level=0]' : 'farmland[moisture=0]'); if (e) { const ez = z % 4 === 0, ex = x % 4 === 0; for (const y of [1, 2]) s(x, y, z, `oak_fence[east=${ez && x < 4},north=${ex && z > 0 || y === 1 && x === 3 && z === 4},south=${ex && z < 4},west=${ez && x > 0 || y === 1 && x === 4 && z === 3},waterlogged=false]`); } else if (!(x === 2 && z === 2) && !(x === 3 && z === 3)) s(x, 1, z, 'wheat[age=0]'); }
  s(3, 0, 3, 'stone'); s(3, 1, 3, 'composter[level=0]');
}, { watch: [...[[1, 1], [2, 1], [3, 1], [1, 2], [3, 2], [1, 3], [2, 3]].map(([x, z]) => ({ id: 'sown' + [x, z], block: [x, 1, z], is: 'wheat[age=0]', exact: true })), { id: 'job', entity: 'villager', box: [3, 0, 2, 5, 4, 4] }] });
// A golem standing on campfires over hoppers. Two wide, as it needs.
skill('iron', ['summon iron_golem {2,2,2}', 2600, mobs('iron_golem', [0, 0, 0, 4, 6, 4], 0, 0), inside([0, 0, 1], 'iron_ingot', 3)], (s, box) => {
  s(0, 0, 1, 'chest[facing=west,type=single,waterlogged=false]'); pit(s, 1, 1, null, 'west'); pit(s, 2, 1, null, 'west'); pit(s, 1, 2, null, 'north'); pit(s, 2, 2, null, 'north'); for (let y = 1; y < 4; y++) for (const [x, z] of [[0, 1], [0, 2], [3, 1], [3, 2], [1, 0], [2, 0], [1, 3], [2, 3]]) s(x, y, z, 'glass');
});
// The same pit for what a raid or a monument gives. The mobs are fed by command; where they spawn by themselves is not shown here.
skill('raid-guardian', [...[0, 1, 2, 3].flatMap(() => ['summon guardian {2,2,2} {Health:6f}', 'summon pillager {2,2,2} {Health:6f}']), 900, mobs('guardian', [0, 0, 0, 4, 6, 4], 0, 0), mobs('pillager', [0, 0, 0, 4, 6, 4], 0, 0), inside([0, 0, 1], 'prismarine_shard', 1), inside([0, 0, 1], '*', 2)], (s, box) => {
  s(0, 0, 1, 'chest[facing=west,type=single,waterlogged=false]'); pit(s, 1, 1, null, 'west'); pit(s, 2, 1, null, 'west'); pit(s, 1, 2, null, 'north'); pit(s, 2, 2, null, 'north'); for (let y = 1; y < 4; y++) for (const [x, z] of [[0, 1], [0, 2], [3, 1], [3, 2], [1, 0], [2, 0], [1, 3], [2, 3]]) s(x, y, z, 'glass');
});
// A dark room round a spawner with a water floor, roofed one block higher than the water: zombies spawn in the dry air two blocks above the water, fall in and are carried to the hole. Nobody can place a spawner in survival: the test puts it under the roof afterwards.
skill('spawner', ['setblock {4,5,1} spawner{RequiredPlayerRange:32s,Delay:20s,MinSpawnDelay:20s,MaxSpawnDelay:20s,SpawnCount:20s,SpawnData:{entity:{id:"minecraft:zombie"}}}', 900, { watch: 'caught', min: 1 }], (s, box) => {
  box(1, 0, 1, 8, 2, 1, 'stone'); s(0, 3, 1, 'stone'); s(0, 4, 1, 'stone'); s(0, 5, 1, 'stone'); for (let x = 1; x < 9; x++) { s(x, 3, 1, `water[level=${x - 1}]`); for (const z of [0, 2]) for (const y of [3, 4, 5]) s(x, y, z, 'cobblestone'); } for (let x = 0; x < 11; x++) s(x, 6, 1, 'stone');
  s(9, 0, 1, 'hopper[enabled=true,facing=east]'); s(10, 0, 1, 'chest[facing=north,type=single,waterlogged=false]'); for (let y = 1; y < 6; y++) { s(10, y, 1, 'cobblestone'); s(9, y, 0, 'cobblestone'); s(9, y, 2, 'cobblestone'); }
}, { watch: [{ id: 'caught', entity: 'zombie', box: [9, 0, 1, 10, 2.5, 2] }] });
// Three villagers with beds who see a zombie: they call a golem.
skill('iron-spawn', [...[1, 3, 5].map(x => `summon villager {${x}.5,0,1.5} {Brain:{memories:{"minecraft:last_slept":{value:1000000L}}}}`), 'summon zombie {3.5,0,2.5} {PersistenceRequired:1b,NoAI:1b,equipment:{head:{id:"minecraft:stone_button",count:1}}}', 2400, { watch: 'golem', min: 1 }], s => { pen(s, 7, 6, 2); bed(s, 1, 3); bed(s, 3, 3); bed(s, 5, 3); }, { watch: [{ id: 'golem', entity: 'iron_golem', box: [-10, -3, -10, 18, 10, 18] }] });
// Water carries the mob over the edge, campfires kill it, the hopper keeps what it drops. Seven steps of flow, so that the fires stay dry.
skill('mob-platform', [...[3, 4, 5, 6].map(x => `summon husk {${x}.5,3,1.5} {Health:8f}`), 800, mobs('husk', [-4, 0, -4, 15, 8, 8], 0, 0), inside([10, 0, 1], 'rotten_flesh', 1), is([9, 1, 1], 'campfire[lit=true]')], (s, box) => {
  box(1, 0, 1, 8, 2, 1, 'stone'); s(0, 3, 1, 'glass'); for (let x = 1; x < 9; x++) { s(x, 3, 1, `water[level=${x - 1}]`); for (const z of [0, 2]) for (const y of [3, 4]) s(x, y, z, 'glass'); } pit(s, 9, 1, [10, 0, 1], 'east'); for (let y = 1; y < 5; y++) { s(10, y, 1, 'glass'); s(9, y, 0, 'glass'); s(9, y, 2, 'glass'); }
});
// A dispenser lets the water out and takes it back.
skill('water-flush', ['item replace block {0,1,1} container.0 with water_bucket', 'summon item {3.5,1,1.5} {Item:{id:"minecraft:wheat",count:5}}', 'summon item {6.5,1,1.5} {Item:{id:"minecraft:carrot",count:3}}', 'setblock {0,2,1} redstone_block', 120, { watch: 'wet', min: 1 }, 'setblock {0,2,1} air', 10, 'setblock {0,2,1} redstone_block', 60, 'setblock {0,2,1} air', inside([10, 0, 1], 'wheat', 5), inside([10, 0, 1], 'carrot', 3), is([1, 1, 1], 'air'), is([5, 1, 1], 'air')], (s, box) => {
  box(0, 0, 1, 8, 0, 1, 'stone'); s(0, 1, 1, 'dispenser[facing=east,triggered=false]'); s(9, 0, 1, 'hopper[enabled=true,facing=east]'); s(10, 0, 1, 'chest[facing=east,type=single,waterlogged=false]'); for (let x = 1; x < 10; x++) for (const z of [0, 2]) { s(x, 0, z, 'stone'); s(x, 1, z, 'glass'); } s(10, 1, 1, 'glass');
}, { watch: [{ id: 'wet', block: [1, 1, 1], is: 'water[level=0]' }] });
// Zombified piglins fall on a hopper: gold. Weakened by the test, because the shaft is short.
skill('gold-drop', [...Array.from({ length: 8 }, () => ['summon zombified_piglin {1.5,7,1.5} {Health:1f}', 40]).flat(), 60, mobs('zombified_piglin', [-4, 0, -4, 8, 10, 8], 0, 0), inside([0, 0, 1], 'gold_nugget', 1)], (s, box) => { s(0, 0, 1, 'chest[facing=west,type=single,waterlogged=false]'); s(1, 0, 1, 'hopper[enabled=true,facing=west]'); for (let y = 1; y < 6; y++) for (const [x, z] of [[0, 1], [2, 1], [1, 0], [1, 2]]) s(x, y, z, 'glass'); });
skill('bubble-lift', ['summon item {1.5,1,1.5} {Item:{id:"minecraft:apple",count:1}}', 100, drops('apple', [0, 3, 0, 3, 6, 3], 1), is([1, 1, 1], 'bubble_column[drag=false]'), is([1, 3, 1], 'bubble_column[drag=false]')], (s, box) => { s(1, 0, 1, 'soul_sand'); for (let y = 0; y < 4; y++) for (const [x, z] of [[0, 1], [2, 1], [1, 0], [1, 2]]) s(x, y, z, y ? 'glass' : 'stone'); for (let y = 1; y < 4; y++) s(1, y, 1, 'bubble_column[drag=false]'); });
writeFileSync(DIR + 'living.json', JSON.stringify(rows, null, 1) + '\n');
