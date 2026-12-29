// Not under the MIT licence. See LICENSE-OWL.md.
// Every dance is a loop of whole beats. b = beat inside the loop. Names of the joints are in owl.js (CH).
{
const PI=Math.PI,sin=Math.sin,cos=Math.cos,abs=Math.abs,fl=Math.floor,max=Math.max,min=Math.min;
const S=(b,p=1,o=0)=>sin(2*PI*(b/p+o)),C=(b,p=1,o=0)=>cos(2*PI*(b/p+o));
const dn=b=>.5+.5*cos(2*PI*b);                    // 1 on the beat, 0 between beats
const hop=b=>sin(PI*(((b%1)+1)%1));               // one arc per beat
const hit=(b,k=5)=>{b=((b%1)+1)%1;const E0=(b-.9)/.1;return max(Math.exp(-k*b)*max(0,1-b/.95)**.5,E0>0?E0*E0*(3-2*E0):0)}; // sharp on the beat, then lets go
const at=(t,a,k)=>t<a-.12?0:t<a?E((t-a+.12)/.12):Math.exp(-k*(t-a)); // one hit at time a
const E=x=>{x=max(0,min(1,x));return x*x*(3-2*x)};
// key poses in time: K(b, t0,v0, t1,v1, ...) wraps round at the last time. h = share of the gap spent holding still
const K0=(b,h,a)=>{const n=a.length,P=a[n-2];b=((b%P)+P)%P;for(let i=0;i<n-2;i+=2)if(b<a[i+2]||i>=n-4){const u=(b-a[i])/(a[i+2]-a[i]);return a[i+1]+(a[i+3]-a[i+1])*E((u-h)/(1-h))}};
const K=(b,...a)=>K0(b,0,a),Q=(b,...a)=>K0(b,.45,a); // Q: snap late and hold, for sharp styles
const on=(b,a,z,f=.25)=>E((b-a)/f+.5)*(1-E((b-z)/f+.5)); // 1 between a and z
const both=(A,F,B,G)=>({lA:A,lF:F,lB:B,lG:G,rA:A,rF:F,rB:B,rG:G});
const L=(A,F,B,G)=>({lA:A,lF:F,lB:B,lG:G}),R=(A,F,B,G)=>({rA:A,rF:F,rB:B,rG:G});
const lf=(x,f=0,z=0,p=0,t=8)=>({lx:x,lf:f,lz:z,lp:p,lt:t}),rf=(x,f=0,z=0,p=0,t=8)=>({Rx:x,Rf:f,Rz:z,Rp:p,Rt:t});
const mixp=(a,b,t)=>{const o={};for(const k of new Set([...Object.keys(a),...Object.keys(b)])){const r=REST[IX[k]];o[k]=(a[k]??r)*(1-t)+(b[k]??r)*t}return o};
const flip=o=>{const r={};for(const k in o){let v=o[k],n=k;if(/^(rx|yaw|roll|hy|hr|gx)$/.test(k))v=-v;else if(k==='wl')n='wr';else if(k==='wr')n='wl';else if(k[0]==='l'&&IX[(/[ABFG]/.test(k[1])?'r':'R')+k[1]]!==undefined&&k.length===2)n=(/[ABFG]/.test(k[1])?'r':'R')+k[1];else if(k.length===2&&(k[0]==='R'||(k[0]==='r'&&/[ABFG]/.test(k[1]))))n='l'+k[1];r[n]=v}return r};
const mirror=(f,n)=>b=>{const u=b%(2*n);return u<n?f(u):flip(f(u-n))}; // do it, then do it on the other side
// same feet, other way round: turns to face the other side after n beats, a beat out so no foot jumps
const turnabout=(f,n)=>b=>{const w=E((b-n+.8)/.8)*(1-E((b-2*n+.8)/.8));return w<=0?f(b):w>=1?flip(f(b+1)):mixp(f(b),flip(f(b+1)),w)};
// ---- shared footwork
// running man: a foot lands in front, slides back as the other knee drives up and steps down
const runFoot=u=>{u=((u%2)+2)%2;return u<1?{f:K(u,0,.30,.35,.18,1,-.52,2,-.52),z:0,p:K(u,0,0,.5,0,1,-32,2,-32)}:{f:K(u-1,0,-.52,.5,.62,1,.30,2,.3),z:K(u-1,0,0,.45,.66,.6,.62,1,0,2,0),p:K(u-1,0,-32,.4,-22,.8,12,1,0,2,0)}};
const runman=b=>{const l=runFoot(b),r=runFoot(b+1),up=hop(b),pump=dn(b);return{leg:.80+.08*up,hop:.05*up,pitch:7,sq:.05*hit(b,8)-.03*up,...lf(.27,l.f,l.z,l.p,3),...rf(.27,r.f,r.z,r.p,3),...both(38+18*pump,18+30*pump,62+62*pump,62),hp:-6+9*pump}};
// T-step: the standing foot twists heel then toe to travel sideways, the other knee pops up each time
const tstep=b=>{const u=b%1,z=hop(b),tw=C(b,1);return{rx:-.62+b*.31,leg:.58+.05*z,...lf(.10,.0,0,4*tw,-34*tw),...rf(.40-.14*z,.12*z,.56*z,-18*z,34*(1-z)+4),roll:-5+5*z,yaw:8*tw,...L(62+16*z,30,112+30*z,30),...R(62+16*z,30,112+30*z,30),hp:-4}};
const D={};const add=(id,name,bpm,len,f)=>D[id]={id,name,bpm,len,f};
add('pop','Pop',118,4,b=>{ // step-touch with a clap on 2 and 4, then a shimmy down
  const s=K(b,0,-1,1,1,2,1,3,-1,4,-1),c=max(at(b,1,4)*(b<2.5),at(b,3,4))*(1-E((b-3.6)/.4)),cl=max(on(b,.75,1.25,.5),on(b,2.75,3.25,.5)),m=max(0,1-abs((b%2)-.5)*2);
  return{rx:s*.20,leg:.34-.13*dn(b),yaw:s*20,roll:s*-6,sq:.05*dn(b),...lf(.36,0,b<2?.0+.20*on(b,1,2,.5)*hop(b)*0+.24*max(0,sin(PI*min(1,max(0,b-.5))))*(b<1.5):0),...rf(.36,0,b>2?.24*max(0,sin(PI*min(1,max(0,b-2.5))))*(b<3.5):.0),lz:.22*(b>.4&&b<1?sin(PI*(b-.4)/.6):0),Rz:.22*(b>2.4&&b<3?sin(PI*(b-2.4)/.6):0),
    ...both(52+70*cl,50-20*cl,118+50*cl,70+20*cl),hy:s*-8,hr:s*5,low:.35+.65*c,lid:c*.9,brow:.6,beak:.15+.5*c}});
add('kpop','K-pop',124,16,mirror(b=>{ // clean poses that snap into place: point, frame, wave, heart
  const a=[{yaw:-22,...R(112,18,118,10),...L(35,50,70,95),rx:-.12,hr:-8,wl:1},{yaw:18,...both(70,55,165,120),rx:.10,hr:6,low:.7},{yaw:0,...R(90,0,90,0),...L(90,0,90,0),hr:0,sq:.10},{yaw:28,...R(60,85,120,120),...L(60,85,120,120),pitch:6,hr:10,low:1,lid:1},
    {yaw:-30,...L(150,10,165,0),...R(30,30,60,120),rx:.14,hr:-6},{yaw:30,...R(150,10,165,0),...L(30,30,60,120),rx:-.14,hr:6},{yaw:0,...both(135,20,205,20),low:1,lid:1,sq:-.05,brow:1},{yaw:0,...both(135,20,205,20),low:1,lid:1,brow:1,hr:12}],i=fl(b)%8;
  const p=mixp(a[(i+7)%8],a[i],E((b%1)/.32)),q=hop(b);return{leg:.38-.12*hit(b,5),beak:.25,...lf(.42,0,i%2?.18*max(0,sin(PI*min(1,(b%1)/.4))):0),...rf(.42,0,i%2?0:.18*max(0,sin(PI*min(1,(b%1)/.4)))),...p,sq:(p.sq||0)+.05*hit(b,7)}},8));
add('rock','Rock',128,8,b=>{ // air guitar, wide stance, a kick at the end of the bar
  const h=hit(b,3),st=S(b,.5),k=on(b,6.6,7.5,.5);return{yaw:-28+8*S(b,8),leg:.42-.10*h,pitch:-6+17*h-8*k,roll:-5,hp:-10+30*h,...lf(.58,.10,0,0,20),...rf(.50,-.05+.75*k,.42*k,18*k,14),...L(72,38,82,30+6*S(b,4)),...R(44,46,78+16*st,112),bang:-1.1,brow:-.3,beak:.7*(1-h)*max(on(b,2,3.8,.4),on(b,6,7.8,.4)),lid:E(h/.5),low:.75*E(h/.5),sq:.05*h}});
add('metal','Metal',150,8,b=>{ // windmill: the whole head goes round, horns up
  const w=b<6?1:1-E((b-6)/.6)*(1-E((b-7.4)/.6)),a=2*PI*b/2,h=hit(b/1,3);return{leg:.40-.08*h,pitch:12+13*cos(a)*w+4,roll:15*sin(a)*w,hy:-18*sin(a)*w,hp:22*cos(a)*w+12*w-14*(1-w),hr:14*sin(a)*w,...lf(.68,0,0,0,24),...rf(.68,0,0,0,24),...R(145,20,170-10*h,20),...L(62,60,110,100),lid:w,low:.0,bang:-1.4,beak:1-w*.75,sq:.04*h}});
add('punk','Punk',176,8,b=>{ // pogo: straight up and down, stiff as a post
  const h=hop(b)**.8,l=hit(b,9),tw=[-14,20,-6,26,-24,8,-18,12],i=fl(b)%8,j=(i+1)%8,u=E(b%1);return{hop:.62*h,leg:.36+.10*h-.14*l,sq:.13*l-.07*h,yaw:tw[i]*(1-u)+tw[j]*u,roll:6*S(b,2.0),...lf(.24,0,.10*h,-34*h,4),...rf(.24,0,.10*h,-34*h,4),...both(14+10*h,10,10+8*h,30),hp:-8*h+8*l,beak:.5+.5*h,bang:-1,low:0,pup:.85}});
add('ska','Ska',164,4,b=>{ // skanking: opposite knee and elbow, running on the spot
  const o=u=>{const v=max(0,S(u,2));return v},l=o(b),r=o(b+1);return{leg:.52,hop:.12*abs(S(b,2)),pitch:9,yaw:16*S(b,2),...lf(.28,-.12+.78*l,.52*l,8*l-20*(1-l)*0),...rf(.28,-.12+.78*r,.52*r,8*r),...L(48+34*r,-20+82*r,96+20*r,60+30*r),...R(48+34*l,-20+82*l,96+20*l,60+30*l),low:.45,beak:.35,hr:6*S(b,2),sq:.05*dn(b)}});
add('hiphop','Hip hop',92,8,b=>{ // bounce down on the beat; two bars of rocking, then the cabbage patch
  const d=dn(b),c=E((b-3.7)/.6)*(1-E((b-7.7)/.6)),s=K(b,0,-1,1,-1,2,1,3,1,4,-1),a=2*PI*b/2;const A={rx:s*.17,yaw:s*-24,roll:s*11,...L(30+22*(s<0),40,86,72),...R(30+22*(s>0),40,86,72),hr:s*-7},B={rx:.10*cos(a),ry:.05*sin(a),yaw:20*cos(a),pitch:5+7*sin(a),...both(60,62+12*sin(a),86,92),lF:62+34*cos(a),rF:62-34*cos(a),hr:0};
  return{leg:.40-.20*d,sq:.05*d,...lf(.52,0,0,0,18),...rf(.52,0,0,0,18),...mixp(A,B,c),hp:4+10*d,lid:.20,brow:.4,gx:-s*.4}});
add('trap','Trap',140,16,b=>{const second=b>=8;b%=8; // half-time bounce: arms wave round from side to side, then a dab
  const a=2*PI*b/4,d=dn(b/2),k=on(b,6,7.8,.35);const A={rx:.18*cos(a),yaw:22*cos(a),roll:-8*cos(a),lA:62+34*sin(a),lF:52+44*cos(a),lB:92+42*sin(a),lG:62+44*cos(a),rA:62+34*sin(a),rF:52-44*cos(a),rB:92+42*sin(a),rG:62-44*cos(a),hr:-6*cos(a),hp:3+10*d},B={rx:-.08,yaw:-26,roll:-9,pitch:8,...L(118,0,122,0),...R(100,72,128,150),hp:28,hy:26,lid:1};
  return{leg:.42-.18*d-.08*k,sq:.05*d,...lf(.50,0,0,0,16),...rf(.50,0,0,0,16),lid:.16,brow:.3,...mixp(A,second?flip(B):B,k)}});
add('rnb','R&B',84,4,b=>{ // slow body roll into a slide
  const s=K(b,0,-1,2,1,4,-1),r=S(b,2),d=dn(b);return{rx:s*.30,leg:.34-.10*d,pitch:9*r,hp:-13*S(b,2,-.12),yaw:s*20,roll:s*8,...lf(.36+(s>0?.22*(s):0),0,0,(s>.5?-14:0),14),...rf(.36+(s<0?.22*-s:0),0,0,(s<-.5?-14:0),14),...L(36+10*r,40,72+16*r,74),...R(36-10*r,40,72-16*r,74),lid:.32,low:.3,hr:s*7,sq:.04*r,brow:.4}});
add('dnb','Drum and bass',174,16,mirror(b=>{ // DnB step: hop, heel kick, back; heel kick, back; then cross over and out
  const u=b%2,i=fl(b/2);if(b<4){const s=i?1:-1,k=K(u,0,0,.55,1,1,.95,1.6,0,2,0),h=hop(b);const F=(v)=>[.34,-.10+.95*v,.24*v,30*v,6];return{leg:.50+.05*h,hop:.10*h,pitch:-9+5*(1-k),yaw:s*-16,rx:s*.05,...(s<0?{...rf(...F(k)),...lf(.24,-.06,.09*h,-14*h)}:{...lf(...F(k)),...rf(.24,-.06,.09*h,-14*h)}),...L(40+14*h,30+34*(s<0?k:0),74+20*h,58),...R(40+14*h,30+34*(s>0?k:0),74+20*h,58),hp:7*dn(b),low:.35,beak:.25,sq:.05*hit(b,9)}}
  const v=b-4,x=K(v,0,0,.6,1,1,1,1.6,0,2,0,2.6,-1,3,-1,3.6,0,4,0),h=hop(b);return{leg:.48+.04*h,hop:.13*h,yaw:28*x,rx:.12*x,roll:-6*x,...lf(.34-.52*max(0,x),.18*max(0,x),.12*h*(x>0?1:.4),-16*h,8),...rf(.34-.52*max(0,-x),.18*max(0,-x),.12*h*(x<0?1:.4),-16*h,8),...L(52+18*h,42,96+20*h,52+20*x),...R(52+18*h,42,96+20*h,52-20*x),low:.4,beak:.3,hr:7*x,sq:.05*hit(b,9)}},8));
add('garage','UK garage',132,4,b=>{ // skippy two-step: quick off-beat ball change, shoulders rolling
  const x=K(b,0,-1,.75,-.2,1,1,2,1,2.75,.2,3,-1,4,-1),h=max(on(b,.5,1,.3),on(b,2.5,3,.3)),d=dn(b);return{rx:.20*x,leg:.42-.12*d+.05*h,hop:.06*h,yaw:-24*x,roll:7*x,...lf(.36,.22*on(b,1,2.5,.5),.22*on(b,.4,.9,.35),12*on(b,1,2.5,.5)),...rf(.36,.22*(on(b,3,4.5,.5)+on(b,-1,.5,.5)),.22*on(b,2.4,2.9,.35),12*(on(b,3,4.5,.5)+on(b,-1,.5,.5))),...L(50+16*S(b,2),46+22*x,104+16*S(b,1),60),...R(50-16*S(b,2),46-22*x,104+16*S(b,1),60),lid:.12,low:.4,hr:-7*x,hp:7*d}});
add('hardstyle','Hardstyle',150,8,turnabout(b=>{ // hakken: a heel kick on every kick drum, knees up, arms chopping the other way
  const kf=u=>{u=((u%2)+2)%2;return{f:K(u,0,.92,.3,.70,1,-.12,1.55,.45,2,.92),z:K(u,0,.22,.35,.34,1,0,1.5,.66,2,.22),p:K(u,0,34,.4,22,1,0,1.5,-6,2,34)}},l=kf(b),r=kf(b+1),h=hop(b),x=C(b,2);return{leg:.60+.05*h,hop:.12*h,pitch:-5+6*h,yaw:-30+10*x,...lf(.28,l.f,l.z,l.p,4),...rf(.28,r.f,r.z,r.p,4),...L(48-20*x,20-62*x,104-14*x,58-26*x),...R(48+20*x,20+62*x,104+14*x,58+26*x),hp:-4+8*dn(b),bang:-.7,beak:.3,sq:.06*hit(b,9),low:.15}},4));
add('jumpstyle','Jumpstyle',150,8,b=>{ // the basic: kick, kick, swap, kick, back, back, jump, land
  const h=hop(b),i=fl(b)%8,seq=[[1,1],[1,1],[-1,1],[-1,1],[1,-1],[-1,-1],[0,.6],[0,0]],g=(s)=>{const now=seq[i],pr=seq[(i+7)%8],v=q=>q[0]===s||q[0]===0?q[1]:0;return v(pr)*(1-E((b%1)/.55))+v(now)*E((b%1)/.55)},l=g(-1),r=g(1),big=i===6?1:0;const F=v=>v>=0?[.27,-.08+.92*v,.30*v,16*v,4]:[.27,-.08+.62*v,-.46*v,48*v,4];
  return{hop:(.24+.26*big)*h,leg:.52,pitch:-5*(l+r)*.8,yaw:35-12*S(b,8),...lf(...F(l)),...rf(...F(r)),...both(34+38*h,20,64+44*h,60),sq:.09*hit(b,9)-.05*h,low:.4*(1-big),beak:.25+.7*big*h,brow:.5*big*h}});
add('shuffle','Melbourne shuffle',128,16,mirror(b=>{ // four running men side-on, then a T-step across the floor, and back the other way
  const side=u=>({...runman(u),rx:-.55,yaw:-58}),cross=u=>tstep(max(0,min(4,u))),a=E((b+.3)/.6),t=E((b-3.7)/.6),z=E((b-7.7)/.6);
  let o=a<1?mixp(flip(cross(4)),side(b),a):side(b);if(t>0)o=mixp(o,cross(b-4),t);if(z>0)o=mixp(o,flip(side(b)),z);return{...o,low:.5,beak:.35,brow:.4,hy:(o.yaw||0)*-.35}},8));
add('techno','Techno',134,8,turnabout(b=>{ // heads-down stomp, elbows driving
  const x=C(b,2),h=hop(b),d=dn(b);const l=max(0,x),r=max(0,-x);return{leg:.40+.05*h-.06*d,yaw:-34+9*x,pitch:9+4*d,rx:.05*x,...lf(.32,.10-.18*l,.30*hop(b)*(fl(b)%2?1:0),-14*hop(b)*(fl(b)%2?1:0)),...rf(.32,.10-.18*r,.30*hop(b)*(fl(b)%2?0:1),-14*hop(b)*(fl(b)%2?0:1)),...L(44,30+52*x,92,74+14*x),...R(44,30-52*x,92,74-14*x),hp:9*d+4,lid:1,low:.15,sq:.05*d}},4));
add('house','House',124,4,b=>{ // the jack: chest rolls through every beat, feet do heel-toe
  const r=S(b,1),d=dn(b),x=K(b,0,-1,2,1,4,-1),tw=S(b,1,.25);return{leg:.40-.13*d,pitch:4+13*S(b,1,-.12),hp:-12*S(b,1,-.22),rx:.24*x,yaw:18*x,...lf(.32+.06*tw,0,0,-10*max(0,tw),8+30*tw),...rf(.32-.06*tw,.16*hop(b),.16*hop(b),14*hop(b),8-30*tw),...both(56+14*r,42,108+22*r,62),low:.4,lid:.08,brow:.5,sq:.05*r,hr:6*x}});
add('edm','Festival',128,16,b=>{ // creep down for the build, then jump with both wings up
  const bl=1-E((b-7.6)/.4)+E((b-15.7)/.3),g=min(1,b/7.2),h=hop(b)**.8,l=hit(b,8),f=S(b,b<4?1:.5);const A={leg:.34-.30*E(g)*0+.10-.30*E(g)*.6,pitch:8+9*g,yaw:14*S(b,4),...both(60+20*g,50,120+18*f*g,50),lf:0,Rf:0,lx:.42,Rx:.42,sq:.10*g+.02*f*g,hp:-10*g,brow:.4*g,pup:1+.12*g},B={hop:.50*h,leg:.42-.10*l,sq:.14*l-.07*h,yaw:18*S(b,4),...both(142+10*S(b,.5),16,168+8*S(b,.5),10),...lf(.38,.05*h,.22*h,-26*h),...rf(.38,.05*h,.22*h,-26*h),beak:.45+.55*h,low:1,lid:1,brow:1};return mixp(B,A,max(0,min(1,bl)))});
add('dubstep','Dubstep',140,16,mirror(b=>{ // half-time: drop on 1 and 5, then the wobble locks from side to side
  const u=b%4,d=hit(u/4*1,7),wob=(u>1.6?S(u-1.6,.5):0)*(1-E((u-3.8)/.2)),st=fl((b*2)%8)/7*2-1,k=E(((b*2)%1)/.3),pv=fl(((b*2)+7)%8)/7*2-1,gt=E((u-1.45)/.25)*(1-E((u-3.8)/.2)),x=(pv*(1-k)+st*k)*gt;return{leg:.42-.24*d,pitch:4+20*d,hp:-6+26*d,sq:.10*d+.03*wob,yaw:16*x,hy:34*x,hr:10*wob,rx:.10*x,...lf(.60,0,0,0,20),...rf(.60,0,0,0,20),...L(78-30*d,40,90+40*x,50),...R(78-30*d,40,90-40*x,50),bang:-1,lid:.22+.7*d,beak:.6*E((u-1.6)/.3)*abs(wob),pup:.9}},8));
add('disco','Disco',118,16,b=>{ // point high, point low, roll the wings, spin
  const c=b%8;const A=u=>{const t=K(u,0,1,.5,1,1,0,1.5,0,2,1);return{...R(140*t+44*(1-t),12*t+78*(1-t),152*t+62*(1-t),4*t+128*(1-t)),...L(48,-10,78,120),rx:.14*(2*t-1),roll:9*(2*t-1),yaw:-16+22*(1-t),hy:14*(2*t-1),hp:-8*t+6*(1-t),Rf:.0,lx:.42,Rx:.46}},a=2*PI*b;const B={lA:58,rA:58,lF:78+16*cos(a),rF:78-16*cos(a),lB:92+26*sin(a),rB:92-26*sin(a),lG:128,rG:128,rx:.10*S(b,2),hr:6*S(b,2),low:.5};
  const p=b<8?A(b%2):mixp(A(b%2),B,E((b-8)/.4)*(1-E((b-15.6)/.4))),sp=b>=12&&b<14?360*E((b-12)/2):0;return{leg:.40-.12*dn(b),sq:.04*dn(b),low:.35,beak:.3,brow:.5,...p,yaw:(p.yaw||0)*(b<11.7||b>14.3?1:0)+sp%360,...lf(p.lx||.40,0,.14*hop(b)*(fl(b)%2),0,14),...rf(p.Rx||.40,0,.14*hop(b)*(1-fl(b)%2),0,14)}});
add('funk','Funk',108,4,b=>{ // the funky chicken: elbows flap, knees knock in and out
  const f=C(b,1),k=C(b,1),x=K(b,0,-1,2,1,4,-1),g=.5+.5*f;return{leg:.36-.12*dn(b),pitch:8,rx:.13*x,yaw:18*x,...lf(.44,0,0,0,8-34*g),...rf(.44,0,0,0,8-34*g),...both(60+34*g,-12,42-10*g,70),hp:-10+22*hit(b,3),hy:-12*x,beak:.7*hit(b,3),hr:0,low:.3,sq:.05*dn(b),brow:.5}});
add('jazz','Jazz',152,16,mirror(b=>{ // Charleston: step, kick forward, step back, tap behind
  const u=b%8,r=K(u,0,0,1,0,2,.98,3,0,4,-.10,8,-.10)*(u<4?1:0),kz=u>1&&u<3?sin(PI*(u-1)/2):0,lb=K(u,0,-.1,4,-.1,5,-.1,6,-.72,7,-.1,8,-.1),lz=u>5&&u<7?sin(PI*(u-5)/2):0,h=hop(b),sw=K(u,0,0,2,1,4,0,6,-1,8,0),tw=S(b,1);return{leg:.62-.07*dn(b),hop:.05*h,yaw:-32*K(u,0,0,1,1,7,1,8,0)+10*sw,pitch:-6*sw+4,...rf(.28,r,.42*kz,18*kz,6+18*tw*(kz<.1)),...lf(.28,lb,.14*lz,-34*lz,6-18*tw*(lz<.1)),...L(48,18+64*sw,84,46+50*sw),...R(48,18-64*sw,84,46-50*sw),hr:7*sw,low:.55,beak:.35,brow:.6,sq:.04*dn(b)}},8));
add('swing','Swing',168,8,mirror(b=>{ // Lindy bounce: rock step, triple step, with a loose pulse
  const x=K(b,0,0,1,-1,2,0,2.5,.6,3,1,4,0),h=hop(b),q=S(b,1);return{rx:.20*x,leg:.40-.10*dn(b),yaw:26*x-8,roll:-7*x,...lf(.34,-.42*on(b,.4,1.4,.6),.16*h*(b<2),-20*on(b,.4,1.4,.6)),...rf(.34,.0,.18*h*(b>=2),-10*h),...L(56+20*x,34,104+24*q,40),...R(56-20*x,34,104-24*q,40),hr:-8*x,low:.5,beak:.4,brow:.5,sq:.05*dn(b)}},4));
add('classical','Classical',72,16,b=>{ // ballet: plie, rise, arms to fifth, a slow pirouette on one foot, bow
  const up=K(b,0,0,1.5,-1,3,1,5,1,6,.7,9.5,.7,11,-.4,12,0,14,0,16,0),ar=K(b,0,0,1.5,.12,3.2,1,9.5,1,11.5,.35,13,0,16,0),sp=b>5.6&&b<9.8?720*(x=>x*x*(3-2*x))((b-5.6)/4.2):0,one=on(b,5,10,1),bow=on(b,12.6,14.8,1.1),rise=max(0,up);return{leg:.34+.26*up,pitch:3+24*bow,hp:12*bow-6*ar,yaw:sp%360,...lf(.22,0,0,-52*rise,20),...rf(.22-.05*one,.10*one,.50*one,-40*one-52*rise*(1-one),24),...both(30+112*ar+22*bow,48-22*ar,46+152*ar,70-10*ar),rF:48-22*ar+30*bow,lid:.98,low:.25,brow:.6*ar,hr:5*S(b,8)*(1-one),sq:-.04*rise}});
add('country','Country',126,16,mirror(b=>{ // grapevine: side, behind, side, scuff; wings on hips; then two stomps
  const x=b<4?K(b,0,-1,1,-.35,2,.1,3,.8,4,1,9,1):1,z=fl(b),h=hop(b),vine=b<4;let l=[.34,0,0,0,10],r=[.34,0,0,0,10];if(vine){if(z===0||z===2)r=[.34+.22*h,0,.16*h,0,16];if(z===1)l=[.34-.42*h,-.30*h,.10*h,0,10];if(z===3)l=[.34-.15*h,.75*h,.34*h,24*h,6]}else{const k=b-4;if(k<2)r=[.36,.55*on(k,.3,1.6,.6),.05*on(k,.3,1.6,.6),32*on(k,.3,1.6,.6),18];else if(k>=2&&k<4)l=[.34,.05*h,.36*h,0,10]}
  return{rx:.34*x,leg:.36-.09*dn(b),yaw:vine?-10:14*S(b,4),roll:-4*S(b,2),...lf(...l),...rf(...r),...both(48,-14,34,150),hp:7*dn(b),hr:-5*S(b,2),lid:.2,low:.3,sq:.05*dn(b)*(b>6?1.6:1),beak:b>6?.4:.05,brow:.3}},8));
add('reggae','Reggae',76,4,b=>{ // slow skank: knees lift on the off-beat, leaning back
  const o=dn(b+.5),l=max(0,S(b,2,-.25+.25)),x=S(b,2);return{leg:.40-.14*o,pitch:-9+7*o,yaw:14*x,rx:.06*x,roll:4*x,...lf(.38,.40*max(0,x),.34*max(0,x),4*max(0,x),14),...rf(.38,.40*max(0,-x),.34*max(0,-x),4*max(0,-x),14),...L(46-12*x,34-30*x,82,70),...R(46+12*x,34+30*x,82,70),lid:.42,low:.4,brow:.6,hp:3+9*o,hr:5*x,beak:.1,sq:.04*o}});
add('salsa','Salsa',184,16,mirror(b=>{ // 1-2-3, 5-6-7: forward and home, back and home, hips the whole way
  const f=K(b,0,0,1,1,2,.35,3,0,4,0,8,0),k=K(b,0,0,4,0,5,-1,6,-.35,7,0,8,0),hip=S(b,2),q=S(b,1);return{leg:.34-.05*dn(b),ry:-.12*(f+k),rx:.13*hip,roll:-11*hip,yaw:20*S(b,8)+9*hip,hr:10*hip,...lf(.28,.42*f,.08*max(0,sin(PI*min(1,b)))*(b<1),0,10),...rf(.28,.42*k,.08*(b>4&&b<5?sin(PI*(b-4)):0),-16*-k*-1,10),...L(54+8*hip,46+24*hip,104,66+10*q),...R(54-8*hip,46-24*hip,104,66-10*q),low:.45,brow:.8,sq:.03*q,lid:.05}},8));
add('reggaeton','Reggaeton',94,4,b=>{ // perreo: low, hips bouncing on the dembow
  const t=(b%2),h=max(at(t,0,4),at(t,.75,4),at(t,1.5,4),at(t,2,4)),low=on(b,2,3.8,.8),x=S(b,2);return{leg:.32-.13*h-.10*low,pitch:-5+11*h+9*low,roll:8*x,rx:.12*x,yaw:28*S(b,4),...lf(.56,0,0,0,24),...rf(.56,0,0,0,24),...L(62+14*x,44,96,60),...R(62-14*x,44,96,60),hp:-7*h,sq:.10*h,lid:.22,low:.4,hr:-7*x,brow:.4}});
add('afrobeats','Afrobeats',104,4,b=>{ // low and loose: legs cross in and out, wings scoop
  const x=S(b,2),y=S(b,1),d=dn(b);return{leg:.30-.10*d,pitch:10,yaw:20*x,rx:.12*x,...lf(.42-.26*max(0,x),.24*max(0,x),.18*max(0,S(b,2,.12)),-8,12+18*y),...rf(.42-.26*max(0,-x),.24*max(0,-x),.18*max(0,-S(b,2,.12)),-8,12-18*y),lA:56+22*x,lF:58+26*y,lB:92+26*y,lG:92+20*x,rA:56-22*x,rF:58-26*y,rB:92-26*y,rG:92-20*x,hr:9*x,hp:6*d,low:.5,beak:.35,brow:.6,sq:.06*d}});
add('bhangra','Bhangra',150,4,b=>{ // wings up, shoulders popping, a hop and a flick of the foot
  const h=hop(b),p=hit(b,4),k=max(0,sin(PI*((b%2)-1)))*(b%2>1),v=b%2,x=(fl(b/2)%2?1:-1),xs=x*(2*E((v+.3)/.6)-1)*(1-2*E((v-1.7)/.6)),hp=xs*.5+.5;return{leg:.46-.07*dn(b),hop:.15*h,yaw:16*xs,...(x>0?rf(.32,.72*k,.40*k,20*k):lf(.32,.72*k,.40*k,20*k)),...both(118+22*p,18,168+14*p,34),roll:-5*xs,hr:8*S(b,2),low:.4+.6*hp,lid:hp,beak:.5,brow:1,sq:.05*dn(b)}});
add('irish','Irish jig',116,8,mirror(b=>{ // arms pinned to the sides, feet doing all the work
  const h=hop(b*2),q=fl(b),k=(q===0||q===2)?hop(b):0,c=(q===1)?hop(b):0;return{hop:.18*h,leg:.52,yaw:q===3?0:-14,...rf(.18-.10*c,.98*k+.18*c,.62*k+.30*c,-30*k-40*(1-k)*0,14),...lf(.18,-.02,.06*h,-46*h-10,14),...both(5,5,3,10),hp:-5,low:.0,pup:.8,brow:.9*k,beak:.05,sq:.05*hit(b*2,8)}},4));
add('lofi','Lo-fi',76,8,b=>{ // barely moving: a nod, a sway, nearly asleep
  const d=dn(b),x=S(b,8);return{leg:.17-.02*d,roll:4*x,rx:.03*x,yaw:9*x,hp:3+9*d,hr:5*x,...both(12+3*d,30,16+3*d,60),lid:1-.9*on(b,2.6,5.4,.6),low:.55,sq:.025*d,brow:.2}});
add('ambient','Ambient',60,16,b=>{ // floating: wings drift, eyes shut
  const a=S(b,8),c=C(b,8);return{leg:.30+.08*S(b,8,.2),hop:.10+.09*S(b,8),yaw:24*S(b,16),roll:5*a,...lf(.26,0,0,-34),...rf(.26,0,0,-34),...L(74+22*a,20+16*c,86+24*S(b,8,-.1),34),...R(74+22*S(b,8,.12),20-16*c,86+24*S(b,8,.02),34),lid:1,low:.25,hp:-6+5*c,hr:6*a,brow:.7}});
// ---- idle: a 48 second day in the life. Blinks are added on top by the player
const gl=(b,a,z,f=.5)=>on(b,a,z,f);
const idle=t=>{
  const br=S(t,3.8),o={sq:.018*br,leg:.17+.012*br,hp:1.5*br*0,...both(15+2.2*br,22,8+1.5*br,40),lid:.10,brow:.12*br};
  const add=(k,v)=>o[k]=(o[k]??REST[IX[k]])+v;
  // looks around, one ear at a time
  add('gx',-.9*gl(t,2,4.2,.35)+.9*gl(t,4.6,6.6,.35));add('hy',-20*gl(t,2.2,4.3,.7)+22*gl(t,4.8,6.7,.7));add('hr',-9*gl(t,2.6,4.2,.6)+17*gl(t,5.2,6.6,.5));add('brow',.6*gl(t,5.2,6.6,.4));
  // weight from foot to foot
  const w=gl(t,8,10,.8)-gl(t,10.4,12.2,.8);add('rx',.09*w);add('roll',5*w);add('Rz',.10*max(0,-w)*0);
  // preen under a wing
  const p=gl(t,13.4,18,.8),nib=S(t,.32)*gl(t,14.2,17.6,.4);add('rA',62*p);add('rB',70*p);add('hy',46*p);add('hp',22*p+5*nib);add('hr',14*p);add('lid',1.0*p);add('low',.9*p);add('beak',.22*p*(.5+.5*nib));add('yaw',-14*p);
  // fluff up and shake it out
  const f=gl(t,19.2,21,.35),sh=S(t,.13)*gl(t,19.5,20.8,.25);add('yaw',13*sh);add('hr',9*sh);add('sq',-.05*f);add('lA',16*f);add('rA',16*f);add('lid',1*f);add('low',1*f);
  // hears something: the head goes nearly all the way round and back
  const tw=gl(t,24,28,1.1);add('hy',172*E((t-23.6)/1.3)*(1-E((t-27.4)/1.2)));add('leg',.05*tw);add('brow',.7*gl(t,23.2,24.4,.3)+.9*gl(t,28.4,30,.4));add('pup',.14*gl(t,23.2,29.6,.4));
  // a yawn
  const y=gl(t,33,35.4,.9);add('beak',1.0*y);add('lid',.86*y);add('hp',-13*y);add('lA',34*y);add('rA',34*y);add('lB',46*y);add('rB',46*y);add('leg',.12*y);add('sq',-.04*y);
  // nods off, slides over, wakes with a start
  const z=E((t-37.5)/3)*(1-E((t-44.6)/.18)),j=t>44.6?E((t-44.6)/.14)*Math.exp(-(t-44.6)*2.6)*(1-E((t-47)/.9)):0;add('lid',1*z);add('zz',E((t-40)/1.2)*(1-E((t-44.4)/.2)));add('hp',15*z+3*S(t,2.4)*z);add('roll',9*E((t-40)/4)*z);add('hr',12*z);add('hop',.20*max(0,sin(PI*min(1,max(0,(t-44.6)/.3)))));add('lA',70*j);add('rA',70*j);add('lB',80*j);add('rB',80*j);add('brow',1.3*j);add('pup',-.3*j);add('hy',14*sin((t-44.6)*9)*j);
  o.lid=min(1,o.lid);return o};
add('idle','Just hanging out',60,48,idle);
// ---- player
const HOLD=Object.keys(D);
window.MOVES=D;window.MOVELIST=HOLD.filter(k=>k!=='idle');
window.pose=(id,b,out)=>{const d=D[id],p=d.f(((b%d.len)+d.len)%d.len);out.set(REST);for(const k in p){const i=IX[k];if(i===undefined)throw'no joint '+k;out[i]=p[k]}if(id!=='idle')out[IX.yaw]*=1;return out};
}
