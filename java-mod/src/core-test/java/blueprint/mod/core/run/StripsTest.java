package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.run.Strips.*;
import java.nio.file.*;
import java.util.*;

public final class StripsTest {
	static final String W = "minecraft:overworld", N = "minecraft:the_nether";
	static final List<Integer> ZS = List.of(0, 4, 8, 12);
	static final int Y = -59;
	static Piece next(Strips s, int x, int z) { return s.next(W, Y, 0, 31, ZS, x, z, 0); }
	static void dig(Strips s, Piece p) { s.dug(W, Y, p.z(), p.from(), p.to(), 0); }

	public static void main(String[] a) throws Exception {
		// a fresh strip from its corner is the old snake
		Strips s = Strips.load(null);
		that(!s.begun(W, Y, 0, 31, ZS), "nothing dug yet");
		List<Piece> way = new ArrayList<>();
		int x = 31, z = 12;
		for (Piece p; (p = next(s, x, z)) != null; x = p.to(), z = p.z()) { way.add(p); dig(s, p); }
		same(List.of(new Piece(12, 31, 0), new Piece(8, 0, 31), new Piece(4, 31, 0), new Piece(0, 0, 31)), way, "there and back, row after row");

		// marks and merging
		s = Strips.load(null);
		s.dug(W, Y, 4, 5, 3, 0);
		s.dug(W, Y, 4, 9, 12, 0);
		same(List.of(new Piece(4, 0, 2), new Piece(4, 6, 8), new Piece(4, 13, 31)), s.open(W, Y, 0, 31, List.of(4), 0), "three gaps");
		s.dug(W, Y, 4, 6, 8, 0);
		same(List.of(new Piece(4, 0, 2), new Piece(4, 13, 31)), s.open(W, Y, 0, 31, List.of(4), 0), "neighbours become one");
		s.dug(W, Y, 4, 20, 20, 0);
		s.dug(W, Y, 4, -5, 25, 0);
		same(List.of(new Piece(4, 26, 31)), s.open(W, Y, 0, 31, List.of(4), 0), "a long one swallows them");
		s.dug(W, Y, 4, 40, 41, 0);
		s.dug(W, Y, 4, -9, -8, 0);
		that(s.isDug(W, Y, 4, -9) && !s.isDug(W, Y, 4, -7) && s.isDug(W, Y, 4, -5) && !s.isDug(W, Y, 4, 26) && s.isDug(W, Y, 4, 41), "before and behind stay apart");
		that(!s.isDug(N, Y, 4, 0) && !s.isDug(W, Y + 1, 4, 0) && !s.isDug(W, Y, 5, 0), "other dimension, level and row know nothing");
		that(!s.begun(N, Y, 0, 31, ZS), "nor has the nether begun");

		// a later session: two rows done, the third to x 9
		s = Strips.load(null);
		s.dug(W, Y, 0, 0, 31, 1);
		s.dug(W, Y, 4, 0, 31, 1);
		s.dug(W, Y, 8, 0, 9, 1);
		Path f = Files.createTempDirectory("strips").resolve("strips.json");
		s.save(f);
		s = Strips.load(f);
		that(s.begun(W, Y, 0, 31, ZS) && !s.begun(W, Y, 32, 63, ZS), "begun here, not next door");
		same(new Piece(8, 10, 31), next(s, 12, 0), "on where it stopped");
		dig(s, next(s, 12, 0));
		same(new Piece(12, 31, 0), next(s, 31, 8), "then the last row from this end");
		same(new Piece(12, 0, 31), next(s, 3, 8), "or from the other");
		dig(s, next(s, 31, 8));
		same(null, next(s, 0, 0), "all dug");
		s.dug(W, Y, 0, 32, 33, 1);
		that(!s.begun(W, Y, 32, 63, ZS), "an end that sticks out is no beginning");

		// what the world says
		s = Strips.load(f);
		same(0, s.check(W, Y, 0, 31, ZS, c -> null), "nothing seen: nothing changes");
		same(0, s.check(W, Y, 0, 31, ZS, c -> c.z() == 0 ? c.x() > 3 : null), "a few shut in an open tunnel are plugs");
		same(0, s.check(W, Y, 0, 31, ZS, c -> c.z() == 0 && c.x() < 2 ? false : null), "two are too few to tell");
		same(16 + 16, s.check(W, Y, 0, 15, List.of(0, 4), c -> c.z() == 0 && c.x() < 3 ? false : null), "filled: marks of this strip go");
		that(!s.isDug(W, Y, 0, 15) && s.isDug(W, Y, 0, 16) && s.isDug(W, Y, 0, 31), "but only here");

		// ends that could not be got at on this trip
		s = Strips.load(null);
		s.dug(W, Y, 8, 0, 9, 0);
		Set<Cell> shut = new HashSet<>(Set.of(new Cell(10, Y, 8)));
		same(new Piece(8, 31, 10), s.next(W, Y, 0, 31, List.of(8), 9, 8, 0, shut::contains), "from the other end");
		s.dug(W, Y, 8, 31, 15, 0);
		shut.add(new Cell(14, Y, 8));
		same(new Piece(12, 0, 31), s.next(W, Y, 0, 31, List.of(8, 12), 9, 8, 0, shut::contains), "both shut: another row");
		same(null, s.next(W, Y, 0, 31, List.of(8), 9, 8, 0, shut::contains), "nothing else to get at");
		same(1, s.open(W, Y, 0, 31, List.of(8), 0).size(), "but it is not done");

		// refused blocks
		s = Strips.load(null);
		Cell c = new Cell(10, Y, 8);
		s.dug(W, Y, 8, 0, 9, 0);
		s.refuse(W, c, 1, 0);
		s.refuse(W, c, 1, 1);
		same(new Piece(8, 31, 10), s.next(W, Y, 0, 31, List.of(8), 9, 8, 1), "but it is tried from the other end");
		that(!s.barred(W, c, 1), "one visit can be a ghost block");
		s.refuse(W, c, 2, 2);
		same(List.of(c), s.barred(W, 2), "listed");
		that(s.barred(W, c, 2) && !s.barred(N, c, 2) && s.barred(N, 2).isEmpty(), "two visits: left alone, here only");
		same(new Piece(8, 31, 11), s.next(W, Y, 0, 31, List.of(8), 9, 8, 2), "the rest from the far end");
		same(new Piece(8, 11, 31), s.open(W, Y, 0, 31, List.of(8), 2).getFirst(), "behind it goes on");
		that(!s.barred(W, c, 3 + Strips.STALE), "forgotten after a week");
		s.save(f);
		s = Strips.load(f);
		that(s.barred(W, c, 2), "saved");
		s.check(W, Y, 0, 31, ZS, q -> q.equals(c) ? true : null);
		that(!s.barred(W, c, 2), "open now: no longer refused");
		s.refuse(W, c, 1, 0);
		s.refuse(W, c, 2, Strips.STALE + 5);
		that(!s.barred(W, c, Strips.STALE + 5), "an old refusal does not count with a new one");

		// boxes
		Cell lo = new Cell(0, 60, 0), hi = new Cell(9, 64, 9), here = new Cell(0, 65, 0), there = new Cell(9, 65, 9);
		s = Strips.load(null);
		Box b = s.box(W, lo, hi, here, true, 500, 0);
		that(b.from().equals(here) && b.swap && b.all == 500, "begun");
		s.left(W, lo, hi, 200, 1);
		s.save(f);
		s = Strips.load(f);
		b = s.box(W, lo, hi, there, false, 200, 2);
		that(b.from().equals(here) && b.swap && b.all == 500 && b.left == 200, "goes on in the same order");
		same(there, s.box(N, lo, hi, there, false, 200, 2).from(), "not in another dimension");
		Cell in = new Cell(5, 62, 5);
		s.refuse(W, in, 1, 2);
		s.refuse(W, in, 2, 2);
		s.refuse(W, c, 1, 2);
		s.refuse(W, c, 2, 2);
		b = s.box(W, lo, hi, there, false, 480, 3);
		that(b.from().equals(there) && b.all == 480, "filled again: anew");
		that(!s.barred(W, in, 3) && s.barred(W, c, 3), "and what was refused in it is tried again");
		s.left(W, lo, hi, 0, 4);
		same(here, s.box(W, lo, hi, here, false, 100, 5).from(), "done and forgotten");

		// files with holes
		Files.writeString(f, "{\"rows\":{\"w|1|2\":{\"x\":[3]},\"w|1|3\":{\"x\":[1,2]},\"w|1|4\":null,\"w|1|5\":{\"x\":[5,4]}},\"refused\":{\"w|x\":{\"visits\":2},\"w|1 2 3\":{\"visits\":2}},\"boxes\":{\"w\":{}}}");
		s = Strips.load(f);
		that(s.isDug("w", 1, 3, 2) && !s.isDug("w", 1, 2, 3) && !s.isDug("w", 1, 5, 5) && s.barred("w", new Cell(1, 2, 3), 5), "what is whole is kept");
		Files.writeString(f, "{}");
		same(null, Strips.load(f).next(W, Y, 0, -1, ZS, 0, 0, 0), "an empty file");
		Files.writeString(f, "no json");
		that(!Strips.load(f).begun(W, Y, 0, 31, ZS), "a broken file");

		// the oldest go when it is too many
		s = Strips.load(null);
		for (int i = 0; i <= Strips.ROWS; i++) s.dug(W, Y, i, 0, 0, i);
		s.save(f);
		that(!s.isDug(W, Y, 0, 0) && s.isDug(W, Y, 1, 0) && s.isDug(W, Y, Strips.ROWS, 0), "the oldest one is dropped");
		done(StripsTest.class);
	}
}
