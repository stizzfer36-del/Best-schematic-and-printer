package blueprint.mod.core.machine;

import blueprint.mod.core.machine.sim.*;
import java.util.*;

/** The verdict on a finished farm: does it work and how much does it give, or what to look at first, or why it cannot be told. */
public final class Farm {
	private Farm() {}
	public enum Kind { WORKS, SLOW, NOTHING, NOT_BUILT, CANNOT }
	public record Verdict(Kind kind, double perHour, String suspect, String text) {}
	/**
	 * What was found before watching. wrong: blocks that differ from the design. loaded: every chunk of it. dark: power that the design has and the world has not. dry: missing water.
	 * line: what the trace of the items says when it found a fault, or "". dupers: the build holds one. perHour: expected, from the simulator or the growth model ("" as from: unknown).
	 * quiet: the longest stretch in seconds in which the simulated farm gave nothing, -1: not known.
	 * output: how the output is counted ("the marked chest at ..."), or "" when it cannot be. blind: blocks nobody can judge. inputs: things that need filling and that cannot be seen from outside.
	 */
	public record Facts(List<String> wrong, boolean loaded, List<String> dark, List<String> dry, String line, boolean dupers, double perHour, String from, String output, List<String> blind, List<String> inputs, double quiet) {
		public Facts(List<String> wrong, boolean loaded, List<String> dark, List<String> dry, String line, boolean dupers, double perHour, String from, String output, List<String> blind, List<String> inputs) { this(wrong, loaded, dark, dry, line, dupers, perHour, from, output, blind, inputs, -1); }
	}
	/** As from: the growth model. It says what grows at most, not when it is harvested, so less than that is no fault. */
	public static final String PLANTS = "the plants alone";
	/** As from: a run of the copied farm. Only this says that something should have come out by now. */
	public static final String SIMULATOR = "the simulator";

	/** Longest and shortest time to watch, in seconds. */
	public static final int MOST = 900, LEAST = 45;
	/** Long enough that a farm giving what is expected would show it (nothing at all in that time: less than 1 in 100), but no longer than MOST. */
	public static int watch(double perHour) { return perHour <= 0 ? 180 : (int) Math.clamp(Math.ceil(5 * 3600 / perHour) + 30, LEAST, MOST); }

	/** The same, and long enough for a farm that harvests now and then: twice its longest quiet stretch in the simulator (seconds; under 0: not known). When even MOST is too short for that, nobody stands there for it. */
	public static int watch(double perHour, double quiet) { return 2 * quiet > MOST ? watch(perHour) : (int) Math.clamp(Math.max(watch(perHour), Math.ceil(2 * quiet) + 30), LEAST, MOST); }

	/** What settles it before anything is watched, or null: go on and watch. */
	public static Verdict before(Facts f) {
		if (!f.loaded) return cannot("part of it is not loaded; stand closer");
		if (!f.wrong.isEmpty()) return new Verdict(Kind.NOT_BUILT, 0, f.wrong.getFirst(), "not built right yet: " + f.wrong.getFirst() + (f.wrong.size() > 1 ? " and " + (f.wrong.size() - 1) + " more" : ""));
		if (f.dupers) return cannot("it holds a duper: " + Dupers.SAYS);
		return null;
	}
	/** items: what came out while watching. moved: parts were seen to move. seconds: how long it was watched, waiting for the first item included. */
	public static Verdict judge(Facts f, int seconds, double items, boolean moved) {
		Verdict b = before(f); if (b != null) return b;
		if (f.output.isEmpty()) return items > 0 ? new Verdict(Kind.WORKS, items * 3600 / seconds, "", "works, seen giving about " + round(items * 3600 / seconds) + " per hour") : cannot("no output can be counted. Mark its chest as a supply chest" + (moved ? "; its parts do move" : "") + (suspects(f).isEmpty() ? "" : ". Look at: " + suspects(f).getFirst()));
		if (seconds < 20) return cannot("it was watched for " + seconds + " s only");
		double rate = items * 3600 / seconds, expect = f.perHour * seconds / 3600;
		if (items <= 0) {
			List<String> s = suspects(f);
			if (s.isEmpty() && f.from.isEmpty()) return cannot("nothing came out in " + time(seconds) + ", and how much it should give is not known");
			if (s.isEmpty() && f.from.equals(PLANTS)) return cannot("nothing came out in " + time(seconds) + ". Its plants could give up to " + round(f.perHour) + " per hour, but how often it harvests is not known; watch longer");
			if (seconds < 2 * f.quiet) return cannot("nothing came out in " + time(seconds) + ", but in the simulator it is quiet for up to " + time((int) Math.ceil(f.quiet)) + " as well; watch longer" + (s.isEmpty() ? "" : ". Look at: " + s.getFirst()));
			if (s.isEmpty() && expect < 4) return cannot("nothing came out in " + time(seconds) + ", but at about " + round(f.perHour) + " per hour that can be chance; watch longer");
			if (s.isEmpty()) s = List.of(moved ? "the way of the items: its parts move but nothing arrives" : f.inputs.isEmpty() ? "its clock or sensor: no part moved" : "what must be filled in: " + f.inputs.getFirst());
			return new Verdict(Kind.NOTHING, 0, s.getFirst(), "built right but gives nothing in " + time(seconds) + ", first suspect: " + s.getFirst());
		}
		if (!f.from.isEmpty() && !f.from.equals(PLANTS) && expect >= 12 && items < expect / 3 && seconds >= 2 * f.quiet) { List<String> s = suspects(f); return new Verdict(Kind.SLOW, rate, s.isEmpty() ? "" : s.getFirst(), "works, " + round(rate) + " per hour, far below the " + round(f.perHour) + " " + f.from + " gives" + (s.isEmpty() ? "" : ", first suspect: " + s.getFirst())); }
		return new Verdict(Kind.WORKS, rate, "", "works, " + round(rate) + " per hour" + (f.from.isEmpty() ? "" : " (" + f.from + ": " + (f.from.equals(PLANTS) ? "at most " : "") + round(f.perHour) + ")") + (items < 10 ? ", counted from few items" : ""));
	}
	/** What the simulated run gave: per hour into all chests, per hour into those that are counted, how many mobs came by themselves, whether it was played to its end, and whether its plants give at least half of it: then it needs no mobs. */
	public record Played(double all, double counted, int mobs, boolean whole, boolean plants) {
		public Played(double all, double counted, int mobs, boolean whole) { this(all, counted, mobs, whole, false); }
	}
	/**
	 * A second look at "gives nothing", because a farm that works must never be called broken. That verdict stays only when the simulator says that something should have come into the
	 * counted chests by now, or when a whole run gives nothing either and something is wrong with it. played: null when there was no run that counts. chests: what makes counting useless, or "".
	 */
	public static Verdict settle(Facts f, Verdict v, Played played, String chests) {
		if (f.output.isEmpty() || v.kind != Kind.NOTHING && v.kind != Kind.CANNOT) return v;
		String look = v.suspect.isEmpty() ? "" : ". Look at: " + v.suspect;
		if (!chests.isEmpty()) return cannot("nothing was counted, but " + chests + look);
		if (played != null && played.counted < played.all * .99) return cannot("nothing came into the marked chests, but in the simulator items come into others too; mark all of them" + look);
		if (v.kind == Kind.CANNOT) return v;
		if (played != null && played.mobs > 0 && !played.plants) return cannot("nothing came out, but whether mobs come depends on what is round it: dark caves, the difficulty, where you stand" + look);
		if (played != null && played.whole && played.all <= 0) return new Verdict(v.kind, 0, v.suspect, v.text + ". The simulator gets nothing out of it either");
		return f.from.equals(SIMULATOR) ? v : cannot("nothing came out, and no simulated run says that something should have" + look);
	}
	/** In the order somebody would look: power, water, the item line, what it is fed with, blocks nobody can judge. */
	static List<String> suspects(Facts f) { List<String> l = new ArrayList<>(f.dark); l.addAll(f.dry); if (!f.line.isEmpty()) l.add(f.line); if (!f.blind.isEmpty()) l.add("a block that cannot be judged: " + f.blind.getFirst()); return l; }
	private static Verdict cannot(String why) { return new Verdict(Kind.CANNOT, 0, "", "cannot judge: " + why); }
	static String round(double d) { return d >= 1000 ? String.format(Locale.ROOT, "%,d", Math.round(d / 10) * 10) : d >= 20 ? "" + Math.round(d) : String.format(Locale.ROOT, "%.1f", d); }
	private static String time(int s) { return s < 120 ? s + " s" : s / 60 + " min"; }

