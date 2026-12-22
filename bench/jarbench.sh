#!/bin/bash
# usage: bench.sh <dir> <name> [BP_LIST="pit trees"] [BP_SEEDS="1 2 3"] [TREE=<git tree>]
# Exports the tenx working tree (or TREE) to <dir>, runs the bench there in one hidden client, prints the BPBENCH lines.
set -o pipefail; T="$(cd "$(dirname "$0")" && pwd)"; D="$T/$1"; n=$2; shift 2; mkdir -p "$D/runs"; for a in "$@"; do export "$a"; done
G="git -C $T/../tenx"; tenx="$T/../tenx"
if [ -z "${TREE:-}" ]; then export GIT_INDEX_FILE="$T/idx.$$"; git -C "$tenx" read-tree HEAD; git -C "$tenx" add -A 2>/dev/null; tree=$(git -C "$tenx" write-tree); rm -f "$GIT_INDEX_FILE"; unset GIT_INDEX_FILE; else tree=$TREE; fi
rm -rf "$D/java-mod/src"; git -C "$tenx" archive "$tree" java-mod runner fixtures logs env.sh | tar x -C "$D"
cd "$D"; . ./env.sh; export BP_SLOTS="$(cygpath -w "$T/../cloud09-tests/slots")" BP_SPEED="${BP_SPEED:-10}" JAVA_TOOL_OPTIONS="-Xmx1500m ${XJ:-}"
node -e 'const fs=require("fs"),f="runner/backends/local.mjs";let t=fs.readFileSync(f,"utf8");const a="const c = JSON.parse(readFileSync(file, \"utf8\"))".replace(/\"/g,String.fromCharCode(39));if(!t.includes(a))throw "no place";const i=t.indexOf("mkdirSync(cwd, { recursive: true });",t.indexOf(a));t=t.slice(0,i)+"if (process.env.BP_JAR) { const was = c.classpath.length; c.classpath = [process.env.BP_JAR, ...c.classpath.filter(p => !/java-mod[\\/]build[\\/](classes[\\/]java|resources)[\\/]main$/.test(p))]; console.error(\"jar instead of \" + (was + 1 - c.classpath.length) + \" folders\"); } "+t.slice(i);fs.writeFileSync(f,t)' || exit 1
renice -n 10 $$ >/dev/null 2>&1
nice -n 10 node runner/backends/local.mjs run --edition java --backend client --test "${TEST:-bench}" --fixture fixtures/tiny.nbt --minutes "${MIN:-25}" ${PART:+--part $PART} > "$n.json" 2> "$n.err"
L=$(ls -td runs/*/ | head -1); echo "$n $tree $L" | tee -a "$T/results.txt"; grep -hE 'BPBENCH|BPCHECK FAIL|error:|BPINFO speed' "$L/client.log" | sed -E 's/.*(BPBENCH|BPCHECK|error:|BPINFO)/\1/' | cut -c1-420 | tee -a "$T/results.txt"; tail -c 300 "$n.err"
