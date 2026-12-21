package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.run.Inputs.*;
import java.util.*;

/** Who has the controls: beside each other, by rank, told, back again, and nothing left over. */
public final class InputsTest {
	static final class Ear implements Told {
		final List<String> l = new ArrayList<>();
		@Override public void lost(Set<Channel> what, String by) { l.add("lost " + what + " to " + by); }
		@Override public void back() { l.add("back"); }
	}
	static final Channel[] ALL = Channel.values();

	public static void main(String[] a) {
		// beside each other
		Inputs in = new Inputs();
		Ear dig = new Ear(), meal = new Ear();
		Claim d = in.claim("dig", Inputs.ASIDE, null, 1, Inputs.OPEN, dig, Channel.LOOK, Channel.HAND_ATTACK, Channel.SLOT);
		that(d.on(), "nobody has anything yet");
		that(in.use(null, Channel.FEET, 1), "the work walks on");
		that(d.on(), "and the breaking goes on beside it");
		same("dig", in.owner(Channel.LOOK), "who looks");
		same(null, in.owner(Channel.FEET), "the feet belong to the work");
		that(in.lent(null, Channel.LOOK), "the view is lent");
		that(!in.lent(null, Channel.FEET), "the feet are not");
		that(!in.lent(d, Channel.LOOK), "its own is not lent to somebody else");
		that(in.use(d, Channel.LOOK, 1) && d.on(), "it uses what is its own");
		same(null, in.claim("meal", Inputs.ASIDE, null, 1, Inputs.OPEN, meal, Channel.HAND_USE), "not eating while breaking: the first one keeps the hands");
		same(List.of(), dig.l, "and hears nothing of it");
		same(null, in.claim("a", Inputs.ASIDE, null, 1, Inputs.OPEN, null, Channel.FEET, Channel.SLOT), "all or nothing");
		same(null, in.owner(Channel.FEET), "nothing is left of a claim that was refused");

		// the work comes first
		that(in.use(null, Channel.HAND_USE, 2), "the work places a block");
		same(List.of("lost [HAND_ATTACK] to work"), dig.l, "the breaking is told");
		that(d.open() && !d.on() && d.has(Channel.LOOK), "it waits");
		in.tick(3);
		that(!d.on(), "not in the very next tick");
		in.use(null, Channel.HAND_USE, 3);
		same(1, dig.l.size(), "told once");
		in.tick(4);
		that(!d.on(), "still in use");
		in.tick(5);
		that(d.on(), "free again");
		same("back", dig.l.getLast(), "and told so");
		d.close();
		in.tick(9);
		that(!d.open() && in.owner(Channel.LOOK) == null, "ended");
		same(2, dig.l.size(), "the one who ends it is not told");

		// a danger takes everything, a fight in between, each with its own keys
		dig.l.clear();
		d = in.claim("dig", Inputs.ASIDE, null, 10, Inputs.OPEN, dig, Channel.LOOK, Channel.HAND_ATTACK);
		Ear fight = new Ear(), rest = new Ear();
		Claim r = in.claim("rest", Inputs.HEALTH, null, 10, Inputs.OPEN, rest, ALL);
		same(List.of("lost [LOOK, HAND_ATTACK] to rest"), dig.l, "both at once, one word");
		Claim f = in.claim("fight", Inputs.FIGHT, r, 11, Inputs.OPEN, fight, ALL);
		that(f.on() && r.on(), "a fight while resting is part of it: the rest goes on afterwards");
		same("fight", in.owner(Channel.FEET), "the inner one has the keys");
		that(!in.use(null, Channel.FEET, 11), "the work does not get at them");
		that(!in.use(r, Channel.FEET, 11) && f.on(), "nor the outer one, until the inner one is done");
		same(null, in.claim("meal", Inputs.ASIDE, null, 11, Inputs.OPEN, meal, Channel.HAND_USE), "no meal beside it");
		in.tick(20);
		that(!d.on(), "nobody gets anything back as long as it lasts");
		r.close();
		that(!f.open(), "claims end with the one they were made under");
		in.tick(21);
		that(d.on(), "back to work");
		d.close();

		// two that have nothing to do with each other: the rank decides
		r = in.claim("rest", Inputs.HEALTH, null, 30, Inputs.OPEN, rest, ALL);
		f = in.claim("fight", Inputs.FIGHT, null, 30, Inputs.OPEN, fight, ALL);
		that(!rest.l.isEmpty() && !r.on() && f.on(), "the higher rank takes it");
		same(null, in.claim("rest again", Inputs.HEALTH, null, 30, Inputs.OPEN, null, ALL), "the lower one is refused");
		in.use(f, Channel.LOOK, 31);
		f.close();
		in.tick(32);
		that(!r.on(), "a tick to settle");
		in.tick(33);
		that(r.on(), "then the lower one goes on");

		// beside a fight's errand: the errand itself still comes first
		Ear side = new Ear();
		Claim s = in.claim("dig", Inputs.ASIDE, r, 34, Inputs.OPEN, side, Channel.LOOK, Channel.HAND_ATTACK);
		that(s != null && s.on(), "something beside it, in its name");
		that(in.lent(r, Channel.LOOK), "lent by it");
		that(in.use(r, Channel.LOOK, 34), "its own view");
		same(List.of("lost [LOOK] to rest"), side.l, "the one beside it gives way");
		f = in.claim("fight", Inputs.FIGHT, r, 35, Inputs.OPEN, null, ALL);
		that(!s.has(Channel.HAND_ATTACK), "and to a fight in the same errand");
		in.stop();
		that(!r.open() && !f.open() && !s.open(), "a stop ends all of it");
		for (Channel c : ALL) same(null, in.owner(c), "nothing stays claimed: " + c);
		same(null, in.claim("late", Inputs.DANGER, null, 40, Inputs.OPEN, null, ALL), "and nothing is claimed afterwards");
		that(!in.use(null, Channel.FEET, 40), "nor used");
		r.close();

		// a time limit, a part given back, a screen
		in = new Inputs();
		Ear t = new Ear();
		Claim m = in.claim("meal", Inputs.ASIDE, null, 1, 5, t, Channel.LOOK, Channel.HAND_USE, Channel.SLOT);
		m.leave(Channel.LOOK);
		that(m.on() && in.owner(Channel.LOOK) == null, "the view is given back while it chews");
		in.use(null, Channel.LOOK, 2);
		same(List.of(), t.l, "nobody disturbed");
		in.tick(5);
		that(m.open(), "the last tick");
		in.tick(6);
		that(!m.open(), "over");
		m = in.claim("meal", Inputs.ASIDE, null, 7, Inputs.OPEN, t, Channel.HAND_USE, Channel.SLOT);
		in.use(null, Channel.SCREEN, 8);
		same(List.of("lost [HAND_USE, SLOT] to work"), t.l, "an open bag takes every key");

		// one that lets go of everything while it is told
		Inputs i2 = new Inputs();
		Claim[] c = {null};
		c[0] = i2.claim("x", Inputs.ASIDE, null, 1, Inputs.OPEN, (what, by) -> c[0].close(), Channel.SLOT, Channel.HAND_USE);
		Claim g = i2.claim("danger", Inputs.DANGER, null, 1, Inputs.OPEN, null, ALL);
		that(!c[0].open() && g.on(), "it may end itself right there");

		// at random: never two owners of one control, unless one was made under the other
		Random rnd = new Random(7);
		for (int round = 0; round < 200; round++) {
			Inputs q = new Inputs();
			List<Claim> l = new ArrayList<>();
			for (int now = 0; now < 60; now++) {
				q.tick(now);
				if (rnd.nextInt(3) == 0) {
					List<Channel> w = new ArrayList<>(List.of(ALL));
					Collections.shuffle(w, rnd);
					Claim under = !l.isEmpty() && rnd.nextBoolean() ? l.get(rnd.nextInt(l.size())) : null;
					if (under != null && !under.open()) under = null;
					Claim n = q.claim("c" + now, 10 * (1 + rnd.nextInt(9)), under, now, now + rnd.nextInt(20), new Ear(), w.subList(0, 1 + rnd.nextInt(3)).toArray(new Channel[0]));
					if (n != null) l.add(n);
				}
				if (rnd.nextInt(4) == 0) q.use(null, ALL[rnd.nextInt(ALL.length)], now);
				if (!l.isEmpty() && rnd.nextInt(6) == 0) l.remove(rnd.nextInt(l.size())).close();
				for (Claim x : l) for (Claim y : l) if (x != y && !kin(x, y) && !kin(y, x)) for (Channel u : ALL) for (Channel v : ALL)
					if (Inputs.clash(u, v) && x.has(u) && y.has(v)) throw new AssertionError(x.owner + " and " + y.owner + " both have " + u + "/" + v);
			}
			q.stop();
			for (Claim x : l) that(!x.open(), "all ended");
		}
		done(InputsTest.class);
	}
	static boolean kin(Claim x, Claim y) { for (Claim c = x; c != null; c = c.under) if (c == y) return true; return false; }
}
