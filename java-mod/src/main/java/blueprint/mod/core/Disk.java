package blueprint.mod.core;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

/** Small files that survive a crash: a whole file is written beside the old one and then takes its place; a log only ever grows by whole lines. */
public final class Disk {
	public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeSpecialFloatingPointValues().create();
	private Disk() {}
	public static void write(Path file, String text) throws IOException {
		Files.createDirectories(file.toAbsolutePath().getParent()); Path t = file.resolveSibling(file.getFileName() + ".tmp"); Files.writeString(t, text);
		try { Files.move(t, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); } catch (AtomicMoveNotSupportedException e) { Files.move(t, file, StandardCopyOption.REPLACE_EXISTING); }
	}
	/** Null when there is no such file or it cannot be read as this; a broken file is kept beside as ".broken". */
	public static <T> T read(Path file, Class<T> as) {
		if (!Files.exists(file)) return null;
		try { return GSON.fromJson(Files.readString(file), as); }
		catch (IOException | JsonParseException e) { try { Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING); } catch (IOException ignored) { } return null; }
	}
	public static void append(Path file, JsonObject line) throws IOException {
		Files.createDirectories(file.toAbsolutePath().getParent()); boolean cut = false; // a line cut off by a crash must not swallow this one
		if (Files.exists(file) && Files.size(file) > 0) try (var r = new java.io.RandomAccessFile(file.toFile(), "r")) { r.seek(r.length() - 1); cut = r.read() != '\n'; }
		Files.writeString(file, (cut ? "\n" : "") + line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	}
	/** Every whole line; a line cut off by a crash is passed over. */
	public static List<JsonObject> lines(Path file) throws IOException {
		List<JsonObject> l = new ArrayList<>(); if (!Files.exists(file)) return l;
		for (String s : Files.readAllLines(file)) try { if (!s.isBlank()) l.add(JsonParser.parseString(s).getAsJsonObject()); } catch (RuntimeException e) { /* cut off */ }
		return l;
	}
}
