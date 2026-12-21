package blueprint.mod;

import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.RunActions;
import blueprint.mod.api.RunControl;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.run.Events;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Time, events and the player's queue. */
final class ApiRun implements RunActions, RunControl {
	private final ApiContext c;
	/** Where the plugin's listeners are kept, so that they go when it stops. */
	private final List<Listener> ears;
	/** The plugin set the queue going: it pauses with the plugin. */
	private final Runnable queueStarted;
	ApiRun(ApiContext c, List<Listener> ears, Runnable queueStarted) { this.c = c; this.ears = ears; this.queueStarted = queueStarted; }

	// ---- events ----
	@Override public long tick() { return Mind.now(); }
	@Override public List<EventView> recent(int most) { c.check(); return recentEvents(ApiKit.in(most, 1, 512, "most")); }
	static List<EventView> recentEvents(int most) {
		var l = Mind.events.since(Long.MIN_VALUE);
		return l.subList(Math.max(0, l.size() - most), l.size()).stream().map(ApiKit::view).toList();
	}
	@Override public String doing() { c.check(); String s = BlueprintMod.printer.doing; return s == null ? "" : s; }
	@Override public Listener on(Set<String> types, Consumer<EventView> to) {
		c.check();
		if (to == null) throw new IllegalArgumentException("a listener is missing");
		ApiKit.in(ears.size(), 0, 63, "the number of listeners so far");
		String no = c.stopped();
		if (no != null) throw new IllegalStateException(no);
		Events.Handle[] h = {null};
		Listener me = new Listener() { @Override public void off() { h[0].off(); ears.remove(this); } };
		h[0] = Mind.events.on(ApiKit.types(types), e -> { // what a job fires comes on its own thread: that waits for the next tick
			if (c.mc.isSameThread()) tell(me, to, ApiKit.view(e)); else synchronized (post) { post.add(() -> { if (ears.contains(me)) tell(me, to, ApiKit.view(e)); }); }
		});
		ears.add(me);
		return me;
	}
	private final List<Runnable> post = new ArrayList<>();
	private void tell(Listener me, Consumer<EventView> to, EventView e) {
		try { to.accept(e); }
		catch (RuntimeException x) { me.off(); BlueprintMod.LOG.warn("{}: a listener failed at {} and is taken off", c.owner(), e.type(), x); }
	}
	/** Once a tick, on the game's thread. */
	void deliver() {
		List<Runnable> now;
		synchronized (post) { if (post.isEmpty()) return; now = List.copyOf(post); post.clear(); }
		now.forEach(Runnable::run);
	}
	@Override public EventView waitFor(Set<String> types, String what, int most) {
		Printer.Job j = c.act();
		ApiKit.in(most, 1, 24000, "ticks");
		String only = what == null ? "" : what.trim().toLowerCase(Locale.ROOT);
		Events.Event[] got = {null};
		Events.Handle h = Mind.events.once(ApiKit.types(types), e -> only.isEmpty() || e.what().toLowerCase(Locale.ROOT).equals(only) || e.what().equalsIgnoreCase("minecraft:" + only), e -> got[0] = e);
		try { j.until(() -> got[0] != null, most); } finally { h.off(); }
		return got[0] == null ? null : ApiKit.view(got[0]);
	}

	// ---- time ----
	@Override public long age() { return c.act().age; }
	@Override public void ticks(int n) { c.act().ticks(ApiKit.in(n, 1, 24000, "ticks")); }
	@Override public boolean until(BooleanSupplier done, int most) { return c.act().until(done, ApiKit.in(most, 1, 24000, "ticks")); }
	@Override public void breathe() { c.act().breathe(); }

