# What the simulator plays exactly, and what it only comes close to

A tick engine for the parts of Java Edition that farms stand on. No game classes: blocks are names with properties, so it runs in tests and beside the game.
It was written from the rules, not from the game's code running next to it. **Nothing here has been compared with a live game yet**; where the owner's fixtures or
known numbers exist, the tests in `src/core-test` check them.

## Follows the game's own rules
- Tick order: scheduled block ticks (time, priority, order), fluid ticks, spawning, random ticks (3 draws per 16x16x16 section), block events, entities, block entities. Neighbour updates run depth first in the game's order.
- Dust, torches, repeaters (locking), comparators (compare, subtract, through one block), levers, buttons, observers, redstone blocks, lamps (off after 4 ticks), note blocks, copper bulbs, doors, trapdoors, gates, pressure plates, tripwire, daylight detectors.
- Pistons: 12 block limit, slime and honey, quasi-connection, short pulses, blocks that break or refuse. Moving blocks push entities, slime throws them, honey carries them.
- Water and lava: spreading, slope search, new sources, cobblestone, stone, obsidian, basalt. Currents push items, mobs, TNT.
- Hoppers: 8 ticks, push before pull, lock, 7 or 8 ticks after filling an empty one. Double chests are one chest, right half first. Droppers, dispensers, crafters 4 ticks after the edge. Furnaces with their fuel times. Composter levels and chances.
- TNT: 80 ticks, hop and drift, drag, blast rays against resistance, exposure, knockback, damage (1 even with nothing in sight, as in the game), chain ignition in 10-29 ticks, TNT carts (80 ticks on a powered activator rail, at once when they crash or fall far).
- Rails and carts by the default cart rules (0.4 a tick, slopes, powered, detector, activator rails), hopper carts, hoppers that fill and empty carts.
- Growth: cane, cactus, kelp, bamboo, crops with the farmland rule, stems, nether wart, berries, cocoa, torchflower, farmland getting wet or dry, dripstone into a cauldron.
- Mobs: falling and its damage, lava, fire, magma, campfires, drowning, suffocating, cramming (more than 24), currents and bubble columns, explosions; spawning by light, floor, room, distance to the player and the mob cap; spawner blocks; despawning.

## Only close
- **Shapes.** Every block is a full-width box with a height. Fence posts, panes, trapdoors on their side, stairs and hopper walls are not their real shape. Fluids do not ask for the shape of a side.
- **Where mobs walk** is a rule of its own, not the game's goals: hostile ones walk to a player they may target, others stroll about every 120 ticks up to 10 blocks, round danger, taking open trapdoors for floor. Endermen do not teleport, spiders do not climb, zombies do not call others, creepers do not run from cats, nobody shoots.
- **Spawning** knows nothing of the land around the build: rates are those of a place whose surroundings are lit up or cleared. One biome for all; the caller sets it.
- **Light** is worked out again at most every 20 ticks. Crops, saplings and bamboo act as if it were bright.
- **Crafting recipes** come from a table of ingredients without their places. Doors, stairs, tools and other results that take the same things are told apart by shape; otherwise the ingredients decide. A grid with two possible results makes nothing and says so. Smelting has no experience.
- **Trees, moss, grass** after bone meal have simplified shapes and no biomes.
- **Arrows and thrown things** are used up; all they can do is hit a target block straight ahead within 16 blocks.
- Items never merge. Lava and fire take them at once. Cactus does not destroy them.
- Drops: no Fortune, no Silk Touch.
- Random numbers are Java's own generator, not the game's, so single events differ, averages do not.
- The box the build stands in is closed for fluids: what would run out of it stops there and `spilled` is set.

## Left out
- Torch burn-out, cauldron from rain, ice forming and melting, snow, weather, lightning, fire spreading, leaves decaying, vines, chorus, amethyst, copper ageing, coral dying.
- Villagers, golems, breeding, shearing by hand, bees filling a hive, fishing, raids, sculk sensors, brewing, jukeboxes, lecterns, bookshelves, item frames, allays, copper golems.
- The "Minecart Improvements" experiment with its speed rule. A world that has it on is not what this plays.
- Other players, chunk borders, lag, server plugins and changed game rules, except the few a caller can set.

## Dupers
A duper is placed as it was designed and nothing here says whether one works. The game's tricks in a moving piston row are not played. When a build holds one
(`core.machine.Dupers`), the run says "built to design, not judged" and gives no rate for it. `TntSource` lets a test put lit TNT where a design wants it.

## Blocks that are not known
`Known` says which names are played, which are plain, and which are neither. On the game side the real shape of an unknown block is passed on (`Grid.fact`), it then stands
there as a plain block, and its name is in the result. A block entity or power source among them makes the run a "cannot judge".

## What a copy of a running machine lacks
The ticks its blocks wait for and the value of its comparators are not in a copy; `TickWorld.resume` books and works them out again. A run is "cannot judge" when a piston was
moving, when nobody looked into a dispenser, crafter or furnace or into a container that a comparator reads, when animals, villagers or golems stand in the build, and when the mob
of a spawner is not known (`SimRun.hidden`).
