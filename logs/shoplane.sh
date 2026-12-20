#!/bin/bash
# usage: logs/shoplane.sh <name> "<BP_LIST>"   one lane: the last commit in a copy of its own (snap-lanes/<name>), the shop test there, hidden, 854x480, speed 10, first in line
H="$(cd "$(dirname "$0")/.." && pwd)"; N=$1; D="$H/snap-lanes/$N"; C=$(git -C "$H" rev-parse --short HEAD); mkdir -p "$D/runs"
[ "$(cat "$D/commit" 2>/dev/null)" = "$C" ] || { rm -rf "$D/java-mod/src"; git -C "$H" archive HEAD java-mod runner fixtures logs env.sh | tar x -C "$D"; echo $C > "$D/commit"; }
printf "import {pathToFileURL} from 'node:url';\nprocess.argv[1]=process.cwd()+'/runner/backends/local.mjs';await import(pathToFileURL(process.argv[1]).href);\n" > "$D/lane-shop-$N.mjs"
printf '#!/bin/bash\ncd "%s"; . ./env.sh; export SHOP_TRACE=1 BP_LIST="%s"\nexec node lane-shop-%s.mjs run --edition java --backend client --test shop --fixture fixtures/tiny.nbt --speed 10 --minutes %s\n' "$D" "$2" "$N" "${M:-10}" > "$D/go.sh"
bash "$H/../first.sh" "lane-shop-$N" "$D/go.sh" > "$D/out.json" 2> "$D/err.txt"; R=$(ls -td "$D"/runs/*-shop-*/ | head -1); echo "== $N $C $R"
grep -hE 'BP(CHECK|INFO|TRACE)' "$R/client.log" | sed 's/.*\(BP[CIT]\)/\1/' | cut -c1-${W:-1100}; grep -E 'error:|Printer failed|^Caused|rror:' -A4 "$R/client.log" | cut -c1-300 | head -20
