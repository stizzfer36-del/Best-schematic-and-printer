package blueprint.mod.core;

import java.io.IOException;
import java.nio.file.*;
import java.util.Objects;
import java.util.function.Function;

/** A book about places, one for each dimension of each world: the same three numbers are another place in the Nether. It is read when it is first asked for there. */
public final class PerDimension<T> {
	private final String name;
	private final Function<Path, T> load;
	private Path folder;
	private String dimension;
	private T value;
	/** name: of the file, without its ending. load gets null when nothing can be kept. */
	public PerDimension(String name, Function<Path, T> load) { this.name = name; this.load = load; }
	/** folder null: not in any world yet. dimension null: just between two of them, so the last book stays open. */
	public synchronized T in(Path folder, String dimension) {
		if (value != null && Objects.equals(folder, this.folder) && (dimension == null || dimension.equals(this.dimension))) return value;
		value = load.apply(folder == null || dimension == null ? null : file(folder, name, dimension));
		this.folder = folder;
		this.dimension = dimension;
		return value;
	}
	/** The file for this dimension. The one file that older versions had for all of them becomes the overworld's: there most of it was written. */
	static Path file(Path folder, String name, String dimension) {
		Path now = folder.resolve(name + "-" + dimension.replaceAll("[^A-Za-z0-9._-]", "_") + ".json"), was = folder.resolve(name + ".json");
		if (!dimension.equals("minecraft:overworld") || Files.exists(now) || !Files.exists(was)) return now;
		try { Files.move(was, now); } catch (IOException e) { return was; }
		return now;
	}
}
