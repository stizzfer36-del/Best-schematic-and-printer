#!/bin/bash
# usage: logs/skills.sh [name,name,...] [minutes]   builds and runs the skills (all, or the named ones) in one client, then prints the table
. "$(dirname "$0")/../env.sh"; cd "$BP"; node runner/backends/local.mjs run --edition java --backend client --test skills --fixture fixtures/tiny.nbt --part "$1" --minutes ${2:-14} > logs/last-skills.txt 2>&1
D=$(ls -td runs/*skills* | head -1); echo $D; tail -2 ../slots/stopped.log; grep -E 'error:|Printer failed|^Caused|^\s+at blueprint|rror:' $D/client.log | head -20
grep -o 'BPSKILL .*' $D/client.log | cut -c9- | node -e 'for(const l of require("fs").readFileSync(0,"utf8").split("\n"))if(l){const r=JSON.parse(l);console.log(r.skill.padEnd(16),r.result.padEnd(16),r.built??"-",(r.seconds??"-")+"s","|",r.ran??"");if(r.result==="fail"||process.env.V)console.log("     ",r.printer,"| wrong:",r.wrong,"| piston out",r.ticksWithAPistonOutWhileBuilding,"tnt lit",r.tntLitWhileBuilding)}'
