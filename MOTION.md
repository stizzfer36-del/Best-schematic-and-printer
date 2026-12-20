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
call 1400 better, and it makes the camera sharper. Careful mode turns at 360°/s.

## What the Printer does with that
- Walks short steps, sprints on clear stretches, sprint-jumps only on long clear ones, crouches at edges and at blocks that open.
- Looks at the next block while still walking, and clicks on the way when the crosshair really is on the right face.
- Changes the hotbar slot in the same tick as the click.
- Jumps to place a plant row that is above eye level, instead of building a step.
- Never places a block that shuts it in. If it is shut in anyway, it digs out through its own temporary blocks.
- Eats plain food when too hungry to sprint, if it carries any.

Each choice is written to `decisions.jsonl` with its reason and place. Each click is in `placements.jsonl` with the spot,
reach, walking speed, camera speed and ticks from choice to click.

Left out: holding the button (slower, see above), and bridging or pillaring as a way to travel (no build here needed it).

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
| Doors | two halves | one click, second half checked | house |
| Beds | two halves | not tested | no |
| Scaffolding | falls without support | not tested | no |
| Leaves | can decay | placed as "persistent" by hand | cane bay, with random growth switched off |
| Hoppers, chests, levers | open or switch when clicked | crouches first | cane bay, redstone |
