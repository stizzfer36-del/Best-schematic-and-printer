package blueprint.mod.core.market;

import blueprint.mod.core.Check;
import blueprint.mod.core.market.Signature.*;
import com.google.gson.*;
import java.util.*;

public final class SignatureTest {
	private static Shape box(String title, int size, Object... controls) {
		List<Control> l = new ArrayList<>();
		for (int i = 0; i < controls.length; i += 2) l.add(new Control((int) controls[i], (String) controls[i + 1]));
		return new Shape("box", title, size, Set.of(), l);
	}
	private static Shape chat(String line) { return new Shape(Signature.CHAT, line, 0, Set.of(), List.of()); }
	private static void is(Verdict v, Shape was, Shape now, String what) { Check.same(v, Signature.compare(was, now).verdict(), what + " " + Signature.compare(was, now)); }

	private static final Shape SURE = box("confirm purchase", 27, 11, "yes", 15, "no");
	private static final Shape LIST = box("auction house", 54, 45, "prev", 49, "close", 50, "sort", 53, "next");

	private static void compared() {
		is(Verdict.SAME, SURE, box(" confirm  purchase ", 27, 11, "yes", 15, "no"), "the same page again");
		is(Verdict.SAME, LIST, box("auction house", 54, 49, "close", 50, "sort"), "one page only: no arrows");
		is(Verdict.SAME, box("auction house", 54, 49, "close"), box("auction house", 54, 49, "close", 53, "next"), "an arrow came");
		is(Verdict.SMALL_CHANGE, SURE, box("really buy this", 27, 11, "yes", 15, "no"), "another title, the same buttons");
		is(Verdict.SMALL_CHANGE, SURE, box("confirm purchase", 27, 12, "yes", 15, "no"), "yes moved to an empty place");
		is(Verdict.SMALL_CHANGE, LIST, box("auction house", 54, 49, "close", 50, "sort", 47, "sell"), "a new button");
		is(Verdict.SMALL_CHANGE, LIST, box("auction house", 45, 40, "close", 41, "sort"), "a row less, the bottom row went along");
		is(Verdict.CHANGED, SURE, box("confirm purchase", 27, 11, "no", 15, "yes"), "yes and no changed places");
		is(Verdict.CHANGED, SURE, box("confirm purchase", 27, 11, "risk", 13, "yes", 15, "no"), "something dangerous where yes was");
		is(Verdict.CHANGED, SURE, box("confirm purchase", 27, 15, "no"), "no yes any more");
		is(Verdict.CHANGED, SURE, new Shape("dialog", "confirm purchase", 0, Set.of(), List.of(new Control(-1, "yes"), new Control(-1, "no"))), "a dialog instead of a chest");
		is(Verdict.CHANGED, SURE, new Shape("box", "confirm purchase", 27, Set.of("sell"), SURE.controls()), "it speaks of selling now");
		is(Verdict.CHANGED, LIST, box("choose a kind", 27, 22, "back"), "another menu altogether");
		// a title in signs of its own says nothing, and a list may be as long as what is in it
		is(Verdict.SMALL_CHANGE, box("", 27), box("", 54), "only the size is known");
		is(Verdict.SAME, box("", 0), box("", 0), "nothing to go by");
		Shape d = new Shape("dialog", "buy this", 0, Set.of(), List.of(new Control(-1, "yes"), new Control(-1, "no")));
		is(Verdict.SAME, d, new Shape("dialog", "buy this", 0, Set.of(), List.of(new Control(-1, "no"), new Control(-1, "yes"))), "a dialog names its buttons, their order is all the same");
		is(Verdict.SAME, chat("type confirm to buy for"), chat("type confirm to buy for"), "the same question");
		is(Verdict.CHANGED, chat("type confirm to buy for"), chat("write the name of your home"), "another question");
	}

