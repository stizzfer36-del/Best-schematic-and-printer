package blueprint.mod.core.project;

import blueprint.mod.core.Cell;

/** What the chooser has to know about the game right now. */
public interface World {
	/** The real clock, in milliseconds. */
	long at();
	boolean dark();
	Cell feet();
	/** How many of it are in the bag and in the chests looked into, less what other projects hold. Null: for no project, only their share is left out. */
	int stock(Project p, String item);
	/** Are the crops in this area ripe? Null: too far away to see. */
	Boolean ripe(String area);
	/** The last balance read. NaN: never. */
	double balance();
}
