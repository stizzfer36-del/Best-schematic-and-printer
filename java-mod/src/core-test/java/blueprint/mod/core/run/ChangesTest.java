package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import java.util.*;

public final class ChangesTest {
	private static String say(List<Events.Event> l) { StringJoiner s = new StringJoiner(" "); for (var e : l) s.add(e.type() + ":" + e.what() + ":" + (int) e.n()); return s.toString(); }
	private static Changes.Now now(Object world, boolean alive, double health, int food, boolean night, String screen, Map<String, Integer> bag) { return new Changes.Now(world, "home", alive, health, food, night, screen, bag); }
	public static void main(String[] a) {
		Object w = new Object(), v = new Object();
		Changes c = new Changes();
		same("", say(c.see(1, null, "")), "no character, nothing to say");
		same("WORLD_CHANGED:home:0", say(c.see(2, now(w, true, 20, 20, false, null, Map.of()), "")), "the first look");
		same("", say(c.see(3, now(w, true, 20, 20, false, null, Map.of()), "")), "nothing changed");
		same("BAG_CHANGED:dirt:3 BAG_CHANGED:stone:5", say(c.see(4, now(w, true, 20, 20, false, null, Map.of("stone", 5, "dirt", 3)), "")), "found something");
		same("BAG_CHANGED:dirt:-3 BAG_CHANGED:stone:-1", say(c.see(5, now(w, true, 20, 20, false, null, Map.of("stone", 4)), "")), "used something");
		same("HURT:zombie:4", say(c.see(6, now(w, true, 16, 20, false, null, Map.of("stone", 4)), "zombie")), "hurt, and by whom");
		same("HUNGRY::14", say(c.see(7, now(w, true, 18, 14, false, null, Map.of("stone", 4)), "zombie")), "healing is no news, hunger is");
		same("", say(c.see(8, now(w, true, 18, 13, false, null, Map.of("stone", 4)), "")), "told once a level");
		same("HUNGRY::5 NIGHT::0", say(c.see(9, now(w, true, 18, 5, true, null, Map.of("stone", 4)), "")), "night");
		same("SCREEN_OPENED:Chest:0", say(c.see(10, now(w, true, 18, 5, true, "Chest", Map.of("stone", 4)), "")), "a screen");
		same("SCREEN_CLOSED:Chest:0 SCREEN_OPENED:Furnace:0", say(c.see(11, now(w, true, 18, 5, true, "Furnace", Map.of("stone", 4)), "")), "another one");
		same("HURT:lava:18 DIED:lava:0 DAY::0 SCREEN_CLOSED:Furnace:0 BAG_CHANGED:stone:-4", say(c.see(12, now(w, false, 0, 5, false, null, Map.of()), "lava")), "died");
		same("RESPAWNED:home:20", say(c.see(13, now(w, true, 20, 20, false, null, Map.of()), "")), "alive again");
		same("WORLD_CHANGED:home:0", say(c.see(14, now(v, true, 5, 3, true, null, Map.of("gold", 1)), "")), "another world is no loss of health or gain of gold");
		same("", say(c.see(15, null, "")), "loading");
		same("BAG_CHANGED:gold:-1", say(c.see(16, now(v, true, 5, 3, true, null, Map.of()), "")), "and on from there");
		done(ChangesTest.class);
	}
}
