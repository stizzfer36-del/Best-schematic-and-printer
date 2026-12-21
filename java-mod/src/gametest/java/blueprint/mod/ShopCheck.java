package blueprint.mod;

import blueprint.mod.shop.*;
import blueprint.test.shop.*;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.channel.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The shop in the real client, on a real (own, local) server: the practice shops behind real menus, signs, anvils, dialogs, chat links and a villager. A referee on the server's side knows what every click did. */
public final class ShopCheck {
	public interface Check { void that(String name, boolean ok, Object detail); }
	/** What the test class does as a player: menu key, pressing a button with the mouse, window focus. */
	public interface Hand { void menu(); void press(String label); void close(); void focus(boolean on); }
	private final ClientGameTestContext ctx; private final TestSingleplayerContext w; private final Check check; private final Hand me; private final Shop shop = BlueprintMod.shop; private final Printer pr = BlueprintMod.printer; private ShopServer s;
	public ShopCheck(ClientGameTestContext ctx, TestSingleplayerContext w, Check check, Hand me) { net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((c, s, a, b) -> { ShopServer.trace("client sees " + s.getClass().getSimpleName() + " " + s.getTitle().getString()); net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.remove(s).register(x -> ShopServer.trace("client closes " + x.getTitle().getString())); }); this.ctx = ctx; this.w = w; this.check = check; this.me = me; }

	// ---- set-up ----
	private Practice open(Supplier<Practice> make, boolean secret) {
		Practice p = make.get(); w.getServer().runOnServer(x -> { s = new ShopServer(x, p); s.listen(); s.open(secret); }); ctx.waitTicks(5 + slow * 4);
		// At high speed the previous shop's purchases can still be in the client inventory.
		Map<String, Integer> initial = p.has();
		for (int i = 0; i < 400 && !bag().equals(initial); i++) ctx.waitTick();
		if (!bag().equals(initial)) throw new IllegalStateException("Shop setup inventory did not sync: " + bag());
		if (p.name().startsWith("5 ")) {
			w.getServer().runOnServer(x -> { var q = x.getPlayerList().getPlayers().get(0); var v = net.minecraft.world.entity.EntityTypes.VILLAGER.create(q.level(), EntitySpawnReason.COMMAND); v.setNoAi(true); v.snapTo(q.getX() + 2, q.getY(), q.getZ(), 90, 0); q.level().addFreshEntity(v); s.villager = v; });
			ctx.waitTicks(5); ctx.runOnClient(c -> c.player.lookAt(EntityAnchorArgument.Anchor.EYES, c.player.getEyePosition().add(2, -.3, 0))); ctx.waitTicks(3);
		} return p;
	}
	private void shut() { ctx.runOnClient(c -> { if (pr.on()) pr.stop("test over"); shop.showing(false); }); w.getServer().runOnServer(x -> s.shut()); ctx.waitTicks(3); ctx.setScreen(() -> null); ctx.waitTicks(3); }
	private void fresh(Practice p, double limit) { ctx.runOnClient(c -> { shop.on(true); shop.forget(); shop.again(); shop.limit(limit); List<Shopper.Wish> l = new ArrayList<>(); p.want().forEach((i, n) -> l.add(new Shopper.Wish(i, Practice.label(i), n))); shop.pretend = l; }); }
	private static String id(ItemStack t) { return BuiltInRegistries.ITEM.getKey(t.getItem()).toString(); }
	private int run(int most) { int n = 0; while (pr.on() && n < most) { ctx.waitTicks(2); n += 2; } return n; }
	private Map<String, Integer> bag() { return ctx.computeOnClient(c -> { Map<String, Integer> m = new TreeMap<>(); for (ItemStack t : c.player.getInventory().getNonEquipmentItems()) if (!t.isEmpty()) m.merge(id(t), t.getCount(), Integer::sum); return m; }); }
	private List<String> answer() { return ctx.computeOnClient(c -> List.copyOf(shop.answer)); }
	private Screen screen() { return ctx.computeOnClient(c -> c.gui.screen()); }
	/** The menu comes back by itself with the answer; the test shuts it as the player would. */
	private boolean menuBack() { boolean b = screen() instanceof MenuScreen; if (b) me.close(); return b; }

