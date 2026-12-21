package blueprint.mod.shop;

import java.util.*;

/** All that the learner can do: what a player does with mouse and keyboard, one thing at a time. The same learner runs in the game and against the practice shops without a game. */
public interface Hands {
	View look();
	/** The 36 places of the bag, null where empty. */
	List<View.Stack> bag();
	/** How many lines of chat, action bar and title came so far, and those after the given number. */
	int heard();
	List<String> heard(int from);
	/** The commands the server offers this player: name, and the fixed words that may follow ("<...>" for free text). */
	Map<String, List<String>> commands();
	void command(String line);
	/** 0 = left, 1 = right button. A slot of the server's side, a button of a dialog, or a link in a book or in chat. */
	void click(int slot, int button);
	/** What a person needs to move the mouse or the fingers. Before every action; the last look comes after it. */
	void aim();
	/** Looks once more and does it only if that still holds, both in the same game tick, so that nothing can change in between on this side. For everything that pays. */
	boolean once(java.util.function.BooleanSupplier still, Runnable act);
	/** Fills in a field of a dialog. */
	void set(int field, String value);
	/** The game's own names of all things, and which they are: for shops that only write the name. */
	Map<String, String> names();
	/** Chooses a trade and takes it once. */
	void trade(int at);
	/** Into the open sign or anvil (which is then finished), or into chat when nothing is open. */
	void type(String text);
	/** Into the chat, where others could read it. */ void say(String text);
	void close();
	/** The use key on whoever stands in front of the player. False when nobody does. */
	boolean use();
	/** Waits game ticks. */
	void rest(int ticks);
	/** How long to wait for an answer that is usually given this many ticks: longer where the server is known to be slow. */
	default int patience(int most) { return most; }
	/** Something came of the last action after so many ticks. */
	default void answered(int ticks) { }
	/** Into the decisions log. */
	void note(String what, String why);
}
