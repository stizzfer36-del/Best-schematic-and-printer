# Versions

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
