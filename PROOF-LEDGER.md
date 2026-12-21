# 0.8.2 integrated proof ledger

Updated 2026-12-20 by OpenCode. Current HEAD at recovery: `e6064fe3cc0d1db73218638009a25aead2959ac2`; `v0.8.1` remains the newest release. This is a working ledger, not a release claim.

| Requirement | Source / behavior under test | Acceptance check | Evidence now | Status |
|---|---|---|---|---|
| Preserve releases and recover WIP | `round2/base`, `git log`, tags, clean-tree check | HEAD and tag ancestry verified; no reset; no release overwritten | HEAD `e6064fe`; clean at inspection; `v0.8.0` and `v0.8.1` tags exist | **Verified** |
| Compile integrated 0.8.2 | `java-mod`, `logs/fast-facing.sh` disposable snapshots | Clean build from current committed source; no stale classes; `git diff --check` | Old `round2/build082.log` is an earlier failure; current source differs | **Unproven** |
| Test runner reports the actual game version | `runner/backends/local.mjs`, every client startup log | Requested `--mc` equals the actual version in the client startup log and run metadata; reject mislabeled runs | Runner now persists `actualMinecraft` from the client log and `worldSeed` from `BP_WORLD_SEED`; `fast-facing.sh` and `survival-suite.sh` reject mismatches. New 0.8.2 four-port run still pending. | **Harness fix compiled; four-port runtime unproven** |
| Stocked Litematic identity and count | `fixtures/regear.litematic`, `fixtures/creeper.litematic`, independent `logs/census.mjs` | Hash source files against originals; count every non-air state independently | Regear fixture = Downloads original, SHA-256 `42B5E871CC34035A3DC5B862C1E73CB15B17B9B1B5A2590B6646E34540A04444`, census 58; independent manifest `E5A6216EEB28C9AEE8D769C6ADE7AA0F6DBE1935D5FC0270A90823505C5C3A23`. Creeper fixture = Downloads original, SHA-256 `165861CADEB4E00BDF796FCABF88AC14C4AF14913ED470ABA51EA7F243D46BB4`, census 17,717 (Farm 16,800; Afk Zone 18; Storage 899); independent manifest `B36A9C5A170E4447F4B2E2B0CE688AE585F1C9E1E70D53D7D6B2D834BCB10F`. `round2/proof/` manifests match tracked independent fixture manifests byte-for-byte. | **Input verified; build unproven** |
| Stocked full Auto Regear | Existing `regear.litematic`; declared start stock; survival controls | Full 58 blocks exact-state readback; report missing/extra/state mismatches and scaffold damage; no smaller excerpt | Run `java-client-build-regear_litematic-mouse25-s1-20261220075259` is **mod 0.6.0**, not current WIP: 58/58; existing bounded extra scan empty; 426 reported game seconds / 234 wall seconds; 142 temporary helpers; 15 tile-entity payloads explicitly omitted. This is a historical lead, not accepted evidence for 0.8.2. | **Unproven on integrated WIP** |
| Stocked full Creeper Farm stress build | Existing 3-region `creeper.litematic` (17,717 non-air) | Complete all regions; independent server-world diff; no missing, extra, wrong-state/facing, leftover scaffold, or out-of-bounds damage; preserve/replay on timeout | File identity/count verified; no run exists | **Unproven** |
| Unstocked natural survival chain | `Survival.java`, `Gather.java`, `WildFarm.java` in a normal generated disposable world | One uninterrupted recorded path from spawn through food, stone, iron, diamond, wheat farm, natural growth, harvest/replant, Auto Regear, and gathering for/building a blueprint. No stocks, manual supply, teleport, block writes, forced growth. Record seed and actual version. | Seed 826 reached an 8/8 farm, then all four dry crops were age 0 at world ticks 4,187 and 6,188; `no-result` before harvest. Seed 827 failed 0/8. Site selection now requires natural water and checks marked supplies; integrated chain not rerun. | **Unproven / known failures** |
| Speedrun-style resource route | `Survival.exploreFor`, deeper `Gather.candidates`, axe recipes, `Fight.forage` | Measure resource yield, backtracking and game/wall time from empty inventory; verify stone/iron/diamond on actual generated terrain and actual 26.4.1 drop data | Animal hunting and isolated quarry tests pass. Deep cave scan/axe route compiled, but the latest controlled `gather` run (ID `java-client-gather-tiny_nbt-mouse25-s1-20261220181414`) failed its diamond milestone after only 2/3 test diamonds were collected; fixture support was added for rerun. Natural seeds do not yet prove iron/diamond. No village/loot or portal route yet. | **Unproven / WIP** |
| Passive-animal food | `Fight.forage`, `Survival.huntFood`, `Gather.food` | Real in-game attack, target animal dies, meat enters inventory, named/tamed/leashed animals remain, existing inventory/cursor preserved | New isolated 26.4.1 run `java-client-forage-tiny_nbt-mouse25-s1-20261220175708`: 5/5 assertions passed; meat 0→3, named cow alive, diamond sentinel 1, cursor empty. This used controlled setup, not the scored natural-world run. | **Isolated capability verified** |
| Crop boundary / harvest loop | `Gather.insideMarked`, `Gather.harvest`, `Survival.harvestAndReplant` | Mature crop outside A/B is untouched; in-bound wheat is harvested for real drops and replanted with a real click | Same isolated 26.4.1 run: outside mature crop stayed age 7, harvest refused; in-bound crop replanted at age 0. Natural growth chain still unproven. | **Isolated behavior verified** |
| No inventory loss/duplication | `Gather.java`, `Survival.java`, crafting/smelting and supply interactions | Snapshot item counts before/after each craft/smelt/fetch; reconcile consumed, crafted, mined and chest delta; cursor empty on every exit | 26.4.1 forage check preserved diamond sentinel/cursor; quarry diagnostic collected two test drops, found zero item entities left, and crafted 4 sticks. A later synthetic survival run mined two of three diamonds then left one drop unrecovered because the fixture had no floor under the vein; the fixture now adds support and asserts zero leftovers, but that correction still needs a rerun. Full craft/smelt/fetch accounting remains missing. | **Partially verified; rerun required** |
| Quarry and movement safety | `Gather.safe/ground/routeSafe`, `Model.danger`, `Track.unsafe` | Tests for lava, falls, mobs, fluids, unloaded edges; verify no action crosses marked bounds and no unintended world delta | 26.4.1 controlled `gather` run `java-client-gather-tiny_nbt-mouse25-s1-20261220180236` passed: quarry removed two test blocks, protected one remaining block/chest, and had 0 dropped item entities. Separate forage check proves out-of-bounds mature crop was refused. Lava/fall assertions remain helper predicates only; natural-risk movement remains unproven. | **Partially verified** |
| No stocked items in scored survival | `Printer.survive`, `Supply`, `WildFarm` | Empty non-equipment inventory at natural spawn; zero marked supplies, zero supply trips, no player `/give`, teleport or direct block writes in the scored phase | Initial inventory check exists; no explicit zero-supply-trip assertion; saved runs are incomplete | **Unproven** |
| Forecasts match actual Minecraft | `Forecast.java`, `Model.java` | For rails/carts, crafter, dispenser, furnace, composter, bone meal and explosion, record forecast then observe the real result and compare fields | Current `GatherCheck` tests forecast formulas and a cart path, not matching live outcomes. Independent offline class/data inspection found omitted TNT minecart/chain blasts, zero-exposure explosion damage underprediction, mixed-plank recipe false unknown, missing compostable items, Torchflower bonemeal error, incomplete furnace fuels/recipes, dispenser environment/redstone conditions, and cart mode/gamerule mismatches. | **Broken / incomplete; fix and add live comparisons** |
| Integrated Java ports | `versions/{26.2,26.3,26.4,26.4.1}.properties` and launch runner | Build each intended artifact; verify JAR manifest/SHA; launch test on each and assert Minecraft startup version; report coverage per port | 0.8.1 has artifacts for four ports. 0.8.2 coverage not yet proven. A focused 26.4.1 baseline is in progress. | **In progress** |
| One reproducible proof command | `logs/proof-082.sh` (to be implemented) | One command runs all non-destructive gates; preserves exact logs/metadata and exits nonzero on any failure | Existing `fast-facing.sh` covers four facing tests; `survival-suite.sh` covers only `wildfarm` and masks runner failure before parsing its JSON | **Missing / harness needs repair** |

