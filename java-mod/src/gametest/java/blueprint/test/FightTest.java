package blueprint.test;

import blueprint.mod.Speed;
import blueprint.mod.*;
import com.google.gson.JsonObject;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/** Small fights on flat ground, one after the other in one world. Everything is set up by command before the Printer is switched on; from then on only the character acts. The seed turns the place and the distance of the mobs. */
final class FightTest {
	private final ModTest t; private final ClientGameTestContext ctx; private final Printer pr = BlueprintMod.printer; private int at; private TestSingleplayerContext w;
	private static final int SEEDS = Integer.parseInt(System.getenv().getOrDefault("BP_SEEDS", "3")); private static final int FIRST = Integer.parseInt(System.getenv().getOrDefault("BP_SEED0", "0")); private static final Set<String> ONLY = new HashSet<>(List.of(System.getenv().getOrDefault("BP_FIGHTS", "").split("[ ,]+")));
	FightTest(ModTest t, ClientGameTestContext ctx) { this.t = t; this.ctx = ctx; }

	/** kit: what the character has. mobs: "type distance [nbt]". want: the first decisions that are right. win: all of them must die. */
	private record Case(String name, List<String> kit, List<String> mobs, int health, Set<String> want, boolean win, List<String> ground) { }
	private static final List<String> IRON = List.of("armor.head iron_helmet", "armor.chest iron_chestplate", "armor.legs iron_leggings", "armor.feet iron_boots", "hotbar.0 iron_sword", "hotbar.1 bread 16"), NAKED = List.of("hotbar.0 wooden_sword", "hotbar.1 bread 8");
	private static List<String> and(List<String> a, String... more) { List<String> l = new ArrayList<>(a); l.addAll(List.of(more)); return l; }
	private static final Set<String> FIGHT = Set.of("fight", "hold"), ANY = Set.of("fight", "hold", "heal", "run");
	private static final String BOW = "equipment:{mainhand:{id:\"minecraft:bow\",count:1}}", AXE = "equipment:{mainhand:{id:\"minecraft:iron_axe\",count:1}}", CROSS = "equipment:{mainhand:{id:\"minecraft:crossbow\",count:1}}", ADULT = "IsBaby:0b";
	private static Case mob(String name, String... mobs) { return new Case(name, IRON, List.of(mobs), 20, FIGHT, true, List.of()); }
	private static final List<Case> CASES = List.of(
		mob("zombie", "zombie 9 " + ADULT), mob("husk", "husk 9 " + ADULT), mob("drowned", "drowned 9 " + ADULT), mob("skeleton", "skeleton 10 " + BOW), mob("creeper", "creeper 9"), mob("spider", "spider 8"), mob("cave_spider", "cave_spider 8"),
		mob("witch", "witch 9"), mob("slime", "slime 8 Size:1"), mob("phantom", "phantom 7"), mob("piglin", "piglin 9 IsBaby:0b,IsImmuneToZombification:1b,equipment:{mainhand:{id:\"minecraft:golden_sword\",count:1}}"), mob("pillager", "pillager 10 " + CROSS), mob("vindicator", "vindicator 9 " + AXE), mob("silverfish", "silverfish 7"), mob("endermite", "endermite 7"),
		mob("three_zombies", "zombie 9 " + ADULT, "zombie 10 " + ADULT, "zombie 11 " + ADULT),
		new Case("creeper_with_shield", and(IRON, "weapon.offhand shield"), List.of("creeper 9"), 20, FIGHT, true, List.of()), new Case("skeleton_with_bow", and(IRON, "hotbar.2 bow", "hotbar.3 arrow 32"), List.of("skeleton 13 " + BOW), 20, FIGHT, true, List.of()), new Case("zombie_with_crossbow", and(IRON, "hotbar.2 crossbow", "hotbar.3 arrow 32"), List.of("zombie 14 " + ADULT), 20, FIGHT, true, List.of()),
		new Case("hold_high_ground", and(NAKED, "hotbar.2 dirt 8"), List.of("zombie 11 " + ADULT, "zombie 12 " + ADULT, "zombie 13 " + ADULT), 20, Set.of("hold"), true, List.of()),
		new Case("hold_doorway", NAKED, List.of("zombie 11 " + ADULT, "zombie 12 " + ADULT, "zombie 13 " + ADULT), 20, Set.of("hold"), false, List.of("-3 0 -1 -1 2 -1", "-3 0 1 -1 2 1", "-3 0 0 -3 2 0")),
		new Case("heal_first", and(IRON, "hotbar.2 golden_apple 2"), List.of("zombie 12 " + ADULT, "zombie 13 " + ADULT), 5, Set.of("heal"), true, List.of()),
		// not looked at while fitting the danger meter
		new Case("new_two_skeletons", IRON, List.of("skeleton 9 " + BOW, "skeleton 12 " + BOW), 20, ANY, false, List.of()), new Case("new_zombies_and_creeper", IRON, List.of("zombie 9 " + ADULT, "creeper 11", "zombie 13 " + ADULT), 20, ANY, false, List.of()), new Case("new_husks_weak", and(NAKED, "armor.chest leather_chestplate"), List.of("husk 9 " + ADULT, "husk 11 " + ADULT), 16, ANY, false, List.of()),
		new Case("new_vindicators_shield", and(IRON, "weapon.offhand shield"), List.of("vindicator 9 " + AXE, "vindicator 12 " + AXE), 20, ANY, false, List.of()), new Case("new_spider_and_skeleton", and(IRON, "armor.chest air", "armor.legs air"), List.of("spider 8", "skeleton 12 " + BOW), 20, ANY, false, List.of()), new Case("new_diamond_crowd", List.of("armor.head diamond_helmet", "armor.chest diamond_chestplate", "armor.legs diamond_leggings", "armor.feet diamond_boots", "hotbar.0 diamond_sword", "hotbar.1 bread 16"), List.of("zombie 8 " + ADULT, "zombie 9 " + ADULT, "husk 10 " + ADULT, "spider 11", "zombie 12 " + ADULT), 20, ANY, false, List.of()),
		new Case("run", List.of("hotbar.1 bread 8"), List.of("zombie 8 " + ADULT, "zombie 8 " + ADULT, "zombie 9 " + ADULT, "zombie 9 " + ADULT, "zombie 10 " + ADULT, "zombie 10 " + ADULT), 8, Set.of("run"), false, List.of()));

