// Not under the MIT licence. See LICENSE-OWL.md.
// Ruru, drawn live. One small picture, one list of triangles a frame, painted back to front (no depth buffer needed).
// Space: x to the viewer's right, y away from the viewer, z up. The same maths runs in the app.
const CH='rx ry hop leg sq yaw pitch roll hy hp hr lA lF lB lG rA rF rB rG lx lf lz lt lp Rx Rf Rz Rt Rp lid low gx gy pup brow bang beak wl wr zz'.split(' '),IX=Object.fromEntries(CH.map((c,i)=>[c,i])),NC=CH.length;
// wings: A,F = upper arm up from hanging (deg) and swung forward (deg); B,G = the same for the forearm. feet: x out, f forward, z up, t toes out, p toes up
const REST=new Float32Array(NC);{const s=(o)=>{for(const k in o)REST[IX[k]]=o[k]};s({leg:.17,lA:16,lF:20,lB:8,lG:40,rA:16,rF:20,rB:8,rG:40,lx:.36,Rx:.36,lt:8,Rt:8,pup:1})}
const EA=1.24,EB=1.08,EC=1.20,DEG=Math.PI/180;
function rnd(seed){let s=seed|0;return()=>{s=s+0x6D2B79F5|0;let t=Math.imul(s^s>>>15,1|s);t=t+Math.imul(t^t>>>7,61|t)^t;return((t^t>>>14)>>>0)/4294967296}}
// fur: one little tile per layer, each showing a cut through the same hairs a bit higher up
function furTiles(T,n){
  const R=rnd(7),out=[],hairs=[],cl=[];for(let i=0;i<20;i++)cl.push([R(),R()]);
  const g=17;for(let i=0;i<g*g;i++){const x=(i%g+R())/g,y=((i/g|0)+R())/g;let b=9,bx=0,by=0;for(const c of cl){let dx=c[0]-x,dy=c[1]-y;dx-=Math.round(dx);dy-=Math.round(dy);const d=dx*dx+dy*dy;if(d<b){b=d;bx=dx;by=dy}}hairs.push([x,y,bx,by,.45+.55*Math.sqrt(R()),.62+.38*R(),.8+.4*R()])}
  for(let l=0;l<n;l++){
    const a=new Uint8Array(T*T),c=new Uint8Array(T*T),h=l/(n-1);
    if(!l){a.fill(255);c.fill(235);out.push([a,c]);continue}
    for(const s of hairs){if(h>s[4])continue;const k=.62*h*h,r=(.052*s[6]*Math.pow(1-h/s[4]*.86,.8))*T,x=(s[0]+s[2]*k)*T,y=(s[1]+s[3]*k)*T,m=Math.ceil(r+1);
      for(let j=-m;j<=m;j++)for(let i=-m;i<=m;i++){const px=Math.floor(x)+i,py=Math.floor(y)+j,d=Math.hypot(px+.5-x,py+.5-y),v=Math.max(0,Math.min(1,r-d+.5))*255;if(v<=0)continue;const q=((py%T+T)%T)*T+(px%T+T)%T;if(v>=a[q]){a[q]=v;c[q]=s[5]*255}}}
    out.push([a,c]);
  }return out;
}
function Owl(opt){
  const o=this,S=o.shells=opt.shells||12,T=o.tile=opt.tile||96,MV=60000,MI=200000;
  o.pos=new Float32Array(MV*2);o.uv=new Float32Array(MV*2);o.col=new Uint8Array(MV*4);o.idx=new Uint16Array(MI);o.nv=0;o.ni=0;o.eyes='amber';
  const TG=T+4,per=Math.floor(512/TG);o.H=256+Math.ceil(S/per)*TG;const tileAt=l=>[(l%per)*TG+2,256+(l/per|0)*TG+2];
  o.tiles=()=>furTiles(T,S).map((t,l)=>({x:tileAt(l)[0]-2,y:tileAt(l)[1]-2,w:TG,a:t[0],c:t[1]})); // tile pixels wrap into a 2 px edge
  let pos=o.pos,uv=o.uv,col=o.col,idx=o.idx,U=100,X0=0,Y0=0;
  // ---- small maths
  const id=()=>[1,0,0,0,1,0,0,0,1,0,0,0];
  const mul=(a,b)=>{const r=new Array(12);for(let i=0;i<3;i++){for(let j=0;j<3;j++)r[i*3+j]=a[i*3]*b[j]+a[i*3+1]*b[3+j]+a[i*3+2]*b[6+j];r[9+i]=a[i*3]*b[9]+a[i*3+1]*b[10]+a[i*3+2]*b[11]+a[9+i]}return r};
  const rot=(p,r,y)=>{p*=DEG;r*=DEG;y*=DEG;const cx=Math.cos(p),sx=Math.sin(p),cy=Math.cos(r),sy=Math.sin(r),cz=Math.cos(y),sz=Math.sin(y);return mul([cz,-sz,0,sz,cz,0,0,0,1,0,0,0],mul([1,0,0,0,cx,-sx,0,sx,cx,0,0,0],[cy,0,sy,0,1,0,-sy,0,cy,0,0,0]))};
  const scl=(x,y,z)=>[x,0,0,0,y,0,0,0,z,0,0,0],mov=(x,y,z)=>[1,0,0,0,1,0,0,0,1,x,y,z];
  const pt=(m,x,y,z)=>[m[0]*x+m[1]*y+m[2]*z+m[9],m[3]*x+m[4]*y+m[5]*z+m[10],m[6]*x+m[7]*y+m[8]*z+m[11]];
  const vec=(m,x,y,z)=>[m[0]*x+m[1]*y+m[2]*z,m[3]*x+m[4]*y+m[5]*z,m[6]*x+m[7]*y+m[8]*z];
  const cof=m=>[m[4]*m[8]-m[5]*m[7],m[5]*m[6]-m[3]*m[8],m[3]*m[7]-m[4]*m[6],m[2]*m[7]-m[1]*m[8],m[0]*m[8]-m[2]*m[6],m[1]*m[6]-m[0]*m[7],m[1]*m[5]-m[2]*m[4],m[2]*m[3]-m[0]*m[5],m[0]*m[4]-m[1]*m[3],0,0,0];
  const nrm=v=>{const l=Math.hypot(v[0],v[1],v[2])||1;return[v[0]/l,v[1]/l,v[2]/l]},crs=(a,b)=>[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]],ss=(a,b,v)=>{v=Math.max(0,Math.min(1,(v-a)/(b-a)));return v*v*(3-2*v)},mix=(a,b,t)=>a+(b-a)*t;
  const face=(nx,ny,nz)=>-ny*.9956+.0936*nz; // how much a surface looks at the viewer
  const lc=[0,0,0];
  function light(k,nx,ny,nz){ // fur colour for a direction, read from the baked balls
    const t=LIGHT[k];let a=nx,b=nz*.9956+.0936*ny;const f=face(nx,ny,nz),l=Math.hypot(a,b);if(f<.12&&l>0){a/=l/.99;b/=l/.99}
    const x=Math.max(0,Math.min(15.999,(a*.93*.5+.5)*16)),y=Math.max(0,Math.min(15.999,(.5-b*.93*.5)*16)),i=x|0,j=y|0,u=x-i,v=y-j,q=(j*17+i)*3;
    for(let c=0;c<3;c++)lc[c]=(t[q+c]*(1-u)+t[q+3+c]*u)*(1-v)+(t[q+51+c]*(1-u)+t[q+54+c]*u)*v;return lc;
  }
  function vert(x,y,z,u,v,r,g,b,a){const i=o.nv++,s=17/(17+y);pos[i*2]=X0+x*s*U;pos[i*2+1]=Y0-((z-1.6)*s+1.6)*U;uv[i*2]=u;uv[i*2+1]=v;col[i*4]=r;col[i*4+1]=g;col[i*4+2]=b;col[i*4+3]=a;return i}
  function tri(a,b,c){idx[o.ni++]=a;idx[o.ni++]=b;idx[o.ni++]=c}
  // ---- furry surfaces: a grid of n x m quads; every 4 x 4 quads carry one tile
  const nn=new Float32Array(8000),pp=new Float32Array(8000),gg=new Float32Array(8000),cc=new Float32Array(8000);
  // f(i,j,out): out = x,y,z, nx,ny,nz, r,g,b, alpha, length
  const Q=4,V=new Float32Array(11),FIN=RECT.fin;
  function fur(n,m,f,layers,cut,droop,faces=1,fins=1){
    const W=n+1,M1=m+1,cnt=W*M1,step=(S-1)/(layers-1);
    for(let c=0,k=0;c<faces;c++)for(let j=0;j<=m;j++)for(let i=0;i<=n;i++,k++){f(i,j,V,c);const nx=V[3],ny=V[4],nz=V[5],L=V[10];nn[k]=face(nx,ny,nz);pp[k*3]=V[0];pp[k*3+1]=V[1];pp[k*3+2]=V[2];
      // hairs sag down along the skin and trail behind the movement
      let gx=o.wind[0],gy=o.wind[1],gz=o.wind[2]-droop;const d=gx*nx+gy*ny+gz*nz;gx-=d*nx;gy-=d*ny;gz-=d*nz;
      gg[k*6]=nx*L;gg[k*6+1]=ny*L;gg[k*6+2]=nz*L;gg[k*6+3]=gx*L;gg[k*6+4]=gy*L;gg[k*6+5]=gz*L;cc[k*4]=V[6];cc[k*4+1]=V[7];cc[k*4+2]=V[8];cc[k*4+3]=V[9]}
    // hairs standing up along the outline
    const fin=(a,b)=>{if((nn[a]>0)===(nn[b]>0)){if(Math.min(Math.abs(nn[a]),Math.abs(nn[b]))>.16)return}const al=Math.min(cc[a*4+3],cc[b*4+3]);if(al<.5)return;
      const u=FIN[0]+((a*37)%4)*FIN[2]/4,w=FIN[2]/4,q=o.nv,e=.92;for(const[k,t]of[[a,0],[b,1]]){const g=k*6,x=pp[k*3],y=pp[k*3+1],z=pp[k*3+2],h=1.12;
        const c=(v)=>Math.min(255,v*e*1.18);vert(x-gg[g]*.3,y-gg[g+1]*.3,z-gg[g+2]*.3,u+t*w,FIN[1]+FIN[3]-1,c(cc[k*4]),c(cc[k*4+1]),c(cc[k*4+2]),255);
        vert(x+gg[g]*h+gg[g+3],y+gg[g+1]*h+gg[g+4],z+gg[g+2]*h+gg[g+5],u+t*w,FIN[1]+1,c(cc[k*4]),c(cc[k*4+1]),c(cc[k*4+2]),255)}tri(q,q+1,q+2);tri(q+1,q+3,q+2)};
    if(fins)for(let c=0;c<faces;c++){const O=c*cnt;for(let j=0;j<=m;j++)for(let i=0;i<=n;i++){const k=O+j*W+i;if(i<n)fin(k,k+1);if(j<m)fin(k,k+W)}}
    for(let l=0;l<layers;l++){
      const h=l/(layers-1),tl=Math.round(l*step),[tx,ty]=tileAt(tl),e=.50+.92*h,lim=l?cut*Math.sqrt(h):0;
      for(let c=0;c<faces;c++)for(let tj=0;tj<m;tj+=Q)for(let ti=0;ti<n;ti+=Q){
        const O=c*cnt;let base=-1;
        for(let j=0;j<Q;j++)for(let i=0;i<Q;i++){const a=O+(tj+j)*W+ti+i;if(Math.max(nn[a],nn[a+1],nn[a+W],nn[a+W+1])<=-lim)continue;
          if(base<0){base=o.nv;for(let j=0;j<=Q;j++)for(let i=0;i<=Q;i++){const k=O+(tj+j)*W+ti+i,a=k*6;vert(pp[k*3]+gg[a]*h+gg[a+3]*h*h,pp[k*3+1]+gg[a+1]*h+gg[a+4]*h*h,pp[k*3+2]+gg[a+2]*h+gg[a+5]*h*h,tx+i*T/Q,ty+j*T/Q,Math.min(255,cc[k*4]*e),Math.min(255,cc[k*4+1]*e),Math.min(255,cc[k*4+2]*e),cc[k*4+3]*255)}}
          const q=base+j*(Q+1)+i;tri(q,q+1,q+Q+1);tri(q+1,q+Q+2,q+Q+1)}
      }}
  }
  // ---- smooth surfaces. ball = name of a baked ball (looked up by direction) or flat picture with its own u,v
  function sheet(n,m,f,ball,o2={}){
    const W=n+1,base=o.nv,r=RECT[ball],cx=r[0]+r[2]/2,cy=r[1]+r[3]/2,rad=r[2]/2*.96,c=o2.c||[255,255,255],al=(o2.a??1)*255,F=nn;
    for(let j=0,k=0;j<=m;j++)for(let i=0;i<=n;i++,k++){f(i,j,V);const nx=V[3],ny=V[4],nz=V[5];F[k]=face(nx,ny,nz);
      let u,v;if(o2.flat){u=cx+V[6]*r[2]/2;v=cy-V[7]*r[3]/2}else{let a=nx,b=nz*.9956+.0936*ny;if(F[k]<0){const l=Math.hypot(a,b)||1;a/=l;b/=l}u=cx+a*rad;v=cy-b*rad}
      vert(V[0],V[1],V[2],u,v,c[0],c[1],c[2],al*(o2.fade?V[9]:1))}
    for(let j=0;j<m;j++)for(let i=0;i<n;i++){const a=j*W+i;if(!o2.two&&Math.max(F[a],F[a+1],F[a+W],F[a+W+1])<=0)continue;tri(base+a,base+a+1,base+a+W);tri(base+a+1,base+a+W+1,base+a+W)}
  }
  const put=(M,N,x,y,z,a,b,c)=>{V[0]=M[0]*x+M[1]*y+M[2]*z+M[9];V[1]=M[3]*x+M[4]*y+M[5]*z+M[10];V[2]=M[6]*x+M[7]*y+M[8]*z+M[11];const p=N[0]*a+N[1]*b+N[2]*c,q=N[3]*a+N[4]*b+N[5]*c,r=N[6]*a+N[7]*b+N[8]*c,l=1/(Math.hypot(p,q,r)||1);V[3]=p*l;V[4]=q*l;V[5]=r*l};
  function ball(M,x,y,z,a,b,c,tex,n=10,m=7,o2){const N=cof(M);sheet(n,m,(i,j)=>{const p=i/n*2*Math.PI,t=j/m*Math.PI,s=Math.sin(t),u=Math.cos(p)*s,v=Math.sin(p)*s,w=Math.cos(t);put(M,N,x+u*a,y+v*b,z+w*c,u/a,v/b,w/c);V[6]=V[7]=0},tex,o2)}
  // a tube through points; r(t) = thickness
  function tube(P,r,tex,n=7,o2){
    const m=P.length-1,D=P.map((p,i)=>nrm([0,1,2].map(k=>P[Math.min(m,i+1)][k]-P[Math.max(0,i-1)][k])));let s=nrm(crs(D[0],Math.abs(D[0][1])<.8?[0,1,0]:[1,0,0]));
    const B=D.map(d=>{const k=s[0]*d[0]+s[1]*d[1]+s[2]*d[2];s=nrm([s[0]-k*d[0],s[1]-k*d[1],s[2]-k*d[2]]);return[s,crs(d,s)]});
    sheet(n,m,(i,j)=>{const a=i/n*2*Math.PI,c=Math.cos(a),e=Math.sin(a),[u,v]=B[j],R=r(j/m);for(let k=0;k<3;k++){const q=u[k]*c+v[k]*e;V[3+k]=q;V[k]=P[j][k]+q*R}V[6]=V[7]=0},tex,o2)}
  // a turned shape round the x axis: prof = [along, radius]
  function turn(M,x,y,z,s,prof,sy,tex,n=18){const N=cof(M),m=prof.length-1;sheet(n,m,(i,j)=>{const a=i/n*2*Math.PI,c=Math.cos(a),e=Math.sin(a),p=prof[Math.max(0,j-1)],q=prof[Math.min(m,j+1)],dx=q[0]-p[0],dr=q[1]-p[1];put(M,N,x+s*prof[j][0],y+c*prof[j][1]*sy,z+e*prof[j][1],-dr*s,c*dx/sy,e*dx)},tex)}
  // ---- the bird
  // body: a cube blown up to a ball, 3 x 3 tiles a side, so the fur is even everywhere
  const BN=12,FACES=[[0,-1,0,1,0,0,0,0,-1],[0,1,0,-1,0,0,0,0,-1],[1,0,0,0,1,0,0,0,-1],[-1,0,0,0,-1,0,0,0,-1],[0,0,1,1,0,0,0,-1,0],[0,0,-1,1,0,0,0,1,0]];
  const unit=FACES.map(F=>{const a=[];for(let j=0;j<=BN;j++)for(let i=0;i<=BN;i++){const u=Math.tan((i/BN*2-1)*Math.PI/4),v=Math.tan((j/BN*2-1)*Math.PI/4);a.push(nrm([F[0]+F[3]*u+F[6]*v,F[1]+F[4]*u+F[7]*v,F[2]+F[5]*u+F[8]*v]))}return a});
  const hemi=(s,t)=>{const x=s*Math.sqrt(1-t*t/2),z=t*Math.sqrt(1-s*s/2);return[x,-Math.sqrt(Math.max(0,1-x*x-z*z)),z]};
  const fy=(x,z)=>-EB*Math.sqrt(Math.max(.02,1-(x/EA)**2-(z/EC)**2));
  let clock=0;o.wind=[0,0,0];const sp=[0,0,0,0,0,0],last=[0,0,0,0,0,0],goo=[[0,0,0,0],[0,0,0,0]];let first=1;
  o.step=function(P,dt){clock+=dt; // loose bits: fur and tuft trail behind, pupils roll
    const b=[P[0]+P[7]*.018+Math.sin(P[5]*DEG)*.1,P[1]+P[6]*-.018,P[2]+P[3]+P[9]*-.004];dt=Math.min(.05,Math.max(.001,dt));if(first){for(let i=0;i<3;i++)last[i]=b[i];first=0}
    for(let i=0;i<3;i++){const v=(b[i]-last[i])/dt;last[i]=b[i];const a=(v-last[3+i])/dt;last[3+i]=v;let n=Math.ceil(dt/.008),h=dt/n;for(;n--;){sp[3+i]+=(-190*sp[i]-15*sp[3+i]-Math.max(-60,Math.min(60,a))*1.0)*h;sp[i]+=sp[3+i]*h}sp[i]=Math.max(-1.1,Math.min(1.1,sp[i]));o.wind[i]=sp[i]*1.5}
    for(let e=0;e<2;e++){const g=goo[e],k=e?1:-1;let n=Math.ceil(dt/.008),h=dt/n;for(;n--;){g[2]+=(-120*g[0]-9*g[2]+sp[0]*150*(1+.15*k))*h;g[3]+=(-120*g[1]-9*g[3]+sp[2]*170*(1-.12*k))*h;g[0]+=g[2]*h;g[1]+=g[3]*h}}
  };
  o.draw=function(P,view){
    U=view.u;X0=view.x;Y0=view.y;o.nv=o.ni=0;const p=k=>P[IX[k]],sq=p('sq'),sx=1+sq*.55,sz=1-sq,wn=o.wind;
    const up=1.24+p('leg')+p('hop'),R=rot(p('pitch'),p('roll'),p('yaw')),pv=vec(R,0,0,-.9);let B=mul(R,scl(sx,sx,sz));B[9]=p('rx')-pv[0];B[10]=p('ry')-pv[1];B[11]=up-(1-sz)*.9-.9-pv[2];{const lowest=B[11]-Math.hypot(B[6]*EA,B[7]*EB,B[8]*EC);if(lowest<.07)B[11]+=.07-lowest}
    const NB=cof(B),q=mul(B,mul(scl(EA,EB,EC),mul(rot(p('hp'),p('hr'),p('hy')),scl(1/EA,1/EB,1/EC)))),HD=q,NH=cof(HD);
    // is a place on the body (in the body's own space) on the near side?
    const iv=nrm([(-B[3]+.0936*B[6])*EA,(-B[4]+.0936*B[7])*EB,(-B[5]+.0936*B[8])*EC]);
    const C=[B[9],B[10],B[11]],det=B[0]*NB[0]+B[1]*NB[1]+B[2]*NB[2];
    const near=w=>{const d=[w[0]-C[0],w[1]-C[1],w[2]-C[2]];let r=0;for(let k=0;k<3;k++)r+=(NB[k]*d[0]+NB[3+k]*d[1]+NB[6+k]*d[2])/det/[EA,EB,EC][k]*iv[k];return r};
    // ---- nothing may cut into anything else: soft shapes (body, cups, band, eyes, beak) push the wings and feet out of the way
    const CZ=.14,HR=rot(p('hp'),p('hr'),p('hy')),es=[EA,EB,EC],toHead=q=>{const a=q[0]/EA,b=q[1]/EB,c=q[2]/EC;return[(HR[0]*a+HR[3]*b+HR[6]*c)*EA,(HR[1]*a+HR[4]*b+HR[7]*c)*EB,(HR[2]*a+HR[5]*b+HR[8]*c)*EC]},toBody=q=>{const a=q[0]/EA,b=q[1]/EB,c=q[2]/EC;return[(HR[0]*a+HR[1]*b+HR[2]*c)*EA,(HR[3]*a+HR[4]*b+HR[5]*c)*EB,(HR[6]*a+HR[7]*b+HR[8]*c)*EC]};
    // each: head space?, middle, half sizes, and how much of the wing's own thickness counts
    const SOFT=[[0,0,0,0,EA,EB,EC,1],[1,1.38,0,CZ,.24,.38,.47,1],[1,-1.38,0,CZ,.24,.38,.47,1],[1,0,0,.10,1.50,.10,1.35,1],[1,.485,fy(.485,.13)+.02,.13,.50,.27,.50,1],[1,-.485,fy(.485,.13)+.02,.13,.50,.27,.50,1],[1,0,fy(0,-.1)-.10,-.14,.17,.28,.20,1]];
    // moves q out of every soft shape by r, and gives the direction of the nearest one (for laying the wing flat on it)
    const clear=(q,r0,n,rc=r0)=>{let W=0;if(n)n[0]=n[1]=n[2]=0;for(let it=0;it<3;it++)for(let i=0;i<7;i++){const c=SOFT[i],r=i===1||i===2?rc:r0,h=c[0]?toHead(q):[q[0],q[1],q[2]],a=h[0]-c[1],b=h[1]-c[2],d=h[2]-c[3];if(i===3&&d<-.1)continue;const X=c[4]+r,Y=c[5]+r,Z=c[6]+r,k=Math.sqrt(a*a/X/X+b*b/Y/Y+d*d/Z/Z)||1e-3;
      if(n&&it===2){const w=ss(1.45,1.02,k);if(w>0){let g=[a/X/X,b/Y/Y,d/Z/Z];const l=Math.hypot(...g)||1;if(c[0])g=toBody(g);for(let j=0;j<3;j++)n[j]+=g[j]/l*w;W=Math.max(W,w)}}
      if(k<1){h[0]=c[1]+a/k;h[1]=c[2]+b/k;h[2]=c[3]+d/k;const v=c[0]?toBody(h):h;q[0]=v[0];q[1]=v[1];q[2]=v[2]}}return W};
    const jobs=[],job=(front,key,f)=>jobs.push([front,key,f]);
    // shadow on the floor
    const gx=p('rx'),gy=p('ry'),hh=Math.max(0,p('hop')),sw=1.25/(1+hh*.7);
    sheet(1,1,(i,j)=>{V[0]=gx+(i*2-1)*sw*1.15;V[1]=gy+(1-j*2)*sw*1.5;V[2]=.0;V[3]=0;V[4]=-1;V[5]=0;V[6]=i*2-1;V[7]=1-j*2},'blob',{flat:1,two:1,c:[0,0,0],a:.85/(1+hh*1.4)});
    // body
    job(0,-99,()=>0);
    const body=()=>{{fur(BN,BN,(i,j,_,k)=>{const d=unit[k][j*(BN+1)+i],x=d[0],y=d[1],z=d[2];put(B,NB,x*EA,y*EB,z*EC,x/EA,y/EB,z/EC);const c=light('f',V[3],V[4],V[5]),m=1+.13*Math.sin(x*7+z*5)*Math.sin(z*9-y*6+1)-.10*ss(.2,-1,z);V[6]=c[0]*m*1.16;V[7]=c[1]*m*1.13;V[8]=c[2]*m*1.10;V[9]=1;V[10]=.15+.03*ss(.3,-.6,z)},S,.35,.55,6)}
      // belly: a cream bib lying on the body
      fur(12,8,(i,j)=>{const u=i/6-1,v=j/4-1,az=u*1.02,el=-.76+v*-.60,x=Math.sin(az)*Math.cos(el),y=-Math.cos(az)*Math.cos(el),z=Math.sin(el),r=Math.hypot(u,v*(v<0?1:.9)),f=1.025+.05*ss(1,.2,r);put(B,NB,x*EA*f,y*EB*f,z*EC*f,x/EA,y/EB,z/EC);const c=light('b',V[3],V[4],V[5]),m=1-.10*ss(-.5,-1,z);V[6]=c[0]*m*1.08;V[7]=c[1]*m*1.05;V[8]=c[2]*m;V[9]=ss(1.0,.78,r);V[10]=.14},Math.max(5,S*.8|0),.35,.6)};
    // face
    const inB=w=>{const d=[w[0]-C[0],w[1]-C[1],w[2]-C[2]];return[0,1,2].map(k=>(NB[k]*d[0]+NB[3+k]*d[1]+NB[6+k]*d[2])/det)},feet=[-1,1].map(s=>{const n=s<0?'l':'R',w=p('yaw')*DEG,c=Math.cos(w),e=Math.sin(w),x=s*p(n+'x'),f=p(n+'f');return[p('rx')+x*c+f*e,p('ry')+x*e-f*c,p(n+'z')+p('hop')+.075]});
    {const d=[0,1,2].map(k=>feet[1][k]-feet[0][k]),w=p('yaw')*DEG,c=Math.cos(w),e=Math.sin(w),a=d[0]*c+d[1]*e,b=-d[0]*e+d[1]*c,h=Math.hypot(a/.36,b/.62,d[2]/.24);if(h<1){const g=(1/Math.max(h,.3)-1)*.5,u=Math.abs(a)<.02?.18:a*g,v=b*g;feet.forEach((q,i)=>{const m=i?1:-1;q[0]+=m*(u*c-v*e);q[1]+=m*(u*e+v*c)})}}
    feet.forEach((q,i)=>{const pt0=p((i?'R':'l')+'p')*DEG,drop=.075+Math.max(0,-Math.sin(pt0)*.36,Math.sin(pt0)*.27);if(q[2]<drop)q[2]=drop;for(let r=0;r<2;r++)for(const [f,z] of[[0,.02],[.26,0],[-.2,.05]]){const w=p('yaw')*DEG,t=[q[0]+f*Math.sin(w),q[1]-f*Math.cos(w),q[2]+z+f*Math.sin(pt0)],v=inB(t),X=EA+.09,Y=EB+.12,Z=EC+.05,k=Math.sqrt(v[0]*v[0]/X/X+v[1]*v[1]/Y/Y+v[2]*v[2]/Z/Z);if(k<1){const o2=pt(B,v[0]/k,v[1]/k,v[2]/k);for(let j=0;j<3;j++)q[j]+=o2[j]-t[j];if(q[2]<drop)q[2]=drop}}});
    for(const s of[-1,1]){
      const x=s*.485,z=.13,E=mul(HD,mul(mov(x,fy(x,z)+.02,z),rot(-5,0,s*19))),NE=cof(E),c=pt(E,0,-.1,0),lid=Math.max(0,Math.min(1,p('lid')+p(s<0?'wl':'wr'))),low=Math.max(0,Math.min(1,Math.pow(Math.max(0,p('low')),1.9)+.75*p(s<0?'wl':'wr')));
      job(near(c)>0?1:-1,c[1]+.3,()=>{
        fur(4,4,(i,j)=>{const h=hemi(i/2-1,1-j/2);put(E,NE,h[0]*.63,.07+h[1]*.2,h[2]*.62,h[0]/.63,h[1]/.2,h[2]/.62);const c=light('d',V[3],V[4],V[5]);V[6]=c[0]*1.25;V[7]=c[1]*1.2;V[8]=c[2]*1.15;V[9]=1;V[10]=.07},Math.max(4,S/3|0),.35,.4)});
      job(near(c)>0?1:-1,c[1],()=>{
        const r0=.475,dp=.20,Y=(a,b,k=1)=>-.05-dp*k*Math.sqrt(Math.max(0,1-(a*a+b*b)/(r0*r0*k*k))),cap=(tex,cx,cz,rr,k,o2)=>sheet(18,4,(i,j)=>{const a=i/18*2*Math.PI,u=Math.cos(a)*j/4,v=Math.sin(a)*j/4;let X=cx+u*rr,Z=cz+v*rr;const l=Math.hypot(X,Z),mx=r0*.985;if(l>mx){X*=mx/l;Z*=mx/l}const y=Y(X,Z,k);put(E,NE,X,y,Z,X/(r0*r0),(y+.05)/(dp*dp),Z/(r0*r0));V[6]=u;V[7]=v},tex,o2);
        const K=o.eyes==='googly'?{t:'white',p:.215,g:1.5,sp:.16}:o.eyes==='button'?{t:'amber',p:.40,g:.35,sp:.0}:{t:'amber',p:.275,g:.8,sp:-.045};
        if(lid<.97){cap(K.t,0,0,r0,1,{flat:1});
          const g=goo[s<0?0:1],pr=K.p*p('pup'),mx=r0-pr*.92;let X=p('gx')*.2+s*K.sp+g[0]*K.g,Z=p('gy')*.2+(s<0?.012:-.02)+g[1]*K.g;const l=Math.hypot(X,Z);if(l>mx){X*=mx/l;Z*=mx/l}
          cap('dot',X,Z,pr,1.012,{flat:1,c:[16,10,8]});cap('dot',X*.6-.27*pr/.255*.55,Z*.6+.30*pr/.255*.55,Math.max(.045,pr*.27),1.02,{flat:1,c:[255,252,246]});
          cap('gls',0,0,r0,1.03,{a:.35})}
        // lids: top comes down, bottom pushes up, they meet on a line that smiles when the bottom one is up
        const k=1.075,rr=r0*1.04,edge=a=>Math.sqrt(Math.max(0,rr*rr-a*a)),meet=a=>mix(-.20+.75*a*a,.13-1.15*a*a,Math.min(1,low*1.2)),tl=s*.12*(1-lid),
          T1=a=>mix(edge(a)*1.0,Math.max(-edge(a),Math.min(edge(a),meet(a)+tl*a)),lid),B1=a=>mix(-edge(a),Math.max(-edge(a),Math.min(edge(a),meet(a))),Math.max(low,Math.pow(lid,5)));
        const strip=(lo,hi)=>sheet(14,5,(i,j)=>{const a=(i/14*2-1)*rr*.999,b=mix(hi(a),lo(a),j/5),y=Y(a,b,k);put(E,NE,a,y,b,a/(rr*rr),(y+.05)/(dp*dp),b/(rr*rr))},'lid');
        const line=(f,w)=>{const L=[];for(let i=0;i<=14;i++){const a=(i/14*2-1)*rr*.93;L.push(pt(E,a,Y(a,f(a),k)-.012,f(a)))}tube(L,t=>w*(.35+.65*Math.sin(Math.PI*t)),'flat',5,{flat:1,c:[38,18,10]})};
        if(low>.02||lid>.5){strip(a=>-edge(a),B1)}if(lid>.01){strip(T1,edge)}
        if(lid>.6)line(meet,.030*Math.min(1,(lid-.6)*4));else{if(lid>.01)line(T1,.017);if(low>.05)line(B1,.013)}
      });
      // brow: a soft cream feather with two loose ends
      const br=p('brow'),ba=p('bang');const bm=mul(HD,mul(mov(s*.56,0,.80+br*.16),rot(0,s*ba*-22,0))),bp=(a,b,o3)=>{const L=[];for(let i=0;i<=8;i++){const t=i/8,u=mix(mix(a[0],b[0],t),mix(b[0],o3[0],t),t),v=mix(mix(a[1],b[1],t),mix(b[1],o3[1],t),t);L.push(pt(bm,s*(u-.56),fy(u,v+br*.1)-.15,v-.80))}return L},bc=pt(bm,0,-1,0);
      const bw2=ss(.0,.25,near(bc));if(bw2>.04)job(near(bc)>0?1:-1,bc[1]-.05,()=>{tube(bp([.20,.90],[.56,1.13],[.98,.73]),t=>bw2*(.018+.062*Math.pow(Math.sin(Math.PI*Math.min(1,.12+t*.88)),.8)),'cream',8);tube(bp([.5,.97],[.84,1.0],[1.09,.86]),t=>bw2*.045*Math.sin(Math.PI*Math.min(1,.15+t*.84)),'cream',6)});
      // cheek
      const cx=s*.86,cz=-.36,cn=nrm([cx/EA/EA,fy(cx,cz)/EB/EB,cz/EC/EC]),cw=pt(HD,cx,fy(cx,cz),cz);
      job(near(cw)>.1?1:-2,cw[1]+.5,()=>{if(near(cw)<=.1)return;sheet(4,4,(i,j)=>{const a=cx+(i/2-1)*.25,b=cz+(1-j/2)*.17;put(HD,NH,a+cn[0]*.13,fy(a,b)+cn[1]*.13,b+cn[2]*.13,a/EA/EA,fy(a,b)/EB/EB,b/EC/EC);V[6]=i/2-1;V[7]=1-j/2},'blob',{flat:1,c:[255,112,84],a:.62})});
      // headphones: cup
      const HP=mul(HD,[.88,0,0,0,.90,0,0,0,.90,s*.139,0,CZ-.072]),w=pt(HP,s*1.45,0,.08),cn2=vec(HP,s,0,0),out=face(...nrm(cn2))>0;
      job(near(w)>0?1:-1,w[1],()=>{const L=[()=>turn(HP,0,0,.08,s,[[1.16,.05],[1.17,.40],[1.21,.49],[1.30,.52],[1.38,.49],[1.42,.40]],.80,'pad'),()=>turn(HP,0,0,.08,s,[[1.37,.38],[1.38,.46],[1.42,.50],[1.55,.50],[1.60,.47],[1.625,.40],[1.63,.001]],.80,'blk',20),()=>turn(HP,0,0,.08,s,[[1.62,.34],[1.65,.33],[1.655,.29],[1.64,.28]],.80,'sil',20),()=>turn(HP,0,0,.08,s,[[1.625,.27],[1.655,.24],[1.665,.12],[1.667,.001]],.80,'blk',16)];(out?L:L.reverse()).forEach(f=>f());ball(HP,s*1.50,-.385,.10,.06,.035,.07,'flat',8,5,{flat:1,c:[255,190,60]})});
      // wing
      const dir=(A,F)=>{A*=DEG;F*=DEG;return[Math.sin(A)*Math.cos(F)*s,-Math.sin(A)*Math.sin(F),-Math.cos(A)]},n=s<0?'l':'r',vee=a=>a>105?105+(a-105)*.55:a,d1=dir(vee(p(n+'A')),p(n+'F')),d2=dir(vee(p(n+'B')),p(n+'G')),sh=[s*1.10,-.05,-.42],l1=mix(.36,.66,ss(15,80,p(n+'A'))),l2=mix(.34,.64,ss(15,90,p(n+'B')))+.16*ss(100,150,p(n+'B')),el=[0,1,2].map(k=>sh[k]+d1[k]*l1),ha=[0,1,2].map(k=>el[k]+d2[k]*l2),RB=mul(B,scl(1,1,1));
      const wp=[],wd=[],wn2=[],ww=[],WM=8,wide=t=>.11+.23*Math.pow(Math.sin(Math.PI*Math.min(1,.10+t*.80)),.8),thick=t=>.08+.13*Math.sin(Math.PI*Math.min(1,.18+t*.72));for(let i=0;i<=WM;i++){const t=i/WM,a=[];for(let k=0;k<3;k++){const m=(sh[k]+ha[k])/2,c=el[k]+(el[k]-m)*.55;a.push((1-t)*(1-t)*sh[k]+2*t*(1-t)*c+t*t*ha[k])}wp.push(a)}
      // lay it round whatever is in the way, then ease out the kinks
      const lay=()=>{for(let i=1;i<=WM;i++){const v=[0,0,0];ww[i]=clear(wp[i],thick(i/WM)*.8+.05,v,wide(i/WM)*.9);wn2[i]=v}ww[0]=ww[1];wn2[0]=wn2[1]};lay();for(let r=0;r<2;r++){for(let i=1;i<WM;i++)for(let k=0;k<3;k++)wp[i][k]=wp[i][k]*.5+(wp[i-1][k]+wp[i+1][k])*.25;lay()}
      for(let i=0;i<=WM;i++){const a=wp[Math.max(0,i-1)],b=wp[Math.min(WM,i+1)];wd.push(nrm([b[0]-a[0],b[1]-a[1],b[2]-a[2]]))}
      const wb=wd.map((d,i)=>{const up=1-d[2]*d[2],f=crs(d,[0,-1,0]);let y=[0,s,0];const q=Math.max(ss(.15,.75,up),ss(-.3,.4,d[2])),v=[mix(y[0],f[0]*-1,q),mix(y[1],f[1]*-1,q),mix(y[2],f[2]*-1,q)];
        let c=crs(d,nrm(wn2[i]));const e=c[0]*v[0]+c[1]*v[1]+c[2]*v[2]<0?-1:1,g=ww[i];for(let k=0;k<3;k++)v[k]=mix(v[k],c[k]*e,g);const k=v[0]*d[0]+v[1]*d[1]+v[2]*d[2];return nrm([v[0]-k*d[0],v[1]-k*d[1],v[2]-k*d[2]])}),wt=wd.map((d,i)=>crs(d,wb[i]));
      const hw=pt(RB,...wp[WM]),ew=pt(RB,...wp[WM>>1]),wnear=(near(hw)+near(ew))/2,cA=s;
      const lob=(b0,sp0,len,w0)=>{const e=wp[WM],d=wd[WM],b=wb[WM];const P2=[];for(let i=0;i<=5;i++){const t=i/5;const v=[0,1,2].map(k=>wp[WM-1][k]+b[k]*b0+(d[k]+b[k]*sp0)*len*t);clear(v,.11,null,.2);P2.push(v)}return P2};
      job(wnear>.02?1:-1,Math.min(hw[1],ew[1]),()=>{
        const F2=()=>[[-.15,-.42,.30],[.15,.42,.30],[0,0,.40]].forEach(([b0,k,len])=>{const L=lob(b0,k,len);const Lw=L.map(v=>pt(RB,...v)),bb=nrm(vec(RB,...wb[WM])),tt=nrm(vec(RB,...wt[WM]));
          fur(4,4,(i,j)=>{const a=i/4*2*Math.PI,c=Math.cos(a),e=Math.sin(a),t=j/4,r=.155*Math.pow(Math.sin(Math.PI*Math.min(1,.30+t*.69)),.7),i2=Math.min(5,t*5),i0=Math.min(4,i2|0),fr=i2-i0;for(let k=0;k<3;k++){V[k]=mix(Lw[i0][k],Lw[i0+1][k],fr)+bb[k]*c*r+tt[k]*e*r*.62;V[3+k]=bb[k]*c+tt[k]*e*2}const q=nrm([V[3],V[4],V[5]]);V[3]=q[0];V[4]=q[1];V[5]=q[2];const g=light('w',...q),m=1.05+.35*t;V[6]=g[0]*m;V[7]=g[1]*m;V[8]=g[2]*m;V[9]=1;V[10]=.05},4,.5,.3)});
        const W2=()=>{const N=cof(RB);fur(8,WM,(i,j)=>{const a=i/8*2*Math.PI,c=Math.cos(a),e=Math.sin(a),t=j/WM,w=wide(t),h=thick(t),b=wb[j],tt=wt[j],o1=wp[j];put(RB,N,o1[0]+b[0]*c*w+tt[0]*e*h,o1[1]+b[1]*c*w+tt[1]*e*h,o1[2]+b[2]*c*w+tt[2]*e*h,b[0]*c/w+tt[0]*e/h,b[1]*c/w+tt[1]*e/h,b[2]*c/w+tt[2]*e/h);const g=light('w',V[3],V[4],V[5]),m=1.12+.12*Math.sin(t*16);V[6]=g[0]*m;V[7]=g[1]*m;V[8]=g[2]*m;V[9]=1;V[10]=.085},Math.max(4,S/2|0),.5,.45)};
        F2();W2()});
      // leg: fluffy thigh, thin shank, big foot. Feet stay with the floor, not the body
      const n2=s<0?'l':'R',yw=p('yaw')*DEG,cy=Math.cos(yw),syw=Math.sin(yw),fx=s*p(n2+'x'),ff=p(n2+'f'),fz=p(n2+'z')+p('hop'),fp=feet[s<0?0:1];
      const pit=p(n2+'p'),FM=mul(mov(...fp),rot(-pit,0,p('yaw')+s*p(n2+'t'))),an=pt(FM,0,.10,.07),hip=pt(B,s*.40,-.16,-.88),fwd=vec(FM,0,-1,0),D=[an[0]-hip[0],an[1]-hip[1],an[2]-hip[2]],dl=Math.hypot(...D),TL=Math.max(dl*1.015,(.34+p('leg'))*1.10),hb=Math.sqrt(Math.max(0,TL*TL-dl*dl))/2;
      const u=D.map(v=>v/(dl||1)),bf=nrm([fwd[0]+0,fwd[1],.25]),kk=bf[0]*u[0]+bf[1]*u[1]+bf[2]*u[2],bn=nrm([bf[0]-kk*u[0],bf[1]-kk*u[1],bf[2]-kk*u[2]]),kn=[0,1,2].map(k=>hip[k]+D[k]*.5+bn[k]*hb);{const v=inB(kn),k=Math.hypot(v[0]/(EA+.02),v[1]/(EB+.02),v[2]/(EC+.02));if(k<1&&k>.2){const q=pt(B,v[0]/k,v[1]/k,v[2]/k);for(let j=0;j<3;j++)kn[j]=q[j]}}
      const nk=near(kn),nf=near(fp),fr=(nk>.42||nf>.62)?1:-1;
      job(fr,Math.min(kn[1],fp[1]),()=>{
        const thigh=()=>{const e=[0,1,2].map(k=>mix(hip[k],kn[k],1.02)),d=nrm([0,1,2].map(k=>e[k]-hip[k]));let a=nrm(crs(d,Math.abs(d[1])<.8?[0,1,0]:[1,0,0])),b=crs(d,a);fur(8,4,(i,j)=>{const q=i/8*2*Math.PI,c=Math.cos(q),z=Math.sin(q),t=[0,.4,.75,.97,1][j],r=j>3?.012:mix(.215,.10,Math.pow(t,.8));for(let k=0;k<3;k++){V[3+k]=a[k]*c+b[k]*z;V[k]=mix(hip[k],e[k],t)+V[3+k]*r}const g=light('f',V[3],V[4],V[5]);if(j>3)for(let k=0;k<3;k++)V[3+k]=d[k];V[6]=g[0]*1.1;V[7]=g[1]*1.08;V[8]=g[2]*1.05;V[9]=1;V[10]=.10},Math.max(4,S/2|0),.5,.5)};
        const shank=()=>{tube([kn,[0,1,2].map(k=>mix(kn[k],an[k],.33)),[0,1,2].map(k=>mix(kn[k],an[k],.66)),an],t=>.062-.008*Math.sin(Math.PI*t),'foot',8)};
        const foot=()=>{const NF=0;const t=[()=>ball(FM,0,.17,.02,.065,.13,.055,'foot',8,5),()=>ball(FM,0,.06,.045,.12,.13,.075,'foot',10,6),...[-1,1,0].map(k=>()=>ball(mul(FM,rot(0,0,-k*-16)),k*.085,-.17,.018,.085,.21,.075,'foot',10,7))];(face(...nrm(fwd))>=0?t:t.reverse()).forEach(f=>f())};
        if(an[1]>kn[1]+.12){foot();shank();thigh()}else{thigh();shank();foot()}});
      // foot shadow
    }
    // beak, tuft
    const bo=p('beak'),BM=mul(HD,mov(0,fy(0,-.10)-.07,-.08)),bw=pt(BM,0,0,0);
    job(near(bw)>0?1:-1,bw[1]-.1,()=>{
      if(bo>.03){ball(BM,0,.0,-.10-.05*bo,.13,.09,.05+.11*bo,'flat',12,7,{flat:1,c:[74,16,12]});ball(BM,0,-.05,-.12-.12*bo,.075,.05,.03+.03*bo,'flat',10,5,{flat:1,c:[235,92,74]});
        const J=mul(BM,mul(mov(0,.02,-.09),rot(-10+42*bo,0,0)));beak(J,.095,.12,-.17,.6)}
      beak(BM,.15,.15,-.30,1)});
    function beak(M,w,h,len,k){const N=cof(M);sheet(12,7,(i,j)=>{const a=i/12*2*Math.PI,t=Math.max(0,(j-1)/6),s=Math.cos(t*Math.PI/2),q=j?Math.pow(s,.75):.45,x=Math.cos(a)*w*q,y=Math.sin(a)*h*q-.10*Math.sin(t*Math.PI/2)*k,z=.10*k*(1-t)+len*Math.pow(t,1.25)+(j?0:.05*k);put(M,N,x,y,z,Math.cos(a)/w,Math.sin(a)/h,j?-3.2*t*t+(j<2?3:0):9)},'beak')}
    const tw=pt(HD,0,-.2,1.24);
    job(near(pt(HD,0,-.45,1.1))>-.2?1:-1,tw[1]-.3,()=>{for(const [x,h,b] of[[-.11,.23,-.5],[.13,.21,.5],[.01,.30,.06]]){const L=[];for(let i=0;i<=6;i++){const t=i/6,b0=pt(HD,x*.5+b*.22*t*t,-.42-.10*t,1.04+h*1.25*t);L.push([b0[0]+wn[0]*.22*t*t,b0[1]+wn[1]*.22*t*t,b0[2]+(wn[2]*.16-.03)*t*t])}tube(L,t=>.055*Math.pow(Math.sin(Math.PI*Math.min(1,.28+t*.71)),.8),'lid',7)}});
    // headphone band
    const BP=[];for(let i=0;i<=22;i++){const a=Math.PI*(.02+.96*i/22);BP.push([1.42*Math.cos(a),.10+1.27*Math.sin(a)])}
    for(let g=0;g<22;g+=2){const mid=pt(HD,BP[g+1][0],0,BP[g+1][1]);job(near(mid)>0?1:-1,mid[1]+.2,()=>{const e=(k,y)=>BP.slice(g,g+4).map(q=>pt(HD,q[0]*k,y,.10+(q[1]-.10)*k));tube(e(.955,0),()=>.085,'pad',8);tube(e(1,0),()=>.086,'blk',10)})}
    // asleep: soft puffy Zs drift up from the head, growing as they go
    const zz=p('zz');if(zz>.02){const h0=pt(HD,.55,-.5,1.2);for(let i=0;i<3;i++){const a=((clock/3.6+i/3)%1+1)%1,k=(.09+.17*a)*Math.min(1,zz*1.5),al=zz*Math.min(1,a*6)*Math.min(1,(1-a)*3.2),x=h0[0]+.18+.75*a+.10*Math.sin(a*7+i),z=h0[2]+.10+1.05*a,r=.22*Math.sin(a*5+i*2),cr=Math.cos(r),sr=Math.sin(r);if(al<.03)continue;
      const q=[[-1,1],[-.05,1],[1,1],[.96,.86],[0,0],[-.96,-.86],[-1,-1],[.05,-1],[1,-1]].map(v=>[x+(v[0]*cr-v[1]*sr)*k*.82,-1.7,z+(v[0]*sr+v[1]*cr)*k]);job(2,0,()=>tube(q,()=>k*.24,'cream',7,{a:al}))}}
    if(o.extra)o.extra({job,near,pt,mul,HD,B,sheet,ball,tube,turn,put,cof,V,p,fur,light,mix,ss,rot,mov,scl,nrm});
    jobs.sort((a,b)=>a[0]-b[0]||b[1]-a[1]);let done=0;for(const j of jobs){if(j[0]>0&&!done){body();done=1}j[2]()}if(!done)body();
  };
}
// ---- WebGL painter
function Painter(canvas,img,owl){
  const g=canvas.getContext('webgl',{alpha:true,premultipliedAlpha:true,antialias:true,powerPreference:'low-power'});if(!g)return null;
  const mk=(t,s)=>{const h=g.createShader(t);g.shaderSource(h,s);g.compileShader(h);if(!g.getShaderParameter(h,g.COMPILE_STATUS))throw g.getShaderInfoLog(h);return h},pr=g.createProgram();
  g.attachShader(pr,mk(g.VERTEX_SHADER,'attribute vec2 p,t;attribute vec4 c;uniform vec2 s,a;varying vec2 u;varying vec4 k;void main(){gl_Position=vec4(p.x/s.x*2.-1.,1.-p.y/s.y*2.,0,1);u=t/a;k=vec4(c.rgb*c.a,c.a);}'));
  g.attachShader(pr,mk(g.FRAGMENT_SHADER,'precision mediump float;uniform sampler2D x;varying vec2 u;varying vec4 k;void main(){gl_FragColor=texture2D(x,u)*k;}'));g.linkProgram(pr);g.useProgram(pr);
  const L=n=>g.getAttribLocation(pr,n),B=[0,0,0,0].map(()=>g.createBuffer()),attr=(b,n,z,ty,no)=>{g.bindBuffer(g.ARRAY_BUFFER,b);g.enableVertexAttribArray(L(n));g.vertexAttribPointer(L(n),z,ty,no,0,0)};
  attr(B[0],'p',2,g.FLOAT,false);attr(B[1],'t',2,g.FLOAT,false);attr(B[2],'c',4,g.UNSIGNED_BYTE,true);g.bindBuffer(g.ELEMENT_ARRAY_BUFFER,B[3]);
  const load=()=>{const c=document.createElement('canvas');c.width=512;c.height=owl.H;const x=c.getContext('2d',{willReadFrequently:true});x.drawImage(img,0,0);
    for(const t of owl.tiles()){const d=x.createImageData(t.w,t.w),n=t.w-4;for(let j=0;j<t.w;j++)for(let i=0;i<t.w;i++){const q=((j-2+n)%n)*n+(i-2+n)%n,k=(j*t.w+i)*4;d.data[k]=d.data[k+1]=d.data[k+2]=t.c[q];d.data[k+3]=t.a[q]}x.putImageData(d,t.x,t.y)}
    g.bindTexture(g.TEXTURE_2D,g.createTexture());g.pixelStorei(g.UNPACK_PREMULTIPLY_ALPHA_WEBGL,true);g.texImage2D(g.TEXTURE_2D,0,g.RGBA,g.RGBA,g.UNSIGNED_BYTE,c);for(const[k,v]of[[g.TEXTURE_WRAP_S,g.CLAMP_TO_EDGE],[g.TEXTURE_WRAP_T,g.CLAMP_TO_EDGE],[g.TEXTURE_MIN_FILTER,g.LINEAR],[g.TEXTURE_MAG_FILTER,g.LINEAR]])g.texParameteri(g.TEXTURE_2D,k,v)};
  load();g.enable(g.BLEND);g.blendFunc(g.ONE,g.ONE_MINUS_SRC_ALPHA);
  return{reload(o){owl=o;load()},paint(){g.viewport(0,0,canvas.width,canvas.height);g.clearColor(0,0,0,0);g.clear(g.COLOR_BUFFER_BIT);g.uniform2f(g.getUniformLocation(pr,'s'),canvas.width,canvas.height);g.uniform2f(g.getUniformLocation(pr,'a'),512,owl.H);
    const up=(b,d,t=g.ARRAY_BUFFER)=>{g.bindBuffer(t,b);g.bufferData(t,d,g.STREAM_DRAW)};up(B[0],owl.pos.subarray(0,owl.nv*2));up(B[1],owl.uv.subarray(0,owl.nv*2));up(B[2],owl.col.subarray(0,owl.nv*4));up(B[3],owl.idx.subarray(0,owl.ni),g.ELEMENT_ARRAY_BUFFER);g.drawElements(g.TRIANGLES,owl.ni,g.UNSIGNED_SHORT,0)}};
}
