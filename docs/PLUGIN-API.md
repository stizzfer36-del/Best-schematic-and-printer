# Plugin API

A plugin is a jar in `config/blueprintmod/workflows/` that is compiled against the package `blueprint.mod.api` alone. No game class and nothing else of the mod is needed.
Choose it with `@workflow use <id>` in `commands.txt`, or in `config/blueprintmod/workflows.json`.

Without compiling: a `.json` file with a list of steps in the same folder runs as a plugin too, see [WORKFLOW-FILES.md](WORKFLOW-FILES.md).

```
META-INF/services/blueprint.mod.api.WorkflowPlugin   one line: the name of your class
```

## How it runs

- `WorkflowPlugin.start`, `tick` and `stop` run on the game's thread. They only read and decide; they must come back at once.
- Work is done in an errand: `host.runErrand("name", maxTicks, actions -> ...)`. It runs beside the game and may wait. One errand at a time; `host.printerOn()` is true meanwhile.
- `host.lastErrandResult()` is what the errand returned. `error: ...` when it threw, `stopped: ...` when it was ended (time limit, stop key, death, a safety rule), `not started: ...` when it could not begin.
- Never catch `RuntimeException` or `Throwable` round calls of the API without throwing it on: the mod ends an errand that way.
- Every value a plugin gets is a copy. Ids are written `minecraft:stone`; `stone` means the same. A block state is written `minecraft:oak_log[axis=y]`.
- A wrong argument (unknown id, a radius out of bounds) throws `IllegalArgumentException`. Work that could not be done gives a `Result` with `ok` false and the reason in `why`.
- Older plugins go on working. All new methods have a default that throws `UnsupportedOperationException`; only an older host has none of them.
- When a plugin stops, its errand, listeners, reserves, dialogs and the task queue it started stop too.

Limits that hold for every plugin: the Printer has to be allowed here, only marked supply chests are opened, only natural ground, ore, wild trees and the plugins' own blocks are broken, finished blocks of the blueprint stay, players are never attacked and animals only for food, and money stays inside the player's limit for the build and above the reserve. What the character has not seen is unknown (`null`).

## Where each subject is

| Subject | In an errand (`WorkflowActions`) | Between errands (`WorkflowHost`) |
|---|---|---|
| body, blocks, survive | `body()` `blocks()` `survive()` | – |
| character, world | `me()` `world()` | `me()` `world()` |
| bag | `bag()` | `backpack()`, reads |
| recipes, crafting | `make()` | `recipes()`, reads |
| supply chests | `store()` | `stores()`, reads |
| prices and money | `market()`: reads, `buyForBuild` | `trade()`: reads, quote, buy, order, list |
| blueprint | `blueprint()` | `blueprints()`: reads, load, move |
| finished farms | `farms()` | `farms()`, reads |
| forecasts | `predict()` | `predict()` |
| memory | `memory()` | `memory()` |
| time, events, queue | `run()` | `control()`: also listeners |

## host

| Method | |
|---|---|
| `runErrand(kind, maxTicks, body)` | An errand with a time limit. `runErrand(kind, body)` has none. |
| `runBuildErrand(kind, maxTicks, body)` | An errand that may call `blueprint().build`. |
| `stopErrand(why)` | Ends the errand or build of this plugin; the plugin goes on. |
| `handOver(id)` | Ends this plugin and starts another, `ocean-build` for instance. The selected plugin stays selected. |
| `startPrinter()` | Builds the loaded blueprint as the menu does. |
| `loadState()` `saveState(text)` | A text of the plugin's own that outlives the game. |
| `status(text)` `log(text)` `reply(text)` `complete(text)` `stop(why)` | The line on the screen, the log, the end. |
| `sendCommand` `chat` `commandTree` `messageCount` `messagesSince` | Commands and chat. |
| `pluginId` `placementKey` `placementOrigin` `playerName` `printerOn` `printerStatus` `bag` `blueprintNeed` `count` | Reads from before. |

The methods straight on `WorkflowActions` (`supply`, `obtain`, `mine`, `smelt`, `survey`, `queuedBuildStock`, `depositAll`, `withdraw`, ...) are still there. `supply` and `obtain` get an item by any means the mod has. `excavate` now refuses a box with a supply chest or a finished part of the blueprint in it.

