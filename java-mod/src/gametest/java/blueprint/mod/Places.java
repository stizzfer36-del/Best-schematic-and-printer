package blueprint.mod;

import java.util.*;

/** Floors and blocks to try the motion on, as commands. Used in the client and by the check without a client (src/offline). */
final class Places {
	static final List<String> CLEAR = List.of("fill -12 -60 -12 12 -48 12 air", "fill -12 -64 -12 12 -64 12 bedrock", "fill -12 -63 -12 12 -62 12 dirt", "fill -12 -61 -12 12 -61 12 grass_block");
	static int start(String place) { return place.equals("ladders") ? -58 : place.equals("scaffolding") ? -54 : place.startsWith("blocks") || place.startsWith("slow") ? -57 : -60 + (place.matches("slabs|carpet.*") ? 1 : 0); }
	static Map<String, List<String>> all() {
		// name, then commands that make the place around the start (0 -60 0)
		Map<String, List<String>> places = new LinkedHashMap<>();
		places.put("grass", List.of());
		places.put("blocks and gaps", List.of("fill -9 -60 -9 9 -60 9 stone", "fill -5 -60 -9 -4 -60 9 air", "fill 3 -60 -9 4 -60 9 air", "fill -9 -59 4 9 -59 5 stone", "fill -9 -58 5 9 -58 5 stone"));
		places.put("slabs", List.of("fill -9 -60 -9 9 -60 9 smooth_stone_slab", "fill -9 -60 2 9 -60 4 stone", "fill -9 -60 -6 9 -60 -4 air"));
		places.put("stairs", List.of("fill -9 -60 1 9 -60 1 stone_stairs[facing=south]", "fill -9 -60 2 9 -60 9 stone", "fill -9 -59 2 9 -59 2 stone_stairs[facing=south]", "fill -9 -59 3 9 -59 9 stone", "fill -9 -60 -3 9 -60 -3 stone_stairs[facing=north]", "fill -9 -60 -9 9 -60 -4 stone"));
		places.put("fences and walls", List.of("fill -9 -60 2 9 -60 2 oak_fence", "fill 3 -60 -9 3 -60 9 cobblestone_wall", "fill -3 -60 -9 -3 -60 9 oak_fence_gate"));
		places.put("carpet and snow", List.of("fill -9 -60 -9 9 -60 9 white_carpet", "fill -9 -60 2 9 -60 9 snow[layers=3]", "fill -9 -60 -9 9 -60 -2 snow[layers=6]"));
		places.put("ladders", List.of("fill -1 -60 2 1 -50 2 stone", "fill -1 -60 1 1 -50 1 ladder[facing=north]", "fill -1 -60 -2 1 -50 -2 stone", "fill -1 -60 -1 1 -50 -1 ladder[facing=south]"));
		places.put("scaffolding", List.of("fill -2 -60 -2 2 -55 2 scaffolding[distance=0,bottom=false]"));
		places.put("water", List.of("fill -9 -63 -9 9 -61 9 water", "fill -9 -61 4 9 -61 9 stone"));
		places.put("flowing water", List.of("fill -9 -60 -9 9 -60 9 stone", "fill -8 -60 -8 8 -60 8 air", "setblock 0 -60 8 water", "setblock -8 -60 0 water"));
		places.put("soul sand", List.of("fill -9 -61 -9 9 -61 9 soul_sand"));
		places.put("ice", List.of("fill -9 -61 -9 9 -61 0 ice", "fill -9 -61 1 9 -61 9 blue_ice"));
		places.put("slime", List.of("fill -9 -61 -9 9 -61 9 slime_block", "fill -9 -60 4 9 -59 9 slime_block"));
		places.put("honey", List.of("fill -9 -61 -9 9 -61 9 honey_block", "fill -9 -60 3 9 -56 3 honey_block"));
		places.put("low ceiling", List.of("fill -9 -58 -9 9 -58 9 glass", "fill 3 -59 -9 5 -59 9 glass_pane"));
		places.put("cobweb and berries", List.of("fill -9 -60 2 9 -60 4 cobweb", "fill -9 -60 -4 9 -60 -2 sweet_berry_bush[age=1]"));
		places.put("speed potion", List.of("effect give @a speed 600 1 true")); places.put("jump potion", List.of("effect clear @a", "effect give @a jump_boost 600 1 true")); places.put("slow falling", List.of("effect clear @a", "effect give @a slow_falling 600 0 true", "fill -9 -60 -9 0 -58 9 stone"));
		return places;
	}
}