## Evidence rules

- Every test record must include command, requested and startup Minecraft version, JAR SHA-256 where applicable, fixture SHA-256, actual world seed, result, log path, game time and wall time.
- Accelerated (`--speed 10`) runs are diagnostics unless explicitly labeled. Natural crop growth remains at vanilla `randomTickSpeed=3`; no `randomTickSpeed` boost or `/tick sprint` is permitted in the scored survival lane.
- Test setup may declare starting stock for the stocked lane. It must not place scored blueprint blocks or silently grant materials in the unstocked lane.
- A timeout is incomplete, never a pass. Preserve the world/run state and resume/replay only after recording what was preserved.
- A final-world proof must compare exact block states from an independent Litematic manifest to a server-side region snapshot, and compare the pre-run/final halo to detect out-of-bounds changes and temporary scaffolds.
- No 0.8.2 tag, release JAR in `dist`, push, or publication until all required gates pass. Existing releases stay untouched.

## Survival route methodology (reviewed, not yet proven)

- Minecraft speedrun guides treat early survival as a short route: gather a small wood/tool kit, get stone/iron from the nearest reachable source, collect food while moving, and prioritize high-yield village supplies (hay bales, carrots/potatoes, blacksmith/iron) instead of waiting at a crop. The Metacor guide is for 1.16.1; using only its route-selection principles, not its version-specific mechanics.
- The guide explicitly uses animal meat when available. For this mod, hunt only adult, unnamed, untamed, un-leashed food animals; use real mouse/key attacks, avoid hitting bystanders, collect the actual server drops, and count the inventory delta. Crops remain a separate required natural-growth milestone.
- Reuse this repo's `Planner.Flood`/`Printer.Job.walk` for safe reachability and `Fight.beat`/`Combat.weapons` for actual timed melee rather than introducing a second pathfinder. Do not globally classify passive mobs as enemies; passive hunting is only invoked by survival when food is needed.
- Reviewed Baritone `MineProcess.java` on its 26.3 branch as an established reference: stop when the requested quantity is met; keep known target locations; choose reachable/nearby goals; prefer exposed resources in legit mode; collect dropped items; blacklist inaccessible blocks and rescan incrementally. Its GPL-3.0/version-specific implementation will not be copied or added as a dependency; adapt only these engineering ideas to the existing 26.4.1 Planner and player-input gates.
- A long crop wait is not accepted as idle. The scored survival run must continue useful gathering/build work while natural crop growth proceeds, with actual random tick speed 3 and no command-forced growth.
- `gather` diagnostic run on source WIP: `java-client-gather-tiny_nbt-mouse25-s1-20261220180236`, actual Minecraft 26.4.1, fixture SHA-256 `4b6b6f19402b9f53c77af7d20c42d454cafe26b5fc594deb38ab6a137ed5f12e`, speed 10, 157 game seconds / 27 wall seconds. All 15 checks passed. This is controlled setup (teleport/setblock/give) and is **not** evidence for natural survival or forecast-vs-live matching. Logs: `round2/base/runs/<run-id>/`; result JSON SHA-256 `8FF201734AD1C8A7BA1B92E4B0ED9595AD8B0C87D80BE495029861BDA1D5488C`; client log SHA-256 `E67CC80A4419EB99236C370198090C0B01B969D92F331641773C015582E08B48`.
- Speedrun guide read: [Metacor Minecraft-Speedrun-Guide](https://github.com/Metacor/Minecraft-Speedrun-Guide), for 1.16.1. Reused high-level principles only: minimum useful wood/tool kit, stone/cave iron, gather food along the route, prioritize high-yield village/hay-bale supplies, and don't idle for crops. Also inspected Baritone's 26.3 `MineProcess.java`; use only its nearest known target, exposed resource, drop pickup, and inaccessible-target blacklist ideas. No Baritone dependency or GPL code copied.


# Full plan ledger (branch feature/09-full-plan, from 2026-12-21)

Three words are used. **Written**: the code is there and passes logs/nogame-check.py (own types and names; the game's API only as far as older code uses it). **Tested here**: the part without the game passes its checks in logs/core.sh. **Proven**: seen working in the game, with the run named. Nothing below is proven until a run is named.

| Part | Where | State | What the game still has to show |
|---|---|---|---|
| No overpaying for things that can be gathered | `Economy.worthBuying`, `Economy.perHour`, `Workflow` | Written, rule tested here (`EconomyTest`) | A scan with dear dirt and cobblestone ends in gathering, not buying |
| Water in the shared material list | `Tasks.buildNeeds`, `BlueprintAccounting.deficitsWithBuckets` | Written | Two queued builds with water: list shows 2 water buckets and the right number of fills |

## 0.9.0: everything else of the plan

Nothing below has run in the game. "Tested here" names the check in java-mod/src/core-test (logs/core.sh); the game side that calls it is only Written. An item becomes Proven only by a run in the game, with the test or log named here.

| Part (plan item, combination) | Tested here | Still to be shown in the game |
|---|---|---|
| Low health ends in a stop; hunting | - | ModTest `stops_when_health_does_not_come_back`, FoodHuntCheck `passive_hunt_food` |
| Counting what was spent | practice shops `count`, `hard`, ListingsTest, LedgerMoneyTest | small real purchases, orders and listings: count equals balance |
| Executor, one owner for each key (9, N32) | InputsTest | house build against 0.8.12: time, meal while walking, resuming after a fight |
| Movement corrections (N1), server timing (N29) | CorrectionsTest, LatencyTest | stops on ice; a delayed server |
| Better way kept (11, 18, N28, N30) | LearnTest | log lines "trying", "learned" without walking to and fro |
| Events, scoring, measuring (10, 11) | EventsMeterTest, ScoreTest | - |
| Checkpoints, nothing done twice (12, N33) | CheckpointsTest | disconnect after listing, /sell, order, furnace load, in mid chest move |
| Strips go on (N2) | StripsTest | stop in mid row, rejoin, "strip resumed" |
| Depletion, unseen ground (N3, N4) | TerrainTest, WorldTripTest | walks into unseen ground find something |
| Dropped gear (N5) | FallenTest | die in a queue job, a survival build, a workflow |
| Danger spots, expected loss (N6, N7) | AmbushStakeTest | goes round the spot the next night, does not turn back too often |
| Bag pressure, repair or replace (N8, N9) | UpkeepTest | joining two worn tools on a server |
| Several furnaces (N10) | BankTest | 200 pieces, stopped midway: all come out, none twice |
| Leftovers, income (N11, N25) | NetIncomeTest | `@api income` against the balance after real sales |
| Stock on its way, restocking (N12, N36) | LedgerReserveTest, MinimumsTest | a restock project gets and stores food and coal |
| Sorting chests (N13) | RebalanceTest | stacks move, leftovers go back |
| Farm check, line, scaling (17, N14-N17) | CommissionTest, SimRunTest | a real cane farm and a mob farm: "works" or "cannot judge" |
| Simulator (24) | tests in core/machine | rates against a real farm |
| Demand, listing price (N18, N22) | SeenTest, SeenListingTest | listings priced this way sell |
| Item variants (N19) | VariantTest | plain listings of the real server read as plain |
| Buy or order, order book (N20, N21) | PatienceTest, OrderBookTest | an order survives a restart and is fetched |
| Resale, limits (N23, N24) | ResaleTest, ExposureTest | - |
| Capital, payback (N26, N27) | CapitalTest | payback line of a farm with three sales |
| Changed screens (N31) | SignatureTest, practice shops | the real /ah and /order read as SAME from one purchase to the next |
| Projects, several together (16, N34, N35), top planner (19) | ProjectTest, QueueTest, DirectorTest | one press carries a world through several projects |
| Verified end product (N37) | FinishTest | one damaged build runs repair, clearing up, try-out, second look |
| Workflow files (13) | ScriptTest, ScriptPluginTest | both example files from start to end |
| Plugin API (5, 8, 49-99) | PluginApiTest | logs/client.sh newest |
| Ledger, market brain (14, 15) | LedgerReserveTest, AcquireTest, EconomyTest and others in core/market | a workflow from an empty bag to a finished platform |
| Safety on trips (25) | tests in core/run and core/plan | gathering at dusk, mining beside lava |

Known gaps: orders cannot be cancelled by the mod, only flagged; a supplies job does not wait for ordered goods by itself; spawner farms and everything with animals are "cannot judge"; the camera stands still while the window is not in front; logs of prices grow without limit; an ocean is only learned as impassable by a failed walk.

Names no older code uses, for the first compile: `net.minecraft.util.context.ContextMap` (GameBook), `Level.isRaining()/isThundering()` and `Entity.isInvisible()` (ApiWorld), `Player.experienceLevel` (ApiMe), `BlockPos.asLong(int,int,int)` (Plot), `Direction.getSerializedName()` (Forecast), `BlockPos.north()/east()/west()` (Survival), `Mirror.LEFT_RIGHT`, `Rotation.values()` (Plot, ApiBlueprint), `LongOpenHashSet.size()` (Sight).
