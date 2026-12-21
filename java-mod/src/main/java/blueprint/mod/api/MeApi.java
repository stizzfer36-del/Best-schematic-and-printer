package blueprint.mod.api;

import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;

/** The character itself. Reads only. */
public interface MeApi {
	/** level: 1 is the first. seconds: what is left, -1 for one without an end. */
	record EffectView(String id, int level, double seconds) {}
	/** meter: 0 to 100, how dangerous it is here now. 0 while no job runs. */
	record DangerView(int meter, String why) {}

	/** False while there is no world, for instance while one loads. Everything else here throws then. */
	boolean present();
	/** The block the feet are in. */
	Position feet();
	Point at();
	/** Blocks per tick. */
	Point velocity();
	/** 0 looks south, 90 west. */
	double yaw();
	/** -90 is straight up, 90 straight down. */
	double pitch();
	/** Points, 2 per heart; absorption is extra. */
	double health();
	double maxHealth();
	double absorption();
	/** 0 to 20. */
	int hunger();
	double saturation();
	/** Ticks of air; below 0 it drowns. */
	int air();
	/** Armour points. */
	int armour();
	/** What is worn: head, chest, legs, feet. An empty place is left out. */
	List<ItemView> worn();
	List<EffectView> effects();
	int xpLevel();
	double fallDistance();
	boolean onGround();
	boolean falling();
	boolean inWater();
	boolean inLava();
	boolean burning();
	boolean crouching();
	boolean sprinting();
	boolean dead();
	/** Null for an empty hand. */
	ItemView held();
	ItemView offhand();
	/** How far it can click on blocks. */
	double reach();
	/** 0 to 1: how far the next blow is charged. */
	double attackCharge();
	/** creative, spectator or survival (adventure counts as survival). */
	String gameMode();
	DangerView danger();
}
