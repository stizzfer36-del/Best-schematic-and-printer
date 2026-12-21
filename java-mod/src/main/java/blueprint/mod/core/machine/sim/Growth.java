package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Bone meal and spreading algorithms that place many blocks: seagrass in water (BoneMealItem.growWaterPlant),
 * grass-block foliage (GrassBlock.performBonemeal), moss patches (VegetationPatchFeature with
 * CaveFeatures.MOSS_PATCH_BONEMEAL), nether forest vegetation (NetherForestVegetationFeature), sea pickles and glow
 * lichen (MultifaceSpreader). Mechanics bone_meal and grass_spread.
 */
public final class Growth {
	private Growth() {}

	static final Set<String> DIRT = Set.of("dirt", "grass_block", "podzol", "coarse_dirt", "mycelium", "rooted_dirt", "moss_block",
			"pale_moss_block", "mud", "muddy_mangrove_roots");
	static final Set<String> MOSS_REPLACEABLE;
	static {
		Set<String> s = new HashSet<>(DIRT);
		s.addAll(Set.of("stone", "granite", "diorite", "andesite", "tuff", "deepslate", "cave_vines", "cave_vines_plant"));
		MOSS_REPLACEABLE = Collections.unmodifiableSet(s);
	}

	static boolean isDirt(BlockState s) { return DIRT.contains(s.shortName()); }
	static boolean dirtOrFarmland(BlockState s) { return isDirt(s) || S.is(s, "farmland"); }
	static boolean full(TickWorld w, BlockState s) {
		double[] c = w.behavior(s).collisionY(s);
		return c != null && c[0] <= 0 && c[1] >= 1 && w.behavior(s).sturdyTop(s);
	}
	static boolean sturdyTop(TickWorld w, Pos p) { BlockState s = w.get(p); return w.behavior(s).sturdyTop(s); }
	static boolean isWaterSourceBlock(TickWorld w, Pos p) { BlockState s = w.get(p); return s.isWater() && s.isFluidSource(); }

	/** Java's (random.nextInt(3) - 1) * random.nextInt(3) / 2 offset step used by grass and seagrass bone meal. */
	private static Pos randomStep(Random r, Pos p) {
		int dx = r.nextInt(3) - 1;
		int dy = (r.nextInt(3) - 1) * r.nextInt(3) / 2;
		int dz = r.nextInt(3) - 1;
		return p.add(dx, dy, dz);
	}

	// ------------------------------------------------------------------------------------------------ water plants

	/** BoneMealItem.growWaterPlant: in a water source, 128 random walks that place seagrass (no corals: no biomes). */
	public static boolean growWaterPlant(TickWorld w, Pos pos) {
		if (!isWaterSourceBlock(w, pos)) return false;
		Random r = w.random();
		int placed = 0;
		outer:
		for (int i = 0; i < 128; i++) {
			Pos p = pos;
			for (int j = 0; j < i / 16; j++) {
				p = randomStep(r, p);
				if (full(w, w.get(p))) continue outer;
			}
			if (!seagrassCanSurvive(w, p)) continue;
			BlockState cur = w.get(p);
			if (isWaterSourceBlock(w, p)) { w.setBlock(p, S.state("seagrass"), TickWorld.UPDATE_ALL); placed++; }
			else if (S.is(cur, "seagrass") && w.get(p.up()).isWater() && r.nextInt(10) == 0) Vegetation.Seagrass.grow(w, p);
		}
		w.event(SimEvent.Type.BLOCK_GROWN, pos, "bone meal in water: " + placed + " seagrass");
		return true;
	}

	static boolean seagrassCanSurvive(TickWorld w, Pos p) {
		BlockState b = w.get(p.down());
		return w.behavior(b).sturdyTop(b) && !S.is(b, "magma_block");
	}

	// ------------------------------------------------------------------------------------------------ grass block

	/** GrassBlock.performBonemeal: 128 walks over grass blocks; short grass (7/8) or a plains flower (1/8) on air, 1/10 short -> tall grass. */
	static void grassBonemeal(TickWorld w, Pos pos) {
		Random r = w.random();
		Pos start = pos.up();
		int n = 0;
		outer:
		for (int i = 0; i < 128; i++) {
			Pos p = start;
			for (int j = 0; j < i / 16; j++) {
				p = randomStep(r, p);
				if (!S.is(w.get(p.down()), "grass_block") || full(w, w.get(p))) continue outer;
			}
			BlockState cur = w.get(p);
			if (S.is(cur, "short_grass") && r.nextInt(10) == 0) Vegetation.Plant.toDouble(w, p, "tall_grass");
			if (cur.isAir()) {
				String what;
				if (r.nextInt(8) == 0) what = r.nextInt(3) == 0 ? "poppy" : "dandelion";
				else what = "short_grass";
				if (S.is(w.get(p.down()), "grass_block") || isDirt(w.get(p.down()))) { w.setBlock(p, S.state(what), TickWorld.UPDATE_CLIENTS); n++; }
			}
		}
		w.event(SimEvent.Type.BLOCK_GROWN, pos, "bone meal on grass: " + n + " plants");
	}