	private static void book() {
		Book b = new Book();
		Check.that(b.empty() && b.check("/ah", "confirm", List.of(SURE), 1) == null, "nothing learned, nothing to say");
		Check.that(b.worked("/ah", "confirm", SURE), "the first look is new");
		Check.that(!b.worked("/ah", "confirm", SURE), "the second is not");
		Check.same(Verdict.SAME, b.check("/ah", "confirm", List.of(SURE), 2).verdict(), "as learned");
		Check.same(0, b.history().size(), "nothing noticed yet");

		Shape dear = box("confirm dear purchase", 27, 11, "yes", 15, "no", 22, "close");
		Check.same(Verdict.SMALL_CHANGE, b.check("/ah", "confirm", List.of(dear), 3).verdict(), "a button more");
		Check.same(null, b.stale("/ah"), "a small change stops nothing");
		b.check("/ah", "confirm", List.of(dear), 4);
		Check.same(1, b.history().size(), "the same mismatch is one entry");
		Check.same(2, b.history().getFirst().times(), "that counts");
		Check.same(Verdict.SAME, b.check("/ah", "confirm", List.of(dear, SURE), 5).verdict(), "of several candidates the best counts");

		Shape swapped = box("confirm purchase", 27, 11, "no", 15, "yes");
		Check.same(Verdict.CHANGED, b.check("/ah", "confirm", List.of(swapped), 6).verdict(), "changed");
		Check.that(b.stale("/ah") != null && b.stale("/ah").contains("confirm purchase"), "it is off and says which screen");
		Check.same(Verdict.CHANGED, b.check("/ah", "confirm", List.of(SURE), 7).verdict(), "off stays off, also when it looks right again");
		Check.same(Verdict.CHANGED, b.check("/ah", "offers", List.of(LIST), 7).verdict(), "all of the action is off");
		Check.that(!b.worked("/ah", "confirm", swapped), "it is not learned by itself while it is off");
		Check.same(null, b.check("/shop", "confirm", List.of(swapped), 8), "another shop has nothing to do with it");

		JsonObject saved = b.json();
		Book c = Book.of(JsonParser.parseString(saved.toString()).getAsJsonObject());
		Check.same(saved.toString(), c.json().toString(), "reads back the same");
		Check.that(c.stale("/ah") != null, "still off after a restart");

		c.shown("/ah", Map.of("confirm", List.of(swapped)), false);
		Check.same(null, c.stale("/ah"), "shown again it is on");
		Check.same(Verdict.SAME, c.check("/ah", "confirm", List.of(swapped), 9).verdict(), "as it was shown");
		Check.that(c.history().stream().anyMatch(e -> e.verdict() == Verdict.CHANGED), "the history stays");
	}

	private static void shown() {
		Book b = new Book();
		b.worked("/ah", "offers", LIST);
		b.worked("/ah", "question", chat("type yes"));
		b.worked("/ah listing", "price", box("type price", 27, 11, "yes"));
		b.worked("/ahoy", "confirm", SURE);
		b.check("/ah listing", "price", List.of(box("type price", 27, 11, "no")), 1);
		Check.same(null, b.stale("/ah"), "only the listing is off");
		b.shown("/ah", Map.of("offers", List.of(LIST)), false);
		Check.same(null, b.stale("/ah listing"), "what hangs on it is on again too");
		Check.same(null, b.check("/ah listing", "price", List.of(SURE), 2), "and learned anew");
		Check.same(null, b.check("/ah", "question", List.of(chat("say no")), 2), "what was not shown again is not compared with the old look");
		Check.same(Verdict.SAME, b.check("/ahoy", "confirm", List.of(SURE), 2).verdict(), "a command that only begins the same stays");

		// not off: a second kind of page is kept beside the first
		Shape dialog = new Shape("dialog", "sure", 0, Set.of(), List.of(new Control(-1, "yes")));
		b.shown("/ahoy", Map.of("confirm", List.of(dialog)), false);
		Check.same(Verdict.SAME, b.check("/ahoy", "confirm", List.of(SURE), 3).verdict(), "the old one still counts");
		Check.same(Verdict.SAME, b.check("/ahoy", "confirm", List.of(dialog), 3).verdict(), "and the new one");
		b.shown("/ahoy", Map.of("confirm", List.of(dialog)), true);
		Check.same(Verdict.CHANGED, b.check("/ahoy", "confirm", List.of(SURE), 4).verdict(), "all shown anew: nothing older counts");

		// a word that changes every time is no part of the title any more
		Book t = new Book();
		t.worked("/shop", "offers", box("results for glass", 54, 49, "close"));
		t.worked("/shop", "offers", box("results for stone", 54, 49, "close"));
		Check.same(Verdict.SAME, t.check("/shop", "offers", List.of(box("results for sand", 54, 49, "close")), 5).verdict(), "the fixed words are left");
		Check.same(0, t.history().size(), "nothing to notice there");
		for (int i = 0; i < 100; i++) t.check("/shop", "offers", List.of(box("results for sand", 54, 49, "close", i, "sell")), i);
		Check.that(t.history().size() <= 30, "the history has an end");
	}

	private static void files() {
		Check.that(Book.of(null).empty(), "no entry");
		Check.that(Book.of(new JsonObject()).empty(), "an empty one");
		Book b = Book.of(JsonParser.parseString("{\"looks\":{\"/ah > confirm\":[{\"kind\":\"box\"}, 7],\"x\":3},\"to be shown again\":{\"/shop\":\"why\",\"/y\":[]},\"mismatches\":[{\"action\":\"/ah\"},null]}").getAsJsonObject());
		Check.same("why", b.stale("/shop"), "what can be read is read");
		Check.same(null, b.stale("/y"), "what cannot is left out");
		Check.same(1, b.history().size(), "a mismatch with missing fields");
		Check.same(Verdict.SMALL_CHANGE, b.check("/ah", "confirm", List.of(SURE), 1).verdict(), "a look with nothing in it stops nothing");
	}

	public static void main(String[] a) {
		compared();
		book();
		shown();
		files();
		Check.done(SignatureTest.class);
	}
}
