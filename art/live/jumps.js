// Not under the MIT licence. See LICENSE-OWL.md.
global.window=global;const fs=require('fs');const v=require('vm');v.runInThisContext(fs.readFileSync('page/light.js','utf8')+fs.readFileSync('page/owl.js','utf8')+fs.readFileSync('page/moves.js','utf8').replace(/^\{/m,'{'));
v.runInThisContext(`
const SC={};CH.forEach(c=>SC[c]=/^(rx|ry|hop|leg|lx|lf|lz|Rx|Rf|Rz)$/.test(c)?.12:/^(sq)$/.test(c)?.06:/^(lid|low|gx|gy|pup|brow|bang|beak|wl|wr)$/.test(c)?.45:34);
console.log(MOVELIST.length);
for(const id of [...MOVELIST,'idle']){const d=MOVES[id],a=new Float32Array(NC),b=new Float32Array(NC),bad={};const st=d.bpm/60/120;pose(id,0,a);for(let t=st;t<d.len+st;t+=st){pose(id,t,b);for(let i=0;i<NC;i++){let q=Math.abs(b[i]-a[i]);if(CH[i]==='yaw')q=Math.min(q,Math.abs(q-360),Math.abs(q-720));if(!(q<=SC[CH[i]])){if(!bad[CH[i]]||q>bad[CH[i]][0])bad[CH[i]]=[+q.toFixed(2),+(t%d.len).toFixed(2)]}}a.set(b)}if(Object.keys(bad).length)console.log(id,JSON.stringify(bad))}`)
