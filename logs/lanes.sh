#!/bin/bash
# usage: logs/lanes.sh <commit> "name|VAR=x VAR='a b'" ...   fight tests side by side, every lane in its own copy under runs/lanes/<commit>/<name>. Hidden, speed 10; the guard decides how many run at once.
G="$(cd "$(dirname "$0")/.." && pwd)"; C=$(git -C "$G" rev-parse --short "$1"); shift; OUT="$G/runs/lanes/$C"; mkdir -p "$OUT"
lane() { local n=$1 e=$2 d="$OUT/$1"; mkdir -p "$d/runs"; [ -f "$d/env.sh" ] || git -C "$G" archive "$C" java-mod runner fixtures logs env.sh | tar x -C "$d"
 printf '#!/bin/bash\ncd "%s"; . ./env.sh; export BP_SPEED=10 BP_LIST=fight %s\nexec node runner/backends/local.mjs run --edition java --backend client --test round --fixture fixtures/tiny.nbt --minutes 30\n' "$d" "$e" > "$d/go.sh"
 bash "$d/go.sh" > "$d/out.json" 2> "$d/err.txt"; local L=$(ls -td "$d"/runs/*/ | head -1); { echo "== $n $(basename "$L") $(grep -o '"status": *"[a-z-]*"' "$L/run.json")"; grep -h 'BPCHECK\|BPREPLAY' "$L/client.log" | sed 's/.*BPCHECK//; s/.*BPREPLAY/ REPLAY/' | cut -c1-${W:-420}; grep -E 'error:|Printer failed|AssertionError' -A3 "$L/client.log" | cut -c1-250 | head -12; } | tee "$d/summary.txt"; }
for l in "$@"; do lane "${l%%|*}" "${l#*|}" & sleep 2; done; wait; echo "== all $C"
