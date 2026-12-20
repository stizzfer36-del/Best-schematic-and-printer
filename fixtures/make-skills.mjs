// node fixtures/make-skills.mjs : writes skill-<name>.litematic, skill-<name>-expected.tsv and skills.json (how each is started and what is measured).
// Places are x,y,z from the lowest corner; y 0 stands on the ground. {x,y,z} in a command is such a place. A number in "feed" is ticks to wait.
import { writeFileSync, readFileSync, unlinkSync } from 'node:fs'; import { execFileSync } from 'node:child_process'; import { fileURLToPath } from 'node:url';
const DIR = fileURLToPath(new URL('.', import.meta.url)), all = [];
const Q = 'quartz_block', OB = 'obsidian', lever = (on = false, f = 'east') => `lever[face=floor,facing=${f},powered=${on}]`;
const wire = (d, power = 0) => `redstone_wire[${['east', 'north'].map(s => `${s}=${d[s[0]] ?? 'none'}`).join()},power=${power},south=${d.s ?? 'none'},west=${d.w ?? 'none'}]`, S = 'side', EW = { e: S, w: S };
const rep = (facing, delay = 1, powered = false) => `repeater[delay=${delay},facing=${facing},locked=false,powered=${powered}]`, obs = f => `observer[facing=${f},powered=false]`, hop = (f, on = true) => `hopper[enabled=${on},facing=${f}]`, chest = (f = 'south') => `chest[facing=${f},type=single,waterlogged=false]`, piston = (f, st = true) => `${st ? 'sticky_' : ''}piston[extended=false,facing=${f}]`;
const rail = (s, k = 'rail', on) => k === 'rail' ? `rail[shape=${s},waterlogged=false]` : `${k}[powered=${!!on},shape=${s},waterlogged=false]`, lamp = 'redstone_lamp[lit=false]';
const put = (p, s) => `setblock {${p}} minecraft:${s}`, on = (p, f) => put(p, lever(true, f)), off = (p, f) => put(p, lever(false, f)), item = (p, slot, what, n = 1) => `item replace block {${p}} container.${slot} with minecraft:${what} ${n}`;
const is = (p, s) => ({ block: p, is: s }), inside = (p, i, min, max) => ({ in: p, item: i, min, ...(max === undefined ? {} : { max }) });
function skill(name, cells, feed, more = {}) { all.push({ name, feed, ...more }); const f = DIR + name + '.tmp'; writeFileSync(f, (typeof cells === 'string' ? cells : cells.map(c => c.join('\t')).join('\n')) + '\n'); execFileSync(process.execPath, [DIR + 'cut.mjs', '--list', f, 'skill-' + name], { stdio: 'inherit' }); unlinkSync(f); }

const near = [0, 0, 0, 6, 4, 4];
skill('tnt', [[0, 0, 1, lever()], [1, 0, 1, wire(EW)], [2, 0, 1, rep('west', 4)], [3, 0, 1, 'tnt[unstable=false]'], [4, 0, 1, 'oak_planks'], [3, 0, 0, 'oak_planks']],
  [20, { entity: 'tnt', box: near, min: 0, max: 0 }, on([0, 0, 1]), 30, { watch: 'lit', min: 1, max: 1, after: 7 }, 90, { entity: 'tnt', box: near, min: 0, max: 0 }, is([3, 0, 1], 'air'), is([4, 0, 1], 'air'), is([3, 0, 0], 'air')], { watch: [{ id: 'lit', entity: 'tnt', box: near }] });
skill('tnt-order', [[0, 0, 0, 'redstone_torch[lit=true]'], [0, 1, 0, Q], [1, 1, 0, 'redstone_wall_torch[facing=east,lit=false]'], [2, 0, 0, 'oak_planks'], [2, 1, 0, 'tnt[unstable=false]']],
  [60, is([2, 1, 0], 'tnt'), put([0, 0, 0], 'air'), 20, { watch: 'lit', min: 1, max: 1 }, 90, is([2, 0, 0], 'air')], { watch: [{ id: 'lit', entity: 'tnt', box: near }] });
