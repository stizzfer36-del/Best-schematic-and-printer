package blueprint.mod;

import java.util.Locale;
import java.util.regex.*;

/** Server selling commands used by the economy loop. The workflow records which form the server accepted. */
final class Sell {
	static final Pattern BAL = Pattern.compile(
        "(?i)^\\s*(?:(?:your\\s+)?(?:current\\s+)?balance(?:\\s+is)?\\s*[:=]?\\s*\\$?|\\$)\\s*"
        + "((?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\\.[0-9]+)?)\\s*([KMBT]?)\\s*$");
    private Sell() {}

	static String ahSell(double price) { return "ah sell " + plain(price); }
	static String sell() { return "sell"; }
	static String plain(double v) { return v == Math.rint(v) ? Long.toString((long) v) : String.format(Locale.ROOT, "%.2f", v); }
	static boolean failed(String line) { return line != null && Pattern.compile("(?i)\\b(unknown|does not exist|doesn't exist|incorrect|invalid|not enough|cannot|can't|error|usage|permission|denied|cooldown|limit|failed|no item|not found|no such)\\b").matcher(line).find(); }
	static boolean success(String line) { return line != null && Pattern.compile("(?i)(sold|listed|selling|created|placed|bought|set|home|teleport|order)").matcher(line).find(); }
	/** How exactly a line tells the balance: the worth of its last digit. "1.25M" is good to 10,000. */
	static double balanceStep(String line) {
		Matcher m = line == null ? null : BAL.matcher(line);
		if (m == null || !m.matches()) return 0;
		String n = m.group(1);
		int point = n.indexOf('.');
		double last = point < 0 ? 1 : Math.pow(10, -(n.length() - point - 1));
		return last * switch (m.group(2).toUpperCase(Locale.ROOT)) { case "K" -> 1e3; case "M" -> 1e6; case "B" -> 1e9; case "T" -> 1e12; default -> 1; };
	}
	static Double parseBalance(String line) {
        if(line==null)return null;
        Matcher m=BAL.matcher(line);
        if(!m.matches())return null;
        double multiplier=switch(m.group(2).toUpperCase(Locale.ROOT)){
            case "K" -> 1e3;
            case "M" -> 1e6;
            case "B" -> 1e9;
            case "T" -> 1e12;
            default -> 1;
        };
        double value=Double.parseDouble(m.group(1).replace(",",""))*multiplier;
        return Double.isFinite(value)?value:null;
    }
}
