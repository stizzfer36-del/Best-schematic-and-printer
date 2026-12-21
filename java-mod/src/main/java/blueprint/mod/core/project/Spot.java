package blueprint.mod.core.project;

import java.util.*;

/** Where a blueprint file stands: enough to show and build it again after a restart. */
public final class Spot {
	/** Relative to the blueprints folder when it lies in there, otherwise the whole path. */
	public String file = "", name = "";
	/** "x y z". */
	public String origin = "";
	public String rotation = "NONE", mirror = "NONE", layers = "ALL";
	public int layer;
	/** The two points of the part to build, or empty. */
	public String partA = "", partB = "";
	public List<Integer> hidden = new ArrayList<>();
	/** The same blueprint at the same place, turned the same way. */
	public String key() { return file + "@" + origin + "/" + rotation + "/" + mirror + (partA.isEmpty() ? "" : "/" + partA + "-" + partB) + ("ALL".equals(layers) ? "" : "/" + layers + layer); }
	void mend() {
		if (file == null) file = "";
		if (name == null) name = "";
		if (origin == null) origin = "";
		if (rotation == null) rotation = "NONE";
		if (mirror == null) mirror = "NONE";
		if (layers == null) layers = "ALL";
		if (partA == null) partA = "";
		if (partB == null) partB = "";
		if (hidden == null) hidden = new ArrayList<>();
	}
	@Override public String toString() { return name.isEmpty() ? file : name; }
}
