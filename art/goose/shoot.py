import bpy,sys,math,numpy as np
from owls import *
COL=dict(feather='#6d4027',wing='#5a3220',cream='#e9c48e',tan='#c98d55',eye='#ffd34a',black='#140b08',beak='#f0962a',orange='#f0441c',dark='#2a1511',pink='#e8776c',sand='#cf9147',sandd='#b87a36',pale='#f0d9ae',brown='#7a4522',white='#f7ead0',bead='#050404')
DENTS=.35;SSS=.12;REST=False;SMOOTH=6;PRINTS=.10
def lin(h):return [((int(h[i:i+2],16)/255+.055)/1.055)**2.4 for i in(1,3,5)]+[1]
def mat(n):
    if n in bpy.data.materials:return bpy.data.materials[n]
    m=bpy.data.materials.new(n);m.use_nodes=True;N=m.node_tree.nodes;L=m.node_tree.links;b=N['Principled BSDF'];c=lin(COL[n])
    b.inputs['Roughness'].default_value=.62 if n!='bead' else .12;b.inputs['Specular IOR Level'].default_value=.28 if n!='bead' else .6
    if n=='bead':b.inputs['Base Color'].default_value=c;return m
    b.inputs['Subsurface Weight'].default_value=SSS;b.inputs['Subsurface Scale'].default_value=.06
    co=N.new('ShaderNodeNewGeometry')
    if REST:co=N.new('ShaderNodeAttribute');co.attribute_name='rest' # the clay's marks stay put while it moves
    pos='Vector' if REST else 'Position'
    def noise(sc,det,dist=0):t=N.new('ShaderNodeTexNoise');t.inputs['Scale'].default_value=sc;t.inputs['Detail'].default_value=det;t.inputs['Distortion'].default_value=dist;L.new(co.outputs[pos],t.inputs['Vector']);return t.outputs[0]
    # colour is never perfectly even in kneaded clay
    mx=N.new('ShaderNodeMix');mx.data_type='RGBA';L.new(noise(2.4,3),mx.inputs['Factor']);mx.inputs['A'].default_value=[v*.86 for v in c[:3]]+[1];mx.inputs['B'].default_value=[min(1,v*1.10) for v in c[:3]]+[1];L.new(mx.outputs['Result'],b.inputs['Base Color'])
    # thumb dents, then faint fingerprint ridges only in patches
    b1=N.new('ShaderNodeBump');b1.inputs['Strength'].default_value=DENTS;b1.inputs['Distance'].default_value=.05;L.new(noise(4.2,1.5),b1.inputs['Height'])
    w=N.new('ShaderNodeTexWave');w.wave_type='RINGS';w.inputs['Scale'].default_value=11;w.inputs['Distortion'].default_value=5;w.inputs['Detail'].default_value=0;w.inputs['Detail Scale'].default_value=.6;L.new(co.outputs[pos],w.inputs['Vector'])
    r=N.new('ShaderNodeMapRange');r.inputs['From Min'].default_value=.54;r.inputs['From Max'].default_value=.68;L.new(noise(3.1,0),r.inputs['Value'])
    mu=N.new('ShaderNodeMath');mu.operation='MULTIPLY';L.new(w.outputs['Fac'],mu.inputs[0]);L.new(r.outputs[0],mu.inputs[1])
    b2=N.new('ShaderNodeBump');b2.inputs['Strength'].default_value=PRINTS;b2.inputs['Distance'].default_value=.012;L.new(mu.outputs[0],b2.inputs['Height']);L.new(b1.outputs[0],b2.inputs['Normal']);L.new(b2.outputs[0],b.inputs['Normal']);return m
def relax(v,t,n=None): # takes the grid's steps out of the clay without shrinking it
    import scipy.sparse as sp;N=len(v);i=np.r_[t[:,0],t[:,1],t[:,2]];j=np.r_[t[:,1],t[:,2],t[:,0]];M=sp.coo_matrix((np.ones(len(i)),(i,j)),(N,N)).tocsr();M=((M+M.T)>0).astype(float);M=sp.diags(1/np.maximum(A(M.sum(1)).ravel(),1))@M
    for _ in range(n or SMOOTH):v=v+.5*(M@v-v);v=v-.53*(M@v-v)
    return v
SM={'f_bead','f_beak','streak','pupil','bead','mouth','dot','fleck','tongue','beak','lid','eye'}
def add(P,dx=0,h=.016,warp=None):
    for n,m,f in P:
        g=np.mgrid[-2:2.5:.1,-1.8:1.4:.1,-.2:3.6:.1].transpose(1,2,3,0);d=f(g);k=d<.12
        if not k.any():print('empty',n);continue
        q=g[k];v,t=mesh(f,q.min(0)-.12,q.max(0)+.12,h*.45 if n in SM else h);v=relax(v,t);v=warp(n,v) if warp else v;v[:,0]+=dx
        me=bpy.data.meshes.new(n);me.from_pydata(v.tolist(),[],t.tolist());me.polygons.foreach_set('use_smooth',[True]*len(me.polygons));o=bpy.data.objects.new(n,me);bpy.context.collection.objects.link(o);me.materials.append(mat(m))
