# How the Printer moves, and the numbers behind it

All numbers were measured in the real Java 26.4.1 client at 20 ticks per second (`--test motion`, plain key presses, no Printer).
**They are Java numbers only.** Nothing here was measured on Bedrock.

## Measured
| What | Value |
|---|---|
| Walk, also sideways and backwards | 4.32 blocks/s |
| Walk diagonally | 4.41 |
| Sprint / sprint diagonally | 5.61 / 5.73 |
| Sprint and keep jumping | 6.97 |
| Walk and keep jumping (slower than sprinting) | 3.82 |
| Crouch | 1.30 |
| Time to 95 % speed | 4 ticks |
| Slides on after the key is up, walk / sprint | 0.26 / 0.33 blocks |
| Jump height, open / under a 3-high roof / under a 2-high roof | 1.25 / 1.20 / 0.2 blocks |
| Jump lands after, open / 3-high roof | 12 / 11 ticks |
| Crouching at an edge | stops 0.01 before it |
| Speed on slabs | same as full blocks |
| Held right-click / separate clicks, 60 ticks | 14 / 26 blocks |

Gap jumps, taking off 0 to 1.2 blocks before the last possible point in steps of 0.2 (run 20261220001917):

| Gap | Walking | Sprinting |
|---|---|---|
| 1 block | all 7 land | all 7 land |
| 2 | the last 3 | all 7 |
| 3 | none | the last 5 |
| 4 | none | only the very last |

Turning speed, same house, one run each: 540°/s 87 s, 900°/s 82 s, 1400°/s 72 s. 900 is used: one run each is too few to
call 1400 better, and it makes the camera sharper.

## What the Printer does with that
- Walks short steps, sprints on clear stretches, sprint-jumps only on long clear ones, crouches at edges and at blocks that open.
- Looks at the next block while still walking, and clicks on the way when the crosshair really is on the right face.
- Changes the hotbar slot in the same tick as the click.
- Jumps to place a plant row that is above eye level, instead of building a step.
- Never places a block that shuts it in. If it is shut in anyway, it digs out through its own temporary blocks.
- Eats plain food when too hungry to sprint, if it carries any.

Each choice is written to `decisions.jsonl` with its reason and place. Each click is in `placements.jsonl` with the spot,
reach, walking speed, camera speed and ticks from choice to click.

- Builds a free-hanging deck crouched, leaning out over the edge (bridge fixture: 57/57 in 33 s, no temporary blocks, one run;
  the old way was stopped at 44 s with 47 placed and 8 temporary blocks, so its full time is not known).

- A platform above reach: up once on one pillar, stays on top, places outward and backwards, comes down once, removes the pillar.
- Scaffolds start small: a jump first, then the lowest pillar that may work, one block higher when the click fails, stairs last.
- From up there it first does everything else in the same machine it can reach, grows the pillar for what is higher, and comes
  down once.
- Temporary blocks stay while anything within 4 blocks may still need them. They go in one round: before water or lava is poured,
  before one is closed in, when the dirt runs short, or when nothing near needs them. Logged as "scaffold grows" and "scaffold goes".
- A block that could not be planned is tried again only after something within 2 blocks of it changed.
- Goes back to the cells of its route when it drifts off a straight line it cuts, and gives up a step after 20 ticks without getting nearer.
- In reach of one spot it goes round one way instead of back and forth, and leaves the camera where it is when the work is in view.

Left out: holding the button (slower, see above), and bridging or pillaring only as a way to travel.

## Speed profiles (`Feel.java`, saved in `config/blueprint-feel.json`)
| | gait | turn °/s | smooth ms | ticks between clicks | rest ticks | looks ahead | vary | ticks per move in the inventory |
|---|---|---|---|---|---|---|---|---|
| calm | walk | 360 | 120 | 4 | 2 | 0 | 10% | 6 |
| normal | sprint | 540 | 80 | 2 | 2 | 3 blocks | 10% | 4 |
| fast (default) | sprint and jump | 900 | 40 | 0 | 0 | 4 blocks | 10% | 3 |

All profiles place the same way: in a flow, each block checked against the server's answer, wrong ones taken out and placed again.
House, 174 blocks, one run each: fast 63 s, normal 80 s, calm 84 s. The old careful mode took 288 s.

Own values: getters and setters of the same names in `printer.feel`; `printer.pick(profile)` chooses.
The turning formula, computed at 60 pictures a second: no turn goes past its end; a 45° turn settles in 317, 233 and 167 ms
(before: 267 ms calm, 133 ms fast). Smoothing softens small turns only a little; long fast turns are as sharp as before.

## Not the same way every time (`Routes.java`)
Finds up to 9 ways, gives each a time in seconds, and takes one by chance among those at most "vary" percent slower than the
best. Used cells and jumps are less likely, a step that failed is left out until something is built. Same seed, same choices
as long as the situations are the same. The extra seconds for jumps, drops, corners and edges are estimates; every trip logs
expected against walked. Every choice is in `decisions.jsonl` ("choice"). 0 = always the best.

## Blocks that change after the click
| Block | What the game does | What the Printer does | Checked in the real game |
|---|---|---|---|
| Plain rails | bend towards a neighbour with a free end | lines from one end; open ends last | curves and slope (reactions), 418 in the cane bay |
| Powered rails | never curve | same order | 398 in the cane bay |
| Chests | join with a neighbour | first half single, second half joins | one double, one single (reactions) |
| Sand, gravel | fall | waits for the block below | reactions |
| Redstone wire, fences | connect to neighbours | checked when finished | reactions |
| Observers, pistons | face away from or towards the player | picks a spot that gives the right way; keeps that spot open | redstone, cane bay |
| Pistons next to power | can push at once | only the farm's own layout was tested | cane bay |
| Slime | moves with a piston | placed after what it rests on | cane bay |
| Waterlogged slabs | water runs out of an open side | pours only when all sides are closed | 200 in the cane bay |
| Sugar cane | needs water beside the block below | waits for the water | cane bay |
| Doors | two halves, hinge follows the neighbour | one click, second half checked; double doors get both hinges | house, furniture |
| Beds | head lands one block further on, as the player looks | looks the right way, never stands where the head lands | 54-block furniture fixture, both speeds |
| Scaffolding | clicked crouched it goes on the clicked side, standing it goes on top of the column or ahead | works out the spot by the game's own rule | furniture, both speeds |
| Leaves | can decay | placed as "persistent" by hand | cane bay, with random growth switched off |
| Hoppers, chests, levers | open or switch when clicked | crouches first | cane bay, redstone |

## Mistakes on purpose (off unless switched on)
Three kinds: looks a little past the block and comes back; holds a key a moment too long at a stop and steps back; clicks into
the air a moment early. 12 to 24 s apart, never the same kind twice running, never on a platform, a pillar or at an edge. Only
in single player, in a LAN world you opened, or on a server where you are operator; everywhere else the switch does nothing and
the menu says why.
Logged in `decisions.jsonl` as "mistake on purpose".
