package blueprint.mod.api;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.Function;

/** Stands in for one part of the mod: every method is written down and gives what was set for it, else nothing: 0, false, null, an empty list. */
final class Fake {
	final List<String> calls;
	private final String name;
	private final Map<String, Function<Object[], Object>> answers = new HashMap<>();
	Fake(String name, List<String> calls) { this.name = name; this.calls = calls; }
	Fake with(String method, Object value) { return on(method, x -> value); }
	Fake on(String method, Function<Object[], Object> answer) { answers.put(method, answer); return this; }
	<T> T as(Class<T> type) {
		for (String m : answers.keySet()) if (Arrays.stream(type.getMethods()).noneMatch(q -> q.getName().equals(m))) throw new IllegalArgumentException(type.getSimpleName() + " has no " + m);
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, x) -> {
			if (m.getDeclaringClass() == Object.class) return m.getName().equals("equals") ? p == x[0] : m.getName().equals("hashCode") ? (Object) System.identityHashCode(p) : name;
			calls.add(name + "." + m.getName());
			var f = answers.get(m.getName());
			return f != null ? f.apply(x == null ? new Object[0] : x) : nothing(m.getReturnType());
		}));
	}
	private static Object nothing(Class<?> c) {
		if (c == boolean.class) return false;
		if (c == int.class) return 0;
		if (c == long.class) return 0L;
		if (c == double.class) return 0.0;
		if (c == float.class) return 0f;
		return c == String.class ? "" : c == List.class ? List.of() : c == Map.class ? Map.of() : c == Set.class ? Set.of() : null;
	}
}
