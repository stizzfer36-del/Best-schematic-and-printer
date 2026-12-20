# Farm skills catalogue (Java 26.4.1)

What the Printer must be able to build, and what the result must then do, to cover the farms people build.
**Proven** = built from bare ground by the Printer in the real client, then it ran and did its job, measured, with normal updates.
**Built only** = built right, not run. Anything else is written out. The result column is filled only from runs.
Dupers are the exception the owner asked for: the skill is to understand and build the design exactly. They are read back block for block and are **not run**; nothing here judges them.

## Farm types and what each needs
| Farm | Mechanics it stands on | Skills |
|---|---|---|
| Wheat, carrot, potato, beetroot | farmland beside water, replant by villager, water flush | crops, water-flush, villager-farm, hopper-line |
| Sugar cane, bamboo, kelp | observer sees growth, piston breaks it, water or cart collects | cane, observer-piston, water-flush, cart-collect |
| Melon, pumpkin | stem beside air, observer, piston | stem, observer-piston, hopper-line |
| Cactus, sweet berry, cocoa, vines, lichen, nether wart | support rules, spacing, random growth | plants-special |
| Tree, nether tree, chorus | sapling, bone meal, piston feed, TNT blast chamber | trees, dispenser, flying-machine, tnt-duper |
| Cow, pig, sheep, chicken, bee, fish, turtle, froglight | pens, feeding, shears in a dispenser, hive level | animals, honey, dispenser |
| Villager breeder, trading hall, iron golem | beds, work blocks, line of sight, water drop, lava blade | villagers, iron, water-flush, lava-blade |
| General mob, creeper, spawner | dark platforms, trapdoors, water flush, drop height | mob-platform, spawner, water-flush, drop-kill |
| Enderman, wither skeleton, blaze, ghast, piglin gold | end or nether blocks, portal blocks, fall, magma, turtle egg lure | mob-platform, gold, portal, drop-kill |
| Raid, witch, pillager, guardian, slime, shulker | bounding boxes, spawn water, bubble column, kill chamber | raid, guardian, mob-platform, bubble-lift |
| Cobblestone, stone, basalt, obsidian, ice, snow, lava | lava meets water, blue ice and soul soil, freezing, dripstone over a cauldron | cobble-gen, basalt-gen, ice, dripstone-lava, piston-feed |
| World eater, quarry, perimeter, bedrock breaker | TNT duper, flying machine, sweeper | tnt, tnt-duper, flying-machine |
| Duper farms: TNT, carpet, rail, sand, string | update order in a moving piston row; sand through an end portal | tnt-duper, carpet-duper, rail-duper, sand-duper |
| Storage, sorting, crafting, smelting | hopper filter, dropper line, crafter, furnace array, cart unload | sorter, dropper-line, crafter, furnace-array, cart-unload |
| Anything with a switch | doors, lamps, clocks, item and cart sensors | piston-door, extender, clock, note-target, rail-detector |

## Skills
Machines (stream B). "Run" is what is measured after building.

| Skill | Smallest example | Run: passes when |
|---|---|---|
| tnt | TNT at the end of a repeater line with a lever | lever on: lit after the line's delay, blast breaks the marked blocks |
| tnt-order | TNT beside a torch that is only dark when everything stands | stands unlit when the build is done |
| tnt-duper | the one in the owner's basalt farm, cut out of his file | not run: every block and state as designed, TNT last, nothing set off while building |
| carpet-duper | the six-block layout of minecraft.wiki; the observer's facing is not given there and was chosen here | not run: as tnt-duper |
| rail-duper | no fixture yet: no source with every block and facing was found; needs a blueprint from the owner | - |
| sand-duper | no fixture yet: same reason | - |
| flying-machine | slime, two observers, two pistons, one way | moves at least 8 blocks and keeps its shape |
| flying-honey | a honey half beside a slime half that does not stick | only the meant half moves |
| piston-door | 2x2 door, sticky pistons, hidden wires | opens and closes |
| extender | double piston extender | block moves two out and two back |
| observer-chain | five observers and a lamp | lamp blinks after the chain's delay |
| clock | comparator clock | counted pulses in a set time |
| note-target | note block seen by an observer; target block hit | both links switch a lamp |
| sorter | filter hopper, comparator, torch, two chests | only the filtered item ends up in its chest |
| hopper-line | chest, hoppers, chest | all items arrive |
| cart-collect | hopper cart under a floor on a rail | items from the floor end up in the chest |
| cart-unload | hopper under the rail empties the cart (part of cart-collect); a stop-and-go station is not made yet | - |
| rail-detector | round track: powered rails, curves, detector | cart goes round and the lamp blinks |
| dispenser | dispenser with bucket, arrow or bone meal | does the thing |
| dropper-line | droppers upward with a clock | items arrive higher up |
| crafter | crafter with a button line | makes the item |
| furnace-array | hoppers in, furnace, hopper out | smelted items in the chest |
| cobble-gen | lava, waterlogged stairs, one piston | three pushes: three cobblestone moved, the cell filled again |
| basalt-gen | lava, soul soil, blue ice, one piston | three pushes: three basalt moved, the cell filled again |
| ice | three water cells, the middle one open to the sky, piston below | water freezes, ice is pushed up, the water fills up again |
| dripstone-lava | lava, stone, pointed dripstone, cauldron | cauldron fills |
| portal | obsidian frame, lit | portal blocks stand |

Living things (stream A takes these; add rows as needed).

| Skill | Smallest example | Run: passes when |
|---|---|---|
| crops | farmland, water, four crops | planted, grows |
| cane | cane, observer, piston, water to a hopper | cane in the chest, the foot stays |
| stem | melon and pumpkin with a piston | fruit in the chest |
| plants-special | cactus, cocoa, berries, wart, vines, kelp, bamboo | each stays where placed and grows |
| trees | sapling with room above, bone meal | a tree stands |
| animals | pen with gate, two animals, feed | a young one |
| honey | hive, flowers, dispenser with shears or bottle | comb or honey collected |
| villagers | beds, work blocks, food | a young one; a trade |
| villager-farm | farmland, composter, hopper | crop items collected |
| iron | villagers, beds, scare, water, lava blade | iron in the chest |
| mob-platform | dark floor, trapdoors, water | a mob is moved to the pit |
| spawner | room round a spawner with a water floor | mobs reach the hole |
| drop-kill | shaft with a hopper floor | loot in the chest |
| water-flush | dispenser, water, channel | items reach the hopper, water goes back |
| bubble-lift | soul sand or magma column | item or mob rises or sinks |
| gold | portal blocks or magma floor, piglins | gold in the chest |
| raid, guardian | spawn floor and collection | command-spawned mob dies, loot collected |

## How a skill is proven
`fixtures/make-skills.mjs` writes `skill-<name>.litematic` and one entry in `fixtures/skills.json`: the commands that feed or start it
after the Printer is done, how long it runs, and what is measured. `logs/skills.sh [names]` builds and runs them side by side in one client and prints one table.

Entry: `{ "name", "feed": [commands], "ticks": n, "expect": [checks] }`; `{x,y,z}` in a command or check is a place in the fixture.

## Results
(filled from runs)