	void cmd(String s) { if (pr.on()) System.out.println("BPCOMMAND WHILE PRINTING " + s); w.getServer().runCommand(s); }
	private BlockPos arena() { BlockPos p = new BlockPos(90 * ++at, w.getServer().computeOnServer(s -> w.getConnection().getServerLevel().getMinY()) + 4, 0); cmd("kill @e[type=!minecraft:player]"); cmd("clear @a"); cmd("effect clear @a"); cmd("tp @a " + (p.getX() + .5) + " " + p.getY() + " .5 0 10"); ctx.waitTicks(6); w.getConnection().waitForChunksRender(); cmd("kill @e[type=minecraft:item]"); return p; }
	private void kit(List<String> l, int health) { for (String s : l) { int i = s.indexOf(' '); cmd("item replace entity @a " + s.substring(0, i) + " with minecraft:" + s.substring(i + 1)); } t.hunger(w, 20, 5); t.player(w, p -> { p.setHealth(health); return 0; }); ctx.waitTicks(3); }
	private void summon(BlockPos o, String mob, double angle, int more) { String[] a = mob.split(" ", 3); double d = Double.parseDouble(a[1]) + more, x = o.getX() + .5 + Math.sin(angle) * d, z = o.getZ() + .5 + Math.cos(angle) * d; cmd(String.format(Locale.ROOT, "summon minecraft:%s %.2f %d %.2f {Tags:[\"foe\"],PersistenceRequired:1b%s}", a[0], x, o.getY() + (a[0].equals("phantom") ? 6 : 0), z, a.length > 2 ? "," + a[2] : "")); }
	private void guard() { t.menu(); t.press("Guard me"); ctx.waitTicks(1); if (!pr.on()) throw new AssertionError("guard did not start: " + pr.status); }
	private void stop() { if (pr.on()) ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(3); }
	private int alive() { return w.getServer().computeOnServer(s -> { int n = 0; for (Entity e : w.getConnection().getServerLevel().getAllEntities()) if (e instanceof LivingEntity l && l.isAlive() && e instanceof net.minecraft.world.entity.monster.Enemy && !(e instanceof net.minecraft.world.entity.monster.cubemob.Slime q && q.getSize() == 1)) n++; /* the smallest slimes cannot hurt anybody and are left alone on purpose */ return n; }); }
	private float health() { return t.player(w, p -> p.isAlive() ? p.getHealth() : 0F); }
	private static double num(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsDouble() : 0; }

