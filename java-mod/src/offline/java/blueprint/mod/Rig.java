package blueprint.mod;

import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.Executor;
import net.minecraft.SharedConstants;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.player.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.*;
import net.minecraft.world.phys.*;

/**
 * The game's own player, level and block classes without a window, a server or a world on disk. Nothing is drawn, sent or saved.
 * What it can show: whether the model's second body moves like the first, and what the Printer's steering does with it.
 * What it cannot show: anything that comes from a server (corrections, pushes, blocks that arrive late) or from drawing frames.
 */
final class Rig {
	static final sun.misc.Unsafe U; static { try { Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); U = (sun.misc.Unsafe) f.get(null); } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); } }
	@SuppressWarnings("unchecked") static <T> T bare(Class<T> c) { try { return (T) U.allocateInstance(c); } catch (InstantiationException e) { throw new IllegalStateException(e); } }
	static void put(Object o, Class<?> c, String n, Object v) { try { Field f = c.getDeclaredField(n); if (Modifier.isStatic(f.getModifiers())) { U.putObject(U.staticFieldBase(f), U.staticFieldOffset(f), v); return; } long at = U.objectFieldOffset(f); if (f.getType() == boolean.class) U.putBoolean(o, at, (Boolean) v); else if (f.getType() == int.class) U.putInt(o, at, (Integer) v); else U.putObject(o, at, v); } catch (ReflectiveOperationException e) { throw new IllegalStateException(c + "." + n, e); } }

	/** Another level than the plain one. */ static java.util.function.BiFunction<ClientPacketListener, Holder<DimensionType>, World> made;
	final Minecraft mc; final World level; static RegistryAccess.Frozen registries;
	static void boot() throws Exception {
		SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); var rm = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(ServerPacksSource.createVanillaPackSource().fullResources()));
		RegistryAccess.Frozen fixed = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY); var tags = TagLoader.loadTagsForExistingRegistries(rm, fixed); Executor here = Runnable::run;
		var lookups = TagLoader.buildUpdatedLookups(fixed, tags); RegistryAccess.Frozen world = RegistryDataLoader.load(rm, lookups, RegistryDataLoader.WORLD_REGISTRIES, here).join(); tags.forEach(Registry.PendingTags::apply);
		List<Registry<?>> all = new ArrayList<>(); fixed.registries().forEach(e -> all.add(e.value())); world.registries().forEach(e -> all.add(e.value())); registries = new RegistryAccess.ImmutableRegistryAccess(all).freeze();
		BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries).forEach(p -> p.apply());
	}
	/** A level whose chunks are made on demand and stay. Everything else is the client's own level. */
	static class World extends ClientLevel {
		final Map<Long, LevelChunk> chunks = new HashMap<>();
		World(ClientPacketListener c, Holder<DimensionType> d) { super(c, new ClientLevelData(Difficulty.PEACEFUL, false, true), Level.OVERWORLD, d, 4, 4, null, 63); }
		@Override public ChunkAccess getChunk(int x, int z, ChunkStatus s, boolean make) { return chunks.computeIfAbsent(ChunkPos.pack(x, z), k -> new LevelChunk(this, new ChunkPos(x, z))); }
		@Override public boolean hasChunk(int x, int z) { return true; }
		@Override public void sendBlockUpdated(BlockPos p, BlockState a, BlockState b, int f) {}
		@Override public void setBlocksDirty(BlockPos p, BlockState a, BlockState b) {}
		@Override public void playSeededSound(net.minecraft.world.entity.Entity e, double x, double y, double z, Holder<net.minecraft.sounds.SoundEvent> s, net.minecraft.sounds.SoundSource c, float v, float p, long seed) {}
		@Override public void playPlayerSound(net.minecraft.sounds.SoundEvent s, net.minecraft.sounds.SoundSource c, float v, float p) {}
		@Override public void playLocalSound(double x, double y, double z, net.minecraft.sounds.SoundEvent s, net.minecraft.sounds.SoundSource c, float v, float p, boolean d) {}
		@Override public void playLocalSound(net.minecraft.world.entity.Entity e, net.minecraft.sounds.SoundEvent s, net.minecraft.sounds.SoundSource c, float v, float p) {}
		@Override public void addParticle(net.minecraft.core.particles.ParticleOptions o, double x, double y, double z, double a, double b, double c) {}
		@Override public void onBlockEntityAdded(net.minecraft.world.level.block.entity.BlockEntity b) {}
		void effects(LocalPlayer p) { BuiltInRegistries.MOB_EFFECT.forEach(e -> e.removeAttributeModifiers(p.getAttributes())); }
		void put(BlockPos p, BlockState s) { LevelChunk c = (LevelChunk) getChunk(p.getX() >> 4, p.getZ() >> 4, ChunkStatus.FULL, true); LevelChunkSection q = c.getSection(c.getSectionIndex(p.getY())); q.setBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15, s, false); }
		void fill(int x, int y, int z, int X, int Y, int Z, BlockState s) { for (BlockPos p : BlockPos.betweenClosed(x, y, z, X, Y, Z)) put(p, s); }
	}
	static class Quiet extends net.minecraft.client.sounds.SoundManager { Quiet() { super(null); } @Override public net.minecraft.client.sounds.SoundEngine.PlayResult play(net.minecraft.client.resources.sounds.SoundInstance s) { return null; } }
	Rig() throws Exception {
		mc = bare(Minecraft.class); put(null, Minecraft.class, "instance", mc); put(mc, Minecraft.class, "gameDirectory", new File(System.getProperty("java.io.tmpdir"))); put(mc, Minecraft.class, "gameThread", Thread.currentThread()); put(mc, Minecraft.class, "running", true);
		var window = bare(com.mojang.blaze3d.platform.Window.class); put(window, com.mojang.blaze3d.platform.Window.class, "focused", true); put(mc, Minecraft.class, "window", window); put(mc, Minecraft.class, "gui", bare(net.minecraft.client.gui.Gui.class));
		put(mc, Minecraft.class, "options", new Options(mc, new File(System.getProperty("java.io.tmpdir"), "rig-options"))); put(mc, Minecraft.class, "tutorial", bare(net.minecraft.client.tutorial.Tutorial.class)); put(mc, Minecraft.class, "soundManager", bare(Quiet.class));
		var con = bare(ClientPacketListener.class); put(con, ClientPacketListener.class, "registryAccess", registries); put(con, ClientPacketListener.class, "localGameProfile", new com.mojang.authlib.GameProfile(new UUID(1, 2), "Rig")); put(con, ClientPacketListener.class, "playerInfoMap", new HashMap<>()); put(con, ClientPacketListener.class, "clientLoaded", true); put(con, ClientPacketListener.class, "clockManager", new ClientClockManager()); put(con, ClientPacketListener.class, "enabledFeatures", net.minecraft.world.flag.FeatureFlags.VANILLA_SET);
		Holder<DimensionType> dim = registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD); level = made != null ? made.apply(con, dim) : new World(con, dim); mc.level = level;
		mc.player = new LocalPlayer(mc, level, con, new net.minecraft.stats.StatsCounter(), new ClientRecipeBook(), Input.EMPTY, false, null, null); mc.player.input = new KeyboardInput(mc.options); mc.player.setId(1); var cam = bare(Camera.class); put(cam, Camera.class, "entity", mc.player); var gr = bare(net.minecraft.client.renderer.GameRenderer.class); put(gr, net.minecraft.client.renderer.GameRenderer.class, "mainCamera", cam); put(mc, Minecraft.class, "gameRenderer", gr);
	}
	void place(double x, double y, double z) { mc.player.setPos(x, y, z); mc.player.setOldPosAndRot(); mc.player.setDeltaMovement(Vec3.ZERO); mc.player.setOnGround(true); }
	/** One tick of the real one with the keys that are down, as ClientLevel does it. */
	void tick() { LocalPlayer p = mc.player; p.setOldPosAndRot(); p.commonTick(); p.tick(); }
	void keys(int k) { var o = mc.options; o.keyUp.setDown((k & Model.F) != 0); o.keyDown.setDown((k & Model.B) != 0); o.keyLeft.setDown((k & Model.L) != 0); o.keyRight.setDown((k & Model.R) != 0); o.keyJump.setDown((k & Model.JUMP) != 0); o.keyShift.setDown((k & Model.SNEAK) != 0); o.keySprint.setDown((k & Model.SPRINT) != 0); }

	/** The few commands the courses use: fill, setblock, effect. Fences, walls and panes join up afterwards; water does not flow on. */
	void cmd(String c) throws Exception {
		String[] a = c.split(" "); switch (a[0]) {
			case "fill", "setblock" -> { boolean one = a[0].equals("setblock"); int[] n = new int[6]; for (int i = 0; i < 6; i++) n[i] = Integer.parseInt(a[1 + (one ? i % 3 : i)]); BlockState s = net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, a[one ? 4 : 7], false).blockState();
				level.fill(n[0], n[1], n[2], n[3], n[4], n[5], s); if (!(s.getBlock() instanceof ScaffoldingBlock || s.getBlock() instanceof LadderBlock)) for (BlockPos p : BlockPos.betweenClosed(n[0], n[1], n[2], n[3], n[4], n[5])) if (s.getBlock() instanceof CrossCollisionBlock || s.getBlock() instanceof WallBlock || s.getBlock() instanceof StairBlock) level.put(p, Block.updateFromNeighbourShapes(level.getBlockState(p), level, p)); }
			case "effect" -> { if (a[1].equals("clear")) { mc.player.removeAllEffects(); for (var e : List.copyOf(mc.player.getActiveEffects())) mc.player.removeEffectNoUpdate(e.getEffect()); level.effects(mc.player); } else { var e = BuiltInRegistries.MOB_EFFECT.getOrThrow(ResourceKey.create(Registries.MOB_EFFECT, Identifier.withDefaultNamespace(a[3]))); mc.player.forceAddEffect(new net.minecraft.world.effect.MobEffectInstance(e, 12000, Integer.parseInt(a[5])), null); e.value().addAttributeModifiers(mc.player.getAttributes(), Integer.parseInt(a[5])); } }
			case "difficulty" -> {} default -> throw new IllegalArgumentException(c);
		}
	}
}
