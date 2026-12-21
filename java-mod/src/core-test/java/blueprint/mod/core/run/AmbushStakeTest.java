package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.market.Ledger;
import blueprint.mod.core.plan.Stake;
import blueprint.mod.core.plan.Stake.*;
import java.nio.file.*;
import java.util.*;

/** Remembered ambushes, and what is at stake where they are. */
public final class AmbushStakeTest {
	static final String W = "minecraft:overworld";
	static final long DAY = 86_400_000L, H = 3_600_000L;
	public static void main(String[] a) throws Exception {
		ambush();
		worth();
		weigh();
		done(AmbushStakeTest.class);
	}

	static void ambush() throws Exception {
		Path f = Files.createTempDirectory("a").resolve("ambush.json");
		Ambush m = Ambush.load(f);
		Cell c = new Cell(100, 64, 0);
		m.met(W, c, "1 zombie", 14000, true, 6, 0);
		m.met(W, new Cell(104, 64, 2), "1 skeleton", 14100, true, 4, 60_000);
		same(1, m.size(), "one occasion");
		same(List.of(), m.spots(W, 14000, H), "once is chance");
		m.met(W, new Cell(102, 65, 0), "1 zombie", 21000, true, 4, H);
		var l = m.spots(W, 16000, H);
		same(1, l.size(), "twice is a spot, and all night long");
		same(2, l.getFirst().times(), "times");
		that(l.getFirst().chance() > .6 && l.getFirst().harm() > 6 && l.getFirst().harm() < 8, "likely, and what it costs: " + l);
		same(List.of(), m.spots(W, 6000, H), "not at noon");
		same(List.of(), m.spots("minecraft:the_nether", 16000, H), "not in another world");
		that(m.spots(W, 16000, 2 * DAY).getFirst().loss() < l.getFirst().loss(), "less two days later");
		same(List.of(), m.spots(W, 16000, 9 * DAY), "forgotten after some days");
		// a way
		List<double[]> through = new ArrayList<>(), round = new ArrayList<>();
		for (int x = 60; x <= 140; x++) {
			through.add(new double[]{x + .5, 64, .5});
			round.add(new double[]{x + .5, 64, 20.5});
		}
		near(l.getFirst().loss(), Ambush.along(l, through), .6, "right through costs its loss");
		near(0, Ambush.along(l, round), 0, "round it costs nothing");
		near(Ambush.along(l, through), Ambush.line(l, new Cell(60, 64, 0), new Cell(140, 64, 0)), .1, "the straight line");
		near(0, Ambush.at(l, 101, 40, 0), 0, "a cave far below is another place");
		same(l.getFirst(), Ambush.in(l, new Cell(95, 64, 4)), "in it");
		same(null, Ambush.in(l, new Cell(60, 64, 0)), "outside");
		same(1, Ambush.between(l, new Cell(60, 64, 0), new Cell(140, 64, 0)).size(), "can be avoided");
		same(0, Ambush.between(l, new Cell(60, 64, 0), new Cell(101, 64, 0)).size(), "it wants to go there");
		// under a roof the hour does not matter
		Cell cave = new Cell(0, 20, 0);
		m.met(W, cave, "1 zombie", 1000, false, 5, 0);
		m.met(W, cave, "1 zombie", 1000, false, 5, H);
		same(new Cell(0, 20, 0), m.spots(W, 9000, H).getFirst().where(), "a cave at any hour");
		near(1, Ambush.hour(23500, 500), 0, "over midnight of the clock");
		near(.4, Ambush.hour(6000, 9000), 1e-9, "a little earlier");
		m.save(f);
		same(m.spots(W, 16000, H), Ambush.load(f).spots(W, 16000, H), "kept");
		Files.writeString(f, "{\"met\":[{\"world\":\"" + W + "\",\"x\":5},null,{\"x\":1}]}");
		same(1, Ambush.load(f).size(), "missing fields");
		Ambush.load(f).spots(W, 0, 0);
		Ambush big = Ambush.load(null);
		for (int i = 0; i < 1000; i++) big.met(W, new Cell(i * 40, 64, 0), "x", 0, true, 1, i);
		same(Ambush.MOST, big.size(), "stays small");
	}