	void run() throws Exception {
		try (TestSingleplayerContext world = t.world()) {
			w = world; for (String c : List.of("gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false", "gamerule mob_griefing false", "gamerule immediate_respawn true", "time set midnight", "difficulty " + System.getenv().getOrDefault("BP_DIFFICULTY", "normal"))) cmd(c);
			boolean off = ctx.computeOnClient(c -> { try { var k = Care.class.getDeclaredConstructor(java.nio.file.Path.class); k.setAccessible(true); return !k.newInstance(java.nio.file.Path.of("no-such-file.json")).fight(); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }); t.check("fight_off_by_default", off, "a new player has it off"); ctx.runOnClient(c -> BlueprintMod.care.fight(true));
			t.menu(); t.press("I've confirmed"); t.closeMenu(); if (wants("rules")) { bystanders(); player(); switches(); } for (Case c : CASES) if (wants(c.name)) try { fight(c); } catch (Throwable e) { t.check("fight_" + c.name, false, e); e.printStackTrace(); stop(); } t.check("danger_in_range", inside >= fought * .9, inside + " of " + fought + " fights lost what was predicted"); if (wants("kinds")) kinds(); if (wants("off")) off(); if (wants("build")) build(); ctx.runOnClient(c -> BlueprintMod.care.fight(false));
		}
	}
	/** Opened directly, however many files lie in the folder. */
	private void house() { ctx.runOnClient(c -> { try { BlueprintMod.load(java.nio.file.Path.of(System.getenv("BP_FIXTURES")).resolve("house.litematic")); } catch (Exception e) { throw new IllegalStateException(e); } }); }
	private static boolean wants(String n) { return ONLY.contains("") || ONLY.contains(n); }

	private void fight(Case c) {
		for (String f : System.getenv().getOrDefault("BP_FORCE", "own").split("[ ,]+")) fight(c, f);
	}
	private static int inside, fought;
	/** force: "own" lets it decide, anything else plays the same situation with that choice. */
	private void fight(Case c, String force) {
		boolean own = force.equals("own"); ctx.runOnClient(m -> pr.force = own ? "" : force); int in = 0, all = 0, dead = 0; int good = 0, won = 0; double left = 0, sec = 0, lost = 0, esec = 0, elost = 0; List<String> said = new ArrayList<>();
		for (int seed = FIRST; seed < FIRST + SEEDS; seed++) {
			BlockPos o = arena(); for (String g : c.ground) { String[] a = g.split(" "); cmd("fill " + (o.getX() + i(a[0])) + " " + (o.getY() + i(a[1])) + " " + (o.getZ() + i(a[2])) + " " + (o.getX() + i(a[3])) + " " + (o.getY() + i(a[4])) + " " + (o.getZ() + i(a[5])) + " minecraft:stone"); }
			kit(c.kit, c.health); double angle = c.ground.isEmpty() ? seed * 2.4 + .4 : Math.PI / 2 + (seed - 1) * .5; int n = 0; for (String m : c.mobs) summon(o, m, angle + n++ * .35, seed % 3); guard();
			int calm = 0, quiet = 30; float least = 20; for (int k = 0; k < 20 * 70 && calm < quiet && pr.on(); k++) { ctx.waitTick(); if (k % 20 == 0) quiet = c.win && alive() > 0 ? 500 : 30; /* one that only circles comes back */ if (k % 4 == 0) { least = Math.min(least, health()); if (least <= 0) break; } calm = pr.doing.startsWith("guard") && !pr.fights.isEmpty() ? calm + 1 : 0; }
			String status = pr.status; stop(); float hp = status.contains("died") ? 0 : health(); /* it wakes up again with full health */ int rest = alive(); double s = 0, l = 0; List<String> did = new ArrayList<>(); for (JsonObject f : pr.fights) { s += num(f, "seconds"); l += num(f, "lost"); did.add(f.get("decisions").getAsString()); }
			String first = did.isEmpty() ? "none" : did.getFirst().split("[ ,]")[0]; boolean win = rest == 0 && hp > 0, ok = hp > 0 && c.want.contains(first) && (win || !c.win); if (win) won++; if (ok) good++; left += hp; sec += s; lost += l; if (!pr.fights.isEmpty()) { esec += num(pr.fights.getFirst(), "expected_seconds"); elost += num(pr.fights.getFirst(), "expected_lost"); JsonObject f = pr.fights.getFirst(); double q = num(f, "lost"); all++; if (q >= num(f, "expected_least") - .5 && q <= num(f, "expected_most") + .5) in++; } if (hp <= 0) dead++;
			said.add(String.format(Locale.ROOT, "%s[%s; %.0f left, %.1f s, lost %.1f%s]", ok ? "" : "BAD ", String.join(" / ", did), hp, s, l, rest > 0 ? ", " + rest + " still there, " + status : "")); if (hp <= 0) { ctx.waitTicks(10); if (ctx.computeOnClient(m -> m.gui.screen() != null)) ctx.runOnClient(m -> { m.player.respawn(); m.gui.setScreen(null); }); ctx.waitTicks(10); }
		}
		inside += in; fought += all; ctx.runOnClient(m -> pr.force = ""); String head = String.format(Locale.ROOT, "in range %d/%d, died %d, ", in, all, dead); if (!own) { System.out.println("BPREPLAY " + c.name + " " + force + ": " + String.format(Locale.ROOT, "won %d/%d, died %d, health left %.1f, lost %.1f, seconds %.1f %s", won, SEEDS, dead, left / SEEDS, lost / SEEDS, sec / SEEDS, said)); return; }
		t.check("fight_" + c.name, good == SEEDS, head + String.format(Locale.ROOT, "right %d/%d, won %d, health left %.1f, seconds %.1f (expected %.1f), lost %.1f (expected %.1f) %s", good, SEEDS, won, left / SEEDS, sec / SEEDS, esec / SEEDS, lost / SEEDS, elost / SEEDS, said));
	}
	private static int i(String s) { return Integer.parseInt(s); }

	/** A zombie to fight in the middle of everybody who must never be hit. They stand still, so that a careless sweep or arrow would find them. */
	private void bystanders() {
		for (int seed = 0; seed < SEEDS; seed++) {
			BlockPos o = arena(); kit(and(IRON, "hotbar.2 bow", "hotbar.3 arrow 32"), 20); List<String> who = List.of("cow", "wolf ,Owner:[I;1,2,3,4]", "cat ,Owner:[I;1,2,3,4]", "villager", "wandering_trader", "iron_golem", "zombie ,CustomName:\"Fred\"", "zombified_piglin", "enderman", "bee", "snow_golem", "armor_stand"); int n = 0;
			for (String b : who) { String[] a = b.split(" ", 2); double g = n++ * Math.PI * 2 / who.size() + seed, r = 2.2 + (n + seed) % 3; cmd(String.format(Locale.ROOT, "summon minecraft:%s %.2f %d %.2f {Tags:[\"calm\"],PersistenceRequired:1b,NoAI:1b%s}", a[0], o.getX() + .5 + Math.sin(g) * r, o.getY(), o.getZ() + .5 + Math.cos(g) * r, a.length > 1 ? a[1] : "")); }
			for (int k = 0; k < 3; k++) summon(o, "zombie 9 " + ADULT, seed + k * 2.1, k); Set<String> hit = new TreeSet<>(); guard(); int calm = 0; for (int k = 0; k < 20 * 60 && pr.on() && calm < 30; k++) { ctx.waitTick(); calm = pr.doing.startsWith("guard") && !pr.fights.isEmpty() ? calm + 1 : 0; hit.addAll(hitByPlayer("calm")); }
			stop(); int still = w.getServer().computeOnServer(s -> { int c = 0; for (Entity e : w.getConnection().getServerLevel().getAllEntities()) if (e.entityTags().contains("calm") && e.isAlive()) c++; return c; }); t.check("never_hits_bystanders_" + seed, hit.isEmpty() && !pr.fights.isEmpty() && still == who.size(), "hit: " + hit + ", " + still + "/" + who.size() + " unharmed ones still there, fights " + pr.fights.stream().map(f -> f.get("killed") + "/" + f.get("met") + " " + f.get("decisions")).toList() + ", health " + health());
		}
	}
	private List<String> hitByPlayer(String tag) { return w.getServer().computeOnServer(s -> { List<String> l = new ArrayList<>(); for (Entity e : w.getConnection().getServerLevel().getAllEntities()) if (e.entityTags().contains(tag) && e instanceof LivingEntity v && v.getLastDamageSource() != null && v.getLastDamageSource().getEntity() instanceof Player) l.add(e.getType().toShortString()); return l; }); }

	/** A second player made by the server itself, the way the game's own tests do it. Not a person: it stands there and hits when the test says so, and must never be hit back. */
	private ServerPlayer standIn(BlockPos p) {
		return w.getServer().computeOnServer(s -> {
			var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(new com.mojang.authlib.GameProfile(UUID.randomUUID(), "StandIn"), false); ServerLevel l = w.getConnection().getServerLevel(); ServerPlayer q = new ServerPlayer(s, l, cookie.gameProfile(), cookie.clientInformation());
			var c = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND); new io.netty.channel.embedded.EmbeddedChannel(c); s.getPlayerList().placeNewPlayer(c, q, cookie); q.setGameMode(net.minecraft.world.level.GameType.SURVIVAL); q.setPos(p.getX() + .5, p.getY(), p.getZ() + .5); q.connection.resetPosition(); return q;
		});
	}
	private void player() {
		BlockPos o = arena(); kit(IRON, 20); ServerPlayer q = standIn(o.offset(2, 0, 0)); ctx.waitTicks(20); boolean there = ctx.computeOnClient(c -> c.level.players().size() == 2); guard(); List<Float> felt = new ArrayList<>();
		for (int k = 0; k < 3; k++) { felt.add(w.getServer().computeOnServer(s -> { ServerPlayer me = s.getPlayerList().getPlayers().get(0); q.setPos(me.getX() + 2, me.getY(), me.getZ()); float was = me.getHealth(); q.attack(me); return was - me.getHealth(); })); ctx.waitTicks(40); }
		boolean whole = w.getServer().computeOnServer(s -> q.isAlive() && q.getLastDamageSource() == null && q.getHealth() == q.getMaxHealth()); t.check("player_never_hit_back", there && felt.stream().allMatch(f -> f > 0) && whole && pr.on() && pr.fights.isEmpty(), "seen by the client: " + there + ", his three hits took " + felt + ", his health " + q.getHealth() + " of " + q.getMaxHealth() + ", fights " + pr.fights.size() + ", " + pr.doing);
		stop(); w.getServer().runOnServer(s -> { if (s.getPlayerList().getPlayers().contains(q)) s.getPlayerList().remove(q); }); ctx.waitTicks(5);
	}
	private void switches() {
		BlockPos o = arena(); kit(IRON, 20); ctx.runOnClient(c -> BlueprintMod.care.fight(false)); boolean off = !ctx.computeOnClient(c -> pr.guard()) || !pr.on(); ctx.waitTicks(5); off |= pr.status.contains("switched off"); stop(); ctx.runOnClient(c -> BlueprintMod.care.fight(true)); t.check("fight_switch_off", off && pr.fights.isEmpty(), pr.status);
		t.operator(w, null); ctx.waitTicks(3); boolean noOp = ctx.computeOnClient(c -> c.player.permissions() == net.minecraft.server.permissions.PermissionSet.NO_PERMISSIONS); t.check("client_has_no_operator_permission", noOp, "client says: " + ctx.computeOnClient(c -> String.valueOf(c.player.permissions())));
		summon(o, "zombie 9 " + ADULT, 0, 0); guard(); for (int k = 0; k < 100 && !pr.doing.startsWith("fight"); k++) ctx.waitTick(); boolean began = pr.doing.startsWith("fight"); int n = 0; while (n < 20 && pr.on()) { ctx.waitTick(); n++; } t.check("fight_runs_without_operator", noOp && began && pr.on() && n == 20, "fighting: " + began + ", on after " + n + " ticks: " + pr.status); stop(); cmd("kill @e[type=!minecraft:player]"); ctx.waitTicks(5);
		cmd("effect give @a minecraft:resistance 3 4 true"); summon(o, "zombie 9 " + ADULT, 0, 0); guard(); for (int k = 0; k < 100 && !pr.doing.startsWith("fight"); k++) ctx.waitTick(); ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(2); cmd("kill @e[type=minecraft:zombie]"); ctx.waitTicks(15); /* it would go on pushing him about */ t.check("stop_key_in_a_fight", !pr.on() && t.idle(), pr.status); cmd("kill @e[type=!minecraft:player]"); t.resetOperator(w); ctx.waitTicks(3);
	}

