package blueprint.mod.shop;

import java.util.*;

/**
 * A screen as a plain description, without any class of the game: what the learner sees. Nothing in here says what anything means.
 * The same for every kind of screen: whatever can be clicked is a slot, also the buttons of a dialog, the links in a book and the links in the last chat lines (those have the id BUTTON or LINK instead of an item).
 * text: what stands on it without being clickable. fields: what can be filled in.
 */
public record View(String kind, String title, List<Slot> slots, Stack cursor, List<Trade> trades, List<String> board, List<String> text, List<Field> fields) {
	public static final String NONE = "none", BOX = "box", TRADES = "trades", SIGN = "sign", ANVIL = "anvil", DIALOG = "dialog", BOOK = "book", OTHER = "other", BUTTON = "button", LINK = "link";
	/** Links of chat lines start at CHAT; items that a dialog only shows start at SHOWN. */
	public static final int CHAT = 10_000, SHOWN = 5_000;
	/**
	 * id: the game's item. label: the game's own name for it, name: what is written on it here. max: the size of a full stack.
	 * odd: what makes it another thing than a plain new one: enchanted, damaged, filled, potion... A name or lore is not in there.
	 */
	public record Stack(String id, int count, int max, String label, String name, List<String> lore, List<String> odd) {
		public Stack { lore = List.copyOf(lore); odd = List.copyOf(odd); }
		public boolean renamed() { return !name.equals(label); }
		/** Somebody gave it a name of its own, whatever that name is. A shop may do that with all it shows. */ public static final String NAMED = "has a name of its own";
		/** Nothing done to the thing itself. The name on it may still be the shop's or a player's. */
		public boolean clean() { return odd.isEmpty() || odd.equals(List.of(NAMED)); }
		/** Straight from the mine: nothing written on it, nothing done to it. */
		public boolean plain() { return odd.isEmpty() && !renamed() && lore.isEmpty(); }
		/** A button or link without an item. */
		public boolean bare() { return id.equals(BUTTON) || id.equals(LINK); }
		public String shown() { return count + " " + id.replace("minecraft:", "") + (renamed() ? " \"" + name + "\"" : "") + (odd.isEmpty() ? "" : " " + odd); }
	}
	/** own: part of the player's own bag. item is null when empty. */
	public record Slot(int at, boolean own, Stack item) {}
	public record Trade(int at, Stack first, Stack second, Stack gives, int left) { public boolean out() { return left <= 0; } }
	/** kind: text, slider, choice or switch. */
	public record Field(int at, String kind, String label, String value, double low, double high, double step, List<String> choices) { public Field { choices = List.copyOf(choices); } }
	public View { slots = List.copyOf(slots); trades = List.copyOf(trades); board = List.copyOf(board); text = List.copyOf(text); fields = List.copyOf(fields); }
	public boolean open() { return !kind.equals(NONE); }
	/** What is there of the server's side. */
	public List<Slot> shown() { return slots.stream().filter(s -> !s.own && s.item != null).toList(); }
	public Slot slot(int at) { for (Slot s : slots) if (s.at == at) return s; return null; }
	public int size() { int n = 0; for (Slot s : slots) if (!s.own) n++; return n; }
	/** The same screen, whatever the bag, the scoreboard and the messages did. */
	public boolean same(View v) { return kind.equals(v.kind) && title.equals(v.title) && shown().equals(v.shown()) && trades.equals(v.trades) && text.equals(v.text) && fields.equals(v.fields) && Objects.equals(cursor, v.cursor); }
}
