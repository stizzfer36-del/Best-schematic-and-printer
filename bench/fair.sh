#!/bin/bash
# Fairness check over recorded traces: reach to the block under the crosshair, use clicks in any 20 ticks, head turn per tick.
for r in "$@"; do for f in $(ls $r/trace-*.tsv 2>/dev/null | sort -V); do awk -F'\t' -v f="$(basename $f)" '
function near(v,a){return v<a?a:(v>a+1?a+1:v)}
NR>1{ t=$1; if($10!="-"&&$10!="."&&split($10,b,",")==3&&($7=="A"||$11=="U")){ best=99; for(e=1;e<=(tight?3:2);e++){ ey=$3+(e==1?1.62:e==2?1.27:.4); dx=near($2,b[1])-$2; dy=near(ey,b[2])-ey; dz=near($4,b[3])-$4; d=sqrt(dx*dx+dy*dy+dz*dz); if(d<best)best=d }; n++; if(best>top){top=best;at=t}; if(best>4.5)far++ }
 if($11=="U"&&was!="U"){ u[t]=1; c=0; for(i=t-19;i<=t;i++)if(i in u)c++; if(c>most)most=c; if((t-1) in u)twice++ } 
 if(NR>2){a=$5-y;if(a<0)a=-a;if(a<180&&a>spin)spin=a} y=$5; was=$11 }
END{printf "%s: %d checked, furthest %.2f at tick %d, over 4.5: %d, most clicks in a second %d, clicks on two ticks running %d, fastest turn %.0f degrees a tick\n",f,n,top,at,far,most,twice,spin}' $f; done; done
