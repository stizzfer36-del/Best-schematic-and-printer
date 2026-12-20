package blueprint.mod;

import blueprint.mod.Combat.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.*;
import net.minecraft.world.entity.monster.cubemob.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;

/** The danger meter with every kind of mob the game has, made from the game's own classes without a client: alone, in pairs and mixed, with every weapon and technique, near and far, weak and strong. Nothing may throw, and every number has to make sense. */
final class DangerOff {
	private static int played, wrong; private static final List<String> faults = new ArrayList<>();
	public static void main(String[] a) throws Exception {
		Rig.boot(); Rig r = new Rig(); r.mc.level.getLevelData().setDifficulty(Difficulty.HARD); Rig.put(r.mc.player.connection, net.minecraft.client.multiplayer.ClientPacketListener.class, "scoreboard", new net.minecraft.world.scores.Scoreboard()); var me = r.mc.player; r.place(.5, 64, .5); Danger.Learned known = new Danger.Learned(null); int hostile = 0, calm = 0, harmless = 0, kinds = 0; List<Danger.Foe> all = new ArrayList<>(); List<String> none = new ArrayList<>(), foes = new ArrayList<>();
		me.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD)); var bag = me.getInventory(); bag.setItem(1, new ItemStack(Items.BOW)); bag.setItem(2, new ItemStack(Items.ARROW, 32)); bag.setItem(3, new ItemStack(Items.CROSSBOW)); bag.setItem(4, new ItemStack(Items.IRON_AXE)); bag.setItem(20, new ItemStack(Items.MACE));
		for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
			if (type == EntityTypes.PLAYER) continue; Entity e; try { e = type.create(r.level, EntitySpawnReason.COMMAND); } catch (RuntimeException x) { none.add(BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath() + " (" + x + ")"); continue; } if (!(e instanceof LivingEntity l)) continue; kinds++; String name = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
			for (int big : e instanceof Slime ? new int[]{1, 2, 4} : new int[]{0}) for (Item held : new Item[]{Items.AIR, Items.BOW, Items.CROSSBOW, Items.TRIDENT, Items.NETHERITE_AXE}) for (double away : new double[]{0, .4, 2.2, 5, 15, 24}) {
				if (e instanceof Slime s) s.setSize(big, true); e.setPos(.5 + away, 64, .5); l.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(held)); if (held == Items.AIR && away == 5) { Combat.Side side = Combat.side(me, l, false); if (side == Combat.Side.FOE) { hostile++; foes.add(name); } else if (side == Combat.Side.CALM) calm++; else harmless++; if (side == Combat.Side.FOE && !(e instanceof Enemy)) fault(name + " is not an enemy, but would be fought"); if (e instanceof Enemy && side == Combat.Side.LEAVE) System.out.println("left alone although an enemy: " + name); }
				try { Combat.Foe f = Combat.foe(me, l); Danger.Foe n = Fight.numbers(me, known, f, 1); for (double v : new double[]{n.away(), n.health(), n.damage(), n.pace(), n.shot(), n.range(), n.blast(), n.melee(), n.aim()}) if (!(v >= 0 && v < 5000)) fault(name + " has a number that makes no sense: " + n); if (away == 5 || held == Items.AIR) { play(me, List.of(n), List.of(l)); play(me, List.of(n, n), List.of(l, l)); } if (away == 5 && held == Items.AIR) all.add(n); }
				catch (RuntimeException x) { fault(name + " holding " + held + " at " + away + ": " + x + " at " + x.getStackTrace()[0]); }
			}
		}
		LivingEntity zombie = (LivingEntity) EntityTypes.ZOMBIE.create(r.level, EntitySpawnReason.COMMAND); Random d = new Random(5); for (int i = 0; i < 400; i++) { List<Danger.Foe> l = new ArrayList<>(); List<LivingEntity> who = new ArrayList<>(); for (int k = 1 + d.nextInt(9); k > 0; k--) { l.add(all.get(d.nextInt(all.size()))); who.add(zombie); } try { play(me, l, who); } catch (RuntimeException x) { fault("mixed " + l.stream().map(Danger.Foe::name).toList() + ": " + x + " at " + x.getStackTrace()[0]); } }
		play(me, List.of(), List.of());
		if (hostile < 25) fault("only " + hostile + " kinds count as hostile"); System.out.println(kinds + " kinds of mobs: " + hostile + " fought, " + calm + " only once they start it, " + harmless + " never; not made here: " + none); System.out.println("fought: " + foes); System.out.println(played + " situations played"); faults.stream().limit(30).forEach(f -> System.out.println("FAULT " + f)); System.out.println(wrong == 0 ? "PASS" : "FAIL " + wrong);
	}
	private static void fault(String s) { wrong++; if (!faults.contains(s)) faults.add(s); }
	private static void play(net.minecraft.client.player.LocalPlayer me, List<Danger.Foe> foes, List<LivingEntity> who) {
		List<Danger.Arm> arms = new ArrayList<>(); List<Weapon> all = Combat.weapons(me); Weapon bow = all.stream().filter(Weapon::shoots).findFirst().orElseThrow(); int n = foes.size();
		for (Weapon w : all) if (!w.shoots()) for (Way way : Way.values()) { double[] hit = new double[n], side = way == Way.SWEEP ? new double[n] : null, shot = way == Way.BOW ? new double[n] : null; for (int i = 0; i < n; i++) { hit[i] = Math.max(.01, Combat.blow(me, w, who.get(i), way == Way.CRIT)); if (side != null) side[i] = Combat.sweep(me, w, who.get(i)); if (shot != null) shot[i] = Combat.blow(me, bow, who.get(i), false); } arms.add(new Danger.Arm(way.name().toLowerCase(Locale.ROOT), w.name(), w.delay(), way == Way.TOWER ? 45 : 2, hit, side, shot, shot == null ? 0 : bow.delay())); }
		for (double hp : new double[]{1, 20}) { var s = new Danger.Scene(hp, 20, hp == 1, hp == 20, .216, .28, hp == 1 ? 0 : 6, .5, hp == 1 ? 40 : 3, hp == 1 ? 1 : 0, 5, 8, 34, 24, false, true, foes, arms); for (int k = 0; k < arms.size() + 2; k++) for (Danger.Choice c : Danger.Choice.values()) { var res = Danger.play(s, k < arms.size() ? arms.get(k) : null, c, 6, k * 31 + n); played++; if (res.danger() < 0 || res.danger() > 100 || !(res.least() <= res.most()) || !(res.mean() >= 0) || !(res.seconds() >= 0)) fault("a result that makes no sense: " + res); } }
	}
}