## body()

| Method | |
|---|---|
| `walkTo(p)` | Anywhere it can get to, with jumps, ladders and water. |
| `walkNear(p, within)` | Any place at most so far from there. |
| `follow(path)` | One place after the other. |
| `buildWayTo(p)` | Also bridges and pillars with dirt, which is written down as temporary. |
| `climbDown()` `escape()` | Down its own pillar; out of a hole. |
| `explore(blocks)` | Away from here over ground it sees, looking around. |
| `lastWay()` | What the last way was, or why there was none. |
| `lookAt(block)` `lookAt(block, face)` `lookAt(point)` `face(yaw, pitch)` `turnBy(yaw, pitch)` | Turn the view as the Printer does. |
| `track(entity, ticks)` | Keeps looking at something alive. |
| `target()` | What the crosshair is on. |
| `hold` `release` `releaseAll` `held` `jump` `stop` | Movement keys. Attack and use are left out on purpose: they would go round the rules of `blocks()` and `survive()`. |

## blocks()

| Method | |
|---|---|
| `mayBreak(p)` | Null, or why it must stay. |
| `breakBlock` `breakAll` `breakReachable` | One, a list, or what is in reach. |
| `excavate(a, b)` `quarryMarked()` | A box; the box the player marked. |
| `mineVein(ore, most)` `chopTree(log)` | A vein as it shows; a wild tree. |
| `sources(item, most)` | Where natural blocks give this item. |
| `collectDrops(near)` | Picks up what lies there. |
| `bestTool(p)` `breakTicks(p)` | The tool from the bag and the time with it. |
| `place(p, state)` `placeAll(blocks)` | From the bag, on faces a player could see. |
| `placeTemporary(p)` `removeTemporary()` | Dirt that is written down, and all of it away again. |
| `interact(p)` `tune(p, state)` | Levers, buttons, doors, repeaters, comparators, note blocks. |
| `pour(p, fluid)` `fillBuckets()` `fillCauldron(p, content)` | Water and lava, only where nothing runs out. |
| `till(p, path)` `plant(p, seed)` `harvest(crop)` | Farming. Harvest only in the marked area, and it is planted again. |
| `plug(hole)` `sealLeaks(opened)` | Against lava and water in the wall. |

## world()

| Method | |
|---|---|
| `block(p)` `seen(p)` `loaded(p)` | A block as it was last seen. |
| `nearby(radius, ids, most)` `tally(radius)` `reachable(ids, most)` | Seen blocks around. |
| `find(id, most)` `nearest(id)` | Seen blocks of a kind, however far. |
| `exposedFaces(p)` `groundHeight(x, z)` `lineOfSight(a, b)` `light(p)` | About a place. |
| `entities` `drops` `threats` `animals` | Living things and drops in sight. |
| `safePlaces(radius, most)` `hazards(radius, most)` | Where to stand and where not. |
| `timeOfDay` `dark` `raining` `thundering` `dimension` `lowest` `changes` | The world as a whole. |

## me()

`present` `feet` `at` `velocity` `yaw` `pitch` `health` `maxHealth` `absorption` `hunger` `saturation` `air` `armour` `worn` `effects` `xpLevel` `fallDistance` `onGround` `falling` `inWater` `inLava` `burning` `crouching` `sprinting` `dead` `held` `offhand` `reach` `attackCharge` `gameMode` `danger`. Ask `present()` first: without a world the others throw.

## bag()

| Method | |
|---|---|
| `stacks` `slot(n)` `totals` `count(id)` `find(id)` `freeSlots` `selected` `halfStacks` | What is where. |
| `free(id)` `heldByOthers(id)` `spare()` `reserved()` | What may be used, and what is spoken for. |
| `select(id)` `selectSlot(n)` `hotbar(ids)` | Into the hand; the bar for the coming work. |
| `move(from, to)` `moveSome(from, to, n)` `merge()` | Move, split, join. |
| `dropJunk()` | Only what the player listed as junk. |
| `wearArmour()` `holdTotem()` `offhand(slot)` | Equipment. |
| `reserve(items)` | Sets items aside for this plugin. |

## make()

