package blueprint.mod;

import java.util.Locale;
import java.util.regex.*;

/** Server selling commands used by the economy loop. The workflow records which form the server accepted. */
final class Sell {
	static final Pattern BAL = Pattern.compile("(?i)(?:\\$|balance[^0-9$]*)\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)");
	private Sell() {}

	static String ahSell(double price) { return "ah sell " + plain(price); }
	static String sell() { return "sell"; }
	static String plain(double v) { return v == Math.rint(v) ? Long.toString((long) v) : String.format(Locale.ROOT, "%.2f", v); }
	static boolean failed(String line) { return line != null && Pattern.compile("(?i)\\b(unknown|does not exist|doesn't exist|incorrect|invalid|not enough|cannot|can't|error|usage|permission|denied|cooldown|limit|failed|no item|not found|no such)\\b").matcher(line).find(); }
	static boolean success(String line) { return line != null && Pattern.compile("(?i)(sold|listed|selling|created|placed|bought|set|home|teleport|order)").matcher(line).find(); }
	static Double parseBalance(String line) { if (line == null) return null; Matcher m = BAL.matcher(line); if (!m.find()) return null; try { return Double.parseDouble(m.group(1).replace(",", "")); } catch (NumberFormatException e) { return null; } }
}
