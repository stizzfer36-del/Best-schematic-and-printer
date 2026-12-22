# Versions

## 0.9.8 (2026-12-22) for Minecraft 26.4.1

- Holding Space to talk while the mod has the backpack, a chest or the shop open no longer stops the run.
- Logs high up in their leaves: from the pillar it cuts the leaves and takes the log; it went up and down for nothing. Whole trees near by come first.

## 0.9.7 (2026-12-22) for Minecraft 26.4.1

- Holding Space to talk no longer stops the work. The Printer took the held key for a jump of its own.

## 0.9.6 (2026-12-21) for Minecraft 26.4.1

From what went wrong in the owner's first session with 0.9.0.
- Wood is wood: "Gather" with any log, and all tools, sticks and tables, take the tree that stands nearest, whatever kind. Only a blueprint still gets the kind it shows.
- Survive works from wherever it stands, ignores the marked box, goes on to other ground when there is nothing here (up to 16 rounds) and no longer freezes because "the food is only enough for the way home".
- Night with nothing to build walls with: it digs a short stair into the ground, shuts it, and goes on in the morning.
- A trunk behind its own branches (spruce, jungle bushes): it breaks the grown leaves in between. Leaves somebody placed stay.
- A place it cannot get to (over a cliff) is given up after a while; it walked to and fro there until the time was over.
- What it crafts is taken when the server has answered in full. Before, a new tool could vanish from the client's view of the bag though the server still had it.
- Drops under the rest of a trunk are taken from beside it, and what lies about is picked up before anything new is looked for.
- Talk: open https://mod.local on a phone in the same Wi-Fi, hold Space while the mod works and speak. Voice, pictures, keys and decisions are kept in config/blueprintmod/voice. Nothing leaves the PC. A file named "off" in that folder switches it off.

What was run in the game: WoodCheck and TalkCheck (test "wood").

## 0.9.5 (2026-12-21) for Minecraft 26.4.1

- No stone or iron in the open (flat land): it digs a stair down to stone, and the miner fetches iron and coal once.
- Night or hunger on the way no longer uses up the places it remembers. Animals behind a fence or on a ledge are walked round to, or left alone after a few seconds.
- Tall trees: it goes up beside the trunk on dirt for the logs above reach, and down again.
- Excavate tries what was out of reach a second time, once the ground beside it is gone.
- The miner no longer forgets ore in view because a nearer one was cheaper.
- A supplies job waits for what is ordered instead of failing. Logs over 64 MB keep their newest half.
- A place it could not cross to is not planned and tried again from the same side.

## 0.9.3 (2026-12-21) for Minecraft 26.4.1

- On an island or a ledge it swims, climbs or jumps on towards where it is going, instead of walking to and fro and giving up.
- Started in the water, it swims to the nearest shore first. Survive, Gather, Mine and Food also start there instead of waiting for ground.
- Mining with empty hands makes a pickaxe first and then goes. Armour, cobblestone and a full lunch bag are tried for once and are no longer a reason to stay at home.
- Explore looks for food when hungry and goes on over water.
- Survive fetches food also when it starts with a full stomach and an empty bag. Your own things stay in your bag during a build.
- A blocked connector no longer ends a mining trip. Hunting is no longer remembered as an attack at that place.
- With many materials the backpack is opened less often. The market page no longer builds its buttons twice.
- Tests brought in line with 0.9.0: the two low-health stops, the hunt without a blueprint near by.

## 0.9.0 (2026-12-21) for Minecraft 26.4.1

The full plan in one version. Written in the cloud without the game's files: checked with logs/nogame-check.py, logs/core.sh (72 test classes) and the practice shops, NOT run in the game. What the game still has to show stands in PROOF-LEDGER.md.

Staying alive
- Low health that does not come back stops the Printer again: it rests, looks for food, and then says why it stops. A miner goes home instead. One interrupted bite no longer ends eating for the run.
- Hunting for food works with a protected animal near by (it keeps 2 blocks off, not 8). A monster near by no longer switches the "fight" setting on for good.
- Goes home from mining and gathering before food, tools, light or room run out. Remembers where and at what hour it was attacked and keeps away then. After a death it fetches what it dropped, when a job goes on and the way is worth it.