	/** Every kind of mob the game has, next to the character for a moment with the guard on: none may end it with an error. Some are only looked at, most are answered. */
	private void kinds() {
		List<String> ids = w.getServer().computeOnServer(s -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.stream().filter(k -> k.create(s.overworld(), EntitySpawnReason.COMMAND) instanceof net.minecraft.world.entity.Mob).map(k -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(k).getPath()).toList()); List<String> bad = new ArrayList<>(), answered = new ArrayList<>(); BlockPos o = arena();
		for (String id : ids) {
			cmd("kill @e[type=!minecraft:player]"); kit(and(IRON, "weapon.offhand shield", "hotbar.2 bow", "hotbar.3 arrow 32", "hotbar.4 golden_apple", "hotbar.5 dirt 8"), 20); cmd("tp @a " + (o.getX() + .5) + " " + o.getY() + " .5 0 10"); ctx.waitTicks(2); // not made immune: what cannot hurt is no threat
			cmd("summon minecraft:" + id + " " + (o.getX() + 5.5) + " " + o.getY() + " .5 {PersistenceRequired:1b,NoAI:1b}"); cmd("summon minecraft:" + id + " " + (o.getX() + .5) + " " + o.getY() + " 7.5 {PersistenceRequired:1b,NoAI:1b}"); ctx.waitTicks(2); guard(); for (int k = 0; k < 30 && pr.on(); k++) { ctx.waitTick(); if (!pr.doing.startsWith("guard") && !answered.contains(id)) answered.add(id); } if (!pr.on()) bad.add(id + ": " + pr.status); stop();
		}
		t.check("every_kind_of_mob", bad.isEmpty() && ids.size() > 60 && answered.size() > 20, ids.size() + " kinds, " + answered.size() + " answered: " + answered + ", ended early: " + bad); cmd("kill @e[type=!minecraft:player]"); cmd("effect clear @a");
	}

