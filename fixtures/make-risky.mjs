// node fixtures/make-risky.mjs <list.tsv> : every block type of the basalt farm that could go wrong, one or a few of each, on a stone floor. No fluids.
// Then: node fixtures/cut.mjs --list <list.tsv> risky
import { writeFileSync } from 'node:fs'; const L = [], s = (x, y, z, n) => L.push([x, y, z, n].join('\t')), W = 15, D = 15;
for (let x = 0; x < W; x++) for (let z = 0; z < D; z++) s(x, 0, z, 'stone');
const F = ['north', 'east', 'south', 'west'];
[12, 14, 2, 10, 4, 8, 6, 0].forEach((r, i) => s(i * 2, 1, 0, `birch_sign[rotation=${r},waterlogged=false]`));
F.forEach((f, i) => s(1 + 3 * i, 1, 2, `birch_fence_gate[facing=${f},in_wall=false,open=true,powered=false]`)); // stored open
for (const x of [2, 6, 10]) for (const y of [1, 2]) s(x, y, 5, 'quartz_block');
s(2, 1, 4, 'birch_wall_sign[facing=north,waterlogged=false]'); s(3, 1, 5, 'oak_wall_sign[facing=east,waterlogged=false]'); s(1, 1, 5, 'birch_wall_sign[facing=west,waterlogged=false]'); s(2, 1, 6, 'dead_brain_coral_wall_fan[facing=south,waterlogged=false]');
s(7, 1, 5, 'grindstone[face=wall,facing=east]'); s(5, 1, 5, 'iron_trapdoor[facing=west,half=top,open=false,powered=false,waterlogged=false]'); s(6, 1, 4, 'iron_trapdoor[facing=north,half=bottom,open=false,powered=false,waterlogged=false]'); s(6, 1, 6, 'iron_trapdoor[facing=south,half=top,open=false,powered=false,waterlogged=false]');
s(6, 3, 5, 'lever[face=floor,facing=east,powered=false]'); s(10, 1, 4, 'redstone_wall_torch[facing=north,lit=true]'); s(11, 1, 5, 'redstone_wall_torch[facing=east,lit=true]');
for (let x = 0; x < 3; x++) s(x, 1, 8, 'glow_lichen[down=true,east=false,north=false,south=false,up=false,waterlogged=false,west=false]');
s(4, 1, 8, 'packed_ice'); s(5, 1, 8, 'glow_lichen[down=true,east=false,north=false,south=false,up=false,waterlogged=false,west=true]');
for (let x = 8; x < 13; x++) { s(x, 1, 8, 'white_stained_glass'); s(x, 2, 8, 'scaffolding[bottom=false,distance=0,waterlogged=false]'); }
s(0, 1, 10, 'note_block[instrument=basedrum,note=1,powered=false]'); s(2, 1, 10, 'note_block[instrument=basedrum,note=0,powered=false]'); s(4, 1, 10, 'redstone_lamp[lit=false]'); s(6, 1, 10, 'target[power=0]'); s(8, 1, 10, 'white_stained_glass_pane[east=false,north=false,south=false,waterlogged=false,west=false]'); s(10, 1, 10, 'slime_block'); s(12, 1, 10, 'tnt[unstable=false]'); s(14, 1, 10, 'soul_sand');
s(0, 1, 12, 'iron_door[facing=south,half=lower,hinge=left,open=false,powered=false]'); s(0, 2, 12, 'iron_door[facing=south,half=upper,hinge=left,open=false,powered=false]');
s(2, 1, 12, 'repeater[delay=4,facing=east,locked=false,powered=false]'); s(4, 1, 12, 'comparator[facing=north,mode=compare,powered=false]'); s(6, 1, 12, 'dropper[facing=east,triggered=false]'); s(8, 1, 12, 'oak_log[axis=x]'); s(9, 1, 12, 'oak_leaves[distance=1,persistent=true,waterlogged=false]');
for (const y of [1, 2, 3]) s(13, y, 13, 'obsidian'); s(12, 3, 13, 'sticky_piston[extended=true,facing=down]'); s(12, 2, 13, 'piston_head[facing=down,short=false,type=sticky]'); // stored extended, unpowered
writeFileSync(process.argv[2], L.join('\n'));