Building and moving
- Walking, looking, breaking, eating and changing the slot overlap; danger and fights take the keys over and give them back.
- Learns how far stops and jumps really carry on each ground, and how fast this server answers. Of two ways to do a piece of work it keeps the better one, by verified work a second.
- Compares places for a blueprint, prepares the ground, repairs a damaged build (other people's blocks only on request).

Mining, gathering, making
- Mining and digging go on inside a half-dug strip, chunk or box in a later session, and elsewhere when a tunnel is blocked.
- Remembers what was taken and when it grows back, puts saplings back (never near a build), looks for wood, sand, gravel and clay on unseen ground.
- Crafting plans everything together from the game's own recipes. Loads over 32 pieces are shared over several furnaces. Nothing is forgotten in a furnace.
- Two worn plain tools are joined when that is cheaper; worn enchanted ones are kept aside. The bag is emptied before it is full.

Chests and stock
- Chests are visited on one planned round and remembered per dimension. "Sort chests" (also by itself after a queue) carries often-used things nearer. "Restock" (off by default) gets marked items, food, tools and coal before they run out.
- What is ordered, bought or smelting for one build is not counted for another.

Market
- Cheap blocks are gathered; far too high prices are ignored for what it can dig. Compares gathering, crafting, buying ready, buying parts and ordering by net cost, time and what is left over.
- Prices for plain items come from plain items only. Surplus is priced by what others were seen to buy. Purchases not for the running build cannot put all the money into one thing.
- Every payment, order, listing and sale is written down before the click and settled once after a crash or on another server. The count is never below what was spent (96 practice runs).
- A shop, order or listing screen that changed switches that action off until it is shown again.
- Shows real income per hour, when a farm has paid for itself, and whether a resale would work.

Projects
- Projects with their own supplies, repairs, farm try-outs and a last look: complete, cleared up, a safe way in and out, farm working or "not judged". Dupers are built to design and never judged.
- "Plan everything for this blueprint": tools, worksite, money, a feeder farm when it pays, the build, the check. Starts only on the player's word and stays within the given money. `@plan start|next|why|stop`.

For plugins and files
- The plugin API covers acting, the bag, seeing, predicting, making, storage, market, projects, farms and events (docs/PLUGIN-API.md).
- Workflows can be a JSON file in the workflows folder, no compiling (docs/WORKFLOW-FILES.md, two examples in docs/workflows).
- The simulator plays mobs, TNT, carts, hoppers, crops, water and redstone for farm checks.

Changed on purpose
- The Printer goes on when the window loses focus (since 5ff8378); the tests expect that now.
- `@shop buy` and `@order` count on the build's limit when they are for it.

## 0.8.12 (2026-12-21) for Minecraft 26.4.1

Written in the cloud, where the game's files are not at hand: checked with logs/nogame-check.py and logs/core.sh, not run in the game.

- Buying: dirt, cobblestone, wood and other things it can gather are bought only when the time saved earns more than they cost, or when gathering them failed twice. The income that counts is everything sold divided by all the time worked, and only after ten minutes of work. Until then such things are always gathered. Redstone, glowstone and the like no longer count as stone.
- The shared material list of queued builds has water in it: two buckets to carry at most, plus the number of fills. An empty bucket counts for a missing water bucket.
- Codex's plugin actions (walk, aim, survey, collect, excavate, smelt, mine, eat, refill water, queued build stock) are in this version. The version number is new, so this jar is not mixed up with the released 0.8.11.

## Unreleased (not compiled yet) for Minecraft 26.4.1

- Game numbers in one place (Game.java): the game's break-time formula (on the ground, under water, Haste, Mining Fatigue table, instant breaks), ore heights and the air rule, lava lakes at -55, the iron gap 73-79, monsters at block light 0. Ores without a lab plan go to their own height (iron 16, gold -16, lapis 0, copper 48, coal 96, never above the start), not all to -53.
- Sight keeps a world index by kind of block and 16x16x16 section with change stamps: sculk, drops to gather and made blocks near animals are looked up, not scanned.
- Mining goes straight down two blocks wide (stairs search only as a fallback), keeps a water bucket in the hand row and uses it in a fall, crawls one-high tunnels 3 apart under a trapdoor when it has one, and reuses its last way until something on it changed.
- Waits for the game's own events (block broken, drop there, screen open or shut, slot changed, crouched, stopped) instead of fixed tick counts; human pacing is kept.
- Crafting plans the whole recipe tree once and makes several sets per open; the furnace smelts while it makes the table and sticks; each build object keeps its own to-do list.

- Printer digs first: natural ground where an object needs another block or air is dug out before that object is built. Made blocks, block entities and blocks next to water, lava or loose sand stay.
- Dig out 1-2: a menu button next to Point 1 and Point 2 digs the box between them, top down in bands of 3 layers, from as few standing places as it can, best tool per block, drops picked up in batches. It refuses a box with lava in it.
- Crafting clicks the recipe in the game's recipe book and lets the game fill the grid (crafting table, the 2x2 grid in the bag and the furnace), also on servers. It puts items in by hand only when the book fails.
- Mining: makes room in a full bag (joins half stacks, throws out rock it dug itself), torches no longer use up every stick and coal, a new pickaxe is made from the bag when the old one wears out, it stops when no pickaxe left can mine the ore, and it walks to drops at once.
- Mining places no torches and does not need them: it makes out blocks within about 4 blocks of its eyes in the dark.
- Mining started next to ore takes the ore in sight (within 24 blocks) first, then goes down.
- Mining picks one of the 4 chunks it can walk to for its task (ore of that kind seen there, other ore, lava near the level, chunks done before, the way there), goes down in one straight staircase towards it, clearing up to 3 steps from where it stands, and centres its tunnels on that chunk. Every score is in the log.
- Mining on the way down walks on into the next stair while it already breaks the one after, instead of clear, stop, step.
- Powder snow is placed from a powder snow bucket; buckets of every kind are brought up to the hotbar in a row.
- Full cauldrons (lava, water, powder snow): the empty cauldron is placed, then its bucket goes in, only with the crosshair on the cauldron and standing up, so lava never lands beside it. The bill of materials counts the buckets.
- Shop: /ah <item>, sorts cheapest first, reads prices and the balance. It pays there only in single-player, LAN or as an operator; elsewhere it lists the 5 cheapest offers for you. Watch me buy records every command, click and screen, not only the purchase.

## 0.8.5 (2026-12-20) for Minecraft 26.4.1

- Gathering works in batches: it keeps attack down across a group of blocks, aims the next block while the current one breaks, collects the drops together, and prefers exposed blocks it can reach from where it stands.
- A planner picks each group, the standing place that reaches the most blocks, and the order inside the group.
- Looking around while gathering turns towards what is being looked for (wood, seeds, ores) instead of a fixed sweep.
- Run Coach: F9 builds a recorded pattern, F10 repeats it.
- Mining goes chunk by chunk in a spiral round the start and remembers finished chunks per world, dimension and level. The mining plan still sets the shape: its tunnel length (rounded to whole chunks) and the rock between tunnels. It goes on until it has the ore asked for, up to 400 tunnels.
- Mining needs no totem of undying, also when the Printer goes mining for ore a build needs. Other trips under ground still ask for one.
- Crafting uses the game's recipe book in single-player.
- Survival walks to the crafting table or furnace before opening it, burns planks when there is no coal, and waits for a slow server before calling a craft failed.

## 0.8.4 (2026-12-20) for Minecraft 26.4.1, 26.4, 26.3 and 26.2

- Shop works anywhere the Printer is allowed here: single-player, LAN, Realms and servers, including where you are not an operator. It is still off until you switch it on, still needs the allowed-here tick and a spending limit, and still keeps its per-server limit and spending count.

## 0.8.3 (2026-12-20) for Minecraft 26.4.1, 26.4, 26.3 and 26.2

New
- Creative: the Printer takes every block it needs from the creative inventory by itself. Start with an empty bag; no bag screen, eating or sorting while flying is off during the work.
- The "allowed here" box is ticked already in your own single-player worlds. Servers, Realms and LAN worlds still start unticked.
- Paste (under Check): in Creative in your own single-player world the whole blueprint appears at once, lowest layer first.
- Mining: safe way down, only blocks really seen are remembered, veins and tunnels, caves, a way home, lava handling, dropped items, worn pickaxes and follow ticks from `mining-plan.json`.
- Survival: one readiness check for tools, armour, totem, food and health before gathering or mining; tells you when something is missing. It gathers missing materials, makes its own crafting table and furnace, retries clicks the server undid, and harvests and replants ripe crops.
- Shop: repairs from the eight practice exam faults (changed or vanished listings, next best inside the price bound, sellers seen once, leaving non-purchase pages, ordering at a known price, asking with stock). Twenty practice shop cases passed.
- Fighting and hunting never hit bystanders or protected animals; a turning view cannot sweep a bystander; lower damage is preferred over speed against heavy melee hits.
- Stay-up scaffolding finishes what is reachable from on top before coming down once; crouch at unsafe drop edges; jump out of one-block pits.
- Use the jar matching your exact game version and its Fabric API.

Fixed
- Test-only fixes: the allowed box is checked only when unticked in own worlds; first rendered ghost is waited for; practice shop inventory resets before recording costs.
- Four builds: 26.4.1, 26.4, 26.3 and 26.2.

Known
- Intermittent crop placement: in one run the Printer placed soil, then found extra dirt above it and correctly left it alone; 33/35 crop blocks were built and the crop did not mature. An immediate repeat passed 35/35. Not changed in 0.8.3.
- Not tested: a real multiplayer server, Realm or signed-in launcher. Bedrock is unchanged and was only simulated.

## 0.8.1 (2026-12-20) for Minecraft 26.2, 26.3, 26.4 and 26.4.1

- The Printer waits for the server to register a turn before placing pistons, observers, dispensers and droppers. This can add a short pause when the server is slow.
- Leave Shop off for unattended builds. In a test using copied plugin menus it clicked outside the shop, retried a closed listing and missed orders. The test buyer stayed within its spending limits.
- Use only the jar matching your exact game version and its Fabric API.

## 0.8.0 (2026-12-20) for Minecraft 26.4.1

New
- Shop (off until you switch it on): buys missing material in shops, auction houses and order books. Nothing about any plugin is built in: it learns a shop by looking at it. It knows chest menus, signs, pop-up dialogs, chat shops and villagers.
- You set the most it may spend for a build. It buys nothing without a limit, and the limit still counts after a restart.
- If it does not understand a shop, switch on "Watch me buy" and buy one cheap thing yourself. It learns from that.
- The shop only works in your own world or on a server where you are an operator.

Fixed
- With fighting on, a creeper stopped the Printer in 0.7.0.
- It no longer chooses to hold a doorway or high ground in a fight.

## 0.7.0 (2026-12-20) for Minecraft 26.4.1

New
- Movement less robotic: a slowly drifting tempo with small changes in turns, clicks, holds, pauses, jumps and sprinting; calmer camera turns; speed profiles calm, normal, fast and own; scaffolds grow only when needed, without repeated pillars or loops.
- Walking keeps its line past corners, steps back when it drifts off, gives up a stuck step and never paces left and right in one place.
- Look after me: rests at low health, keeps a totem in the other hand, swaps armour before it breaks, keeps the bag in order and throws away only items you marked as junk; each has its own switch.
- Fight (off at first) and Guard me: fight mobs that attack, never players, with the normal keys and mouse. The danger meter estimates how a choice would end; it has not been tuned.
- Skills proved with one small example each that is built and then run: crops, sugar cane, melon stem, special plants, trees, animals, honey, villagers, villager farm, iron golem, raid/guardian, spawner, iron spawn, mob platform, water flush, gold drop, bubble lift; and machines: TNT (placed last), TNT duper and carpet duper (built to design, not run), flying machine and honey, piston door, extender, observer chain, clock, note/target, dispenser, sorter, hopper line, cart collect, rail detector, dropper line, crafter, furnace array, cobblestone and basalt generator, ice, dripstone-lava, portal.
- The shopping list counts what a half-finished block still needs (a lichen on one of two sides, half of a double slab).
- No operator or single-player-only checks: Fight, Guard me, small mistakes and rhythm variation work wherever the Printer permission tick allows. The tick per place, separate Start each session and every stop rule stay.
- Water in a sealed channel is poured as soon as its rim closes; the roof over a whole channel waits for the water. The spawner skill is a sealed dark room with a water floor.
- Ten times faster test runs (`--speed 10`): server, client and camera in step; seconds still count game seconds.

Good to know
- Fighting is off by default and experimental.
- TNT dupers and carpet dupers are built to design and not run by the tests; nothing here says whether a duper works.
- The danger meter has only had its first measured runs.

Not tested
- Your signed-in launcher, a real multiplayer server or Realm. Bedrock has only run in its simulated tests. Rail and sand dupers have no fixture yet.

## 0.6.0 (2026-12-20) for Minecraft 26.4.1

New
- A new menu: sorted into groups, with a tooltip for every button. Profiles, small mistakes and "Look after me" (food, rest, totem, armour, order in the bag) have switches now; no file to edit any more.
- The ghost shows what is missing (blue), wrong (red cross), turned the wrong way (yellow stripes) and too much (purple bar).
- A status panel while it builds: progress, what it is building and why, missing items, time left, health.
- Machines: pistons, observers, rails, hoppers, crafters, flying machines, doors, generators. They stay still while they are being built.
- TNT goes in last, so that nothing lights it during the build. Dupers are built exactly to their design; nothing is run or judged.
- The auto regear builds completely: loose blocks in the air go last, and lava may rest on a sign.
- Small mistakes (off until you switch them on) also work in a LAN world you opened and on servers where you are an operator.

Good to know
- Carry a stack of dirt for anything that does not stand on the ground.
- The way it moves is still that of 0.5.0: scaffolding loops and camera snaps are being worked on for the next version.
- The shopping list can miss the second half of a half-finished block (glow lichen on two sides, a double slab). If it stops and asks for one more, carry one more and press Start again. Fixed in the next version.
- 0.5.0 and this one can push against their own block for a few seconds at a corner.

Not tested
- A real server. The ghost's speed was not measured. Whether the regear works when you use it.

## 0.5.0 (2026-12-20) for Minecraft 26.4.1

New
- Pours loose water and lava itself, from full buckets. Lava goes in last, and only where it stays in.
- Hoes farmland, makes paths, plants crops and saplings. Plants that grew meanwhile count as right.
- Looks after your character while it builds: eats when hungry, waits at low health and stops if it does not come back, holds a totem, changes worn-out armour, keeps the bag in order. It also fetches food, totems and armour from marked chests.
- It throws nothing away unless you listed it as junk. The list is empty.

Good to know
- Looking after the character is on. There are no buttons for it yet: to switch parts off, make the file `%APPDATA%\.minecraft\config\blueprint-care.json` with this line, change true to false where you want, and restart the game:
  `{"eat":true,"rest":true,"totem":true,"armour":true,"sort":true,"restAt":8,"goOnAt":16,"junk":[]}`
  Servers often count automatic eating and totems as cheating.
- Carry 40 or more dirt, 64 for machines with water.

Not in this version yet
- TNT last, the new menu, ghost and HUD.

## 0.4.0 (2026-12-20) for Minecraft 26.4.1

New
- Supply chests: mark your chests, press Start once. The Printer fetches what it needs, also when it runs out halfway, and fetches food when it is hungry.
- It walks to the build by itself. Tested from 40 blocks away, over a hill, a ditch and a fence.

Changed
- When a material is missing and chests are marked, it stops and says what it needs. It no longer skips that block and goes on.

Not in this version yet
- Loose water and lava, TNT last, self-care (food by saturation, totem, armour), the new menu, ghost and HUD.

Not tested
- Chests on a server. Chests together with a build that needs a lot of water. Trips longer than the small test builds.

## 0.3.0 (2026-12-20) for Minecraft 26.4.1

New
- One way of placing instead of calm and fast: quick, and every block is checked and repaired if it came out wrong.
- The Speed button steps through fast, normal, calm and own. It changes only moving, turning and pauses.
- Roofs and other high platforms: one climb, built from on top, one way down. The test house took 63 s instead of about 100.
- Scaffolds start small and grow only when a placement fails.
- Small mistakes for videos are built in but off, and there is no button for them yet. They work only in your own single-player world.

Not in this version yet
- Loose water and lava, TNT last, supply chests, self-care (food by saturation, totem, armour), the new menu, ghost and HUD.

Known
- Small redstone and furniture builds are not faster than before.
- Carry 40 or more dirt.

## 0.2.0 (2026-12-19) for Minecraft 26.4.1

New
- Builds object by object: platforms, machines, walls and loose parts, each finished before the next.
- Clicks only faces a player would see. Jumps to place the top row of a wall.
- Places scaffolding with its own rules, doors side by side, beds, hanging lanterns. Leans over an edge to build out over a drop.
- Goes along a wall or row in calm mode instead of hopping from side to side.

Not in this version yet
- Loose water and lava, TNT last, supply chests, self-care (food by saturation, totem, armour), the new menu, ghost and HUD, one mode instead of calm and fast, the quicker roof. They are being tested.

Known
- Roofs are slow: it climbs up and down for them. The test house takes about 2 minutes in fast, 5 in calm.
- It may run out of dirt: carry 40 or more.
