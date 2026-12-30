# The goose for the app: a light mesh with baked soft shade, and the studio light caught on two balls.
import sys,struct
from gdance import *
import shoot
from mathutils.bvhtree import BVHTree
from mathutils import Vector
import os;OUT=os.path.dirname(os.path.abspath(__file__))+'/'
WANT={'body':1500,'wing':230,'foot':170,'footleg':60,'f_beak':200,'f_bead':90,'f_band':190,'f_cup':170,'f_pad':70}
ALB=dict(goose='#fbf8f2',goosew='#f1ede4',bill='#f0921f',orange='#f2481f',dark='#2b1713',bead='#ffffff')
def part(n):
    if n=='body':return 0
    if n.startswith('wing'):return 1 if '-' in n else 2
    if n.startswith('foot'):return 3 if '-' in n else 4
    return 5
import goose as GO
def split():
    for n,m,f in rig():
        if not n.startswith('foot'):yield n,m,f;continue
        x=.27*(-1 if '-' in n else 1);w=.16;k=n[4:]
        yield 'foot'+k,m,(lambda p,x=x:smax(ball((x,-.42,.05),(w*1.25,.36,.11))(p),-p[...,2]+.01,.03))
        yield 'footleg'+k,m,GO.tube([(x,-.24,.07),(x,-.08,.36)],[.078,.07])
clear();P=[]
for n,m,f in split():
    g=np.mgrid[-2:2.5:.1,-1.8:1.4:.1,-.4:3.6:.1].transpose(1,2,3,0);q=g[f(g)<.12];fine=n.startswith('f_')
    v,t=mesh(f,q.min(0)-.12,q.max(0)+.12,.012 if fine else .03);v=relax(v,t)
    if n=='wing-1':t=t[:,::-1]
    me=bpy.data.meshes.new(n);me.from_pydata(v.tolist(),[],t.tolist());o=bpy.data.objects.new(n,me);bpy.context.collection.objects.link(o)
    d=o.modifiers.new('d','DECIMATE');d.ratio=min(1,WANT[n.split('-')[0].rstrip('1')if n[:2]!='f_' else n]/len(t));d.use_symmetry=n=='body';e=o.evaluated_get(bpy.context.evaluated_depsgraph_get()).to_mesh()
    vv=np.array([x.co[:] for x in e.vertices]);tt=np.array([p.vertices[:] for p in e.polygons if len(p.vertices)==3]);nn=np.array([x.normal[:] for x in e.vertices]);P.append((n,m,vv,tt,nn));print(n,len(vv),len(tt))
# The wings bend, so they are made of even rings instead: a simplified mesh bends into corners.
def tube(f,rings=17,sides=12,flip=False):
    q=np.stack([np.linspace(-.35,1.6,400),np.zeros(400),np.zeros(400)],1);ins=q[f(q)<0][:,0];a,b=ins.min(),ins.max()
    V=[[a,0,0]]
    for i in range(rings):
        c=(.004,.022,.055);k=rings-1-i;u=c[i] if i<3 else 1-c[k] if k<3 else c[2]+(1-2*c[2])*(i-2)/(rings-5);x=a+(b-a)*u
        for j in range(sides):
            t=2*np.pi*j/sides;lo,hi=0.,.4
            for _ in range(18):
                m=(lo+hi)/2
                if f(np.array([[x,m*np.cos(t),m*np.sin(t)]]))[0]<0:lo=m
                else:hi=m
            V.append([x,lo*np.cos(t),lo*np.sin(t)])
    V.append([b,0,0]);T=[];e=len(V)-1
    for j in range(sides):
        k=(j+1)%sides;T+=[[0,1+k,1+j],[e,e-sides+j,e-sides+k]]
        for i in range(rings-1):
            p=1+i*sides;T+=[[p+j,p+k,p+sides+j],[p+k,p+sides+k,p+sides+j]]
    V=np.array(V);T=np.array(T);return V,(T[:,::-1] if flip else T)
for i,(n,m,f) in enumerate(split()):
    if n.startswith('wing'):v,t=tube(f,flip=n=='wing-1');P[i]=(n,m,v,t,v);print(n,len(v),len(t))
# The feet are small and nearly flat, where a simplified mesh tears at the edge: even rings again, a smooth dome with a flat sole.
def dome(x,y,z,a,b,c,sides=18):
    V=[[x,y,z+c]];T=[]
    for up in (66,45,26,8,-14):
        for j in range(sides):
            t=2*np.pi*j/sides;r=np.cos(np.radians(up));V.append([x+a*r*np.cos(t),y+b*r*np.sin(t),max(.012,z+c*np.sin(np.radians(up)))])
    V.append([x,y,.012]);e=len(V)-1
    for j in range(sides):
        k=(j+1)%sides;T+=[[0,1+j,1+k],[e,e-sides+k,e-sides+j]]
        for i in range(4):p=1+i*sides;T+=[[p+j,p+sides+j,p+k],[p+k,p+sides+j,p+sides+k]]
    return np.array(V),np.array(T)
