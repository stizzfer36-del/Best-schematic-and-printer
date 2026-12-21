package blueprint.mod.core.market;

import java.util.*;

/** What went wrong so far while getting the material, so that nothing is tried for ever: every kind of failure closes one way after a few times, and when all ways to a thing are closed it is given up. Saved with the workflow, so names stay. */
public final class Tries {
	/** Failures in a row, by item. */
	public Map<String, Integer> hand = new LinkedHashMap<>(), unpaid = new LinkedHashMap<>();
	/** cannot: not to be had by hand. blocked: not bought any more. uncraftable: crafting from the stock went wrong. unsold: /sell does not take it. unlisted: not put up in the auction house any more. */
	public Set<String> cannot = new LinkedHashSet<>(), blocked = new LinkedHashSet<>(), uncraftable = new LinkedHashSet<>(), unsold = new LinkedHashSet<>(), unlisted = new LinkedHashSet<>();
	/** Paid for, and it never came. */
	public Set<String> lost = new LinkedHashSet<>();
	/** Things done that brought the work forward, and how many there were at the last look for prices. */
	public int done, doneAtScan = -1;
	public int listings;
	/** Sales by /sell in a row that brought nobody knows what, by item. */
	public Map<String, Integer> unseen = new LinkedHashMap<>();
	public boolean upgraded;
	/** This many listings are put up for one build; what they bring comes later, so it must not turn into the main work. */
	public static final int LISTINGS = 5;
	private static final int HAND = 2, UNPAID = 3, UNSEEN = 3;

	public enum Next { GO_ON, LOOK_FOR_PRICE, GIVE_UP }

	/** After going out for it. got: pieces that came. */
	public Next hand(String id, int got) {
		if (got > 0) { hand.remove(id); done++; return Next.GO_ON; }
		if (hand.merge(id, 1, Integer::sum) < HAND) return Next.GO_ON;
		hand.remove(id);
		return cannot.add(id) && !blocked.contains(id) ? Next.LOOK_FOR_PRICE : Next.GIVE_UP;
	}
	public void crafted(String id, int got) { if (got > 0) done++; else uncraftable.add(id); }
	public void bought(String id) { unpaid.remove(id); done++; }
	/** Nothing was paid and nothing came. */
	public void unpaid(String id) { if (unpaid.merge(id, 1, Integer::sum) >= UNPAID) { unpaid.remove(id); blocked.add(id); } }
	/** It was paid for and is gone: never again by itself. */
	public void lost(String id) { lost.add(id); blocked.add(id); }
	public void sold(String id, boolean ok) { unseen.remove(id); if (ok) done++; else unsold.add(id); }
	/** It was taken, but the balance is told too roughly to see what it brought. A few times that is fine; then it is not given away any further. */
	public void soldUnseen(String id) { if (unseen.merge(id, 1, Integer::sum) >= UNSEEN) { unseen.remove(id); unsold.add(id); } }
	public void listed(String id, boolean ok) { listings++; if (ok) done++; else unlisted.add(id); }
	public boolean mayList() { return listings < LISTINGS; }
	public void scanned() { doneAtScan = done; }
	/** Old prices are looked up again only after something was done since the last look, or it would look for ever. */
	public boolean mayScan() { return done > doneAtScan; }
	/** Why a thing was given up. */
	public String why(String id) { return lost.contains(id) ? "it was paid for and never came: look in your mail or claim page" : blocked.contains(id) ? "buying it did not work either" : "it is not for sale at a price within the budget either"; }
}
