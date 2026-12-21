package blueprint.mod.core.market;

import java.util.Locale;

/**
 * Settles one purchase whose end is not known: the game was closed in between, the goods lie elsewhere, the balance was not to be seen. Nothing else is bought before it is settled, and what was paid for once is not paid for again.
 */
public final class Delivery {
	/** Written down before the money can go, and thrown away only when it is settled. Saved with the workflow, so names stay. */
	public static final class Open {
		/** id: of this purchase in the ledger. before: how many were owned, in the bag and in the chests. balance, step: the money before, and how exactly it was told; -1 when not known. */
		public String id = "", item = "", place = "";
		public int want, before;
		public double cost, balance = -1, step;
		public long at;
		/** How often it was looked at without an answer, and whether the places for lost goods were looked through. */
		public int asked;
		public boolean claimed;
	}
	public enum Verdict {
		/** All of it is there. */ ARRIVED,
		/** Some is there, and no more was paid than for that. */ PARTLY,
		/** Surely no money went: it may be tried again. */ NOT_PAID,
		/** Money went and goods are missing. */ PAID_MISSING,
		/** Neither the goods nor the money say anything. */ UNSURE
	}
	/** have: owned now, counted the same way as before. balance, step: NaN and 0 when not seen. booked: what the purchases themselves noted as paid, 0 when nothing, NaN when they never reported. receipt: the server said that it was bought. */
	public record Proof(int have, double balance, double step, double booked, boolean receipt) {}
	public record Result(Verdict verdict, int got, double paid, String why) {}
	private Delivery() {}

	public static Result settle(Open o, Proof p) {
		int got = Math.max(0, p.have - o.before);
		double step = Math.max(o.step, p.step);
		boolean told = o.balance >= 0 && !Double.isNaN(p.balance);
		double fell = told ? Math.max(0, o.balance - p.balance) : Double.NaN;
		// "$1.2M" says nothing about a purchase for 500, and when money came in meanwhile the balance says nothing at all
		boolean rose = told && p.balance > o.balance + step * 1.01;
		boolean exact = told && !rose && step < Math.max(1e-9, o.cost * .5);
		boolean booked = !Double.isNaN(p.booked) && p.booked > 0;
		double paid = booked ? p.booked : exact ? fell : got > 0 || p.receipt ? o.cost : 0;
		boolean fallen = exact && fell > Math.max(step * 1.01, o.cost * .02);
		// what the shop counted can be the worst case; a balance that is told exactly knows better
		boolean went = exact ? fallen : booked;
		if (got >= o.want) return new Result(Verdict.ARRIVED, got, paid, "all " + got + " are there");
		if (got > 0) {
			// paid for nearly all of it, but clearly less came
			boolean less = (booked || exact) && paid >= o.cost * .9 && got < o.want * .75;
			return less ? new Result(Verdict.PAID_MISSING, got, paid, String.format(Locale.ROOT, "%.0f went for %d, only %d came", paid, o.want, got)) : new Result(Verdict.PARTLY, got, paid, got + " of " + o.want + " came");
		}
		if (went) return new Result(Verdict.PAID_MISSING, 0, paid, String.format(Locale.ROOT, "%.0f went and nothing came", paid));
		if (p.receipt) return new Result(Verdict.PAID_MISSING, 0, paid, "the server says it was bought, but nothing came");
		// only a balance that stands just where it was says that nothing went: one that moved a little may hide the price behind money that came in meanwhile
		boolean still = exact && Math.abs(o.balance - p.balance) < 1e-6 + 8 * Math.ulp(o.balance);
		if (still) return new Result(Verdict.NOT_PAID, 0, 0, "the balance did not move and nothing came");
		return new Result(Verdict.UNSURE, 0, 0, rose || exact ? "money came in or went meanwhile, so the balance does not show it" : told ? "the balance is told too roughly to see it" : "the balance cannot be seen");
	}

	/** What to do about it. */
	public enum Next {
		/** Write it down and go on. */ BOOK,
		/** Forget the attempt and go on; buying it again is allowed. */ RETRY,
		/** Look where shops keep what could not be handed over. */ CLAIM,
		/** Ask for the balance once more. */ ASK,
		/** It stays lost: write that down and never buy this again by itself. */ LOST,
		/** Nobody can tell: stop and let the player look. */ STOP
	}
	/** Balance questions before it gives up. */
	static final int ASKS = 3;
	/** Every way through here ends: each answer but BOOK, RETRY, LOST and STOP uses up one of a few tries. again: the player pressed Start once more after it had stopped here, so he has looked. */
	public static Next next(Open o, Result r, boolean canClaim, boolean again) {
		return switch (r.verdict) {
			case ARRIVED, PARTLY -> Next.BOOK;
			case NOT_PAID -> Next.RETRY;
			case PAID_MISSING -> !o.claimed && canClaim ? Next.CLAIM : Next.LOST;
			case UNSURE -> !o.claimed && canClaim ? Next.CLAIM : o.asked < ASKS ? Next.ASK : again ? Next.LOST : Next.STOP;
		};
	}
}
