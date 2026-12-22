#!/bin/bash
# Exports the tenx tree to play/ and makes a natural throwaway world there (seed in SEED). Nothing here touches the real .minecraft.
T="$(cd "$(dirname "$0")" && pwd)"; D="$T/play"; mkdir -p "$D/runs"; tenx="$T/../tenx"
export GIT_INDEX_FILE="$T/idx.play"; git -C "$tenx" read-tree HEAD; git -C "$tenx" add -A 2>/dev/null; tree=$(git -C "$tenx" write-tree); rm -f "$GIT_INDEX_FILE"; unset GIT_INDEX_FILE; echo "tree $tree"
git -C "$tenx" archive "$tree" java-mod runner fixtures logs env.sh | tar x -C "$D"; cd "$D" || exit 1
G=java-mod/src/gametest/java/blueprint
sed -i 's/s\.setSeed(env("BP_WORLD_SEED","821"));/s.setSeed(env("BP_WORLD_SEED","821")); s.setAllowCommands(true); s.setName("Blueprint test");/' $G/test/ModTest.java; grep -c 'setAllowCommands' $G/test/ModTest.java
cat > $G/mod/WildFarm.java <<'EOJ'
package blueprint.mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
/** Only in this copy: makes the natural world for the window Levi plays in. */
public record WildFarm(ClientGameTestContext ctx, TestSingleplayerContext w, GatherCheck.Check check) {
	public void run() {
		for (int i = 0; i < 60; i++) ctx.waitTick();
		ctx.runOnClient(c -> { var s = c.player.blockPosition(); System.out.println("BPCHECK world at " + s + " biome " + c.level.getBiome(s).unwrapKey()); });
		check.is("world_made", true, "");
	}
}
EOJ
. ./env.sh; export BP_SLOTS="$(cygpath -w "$T/../cloud09-tests/slots")" BP_SPEED=1 JAVA_TOOL_OPTIONS="-Xmx1500m" BP_WORLD_SEED="${SEED:-821}"
node runner/backends/local.mjs run --edition java --backend client --test wildfarm --fixture fixtures/tiny.nbt --minutes 8 > made.json 2> made.err; tail -c 400 made.err; L=$(ls -td runs/*/|head -1); grep -hE "BPCHECK|error:" "$L/client.log" | cut -c1-260; ls java-mod/build/run/clientGameTest/saves
