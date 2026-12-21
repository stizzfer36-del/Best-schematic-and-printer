package blueprint.mod.core.run;

import java.util.*;

/**
 * Who has which of the character's controls. What needs different ones goes on at the same time (walk, look, break, change the slot); what needs the same one goes by rank.
 * The work itself uses a control by just using it (use()). Things done beside the work claim what they need (claim()), and so does whatever interrupts it.
 * Something of a higher rank takes a control away: the one that had it is told at once, and told again when all it asked for is free. One thread at a time.
 */
public final class Inputs {
	/** The feet with jump and crouch, the view, the two mouse buttons, the hotbar place, an open screen. */
	public enum Channel { FEET, LOOK, HAND_USE, HAND_ATTACK, SLOT, SCREEN }
	/** Ranks: beside the work, the work, health, a fight, a danger. */
	public static final int ASIDE = 10, WORK = 20, HEALTH = 60, FIGHT = 80, DANGER = 100;
	/** For a claim that lasts until it is closed. */
	public static final long OPEN = Long.MAX_VALUE;

	/** What a claim is told. Both are called in the middle of somebody else's step: let go of the keys, note it down, no more. */
	public interface Told {
		void lost(Set<Channel> what, String by);
		default void back() {}
	}

	/** One claim. It ends when it is closed, when its time is over, with the claim it was made under, and at a stop. */
	public final class Claim {
		public final String owner;
		public final Claim under;
		private final int rank;
		private final long until;
		private final Told told;
		private final EnumSet<Channel> wants, has;
		private boolean open = true;
		private Claim(String owner, int rank, Claim under, long until, Told told, EnumSet<Channel> wants) {
			this.owner = owner;
			this.under = under;
			this.rank = under == null ? rank : Math.max(rank, under.rank); // what is done in the course of a fight counts as much as the fight
			this.until = until;
			this.told = told;
			this.wants = wants;
			has = EnumSet.copyOf(wants);
		}
		/** Not ended yet; some of it may be with somebody else for now. */
		public boolean open() { return open; }
		/** It has everything it asked for. */
		public boolean on() { return open && has.equals(wants); }
		public boolean has(Channel c) { return open && has.contains(c); }
		/** No longer needed: somebody else may have it, the rest is kept. */
		public void leave(Channel c) { wants.remove(c); has.remove(c); }
		/** Ends it, and what was claimed under it. */
		public void close() {
			if (!open) return;
			open = false;
			claims.remove(this);
			for (Claim c : List.copyOf(claims)) if (c.under == this) c.close();
		}
		private boolean within(Claim o) { for (Claim c = this; c != null; c = c.under) if (c == o) return true; return false; }
	}

	private final List<Claim> claims = new ArrayList<>();
	private final long[] used = new long[Channel.values().length];
	private boolean stopped;
	public Inputs() { Arrays.fill(used, Long.MIN_VALUE / 2); }

	/** Two hands of one body: the game breaks nothing while something is eaten or drawn, and an open screen takes every key. */
	static boolean clash(Channel a, Channel b) {
		if (a == b || a == Channel.SCREEN || b == Channel.SCREEN) return true;
		return a == Channel.HAND_USE && b == Channel.HAND_ATTACK || a == Channel.HAND_ATTACK && b == Channel.HAND_USE;
	}
	private static Set<Channel> shared(Set<Channel> has, Collection<Channel> want) {
		EnumSet<Channel> s = EnumSet.noneOf(Channel.class);
		for (Channel h : has) for (Channel w : want) if (clash(h, w)) s.add(h);
		return s;
	}

	/**
	 * All of these, or null and nothing changes: when somebody of the same or a higher rank has one of them. under: in the course of which claim, null for the work itself; it shares what that one has.
	 * until: the last tick it is good for.
	 */
	public Claim claim(String owner, int rank, Claim under, long now, long until, Told told, Channel... channels) {
		if (stopped || channels.length == 0) return null;
		tick(now);
		Claim n = new Claim(owner, rank, under, until, told, EnumSet.copyOf(List.of(channels)));
		for (Claim c : claims) if (!n.within(c) && c.rank >= n.rank && !shared(c.has, n.wants).isEmpty()) return null;
		claims.add(n);
		for (Claim c : List.copyOf(claims)) if (!n.within(c)) take(c, n.wants, owner);
		return n;
	}
	/** This control is used right now, by this claim or (null) by the work itself. Who has it beside that loses it. False: somebody more important has it, leave it alone. */
	public boolean use(Claim by, Channel ch, long now) {
		if (stopped) return false;
		List<Channel> one = List.of(ch);
		int rank = by == null ? WORK : by.rank;
		for (Claim c : claims) if (!within(by, c) && c.rank > rank && !shared(c.has, one).isEmpty()) return false;
		for (Claim c : List.copyOf(claims)) if (!within(by, c)) take(c, one, by == null ? "work" : by.owner);
		if (ch != Channel.SCREEN) used[ch.ordinal()] = now; else Arrays.fill(used, now);
		return true;
	}
	/** by itself, or what it was made under. */
	private static boolean within(Claim by, Claim c) { return by != null && by.within(c); }
	/** Something done beside "by", in its name. */
	private static boolean under(Claim c, Claim by) { return by == null ? c.under == null && c.rank <= WORK : c.within(by); }

	/** Does something done beside this one have it now? */
	public boolean lent(Claim by, Channel ch) {
		for (Claim c : claims) if (c != by && under(c, by) && c.has.contains(ch)) return true;
		return false;
	}
	/** Who has it, null for the work itself. */
	public String owner(Channel ch) {
		Claim top = null;
		for (Claim c : claims) if (c.has.contains(ch) && (top == null || c.rank > top.rank || c.within(top))) top = c;
		return top == null ? null : top.owner;
	}

	private void take(Claim c, Collection<Channel> what, String by) {
		if (!c.open) return;
		Set<Channel> s = shared(c.has, what);
		if (s.isEmpty()) return;
		c.has.removeAll(s);
		if (c.told != null) c.told.lost(s, by);
	}

	/** Once per tick: what is over ends; who lost something gets it back when nobody has it and nobody used it in this tick or the one before. */
	public void tick(long now) {
		for (Claim c : List.copyOf(claims)) if (c.until < now) c.close();
		List<Claim> wait = new ArrayList<>();
		for (Claim c : claims) if (!c.on()) wait.add(c);
		wait.sort(Comparator.comparingInt((Claim c) -> -c.rank));
		for (Claim c : wait) if (c.open && free(c, now)) {
			c.has.addAll(c.wants);
			if (c.told != null) c.told.back();
		}
	}
	private boolean free(Claim c, long now) {
		EnumSet<Channel> gone = EnumSet.copyOf(c.wants);
		gone.removeAll(c.has);
		for (Claim o : claims) if (o != c && !c.within(o) && !shared(o.has, gone).isEmpty()) return false;
		for (Channel w : gone) for (Channel u : Channel.values()) if (clash(w, u) && now - used[u.ordinal()] < 2) return false;
		return true;
	}

	/** The run is over: nothing is claimed any more, nobody is told, and nothing can be claimed. */
	public void stop() {
		stopped = true;
		for (Claim c : claims) c.open = false;
		claims.clear();
	}
}
