package blueprint.mod.shop;

import java.util.*;

/** A screen as a plain description, without any class of the game: what the learner sees. Nothing in here says what anything means. */
public record View(String kind, String title, List<Slot> slots, Stack cursor, List<Trade> trades, List<String> board) {
	public static final String NONE = "none", BOX = "box", TRADES = "trades", SIGN = "sign", ANVIL = "anvil", OTHER = "other";
	/**
	 * id: the game's item. label: the game's own name for it, name: what is written on it here. max: the size of a full stack.
	 * odd: what makes it another thing than a plain new one: enchanted, damaged, filled, potion... A name or lore is not in there.
	 */
	public record Stack(String id, int count, int max, String label, String name, List<String> lore, List<String> odd) {
		public Stack { lore = List.copyOf(lore); odd = List.copyOf(odd); }
		public boolean renamed() { return !name.equals(label); }
		/** Straight from the mine: nothing written on it, nothing done to it. */
		public boolean plain() { return odd.isEmpty() && !renamed() && lore.isEmpty(); }
		public String shown() { return count + " " + id.replace("minecraft:", "") + (renamed() ? " \"" + name + "\"" : "") + (odd.isEmpty() ? "" : " " + odd); }
	}
	/** own: part of the player's own bag. item is null when empty. */
	public record Slot(int at, boolean own, Stack item) {}
	public record Trade(int at, Stack first, Stack second, Stack gives, boolean out) {}
	public View { slots = List.copyOf(slots); trades = List.copyOf(trades); board = List.copyOf(board); }
	public boolean open() { return !kind.equals(NONE); }
	/** Slots of the server's side that hold something. */
	public List<Slot> shown() { return slots.stream().filter(s -> !s.own && s.item != null).toList(); }
	public Slot slot(int at) { for (Slot s : slots) if (s.at == at) return s; return null; }
	public int size() { int n = 0; for (Slot s : slots) if (!s.own) n++; return n; }
	/** The same screen, whatever the bag, the scoreboard and the messages did. */
	public boolean same(View v) { return kind.equals(v.kind) && title.equals(v.title) && shown().equals(v.shown()) && trades.equals(v.trades) && Objects.equals(cursor, v.cursor); }
}
