// node fixtures/make.mjs : writes test blueprints. Independent of the mod's own reader/writer on purpose.
// Data version 4671 is Java 1.21.11, so every import also goes through the game's upgrader.
import { gzipSync } from 'node:zlib';
import { writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { writeNbt, tag as T } from 'file:///C:/Users/levi/Documents/Default%20Project/bedrock-litematica/tool/nbt.mjs';
const DIR = fileURLToPath(new URL('.', import.meta.url)), DV = 4671;

class Build {
  constructor(sx, sy, sz) { Object.assign(this, { s: [sx, sy, sz], m: new Map() }); }
  set(x, y, z, n, p) { this.m.set([x, y, z].join(), { x, y, z, n, p }); return this; }
  del(x, y, z) { this.m.delete([x, y, z].join()); }
  at(x, y, z) { return this.m.get([x, y, z].join()); }
  /** Panes and fences store which sides they join: solid blocks, each other, and the full back of stairs. */
  join() {
    for (const c of this.m.values()) if (/_pane$|_fence$/.test(c.n)) {
      const q = { waterlogged: 'false' };
      for (const [d, dx, dz] of [['north', 0, -1], ['south', 0, 1], ['west', -1, 0], ['east', 1, 0]]) { const o = this.at(c.x + dx, c.y, c.z + dz); q[d] = String(!!o && (o.n === c.n || /planks|log|bricks|stone$/.test(o.n) || /_stairs$/.test(o.n) && o.p.facing === { north: 'south', south: 'north', west: 'east', east: 'west' }[d])); }
      c.p = q;
    }
    return this;
  }
  palette() {
    const pal = [{ n: 'air' }], ix = new Map([['air', 0]]), id = c => { const k = this.key(c); if (!ix.has(k)) { ix.set(k, pal.length); pal.push(c); } return ix.get(k); };
    const grid = []; for (let y = 0; y < this.s[1]; y++) for (let z = 0; z < this.s[2]; z++) for (let x = 0; x < this.s[0]; x++) { const c = this.at(x, y, z); grid.push(c ? id(c) : 0); }
    return { pal, grid };
  }
  key(c) { return c.n + (c.p ? '[' + Object.keys(c.p).sort().map(k => `${k}=${c.p[k]}`).join() + ']' : ''); }
  entry(c) { const e = { Name: T.string('minecraft:' + c.n) }; if (c.p) e.Properties = T.compound(Object.fromEntries(Object.entries(c.p).map(([k, v]) => [k, T.string(String(v))]))); return e; }
  out(f, node, name = '') { writeFileSync(DIR + f, gzipSync(writeNbt(node, false, name))); console.log(f, this.m.size, 'blocks'); }

  nbt(f) {
    const { pal, grid } = this.palette(), [sx, , sz] = this.s, list = [];
    grid.forEach((i, k) => { if (i) list.push({ pos: T.list(3, [k % sx, Math.floor(k / (sx * sz)), Math.floor(k / sx) % sz]), state: T.int(i) }); });
    this.out(f, T.compound({ DataVersion: T.int(DV), size: T.list(3, this.s), palette: T.list(10, pal.map(c => this.entry(c))), blocks: T.list(10, list), entities: T.list(10, []) }));
  }
  schem(f, v) {
    const { pal, grid } = this.palette(), data = []; for (let i of grid) { while (i > 127) { data.push(i & 127 | 128); i >>= 7; } data.push(i); }
    const p = T.compound(Object.fromEntries(pal.map((c, i) => ['minecraft:' + this.key(c), T.int(i)]))), [w, h, l] = this.s, base = { Version: T.int(v), DataVersion: T.int(DV), Width: T.short(w), Height: T.short(h), Length: T.short(l) };
    if (v === 3) this.out(f, T.compound({ Schematic: T.compound({ ...base, Blocks: T.compound({ Palette: p, Data: T.bytes(data), BlockEntities: T.list(10, []) }) }) }));
    else this.out(f, T.compound({ ...base, PaletteMax: T.int(pal.length), Palette: p, BlockData: T.bytes(data), BlockEntities: T.list(10, []) }), 'Schematic');
  }
  /** neg: store the same build with a negative size, as Litematica does when corners were picked the other way round. */
  litematic(f, neg = false) {
    const { pal, grid } = this.palette(), bits = Math.max(2, Math.ceil(Math.log2(pal.length))); let big = 0n; grid.forEach((i, k) => { big |= BigInt(i) << BigInt(k * bits); });
    const longs = []; for (let i = 0; i < Math.ceil(grid.length * bits / 64); i++) longs.push(BigInt.asIntN(64, big >> BigInt(i * 64)));
    const v = a => T.compound({ x: T.int(a[0]), y: T.int(a[1]), z: T.int(a[2]) });
    this.out(f, T.compound({ MinecraftDataVersion: T.int(DV), Version: T.int(6), Metadata: T.compound({ Name: T.string(f), RegionCount: T.int(1), EnclosingSize: v(this.s) }),
      Regions: T.compound({ Main: T.compound({ Position: v(neg ? this.s.map(n => n - 1) : [0, 0, 0]), Size: v(neg ? this.s.map(n => -n) : this.s), BlockStatePalette: T.list(10, pal.map(c => this.entry(c))), BlockStates: T.longs(longs), Entities: T.list(10, []), TileEntities: T.list(10, []) }) }) }));
  }
}
const stairs = (n, facing, half = 'bottom') => [n + '_stairs', { facing, half, shape: 'straight', waterlogged: 'false' }];

// House: 7 x 7, door, pane windows, things inside, a roof that closes it.
{
  const b = new Build(7, 5, 7), M = 6;
  for (let x = 0; x < 7; x++) for (let z = 0; z < 7; z++) b.set(x, 0, z, 'cobblestone');
  for (let y = 1; y <= 3; y++) for (let x = 0; x < 7; x++) for (let z = 0; z < 7; z++) if (x % M === 0 || z % M === 0) (x % M === 0 && z % M === 0) ? b.set(x, y, z, 'oak_log', { axis: 'y' }) : b.set(x, y, z, 'oak_planks');
  for (const [x, z] of [[0, 2], [0, 3], [0, 4], [6, 2], [6, 3], [6, 4], [2, 0], [3, 0], [4, 0]]) b.set(x, 2, z, 'glass_pane');
  for (const [y, half] of [[1, 'lower'], [2, 'upper']]) b.set(3, y, 6, 'oak_door', { facing: 'north', half, hinge: 'left', open: 'false', powered: 'false' });
  b.set(1, 1, 1, 'crafting_table').set(2, 1, 1, 'furnace', { facing: 'south', lit: 'false' }).set(5, 1, 1, 'chest', { facing: 'south', type: 'single', waterlogged: 'false' }).set(1, 2, 1, 'torch');
  for (let x = 0; x < 7; x++) for (let z = 0; z < 7; z++) b.set(x, 4, z, 'spruce_slab', { type: 'bottom', waterlogged: 'false' });
  b.join().litematic('house.litematic'); b.litematic('house-negative.litematic', true);
}
// Staircase: four directions of steps, upside-down steps, double and top slabs, fence rail.
{
  const b = new Build(7, 5, 5);
  for (let i = 0; i < 4; i++) { for (let y = 0; y < i; y++) b.set(i, y, 1, 'stone_bricks'); b.set(i, i, 1, ...stairs('stone_brick', 'east')); }
  for (let y = 0; y < 3; y++) b.set(4, y, 1, 'stone_bricks');
  b.set(4, 3, 1, 'smooth_stone_slab', { type: 'double', waterlogged: 'false' }); b.set(5, 3, 1, 'smooth_stone_slab', { type: 'top', waterlogged: 'false' }).set(5, 2, 1, ...stairs('stone_brick', 'west', 'top'));
  b.set(1, 0, 4, ...stairs('oak', 'north')).set(3, 0, 4, ...stairs('oak', 'south')).set(5, 0, 4, ...stairs('oak', 'west'));
  for (let x = 0; x < 4; x++) b.set(x, 0, 3, 'oak_fence'); b.join(); b.schem('staircase.schem', 3); b.schem('staircase-v2.schem', 2);
}
// Redstone and direction-sensitive blocks on a floor.
{
  const b = new Build(8, 3, 6);
  for (let x = 0; x < 8; x++) for (let z = 0; z < 6; z++) b.set(x, 0, z, 'smooth_stone');
  for (let i = 1; i <= 4; i++) b.set(i * 2 - 2, 1, 0, 'repeater', { delay: i, facing: ['north', 'south', 'east', 'west'][i - 1], locked: 'false', powered: 'false' });
  b.set(0, 1, 2, 'comparator', { facing: 'north', mode: 'subtract', powered: 'false' }).set(2, 1, 2, 'comparator', { facing: 'east', mode: 'compare', powered: 'false' });
  b.set(4, 1, 2, 'observer', { facing: 'west', powered: 'false' }).set(6, 1, 2, 'piston', { extended: 'false', facing: 'up' });
  b.set(0, 1, 4, 'sticky_piston', { extended: 'false', facing: 'east' }).set(2, 1, 4, 'dispenser', { facing: 'south', triggered: 'false' }).set(4, 1, 4, 'hopper', { enabled: 'true', facing: 'down' });
  b.set(6, 1, 4, 'target', { power: '0' }).set(6, 2, 4, 'lever', { face: 'floor', facing: 'north', powered: 'false' });
  b.nbt('redstone.nbt');
}
// Old MCEdit .schematic with 1.12 block numbers, and the same build written the modern way.
{
  const cells = [[1, 0, 'stone'], [35, 14, 'red_wool'], [53, 2, ...stairs('oak', 'south')], [17, 4, 'oak_log', { axis: 'x' }], [44, 8, 'smooth_stone_slab', { type: 'top', waterlogged: 'false' }], [5, 5, 'dark_oak_planks']];
  const b = new Build(cells.length, 1, 1); cells.forEach(([, , n, p], x) => b.set(x, 0, 0, n, p)); b.nbt('old-expected.nbt');
  b.out('old.schematic', T.compound({ Width: T.short(cells.length), Height: T.short(1), Length: T.short(1), Materials: T.string('Alpha'), Blocks: T.bytes(cells.map(c => c[0])), Data: T.bytes(cells.map(c => c[1])), Entities: T.list(10, []), TileEntities: T.list(10, []) }), 'Schematic');
}

// Reactions: blocks the game itself changes after the click. Curved and sloped rails, a powered line, a double chest, wire, sand, a fence corner, a torch on a wall.
{
  const b = new Build(9, 3, 9), r = (x, y, z, shape) => b.set(x, y, z, 'rail', { shape, waterlogged: 'false' });
  r(0, 0, 0, 'south_east'); r(1, 0, 0, 'east_west'); r(2, 0, 0, 'south_west'); r(0, 0, 1, 'north_south'); r(2, 0, 1, 'north_south'); r(0, 0, 2, 'north_east'); r(1, 0, 2, 'east_west'); r(2, 0, 2, 'north_west');
  b.set(6, 0, 0, 'stone').set(7, 0, 0, 'stone'); r(4, 0, 0, 'east_west'); r(5, 0, 0, 'ascending_east'); r(6, 1, 0, 'east_west'); r(7, 1, 0, 'east_west');
  for (let x = 4; x < 8; x++) b.set(x, 0, 2, 'powered_rail', { shape: 'east_west', powered: 'false', waterlogged: 'false' });
  b.set(0, 0, 5, 'chest', { facing: 'south', type: 'right', waterlogged: 'false' }).set(1, 0, 5, 'chest', { facing: 'south', type: 'left', waterlogged: 'false' });
  b.set(3, 0, 5, 'chest', { facing: 'south', type: 'single', waterlogged: 'false' });
  b.set(6, 0, 5, 'stone').set(6, 1, 5, 'sand').set(6, 2, 5, 'gravel').set(7, 0, 5, 'sand');
  const w = (x, z, s) => b.set(x, 0, z, 'redstone_wire', { north: 'none', south: 'none', east: 'none', west: 'none', power: '0', ...s }); w(0, 8, { east: 'side', west: 'side' }); w(1, 8, { east: 'side', west: 'side' }); w(2, 8, { west: 'side', east: 'side' });
  b.set(5, 0, 8, 'oak_fence').set(6, 0, 8, 'oak_fence').set(6, 0, 7, 'oak_fence'); b.join().nbt('reactions.nbt');
}

// Loose water and lava: a source that falls one step and runs on, a still pool partly under a cover, lava in a box, lava that runs. The levels are what the game itself makes.
{
  const b = new Build(14, 3, 8), q = l => ({ level: String(l) }), box = (x0, x1, z0, z1, n) => { for (let x = x0; x <= x1; x++) for (let z = z0; z <= z1; z++) { b.set(x, 0, z, 'stone'); if (x === x0 || x === x1 || z === z0 || z === z1) b.set(x, 1, z, n); } };
  box(0, 6, 0, 2, 'stone'); b.set(1, 1, 1, 'stone'); for (const [x, z] of [[0, 1], [1, 0], [1, 2], [2, 0], [2, 2], [3, 1]]) b.set(x, 2, z, 'glass');
  b.set(1, 2, 1, 'water', q(0)).set(2, 2, 1, 'water', q(1)).set(2, 1, 1, 'water', q(8)).set(3, 1, 1, 'water', q(1)).set(4, 1, 1, 'water', q(2)).set(5, 1, 1, 'water', q(3));
  box(0, 3, 4, 7, 'stone'); for (const [x, z] of [[1, 5], [2, 5], [1, 6], [2, 6]]) b.set(x, 1, z, 'water', q(0)); b.set(0, 2, 5, 'stone').set(1, 2, 5, 'stone');
  box(8, 10, 0, 2, 'obsidian'); b.set(9, 1, 1, 'lava', q(0));
  box(8, 13, 4, 6, 'stone'); for (let i = 0; i < 4; i++) b.set(9 + i, 1, 5, 'lava', q(2 * i));
  b.nbt('fluids.nbt');
}
// Furniture: beds in all four directions next to walls, scaffolding columns with a sideways overhang, double doors in all four directions and single ones with each hinge.
{
  const b = new Build(16, 5, 14), S = 'stone', dir = { north: [0, -1], south: [0, 1], west: [-1, 0], east: [1, 0] };
  const bed = (x, z, facing, colour) => { for (const part of ['foot', 'head']) b.set(x + (part === 'head' ? dir[facing][0] : 0), 0, z + (part === 'head' ? dir[facing][1] : 0), colour + '_bed', { facing, part, occupied: 'false' }); };
  const scaf = (x, y, z, distance, bottom = false) => b.set(x, y, z, 'scaffolding', { distance, bottom, waterlogged: 'false' });
  const door = (x, z, facing, hinge) => { for (const half of ['lower', 'upper']) b.set(x, half === 'upper' ? 1 : 0, z, 'oak_door', { facing, half, hinge, open: 'false', powered: 'false' }); };
  for (const y of [0, 1]) b.set(1, y, 0, S).set(8, y, 1, S).set(5, y, 4, S).set(6, y, 4, S);
  bed(1, 2, 'north', 'red'); bed(3, 1, 'south', 'blue'); bed(6, 1, 'east', 'green'); bed(6, 3, 'west', 'white'); bed(10, 2, 'north', 'red'); bed(11, 2, 'north', 'red');
  for (let y = 0; y < 5; y++) scaf(1, y, 7, 0); for (const i of [1, 2, 3]) scaf(1 + i, 3, 7, i, true); scaf(2, 4, 7, 1); // the overhang, with one more on top of it
  scaf(7, 0, 7, 0); scaf(7, 1, 7, 0); b.set(10, 0, 7, S); scaf(10, 1, 7, 0); scaf(10, 2, 7, 0);
  door(1, 11, 'north', 'left'); door(2, 11, 'north', 'right'); door(5, 11, 'south', 'left'); door(4, 11, 'south', 'right'); door(8, 10, 'east', 'left'); door(8, 11, 'east', 'right'); door(11, 11, 'west', 'left'); door(11, 10, 'west', 'right');
  door(14, 11, 'north', 'left'); door(14, 8, 'north', 'right'); b.nbt('furniture.nbt');
}
// Leaves: kept ones beside a log, and one that would decay, which nobody can place by hand.
{
  const b = new Build(4, 3, 1), leaf = (x, y, distance, persistent) => b.set(x, y, 0, 'oak_leaves', { distance, persistent, waterlogged: 'false' });
  b.set(0, 0, 0, 'oak_log', { axis: 'y' }).set(0, 1, 0, 'oak_log', { axis: 'y' }); leaf(1, 1, 1, true); leaf(2, 1, 2, true); leaf(3, 1, 3, true); leaf(1, 0, 1, true); leaf(0, 2, 1, false); b.nbt('leaves.nbt');
}
// Bridge: steps of full blocks up to a deck that hangs free, 1 wide, 12 long, its top 9 above the ground, so nothing of it can be reached from below.
{
  const b = new Build(21, 9, 1); for (let x = 0; x < 9; x++) for (let y = 0; y <= x; y++) b.set(x, y, 0, 'stone'); for (let x = 9; x < 21; x++) b.set(x, 8, 0, 'oak_planks'); b.nbt('bridge.nbt');
}
// Hanging: lanterns under an arm, which only go in by clicking the underside of the block above.
{
  const b = new Build(5, 4, 1); for (let y = 0; y < 4; y++) b.set(0, y, 0, 'stone'); for (let x = 1; x < 5; x++) b.set(x, 3, 0, 'oak_planks').set(x, 2, 0, 'lantern', { hanging: 'true', waterlogged: 'false' }); b.nbt('hanging.nbt');
}
// Things: what a small farm consists of. A platform that catches the items, a machine on legs above it, a wall, and a second platform that touches nothing.
{
  const b = new Build(18, 6, 9), I = 'smooth_stone', P = (y, f) => ({ facing: f, extended: 'false' });
  for (let x = 0; x < 7; x++) for (let z = 0; z < 7; z++) b.set(x, 0, z, I); // catch platform
  for (let x = 0; x < 7; x++) for (let y = 1; y < 4; y++) b.set(x, y, 8, 'bricks'); // wall behind it
  for (let x = 0; x < 7; x++) b.set(x, 0, 8, 'bricks');
  for (const x of [1, 5]) for (let y = 1; y < 3; y++) b.set(x, y, 3, 'oak_log', { axis: 'y' }); // legs
  for (let x = 1; x < 6; x++) b.set(x, 3, 3, I); b.set(1, 4, 3, 'redstone_wire', { power: '0', north: 'none', south: 'none', west: 'side', east: 'side' });
  b.set(2, 4, 3, 'repeater', { facing: 'west', delay: '2', locked: 'false', powered: 'false' }).set(3, 4, 3, 'note_block', { instrument: 'basedrum', note: '0', powered: 'false' }).set(4, 4, 3, 'hopper', { facing: 'down', enabled: 'true' }).set(5, 4, 3, 'slime_block'); // machine
  for (let x = 11; x < 18; x++) for (let z = 1; z < 8; z++) b.set(x, 0, z, 'spruce_planks'); // the other platform
  b.nbt('things.nbt');
}
// Water: a row of waterlogged slabs sunk into a stone rim. Nothing may be poured before the rim is shut.
{
  const b = new Build(8, 1, 3); for (let x = 0; x < 8; x++) for (let z = 0; z < 3; z++) if (z === 1 && x > 0 && x < 7) b.set(x, 0, z, 'spruce_slab', { type: 'bottom', waterlogged: 'true' }); else b.set(x, 0, z, 'stone');
  b.nbt('water.nbt');
}
