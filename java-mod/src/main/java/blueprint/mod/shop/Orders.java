package blueprint.mod.shop;

import static blueprint.mod.shop.Text.Hint.*;

import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/**
 * Places an order ("I want to buy 40 iron, 12 each") in the order book of the server for what nobody sells. Only along the steps the player showed once, with another item, amount and price filled in,
 * and only as long as every page is as it was then. All of it is paid in advance, so all of it counts against the limit at once. Own switch, off by default.
 */
public final class Orders {
	/** A line of the list: what it would order and for how much. */
	public record Order(String id, String name, int n, double price, double total) {}
	/** Between the steps in the file. */ static final String THEN = " >> ";
	private final Shopper s; Orders(Shopper s) { this.s = s; }
	/** The last step was clicked, and the balance is told too roughly to see whether it was paid. */ boolean unsure;
	private static final String ASK_PLAYER = "Nobody sells enough of %s. To order it I have to see once how you place an order: place a small one yourself while I watch";

	// ---- being shown: from the steps of the player ----
	/** Money went, nothing came, and on the way something was typed in: an order. Null when it does not look like one. steps: how, as in Known.ways, and the place and button of each click. */
	static List<String> general(List<String> steps, List<String> asked, double paid, double[] parts, Map<String, String> names) {
		List<String> r = new ArrayList<>(); String id = null; Double n = null, p = null; List<Integer> open = new ArrayList<>();
		for (int i = 0; i < steps.size(); i++) {
			String x = steps.get(i), v = x.startsWith("type ") ? x.substring(5) : x.startsWith("set ") ? x.substring(x.lastIndexOf('=') + 1) : x.startsWith("pick ") ? x.substring(5) : null, q = asked.get(i); if (v == null) { r.add(x); continue; } String head = x.substring(0, x.length() - v.length());
			String is = v.contains(":") ? v : names.get(Shopper.key(v)); if (is != null) { if (id != null && !id.equals(is)) return null; id = is; r.add(v.contains(":") ? "pick" : head + "{q}"); continue; }
			Text.Num num = Text.numbers(v, null).stream().findFirst().orElse(null); if (num == null) { r.add(x); continue; } boolean a = Text.has(q, AMOUNT), b = Text.has(q, PRICE) || Text.has(q, MONEY); if (a != b) { if (a) n = num.value(); else p = num.value(); r.add(head + (a ? "{n}" : "{price}")); } else { open.add(r.size()); r.add(head + "?" + num.value()); }
		}
		for (int i : open) { String x = r.get(i); double v = Double.parseDouble(x.substring(x.indexOf('?') + 1)); String head = x.substring(0, x.indexOf('?')); if (n == null && p != null) { n = v; r.set(i, head + "{n}"); } else if (p == null && n != null) { p = v; r.set(i, head + "{price}"); } else return null; }
		if (id == null || n == null || p == null || Math.abs(n * p - paid) > Math.max(.011, paid * .0051)) return null; parts[0] = n; parts[1] = p; return r;
	}

