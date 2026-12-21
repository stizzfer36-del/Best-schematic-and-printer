package blueprint.mod;

import blueprint.mod.api.MeApi;
import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.*;
import net.minecraft.world.entity.EquipmentSlot;

final class ApiMe implements MeApi {
	private final ApiContext c;
	ApiMe(ApiContext c) { this.c = c; }

	@Override public boolean present() { c.check(); return c.mc.player != null && c.mc.level != null; }
	@Override public Position feet() { c.player(); return ApiKit.pos(c.feet()); }
	@Override public Point at() { return ApiKit.point(c.player().position()); }
	@Override public Point velocity() { return ApiKit.point(c.player().getDeltaMovement()); }
	@Override public double yaw() { return net.minecraft.util.Mth.wrapDegrees(c.player().getYRot()); }
	@Override public double pitch() { return c.player().getXRot(); }
	@Override public double health() { return c.player().getHealth(); }
	@Override public double maxHealth() { return c.player().getMaxHealth(); }
	@Override public double absorption() { return c.player().getAbsorptionAmount(); }
	@Override public int hunger() { return c.player().getFoodData().getFoodLevel(); }
	@Override public double saturation() { return c.player().getFoodData().getSaturationLevel(); }
	@Override public int air() { return c.player().getAirSupply(); }
	@Override public int armour() { return c.player().getArmorValue(); }
	@Override public List<ItemView> worn() {
		var p = c.player();
		List<ItemView> l = new ArrayList<>();
		for (EquipmentSlot s : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
			ItemView v = ApiKit.view(-1, p.getItemBySlot(s));
			if (v != null) l.add(v);
		}
		return List.copyOf(l);
	}
	@Override public List<EffectView> effects() {
		List<EffectView> l = new ArrayList<>();
		for (var e : c.player().getActiveEffects()) l.add(new EffectView(e.getEffect().getRegisteredName(), e.getAmplifier() + 1, e.isInfiniteDuration() ? -1 : e.getDuration() / 20.0));
		return List.copyOf(l);
	}
	@Override public int xpLevel() { return c.player().experienceLevel; }
	@Override public double fallDistance() { return c.player().fallDistance; }
	@Override public boolean onGround() { return c.player().onGround(); }
	@Override public boolean falling() { var p = c.player(); return !p.onGround() && !p.isInWater() && !p.onClimbable() && p.getDeltaMovement().y < 0; }
	@Override public boolean inWater() { return c.player().isInWater(); }
	@Override public boolean inLava() { return c.player().isInLava(); }
	@Override public boolean burning() { return c.player().isOnFire(); }
	@Override public boolean crouching() { return c.player().isCrouching(); }
	@Override public boolean sprinting() { return c.player().isSprinting(); }
	@Override public boolean dead() { return !c.player().isAlive(); }
	@Override public ItemView held() { var p = c.player(); return ApiKit.view(p.getInventory().getSelectedSlot(), p.getMainHandItem()); }
	@Override public ItemView offhand() { return ApiKit.view(-1, c.player().getOffhandItem()); }
	@Override public double reach() { return c.player().blockInteractionRange(); }
	@Override public double attackCharge() { return c.player().getAttackStrengthScale(.5F); }
	@Override public String gameMode() { var p = c.player(); return p.isSpectator() ? "spectator" : p.isCreative() ? "creative" : "survival"; }
	@Override public DangerView danger() { c.check(); return new DangerView(BlueprintMod.printer.danger(), BlueprintMod.printer.dangerWhy()); }
}
