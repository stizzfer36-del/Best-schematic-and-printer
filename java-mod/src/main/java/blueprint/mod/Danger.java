package blueprint.mod;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;

/**
 * The danger meter. Plays the next seconds forward many times in a small model, with blows that land or miss by chance, once for every choice, and says how often the character gets low or dies.
 * Only numbers go in and come out, nothing of the game: what everything does (damage after armour, cooldowns, reach, speed) was asked from the game before, and a recorded scene can be played again anywhere.
 */
public final class Danger {
	private Danger() { }
	/** The limits, all in one place. Below CALM: fight on. Above NEVER: do not start it. Above LEAVE: run at once and stop building. Health below LOW counts as a danger of its own. */
	public static final int CALM = 20, NEVER = 50, LEAVE = 80; public static final double LOW = 8;
	static final int TICKS = 300, ROUNDS = 200, FIRST = 32;

	/**
	 * One that can hurt. away: blocks. damage, shot, blast: health lost per hit, armour already counted. every, shotEvery: ticks between two. pace: blocks per tick.
	 * melee: hits per second while it is close. aim: chance of each shot to hit. here: chance that it takes part at all (heard behind a wall, or only a dark place).
	 */
	record Foe(String name, double away, double health, double damage, int every, double pace, double shot, int shotEvery, double range, double blast, boolean tall, boolean swoops, double melee, double aim, double here) { }
	/** One weapon in one technique: health each foe loses per blow, per sweep beside it, per arrow. late: ticks until it is in the hand. */
	record Arm(String way, String weapon, double delay, double late, double[] hit, double[] sweep, double[] bow, double bowDelay) { }
	/** The place and the character. room: blocks to step back. edge: share of the directions in which a push ends in a fall or in lava, fall: health that costs. burn: health per second from fire, poison, wither or no air, for burnFor seconds. heal: health from the best thing to eat or drink, in healTicks. flight: blocks to the refuge, hidden: out of sight there. */
	record Scene(double health, double max, boolean totem, boolean shield, double walk, double run, double room, double edge, double fall, double burn, double burnFor, double heal, int healTicks, double flight, boolean hidden, boolean eats, List<Foe> foes, List<Arm> arms) { }
	enum Choice { FIGHT, HEAL, RUN }
	/** low, die: chance to get low, to die. least, most: the range in which 9 of 10 rounds lose health. bad: what is lost in the worst 5 %. seconds: until the last one is dead. done: share of rounds in which that happens in time. */
	record Result(double low, double die, double least, double mean, double most, double bad, double seconds, double done) {
		/** 0 to 100. Dying weighs far more than getting low: one chance in ten is already 34. */
		int danger() { return (int) Math.round(100 * (1 - Math.pow(1 - die, 4) * (1 - .4 * low))); }
	}

	private static long mix; // only one thread plays
	private static double dice() { mix ^= mix << 13; mix ^= mix >>> 7; mix ^= mix << 17; return (mix >>> 11) * 0x1p-53; }
	/** How much of the usual chance to be hit is left with each technique. Fitted on recorded fights. */
	static double open(String way, boolean shield) { return switch (way) { case "shield" -> shield ? .4 : 1; case "hit", "sprint" -> .35; case "sweep" -> .6; default -> 1; }; } // a jump ends close to him: against piglins and vindicators 12 fights with jumps only cost 4 to 17 health each, 23 without a jump cost none

