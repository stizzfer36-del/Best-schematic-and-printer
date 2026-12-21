package blueprint.mod.core;

import static blueprint.mod.core.Check.*;

import java.nio.file.*;
import java.util.List;

/** A log that has grown too long keeps its newest whole lines. */
public final class DiskTest {
	public static void main(String[] x) throws Exception {
		Path f = Files.createTempFile("disk", ".jsonl");
		StringBuilder b = new StringBuilder(); for (int i = 0; i < 20_000; i++) b.append("{\"n\":").append(i).append("}\n");
		Files.writeString(f, b);
		that(!Disk.trim(f, 1 << 20, 1 << 19), "short enough: untouched"); same((long) b.length(), Files.size(f), "nothing lost");
		that(Disk.trim(f, 100_000, 50_000), "cut");
		List<String> l = Files.readAllLines(f); that(Files.size(f) <= 50_000 && Files.size(f) > 49_900, "about what was asked: " + Files.size(f));
		same("{\"n\":19999}", l.getLast(), "the newest line is there");
		int first = Integer.parseInt(l.getFirst().replaceAll("\\D", "")); same(20_000 - first, l.size(), "whole lines without a hole"); same(l.size(), Disk.lines(f).size(), "all can be read");
		Files.writeString(f, "x".repeat(200_000)); that(Disk.trim(f, 100_000, 50_000), "one endless line"); same(0L, Files.size(f), "no whole line in it");
		that(!Disk.trim(f.resolveSibling("none.jsonl"), 1, 1), "no such file"); Files.delete(f);
		done(DiskTest.class);
	}
}
