# Blueprint mod

A Fabric client mod for Minecraft: blueprints as a ghost, and a Printer that gathers, supplies and builds them.

## Build

Needs JDK 25 and the internet (Fabric, Mojang and Gradle hosts) the first time.

    cd java-mod
    ./gradlew build                 # Windows: gradlew.bat build
    ./gradlew build -Pmc=26.3       # another game version, see java-mod/versions

The jar is in `java-mod/build/libs`. It needs Fabric Loader and Fabric API.

## Checks

    GSON=<gson jar> logs/core.sh    # the code that does not need the game, about a minute
    GSON=<gson jar> logs/shop.sh    # the shop against practice shops
    cd java-mod && ./gradlew runClientGameTest   # in the game itself, opens a client

The other scripts in `logs`, `bench` and `runner` expect the tools folder of the workshop PC. `BP_MAIN` names it, see `env.sh`.

What changed: `CHANGES.md`. What was proven and how: `PROOF-LEDGER.md`.