	static Result play(Scene s, Arm a, Choice what, int rounds, long seed) {
		mix = seed * 0x9E3779B97F4A7C15L | 1; int n = s.foes.size(), low = 0, die = 0, ended = 0; double[] lost = new double[rounds], at = new double[n], hp = new double[n], pace = new double[n]; double time = 0; int[] cool = new int[n], shoot = new int[n], back = new int[n], wait = new int[n];
		boolean sprint = a != null && a.way.equals("sprint"), tower = a != null && a.way.equals("tower"), narrow = a != null && a.way.equals("narrow"), still = tower || narrow || a != null && a.way.equals("shield"), crit = a != null && a.way.equals("crit"), away = what == Choice.RUN; double open = away ? .5 : a == null ? 1 : open(a.way, s.shield); Foe[] f = s.foes.toArray(new Foe[0]);
		for (int r = 0; r < rounds; r++) {
			double h = s.health, gone = 0, total = 0, dealt = 0, room = s.room, ran = 0, last = 0, ready = (a == null ? 0 : a.late) + dice() * 8, draw = 0; int safe = -99, left = 0, t = 0, heal = what == Choice.HEAL ? s.healTicks + 6 + (int) (dice() * 6) : 0; boolean totem = s.totem, dead = false, under = false;
			for (int i = 0; i < n; i++) { boolean here = dice() < f[i].here; at[i] = f[i].away; hp[i] = here ? f[i].health : 0; if (here) { left++; total += hp[i]; } pace[i] = f[i].pace * (.8 + .35 * dice()); cool[i] = (int) (dice() * 6); shoot[i] = f[i].shotEvery == 0 ? 0 : (int) (f[i].shotEvery * (.2 + .8 * dice())); back[i] = 0; wait[i] = (int) (dice() * (f[i].here < 1 ? 160 : 12)); }
			for (; t < TICKS && left > 0; t++) {
				int near = -1; for (int i = 0; i < n; i++) if (hp[i] > 0 && (near < 0 || at[i] < at[near])) near = i; if (near < 0) { left = 0; break; } /* the last one blew itself up */ Foe k = f[near]; double step = 0; ready--;
				if (away) { if (ran < s.flight || at[near] < 6) { step = s.run; ran += step; } }
				else if (heal > 0) { step = room > 0 ? s.walk * .2 : 0; room -= step; if (--heal == 0) h = Math.min(h + s.heal, s.max + 8); }
				else if (a == null) { }
				else if (a.bow != null && at[near] > 5.5) { if (++draw >= a.bowDelay + 4) { draw = 0; if (dice() < (k.shotEvery > 0 ? .5 : .85)) { hp[near] -= a.bow[near]; dealt += a.bow[near]; back[near] = 4; } } }
				else if (at[near] <= 3.1 && ready <= 0 && !(k.swoops && t % 120 > 10)) { ready = Math.max(a.delay, crit ? 12 : 10) + dice() * 5; if (dice() < .92) { hp[near] -= a.hit[near]; dealt += a.hit[near]; back[near] = sprint ? 7 : 4; if (a.sweep != null) for (int i = 0; i < n; i++) if (i != near && hp[i] > 0 && Math.abs(at[i] - at[near]) < 1.2) { hp[i] -= a.sweep[i]; dealt += a.sweep[i]; back[i] = 4; } } }
				else if (!still && ready <= (crit ? 7 : 4)) { if (at[near] > 2.9) { step = -(at[near] > 5 ? s.run * .85 : s.walk * .6); room += s.walk * .3; } }
				else if (!still && at[near] < (k.blast > 0 ? 3.8 : 2.7) && room > 0) { step = s.walk * .6; room -= step; }
				left = 0; double hit = 0;
				for (int i = 0; i < n; i++) {
					if (hp[i] <= 0) continue; left++; Foe g = f[i]; if (wait[i] > 0) { wait[i]--; continue; } at[i] += i == near ? step : step * .6; cool[i]--; if (back[i] > 0) { back[i]--; at[i] += .22; } else if (at[i] > 1.2 && !(g.shotEvery > 0 && at[i] < Math.min(g.range, 9)) && !(narrow && i != near && at[i] < 2.4)) at[i] -= pace[i]; if (at[i] < .6) at[i] = .6;
					if (g.blast > 0) { if (at[i] < 3 && dice() < g.melee / 20 * open) { hit = Math.max(hit, s.shield && still ? 0 : g.blast); hp[i] = 0; } }
					else if (g.damage > 0 && at[i] < 3.2 && cool[i] <= 0 && !(g.swoops && t % 120 > 10) && !(tower && !g.tall && t > 45) && !(narrow && i != near) && dice() < g.melee / 20 * open) { hit = Math.max(hit, g.damage); cool[i] = g.every / 2; }
					if (g.shotEvery > 0 && at[i] < g.range && --shoot[i] <= 0) { shoot[i] = (int) (g.shotEvery * (.8 + .4 * dice())); if (!(away && s.hidden && ran >= s.flight) && dice() < g.aim * (s.shield && still ? .4 : 1)) hit = Math.max(hit, g.shot); }
				}
				if (s.burn > 0 && t < s.burnFor * 20 && t % 20 == 19) hit += s.burn;
				if (hit > 0) { if (t - safe < 10) { double more = Math.max(0, hit - last); last = Math.max(last, hit); hit = more; } else { last = hit; safe = t; if (s.edge > 0 && dice() < s.edge) hit += s.fall; } h -= hit; gone += hit; if (h < LOW && hit > 0) under = true; if (h <= 0) { if (!totem) { dead = true; break; } totem = false; h = 9; } }
				else if (s.eats && t % 60 == 59 && h < s.max) h++;
			}
			// not over yet: it goes on as it went so far
			if (!dead && left > 0 && !away) { double more = dealt <= 0 ? 4 : Math.min(total / dealt, 4) - 1; gone *= 1 + Math.max(0, more); if (gone >= s.health + (s.totem ? 8 : 0)) dead = true; if (s.health - gone < LOW && gone > 0) under = true; } else if (!dead) { ended++; time += t; }
			lost[r] = gone; if (dead) die++; if (under || dead) low++;
		}
		Arrays.sort(lost); double sum = 0, worst = 0; int tail = Math.max(1, rounds / 20); for (double x : lost) sum += x; for (int i = rounds - tail; i < rounds; i++) worst += lost[i];
		return new Result(low / (double) rounds, die / (double) rounds, lost[tail], sum / rounds, lost[rounds - 1 - tail], worst / tail, ended == 0 ? TICKS / 20.0 : time / ended / 20, ended / (double) rounds);
	}