	static void worth() {
		var diamond = new Thing("minecraft:diamond_pickaxe", 1, 1, 0);
		near(720, Stake.worth(List.of(diamond), Map.of()), 1e-9, "three diamonds");
		near(360, Stake.worth(List.of(new Thing("minecraft:diamond_pickaxe", 1, .5, 0)), Map.of()), 1e-9, "half used up");
		that(Stake.worth(List.of(new Thing("minecraft:diamond_pickaxe", 1, 1, 8)), Map.of()) > 1500, "enchanted");
		that(Stake.worth(List.of(new Thing("minecraft:netherite_chestplate", 1, 1, 0)), Map.of()) > 5000, "netherite");
		near(64, Stake.worth(List.of(new Thing("minecraft:cobblestone", 64, 1, 0)), Map.of()), 1e-9, "stones");
		near(30, Stake.worth(List.of(new Thing("minecraft:raw_iron", 1, 1, 0)), Map.of()), 1e-9, "raw iron");
		near(0, Stake.worth(List.of(), Map.of()), 0, "nothing");
		// prices: ten coins a second, but diamonds are dear here
		Map<String, Double> p = Map.of("minecraft:iron_ingot", 300.0, "minecraft:gold_ingot", 600.0, "minecraft:emerald", 1200.0, "minecraft:diamond_pickaxe", 72_000.0);
		near(7200, Stake.worth(List.of(diamond), p), 1e-9, "what it costs here");
		near(720, Stake.worth(List.of(diamond), Map.of("minecraft:diamond_pickaxe", 72_000.0)), 1e-9, "one price alone says nothing");
		Ledger b = new Ledger(null);
		b.add(5, Ledger.Kind.BUY, "minecraft:iron_ingot", 10, -100, "", "", 0, "");
		b.add(6, Ledger.Kind.SELL, "minecraft:iron_ingot", -10, 60, "", "", 0, "");
		b.add(1, Ledger.Kind.BUY, "minecraft:iron_ingot", 1, -9999, "", "", 0, "");
		b.add(7, Ledger.Kind.CRAFT, "minecraft:iron_ingot", 9, 0, "", "", 0, "");
		same(Map.of("minecraft:iron_ingot", 8.0), Stake.prices(b.all(), 5), "from the book");
	}

	static State s(double health, double here, double chance, double harm, int ways, double worth, double home) { return new State(health, 20, true, here, chance, harm, ways, worth, home, 0); }
	static void weigh() {
		that(!Stake.weigh(s(3, 0, 0, 0, 0, 1e6, 10)).back(), "no known danger: on");
		that(!Stake.weigh(s(20, 0, .7, 3, 2, 1500, 60)).back(), "a zombie now and then");
		that(Stake.weigh(s(20, 0, .7, 10, 2, 3000, 60)).back(), "it nearly died here before, with good things on it");
		that(!Stake.weigh(s(20, 0, .7, 10, 2, 100, 60)).back(), "nothing to lose");
		that(!Stake.weigh(s(20, 0, .7, 10, 2, 3000, 600)).back(), "ten minutes to go home: not worth it");
		that(Stake.weigh(s(20, .3, 0, 0, 3, 3000, 30)).back(), "in trouble now, and a way out");
		that(!Stake.weigh(s(20, .3, 0, 0, 0, 3000, 30)).back(), "no way out: running does not help");
		that(!Stake.weigh(new State(20, 20, true, 0, .7, 8, 2, 3000, 60, 15)).back(), "the way home is worse");
		near(1, Stake.dies(0, 1), 0, "no health left");
		near(0, Stake.dies(5, 0), 0, "nothing to fear");
	}
}
