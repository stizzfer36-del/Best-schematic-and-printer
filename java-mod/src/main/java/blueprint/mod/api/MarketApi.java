package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;

/** Buying from inside an errand. Everything else that costs money is started from outside one: WorkflowHost.trade(). */
public interface MarketApi extends MarketReads {
	/** What the loaded blueprint lacks of this item, within the player's limit for this build and only when buying while building is switched on. */
	Result buyForBuild(String item);
}
