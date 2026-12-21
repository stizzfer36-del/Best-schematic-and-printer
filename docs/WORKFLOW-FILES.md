# Workflow files

A workflow is a text file with a list of steps. No compiling, no jar.

1. Put `my-work.json` into `config/blueprintmod/workflows/` (letters, digits, dots, `-` and `_` in the name).
2. In `config/blueprintmod/commands.txt`: `@workflow reload`, then `@workflow list`. It is there as `file:my-work`, or as `not loaded` with the place and the mistake.
3. `@workflow use file:my-work`, then `@workflow start` or the workflow button in the menu.

The file is read again at every start, so a change needs no reload. A file with a mistake does not start at all.
It runs as a plugin does: same permission, same chests, same money limits. It can sell, but not buy.

```json
{
  "about": "What the list of workflows shows",
  "steps": [
    { "mine": "raw_iron", "count": 64, "tries": 3 },
    { "smelt": "iron_ingot", "count": 64 },
    { "store": "iron_ingot" }
  ]
}
```

Two complete ones: [workflows/iron-shift.json](workflows/iron-shift.json), [workflows/build-and-check-farm.json](workflows/build-and-check-farm.json). Lines may end with a remark after `//`.

## Work

`count`: so many more. `have`: so many in the bag in the end. One of the two, 1 to 2304. What is there already is not fetched again.

| Step | |
|---|---|
| `{ "gather": "oak_log", "count": 64 }` | By any means but buying: gather, craft, smelt, from nature or the marked chests. |
| `{ "mine": "raw_iron", "count": 64 }` | Ore, by the name of what drops. |
| `{ "craft": "chest", "count": 2 }` | From what is in the bag. |
| `{ "smelt": "iron_ingot", "count": 64 }` | Waits at the furnace; gets raw material and fuel when they are missing. |
| `{ "fetch": "iron_ingot", "have": 64 }` | From the marked chests. |
| `{ "store": "iron_ingot", "into": [10, 64, -3] }` | All ordinary stacks of it. Without `into`: the first marked chest with room. |
| `{ "store": "everything", "except": ["torch"] }` | Tools, armour, food, buckets and one stack of each basic material stay in the bag. |
| `{ "build": "house.litematic", "at": [100, 64, 20] }` | Loads the blueprint and builds it. Without `at`: where it lies now, else in front of the character. `"loaded"`: the loaded one. `"get_material": false`: only from the bag and the chests. |
| `{ "repair": "loaded", "extras": true }` | `extras`: also takes away what stands in the blueprint's own air. |
| `{ "check_farm": "loaded" }` | Watches the finished farm and counts. A duper is built to design and not judged: that counts as a failure here. |
| `{ "sell": "surplus", "stacks": 2 }` | Puts up what nothing needs, or only one item: `"sell": "iron_ingot"`. Needs a price that was seen. |
| `{ "read": "money" }` `{ "read": "chests" }` | Asks for the balance; looks into every marked chest. |
| `{ "eat": true }` `{ "rest": true }` | Rest: until health is back. |
| `{ "go_to": [10, 64, -3] }` | Or the name of a remembered place. |
| `{ "wait_event": "CROP_RIPE", "of": "wheat" }` | Until it happens. The names are in [PLUGIN-API.md](PLUGIN-API.md) under `run()`; `of` may be left out. |

Every one of these takes also:

- `"within": "1h 30m"`: how long it may take. Usually two hours, at most a day. A bare number is seconds.
- `"tries": 3`: how often, ten seconds apart. Usually 2, at most 20; `wait_event` 1.
- `"on_fail"`: `"stop"` (usual), `"skip"`, or steps to do instead: `[ { "rest": true } ]`. After them it goes on with the next step.

`"on_fail": "skip"` beside `"steps"` at the top changes what is usual for the whole file.

## Time, choice and rounds

| Step | |
|---|---|
| `{ "wait": "10m" }` | |
| `{ "wait_for": "day", "within": "15m" }` | Until a condition is so. Too late is a failure. |
| `{ "if": "night", "then": [ ... ], "else": [ ... ] }` | `else` may be left out. |
| `{ "repeat": 5, "steps": [ ... ] }` | 1 to 10000 rounds. |
| `{ "until": "chests iron_ingot >= 256", "at_most": 20, "steps": [ ... ] }` | Asked before every round. `at_most` is usually 100; still not so after them is a failure. |
| `{ "say": "..." }` | A line in the log and in `replies.log`. |
| `{ "stop": "why" }` `{ "done": "text" }` | Ends the workflow. |

A file has at most 500 steps, eight deep; one run at most 100000 steps, all rounds together.

## Conditions

`"what < number"`, with `<` `<=` `>` `>=` `=` `!=`. `5k` is 5000, `2m` two million.

- About an item: `count iron_ingot` (bag), `chests iron_ingot`, `total iron_ingot` (both), `spare iron_ingot` (held for nothing else).
- `money`, `health` (20 is full), `hunger` (20 is full), `free_slots`, `level`, `minutes` (since the workflow began), `time` (0 to 23999), `built` (percent of the loaded blueprint), `farm_per_hour` (last check of the loaded farm).
- Alone: `day`, `night`, `raining`, `failed` (the work before this failed and was skipped or replaced).
- Together: `{ "all": [ ... ] }`, `{ "any": [ ... ] }`, `{ "not": ... }`.

What is not known counts as not so, and the log says that. `money` is known after `{ "read": "money" }` or once the balance was seen, `chests` and `total` after `{ "read": "chests" }`.

## Stopping and going on

After a stop, a failure, a death or a restart, Start goes on with the same step in the same world, and only for what is still missing. After the last step, `done` or `stop`, after a change to the file, or in another world it begins with the first step.
Where it was is in `file_my-work.json` in the same folder; deleting that also begins anew. Your own files must not begin with `file_`, nor have the name of a plugin's id: plugins keep their state there.
