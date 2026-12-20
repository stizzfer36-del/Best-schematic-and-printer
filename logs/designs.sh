#!/bin/bash
# usage: logs/designs.sh [fixtures/skills.json] [name,name,...]
# Puts a finished copy of each skill fixture into the game's own test server, starts it, measures. No window, no port, no download, no EULA file, no client slot. About half a minute.
# The list: [{ "name", "feed": [command | ticks | check], "watch": [...] }] next to skill-<name>-expected.tsv; see fixtures/make-skills.mjs. "run": false = never run (dupers).
cd "$(dirname "$0")/.."; . ./env.sh; L="$PWD/${1:-fixtures/skills.json}"; [ -s java-mod/build/split/cp.arg ] || bash logs/split.sh fixtures/tiny.nbt > /dev/null
mkdir -p java-mod/build/designs; cd java-mod/build/designs; rm -rf world; java -Xmx1200m "@../split/cp.arg" blueprint.test.SkillServer "$(cygpath -m "$L")" "${2:-}" > out.txt 2>&1; R=$?
grep -o 'DESIGN .*' out.txt | cut -c8-; [ $R -eq 0 ] || grep -E 'Exception|Error|^\s+at (blueprint|net)' out.txt | head -20; exit $R
