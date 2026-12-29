// Not under the MIT licence. See LICENSE-OWL.md.
// How far any part cuts into another, over every dance and the idle: node clip.js
global.window=global;const fs=require('fs'),v=require('vm');let src=fs.readFileSync('page/owl.js','utf8');
src=src.replace("      const hw=pt(RB,...wp[WM])","      if(o.probe)o.probe(s,wp,wb,wt,wide,thick,SOFT,toHead);\n      const hw=pt(RB,...wp[WM])").replace("    feet.forEach((q,i)=>{const pt0","    if(o.feet)setTimeout;feet.forEach((q,i)=>{const pt0").replace("    for(const s of[-1,1]){\n      const x=s*.485","    if(o.foot)o.foot(feet,inB);\n    for(const s of[-1,1]){\n      const x=s*.485");
v.runInThisContext(fs.readFileSync('page/light.js','utf8')+src+fs.readFileSync('page/moves.js','utf8')+';Object.assign(global,{Owl,MOVES,MOVELIST,pose,NC})');
const NAMES=['body','cup','cup','band','eye','eye','beak'],o=new Owl({shells:4,tile:40}),worst={};let now;
const note=(k,d)=>{const w=worst[now[0]]??={};if(d>(w[k]?.[0]??.02))w[k]=[+d.toFixed(3),+now[1].toFixed(2)]};
o.probe=(s,wp,wb,wt,wide,thick,SOFT,toHead)=>{for(let j=1;j<wp.length;j++)for(let a=0;a<8;a++){const t=j/8,c=Math.cos(a*Math.PI/4)*wide(t),e=Math.sin(a*Math.PI/4)*thick(t),q=[0,1,2].map(k=>wp[j][k]+wb[j][k]*c+wt[j][k]*e);
  SOFT.forEach((S,i)=>{if(i===0&&j<3)return;const h=S[0]?toHead(q):q,A=h[0]-S[1],B=h[1]-S[2],C=h[2]-S[3];if(i===3&&C<0)return;const k=Math.hypot(A/S[4],B/S[5],C/S[6]);if(k<1)note('wing-'+NAMES[i],(1-k)*(i===3?.1:Math.min(S[4],S[5],S[6])))})}};
o.foot=(f,inB)=>{f.forEach(q=>{if(q[2]<.07)note('foot-floor',.07-q[2]);const b=inB(q),k=Math.hypot(b[0]/1.24,b[1]/1.08,b[2]/1.2);if(k<1)note('foot-body',(1-k)*1.1)});const d=Math.hypot((f[0][0]-f[1][0])/.3,(f[0][1]-f[1][1])/.5,(f[0][2]-f[1][2])/.2);if(d<1)note('foot-foot',(1-d)*.3)};
for(const id of[...MOVELIST,'idle']){const P=new Float32Array(NC);for(let b=0;b<MOVES[id].len;b+=.0625){now=[id,b];pose(id,b,P);o.draw(P,{x:0,y:0,u:50})}if(worst[id])console.log(id,JSON.stringify(worst[id]))}
