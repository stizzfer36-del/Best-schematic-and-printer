# Versions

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
