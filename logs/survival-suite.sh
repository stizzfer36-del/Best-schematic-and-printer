#!/usr/bin/env bash
# Bash, from a round2 checkout. Existing guard chooses concurrency using machine load.
# Example: BP_SPEED=10 MINUTES=360 bash logs/survival-suite.sh 824 825 826
set -euo pipefail
cd "$(dirname "$0")/.."
ref=$(git rev-parse HEAD)
version=${BP_MC:-26.4.1}
speed=${BP_SPEED:-10}
minutes=${MINUTES:-20}
[[ $version =~ ^26\.(2|3|4|4\.1)$ && $minutes =~ ^[1-9][0-9]*$ && $speed =~ ^[1-9][0-9]*$ ]] || exit 2
if (( ! $# )); then set -- 824 825 826; fi
for seed in "$@"; do [[ $seed =~ ^-?[0-9]+$ ]] || exit 2; done
root="$PWD/runs/survival/$version"
trial() (
 seed=$1
 d="$root/$seed"
 mkdir -p "$d/runs"
 mkdir "$d/lock" || exit 1
 trap 'rmdir "$d/lock"' EXIT
 if [[ ! -f "$d/ref" || $(cat "$d/ref") != "$ref" ]]; then
   if [[ -f "$d/ref" ]]; then
     # Keep the older run and compiled outputs intact.
     mkdir -p "$d/$ref/runs"
     d="$d/$ref"
     trap 'rmdir "$root/$seed/lock"' EXIT
   fi
   git archive "$ref" java-mod fixtures runner logs env.sh | tar x -C "$d"
   echo "$ref" > "$d/ref"
 fi
 cd "$d"
 set +eu
 . ./env.sh
 set -eu
 mkdir -p java-mod/build/run/clientGameTest
 cat > java-mod/build/run/clientGameTest/options.txt <<'OPTS'
version:5141
renderDistance:5
simulationDistance:5
particles:2
entityShadows:false
enableVsync:false
mipmapLevels:0
biomeBlendRadius:0
OPTS
 export BP_WORLD_SEED="$seed" BP_MC="$version"
 echo "Seed $seed queued, $version, speed $speed, $ref"
 node runner/backends/local.mjs run --edition java --backend client --test wildfarm --fixture fixtures/tiny.nbt --speed "$speed" --minutes "$minutes" > result.json 2> result.err || true
 node - "$seed" "$version" <<'NODE'
const fs=require('fs'),r=JSON.parse(fs.readFileSync('result.json','utf8')),text=fs.readFileSync('runs/'+r.id+'/client.log','utf8');
 const ok=r.status==='passed'&&r.actualMinecraft===process.argv[3]&&r.worldSeed===process.argv[2]&&text.includes('Loading Minecraft '+process.argv[3]+' with')&&['empty_spawn','no_marked_stock','hydrated_farm_site','whole_farm','harvest_and_replant','complete_regear.litematic'].every(k=>text.includes('BPCHECK PASS '+k+' ::'));
console.log(process.argv[2],r.id,ok?'passed':'incomplete',text.split('\n').filter(l=>l.includes('BPCHECK ')).map(l=>l.split('BPCHECK ')[1]).join(' | '));
if(!ok)process.exitCode=1;
NODE
)
ids=()
for seed in "$@"; do trial "$seed" & ids+=("$!"); done
bad=0
for id in "${ids[@]}"; do wait "$id" || bad=1; done
exit "$bad"