	// ---- the queue ----
	/** The entry at work: a project's jobs go their own way, so it need not be the first. -1: none. */
	private static int at() {
		var a = Tasks.active;
		if (a != null) for (int i = 0; i < Tasks.queue.size(); i++) if (Tasks.queue.get(i).project == a.project) return i;
		return -1;
	}
	private static TaskView view(int i) {
		Tasks.Task t = Tasks.queue.get(i);
		return new TaskView(i, t.kind.name().toLowerCase(Locale.ROOT), t.item == null ? "" : ApiKit.id(t.item), t.amount, t.priority, t.reps, t.label(), i == at());
	}
	static List<TaskView> queue() { List<TaskView> l = new ArrayList<>(); for (int i = 0; i < Tasks.queue.size(); i++) l.add(view(i)); return List.copyOf(l); }
	@Override public List<TaskView> tasks() { c.check(); return queue(); }
	@Override public TaskView currentTask() { c.check(); return Tasks.queue.isEmpty() || Tasks.active == null && !Tasks.running ? null : view(Math.max(0, at())); }
	@Override public TaskView nextTask() { c.check(); int i = Tasks.active == null && !Tasks.running || at() > 0 ? 0 : 1; return i < Tasks.queue.size() ? view(i) : null; }
	private String busy() { String no = c.stopped(); return no != null ? no : Tasks.running || Tasks.active != null ? "the queue is running" : null; }
	@Override public Result addTask(String kind, String item, int amount, int priority, int repeats, Position chest) {
		c.player();
		ApiKit.in(Tasks.queue.size(), 0, 99, "the number of tasks so far");
		ApiKit.in(priority, 0, 2, "priority");
		String no = c.stopped();
		if (no != null) return ApiKit.no(no);
		try {
			Tasks.Kind k = Tasks.Kind.valueOf(String.valueOf(kind).trim().toUpperCase(Locale.ROOT));
			if (Tasks.running && priority > 0) return ApiKit.no("the queue is running: only tasks of priority 0 go behind the others now");
			var at = chest == null ? null : Supply.marked(c.mc, BlueprintMod.printer.supplies, ApiKit.at(chest));
			if (chest != null && at == null) return ApiKit.no("no marked supply chest there");
			String id = item == null ? "" : item.trim();
			Tasks.Task t = new Tasks.Task(k, k == Tasks.Kind.MINE ? id.replace("minecraft:", "") : id, amount, priority, repeats, at);
			Tasks.add(t);
			return ApiKit.ok(Tasks.queue.indexOf(t), "");
		} catch (IllegalArgumentException e) { return ApiKit.no(e.getMessage()); }
	}
	@Override public Result removeTask(int number) {
		c.check();
		String no = busy();
		if (no != null) return ApiKit.no(no);
		if (number < 0 || number >= Tasks.queue.size()) return ApiKit.no("no task of that number");
		Tasks.queue.remove(number);
		Projects.changed();
		return ApiKit.ok(1, "");
	}
	@Override public Result setPriority(int number, int priority) {
		c.check();
		ApiKit.in(priority, 0, 2, "priority");
		String no = busy();
		if (no != null) return ApiKit.no(no);
		if (number < 0 || number >= Tasks.queue.size()) return ApiKit.no("no task of that number");
		Tasks.Task t = Tasks.queue.remove(number);
		t.priority = priority;
		Tasks.add(t);
		return ApiKit.ok(Tasks.queue.indexOf(t), "");
	}
	@Override public Result startTasks() {
		c.player();
		String no = c.stopped();
		if (no != null) return ApiKit.no(no);
		if (MarketActions.busy()) return ApiKit.no("a trade is running");
		if (Tasks.queue.isEmpty()) return ApiKit.no("the queue is empty");
		Tasks.go();
		queueStarted.run();
		return ApiKit.ok(Tasks.queue.size(), "");
	}
	@Override public void pauseTasks() {
		c.check();
		if (c.j != null) { Tasks.running = Tasks.waiting = false; return; } // it cannot be at work during an errand, and pause() would end this one
		Tasks.pause();
	}
	@Override public PlanView plan() { c.check(); return Directing.view(c.mc); }
	@Override public boolean retriesAfterDeath() { c.check(); return Tasks.recover; }
	@Override public void retryAfterDeath(boolean on) { if (c.stopped() == null) Tasks.recover = on; }
}
