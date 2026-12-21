package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.plan.Origins.*;
import java.util.*;

public final class OriginsTest {
	static final int R = 24;
	/** A box of these measures standing on its lowest layer. */
	static Shape box(String name, int w, int d, int h, Cell door, String warning) { List<Column> l = new ArrayList<>(); for (int x = 0; x < w; x++) for (int z = 0; z < d; z++) l.add(new Column(x, z, 0, h - 1, 0)); return new Shape(name, l, door, warning); }
	static Terrain flat(int y) { Terrain t = new Terrain(-80, -80, 160, 160); for (int x = -80; x < 80; x++) for (int z = -80; z < 80; z++) t.set(x, z, Kind.GROUND, y, 0, y); return t; }
	static Ask ask(Terrain t, List<Shape> s, Cell now, List<Cell> chests, boolean floating, int sink, double kept) { return new Ask(t, s, s.getFirst().name, now, new Cell(0, 64, 0), chests, 2, R, floating, sink, kept, Rates.USUAL); }
	public static void main(String[] a) {
		Shape house = box("as it is", 9, 7, 6, null, "");
		// even ground everywhere: on top of it, nothing to dig, and no reason to go far
		Choice c = Origins.rank(ask(flat(63), List.of(house), new Cell(3, 64, 3), List.of(), false, 0, 0), 4).getFirst();
		same(64, c.origin().y(), "stands on the ground"); same(0, c.dig(), "nothing to dig"); same(0, c.hang(), "nothing hangs"); near(1, c.round(), 1e-9, "free all round");
		// a hill where it stands now, even ground beside it
		Terrain hill = flat(63); for (int x = 0; x < 14; x++) for (int z = -30; z < 30; z++) hill.set(x, z, Kind.GROUND, 63 + Math.min(6, 1 + x), 3, 63 + 12);
		List<Choice> l = Origins.rank(ask(hill, List.of(house), new Cell(2, 64, 0), List.of(), false, 0, 0), 5); c = l.getFirst();
		same(0, c.dig(), "off the hill"); that(!c.present(), "not where it is now"); Choice now = l.stream().filter(Choice::present).findFirst().orElseThrow(); that(now.dig() > 200 && now.seconds() > c.seconds() + 200, "the present place is named with what it costs: " + now); same(new Cell(2, 64, 0), now.origin(), "its height is left as it is");
		for (int i = 0; i < l.size(); i++) for (int k = 0; k < i; k++) that(!l.get(i).origin().equals(l.get(k).origin()), "all different"); for (int i = 1; i < l.size(); i++) that(l.get(i - 1).seconds() <= l.get(i).seconds(), "best first");
		// work already done keeps it where it is
		c = Origins.rank(ask(hill, List.of(house), new Cell(2, 64, 0), List.of(), false, 0, 5000), 5).getFirst(); that(c.present() && c.why().contains("already done"), "stays: " + c.why());
		// chests: nearer to them
		Cell chest = new Cell(30, 64, 4); double was = Math.hypot(30 - 11, 0); Terrain yard = flat(63); yard.set(30, 4, Kind.MADE, 64, 0, 64); c = Origins.rank(ask(yard, List.of(house), new Cell(3, 64, 3), List.of(chest), false, 0, 0), 3).getFirst(); that(c.storage() < was / 2, "close to the chest: " + c); that(c.origin().x() + 8 < 30 || c.origin().x() > 30 || c.origin().z() > 4 || c.origin().z() + 6 < 4, "not on top of it");
		// somebody's house is never chosen, nor a chest that was seen from above
		Terrain town = flat(63); for (int x = -80; x < 80; x++) for (int z = -80; z < 80; z++) if (z > 12 || x < -12) town.set(x, z, Kind.MADE, 66, 0, 66); l = Origins.rank(ask(town, List.of(house), new Cell(-20, 64, 20), List.of(), false, 0, 0), 6); same(0, l.getFirst().made(), "beside the houses"); that(l.getLast().present() && l.getLast().made() > 0 && l.getLast().why().contains("not usable"), "where it is now does not work, and says so");
		// a part of this very build stands already: right where it is, in the way everywhere else
		Terrain begun = flat(63); for (int x = 3; x < 12; x++) for (int z = 3; z < 10; z++) begun.set(x, z, Kind.OWN, 63, 0, 66); l = Origins.rank(ask(begun, List.of(house), new Cell(3, 64, 3), List.of(), false, 0, 90), 30); that(l.getFirst().present() && l.getFirst().made() == 0, "goes on where it began"); for (Choice k : l) that(k.present() || Math.abs(k.origin().x() - 3) >= 9 || Math.abs(k.origin().z() - 3) >= 7 || k.made() > 0, "not into the part that stands: " + k);
		// the door towards the chests
		List<Shape> turns = List.of(box("north", 9, 7, 6, new Cell(4, 1, 0), ""), box("south", 9, 7, 6, new Cell(4, 1, 6), "")); Ask q = new Ask(flat(63), turns, "north", new Cell(0, 64, 0), new Cell(0, 64, -4), List.of(new Cell(4, 64, 20)), 6, 0, false, 0, 0, Rates.USUAL); l = Origins.rank(q, 4);
		same("south", l.getFirst().shape(), "its door on the side of the chests"); that(l.getFirst().storage() + 7 < l.getLast().storage(), "the way round the house counts: " + l);
		// a warning costs something, but does not forbid
		Shape mirror = box("mirrored", 9, 7, 6, null, "redstone may work differently"); l = Origins.rank(new Ask(flat(63), List.of(house, mirror), "as it is", new Cell(0, 64, 0), new Cell(4, 64, -3), List.of(), 1, 0, false, 0, 0, Rates.USUAL), 4); same("as it is", l.getFirst().shape(), "no reason to mirror"); that(l.getLast().warning().contains("redstone"), "the warning is passed on");
		// floating things keep their height, and what is far below does not matter
		c = Origins.rank(ask(hill, List.of(house), new Cell(2, 104, 0), List.of(), true, 0, 0), 3).getFirst(); same(104, c.origin().y(), "floating"); same(0, c.dig() + c.hang(), "nothing below counts");
		// a foot that lies in the ground on purpose does so elsewhere too
		c = Origins.rank(ask(flat(63), List.of(house), new Cell(3, 62, 3), List.of(), false, 2, 0), 3).getFirst(); same(62, c.origin().y(), "sunk by two"); same(2 * 63, c.dig(), "two layers to dig");
		// ground nobody has seen
		Terrain half = new Terrain(-80, -80, 160, 160); for (int x = -80; x < 0; x++) for (int z = -80; z < 80; z++) half.set(x, z, Kind.GROUND, 63, 0, 63); l = Origins.rank(ask(half, List.of(house), new Cell(10, 64, 0), List.of(), false, 0, 0), 4); same(0, l.getFirst().unknown(), "on ground it knows"); that(l.getLast().why().contains("not loaded"), "says what it could not judge");
		that(Origins.weigh(ask(new Terrain(0, 0, 4, 4), List.of(house), new Cell(0, 64, 0), List.of(), false, 0, 0), house, 0, 0, Origins.NONE, false) == null, "nothing known, nothing said");
		// water and lava
		Terrain sea = flat(62); for (int x = -80; x < 80; x++) for (int z = -80; z < 6; z++) sea.set(x, z, z < -20 ? Kind.LAVA : Kind.WATER, 62, 0, 62); c = Origins.rank(ask(sea, List.of(house), new Cell(0, 63, -10), List.of(), false, 0, 0), 3).getFirst(); same(0, c.water(), "on land: " + c); that(c.origin().z() >= 6, "past the shore");
		// the same in small pieces gives the same answer
		Ask b = ask(hill, List.of(house, turns.get(0), turns.get(1)), new Cell(2, 64, 0), List.of(chest), false, 0, 0); Search s = new Search(b); int n = 0; while (!s.step(System.nanoTime() + 100_000)) n++; that(n > 5, "in pieces"); same(Origins.rank(b, 6), s.best(6), "same answer");
		// a large one is judged by a sample
		long t0 = System.nanoTime(); Shape farm = box("farm", 128, 36, 90, null, ""), across = box("across", 36, 128, 90, null, ""); Terrain big = new Terrain(-200, -200, 400, 400); for (int x = -200; x < 200; x++) for (int z = -200; z < 200; z++) big.set(x, z, Kind.GROUND, 63 + (x > 10 ? 4 : 0), 0, 70); c = Origins.rank(ask(big, List.of(farm, across), new Cell(-60, 64, 0), List.of(), false, 0, 0), 3).getFirst(); same(0, c.dig(), "whole on the even part"); System.out.println("  large ones compared in " + (System.nanoTime() - t0) / 1000000 + " ms");
		done(OriginsTest.class);
	}
}
