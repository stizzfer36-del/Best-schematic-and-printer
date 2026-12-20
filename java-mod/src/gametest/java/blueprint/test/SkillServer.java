package blueprint.test;

import com.google.gson.*;
import java.lang.invoke.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelStorageSource;

/**
 * Does the design itself run? Puts a finished copy of each fixture into the game's own test server (no window, no port, no player, nothing of the mod), starts it and measures.
 * Says nothing about the Printer. Skills with "run": false (dupers) are left out. Usage: logs/designs.sh [skills.json] [name,name]
 */
public final class SkillServer {
	private static final MethodHandle POLL; static { try { var m = net.minecraft.util.thread.BlockableEventLoop.class.getDeclaredMethod("pollTask"); m.setAccessible(true); POLL = MethodHandles.lookup().unreflect(m); } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); } }
	public static void main(String[] a) throws Exception {
		Path list = Path.of(a[0]).toAbsolutePath(), dir = Files.createDirectories(Path.of("world")); Set<String> only = a.length > 1 && !a[1].isBlank() ? Set.of(a[1].split(",")) : Set.of();
		net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap(); net.minecraft.util.Util.startTimerHackThread();
		var store = LevelStorageSource.createDefault(dir).createAccess("designs"); var packs = ServerPacksSource.createPackRepository(store);
		GameTestServer server = MinecraftServer.spin(t -> GameTestServer.create(t, store, packs, Optional.of("minecraft:always_pass"), false, 1));
		// The plain tick of any server, without the test server's own list of tests.
		MethodHandle tick = MethodHandles.privateLookupIn(MinecraftServer.class, MethodHandles.lookup()).findSpecial(MinecraftServer.class, "tickServer", MethodType.methodType(void.class, BooleanSupplier.class), MinecraftServer.class);
		int[] bad = {1}; var done = server.submit(() -> { try { bad[0] = run(server, tick, list, only); } catch (Throwable e) { e.printStackTrace(); } }); done.join(); System.out.flush(); Runtime.getRuntime().halt(bad[0]);
	}
	private static int run(MinecraftServer s, MethodHandle tick, Path list, Set<String> only) throws Throwable {
		ServerLevel l = s.overworld(); int n = 0, bad = 0; long t0 = System.nanoTime(); for (String c : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false", "time set noon")) command(s, c);
		for (JsonElement e : JsonParser.parseString(Files.readString(list)).getAsJsonArray()) {
			JsonObject k = e.getAsJsonObject(); String name = k.get("name").getAsString(); if (!only.isEmpty() && !only.contains(name) || k.has("run") && !k.get("run").getAsBoolean()) continue;
			BlockPos o = new BlockPos(n % 8 * 64, 0, n / 8 * 64); n++; List<String> got = new ArrayList<>(); boolean ok = true;
			String area = (o.getX() - 16) + " " + (o.getZ() - 16) + " " + (o.getX() + 31) + " " + (o.getZ() + 31); command(s, "forceload add " + area); for (int i = 0; i < 2000 && !ready(l, o); i++) { step(s, l, tick); Thread.sleep(2); } if (!ready(l, o)) throw new IllegalStateException("chunks did not load for " + name);
			for (int y = -1; y < 24; y += 8) command(s, SkillMeasure.put("fill {-12," + y + ",-12} {28," + (y + 7) + ",28} minecraft:air", o)); command(s, SkillMeasure.put("fill {-12,-4,-12} {28,-2,28} minecraft:dirt", o)); command(s, SkillMeasure.put("fill {-12,-1,-12} {28,-1,28} minecraft:grass_block", o));
			Map<BlockPos, BlockState> want = new LinkedHashMap<>(); for (String r : Files.readAllLines(list.resolveSibling("skill-" + name + "-expected.tsv"))) { String[] c = r.split("\t"); want.put(o.offset(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2])), BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, "minecraft:" + c[3], false).blockState()); }
			want.forEach((p, b) -> l.setBlock(p, b, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)); // as stored, then every block hears of its neighbours once; not the observers, they would start the machine
			for (BlockPos p : want.keySet()) { BlockState b = l.getBlockState(p); if (b.getBlock() instanceof net.minecraft.world.level.block.ObserverBlock) continue; BlockState x = Block.updateFromNeighbourShapes(b, l, p); if (x != b) l.setBlock(p, x, 3); } for (BlockPos p : want.keySet()) l.updateNeighborsAt(p, l.getBlockState(p).getBlock());
			for (int i = 0; i < 60; i++) step(s, l, tick);
			for (var x : want.entrySet()) if (!l.getBlockState(x.getKey()).equals(x.getValue())) { ok = false; got.add("NOT STABLE " + x.getKey().subtract(o).toShortString() + " stored " + x.getValue() + " is " + l.getBlockState(x.getKey())); }
			SkillMeasure look = new SkillMeasure(l, o, k);
			for (JsonElement f : k.getAsJsonArray("feed")) {
				if (f.isJsonObject()) { String r = look.test(f.getAsJsonObject()); ok &= !r.startsWith("NO "); if (!r.isEmpty()) got.add(r); }
				else if (f.getAsJsonPrimitive().isNumber()) for (int i = 0; i < f.getAsInt(); i++) { step(s, l, tick); look.tick(); }
				else command(s, SkillMeasure.put(f.getAsString(), o));
			}
			if (!ok) bad++; command(s, "kill @e"); command(s, "forceload remove " + area); System.out.println("DESIGN " + String.format("%-16s %s  ", name, ok ? "runs" : "NO  ") + String.join("; ", got));
		}
		System.out.println("DESIGN " + (n - bad) + " of " + n + " designs run, " + (System.nanoTime() - t0) / 1000000000 + " s"); return bad;
	}
	/** One tick, and the chunk work that a server does between two ticks. */
	private static void step(MinecraftServer s, ServerLevel l, MethodHandle tick) throws Throwable { tick.invoke(s, (BooleanSupplier) () -> true); while (l.getChunkSource().pollTask() || (boolean) POLL.invoke((net.minecraft.util.thread.BlockableEventLoop<?>) s)) { } }
	private static boolean ready(ServerLevel l, BlockPos o) { for (int x = -16; x < 32; x += 16) for (int z = -16; z < 32; z += 16) if (!l.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(o.offset(x, 0, z))) || !l.isPositionEntityTicking(o.offset(x, 0, z)) || !l.getChunkSource().isPositionTicking(net.minecraft.world.level.ChunkPos.pack(o.offset(x, 0, z)))) return false; return true; }
	private static void command(MinecraftServer s, String c) { s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), c); }
}
