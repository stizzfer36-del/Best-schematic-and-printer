package blueprint.mod.core.machine.sim;

/** DaylightDetectorBlock: every 20 gt the sky light over it, less at dawn and dusk; turned round it gives 15 minus the light. */
final class DaylightDetector extends MachineBlock {
	DaylightDetector(String id) { super(id); }
	@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
	@Override public int weakPower(TickWorld w, Pos p, BlockState s, Dir side) { return S.num(s, "power", 0); }
	@Override public void use(TickWorld w, Pos p, BlockState s) { w.setBlock(p, S.with(s, "inverted", !S.bool(s, "inverted")), TickWorld.UPDATE_ALL); update(w, p); }
	@Override public void onPlace(TickWorld w, Pos p, BlockState s, BlockState old, boolean moved) { MachineWorld.of(w).track(p, s); }

	static void update(TickWorld w, Pos p) {
		MobWorld m = MobWorld.of(w); BlockState s = w.get(p);
		if (!m.dimension.hasSkyLight) return;
		int i = m.light.sky(p) - m.skyDarken();
		if (S.bool(s, "inverted")) i = 15 - i;
		else if (i > 0) { // DaylightDetectorBlock.updateSignalStrength: the sun's angle is drawn 20 % toward the top, then its cosine counts
			float f = m.timeOfDay() * (float) (Math.PI * 2), top = f < (float) Math.PI ? 0 : (float) (Math.PI * 2);
			f += (top - f) * .2f; i = Math.round(i * (float) Math.cos(f));
		}
		i = Math.max(0, Math.min(15, i));
		if (S.num(s, "power", 0) != i) { w.setBlock(p, S.with(s, "power", i), TickWorld.UPDATE_ALL); w.event(SimEvent.Type.COMPONENT_CHANGED, p, "daylight detector " + i); }
	}
}