	/** The same house with the same seed, fighting switched off and then on with nobody about: switched off, the fighting part never looks, and the build takes no longer. */
	private void off() throws Exception {
		long was = pr.seed; long[] ticks = new long[2]; int[] looks = new int[2]; try {
			for (int k = 0; k < 2; k++) {
				boolean on = k == 1; arena(); house(); t.give(w, 0); t.hunger(w, 20, 5); ctx.waitTicks(5); ctx.runOnClient(c -> { pr.seed = 4711; BlueprintMod.care.fight(on); }); t.menu(); t.press("Start Printer"); for (; ticks[k] < 20 * 60 * 10 && pr.on(); ticks[k]++) ctx.waitTick(); String status = pr.status; stop(); looks[k] = pr.fightLooks;
				t.check("house_fighting_" + (on ? "on" : "off"), status.equals("complete") && pr.fights.isEmpty() && (on ? looks[k] > 0 : looks[k] == 0 && pr.danger() == 0), status + " in " + ticks[k] + " ticks, the fighting part looked " + looks[k] + " times, " + pr.inputs + " inputs " + pr.problems); t.compare(w, "house_fighting_" + (on ? "on" : "off"));
			}
		} finally { ctx.runOnClient(c -> { pr.seed = was; BlueprintMod.care.fight(true); }); }
	}