// Duper, from the owner's own file: x 28-31, y 36-38, z 28-31 of basalt.litematic, state for state.
skill('tnt-duper', readFileSync(DIR + 'basalt-expected.tsv', 'utf8').split(/\r?\n/).filter(l => { const [x, y, z] = l.split('\t').map(Number); return l && x >= 28 && x <= 31 && y >= 36 && y <= 38 && z >= 28 && z <= 31; }).join('\n'), [], { run: false, source: "the owner's basalt farm, x 28-31, y 36-38, z 28-31" });

// Duper, places of all parts from the two layers shown on minecraft.wiki, Tutorial:Block and item duplication, "piston-based carpet duplication". The piston faces the slime (said there); the observer's facing is not said there and was chosen here.
skill('carpet-duper', [[0, 0, 0, obs('west')], [1, 0, 0, 'smooth_stone'], [2, 0, 0, 'slime_block'], [3, 0, 0, piston('west')], [2, 1, 0, 'slime_block'], [3, 1, 0, 'red_carpet']], [], { run: false, source: 'minecraft.wiki, Tutorial:Block and item duplication; observer facing chosen here' });

const base = []; for (let x = 0; x < 4; x++) for (let z = 0; z < 2; z++) base.push([x, 0, z, OB]);
skill('flying-machine', [...base, [0, 1, 0, obs('west')], [1, 1, 0, piston('east', false)], [2, 1, 0, 'slime_block'], [3, 1, 0, 'slime_block'], [0, 1, 1, 'slime_block'], [1, 1, 1, 'slime_block'], [2, 1, 1, piston('west')], [3, 1, 1, obs('east')]],
  [put([13, 1, 0], OB), put([13, 1, 1], OB), put([-1, 1, 0], 'stone'), 260, is([9, 1, 0], obs('west')), is([10, 1, 0], piston('east', false)), is([11, 1, 0], 'slime_block'), is([12, 1, 0], 'slime_block'), is([9, 1, 1], 'slime_block'), is([10, 1, 1], 'slime_block'), is([11, 1, 1], piston('west')), is([12, 1, 1], obs('east'))]);
skill('flying-honey', [...[0, 1, 2, 3].map(z => [2, 0, z, OB]), [0, 0, 1, OB], [1, 0, 1, OB], [0, 1, 1, lever()], [1, 1, 1, piston('east')], [2, 1, 1, 'slime_block'], [2, 1, 0, 'iron_block'], [2, 1, 2, 'honey_block'], [2, 1, 3, Q]],
  [on([0, 1, 1]), 12, is([3, 1, 1], 'slime_block'), is([3, 1, 0], 'iron_block'), is([2, 1, 2], 'honey_block'), is([2, 1, 3], Q), off([0, 1, 1]), 12, is([2, 1, 1], 'slime_block'), is([2, 1, 0], 'iron_block'), is([2, 1, 2], 'honey_block')]);
const door = [[0, 3, 0, lever()]]; for (let x = 0; x < 7; x++) door.push([x, 2, 0, Q]); for (let x = 1; x < 7; x++) door.push([x, 3, 0, wire(EW)]); for (const y of [0, 1]) door.push([1, y, 0, piston('east')], [2, y, 0, 'iron_block'], [5, y, 0, 'iron_block'], [6, y, 0, piston('west')]);
const shut = [[3, 0, 0], [4, 0, 0], [3, 1, 0], [4, 1, 0]];
skill('piston-door', door, [on([0, 3, 0]), 15, ...shut.map(p => is(p, 'iron_block')), off([0, 3, 0]), 15, ...shut.map(p => is(p, 'air')), is([2, 0, 0], 'iron_block'), is([5, 1, 0], 'iron_block')]);
const A = [0, 0, 0], B = [4, 1, 1];
skill('extender', [[0, 0, 0, lever()], [1, 0, 0, piston('east')], [2, 0, 0, piston('east')], [3, 0, 0, 'iron_block'], ...[2, 3, 4].map(x => [x, 0, 1, Q]), [2, 1, 1, wire(EW)], [3, 1, 1, wire(EW)], [4, 1, 1, lever()]],
  [on(A), 10, on(B), 10, is([5, 0, 0], 'iron_block'), off(B), 10, off(A), 10, on(B), 10, off(B), 10, is([3, 0, 0], 'iron_block'), is([4, 0, 0], 'air'), is([5, 0, 0], 'air')]);