	// ------------------------------------------------------------------------------------------------ moss

	/** Result of one moss patch: ground blocks turned to moss, columns that took part, plants placed. */
	public record Patch(int converted, int columns, int plants) {}

	/**
	 * VegetationPatchFeature.place for MOSS_PATCH_BONEMEAL (or the pale moss one) at the air above the moss block:
	 * x and z radius each 1-2 (+1), corners skipped, edge columns 75%, vertical range 5, depth 1, vegetation 60%
	 * (moss: short grass 50, moss carpet 25, tall grass 10, azalea 7, flowering azalea 4).
	 */
	public static Patch mossPatch(TickWorld w, Pos origin, boolean pale) {
		Random r = w.random();
		int xr = 1 + r.nextInt(2) + 1, zr = 1 + r.nextInt(2) + 1;
		String ground = pale ? "minecraft:pale_moss_block" : "minecraft:moss_block";
		LinkedHashSet<Pos> set = new LinkedHashSet<>();
		int converted = 0;
		for (int i = -xr; i <= xr; i++) {
			boolean bx = i == -xr || i == xr;
			for (int j = -zr; j <= zr; j++) {
				boolean bz = j == -zr || j == zr;
				boolean edge = bx || bz, corner = bx && bz, edgeOnly = edge && !corner;
				if (corner) continue;
				if (edgeOnly && r.nextFloat() > 0.75F) continue;
				Pos m = origin.add(i, 0, j);
				for (int k = 0; w.get(m).isAir() && k < 5; k++) m = m.down();
				for (int k = 0; !w.get(m).isAir() && k < 5; k++) m = m.up();
				Pos m2 = m.down();
				BlockState gs = w.get(m2);
				if (!w.get(m).isAir() || !w.behavior(gs).sturdyTop(gs)) continue;
				if (gs.name().equals(ground)) { set.add(m2); continue; }
				if (!(pale ? MOSS_REPLACEABLE.contains(gs.shortName()) || S.is(gs, "pale_moss_block") : MOSS_REPLACEABLE.contains(gs.shortName()))) continue;
				w.setBlock(m2, BlockState.of(ground), TickWorld.UPDATE_CLIENTS);
				converted++;
				set.add(m2);
			}
		}
		int plants = 0;
		for (Pos g : set) {
			if (!(r.nextFloat() < 0.6F)) continue;
			Pos at = g.up();
			if (!w.get(at).isAir()) continue;
			String veg;
			if (pale) veg = r.nextInt(2) == 0 ? "pale_moss_carpet" : "short_grass";
			else {
				int x = r.nextInt(96);
				veg = x < 4 ? "flowering_azalea" : x < 11 ? "azalea" : x < 36 ? "moss_carpet" : x < 86 ? "short_grass" : "tall_grass";
			}
			if (veg.equals("tall_grass")) { if (!w.get(at.up()).isAir()) continue; Vegetation.Plant.placeDouble(w, at, "tall_grass"); }
			else w.setBlock(at, S.state(veg), TickWorld.UPDATE_CLIENTS);
			plants++;
		}
		w.event(SimEvent.Type.BLOCK_GROWN, origin.down(), "moss patch: " + converted + " blocks to moss, " + plants + " plants");
		return new Patch(converted, set.size(), plants);
	}

	// ------------------------------------------------------------------------------------------------ nether

	/** NetherForestVegetationFeature (spread width 3, height 1): 9 tries at triangular offsets -2..2 around the space above the nylium. */
	static int netherVegetation(TickWorld w, Pos origin, boolean warped, boolean sprouts) {
		Random r = w.random();
		int n = 0;
		for (int m = 0; m < 9; m++) {
			Pos p = origin.add(r.nextInt(3) - r.nextInt(3), 0, r.nextInt(3) - r.nextInt(3));
			String s;
			if (sprouts) s = "nether_sprouts";
			else if (warped) { int x = r.nextInt(100); s = x < 85 ? "warped_roots" : x < 86 ? "crimson_roots" : x < 99 ? "warped_fungus" : "crimson_fungus"; }
			else { int x = r.nextInt(99); s = x < 87 ? "crimson_roots" : x < 98 ? "crimson_fungus" : "warped_fungus"; }
			if (w.get(p).isAir() && Vegetation.Plant.netherSoil(w.get(p.down()))) { w.setBlock(p, S.state(s), TickWorld.UPDATE_CLIENTS); n++; }
		}
		return n;
	}