| Method | |
|---|---|
| `recipe(id)` `craftable(id)` | The grid; how many can be made now. |
| `expand(wanted)` | Raw materials still missing for this. |
| `smeltedFrom(id)` `coalFor(n)` `smeltTicks(n)` | Furnace numbers. |
| `craft(id, additional)` `station(id)` | At a table near by or one it puts down. |
| `smelt(id, total)` | Waits at the furnace. |
| `startSmelting(id, total)` `collectSmelted()` | Loads up to 64 and goes on; later empties it. |

## store()

| Method | |
|---|---|
| `chests()` `totalStock()` `total(id)` `where(id)` | As last read. |
| `read(chest)` `readAll()` | Goes and looks; a double chest counts once. |
| `deposit(chest, id)` `withdraw(id, total)` `withdraw(totals)` | Ordinary stacks. |
| `mark(chest)` | Only a chest that a plugin put down itself. |

## survive()

| Method | |
|---|---|
| `eat()` `eat(id)` `huntFood()` `hunt(entity)` | Food. |
| `rest()` `shelter(roofed)` | Until health is back; a safe place in sight. |
| `fights()` `guard(ticks)` | Fighting, shield and retreat are the mod's own decision in the middle of any errand; this says whether they are on, and stands guard. |
| `missingFor(underground, want)` | What is missing for a trip. |
| `catchFall()` | Water bucket under the feet. |

## market() and trade()

| Method | |
|---|---|
| `closed()` | Null, or why the shop may not be used. |
| `price(item)` `prices()` `pricesReady()` | Per piece, from pages that were opened: lowest, median, the median before, best order, gone, expired, hours, `spread()`. |
| `balance()` `limitLeft()` | Money, and what is left of the player's limit. |
| `offers()` `answer()` | What the last look or purchase said. |
| `receipts(since, most)` `learned()` | The books; how this shop works. |
| `surplus()` `surplusReady()` | What the bag holds that nothing needs: not the loaded blueprint, no queued build, nobody's reserve, no tools or food. A large blueprint is counted first; until then it is empty and not ready. |
| `ways(item, count)` | The server's /sell, a listing, an open order: price, what is left after fees, how likely, and whether a plugin can start it. |
| `resale(item)` | Would buying it here to sell it again leave something: worth, not or unknown, with the reason. It only tells, it buys nothing. |
| `mostInto(item)` | The most that may still go into a thing that the loaded blueprint does not need. |
| `listings(since)` | The stacks the mod put up, with the price asked. |
| `proceeds(since)` | The balance before the first listing since then against the latest one, less what else is in the books. Null until the balance was read before and after: `askBalance()`. |
| `income(since)` | What each kind of work earned in an hour by what was sold: the time and money for those pieces, selling and fees counted in, unsold ones only named; and how much of that lasts when others buy no more than was seen. |
| `market().buyForBuild(item)` | In an errand: what the blueprint lacks of it, when buying while building is on. |
| `trade().busy()` `askBalance()` `quote(items)` | Between errands. |
| `trade().buy(items, cap)` | Never above the cap, the limit, the reserve or the highest price per piece that the player set. Every purchase counts against the limit before it is clicked. |
| `trade().order(item, n, each)` | A purchase order, where the player allows orders. Its full price stays counted against the limit, also when it did not go through. |
| `trade().list(item, price)` | One spare ordinary stack in the auction house. |
| `trade().sellSurplus(item)` | A stack out of `surplus()`, just below the listings that were seen; `""` takes what brings most. Same gates as `list`. |

After an order with `trade()`, a build of the same blueprint is only started while buying during the build is off: that buying does not see what the order took of the limit.

## blueprint()

| Method | |
|---|---|
| `files()` `loaded()` `materials()` `lacking()` | What there is. |
| `progress()` `missing(most)` `wrong(most)` `wantedAt(p)` `estimateSeconds()` | How far it is. |
| `checkSite(referenceY)` | Height, loaded chunks, room to stand. |
| `recordings()` `loadRecording(name, repeats, origin)` | Patterns of the latest recorded run. |
| `load(file, origin)` `moveTo` `rotate` `mirror` `layers` `area` | Not while something is built. |
| `canBuild()` `build(gather)` | Builds, repairs and goes on where it stopped. |
| `prepareGround()` | Digs away what stands in the way. |
| `compareSites(radius, most)` `useSite(site)` | The best places and turns near by, in an errand; `useSite` moves it there, also between errands. |
| `damage(extras)` `repair(extras)` | What a repair would do and take; takes out wrong blocks (ground, or kinds the blueprint uses) and builds what is missing. `extras`: also what stands in the blueprint's own air. |

