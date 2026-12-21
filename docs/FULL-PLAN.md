# Full plan: who builds what, and the rules

Branch feature/09-full-plan. Built in the cloud, where the game's files are not at hand. Item numbers 1-99 are the owner's list, N1-N37 the combinations that need new code (docs/combinations.html, in order).

## How the code is laid out

```
blueprint.mod.api        what plugins and workflow files see. No game classes in signatures.
blueprint.mod.core.*     decisions, numbers, books, memory. Plain Java + gson, NO game classes. Tested by logs/core.sh.
  core.run    events, measuring, input ownership, checkpoints, scoring, learning, world memory, workflow files
  core.market quotes, depth, demand, ledger, orders, capital
  core.plan   recipes, reserves, storage, food, loadout, furnaces, stock
  core.project job graph, projects, supply chain, top planner
  core.machine farm checks, item lines, simulator
blueprint.mod            the game side: thin, asks core what to do and does it with Printer.Job
Mind                     the one place all parts share: meter, events, ledger, reserve, here (folder of this world)
```

## Rules for the code

- Decisions go into core with a test (class ending in Test with a main, checks from core/Check.java). The game side only reads the world, asks core, and moves.
- Everything decided in core really gets CALLED from the game side. A core class nobody calls is not done.
- Game API: use only names older code already uses. If something new is unavoidable, list it in your report (class.member, file) so that the PC checks it. Never reflection to get round it.
- The job thread: everything that touches the character runs inside a Printer.Job (see Printer: tick(), until(), breathe(), hold/release, look, reach, say). Long loops call j.breathe(). Stopped and Halt are never swallowed. What a method holds it releases, also when it throws.
- Never block or write big files on the game thread each tick. Files through core.Disk.
- Saved files must load when a field is missing, and older saved states must still work.
- Match the style around you; compact is fine, but new code is easier to check with one statement per line. Short comments in plain words that say why.
- No new dependencies. No reformatting of old code. No unrelated changes.
- Behaviour that is new and risky for a running build is chosen by the numbers (Meter guesses) or falls back to the old way when core has no answer. The old way stays reachable.

## The owner's standing rules

- One merged mode, fast and smooth; small mistakes stay; routes and timing vary.
- Build object by object, not in layers. Place only on faces a player could see.
- Mining uses no torches and needs no totem.
- Dupers are built to design; nothing judges whether one works. Machine checks skip dupers and say "built to design, not judged".
- Animals and players that are not hostile are never attacked first. No automated fighting against real players.
- Existing permission gates stay exactly as they are: none removed, none added, none widened. Plugins and workflow files go through the same gates and money limits.
- Nothing whose purpose is to hide automation from a server's anti-cheat.
- Money: never spend beyond the player's limits (Purse, Economy.RESERVE). An uncertain payment is settled before the next one.

## Checks before handing over

1. `logs/core.sh` passes.
2. `python3 logs/nogame-check.py` prints 0 findings (or each one is explained).
3. Read your own diff once as if it were somebody else's.

## Parts and the files each may change

| Part | Items | May change (besides new files of its own) |
|---|---|---|
| money | 30-39, 45 (money side), 47 (money side), 83-94, 96; N9 N11 (value side), N18-N27, N31; market problems 1-8 of docs review | Economy, Workflow, Shop, ShopHands, shop/*, Market, MarketStats, MarketActions, MarketScreen, Sell, ScreenControl; core/market |
| stock | 10-12, 16-24, 28, 29, 60, 67-75, 80, 81; N8, N10-N13, N36 | Survival, Supply, WorkflowStorage, Recipes, BlueprintAccounting, Care, Ready; core/plan |
| motion | 1-8, 13-15, 40, 41, 49-51, 53-59, 61-66, 95; N1-N7, N28, N32; plate 25 | Moves, Gather, Miner, Excavate, HarvestPlan, Pick, Sight, Routes, Track, Fight, Danger, Shaft, Demonstration; core/run/{Inputs,Together,WorldMemory,Patterns,...} |
| build | 9, 25-27, 46, 48, 52, 76-79; item 16 inside Printer; N37 (site, cleanup, access); the hotbar and executor hooks inside Printer | Printer, Things, Placement, SiteCheck, Steps, Planner, Parts, Paste |
| api | plate 8-13: plugin API for all of 49-99 and the API lists, workflow files (JSON), event source, checkpoints; N29, N30, N33 | api/*, WorkflowPlugins, CommandInbox, BlueprintMod, Permission is NOT changed; core/run/{Script,Checkpoints,Learn,Latency,Score} |
| projects | 42-48, 97-99; N34, N35; plate 16, 19; shared stock plan to staging | Tasks, TaskScreen, MenuScreen, HudPanel; core/project |
| machines | 82; N14-N17; plate 17, 24 (simulator with mobs, TNT, carts, machines) | Forecast, Model.machine() only; core/machine |

Need something in a file of another part? Say so in your report as an exact request (method, signature, what it does); do not edit it.
Shared and already there: core/{Cell,Disk}, core/run/{Events,Meter}, core/plan/Reserve, core/market/Ledger, Mind. Change these only by adding.