	// ------------------------------------------------------------------------------------------------ sea pickles

	/** SeaPickleBlock.performBonemeal: a diamond (widths 1,3,5,3,1) two layers deep; 1/6 per water spot on a coral block gets 1-4 pickles. */
	static int seaPickles(TickWorld w, Pos pos) {
		Random r = w.random();
		int jw = 1, l = 0, m = pos.x() - 2, n = 0, placed = 0;
		for (int o = 0; o < 5; o++) {
			for (int p = 0; p < jw; p++) {
				int q = 2 + pos.y() - 1;
				for (int y = q - 2; y < q; y++) {
					Pos bp = new Pos(m + o, y, pos.z() - n + p);
					if (!bp.equals(pos) && r.nextInt(6) == 0 && w.get(bp).isWater()) {
						if (isCoralBlock(w.get(bp.down()))) {
							w.setBlock(bp, S.state("sea_pickle[pickles=" + (r.nextInt(4) + 1) + ",waterlogged=true]"), TickWorld.UPDATE_ALL);
							placed++;
						}
					}
				}
			}
			if (l < 2) { jw += 2; n++; } else { jw -= 2; n--; }
			l++;
		}
		return placed;
	}

	static boolean isCoralBlock(BlockState s) { String n = s.shortName(); return n.endsWith("_coral_block") && !n.startsWith("dead_"); }

	// ------------------------------------------------------------------------------------------------ glow lichen

	static final Dir[] ALL = Dir.values();

	static boolean hasFace(BlockState s, Dir d) { return S.bool(s, d.id()); }

	private static boolean canAttach(TickWorld w, Pos p, Dir face) {
		BlockState s = w.get(p.offset(face));
		return full(w, s); // a full block's face toward the lichen
	}

	private static boolean canSpreadInto(TickWorld w, Pos p, Dir face, String block) {
		BlockState s = w.get(p);
		if (s.isAir()) return true;
		if (s.isWater() && s.isFluidSource()) return true;
		return s.name().equals(block) && !hasFace(s, face);
	}

	/**
	 * MultifaceSpreader.spreadFromRandomFaceTowardRandomDirection with the default spread types (same position, same
	 * plane, wrap around). With {@code dryRun} it only reports whether a spread is possible.
	 */
	static boolean spreadLichen(TickWorld w, Pos pos, BlockState s, boolean dryRun) {
		List<Dir> faces = new ArrayList<>(List.of(ALL));
		if (!dryRun) Collections.shuffle(faces, w.random());
		for (Dir f : faces) {
			if (!hasFace(s, f)) continue;
			List<Dir> dirs = new ArrayList<>(List.of(ALL));
			if (!dryRun) Collections.shuffle(dirs, w.random());
			for (Dir d : dirs) {
				if (d == f || d == f.opposite()) continue;
				// same position, new face d
				if (!hasFace(s, d) && canAttach(w, pos, d)) { if (!dryRun) addFace(w, pos, s.name(), d); return true; }
				// same plane: neighbour d keeps face f
				Pos n = pos.offset(d);
				if (canSpreadInto(w, n, f, s.name()) && canAttach(w, n, f)) { if (!dryRun) addFace(w, n, s.name(), f); return true; }
				// wrap around: neighbour d+f, face d.opposite
				Pos wa = n.offset(f);
				if (canSpreadInto(w, wa, d.opposite(), s.name()) && canAttach(w, wa, d.opposite())) { if (!dryRun) addFace(w, wa, s.name(), d.opposite()); return true; }
			}
		}
		return false;
	}

	private static void addFace(TickWorld w, Pos p, String block, Dir face) {
		BlockState cur = w.get(p);
		BlockState ns;
		if (cur.name().equals(block)) ns = S.with(cur, face.id(), true);
		else {
			boolean water = cur.isWater();
			StringBuilder b = new StringBuilder(block).append('[');
			for (Dir d : ALL) b.append(d.id()).append('=').append(d == face).append(',');
			b.append("waterlogged=").append(water).append(']');
			ns = BlockState.parse(b.toString());
		}
		w.setBlock(p, ns, TickWorld.UPDATE_ALL);
		w.event(SimEvent.Type.BLOCK_GROWN, p, "glow lichen spread to the " + face.id() + " face");
	}
}