## farms()

| Method | |
|---|---|
| `check()` | Compares the finished farm with its blueprint, watches it (45 seconds to 15 minutes) and counts what comes into marked chests. `why` names what is missing. |
| `parts(seconds)` | Whether every part moves as in the simulator. |
| `trace(from, to)` | Where the items get stuck. |
| `measured()` `last()` `scale(item, cost, hoursAway)` | What farms gave; whether one more module, more chests or selling comes next. |
| `payback(item, cost, hoursAway)` | After how many hours it has paid for itself, with a range; not known without a measurement and three sales. |

A duper is built to design and not judged: the answer says so, with `ok` false.

## predict()

`motion(keys, yaw, pitch, ticks)` `rest()` `walkTicks(p)` `turnTicks(...)` `breakTicks(block)` `placeSeconds(n)` `blasts()` `furnace(...)` `crafter(grid)` `dispenser(...)` `composterFull(...)` `ripe(...)` `cart(...)` `machine(p)`. Nothing is touched. Machines, carts and explosions are estimates.

## memory()

| Method | |
|---|---|
| `remember(name, at, note)` `place(name)` `places()` `forget(name)` | Named places of this world. |
| `skill(skill, about)` `skills()` `seconds(skill, about, n, estimate)` | Measured times and success. |
| `measured(skill, about, ok, pieces, seconds, cost)` | The plugin's own, kept as `plugin <id>: <skill>`. |
| `books(since)` | Money in and out, pieces moved. |

## run() and control()

| Method | |
|---|---|
| `tick()` `recent(most)` `doing()` | The clock, the latest events, the work at hand. |
| `run().age()` `ticks(n)` `until(test, most)` `waitFor(types, what, most)` `breathe()` | Waiting in an errand. |
| `control().on(types, listener)` | Told on the game's thread. Keep it short. |
| `tasks()` `currentTask()` `nextTask()` `addTask(...)` `removeTask(n)` `setPriority(n, p)` `startTasks()` `pauseTasks()` | The player's queue. It works while the plugin runs no errand. |
| `plan()` | What the top planner does, what comes next and why. Only the player starts it. |
| `retriesAfterDeath()` `retryAfterDeath(on)` | Go on after a respawn. |

Events fired today by `Senses`: BAG_CHANGED, HURT, DIED, RESPAWNED, HUNGRY (at 14, 6 and 0), SCREEN_OPENED, SCREEN_CLOSED, MESSAGE, DAY, NIGHT, WORLD_CHANGED, CROP_RIPE (seen crops within 16 blocks, every five seconds). The other types come from the parts that do the work.

## From another program

Lines in `config/blueprintmod/commands.txt` are answered in `replies.log`, one line each: `api <word> <JSON>`.

`@site compare [radius]` · `@site list` · `@site use <number>` · `@site ground` · `@repair [extras]` · `@plan start [money]` · `@plan next` · `@plan why` · `@plan stop` · `@farm check` · `@farm parts [seconds]` · `@farm trace <x y z> [x y z]` · `@farm scale [item] [cost]` · `@farm list` do what the menu's buttons do, with the same gates; their answers begin with `site:` and `farm:`.

`@api state` · `@api seen [block_id] [n]` · `@api skills` · `@api ledger [hours]` · `@api income [hours]` · `@api reserve` · `@api events [n]` · `@api tasks` · `@api prices <item_id>` · `@api resale <item_id>` · `@api places` · `@api blueprint`

## Two complete plugins

They are compiled against the API alone and run against stand-ins in `logs/core.sh`. No plugin has been run in the game yet.

- `java-mod/src/core-test/java/blueprint/example/StockedBuild.java`: ground, load from the chests, build, again until it stands; saved state, time limits, a listener.
- `java-mod/src/core-test/java/blueprint/example/IronShift.java`: mine, smelt beside other work, store, wait out the night, offer one spare stack.

## Items 49 to 99