# The body too: rings of points round its own middle, closer together where the outline bends, so no crease shows on the neck.
def loft(f,rings=28,sides=28):
    def middle(z):
        g=np.mgrid[-1.3:1.3:.02,-1.3:1.3:.02].reshape(2,-1).T;q=np.c_[g,np.full(len(g),z)];inside=g[f(q)<0];return inside.mean(0) if len(inside) else None
    zs=np.arange(-.2,3.4,.004);up=[z for z in zs if (m:=middle_fast(f,z))];lo,hi=up[0],up[-1]
    def ring(z):
        c=middle(z);t=2*np.pi*np.arange(sides)/sides;d=np.stack([np.cos(t),np.sin(t)],1);a=np.zeros(sides);b=np.full(sides,1.4)
        for _ in range(20):
            m=(a+b)/2;q=np.c_[c+d*m[:,None],np.full(sides,z)];i=f(q)<0;a=np.where(i,m,a);b=np.where(i,b,m)
        return np.c_[c+d*a[:,None],np.full(sides,z)]
    fine=[ring(z) for z in np.linspace(lo+.004,hi-.004,160)];r=np.array([np.linalg.norm(x-x.mean(0),axis=1).mean() for x in fine]);z=np.array([x[0,2] for x in fine])
    turn=np.abs(np.gradient(np.arctan2(np.gradient(r),np.gradient(z))));step=np.hypot(np.gradient(r),np.gradient(z));s=np.cumsum(step*1.+turn*.35);s=(s-s[0])/(s[-1]-s[0])
    pick=[fine[int(np.argmin(abs(s-u)))] for u in np.linspace(.012,.988,rings)]
    V=[[*pick[0][:,:2].mean(0),lo]];[V.extend(x.tolist()) for x in pick];V.append([*pick[-1][:,:2].mean(0),hi]);T=[];e=len(V)-1
    for j in range(sides):
        k=(j+1)%sides;T+=[[0,1+k,1+j],[e,e-sides+j,e-sides+k]]
        for i in range(rings-1):p=1+i*sides;T+=[[p+j,p+k,p+sides+j],[p+k,p+sides+k,p+sides+j]]
    return np.array(V),np.array(T)
def middle_fast(f,z):
    g=np.mgrid[-1.:1.:.05,-1.:1.:.05].reshape(2,-1).T;return bool((f(np.c_[g,np.full(len(g),z)])<0).any())
for i,(n,m,f) in enumerate(split()):
    if n=='body':v,t=loft(f);P[i]=(n,m,v,t,v);print(n,len(v),len(t))
for i,(n,*_) in enumerate(P):
    if n.startswith('foot') and not n.startswith('footleg'):v,t=dome(.27*(-1 if '-' in n else 1),-.42,.05,.2,.36,.11);P[i]=(n,P[i][1],v,t,v);print(n,len(v),len(t))
rest=D.pose(0.)
def placed(n,v):return D.deform(n,v,rest)
def tree(skip):
    V=[];T=[];k=0
    for n,m,v,t,_ in P:
        if skip(n):continue
        p=placed(n,v);V+=p.tolist();T+=(t+k).tolist();k+=len(v)
    V+=[[-9,-9,0],[9,-9,0],[9,9,0],[-9,9,0]];T+=[[k,k+1,k+2],[k,k+2,k+3]];return BVHTree.FromPolygons(V,T)
rng=np.random.default_rng(1);dirs=rng.normal(size=(220,3));dirs/=np.linalg.norm(dirs,axis=1)[:,None]
still=tree(lambda n:n.startswith('wing'));alone=tree(lambda n:not n.startswith('foot') and n!='body')
buf=b'GOOSE1'+struct.pack('>B',len(P))
for n,m,v,t,_ in P:
    p=placed(n,v)
    if np.einsum('ij,ij->',p[t[:,0]],np.cross(p[t[:,1]],p[t[:,2]]))<0:t=t[:,::-1] # outwards
    fn=np.cross(p[t[:,1]]-p[t[:,0]],p[t[:,2]]-p[t[:,0]]);N=np.zeros_like(p)
    for i in range(3):np.add.at(N,t[:,i],fn)
    N/=np.maximum(np.linalg.norm(N,axis=1),1e-9)[:,None]
    ao=[]
    for a,b in zip(p,N):
        if n.startswith('wing'):ao.append(1.);continue
        h=dirs[(dirs@b)>.02];w=h@b;hit=np.array([max(0,1-(r[3] or 9)/1.1) if (r:=still.ray_cast(Vector(a+b*.012),Vector(d),1.1))[0] is not None else 0 for d in h]);ao.append(1-(w*hit).sum()/w.sum())
    ao=np.clip(np.array(ao),.0,1);col=[int(ALB[m][i:i+2],16) for i in(1,3,5)]
    buf+=struct.pack('>BBBBBHH',part(n),1 if m=='bead' else 0,*col,len(v),len(t))+(np.round(v*8000).astype('>i2')).tobytes()+(ao*255).astype('u1').tobytes()+t.astype('>u2').tobytes()
    print(n,'ao',ao.min().round(2),ao.mean().round(2))
open(OUT+'goose.bin','wb').write(buf);print(len(buf),'bytes',sum(len(p[3]) for p in P),'triangles')
if len(sys.argv)>1:sys.exit()
# light: a ball where the goose stands, seen straight on
for kind,c in(('clay','goose'),('bead','bead')):
    clear();shoot.DENTS=0;shoot.SSS=.0;COL['goose']='#ffffff';bpy.ops.mesh.primitive_uv_sphere_add(segments=96,ring_count=64,radius=1,location=(0,0,1.5));o=bpy.context.object;bpy.ops.object.shade_smooth();studio(256,256,0,9,cz=1.5,samples=160,film=True,pit=0);light();o.data.materials.append(mat(c))
    if kind=='clay':
        for l in o.data.materials[0].node_tree.links:
            if l.to_socket.name=='Base Color':o.data.materials[0].node_tree.links.remove(l);break
        o.data.materials[0].node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value=(1,1,1,1)
    s=bpy.context.scene;s.camera.data.type='ORTHO';s.camera.data.ortho_scale=2.0;go(OUT+kind+'.png')
