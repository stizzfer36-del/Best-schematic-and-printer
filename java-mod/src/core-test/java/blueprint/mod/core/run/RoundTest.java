package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import java.util.*;

public class RoundTest {
	public static void main(String[] a) {
		same(0, Round.first(List.of(new double[]{3, 0, 0}), new double[]{3}), "one place");
		// one step to the left, the rest to the right: first the lonely one, then never back again
		same(0, Round.first(List.of(new double[]{-2, 0, 0}, new double[]{1, 0, 0}, new double[]{4, 0, 0}, new double[]{9, 0, 0}), new double[]{2, 1, 4, 9}), "the lonely one first, although another one is nearer");
		same(1, Round.first(List.of(new double[]{-20, 0, 0}, new double[]{1, 0, 0}, new double[]{4, 0, 0}), new double[]{20, 1, 4}), "a far one last");
		Random r = new Random(1);
		for (int n = 0; n < 300; n++) {
			int k = 2 + r.nextInt(5); List<double[]> l = new ArrayList<>(); double[] from = new double[k];
			for (int i = 0; i < k; i++) { l.add(new double[]{r.nextInt(20) - 10, r.nextInt(3), r.nextInt(20) - 10}); from[i] = Round.apart(new double[]{0, 0, 0}, l.get(i)); }
			int f = Round.first(l, from); double[] by = new double[k]; Arrays.fill(by, 1e9); all(l, from, new ArrayList<>(), 0, by);
			near(Arrays.stream(by).min().orElseThrow(), by[f], 1e-6, "as short as the best of all orders");
		}
	}
	private static void all(List<double[]> l, double[] from, List<Integer> way, double sum, double[] by) {
		if (way.size() == l.size()) { by[way.getFirst()] = Math.min(by[way.getFirst()], sum); return; }
		for (int i = 0; i < l.size(); i++) if (!way.contains(i)) { double d = way.isEmpty() ? from[i] : Round.apart(l.get(way.getLast()), l.get(i)); way.add(i); all(l, from, way, sum + d, by); way.removeLast(); }
	}
}