	/** Is there a source beside it that never goes off by itself? Any other rail may well be without power for a moment. */
	private static boolean steady(Grid g, Pos p) { for (Dir d : Dir.values()) { BlockState s = g.at(p.offset(d)); if (s.shortName().equals("redstone_block") || s.shortName().equals("lever") && "true".equals(s.get("powered"))) return true; } return false; }
	/** Power sources and water the design has and the world lacks, and what must be filled by hand. */
	public record Needs(List<String> dark, List<String> dry, List<String> inputs) {}
	public static Needs needs(Grid design, Grid now) {
		List<String> dark = new ArrayList<>(), dry = new ArrayList<>(), in = new ArrayList<>(); boolean anyPower = false, needPower = false;
		for (var p : design.all(s -> true)) {
			var a = design.at(p); var b = now.at(p); String n = a.shortName(), at = " at " + Grid.say(p); if (now.unseen.contains(p)) continue;
			if (n.equals("lever")) { anyPower = true; if ("true".equals(a.get("powered")) && !"true".equals(b.get("powered"))) dark.add("the lever" + at + " is off, in the design it is on"); }
			else if (n.equals("redstone_block") || n.startsWith("redstone_torch") || n.equals("redstone_wall_torch") || n.equals("observer") || n.endsWith("_button") || n.endsWith("_pressure_plate") || n.equals("daylight_detector") || n.equals("target") || n.equals("tripwire_hook") || n.equals("detector_rail") || n.equals("comparator") || n.equals("trapped_chest") || n.endsWith("sculk_sensor") || n.equals("lectern") || n.equals("jukebox") || n.equals("lightning_rod")) anyPower = true;
			else if (n.equals("powered_rail")) { needPower = true; if ("true".equals(a.get("powered")) && "false".equals(b.get("powered")) && steady(design, p)) dark.add("the powered rail" + at + " has no power"); }
			else if (n.equals("piston") || n.equals("sticky_piston") || n.equals("dispenser") || n.equals("dropper") || n.equals("crafter")) needPower = true;
			if (n.equals("water") && "0".equals(a.props().getOrDefault("level", "0")) && !b.isWater() && !b.shortName().equals("bubble_column") && !b.shortName().endsWith("ice")) dry.add("the water" + at + " is gone");
			else if ("true".equals(a.get("waterlogged")) && "false".equals(b.get("waterlogged"))) dry.add("the " + Verify.name(n) + at + " has no water in it");
			if (n.equals("dispenser") || n.endsWith("furnace") || n.equals("smoker") || n.equals("crafter")) { var c = now.contents.get(p); if (c == null) in.add("the " + Verify.name(n) + at + " (not visible from outside)"); else if (c.isEmpty()) in.add("the " + Verify.name(n) + at + " is empty"); }
		}
		if (needPower && !anyPower) dark.add("nothing in it gives power");
		return new Needs(dark, dry, in);
	}
}
