package blueprint.mod.shop;

import java.text.Normalizer;
import java.util.*;

/**
 * Words on a screen. The lists are hints, never proof: a word can make something likelier or more dangerous, but nothing is bought because of a word alone, and a shop without any known word can still be learned by trying or by being shown.
 */
final class Text {
	private Text() { }
	private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘꞯʀꜱᴛᴜᴠᴡʏᴢ", PLAIN = "abcdefghijklmnopqrstuvwyz";
	/** Without colour codes, fancy letters, odd spaces. */
	static String clean(String s) {
		StringBuilder b = new StringBuilder(); s = Normalizer.normalize(s, Normalizer.Form.NFKC);
		for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (c == '§' && i + 1 < s.length()) { i++; continue; } int k = SMALL.indexOf(c); if (k >= 0) c = PLAIN.charAt(k); else if (c == 'ғ') c = 'f'; else if (Character.isSpaceChar(c) || Character.isWhitespace(c)) c = ' '; else if (Character.getType(c) == Character.FORMAT) continue; if (c == ' ' && (b.isEmpty() || b.charAt(b.length() - 1) == ' ')) continue; b.append(c); }
		return b.toString().trim();
	}
	static String low(String s) { return clean(s).toLowerCase(Locale.ROOT); }
	/** Letters only, lower case, accents kept. */
	static List<String> words(String s) { List<String> l = new ArrayList<>(); StringBuilder b = new StringBuilder(); for (char c : (low(s) + " ").toCharArray()) if (Character.isLetter(c)) b.append(c); else if (!b.isEmpty()) { l.add(b.toString()); b.setLength(0); } return l; }
	/** What stays the same when numbers change: "Page 2/7" and "Page 3/7" give the same. */
	static String shape(String s) { return low(s).replaceAll("\\d+([.,' ]\\d+)*\\s?[kmbt]?(?![\\p{L}])", "#"); }

	enum Hint {
		// what a page or line is about
		BUY("buy buys buying purchase purchases kaufen kauf kaufe acheter achat achats comprar compra compras comprare acquista acquistare kopen koop kup kupić kupuj купить satın al buynow"),
		SELLER("seller sold vendor listed verkäufer anbieter verkauft vendeur vendu vendedor vendido venditore venduto verkoper verkocht aangeboden sprzedawca продавец satıcı"),
		OFFER("offer offers sale shop market store auction auctions auctionhouse ah bazaar bazar goods marketplace shops markt angebot angebote waren laden auktion auktionen auktionshaus marché marche boutique magasin offre offres ventes enchère enchères hdv tienda mercado subasta subastas ofertas oferta loja negozio mercato asta winkel veiling aanbod sklep rynek aukcje магазин аукцион dükkan pazar browse exchange trade trading"),
		SHOP("shop shops store buy kaufen laden boutique tienda comprar comprare loja negozio winkel kopen sklep магазин dükkan acheter"),
		ORDER("order orders ordered wanted request requests requested needs need needed deliver delivered delivery fill filled buyorder buyorders bestellung bestellungen gesucht gesuche auftrag aufträge liefern geliefert commande commandes demande demandes demandé cherché recherché livrer livré livrés pedido pedidos encargo encargos entregar entregado richiesta richieste ordine ordini gevraagd bestelling bestellingen leveren geleverd zamówienie zamówienia"),
		DELIVER("deliver fulfill fulfil fill liefern livrer fournir entregar consegnare consegna leveren dostarcz teslim"),
		SELL("sell selling sells sale? verkaufen verkaufe ankauf vendre vends vender venta vendi vendere verkopen verkoop inkoop sprzedaj sprzedać продать sat pays sellall sellhand payout"),
		LIST("list listing listings create publish post auflisten einstellen inserieren créer déposer publicar crear creare pubblica plaatsen aanmaken wystaw"),
		ALL("all everything whole entire alles alle ganz tout tous todo todos todas tutto tutti wszystko inventory inventar inventaire inventario"),
		RISK("delete remove destroy clear trash bin dispose drop discard reset donate donation gift give tip pay transfer send upgrade promote boost advertise lottery ticket crate gamble spin bid auctioneer claimall löschen entfernen wegwerfen spenden schenken supprimer jeter vider donner payer envoyer eliminar borrar tirar donar pagar enviar verwijder verwijderen weggooien doneer loterij lot kill suicide usuń wyrzuć insurance express extra fee subscribe cancel? accept deposit einzahlen unlock rank"),
		// numbers
		PRICE("price prices cost costs worth total totals sum preis preise kosten kostet wert gesamt prix coût coûte précio precio precios costo coste cuesta prezzo costa prijs kost cena koszt цена fiyat buynow"),
		MONEY("coins coin money dollar dollars usd euro euros eur taler gold credits credit gems tokens token points cash bucks münzen geld pièces pièce argent monedas moneda dinero oro monete munten goud monety"),
		EACH("each per apiece ea unit pc stück stk einzeln je unité unitaire pièce chacun unidad cada uno unità ciascuno cadauno stuk sztuka szt"),
		TOTAL("total totals gesamt insgesamt all sum summe totaal totale suma together"),
		AMOUNT("amount quantity qty count stock left available units items stack lot menge anzahl vorrat bestand quantité nombre lot cantidad cuántos cuantos unidades quantità aantal hoeveel voorraad ilość many much more"),
		BALANCE("balance bal money purse wallet bank cash funds kontostand guthaben geld konto geldbörse solde bourse argent porte saldo dinero cartera monedero portafoglio beurs stan"),
		TIME("expires expire ends time left remaining since ago expiration läuft noch endet ablauf verbleibend expire encore reste termina expira queda vence verloopt resterend wygasa ping online players kills deaths level"),
		// buttons
		NEXT("next forward more nächste weiter suivant suivante prochaine siguiente próxima avanti successiva successivo volgende następna sonraki"),
		PREV("previous prev vorherige vorige précédent précédente anterior precedente poprzednia önceki"),
		BACK("back return menu home zurück hauptmenü retour volver atrás regresar indietro terug wstecz powrót geri"),
		CLOSE("close exit leave quit schließen schliessen beenden fermer quitter cerrar salir chiudi esci sluiten verlaten zamknij kapat done ok okay"),
		SEARCH("search find lookup filter query suche suchen finden chercher rechercher recherche buscar búsqueda cerca cercare trova zoek zoeken szukaj ara поиск"),
		SORT("sort sorting sorted order? sortieren sortierung trier tri ordenar ordina sorteren sorteer sortuj refresh reload update aktualisieren actualiser actualizar aggiorna vernieuwen"),
		VIEW("view show see browse open look display anzeigen ansehen zeigen voir afficher ver mostrar vedi mostra bekijk bekijken toon pokaż"),
		KIND("blocks block building wood logs ores ore ingots minerals mineral food tools tool weapons armor armour farming farm crops mob drops redstone decoration misc items other categories category materials resources nature dyes potions blöcke holz erze mineralien essen nahrung werkzeuge waffen rüstung dekoration sonstiges kategorie kategorien blocs bois minerais minéraux nourriture outils armes décoration divers catégorie bloques madera minerales comida herramientas armas decoración categorías blocchi legno minerali cibo blokken hout ertsen voedsel eten gereedschap"),
		YES("yes confirm accept ok okay buy purchase pay proceed continue agree sure place checkout ja bestätigen annehmen kaufen akzeptieren oui confirmer valider accepter acheter sí si confirmar aceptar comprar conferma accetta acquista sì bevestig bevestigen akkoord koop kopen betalen verder tak potwierdź kup evet onayla"),
		NO("no cancel decline deny abort nevermind never keep stop leave reject nein abbrechen ablehnen non annuler refuser cancelar rechazar annulla rifiuta nee annuleren annuleer weigeren nie anuluj hayır iptal"),
		CLAIM("claim claims collect collection pickup mail mailbox inbox storage delivery? stash retrieve receive abholen abholung postfach post briefkasten récupérer retirer courrier recoger reclamar recibir correo buzón ritira posta afhalen ophalen postvak odbierz fetch warehouse"),
		MINE("your my mine own dein deine deinen meine mein eigene vos votre mes mon tus tu mis mi miei tuoi mijn jouw moje twoje"),
		/** Says where the answer goes, or how to get out of the question. */ CHAT("chat cancel abbrechen annuler cancelar annulla annuleren"),
		ASK("type enter write chat eingeben schreibe schreib schreiben tippe tippen gib écris écrire écrivez tapez tape entrez escribe escribir introduce scrivi digita schrijf typ voer wpisz napisz"),
		PRIVATE("password passwort email e-mail mail? address phone telephone discord username realname birthday pin code account kennwort adresse courriel contraseña correo? wachtwoord hasło"),
		FAIL("not cannot can't enough unable failed error insufficient full already nicht kein zu wenig pas assez impossible plein no suficiente lleno niet genoeg weinig vol unknown unbekannt inconnue inconnu desconocido onbekend");
		final Set<String> w = new HashSet<>(); Hint(String l) { for (String x : l.split(" ")) if (!x.endsWith("?")) w.add(x); }
	}
	static boolean has(String s, Hint h) { for (String w : words(s)) if (h.w.contains(w)) return true; return false; }
	static boolean has(Collection<String> l, Hint h) { for (String s : l) if (has(s, h)) return true; return false; }
	static int count(String s, Hint h) { int n = 0; for (String w : words(s)) if (h.w.contains(w)) n++; return n; }
	/** Any word of any list. */
	static boolean known(String s) { for (Hint h : Hint.values()) if (has(s, h)) return true; return false; }

	/** One number on a line, with what stands around it. step: how fine it is written; alt: the other way to read it ("1.250"), or the same. */
	record Num(String line, int from, int to, double value, double alt, double step, String sign, boolean letter, boolean fraction) {
		String before() { List<String> w = words(line.substring(0, from)); return w.isEmpty() ? "" : w.getLast(); } String after() { List<String> w = words(line.substring(to)); return w.isEmpty() ? "" : w.getFirst(); }
		/** What names this number wherever it stands: the word before it, its currency sign, the word after it. */
		String key() { String b = line.substring(0, from).replaceAll("[^\\p{L}]+$", "|"), w = b.indexOf('|') >= 0 ? before() : b.isEmpty() ? "" : before(), a = after(); boolean near = !a.isEmpty() && line.substring(to).matches("^[^\\p{L}]{0,2}\\p{L}.*"); return w + " " + sign + "#" + (near ? a : ""); }
		boolean is(double v) { return Math.abs(v - value) <= Math.max(step, Math.abs(v) * 1e-9) * 1.0001; }
	}
	private static final java.util.regex.Pattern NUM = java.util.regex.Pattern.compile("(?<![\\p{L}\\d.,])(\\d{1,3}(?:[ .,'’]\\d{3})+(?!\\d)(?:[.,]\\d{1,2}(?!\\d))?|\\d+(?:[.,]\\d+)?)(\\s?(?:mio|mrd|tsd|mln)|[kmbt]{1,2})?(?![\\p{L}\\d])"),
		RATIO = java.util.regex.Pattern.compile("\\d[\\d.,]*\\s?[kmb]?\\s?(/|of|von|sur|de|di|van|aus|out of)\\s?\\d"), CLOCK = java.util.regex.Pattern.compile("\\d+\\s?(d|h|m|min|s|sec|std|days?|hours?|minutes?|seconds?|tage?|stunden?|jours?|heures?|días?|horas?|dagen|uur)\\b(?=.*\\d\\s?(d|h|m|min|s|sec)\\b)|\\d:\\d\\d");
	/** comma: the decimal sign here is a comma. null: nobody knows yet. */
	static List<Num> numbers(String raw, Boolean comma) {
		String s = low(raw); List<Num> l = new ArrayList<>(); var m = NUM.matcher(s);
		while (m.find()) {
			String d = m.group(1), u = m.group(2) == null ? "" : m.group(2).trim(); double times = switch (u) { case "k", "tsd" -> 1e3; case "m", "mio", "kk", "mln" -> 1e6; case "b", "mrd" -> 1e9; case "t" -> 1e12; case "" -> 1; default -> 0; }; if (times == 0) continue;
			double[] v = value(d, comma, times != 1); int after = m.end(), b = m.start() - 1; while (b >= 0 && s.charAt(b) == ' ') b--; while (after < s.length() && s.charAt(after) == ' ') after++;
			String sign = ""; if (b >= 0 && sign(s.charAt(b))) sign = "" + s.charAt(b); else if (after < s.length() && sign(s.charAt(after))) sign = "" + s.charAt(after);
			l.add(new Num(s, m.start(), m.end(), v[0] * times, v[1] * times, v[2] * times, sign, !u.isEmpty(), v[2] < 1));
		}
		return l;
	}
	private static boolean sign(char c) { int t = Character.getType(c); return t == Character.CURRENCY_SYMBOL || t == Character.OTHER_SYMBOL; }
	/** value, the other reading, step. */
	private static double[] value(String d, Boolean comma, boolean short_) {
		d = d.replaceAll("[ '’]", ""); int dot = d.lastIndexOf('.'), com = d.lastIndexOf(','), last = Math.max(dot, com); if (last < 0) return same(Double.parseDouble(d), 1);
		int tail = d.length() - last - 1; char c = d.charAt(last); boolean both = dot >= 0 && com >= 0, many = d.indexOf(c) != last; String whole = d.replaceAll("[.,]", "");
		double big = Double.parseDouble(whole), frac = Double.parseDouble(d.substring(0, last).replaceAll("[.,]", "") + "." + d.substring(last + 1)), step = Math.pow(10, -tail);
		if (many) return same(big, 1); if (both || tail != 3) return same(frac, step); if (short_) return same(frac, step); // 1.234k
		if (comma != null) return (c == ',') == comma ? same(frac, step) : same(big, 1); return new double[]{big, frac, 1};
	}
	private static double[] same(double v, double step) { return new double[]{v, v, step}; }
	/** What the numbers of a page tell about the decimal sign: true = comma, false = point, null = nothing. */
	static Boolean comma(Collection<String> lines) {
		int c = 0, p = 0; for (String raw : lines) { String s = low(raw); if (s.matches(".*\\d,\\d{1,2}(?!\\d).*") || s.matches(".*\\d\\.\\d{3}(,|\\.\\d{3}).*")) c++; if (s.matches(".*\\d\\.\\d{1,2}(?!\\d).*") || s.matches(".*\\d,\\d{3}(\\.|,\\d{3}).*")) p++; } return c > p ? Boolean.TRUE : p > c ? Boolean.FALSE : null;
	}
	/** "12 / 640", "page 2 of 7". */
	static boolean ratio(String s) { return RATIO.matcher(low(s)).find(); }
	static boolean clock(Num n) { var m = CLOCK.matcher(n.line); while (m.find()) if (m.start() <= n.from && m.end() >= n.to || m.start() < n.to && m.end() > n.from) return true; String rest = n.line.substring(n.to); return rest.startsWith("%") || rest.startsWith(" %") || rest.matches("^\\s?(h|min|std|sec)\\b.*"); }
	/** "x64", "64x", "64 ×". 0 when there is none. */
	static int times(String s) { var m = java.util.regex.Pattern.compile("(?<![\\p{L}\\d])[x×]\\s?(\\d{1,4})(?![\\d.,]*\\p{L})|(?<![\\d.,])(\\d{1,4})\\s?[x×](?!\\p{L})").matcher(low(s)); return m.find() ? Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2)) : 0; }
}
