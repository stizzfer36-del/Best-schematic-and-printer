package blueprint.mod.shop;

import java.util.*;

/** Reading single lines: numbers, currencies, words. No game. */
public final class ReadTest {
	static int ok, bad;
	private static void is(String what, Object want, Object got) { if (Objects.equals(want, got)) ok++; else { bad++; System.out.println("  FAIL " + what + ": wanted " + want + ", got " + got); } }
	/** The number on the line that is most like money, or null. */
	private static Double price(String line, int count, Boolean comma) { View.Stack s = new View.Stack("minecraft:stone", count, 64, "Stone", "Stone", List.of(line), List.of()); Double best = null; double top = 1.99; for (Text.Num n : Text.numbers(line, comma)) { double q = Page.money(n, s, new Known()); if (q > top) { top = q; best = n.value(); } } return best; }
	public static boolean run() {
		Object[][] t = {{"Price: $1,250", 1250.0}, {"Price: $1,250.50", 1250.5}, {"Preis: 1.250,50 €", 1250.5}, {"Prix : 1 250,50 €", 1250.5}, {"Prix : 12\u202f500 €", 12500.0}, {"$1.5k", 1500.0}, {"$2.25M each", 2250000.0}, {"Cost 3b coins", 3e9}, {"ᴘʀɪᴄᴇ: $12.5ᴋ", 12500.0}, {"§a§lPrice: §f$45", 45.0}, {"⛃ 340", 340.0}, {"16 for 64 coins", 64.0}, {"CHF 1'200 Preis", 1200.0}, {"Цена: 450 ₽", 450.0}, {"価格 ¥300", 300.0}, {"Precio: 75 monedas c/u", 75.0}, {"$0.05", .05},
			{"Expires in 2d 5h", null}, {"Page 2/7", null}, {"Seller: Max44", null}, {"Amount: 64", null}, {"x64", null}, {"12:45", null}, {"120/2,000 delivered", null}, {"Level 30", null}, {"-15%", null}, {"64 left", null}};
		for (Object[] x : t) is((String) x[0], x[1], price((String) x[0], 1, null));
		is("1.250 unknown takes the larger", 1250.0, Text.numbers("1.250", null).getFirst().value()); is("1.250 with points for decimals", 1.25, Text.numbers("1.250", false).getFirst().value()); is("1,250 with commas for decimals", 1.25, Text.numbers("1,250", true).getFirst().value()); is("German page", true, Text.comma(List.of("4,45 €", "1.200,00 €"))); is("English page", false, Text.comma(List.of("$4.45", "1,200.00")));
		is("small capitals", "confirm purchase", Text.low("ᴄᴏɴꜰɪʀᴍ ᴘᴜʀᴄʜᴀꜱᴇ")); is("x64", 64, Text.times("Oak Log x64")); is("64x", 64, Text.times("64x Oak Log")); is("no amount", 0, Text.times("Max44")); is("ratio", true, Text.ratio("12 / 640")); is("shape", Text.shape("Page 2/7"), Text.shape("Page 3/7"));
		Map<String, String> n = Map.of("glass", "g", "glass pane", "p", "oak log", "o", "stripped oak log", "s", "iron ingot", "i"); for (String[] x : new String[][]{{"Glass Pane x4", "p"}, {"8 Glass for $3", "g"}, {"Stripped Oak Log - 5 coins", "s"}, {"Oak Logs 64x", "o"}, {"[Buy]", null}}) is(x[0], x[1], Page.resolve(new View.Stack(View.BUTTON, 1, 1, "", x[0], List.of(), List.of()), n));
		is("selling line", true, Page.sells("right click to sell: $4")); is("seller is not selling", false, Page.sells("sold by max")); is("for sale is not selling", false, Page.sells("buy this, for sale"));
		for (String c : List.of("sellall", "pay", "trash", "ah sell 100", "donate", "kill", "fly", "deliver")) is("/" + c + " is not tried", false, Danger.command(c, new Known()).safe()); for (String c : List.of("ah", "shop", "markt", "bazaar", "tienda", "boutique", "hdv", "bal", "orders")) is("/" + c + " may be looked at", true, Danger.command(c, new Known()).safe());
		System.out.println("reading: " + ok + " right, " + bad + " wrong"); return bad == 0;
	}
}