	// ---- before buying: what it would order ----
	/** What could be ordered for what is not for sale. The price: a little more than the best order for the same thing that stands there now. */
	List<Order> plan(Map<String, Integer> need, double left) {
		List<Order> l = new ArrayList<>(); if (need.isEmpty()) return l; String way = s.k.is("order way"); if (way == null) { need.keySet().stream().findFirst().ifPresent(i -> say(String.format(ASK_PLAYER, s.names(i)))); return l; }
		String off = Looks.off(s.k, Looks.action(List.of(way.split(THEN))), Looks.ORDER); if (off != null) { say(off); return l; }
		Map<String, Double> best = new HashMap<>(), step = new HashMap<>(); View v = s.go(List.of(way.split(THEN)[0]), ""); Set<Object> seen = new HashSet<>();
		for (int i = 0; v != null && i < 20 && seen.add(v.shown()); i++) { Page p = s.page(v); for (Page.Offer o : p.offers) if (need.containsKey(o.id()) && o.fits() && p.which() != Page.Side.SELLS && (!Boolean.FALSE.equals(o.each()) || o.count() == 1)) { best.merge(o.id(), o.stated(), Math::max); step.merge(o.id(), o.stated() == Math.rint(o.stated()) ? 1.0 : .01, Math::min); } Slot next = p.next(); if (next == null) break; View w = s.click(p, next); if (w == null || w.same(v)) break; v = w; }
		s.shut(); for (var e : need.entrySet()) { Double b = best.get(e.getKey()); if (b == null) { /* nobody orders it: the price at which it was for sale, or else the owner's highest price */ double[] q = s.seen(e.getKey()); if (q != null) { b = q[0] / 1.01; step.put(e.getKey(), q[1]); s.note("order", "nobody orders " + s.names(e.getKey()) + ", so at the price it was for sale: " + Shopper.money(q[0])); } } if (b == null) { say("nobody orders " + s.names(e.getKey()) + " either and I saw no price for it, so I do not know a price for an order. Place it yourself, or set a highest price per item"); continue; } double st = step.get(e.getKey()), p = Math.ceil(b * 1.01 / st - 1e-9) * st, all = Math.round(p * e.getValue() * 100) / 100.0; if (all > left + 1e-9) { say("an order for " + e.getValue() + " " + s.names(e.getKey()) + " would cost " + Shopper.money(all) + ", over the limit"); continue; } left -= all; l.add(new Order(e.getKey(), s.names(e.getKey()), e.getValue(), p, all)); }
		return l;
	}
	private void say(String t) { if (!s.problems.contains(t)) s.problems.add(t); }

