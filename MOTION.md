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

## The motion model (`Model.java`)
It holds no movement numbers. A second body, never in the world and never seen, copies the whole state of the character and runs
the game's own player tick with the keys that are asked about. One copy takes about 0.3 ms, 20 ticks ahead about 1 ms.

**Checked without a client** (`logs/offline.sh`: the game's own player and block classes, no window, no server):
- 19 kinds of floor, 100 rounds of 20 ticks of random keys each: 1900 of 1900 rounds exact to the last tick.
- It gives the speeds that were measured in the real client earlier, to the second decimal: walk 4.32, diagonal 4.41, sprint 5.61,
  sprint diagonal 5.73, crouch 1.30, sprint-jump 6.97, walk-jump 3.82 (same time window), slides 0.26 / 0.33, jump 1.25 high, lands after 12 ticks.
- This shows that the copy is complete. It cannot show what a server adds: corrections, pushes, blocks that arrive late.

**Checked in the real client**
- One tick ahead, while the Printer jumped gaps and climbed (run 20261220035050): 5044 ticks, error 0.00000 in position and speed.
- 20 ticks ahead with random keys on the 19 floors (same run): right to the end in 141 of 152 rounds, but 9 of 19 floors had a round that went wrong, so that
  test **fails**. All 11 first errors listed fall on a tick where the character's sprint flag changed. Their usual size, 0.0294 on the ground and 0.0058 in the air,
  is exactly the 30 % sprint bonus. Likely cause: the server repeats the sprint state to the client a little late, and that overwrites a newer one
  when sprint is switched on and off quickly (the game's attribute message does delete and replace the bonus; the messages themselves were not recorded).
  At tick 20 those rounds were wrong by 0.02 to 0.1 blocks, once by 0.92 on stairs: that one began with exactly 0.2, the push a jump gets only while sprinting.
- So the Printer predicts anew from the real state in every tick and never relies on a 20-tick-old prediction.

Computed by the model, not measured in the client:

| Floor | Walk | Sprint | Sprint-jump | Slides on, walk / sprint | Jump height |
|---|---|---|---|---|---|
| Grass, stone | 4.32 | 5.61 | 7.13 | 0.26 / 0.33 | 1.25 |
| Soul sand | 2.51 | 3.26 | 3.17 | 0.03 / 0.04 | 1.25 |
| Honey | 2.51 | 3.26 | 2.36 | 0.03 / 0.04 | 0.38 |
| Slime | 1.19 | 1.54 | 7.98 | 0.02 / 0.03 | 1.25 |
| Ice, packed ice | 4.15 | 5.40 | 9.23 | 1.67 / 2.18 | 1.25 |
| Blue ice | 4.37 | 5.68 | 9.30 | 1.91 / 2.49 | 1.25 |
| Grass, speed II | 6.04 | 7.86 | 7.64 | 0.36 / 0.47 | |
| Grass, slowness I | 3.67 | 4.77 | 6.93 | 0.21 / 0.28 | |

Sprint-jump here is over four whole jumps; the 6.97 above was over ticks 16 to 40.

**What it changed.** The fixed slide of 2.2 times the last step was already right on normal floors: no gain there. On ice that number was
0.8 to 1.0 blocks off after 10 ticks; with the model the stop on ice took 2.34 s instead of 2.83 s, a sprint to an edge 1.77 s instead of 1.90 s (simulated, 20 tries each).
New with the model: jumps over gaps of 1 to 4, ladders, scaffolding, getting out of water, ceilings one and a half high, and noticing a push.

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

## Gathering, digging and mining: several things at once
Written without the game at hand: the decisions are tested (`logs/core.sh`), how it moves in a real client is not measured yet.

- **Where to stand** (`core/run/Stance`): ticks for the way, the turns and the breaking, shared by all blocks that spot reaches. What is in reach is always finished first. Within "vary" percent one is taken by chance.
- **Breaking while walking** (`OnTheWay`, `core/run/Together`): the button goes down when the crosshair is on a block of the work and it stays in reach and in view until it is gone, or when the walk ends where it can be reached. Asked again every tick: the usual checks, the right tool already in the hand, the crosshair still on it after the next step (from the model). Never the floor of the way.
- **Drops**: small bends in the way take them along (`Detour`, `Ways`); a section's drops are fetched before it is left.
- **The next place to stand**: its floor and the way to it are dug last.
- **Quarry and box**: lanes 5 or 6 wide, 3 layers deep, there and back, from the nearest corner (`Lanes`).
- **Side veins** (`SideVein`): size seen, amount still wanted, pickaxe left, the longer way home, room in the bag.
- **What was seen** is kept per world in `config/blueprintmod/mind/<world>/world-memory.json`, one entry per kind and 16x16x16 blocks. Gathering goes to a remembered place before it explores; several things are fetched in one round (`TripPlan`).
- **Mobs in the way** (`Hazards`): straight on, round them, or out of their sight for a while, whichever costs less in ticks and health.
- **Order of urgency** (`Urgency`, `Perils`): air, lava, fire, fall, low health, attacker, hunger, dark. All keys go up before another one takes over. Afterwards the block, the place and the tool are checked before the same work goes on (`Resume`).
- **Unknown ground** (`Explore`): no step onto what was not seen, beside a drop, into water, powder snow, berry bushes, cactus or dripstone. Only as far as health, food and daylight allow. The way back is remembered. At night to a lit roof near by, or ten blocks round itself.
- **Recording against the bot**: F9 also writes `blueprints/logs/compare.txt` and `patterns.json`. The bot's side comes from the lines "broke" and "pace" in `decisions.jsonl`, new from this version on. What a file does not hold is shown as not recorded.
