package blueprint.mod;

import com.mojang.serialization.Dynamic;
import java.nio.file.*;
import java.util.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Reads .nbt, .litematic, .schem (2 and 3) and legacy .schematic; writes .nbt and .litematic. Originals are only opened for reading. */
public final class Formats {
	static final int NOW = SharedConstants.WORLD_VERSION, MAX_CELLS = 16_000_000;
	public static final List<String> READ = List.of(".litematic", ".schem", ".schematic", ".nbt");

	public static Blueprint read(Path file) throws Exception {
		String n = file.getFileName().toString(), l = n.toLowerCase(Locale.ROOT);
		CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.create(512L << 20));
		try {
			Blueprint b = l.endsWith(".litematic") ? litematic(n, root) : l.endsWith(".schem") ? sponge(n, root) : l.endsWith(".schematic") ? legacy(n, root) : l.endsWith(".nbt") ? structure(n, root) : null;
			if (b == null) throw new IllegalArgumentException("unsupported file type: " + n);
			return b.normalised();
		} catch (OutOfMemoryError e) { throw new IllegalArgumentException("too large for the memory this game was given"); }
	}

	private static int size(long x, long y, long z) {
		if (x <= 0 || y <= 0 || z <= 0 || x > 65535 || y > 65535 || z > 65535 || x * y * z > MAX_CELLS) throw new IllegalArgumentException("bad or too large size " + x + "x" + y + "x" + z);
		return (int) (x * y * z);
	}

	/** Runs the game's own upgrader, then refuses anything the game would silently read as air. */
	static BlockState state(CompoundTag t, int from) {
		if (from >= RENAMED && t.contains("Name") && !t.contains("id")) t = keys(t, "Name", "id", "Properties", "properties"); // Litematica kept the old key names after the game changed them
		if (from > NOW) throw new IllegalArgumentException("made in a newer game version (" + from + ")");
		Tag up = from < NOW ? DataFixers.getDataFixer().update(References.BLOCK_STATE, new Dynamic<Tag>(NbtOps.INSTANCE, t), from, NOW).getValue() : t;
		CompoundTag e = (CompoundTag) up;
		BlockState s = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, e);
		CompoundTag back = NbtUtils.writeBlockState(s);
		if (!e.contains(ID) || !e.getString(ID).equals(back.getString(ID))) throw new IllegalArgumentException("unknown block " + t);
		CompoundTag want = e.getCompoundOrEmpty(PROPERTIES), got = back.getCompoundOrEmpty(PROPERTIES);
		for (String k : want.keySet()) if (!want.getString(k).equals(got.getString(k))) throw new IllegalArgumentException("unknown property " + k + " in " + t);
		return s;
	}

	/** The game renamed the keys of a saved block state in this data version. */
	private static final int RENAMED = 5006;
	/** As this game itself writes them. */
	private static final String ID = NOW >= RENAMED ? "id" : "Name", PROPERTIES = NOW >= RENAMED ? "properties" : "Properties";
	private static CompoundTag keys(CompoundTag t, String a, String b, String c, String d) { CompoundTag o = new CompoundTag(); o.putString(b, t.getStringOr(a, "")); if (t.contains(c)) o.put(d, t.getCompoundOrEmpty(c).copy()); return o; }

	/** "minecraft:oak_log[axis=x]" to the pre-26.4 tag shape, which the upgrader understands. */
	private static CompoundTag parse(String s, boolean modern) {
		CompoundTag t = new CompoundTag(); int b = s.indexOf('[');
		t.putString(modern ? "id" : "Name", b < 0 ? s : s.substring(0, b));
		if (b >= 0 && s.length() > b + 2) {
			CompoundTag p = new CompoundTag();
			for (String kv : s.substring(b + 1, s.lastIndexOf(']')).split(",")) { int q = kv.indexOf('='); if (q > 0) p.putString(kv.substring(0, q).trim(), kv.substring(q + 1).trim()); }
			t.put(modern ? "properties" : "Properties", p);
		}
		return t;
	}

	private static int version(CompoundTag root, String key) { return root.getInt(key).orElseThrow(() -> new IllegalArgumentException("no " + key + " in file")); }

	private static Blueprint structure(String n, CompoundTag r) {
		Blueprint b = new Blueprint(n, ".nbt"); int v = version(r, "DataVersion"), reg = b.region("main");
		ListTag pal = r.getListOrEmpty("palette");
		if (pal.isEmpty() && !r.getListOrEmpty("palettes").isEmpty()) { pal = (ListTag) r.getListOrEmpty("palettes").get(0); b.warnings.add("several palettes: used the first"); }
		BlockState[] st = new BlockState[pal.size()];
		for (int i = 0; i < st.length; i++) st[i] = state(pal.getCompoundOrEmpty(i), v);
		ListTag bl = r.getListOrEmpty("blocks"); int data = 0;
		for (int i = 0; i < bl.size(); i++) {
			CompoundTag c = bl.getCompoundOrEmpty(i); ListTag p = c.getListOrEmpty("pos"); if (c.contains("nbt")) data++;
			b.put(p.getIntOr(0, 0), p.getIntOr(1, 0), p.getIntOr(2, 0), st[c.getIntOr("state", -1)], reg);
		}
		extras(b, data, r.getListOrEmpty("entities").size()); return b;
	}
	private static void extras(Blueprint b, int data, int entities) {
		if (data > 0) b.warnings.add(data + " blocks have contents or text: not shown, not built");
		if (entities > 0) b.warnings.add(entities + " entities: not shown, not built");
	}

	private static Blueprint litematic(String n, CompoundTag r) {
		Blueprint b = new Blueprint(n, ".litematic"); int v = version(r, "MinecraftDataVersion"), data = 0, ent = 0; long cells = 0;
		CompoundTag regs = r.getCompoundOrEmpty("Regions");
		if (regs.isEmpty()) throw new IllegalArgumentException("no regions in file");
		for (String name : new TreeSet<>(regs.keySet())) {
			CompoundTag g = regs.getCompoundOrEmpty(name), ps = g.getCompoundOrEmpty("Position"), sz = g.getCompoundOrEmpty("Size");
			int[] s = {sz.getIntOr("x", 0), sz.getIntOr("y", 0), sz.getIntOr("z", 0)}, o = {ps.getIntOr("x", 0), ps.getIntOr("y", 0), ps.getIntOr("z", 0)};
			for (int i = 0; i < 3; i++) if (s[i] < 0) { o[i] += s[i] + 1; s[i] = -s[i]; }
			int count = size(s[0], s[1], s[2]), reg = b.region(name); if ((cells += count) > MAX_CELLS) throw new IllegalArgumentException("all regions together are too large"); // the limit is for the file, not for each region
			ListTag pal = g.getListOrEmpty("BlockStatePalette"); BlockState[] st = new BlockState[pal.size()];
			for (int i = 0; i < st.length; i++) st[i] = state(pal.getCompoundOrEmpty(i), v);
			long[] a = g.getLongArray("BlockStates").orElseThrow(() -> new IllegalArgumentException("region has no blocks"));
			int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(st.length - 1)); long mask = (1L << bits) - 1;
			if (a.length < ((long) count * bits + 63) / 64) throw new IllegalArgumentException("block data is cut short");
			for (int i = 0; i < count; i++) {
				long bit = (long) i * bits; int w = (int) (bit >> 6), off = (int) (bit & 63);
				long id = a[w] >>> off; if (off + bits > 64) id |= a[w + 1] << (64 - off);
				b.put(o[0] + i % s[0], o[1] + i / (s[0] * s[2]), o[2] + i / s[0] % s[2], st[(int) (id & mask)], reg);
			}
			data += g.getListOrEmpty("TileEntities").size(); ent += g.getListOrEmpty("Entities").size();
		}
		extras(b, data, ent); return b;
	}

	private static Blueprint sponge(String n, CompoundTag r) {
		Blueprint b = new Blueprint(n, ".schem"); if (r.contains("Schematic")) r = r.getCompoundOrEmpty("Schematic");
		int fv = version(r, "Version"), v = fv == 1 ? 1631 : version(r, "DataVersion"), reg = b.region("main");
		CompoundTag bl = fv >= 3 ? r.getCompoundOrEmpty("Blocks") : r;
		int w = r.getIntOr("Width", 0) & 65535, h = r.getIntOr("Height", 0) & 65535, l = r.getIntOr("Length", 0) & 65535, count = size(w, h, l);
		CompoundTag pal = bl.getCompoundOrEmpty("Palette"); Map<Integer, BlockState> st = new HashMap<>();
		for (String k : pal.keySet()) st.put(pal.getIntOr(k, -1), state(parse(k, v >= RENAMED), v));
		byte[] d = bl.getByteArray(fv >= 3 ? "Data" : "BlockData").orElseThrow(() -> new IllegalArgumentException("no block data"));
		for (int i = 0, q = 0; i < count; i++) {
			int id = 0, sh = 0; byte c;
			do { if (q >= d.length || sh > 28) throw new IllegalArgumentException("block data is cut short"); c = d[q++]; id |= (c & 127) << sh; sh += 7; } while (c < 0);
			BlockState s = st.get(id); if (s == null) throw new IllegalArgumentException("block data points outside the palette");
			b.put(i % w, i / (w * l), i / w % l, s, reg);
		}
		extras(b, bl.getListOrEmpty("BlockEntities").size() + bl.getListOrEmpty("TileEntities").size(), r.getListOrEmpty("Entities").size()); return b;
	}

	private static Blueprint legacy(String n, CompoundTag r) {
		Blueprint b = new Blueprint(n, ".schematic"); int reg = b.region("main");
		if ("Pocket".equals(r.getStringOr("Materials", "Alpha"))) throw new IllegalArgumentException("old Pocket Edition schematic: not supported");
		int w = r.getIntOr("Width", 0), h = r.getIntOr("Height", 0), l = r.getIntOr("Length", 0), count = size(w, h, l);
		byte[] ids = r.getByteArray("Blocks").orElseThrow(), meta = r.getByteArray("Data").orElseThrow(), add = r.getByteArray("AddBlocks").orElse(new byte[0]);
		if (ids.length < count || meta.length < count) throw new IllegalArgumentException("block data is cut short");
		BlockState[] cache = new BlockState[65536];
		for (int i = 0; i < count; i++) {
			int hi = i >> 1 < add.length ? ((i & 1) == 0 ? add[i >> 1] >> 4 : add[i >> 1]) & 15 : 0, id = (hi << 8 | ids[i] & 255) << 4 | meta[i] & 15;
			if (cache[id] == null) {
				if (id > 4095) throw new IllegalArgumentException("modded block id " + (id >> 4));
				CompoundTag t = (CompoundTag) BlockStateData.getTag(id).convert(NbtOps.INSTANCE).getValue();
				cache[id] = id >> 4 == 0 ? Blocks.AIR.defaultBlockState() : state(t, 1451);
				if (id >> 4 != 0 && cache[id].isAir()) throw new IllegalArgumentException("unknown old block id " + (id >> 4) + ":" + (id & 15));
			}
			b.put(i % w, i / (w * l), i / w % l, cache[id], reg);
		}
		b.warnings.add("old format: fence, stair-corner and door joins are not stored, so they may show as 'state'");
		extras(b, r.getListOrEmpty("TileEntities").size(), r.getListOrEmpty("Entities").size()); return b;
	}

	// ---- writing ----
	/** Never replaces a file. */
	public static Path write(Path dir, String base, String ext, SortedMap<BlockPos, BlockState> cells, BlockPos size) throws Exception {
		Files.createDirectories(dir); Path out = dir.resolve(base + ext); for (int i = 2; Files.exists(out); i++) out = dir.resolve(base + "-" + i + ext);
		List<BlockState> pal = new ArrayList<>(List.of(Blocks.AIR.defaultBlockState())); Map<BlockState, Integer> ix = new HashMap<>(Map.of(pal.get(0), 0));
		for (BlockState s : cells.values()) if (ix.putIfAbsent(s, pal.size()) == null) pal.add(s);
		ListTag pt = new ListTag(); for (BlockState s : pal) pt.add(NbtUtils.writeBlockState(s));
		CompoundTag root = new CompoundTag();
		if (ext.equals(".nbt")) {
			root.putInt("DataVersion", NOW); root.put("size", ints(size)); root.put("palette", pt); root.put("entities", new ListTag()); ListTag bl = new ListTag();
			cells.forEach((p, s) -> { CompoundTag c = new CompoundTag(); c.put("pos", ints(p)); c.putInt("state", ix.get(s)); bl.add(c); }); root.put("blocks", bl);
		} else {
			int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(pal.size() - 1)), count = size(size.getX(), size.getY(), size.getZ()); long[] a = new long[(int) (((long) count * bits + 63) / 64)]; int solid = 0;
			for (var e : cells.entrySet()) {
				BlockPos p = e.getKey(); long id = ix.get(e.getValue()), bit = (long) ((p.getY() * size.getZ() + p.getZ()) * size.getX() + p.getX()) * bits; int w = (int) (bit >> 6), off = (int) (bit & 63);
				a[w] |= id << off; if (off + bits > 64) a[w + 1] |= id >>> (64 - off); if (id != 0) solid++;
			}
			CompoundTag g = new CompoundTag(); g.put("Position", xyz(BlockPos.ZERO)); g.put("Size", xyz(size)); ListTag old = new ListTag(); for (int i = 0; i < pt.size(); i++) old.add(keys(pt.getCompoundOrEmpty(i), ID, "Name", PROPERTIES, "Properties")); g.put("BlockStatePalette", old); g.putLongArray("BlockStates", a);
			for (String k : List.of("Entities", "TileEntities", "PendingBlockTicks", "PendingFluidTicks")) g.put(k, new ListTag());
			CompoundTag regs = new CompoundTag(); regs.put(base, g); CompoundTag md = new CompoundTag(); md.putString("Name", base); md.putString("Author", ""); md.putString("Description", ""); md.putInt("RegionCount", 1);
			md.putInt("TotalBlocks", solid); md.putInt("TotalVolume", count); md.putLong("TimeCreated", System.currentTimeMillis()); md.putLong("TimeModified", System.currentTimeMillis()); md.put("EnclosingSize", xyz(size));
			root.putInt("MinecraftDataVersion", NOW); root.putInt("Version", 7); root.putInt("SubVersion", 1); root.put("Metadata", md); root.put("Regions", regs);
		}
		Path tmp = out.resolveSibling(out.getFileName() + ".tmp"); NbtIo.writeCompressed(root, tmp); Files.move(tmp, out, StandardCopyOption.ATOMIC_MOVE); return out;
	}
	private static ListTag ints(BlockPos p) { ListTag l = new ListTag(); l.add(IntTag.valueOf(p.getX())); l.add(IntTag.valueOf(p.getY())); l.add(IntTag.valueOf(p.getZ())); return l; }
	private static CompoundTag xyz(BlockPos p) { CompoundTag c = new CompoundTag(); c.putInt("x", p.getX()); c.putInt("y", p.getY()); c.putInt("z", p.getZ()); return c; }
}
