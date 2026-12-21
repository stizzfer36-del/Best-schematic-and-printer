package blueprint.mod;

import blueprint.mod.api.FarmApi;
import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.machine.*;
import java.util.List;
import net.minecraft.core.BlockPos;

/** Finished farms for plugins: Commission, asked in plain values. */
final class ApiFarm implements FarmApi {
	private final ApiContext c;
	ApiFarm(ApiContext c) { this.c = c; }

	private static FarmView view(Measured.Entry e) { return e == null ? null : new FarmView(e.farm, e.item, e.perHour, e.expected, e.verdict, e.text, e.at); }
	@Override public List<FarmView> measured() { c.check(); return Commission.book().all().stream().map(ApiFarm::view).toList(); }
	@Override public FarmView last() { c.check(); Placement p = BlueprintMod.placement; return p == null ? null : view(Commission.book().get(Commission.key(p))); }
	@Override public ScaleView scale(String item, double costOfOneMore, double hoursAway) {
		c.check();
		String id = item == null || item.isBlank() ? "" : ApiKit.id(ApiKit.item(item));
		if (!Double.isNaN(costOfOneMore)) ApiKit.in(costOfOneMore, 0, 1e15, "costOfOneMore");
		Scale.Answer a = Commission.scale(BlueprintMod.placement, id, costOfOneMore, ApiKit.in(hoursAway, 0, 8760, "hoursAway"));
		return new ScaleView(a.next().name(), Scale.more(a), a.text(), a.hoursUntilFull(), a.payback());
	}

	@Override public PaybackView payback(String item, double cost, double hoursAway) {
		c.check();
		String id = item == null || item.isBlank() ? "" : ApiKit.id(ApiKit.item(item));
		if (!Double.isNaN(cost)) ApiKit.in(cost, 0, 1e15, "cost");
		var r = Commission.payback(BlueprintMod.placement, id, cost, ApiKit.in(hoursAway, 0, 8760, "hoursAway"));
		return new PaybackView(r.known(), r.hours(), r.least(), r.most(), r.perHour(), r.text());
	}

	/** Null: go on. */
	private Result none(Printer.Job j) {
		if (BlueprintMod.placement == null) return ApiKit.no("no blueprint is loaded");
		if (j.home == null) j.home = j.feet();
		return null;
	}
	@Override public Result check() {
		Printer.Job j = c.act();
		Result no = none(j);
		if (no != null) return no;
		Farm.Verdict v = Commission.check(j, BlueprintMod.placement);
		return new Result(v.kind() == Farm.Kind.WORKS || v.kind() == Farm.Kind.SLOW, (int) Math.min(Integer.MAX_VALUE, Math.round(v.perHour())), v.text());
	}
	@Override public Result parts(int seconds) {
		Printer.Job j = c.act();
		ApiKit.in(seconds, 20, 900, "seconds");
		Result no = none(j);
		if (no != null) return no;
		var v = Commission.parts(j, BlueprintMod.placement, seconds);
		return new Result(v.ok() == Boolean.TRUE, 0, v.text());
	}
	@Override public Result trace(Position from, Position to) {
		Printer.Job j = c.act();
		BlockPos a = ApiKit.at(from), b = to == null ? null : ApiKit.at(to);
		if (j.home == null) j.home = j.feet();
		String s = Commission.trace(j, BlueprintMod.placement, a, b);
		return new Result(!s.startsWith("stuck: ") && !s.startsWith("cannot judge: "), 0, s);
	}
}