skill('observer-chain', [[0, 0, 1, Q], ...[1, 2, 3, 4, 5].map(x => [x, 0, 0, obs('west')]), [6, 0, 0, lamp]], [put([0, 0, 0], 'stone'), 40, { watch: 'lamp', min: 1, after: 8 }, is([6, 0, 0], lamp)], { watch: [{ id: 'lamp', block: [6, 0, 0], is: 'redstone_lamp[lit=true]' }] });
skill('clock', [[0, 0, 0, lever()], [1, 0, 0, 'comparator[facing=west,mode=subtract,powered=false]'], [2, 0, 0, wire({ e: S, s: S, w: S })], [2, 0, 1, wire({ n: S, w: S })], [1, 0, 1, wire({ n: S, e: S })], [3, 0, 0, wire(EW)], [4, 0, 0, wire(EW)]],
  [20, { watch: 'pulse', min: 0, max: 0 }, on([0, 0, 0]), 100, { watch: 'pulse', min: 15 }, off([0, 0, 0]), 20, is([4, 0, 0], 'redstone_wire[power=0]')], { watch: [{ id: 'pulse', block: [4, 0, 0], is: 'redstone_wire[power=13]' }] });
skill('note-target', [[0, 0, 0, 'note_block[instrument=harp,note=0,powered=false]'], [1, 0, 0, obs('west')], [2, 0, 0, lamp], [0, 0, 3, 'target[power=0]'], [1, 0, 3, lamp]],
  [put([0, 0, 1], 'redstone_block'), 20, { watch: 'by note', min: 1 }, 'summon minecraft:arrow {0.5,3.0,3.5} {Motion:[0.0,-1.0,0.0]}', 60, { watch: 'by arrow', min: 1 }], { watch: [{ id: 'by note', block: [2, 0, 0], is: 'redstone_lamp[lit=true]' }, { id: 'by arrow', block: [1, 0, 3], is: 'redstone_lamp[lit=true]' }] });

const sort = [[0, 0, 0, chest('north')], [0, 0, 1, hop('north', false)], [0, 1, 1, hop('east')], [0, 2, 1, hop('south')], [0, 2, 2, chest()], [0, 3, 1, chest()], [1, 1, 1, 'comparator[facing=west,mode=compare,powered=false]'], [4, 0, 2, 'redstone_wall_torch[facing=south,lit=true]'], [0, 0, 2, rep('south', 1, true)], [4, 0, 3, wire({ n: S, w: S }, 15)], [0, 0, 3, wire({ n: S, e: S }, 11)]];
for (const x of [1, 2, 3, 4]) sort.push([x, 0, 1, Q]); for (const x of [2, 3, 4]) sort.push([x, 1, 1, wire(EW)]); for (const x of [1, 2, 3]) sort.push([x, 0, 3, wire(EW, 11 + x)]);
skill('sorter', sort, [item([0, 1, 1], 0, 'diamond', 41), ...[1, 2, 3, 4].map(i => item([0, 1, 1], i, 'stick')), 20, inside([0, 0, 0], '*', 0, 0), item([0, 3, 1], 0, 'diamond', 10), item([0, 3, 1], 1, 'dirt', 10), 320, inside([0, 0, 0], 'diamond', 7, 10), inside([0, 0, 0], 'dirt', 0, 0), inside([0, 0, 0], 'stick', 0, 0), inside([0, 2, 2], 'dirt', 10, 10), inside([0, 2, 2], 'diamond', 0, 0)]);
skill('hopper-line', [[0, 1, 0, chest()], [0, 0, 0, hop('east')], [1, 0, 0, hop('east')], [2, 0, 0, chest()]], [item([0, 1, 0], 0, 'cobblestone', 16), 220, inside([2, 0, 0], 'cobblestone', 16, 16)]);
skill('cart-collect', [[0, 0, 0, hop('east')], [1, 0, 0, chest()], [0, 1, 0, rail('north_south')], [0, 0, 1, Q], [0, 1, 1, Q], [0, 2, 1, Q], [0, 2, 0, Q]],
  ['summon minecraft:hopper_minecart {0.5,1.1,0.5}', 10, 'summon minecraft:item {0.5,3.1,0.5} {Item:{id:"minecraft:emerald",count:5}}', 120, inside([1, 0, 0], 'emerald', 5, 5)]);
