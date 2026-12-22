package blueprint.mod;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelResource;

/** "I've confirmed Printer is allowed here", per destination. Ticked by itself in the player's own single-player worlds, where nobody else makes the rules; unticked on every server, Realm and LAN world. Start is separate and never remembered. */
public final class Permission {
	/** remembered=false: the address does not reliably identify the place, so the tick lasts for this visit only. */
	public record Place(String id, boolean remembered) {}
	private final Path file; private final Set<String> allowed = new TreeSet<>(), met = new TreeSet<>(); private final Map<String, JsonObject> work = new TreeMap<>();
	private Place here; private String dimension = ""; private final Set<String> visit = new HashSet<>();

	Permission(Path file) {
		this.file = file;
		try {
			if (Files.exists(file)) {
				JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
				for (JsonElement e : o.getAsJsonArray("allowed")) allowed.add(e.getAsString());
				if (o.has("met")) for (JsonElement e : o.getAsJsonArray("met")) met.add(e.getAsString());
				for (var e : o.getAsJsonObject("work").entrySet()) work.put(e.getKey(), e.getValue().getAsJsonObject());
			}
		} catch (Exception e) { allowed.clear(); BlueprintMod.LOG.warn("Could not read {}: nothing is allowed until ticked again", file, e); }
	}

	static Place locate(Minecraft mc) {
		if (mc.level == null) return null;
		if (mc.getSingleplayerServer() != null) return new Place("world:" + mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName(), true);
		var s = mc.getCurrentServer(); if (s == null || s.ip == null || s.ip.isBlank()) return null;
		String ip = s.ip.trim().toLowerCase(Locale.ROOT); if (ip.endsWith(":25565")) ip = ip.substring(0, ip.length() - 6); if (ip.endsWith(".")) ip = ip.substring(0, ip.length() - 1);
		return s.isRealm() ? new Place("realm:" + s.name, false) : s.isLan() ? new Place("lan:" + ip, false) : new Place("server:" + ip, true);
	}

	/** A world of his own is ticked on the first visit; when he takes the tick away it stays away. */
	void arrive(Place p) { var l = Minecraft.getInstance().level; dimension = l == null ? "" : l.dimension().identifier().toString(); here = p; visit.clear(); if (p != null && p.remembered && p.id.startsWith("world:") && met.add(p.id)) { allowed.add(p.id); save(); } }
	public Place here() { return here; }
	public boolean allowed() { return here != null && (visit.contains(here.id) || here.remembered && allowed.contains(here.id)); }
	public void set(boolean yes) {
		if (here == null) return;
		if (yes) { if (here.remembered) allowed.add(here.id); else visit.add(here.id); } else { allowed.remove(here.id); visit.remove(here.id); }
		save();
	}
	/** The unfinished work is kept for each dimension: the same three numbers are another place in the Nether. What older versions kept for all of them is the overworld's. */
	private String spot() { return here.id + "|" + dimension; }
	private boolean overworld() { return dimension.equals("minecraft:overworld"); }
	JsonObject work() { if (here == null) return null; JsonObject o = work.get(spot()); return o != null || !overworld() ? o : work.get(here.id); }
	void work(JsonObject o) { if (here == null) return; if (o == null) work.remove(spot()); else work.put(spot(), o); if (overworld()) work.remove(here.id); save(); }

	private void save() {
		JsonObject o = new JsonObject(); JsonArray a = new JsonArray(); allowed.forEach(a::add); o.add("allowed", a); JsonArray m = new JsonArray(); met.forEach(m::add); o.add("met", m); JsonObject w = new JsonObject(); work.forEach(w::add); o.add("work", w);
		try { Files.createDirectories(file.getParent()); Path t = file.resolveSibling(file.getFileName() + ".tmp"); Files.writeString(t, new GsonBuilder().setPrettyPrinting().create().toJson(o)); Files.move(t, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
		catch (java.io.IOException e) { BlueprintMod.LOG.error("Could not save {}", file, e); }
	}
}