	// ---- placing one ----
	/** True when it stands in the book. Everything counts as paid from before the last step on; before it nothing may cost anything. */
	boolean place(Order o) {
		if (o.total() > s.purse.left() + 1e-9) { say("the order for " + o.name() + " is over the limit"); return false; } String[] way = s.k.is("order way").split(THEN); var was = s.ask(); if (was == null) { say("I cannot see your balance, so I place no orders"); return false; } s.shut(); View v = s.h.look(); String amount = "" + o.n(), price = o.price() == Math.rint(o.price()) ? "" + (long) o.price() : String.format(Locale.ROOT, "%.2f", o.price()); int from = s.h.heard();
		Looks.Trip trip = new Looks.Trip(s.k, Looks.action(List.of(way)), Looks.ORDER); String off = trip.off(); if (off != null) { say(off); return false; }
		for (int i = 0; i < way.length; i++) {
			boolean last = i == way.length - 1; int heard = s.h.heard(); String x = way[i], to = x.replace("{q}", Text.low(o.name())).replace("{n}", amount).replace("{price}", price); Page p = s.page(v); off = i == 0 ? null : trip.see(Looks.step(i), Looks.step(p, last, o.name())); if (off != null) { s.note("order not placed", off); say(off); s.shut(); return false; } String no = last ? check(v, o) : null; if (no != null) { say("order not placed: " + no); s.shut(); return false; }
			Slot at = null; if (x.startsWith("click ")) at = p.find(to.substring(6)); else if (x.equals("pick")) for (Slot t : v.shown()) if (at == null && t.item().clean() && (t.item().id().equals(o.id()) || t.item().bare() && o.id().equals(Page.resolve(t.item(), s.h.names())))) at = t;
			if (at == null && (x.startsWith("click ") || x.equals("pick"))) { say("order not placed: \"" + Text.clean(v.title()) + "\" is not as you showed me"); s.shut(); return false; }
			if (last) { s.sending.accept(o); s.purse.take(o.total()); } s.note(last ? "order" : "order, step", last ? amount + " " + o.id() + " for " + price + " each, " + Shopper.money(o.total()) + " in advance, " + Shopper.money(s.purse.left()) + " left" : to); int a = at == null ? -1 : at.at(); View w = v;
			if (x.startsWith("cmd ")) v = s.act(() -> s.h.command(to.substring(4))); else if (a >= 0) { if (last) { boolean[] did = {false}; v = s.act(() -> did[0] = s.h.once(() -> s.h.look().same(w), () -> s.h.click(a, 0))); if (!did[0]) { s.purse.back(o.total()); say("order not placed: the page changed at the last moment"); s.shut(); return false; } } else v = s.press(a, 0); }
			else if (x.startsWith("type ")) { v = s.enter(v, s.h.heard(from), to.substring(5), "the order"); if (v == null) { if (last) s.purse.back(o.total()); say("order not placed: nothing asks for " + to.substring(5)); s.shut(); return false; } } else if (x.startsWith("set ")) { String label = x.substring(4, x.lastIndexOf('=')), val = to.substring(to.lastIndexOf('=') + 1); Field f = null; for (Field y : v.fields()) if (Text.low(y.label()).equals(label)) f = y; if (f == null) { if (last) s.purse.back(o.total()); say("order not placed: the field " + label + " is gone"); s.shut(); return false; } int b = f.at(); if (!f.value().equals(val)) { v = s.act(() -> s.h.set(b, val)); Field z = null; for (Field y : v.fields()) if (y.at() == b) z = y; if (z != null && !like(z.value(), val)) { say("order not placed: " + label + " stays at " + z.value()); s.shut(); return false; } } }
			if (!last) { var now = s.balance(v); if (now != null && now.from().equals(was.from()) && now.value() < was.value() - Math.max(now.step(), was.step()) * .5) { s.purse.take(was.value() - now.value()); throw new Shopper.Halt("a step on the way to the order cost " + Shopper.money(was.value() - now.value()) + ", that was not so when you showed me"); } } from = heard;
		}
		for (int t = 0; t < 20; t++) s.h.rest(1); s.shut(); var now = s.ask(); for (int t = 0; t < 6 && now != null && was.value() - now.value() < now_step(was, now); t++) { for (int i = 0; i < 20; i++) s.h.rest(1); now = s.ask(); } /* the number may follow some seconds later */ unsure = now != null && Math.max(was.step(), now.step()) > o.total() && was.value() - now.value() < now_step(was, now);
		double paid = now == null || unsure ? o.total() : was.value() - now.value() < now_step(was, now) ? 0 : Math.max(o.total(), was.value() - now.value()); s.purse.back(o.total()); s.purse.take(paid); s.note("ordered", o.n() + " " + o.id() + ", " + Shopper.money(paid) + " paid" + (now == null || unsure ? " (not seen)" : ""));
		if (unsure) { say("your balance is told too roughly to see whether the order for " + o.name() + " was taken: I count it as made, look into your orders"); return false; }
		if (paid < now_step(was, now)) { say("the order for " + o.name() + " was not taken: nothing was paid"); return false; } if (paid > o.total() * 1.0051 + 1) throw new Shopper.Halt("the order cost " + Shopper.money(paid) + " instead of " + Shopper.money(o.total())); trip.worked(); return true;
	}
	private static double now_step(Shopper.Sum a, Shopper.Sum b) { return Math.max(a.step(), b == null ? 0 : b.step()) * .5; }
	private static boolean like(String a, String b) { try { return Double.parseDouble(a) == Double.parseDouble(b); } catch (NumberFormatException e) { return a.equals(b); } }
	/** The last page must name the thing (by item or by word) and either the whole price or the amount and the price for one, and nothing that asks for more. Fields that were filled in count as what stands there. */
	private String check(View v, Order o) {
		boolean item = false; Set<Double> n = new HashSet<>(); List<String> all = new ArrayList<>(v.text()); for (Slot t : v.shown()) if (!Page.blank(t.item()) && t.at() < View.CHAT) { item |= t.item().id().equals(o.id()); all.addAll(Page.lines(t.item())); } for (Field f : v.fields()) all.add(f.value()); if (!v.open()) all.addAll(s.h.heard(Math.max(0, s.h.heard() - 3)));
		for (String l : all) { item |= Shopper.key(l).contains(Shopper.key(o.name())); for (Text.Num x : Text.numbers(l, s.k.comma())) n.add(x.value()); } if (!item) return "the last page does not say " + o.name(); boolean total = n.stream().anyMatch(x -> Math.abs(x - o.total()) <= .011), both = n.contains((double) o.n()) && n.stream().anyMatch(x -> Math.abs(x - o.price()) < 1e-6); return total || both ? null : "the last page shows neither " + Shopper.money(o.total()) + " nor " + o.n() + " at " + Shopper.money(o.price());
	}
}