const loop = [[1, 0, 0, 'redstone_block'], [2, 0, 0, 'redstone_block'], [0, 0, 1, rail('south_east')], [3, 0, 1, rail('south_west')], [0, 0, 4, rail('north_east')], [3, 0, 4, rail('north_west')], [1, 0, 5, lamp], [1, 0, 4, rail('east_west', 'detector_rail')], [2, 0, 4, rail('east_west')]]; for (const x of [1, 2]) loop.push([x, 0, 1, rail('east_west', 'powered_rail', true)]); for (const x of [0, 3]) for (const z of [2, 3]) loop.push([x, 0, z, rail('north_south')]);
skill('rail-detector', loop, ['summon minecraft:minecart {1.5,0.1,1.5} {Motion:[0.4,0.0,0.0]}', 300, { watch: 'lamp', min: 3 }], { watch: [{ id: 'lamp', block: [1, 0, 5], is: 'redstone_lamp[lit=true]' }] });
skill('dispenser', [[0, 0, 0, lever()], [1, 0, 0, 'dispenser[facing=east,triggered=false]']], [item([1, 0, 0], 0, 'water_bucket'), on([0, 0, 0]), 12, is([2, 0, 0], 'water[level=0]'), off([0, 0, 0]), 10, on([0, 0, 0]), 40, is([2, 0, 0], 'air'), inside([1, 0, 0], 'water_bucket', 1, 1)]);
const L = [1, 1, 0], five = []; for (let i = 0; i < 5; i++) five.push(on(L), 10, off(L), 10);
skill('dropper-line', [[0, 0, 0, 'dropper[facing=up,triggered=false]'], [0, 1, 0, 'dropper[facing=up,triggered=false]'], [0, 2, 0, chest()], [1, 0, 0, Q], [1, 1, 0, lever()]], [item([0, 0, 0], 0, 'apple', 3), ...five, inside([0, 2, 0], 'apple', 3, 3)]);
skill('crafter', [[0, 0, 0, chest()], [0, 0, 1, 'crafter[crafting=false,orientation=north_up,triggered=false]'], [1, 0, 1, lever()]], [item([0, 0, 1], 0, 'oak_planks'), item([0, 0, 1], 3, 'oak_planks'), 5, on([1, 0, 1]), 20, inside([0, 0, 0], 'stick', 4, 4)]);
skill('furnace-array', [[0, 0, 0, hop('east')], [1, 0, 0, chest()], [0, 1, 0, 'furnace[facing=south,lit=false]'], [0, 2, 0, hop('down')], [1, 1, 0, hop('west')]], [item([1, 1, 0], 0, 'coal'), item([0, 2, 0], 0, 'raw_iron', 2), 470, inside([1, 0, 0], 'iron_ingot', 2, 2)]);
const frame = []; for (let x = 0; x < 4; x++) frame.push([x, 0, 0, OB], [x, 4, 0, OB]); for (const y of [1, 2, 3]) frame.push([0, y, 0, OB], [3, y, 0, OB]);
skill('portal', frame, [put([1, 1, 0], 'fire'), 10, ...[1, 2].flatMap(x => [1, 2, 3].map(y => is([x, y, 0], 'nether_portal[axis=x]')))]);
writeFileSync(DIR + 'skills.json', JSON.stringify(all, null, 1));