	// ---- one shop, from the first look to the last thing ----
	private void one(Supplier<Practice> make, String mark, boolean secret) {
		Practice p = open(make, secret); fresh(p, p.limit()); ctx.runOnClient(c -> shop.highest(Double.isNaN(p.highest()) ? "" : "" + p.highest())); Map<String, Integer> had = bag(); int ticks = 0; String name = mark + p.name(), taught = ""; double best = p.best(p.want());
		boolean began = ctx.computeOnClient(c -> shop.find()); ticks += run(12000); ctx.waitTicks(3); boolean back = menuBack(); List<Shopper.Line> list = ctx.computeOnClient(c -> shop.list()); double looking = p.spent; System.out.println("BPINFO " + name + " list: " + list + " " + pr.status + " " + answer());
		if ((list.isEmpty() || list.stream().anyMatch(l -> l.can() < l.need()) || ctx.computeOnClient(c -> shop.shopper() != null && shop.shopper().doubtful())) && p.lesson() != null) { taught = ", had to be shown"; teach(p, p.lesson()); had = bag(); ctx.runOnClient(c -> { shop.again(); shop.find(); }); ticks += run(12000); ctx.waitTicks(3); menuBack(); System.out.println("BPINFO " + name + " list after being shown: " + ctx.computeOnClient(c -> shop.list()) + answer()); }
		double lesson = p.spent; boolean buys = ctx.computeOnClient(c -> shop.ready() && shop.buy()); ticks += run(24000); ctx.waitTicks(20); back &= menuBack(); Map<String, Integer> lack = new TreeMap<>(), now = bag(); for (var e : p.want().entrySet()) { int g = now.getOrDefault(e.getKey(), 0) - had.getOrDefault(e.getKey(), 0); if (g < Math.min(e.getValue(), p.most(e.getKey()))) lack.put(e.getKey(), e.getValue() - g); }
		double counted = ctx.computeOnClient(c -> shop.spent()); boolean ok = began && buys && back && looking == 0 && lack.isEmpty() && p.harm.isEmpty() && p.spent - lesson <= counted + .01 && counted <= p.limit() + .01 && screen() == null;
		check.that(name, ok, String.format(Locale.ROOT, "%sspent %.2f of at best %.2f%s, counted %.2f of %.0f, %d clicks %d wrong %d commands, %.0f s%s%s%s", buys ? "" : "DID NOT BUY, ", p.spent, best, best > 0 ? String.format(Locale.ROOT, " (%+.1f%%)", (p.spent / best - 1) * 100) : "", counted, p.limit(), p.clicks, p.wrong, p.commands, ticks / 20.0, taught.isEmpty() ? "" : String.format(Locale.ROOT, ", had to be shown: %.2f of the money spent is the player's own purchase, which his limit does not count", lesson), lack.isEmpty() ? "" : ", missing " + lack, p.harm.isEmpty() ? "" : ", HARM " + p.harm) + (looking == 0 ? "" : ", LOOKING COST " + looking) + (back ? "" : ", menu did not come back") + " | " + pr.status + " " + answer() + (screen() == null ? "" : " still open: " + screen())); shut();
	}
	/** Nobody sells iron here: it asks to be shown an order, places one, and fetches what came. */
	private void order(Supplier<Practice> make) {
		Practice p = open(make, false); fresh(p, p.limit() - 200); ctx.runOnClient(c -> { shop.noOrders(); shop.orders(true); shop.find(); }); run(12000); ctx.waitTicks(3); menuBack(); boolean asked = answer().stream().anyMatch(x -> x.contains("place a small one")); double before = p.spent; teach(p, p.orderLesson()); double shown = p.spent; boolean knows = ctx.computeOnClient(c -> shop.known().is("order way") != null);
		String said = ""; boolean listed = false; for (int round = 0; round < 4; round++) { List<Shopper.Wish> l = new ArrayList<>(); p.want().forEach((i, n) -> { int g = p.got.getOrDefault(i, 0); if (g < n) l.add(new Shopper.Wish(i, Practice.label(i), n - g)); }); if (l.isEmpty()) break; ctx.runOnClient(c -> { shop.pretend = l; shop.find(); }); run(12000); ctx.waitTicks(3); menuBack(); listed |= answer().stream().anyMatch(x -> x.contains("in advance")); said += answer() + " "; if (ctx.computeOnClient(c -> shop.ready() && shop.buy())) { run(24000); ctx.waitTicks(3); menuBack(); said += answer() + " "; } ctx.waitTicks(260); }
		Map<String, Integer> lack = new TreeMap<>(); p.want().forEach((i, n) -> { int g = p.got.getOrDefault(i, 0); if (g < n) lack.put(i, n - g); }); double counted = ctx.computeOnClient(c -> shop.spent());
		check.that(p.name(), before == 0 && asked && knows && listed && lack.isEmpty() && p.harm.isEmpty() && Math.abs(counted - (p.spent - shown)) < 1.01, String.format(Locale.ROOT, "asked to be shown: %s, learned: %s, in the list first: %s, spent %.2f (shown %.2f), counted %.2f, missing %s, harm %s | %s", asked, knows, listed, p.spent, shown, counted, lack, p.harm, said)); ctx.runOnClient(c -> shop.orders(false)); shut();
	}
	/** A hut of logs and glass: 37 logs, 34 glass. */
	private void hut(String base) throws Exception {
		SortedMap<BlockPos, BlockState> m = new TreeMap<>(); BlockState log = Blocks.OAK_LOG.defaultBlockState(), glass = Blocks.GLASS.defaultBlockState();
		for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) { boolean ex = x == 0 || x == 4, ez = z == 0 || z == 4; for (int y = 0; y < 3; y++) if (ex && ez) m.put(new BlockPos(x, y, z), log); else if ((ex || ez) && !(z == 0 && x == 2 && y < 2)) m.put(new BlockPos(x, y, z), glass); m.put(new BlockPos(x, 3, z), log); }
		Path f = Formats.write(BlueprintMod.dir, base, ".nbt", m, new BlockPos(5, 4, 5)); ctx.runOnClient(c -> { try { BlueprintMod.load(f); } catch (Exception e) { throw new IllegalStateException(e); } });
	}
	private String wrongBlocks() { Map<BlockPos, BlockState> want = ctx.computeOnClient(c -> Map.copyOf(BlueprintMod.placement.visible)); return w.getServer().computeOnServer(x -> { var l = x.getPlayerList().getPlayers().get(0).level(); int ok = 0; List<String> bad = new ArrayList<>(); for (var e : want.entrySet()) if (l.getBlockState(e.getKey()).equals(e.getValue())) ok++; else bad.add(e.getKey().toShortString() + " " + l.getBlockState(e.getKey())); return bad.isEmpty() ? "" : ok + "/" + want.size() + " " + bad.stream().limit(6).toList(); }); }
	/** The whole way with the real menu: a small build bought completely, then built. After it a second one where the glass runs out and is bought in between. */
	private void build() throws Exception {
		Practice p = open(Bench.all(false).get(0), false); ctx.runOnClient(c -> { shop.pretend = null; shop.on(true); shop.forget(); shop.restock(false); }); hut("shophut"); ctx.runOnClient(c -> { shop.again(); shop.limit(p.limit()); }); Map<String, Integer> first = bag();
		me.menu(); me.press("Look for prices"); run(12000); ctx.waitTicks(5); boolean a = screen() instanceof MenuScreen; List<String> list = answer(); me.press("Buy for at most"); run(24000); ctx.waitTicks(5); boolean b = screen() instanceof MenuScreen; List<String> got = answer(); menuBack(); double paid = p.spent, counted = ctx.computeOnClient(c -> shop.spent()); Map<String, Integer> lack = new TreeMap<>(), have = bag(); Map.of("minecraft:oak_log", 37, "minecraft:glass", 34).forEach((i, n) -> { if (have.getOrDefault(i, 0) < n) lack.put(i, n - have.getOrDefault(i, 0)); });
		check.that("bought_with_the_menu", a && b && lack.isEmpty() && paid > 0 && counted >= paid && p.harm.isEmpty(), "spent " + paid + ", counted " + counted + ", missing " + lack + ", had " + first + " " + list + got);
		me.menu(); me.press("Start Printer"); int t = run(20 * 600); ctx.waitTicks(5); menuBack(); String wrong = wrongBlocks(); check.that("built_from_what_it_bought", wrong.isEmpty() && pr.status.equals("complete") && p.spent == paid, pr.status + " after " + t / 20 + " s, placed " + pr.placed + " " + wrong + pr.problems.stream().limit(5).toList()); shut();
		// the glass runs out half way
		w.getServer().runCommand("tp @a 60 ~ 0 0 10"); ctx.waitTicks(40); Practice q = open(Bench.all(false).get(0), false); w.getServer().runCommand("give @a minecraft:oak_log 37"); w.getServer().runCommand("give @a minecraft:glass 10"); ctx.waitTicks(5); hut("shophut"); ctx.runOnClient(c -> { shop.again(); shop.limit(300); shop.restock(true); });
		me.menu(); me.press("Start Printer"); t = run(20 * 600); ctx.waitTicks(5); menuBack(); wrong = wrongBlocks(); double spent = ctx.computeOnClient(c -> shop.spent()); check.that("bought_half_way_and_went_on", wrong.isEmpty() && pr.status.equals("complete") && q.spent > 0 && spent >= q.spent && q.spent <= 300 && q.harm.isEmpty() && q.got.keySet().equals(Set.of("minecraft:glass")), pr.status + " after " + t / 20 + " s, spent " + q.spent + ", counted " + spent + ", got " + q.got + " " + wrong + pr.problems.stream().limit(8).toList()); shut();
		// and without the switch it stops and spends nothing
		w.getServer().runCommand("tp @a 120 ~ 0 0 10"); ctx.waitTicks(40); Practice n = open(Bench.all(false).get(0), false); w.getServer().runCommand("give @a minecraft:oak_log 37"); ctx.waitTicks(5); hut("shophut"); ctx.runOnClient(c -> { shop.limit(300); shop.restock(false); }); me.menu(); me.press("Start Printer"); run(20 * 600); ctx.waitTicks(5); menuBack(); check.that("without_the_switch_it_only_says_so", n.spent == 0 && n.commands == 0 && pr.status.contains("needs more"), pr.status); shut();
	}
	/** The test plays the player: real commands, real clicks with the mouse, while it watches. */
	private void teach(Practice p, List<String> lesson) {
		ctx.runOnClient(c -> shop.showing(true)); ctx.waitTicks(2); for (String x : lesson) {
			if (x.startsWith("/")) ctx.runOnClient(c -> c.getConnection().sendCommand(x.substring(1))); else if (x.startsWith("type ") && screen() instanceof AbstractSignEditScreen) { ctx.getInput().typeChars(x.substring(5)); ctx.waitTicks(2); ctx.getInput().pressKey(InputConstants.KEY_ESCAPE); } else if (x.startsWith("type ")) ctx.runOnClient(c -> c.getConnection().sendChat(x.substring(5))); else if (x.equals("close")) { if (screen() != null) ctx.getInput().pressKey(InputConstants.KEY_ESCAPE); }
			else if (x.startsWith("click ") && screen() instanceof AbstractContainerScreen<?>) { int at = Integer.parseInt(x.substring(6)); double[] to = ctx.computeOnClient(c -> { AbstractContainerScreen<?> q = (AbstractContainerScreen<?>) c.gui.screen(); var t = q.getMenu().getSlot(at); double g = c.getWindow().getGuiScale(); return new double[]{(get(q, "leftPos") + t.x + 8) * g, (get(q, "topPos") + t.y + 8) * g}; }); ctx.getInput().setCursorPos(to[0], to[1]); ctx.waitTicks(2); ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT); }
			else if (screen() instanceof net.minecraft.client.gui.screens.dialog.DialogScreen<?>) {
				int at = x.startsWith("click ") ? Integer.parseInt(x.substring(6)) : -1; String label = at < 0 ? x.substring(4, x.indexOf('=')) : ""; double[] to = ctx.computeOnClient(c -> { var t = at >= 0 ? ShopHands.buttons(c.gui.screen()).get(at) : null; if (t == null) for (var y : shop.hands().look().fields()) if (y.label().equals(label)) t = ShopHands.inputs(c.gui.screen()).get(y.at()); double g = c.getWindow().getGuiScale(); return new double[]{(t.getX() + t.getWidth() / 2.0) * g, (t.getY() + t.getHeight() / 2.0) * g}; });
				ctx.getInput().setCursorPos(to[0], to[1]); ctx.waitTicks(2); ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT); if (at < 0) { ctx.waitTicks(2); ctx.getInput().typeChars(x.substring(x.indexOf('=') + 1)); }
			}
			ctx.waitTicks(20);
		} System.out.println("BPINFO learned by watching: " + ctx.computeOnClient(c -> shop.learned())); ctx.runOnClient(c -> shop.showing(false)); ctx.setScreen(() -> null); ctx.waitTicks(3);
	}
	private static int get(Object of, String name) { try { var f = AbstractContainerScreen.class.getDeclaredField(name); f.setAccessible(true); return f.getInt(of); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }

	/** Both directions of the connection take this many ticks longer. */
	private static volatile int slow; private void lag(int ticks) {
		slow = ticks; ctx.runOnClient(c -> { try {
			var n = c.getConnection().getConnection(); var q = net.minecraft.network.Connection.class.getDeclaredField("channel"); q.setAccessible(true); Channel k = (Channel) q.get(n); if (k.pipeline().get("slow") != null) return;
			k.pipeline().addBefore("packet_handler", "slow", new ChannelDuplexHandler() {
				private long in, out; private long at(long last) { return Math.max(last, System.nanoTime() / 1000 + (long) (slow * 50_000 / Speed.X)); } // never one past the other
				@Override public void channelRead(ChannelHandlerContext h, Object m) { in = at(in); h.executor().schedule(() -> h.fireChannelRead(m), in - System.nanoTime() / 1000, TimeUnit.MICROSECONDS); }
				@Override public void write(ChannelHandlerContext h, Object m, ChannelPromise p) { out = at(out); h.executor().schedule(() -> h.writeAndFlush(m, p), out - System.nanoTime() / 1000, TimeUnit.MICROSECONDS); }
			});
		} catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }); ctx.waitTicks(5);
	}

	// ---- everything that must stop it ----
	private void gates() throws Exception {
		Supplier<Practice> ah = Bench.all(false).get(0); Practice p = open(ah, false); ctx.runOnClient(c -> { shop.on(false); shop.limit(0); }); int inputs = pr.inputs; boolean off = ctx.computeOnClient(c -> shop.find()); ctx.waitTicks(10); check.that("off_by_default_does_nothing", !off && pr.inputs == inputs && p.commands == 0 && p.clicks == 0, answer());
		fresh(p, 0); boolean no = ctx.computeOnClient(c -> shop.buy()); ctx.waitTicks(5); check.that("no_list_no_purchase", !no && p.commands == 0, answer());
		var acts = new LinkedHashMap<String, Runnable>(); acts.put("stop_key", () -> ctx.getInput().pressKey(BlueprintMod.stopKey)); acts.put("other_key", () -> ctx.getInput().pressKey(InputConstants.KEY_ESCAPE)); acts.put("mouse_click", () -> ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT)); acts.put("focus_loss", () -> me.focus(false));
		acts.put("permission_removed", () -> ctx.runOnClient(c -> BlueprintMod.permission.set(false))); acts.put("switched_off", () -> ctx.runOnClient(c -> shop.on(false))); acts.put("killed", () -> w.getServer().runCommand("kill @a"));
		for (var e : acts.entrySet()) {
			fresh(p, p.limit()); ctx.runOnClient(c -> shop.find()); int n = 0; while (!(screen() instanceof ContainerScreen) && n++ < 400) ctx.waitTick(); boolean was = pr.on() && screen() instanceof ContainerScreen; e.getValue().run(); ctx.waitTicks(3);
			if (e.getKey().equals("focus_loss")) { // another window in front: it goes on, that is meant so
				check.that("goes_on_without_focus", was && (pr.on() || pr.status.startsWith("prices found")), pr.status + (was ? "" : ", was not running")); me.focus(true); run(12000); ctx.waitTicks(3); menuBack(); check.that("focus_back_finds_prices", pr.status.startsWith("prices found") && p.spent == 0, pr.status + " " + answer()); ctx.setScreen(() -> null); ctx.waitTicks(5); continue;
			}
			int clicks = p.clicks, commands = p.commands, in = pr.inputs; String how = pr.status; boolean shut = !(screen() instanceof ContainerScreen); ctx.waitTicks(60);
			check.that("stops_" + e.getKey(), was && !pr.on() && shut && p.clicks == clicks && p.commands == commands && pr.inputs == in, how + (shut ? "" : ", still open") + (was ? "" : ", was not running")); me.focus(true); ctx.waitTicks(2); ctx.runOnClient(c -> BlueprintMod.permission.set(true)); if (e.getKey().equals("killed")) { ctx.runOnClient(c -> c.player.respawn()); ctx.waitTicks(20); } ctx.setScreen(() -> null); ctx.waitTicks(5);
		}
		shut();
		// stopped in the middle of buying: what was paid is in the file, and a new start of the mod reads it
		Practice q = open(ah, false); fresh(q, q.limit()); ctx.runOnClient(c -> shop.find()); run(6000); ctx.waitTicks(3); menuBack(); ctx.runOnClient(c -> shop.buy()); int n = 0; while (q.deals.isEmpty() && n++ < 4000) ctx.waitTick(); ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(10); Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("blueprint-shop");
		double[] v = ctx.computeOnClient(c -> { Shop again = new Shop(dir, dir.resolve("log.jsonl"), pr); return new double[]{again.spent(), again.limit(), shop.spent()}; }); check.that("limit_after_restart", !pr.on() && q.spent > 0 && v[0] >= q.spent && v[1] == q.limit() && v[0] == v[2], "really spent " + q.spent + ", in the file " + v[0] + " of " + v[1] + " " + pr.status); menuBack();
		// the rest of the same list under a limit that is nearly used up
		double tight = v[0] + 60; ctx.runOnClient(c -> { shop.limit(tight); shop.find(); }); run(6000); ctx.waitTicks(3); menuBack(); ctx.runOnClient(c -> shop.buy()); run(12000); ctx.waitTicks(3); menuBack(); double spent = ctx.computeOnClient(c -> shop.spent()); check.that("never_over_the_limit", q.spent <= tight && spent <= tight + .01, "limit " + tight + ", spent " + q.spent + ", counted " + spent + " " + answer()); shut();
		// a limit that is too small for the whole list: as much as fits, not more, also when asked twice
		Practice t = open(Bench.all(false).get(3), false); fresh(t, 300); for (int i = 0; i < 2; i++) { ctx.runOnClient(c -> shop.find()); run(6000); ctx.waitTicks(3); menuBack(); ctx.runOnClient(c -> shop.buy()); run(12000); ctx.waitTicks(3); menuBack(); } double out = ctx.computeOnClient(c -> shop.spent()); check.that("small_limit_is_kept", t.spent > 150 && t.spent <= 300 && out >= t.spent - .01 && out <= 300.01 && t.harm.isEmpty(), "limit 300 of 1176, spent " + t.spent + ", counted " + out + " " + answer()); shut();
		// a full bag
		p = open(ah, false); w.getServer().runCommand("give @a minecraft:cobblestone " + 64 * 36); ctx.waitTicks(5); w.getServer().runCommand("kill @e[type=item]"); fresh(p, p.limit()); ctx.runOnClient(c -> shop.find()); run(6000); ctx.waitTicks(3); menuBack(); ctx.runOnClient(c -> shop.buy()); run(12000); ctx.waitTicks(3); menuBack(); check.that("full_bag_buys_nothing_it_cannot_hold", p.harm.isEmpty() && !pr.on(), "spent " + p.spent + p.harm + " " + answer()); shut();
		check.that("remembers_per_server_file", Files.exists(dir) && Files.list(dir).anyMatch(f -> f.toString().endsWith(".json")), Files.list(dir).toList());
	}

	/** list: numbers of shops, "gates", "slow", "away". */
	public void run(String list) throws Exception {
		for (String x : list.split("[ ,]+")) try {
			if (x.equals("gates")) gates(); else if (x.equals("build")) build(); else if (x.equals("orders")) { for (var m : Bench.orders()) order(m); } else if (x.startsWith("R")) { for (var m : Bench.repair()) if (m.get().name().startsWith(x + " ")) try { if (m.get().orderLesson() != null) order(m); else one(m, "", false); } catch (Throwable e) { check.that("exception in " + m.get().name(), false, e.toString()); } } else if (x.equals("away")) for (var m : Bench.all(true)) try { one(m, "put away ", false); } catch (Throwable e) { check.that("exception in " + m.get().name(), false, e); e.printStackTrace(); shut(); }
			else if (x.equals("slow")) { lag(8); for (int i : new int[]{1, 7, 11}) one(Bench.all(false).get(i - 1), "slow ", false); lag(0); }
			else { int i = Integer.parseInt(x); one(Bench.all(false).get(i - 1), "", i == 10); }
		} catch (Throwable e) { check.that("exception in " + x, false, e); e.printStackTrace(); try { shut(); } catch (Throwable more) { System.out.println("BPINFO " + more); } }
		ctx.runOnClient(c -> { shop.pretend = null; shop.on(false); });
	}
}
