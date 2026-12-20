#!/usr/bin/env bash
# Run from a round2 checkout with the existing resource guard running.
# bash logs/fast-facing.sh [commit] [26.2 26.3 26.4 26.4.1]
set -euo pipefail
cd "$(dirname "$0")/.."
ref=$(git rev-parse --verify "${1:-HEAD}^{commit}")
if (( $# )); then shift; fi
versions=("$@")
if (( ! $# )); then versions=(26.2 26.3 26.4 26.4.1); fi
parts=tnt-duper,piston-door,observer-chain,dispenser
root="$PWD/runs/fast-facing/$(git ls-tree "$ref" java-mod runner logs env.sh fixtures | git hash-object --stdin)"
test_one() (
  v=$1
  d="$root/$v"
  mkdir -p "$d/runs"
  mkdir "$d/busy" || { echo "$v already running"; exit 1; }
  trap 'rmdir "$d/busy"' EXIT
  if [[ ! -f "$d/ready" ]]; then
    git archive "$ref" java-mod runner logs env.sh fixtures | tar -x -C "$d"
    touch "$d/ready"
  fi
  cd "$d"
  set +eu
  . ./env.sh
  set -eu
  export BP_MC="$v"
  node runner/backends/local.mjs run --edition java --backend client --mc "$v" --test skills --part "$parts" --fixture fixtures/tiny.nbt --speed 10 --minutes 14 > result.json 2> result.err
  node - "$v" "$parts" <<'JS'
const fs=require("fs"), r=require("./result.json"), v=process.argv[2];
const log=fs.readFileSync("runs/"+r.id+"/client.log","utf8");
 if(r.status!=="passed" || r.minecraft!==v || r.actualMinecraft!==v || !log.includes("Loading Minecraft "+v+" with") || log.includes("BPCHECK FAIL")) throw Error(v+" failed or wrong game (requested "+r.minecraft+", actual "+r.actualMinecraft+")");
for(const name of process.argv[3].split(","))if(!log.includes("BPCHECK PASS skill_"+name+" ::"))throw Error("missing "+name);
console.log(v,"4/4",r.id);
JS
)
pids=()
for v in "${versions[@]}"; do
  case "$v" in 26.2|26.3|26.4|26.4.1) ;; *) echo "Unsupported version $v"; exit 2;; esac
done
for v in "${versions[@]}"; do test_one "$v" & pids+=("$!"); done
failed=0
for pid in "${pids[@]}"; do wait "$pid" || failed=1; done
exit "$failed"