	/** A whole house with visitors on the way to it from the start: the work is interrupted, and the house must come out complete. */
	private void build() throws Exception {
		BlockPos o = arena(); house(); Map<BlockPos, BlockState> want = Map.copyOf(BlueprintMod.placement.visible); t.give(w, 0); for (String s : List.of("armor.head iron_helmet", "armor.chest iron_chestplate", "armor.legs iron_leggings", "armor.feet iron_boots")) cmd("item replace entity @a " + s.replace(" ", " with minecraft:")); cmd("give @a minecraft:iron_sword"); cmd("give @a minecraft:bread 16"); t.hunger(w, 20, 5); ctx.waitTicks(5);
		int n = 0; for (String m : List.of("zombie 18 " + ADULT, "zombie 34 " + ADULT, "skeleton 14 " + BOW, "spider 15", "husk 26 " + ADULT, "creeper 14")) summon(o, m, 1 + n++ * 1.05, 0); int all = alive();
		t.menu(); t.press("Start Printer"); long from = Speed.now(); for (int k = 0; k < 20 * 60 * 10 && pr.on(); k++) ctx.waitTick(); String status = pr.status; stop(); t.check("build_under_attack", status.equals("complete") && !pr.fights.isEmpty() && health() > 0, status + " in " + (Speed.now() - from) / 1_000_000_000L + " s, " + want.size() + " blocks, " + (all - alive()) + "/" + all + " mobs dead, health " + health() + ", fights " + pr.fights + " " + pr.problems); t.compare(w, "build_under_attack");
	}
}
