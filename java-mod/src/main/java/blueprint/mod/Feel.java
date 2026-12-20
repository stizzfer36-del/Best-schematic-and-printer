package blueprint.mod;

import com.google.gson.*;
import java.nio.file.*;

/**
 * How the Printer moves and how it feels: three ready profiles and one of the player's own. Changes how it moves and when it clicks, never what it builds.
 * Plain getters and setters for the menu. Setting a number while a ready profile is chosen copies that profile into OWN first. Saved at once.
 */
public final class Feel {
	public enum Profile { CALM, NORMAL, FAST, OWN }
	/**
	 * gait: 0 walks, 1 also sprints, 2 also jumps while sprinting on long clear stretches. turn: top speed of the camera, degrees per second.
	 * smooth: milliseconds over which every change of turning speed is spread. click: least ticks from one click to the next, 0 = as soon as the aim is right.
	 * pause: ticks of rest after each spot. ahead: blocks before a spot from which it already looks at the work and clicks, 0 = only once it stands.
	 * vary: how many percent slower than the best a way or a spot may be to be chosen now and then, 0 = always the best.
	 */
	public record Values(int gait, int turn, int smooth, int click, int pause, int ahead, int vary) {
		public Values { gait = Math.clamp(gait, 0, 2); turn = Math.clamp(turn, 60, 1440); smooth = Math.clamp(smooth, 0, 250); click = Math.clamp(click, 0, 20); pause = Math.clamp(pause, 0, 40); ahead = Math.clamp(ahead, 0, 6); vary = Math.clamp(vary, 0, 50); }
	}
	static final Values CALM = new Values(0, 360, 120, 4, 2, 0, 10), NORMAL = new Values(1, 540, 80, 2, 2, 3, 10), FAST = new Values(2, 900, 40, 0, 0, 4, 10);
	private Profile profile = Profile.CALM; private Values own = NORMAL; private boolean oneByOne; private Path file;

	static Values ready(Profile p) { return p == Profile.CALM ? CALM : p == Profile.NORMAL ? NORMAL : FAST; }
	/** What counts right now. flowing = Printer.fast, which the plain Speed button switches by itself. */
	Values now(boolean flowing) { return profile == Profile.OWN && flowing != oneByOne ? own : flowing ? ready(profile == Profile.CALM || profile == Profile.OWN ? Profile.FAST : profile) : CALM; }
	/** Does this profile place in a flow, with the answers read later? CALM and "one by one" wait for each block. */
	boolean flows() { return profile != Profile.CALM && !(profile == Profile.OWN && oneByOne); }

	public Profile profile() { return profile; }
	void profile(Profile p) { profile = p; save(); } // through Printer.pick, which also sets the way of working
	public Values values() { return profile == Profile.OWN ? own : ready(profile); }
	private void own(Values v) { own = v; if (profile != Profile.OWN) { oneByOne = profile == Profile.CALM; profile = Profile.OWN; } save(); }
	public int gait() { return values().gait; } public void gait(int n) { Values v = values(); own(new Values(n, v.turn, v.smooth, v.click, v.pause, v.ahead, v.vary)); }
	public int turn() { return values().turn; } public void turn(int n) { Values v = values(); own(new Values(v.gait, n, v.smooth, v.click, v.pause, v.ahead, v.vary)); }
	public int smooth() { return values().smooth; } public void smooth(int n) { Values v = values(); own(new Values(v.gait, v.turn, n, v.click, v.pause, v.ahead, v.vary)); }
	public int click() { return values().click; } public void click(int n) { Values v = values(); own(new Values(v.gait, v.turn, v.smooth, n, v.pause, v.ahead, v.vary)); }
	public int pause() { return values().pause; } public void pause(int n) { Values v = values(); own(new Values(v.gait, v.turn, v.smooth, v.click, n, v.ahead, v.vary)); }
	public int ahead() { return values().ahead; } public void ahead(int n) { Values v = values(); own(new Values(v.gait, v.turn, v.smooth, v.click, v.pause, n, v.vary)); }
	public int vary() { return values().vary; } public void vary(int n) { Values v = values(); own(new Values(v.gait, v.turn, v.smooth, v.click, v.pause, v.ahead, n)); }
	/** Wait for the server's answer after each block. After setting it call Printer.pick(OWN). */
	public boolean oneByOne() { return !flows(); } public void oneByOne(boolean on) { own(values()); oneByOne = on; save(); }

	void open(Path f) {
		file = f; if (!Files.exists(f)) return;
		try {
			JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject(), v = o.getAsJsonObject("own"); Profile p = Profile.valueOf(o.get("profile").getAsString());
			own = new Values(v.get("gait").getAsInt(), v.get("turn").getAsInt(), v.get("smooth").getAsInt(), v.get("click").getAsInt(), v.get("pause").getAsInt(), v.get("ahead").getAsInt(), v.has("vary") ? v.get("vary").getAsInt() : 10); oneByOne = o.get("oneByOne").getAsBoolean(); profile = p;
		} catch (Exception e) { BlueprintMod.LOG.warn("Could not read {}: calm is used", f, e); }
	}
	private void save() {
		if (file == null) return; Gson g = new GsonBuilder().setPrettyPrinting().create(); JsonObject o = new JsonObject(); o.addProperty("profile", profile.name()); o.addProperty("oneByOne", oneByOne); o.add("own", g.toJsonTree(own));
		try { Files.createDirectories(file.getParent()); Files.writeString(file, g.toJson(o)); } catch (java.io.IOException e) { BlueprintMod.LOG.error("Could not save {}", file, e); }
	}
}
