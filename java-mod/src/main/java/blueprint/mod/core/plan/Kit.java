package blueprint.mod.core.plan;

import java.util.*;
import java.util.function.ToDoubleFunction;

/** All that one module of a farm needs, once for every module. Made from its blueprint and used for as many modules as wanted. */
public record Kit(String name, Map<String, Integer> parts) {
	public Kit { parts = Collections.unmodifiableMap(new TreeMap<>(parts)); }
	/** lasting: tools and buckets that serve every module; one set is enough. */
	public Map<String, Integer> bill(int modules, Set<String> lasting) {
		Map<String, Integer> m = new TreeMap<>();
		parts.forEach((i, n) -> { if (n > 0) m.put(i, lasting.contains(i) ? n : n * modules); });
		return m;
	}
	/** ready: modules that can be put together from what there is, crafting included. plan: for all the modules asked for. short: parts that have to be bought or gathered as they are. */
	public record Check(int ready, Kitchen.Plan plan) { public Map<String, Integer> missing() { return plan.raw(); } }

	public Check check(int modules, Set<String> lasting, Map<String, Integer> have, Map<String, Integer> free, Cookbook book, ToDoubleFunction<String> effort) {
		int lo = 0, hi = modules;
		Kitchen.Plan all = Kitchen.plan(bill(modules, lasting), have, free, book, effort);
		if (all.ready()) return new Check(modules, all);
		// more modules never need less, so the number is found by halving
		while (hi - lo > 1) {
			int mid = (lo + hi) / 2;
			if (Kitchen.plan(bill(mid, lasting), have, free, book, effort).ready()) lo = mid; else hi = mid;
		}
		return new Check(lo, all);
	}
}