def studio(W,H,cx,dist,cz=1.30,samples=96,film=False,lens=70,pit=5):
    s=bpy.context.scene;s.render.engine='CYCLES';s.cycles.samples=samples;s.cycles.use_denoising=True;s.cycles.device='CPU';s.render.resolution_x=W;s.render.resolution_y=H;s.view_settings.view_transform='Standard';s.view_settings.exposure=-.35;s.render.film_transparent=film
    w=bpy.data.worlds.new('w');s.world=w;w.use_nodes=True;w.node_tree.nodes['Background'].inputs[0].default_value=(.30,.22,.20,1);w.node_tree.nodes['Background'].inputs[1].default_value=.55
    def area(loc,size,e,col):l=bpy.data.lights.new('l','AREA');l.size=size;l.energy=e;l.color=col;o=bpy.data.objects.new('l',l);o.location=loc;d=A((cx,0,1.2))-A(loc);import mathutils;o.rotation_euler=mathutils.Vector(d).to_track_quat('-Z','Y').to_euler();bpy.context.collection.objects.link(o)
    area((cx-3.6,-4.2,4.6),2.4,430,(1,.90,.78));area((cx+4.2,-3.0,2.0),3.5,70,(1,.75,.62));area((cx+2.4,3.0,4.0),1.6,240,(1,.55,.32))
    if not film: # one sheet of card, curved up behind them
        n=40;v=[];f=[]
        for i in range(n):
            t=i/(n-1);y=-6+t*10 if t<.8 else 2+2*math.sin((t-.8)/.2*math.pi/2);z=0 if t<.8 else 2-2*math.cos((t-.8)/.2*math.pi/2)
            v+=[(-14,y,z),(14,y,z)]
        v+=[(-14,4,14),(14,4,14)];f=[(2*i,2*i+1,2*i+3,2*i+2) for i in range(n)];me=bpy.data.meshes.new('set');me.from_pydata(v,[],f);me.polygons.foreach_set('use_smooth',[True]*len(f));o=bpy.data.objects.new('set',me);bpy.context.collection.objects.link(o);m=bpy.data.materials.new('set');m.use_nodes=True;b=m.node_tree.nodes['Principled BSDF'];b.inputs['Base Color'].default_value=lin(SET);b.inputs['Roughness'].default_value=.9;me.materials.append(m)
    c=bpy.data.cameras.new('c');c.lens=lens;o=bpy.data.objects.new('c',c);p=math.radians(pit);o.location=(cx,-dist*math.cos(p),cz+dist*math.sin(p));o.rotation_euler=(math.pi/2-p,0,0);bpy.context.collection.objects.link(o);s.camera=o
SET='#e0a21f'
def clear():bpy.ops.wm.read_factory_settings(use_empty=True)
def go(path):bpy.context.scene.render.filepath=path;bpy.ops.render.render(write_still=True)

def turn(v,a,c=(0,-.02)):C,S=math.cos(a),math.sin(a);x,y=v[:,0]-c[0],v[:,1]-c[1];return np.c_[C*x-S*y+c[0],S*x+C*y+c[1],v[:,2]]
def lean(v,k):z=v[:,2];f=np.clip((z-.15)/2.2,0,1.3)**1.5;return np.c_[v[:,0]+k*f,v[:,1],z-abs(k)*.22*f*f]
POSES=dict(
 stare=(dict(),None),
 back=(dict(),lambda n,v:v if n.startswith('f_') else turn(v,math.pi)),
 point=(dict(wings={-1:'hang',1:'point'}),lambda n,v:v if n=='foot' else lean(v,-.32)),
 sway=(dict(wings={-1:'out',1:'out'},feet=((0,0),(0,.16))),lambda n,v:v if n=='foot' else lean(v,.62)),
)
SET='#f2b632'
def shot(name,path,W=700,H=760,samples=64,film=False,dist=9.2,h=.016,cz=1.45,cx=0,lens=70):
    kw,w=POSES[name];clear();add(ruru(**kw),0,h,w);studio(W,H,cx,dist,cz=cz,samples=samples,film=film,lens=lens);go(path)
PAL=dict(brown=dict(feather='#8a5330',wing='#6f4024',pale='#efd3a0'),gold=dict(feather='#d2974c',wing='#b9793a',pale='#fbe9c6'),dark=dict(feather='#6d4027',wing='#5a3220',pale='#e9c48e'))
if __name__=='__main__':
    for pal in('brown','gold'):
        COL.update(PAL[pal])
        for n in('stare','sway'):shot(n,f'/tmp/r_{pal}_{n}.png',W=440,H=480,samples=40,h=.024,dist=8.2)