| Item | Method |
|---|---|
| 49 move while scanning | `body().explore`, `WorkflowActions.survey`; the character also keeps looking during every walk |
| 50 pre-aim the next click | inside `blueprint().build`; by hand `body().lookAt(block, face)` |
| 51 cross a gap | `body().walkTo` (jump), `body().buildWayTo` (bridge) |
| 52 pillars and supports | `body().buildWayTo`, `climbDown`, `blocks().placeTemporary`, `removeTemporary` |
| 53 several blocks from one stance | `blocks().breakAll`, `breakReachable`, `excavate` |
| 54 back to the row after a crawl | inside `WorkflowActions.mine` |
| 55 follow a vein | `blocks().mineVein` |
| 56 keep the floor of the way out | inside `blocks().excavate`, `breakAll` |
| 57 natural wood | `blocks().sources("logs", n)`, `chopTree` |
| 58 exposed stone | `blocks().sources("cobblestone", n)`, `world().exposedFaces` |
| 59 check a site | `blueprint().checkSite` |
| 60 ready for a trip | `survive().missingFor` |
| 61 plug a leak or retreat | `blocks().sealLeaks` (shuts the leak, or else the opening itself), `plug`; walking away from lava only happens inside mining |
| 62 water bucket fall | `survive().catchFall` |
| 63 retry after respawn | `run().retryAfterDeath` with the queue |
| 64 to 66 react, shield, disengage | automatic in every errand when the player allows fighting: `survive().fights`, `guard` |
| 67 suitable tool | `blocks().bestTool`, `breakTicks`, `predict().breakTicks` |
| 68 join stacks, clear junk | `bag().merge`, `dropJunk` |
| 69 protect food and equipment | `bag().reserve`, `spare`; `store().deposit` and `trade().list` move ordinary stacks only |
| 70 expand recipes | `make().expand` |
| 71 furnace beside other work | `make().startSmelting`, `collectSmelted` |
| 72 bounded batch | `make().startSmelting(id, total)` |
| 73 reconcile storage | `store().readAll`, `totalStock` |
| 74 fetch from supplies | `store().withdraw` |
| 75 deposit stacks | `store().deposit` |
| 76 prepare terrain | `blueprint().prepareGround` |
| 77, 78 supports, temporary blocks | inside `blueprint().build` |
| 79 go on with a partial build | `blueprint().progress`, `missing`, `wrong`, `build` |
| 80 wheat beds | `blueprint().build(true)` with a bed blueprint; `blocks().till`, `plant` |
| 81 harvest and replant | `blocks().harvest` |
| 82 machine predictions | `predict().machine`, `furnace`, `crafter`, `dispenser`, `cart` |
| 83 to 86 unit prices, listings over time, spread, medians | `price`, `prices`: `lowest`, `gone`, `expired`, `spread()`, `median`, `medianBefore` |
| 87, 88, 93 bundle of lots, limits, affordable first | `trade().quote`, `trade().buy`, `limitLeft` |
| 89 purchase order | `trade().order` |
| 90 sell planned surplus | `surplus`, `ways`, `trade().sellSurplus`: as listings. The server's /sell screen is only worked by the built-in ocean workflow |
| 91 balance before and after a sale | `trade().askBalance` before and after, then `proceeds(since)`; `listings(since)` |
| 92 list a stack | `trade().list` |
| 94 gathering or buying | numbers only: `memory().seconds` and `trade().quote` |
| 95 recorded geometry | `blueprint().recordings`, `loadRecording` |
| 96 taught shop steps | used by every `trade()` call by itself; `learned()` tells them |
| 97 queue | `run().addTask`, `setPriority`, `startTasks` |
| 98 saved state | `host.loadState`, `saveState` |
| 99 ocean workflow | `host.handOver("ocean-build")` |

Not covered:

- **The server's /sell screen** has no call of its own: those steps are private to the built-in ocean workflow (`handOver("ocean-build")`). A listing cannot be taken down either.
- **54, 56, 77, 78, 96** have no method of their own: they happen inside the calls named above.
- **94** has no ready verdict: the comparison in the mod belongs to its own buying.
- Raw attack and use keys, sorting a chest, how much a chest can still hold, starting a fight and changing the player's speed settings are left out: the mod cannot do them, or they would go round its rules.