	// ---- what it learned ----
	/** Per kind of mob: seconds it was close, hits it landed, shots that could have hit, shots that did. Readable, and may be deleted: then it starts careful again. */
	static final class Learned {
		private static final double[] START = {.25, .9, 8, .6, 8}; // hits per second close by for a slow mob (zombie) and for a fast one (vindicator), how much that weighs; chance of a shot to hit, and its weight. On the careful side
		private final Path file; private final SortedMap<String, double[]> seen = new TreeMap<>();
		Learned(Path file) {
			this.file = file; if (file == null || !Files.exists(file)) return;
			try { for (var e : JsonParser.parseString(Files.readString(file)).getAsJsonObject().entrySet()) { JsonObject o = e.getValue().getAsJsonObject(); seen.put(e.getKey(), new double[]{o.get("secondsClose").getAsDouble(), o.get("hits").getAsDouble(), o.get("shots").getAsDouble(), o.get("shotsThatHit").getAsDouble()}); } }
			catch (Exception e) { seen.clear(); BlueprintMod.LOG.warn("Could not read {}: starting careful", file, e); }
		}
		/** Never below what was measured, and higher than that while little is known. */
		private static double rate(double hits, double of, double start, double weight) { double mixed = (hits + start * weight) / (of + weight), real = of < 3 ? 0 : hits / of; return Math.max(mixed, real); }
		/** pace: blocks per tick. Who comes faster gets a blow in more often between two of the character. */
		double melee(String mob, double pace) { double[] v = seen.getOrDefault(mob, new double[4]); return Math.min(2, rate(v[1], v[0], START[0] + (START[1] - START[0]) * Math.clamp((pace - .13) / .1, 0, 1), START[2])); }
		double aim(String mob) { double[] v = seen.getOrDefault(mob, new double[4]); return Math.min(1, rate(v[3], v[2], START[3], START[4])); }
		/** After a fight. Old fights fade, so that it follows when the character plays better or worse. */
		void add(Map<String, double[]> fight) {
			fight.forEach((mob, v) -> { double[] s = seen.computeIfAbsent(mob, k -> new double[4]); for (int i = 0; i < 4; i++) s[i] += v[i]; for (int i = 0; i < 4; i += 2) if (s[i] > 300) { double k = 300 / s[i]; s[i] *= k; s[i + 1] *= k; } }); save();
		}
		private void save() {
			if (file == null) return; JsonObject all = new JsonObject(); seen.forEach((mob, v) -> { JsonObject o = new JsonObject(); String[] n = {"secondsClose", "hits", "shots", "shotsThatHit"}; for (int i = 0; i < 4; i++) o.addProperty(n[i], Math.round(v[i] * 100) / 100.0); all.add(mob, o); });
			try { Files.createDirectories(file.toAbsolutePath().getParent()); Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(all)); } catch (java.io.IOException e) { BlueprintMod.LOG.error("Could not save {}", file, e); }
		}
	}
}
