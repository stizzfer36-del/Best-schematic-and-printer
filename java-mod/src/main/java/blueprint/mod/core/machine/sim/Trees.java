package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Tree growth from saplings (TreeGrower.growTree) with simplified shapes. Trunk heights follow Java's trunk placers
 * (base + rand(a+1) + rand(b+1)); foliage is a blob, cone or flat layer per species. Branches, vines, cocoa, bee
 * nests, roots and the exact foliage placers are left out (SIMPLIFICATIONS.md). Dark oak and pale oak need a 2x2 of
 * saplings; a 2x2 of spruce or jungle saplings grows a giant tree.
 */
public final class Trees {
	private Trees() {}

	/** What one growth placed. */
	public record Tree(String species, boolean mega, int logs, int leaves, int height) {}

	static final List<String> SPECIES = List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "cherry", "pale_oak");

	/** Grows the sapling at {@code pos} into a tree; null if there is no room or a 2x2 is needed. */
	public static Tree grow(TickWorld w, Pos pos, String species) {
		String sapling = "minecraft:" + species + "_sapling";
		Random r = w.random();
		boolean megaCapable = species.equals("spruce") || species.equals("jungle") || species.equals("dark_oak") || species.equals("pale_oak");
		if (megaCapable) {
			for (int i = 0; i >= -1; i--) for (int j = 0; j >= -1; j--) {
				Pos c = pos.add(i, 0, j);
				if (is(w, c, sapling) && is(w, c.add(1, 0, 0), sapling) && is(w, c.add(0, 0, 1), sapling) && is(w, c.add(1, 0, 1), sapling)) {
					Tree t = growMega(w, c, species, r);
					if (t != null) return t;
				}
			}
			if (species.equals("dark_oak") || species.equals("pale_oak")) return null;
		}
		return growSingle(w, pos, species, r);
	}

	private static boolean is(TickWorld w, Pos p, String name) { return w.get(p).name().equals(name); }

	private static boolean free(TickWorld w, Pos p, String sapling) {
		BlockState s = w.get(p);
		return s.isAir() || s.name().equals(sapling) || s.shortName().endsWith("_leaves") || w.behavior(s).replaceable(s) && !s.isFluid();
	}

	private static int h(Random r, int base, int a, int b) { return base + r.nextInt(a + 1) + r.nextInt(b + 1); }

	private static Tree growSingle(TickWorld w, Pos pos, String species, Random r) {
		String sapling = "minecraft:" + species + "_sapling";
		boolean fancy = species.equals("oak") && r.nextInt(10) == 0;
		int height = switch (species) {
			case "birch" -> h(r, 5, 2, 0);
			case "spruce" -> h(r, 5, 2, 1);
			case "jungle" -> h(r, 4, 8, 0);
			case "acacia" -> h(r, 5, 2, 2);
			case "cherry" -> h(r, 7, 1, 0);
			default -> fancy ? h(r, 3, 11, 0) : h(r, 4, 2, 0);
		};
		for (int y = 0; y <= height; y++) if (!free(w, pos.add(0, y, 0), sapling)) return null;
		Builder b = new Builder(w, species);
		b.dirt(pos.down());
		w.setBlock(pos, BlockState.AIR, TickWorld.UPDATE_INVISIBLE);
		for (int y = 0; y < height; y++) b.log(pos.add(0, y, 0));
		Pos top = pos.add(0, height, 0); // the space above the last log
		switch (species) {
			case "spruce" -> b.cone(top, Math.min(height - 1, 2 + r.nextInt(2) + height / 2), 2 + r.nextInt(2), r);
			case "acacia" -> { b.layer(top.down(), 2, true, r); b.layer(top, 1, true, r); }
			case "cherry" -> b.blob(top, 3, 4, r);
			default -> { if (fancy) b.ball(top.add(0, -2, 0), 2); else b.blob(top, 2, 3, r); }
		}
		return b.done(pos, false, height);
	}

	private static Tree growMega(TickWorld w, Pos c, String species, Random r) {
		String sapling = "minecraft:" + species + "_sapling";
		int height = switch (species) {
			case "spruce" -> h(r, 13, 2, 14);
			case "jungle" -> h(r, 10, 2, 19);
			default -> h(r, 6, 2, 1);
		};
		for (int y = 0; y <= height; y++) for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++)
			if (!free(w, c.add(i, y, j), sapling)) return null;
		Builder b = new Builder(w, species);
		for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) { b.dirt(c.add(i, -1, j)); w.setBlock(c.add(i, 0, j), BlockState.AIR, TickWorld.UPDATE_INVISIBLE); }
		for (int y = 0; y < height; y++) for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) b.log(c.add(i, y, j));
		Pos top = c.add(0, height, 0);
		switch (species) {
			case "spruce" -> b.cone2(top, Math.max(4, height / 3), 3);
			case "jungle" -> b.blob2(top, 3, 3);
			default -> { b.layer2(top.down(), 3); b.layer2(top, 2); }
		}
		return b.done(c, true, height);
	}

	/** Places logs and leaves and counts them. */
	private static final class Builder {
		final TickWorld w; final String species; final BlockState log, leaves;
		int logs, nLeaves;
		Builder(TickWorld w, String species) {
			this.w = w; this.species = species;
			this.log = BlockState.parse("minecraft:" + species + "_log[axis=y]");
			this.leaves = BlockState.parse("minecraft:" + species + "_leaves[distance=1,persistent=false,waterlogged=false]");
		}
		void dirt(Pos p) {
			BlockState s = w.get(p);
			if (S.is(s, "grass_block") || S.is(s, "mycelium") || S.is(s, "podzol") || S.is(s, "farmland") || S.is(s, "moss_block"))
				w.setBlock(p, BlockState.of("minecraft:dirt"), TickWorld.UPDATE_ALL);
		}
		void log(Pos p) { w.setBlock(p, log, TickWorld.UPDATE_ALL); logs++; }
		void leaf(Pos p) {
			BlockState s = w.get(p);
			if (s.isAir() || w.behavior(s).replaceable(s) && !s.isFluid()) { w.setBlock(p, leaves, TickWorld.UPDATE_ALL); nLeaves++; }
		}
		/** BlobFoliagePlacer: layers from the top space down, radius max(r-1-j/2, 0); corners skipped on the top layer, else 50%. */
		void blob(Pos top, int radius, int height, Random r) {
			for (int j = 0; j >= -height; j--) {
				int k = Math.max(radius - 1 - j / 2, 0);
				for (int x = -k; x <= k; x++) for (int z = -k; z <= k; z++) {
					if (Math.abs(x) == k && Math.abs(z) == k && k > 0 && (r.nextInt(2) == 0 || j == 0)) continue;
					leaf(top.add(x, j, z));
				}
			}
		}
		void blob2(Pos top, int radius, int height) {
			for (int j = 0; j >= -height; j--) {
				int k = Math.max(radius - 1 - j / 2, 0);
				for (int x = -k; x <= k + 1; x++) for (int z = -k; z <= k + 1; z++) leaf(top.add(x, j, z));
			}
		}
		void layer(Pos y, int k, boolean skipCorners, Random r) {
			for (int x = -k; x <= k; x++) for (int z = -k; z <= k; z++) {
				if (skipCorners && Math.abs(x) == k && Math.abs(z) == k) continue;
				leaf(y.add(x, 0, z));
			}
		}
		void layer2(Pos y, int k) { for (int x = -k; x <= k + 1; x++) for (int z = -k; z <= k + 1; z++) leaf(y.add(x, 0, z)); }
		void ball(Pos c, int k) {
			for (int x = -k - 1; x <= k + 1; x++) for (int y = -k; y <= k; y++) for (int z = -k - 1; z <= k + 1; z++)
				if (x * x + y * y + z * z <= (k + 1) * (k + 1)) leaf(c.add(x, y, z));
		}
		/** Spruce-like cone: radius 0 at the top, growing by one per layer up to max, then cycling 1..max. */
		void cone(Pos top, int layers, int max, Random r) {
			int rad = 0;
			for (int j = 0; j < layers; j++) {
				for (int x = -rad; x <= rad; x++) for (int z = -rad; z <= rad; z++) {
					if (rad > 0 && Math.abs(x) == rad && Math.abs(z) == rad) continue;
					leaf(top.add(x, -j, z));
				}
				rad = rad >= max ? 1 : rad + 1;
			}
		}
		void cone2(Pos top, int layers, int max) {
			int rad = 0;
			for (int j = 0; j < layers; j++) {
				for (int x = -rad; x <= rad + 1; x++) for (int z = -rad; z <= rad + 1; z++) leaf(top.add(x, -j, z));
				rad = Math.min(max, rad + (j % 2));
			}
		}
		Tree done(Pos base, boolean mega, int height) {
			w.event(SimEvent.Type.BLOCK_GROWN, base, (mega ? "giant " : "") + species + " tree: " + logs + " logs, " + nLeaves + " leaves");
			return new Tree(species, mega, logs, nLeaves, height);
		}
	}

	/** AZALEA_TREE (simplified): rooted dirt under it, an oak-log trunk 4-6 tall, azalea leaves (1 in 4 flowering) as a blob. */
	static Tree azalea(TickWorld w, Pos pos, Random r) {
		int height = h(r, 4, 2, 0);
		for (int y = 1; y <= height; y++) if (!free(w, pos.add(0, y, 0), "minecraft:azalea")) return null;
		w.setBlock(pos.down(), BlockState.of("minecraft:rooted_dirt"), TickWorld.UPDATE_ALL);
		w.setBlock(pos, BlockState.AIR, TickWorld.UPDATE_INVISIBLE);
		int logs = 0, leaves = 0;
		for (int y = 0; y < height; y++) { w.setBlock(pos.add(0, y, 0), BlockState.parse("minecraft:oak_log[axis=y]"), TickWorld.UPDATE_ALL); logs++; }
		Pos top = pos.add(0, height, 0);
		for (int j = 0; j >= -2; j--) {
			int k = j == 0 ? 1 : 2;
			for (int x = -k; x <= k; x++) for (int z = -k; z <= k; z++) {
				Pos p = top.add(x, j, z);
				if (!w.get(p).isAir()) continue;
				String l = r.nextInt(4) == 0 ? "flowering_azalea_leaves" : "azalea_leaves";
				w.setBlock(p, BlockState.parse("minecraft:" + l + "[distance=1,persistent=false,waterlogged=false]"), TickWorld.UPDATE_ALL);
				leaves++;
			}
		}
		w.event(SimEvent.Type.BLOCK_GROWN, pos, "azalea tree: " + logs + " logs, " + leaves + " leaves");
		return new Tree("azalea", false, logs, leaves, height);
	}
}
