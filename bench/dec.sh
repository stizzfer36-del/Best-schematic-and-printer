# dec.sh <run> <world 0..> <from> <to>: decision log lines
sed -E 's/"t":[0-9]+,//' $1/decisions.jsonl | awk -v W=$2 -v A=$3 -v B=$4 '{if(match($0,/"tick":[0-9]+/)){t=substr($0,RSTART+7,RLENGTH-7)+0; if(t<p-500)w++; p=t} if(w+0==W&&p>=A&&p<=B)print}' | grep -v '"walked"\|"pace"\|cannot reach\|"choice"\|"craft plan"\|"craft gave up"' | cut -c1-${5:-230}
