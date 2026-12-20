package blueprint.mod;

import java.nio.file.*;

/** The box: ticked by itself only in the player's own worlds. */
public final class PermissionCheck {
	private PermissionCheck() { }
	/** Leaves and comes back to the same place. */
	public static void again(Permission p) { p.arrive(p.here()); }
	public static boolean serversUnticked() {
		try {
			Path f = Files.createTempFile("permission", ".json"); Files.delete(f); Permission p = new Permission(f); boolean ok = true;
			for (var q : new Permission.Place[]{new Permission.Place("server:example.test", true), new Permission.Place("realm:x", false), new Permission.Place("lan:127.0.0.1", false)}) { p.arrive(q); ok &= !p.allowed(); }
			p.arrive(new Permission.Place("world:a", true)); ok &= p.allowed(); p.set(false); Permission q = new Permission(f); q.arrive(new Permission.Place("world:a", true)); ok &= !q.allowed(); Files.deleteIfExists(f); return ok;
		} catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
	}
}
