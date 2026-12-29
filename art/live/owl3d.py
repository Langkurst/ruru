# Not under the MIT licence. See LICENSE-OWL.md.
import bpy,math
from mathutils import Vector,Matrix
def srgb(h):
    h=h.lstrip('#');c=[int(h[i:i+2],16)/255 for i in(0,2,4)];return tuple(((x+.055)/1.055)**2.4 if x>.04045 else x/12.92 for x in c)+(1,)
def mat(n,col,rough=.55,metal=0,sss=0,coat=0,emit=0,sheen=0):
    m=bpy.data.materials.new(n);m.use_nodes=True;b=next(x for x in m.node_tree.nodes if x.type=='BSDF_PRINCIPLED')
    b.inputs['Base Color'].default_value=srgb(col);b.inputs['Roughness'].default_value=rough;b.inputs['Metallic'].default_value=metal
    b.inputs['Subsurface Weight'].default_value=sss;b.inputs['Subsurface Scale'].default_value=.08;b.inputs['Coat Weight'].default_value=coat;b.inputs['Coat Roughness'].default_value=.08;b.inputs['Sheen Weight'].default_value=sheen
    if emit:b.inputs['Emission Color'].default_value=srgb(col);b.inputs['Emission Strength'].default_value=emit
    return m
def reset(w,h,spp,exposure=0,look='None',view='Standard'):
    bpy.ops.wm.read_factory_settings(use_empty=True);s=bpy.context.scene;s.render.engine='CYCLES';s.cycles.samples=spp;s.cycles.use_denoising=True;s.cycles.use_adaptive_sampling=True;s.cycles.adaptive_threshold=.02
    s.render.resolution_x=w;s.render.resolution_y=h;s.render.film_transparent=False;s.view_settings.view_transform=view
    try:s.view_settings.look=look
    except Exception:pass
    s.view_settings.exposure=exposure;s.world=bpy.data.worlds.new('w');s.world.use_nodes=True;return s
def world(col,st):
    n=next(x for x in bpy.context.scene.world.node_tree.nodes if x.type=='BACKGROUND');n.inputs[0].default_value=srgb(col);n.inputs[1].default_value=st
def smooth(o):
    for p in o.data.polygons:p.use_smooth=True
def add(o,m,parent=None):
    o.data.materials.clear();o.data.materials.append(m)
    if parent:o.parent=parent
    return o
def sph(r,loc,sc,m,p=None,rot=(0,0,0)):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=96,ring_count=48,radius=r,location=loc,rotation=rot);o=bpy.context.object;o.scale=sc;smooth(o);return add(o,m,p)
def box(sz,loc,m,bev=.05,p=None,rot=(0,0,0),seg=6):
    bpy.ops.mesh.primitive_cube_add(size=1,location=loc,rotation=rot);o=bpy.context.object;o.scale=sz;bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    if bev:
        b=o.modifiers.new('b','BEVEL');b.width=bev;b.segments=seg;smooth(o)
    return add(o,m,p)
def cyl(r,d,loc,m,bev=.05,p=None,rot=(0,0,0),sc=(1,1,1)):
    bpy.ops.mesh.primitive_cylinder_add(vertices=128,radius=r,depth=d,location=loc,rotation=rot);o=bpy.context.object;o.scale=sc;bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    if bev:
        b=o.modifiers.new('b','BEVEL');b.width=bev;b.segments=8;b.limit_method='ANGLE'
    smooth(o);return add(o,m,p)
def tube(pts,r,m,p=None,taper=False,flat=1):
    c=bpy.data.curves.new('t','CURVE');c.dimensions='3D';c.bevel_depth=r;c.bevel_resolution=10;c.use_fill_caps=True;s=c.splines.new('NURBS');s.points.add(len(pts)-1)
    for i,q in enumerate(pts):
        s.points[i].co=(*q,1)
        if taper:t=i/(len(pts)-1);s.points[i].radius=max(.12,math.sin(math.pi*min(1,.08+t*.92))**.7)
    s.use_endpoint_u=True;s.order_u=4;c.resolution_u=24;o=bpy.data.objects.new('t',c);bpy.context.collection.objects.link(o);c.materials.append(m)
    if p:o.parent=p
    return o
def bez(a,b,c,n=14):return[((1-t)**2*a[0]+2*t*(1-t)*b[0]+t*t*c[0],(1-t)**2*a[1]+2*t*(1-t)*b[1]+t*t*c[1]) for t in[i/(n-1) for i in range(n)]]
def owl(loc=(0,0,0),scale=1,rotz=0,feet=True,asleep=False):
    E=bpy.data.objects.new('owl',None);bpy.context.collection.objects.link(E)
    fur=mat('fur','#8a4a22',.8,sss=.15,sheen=.5);dk=mat('fdk','#4b2a18',.8,sheen=.4);bel=mat('belly','#efd3a2',.8,sss=.2,sheen=.4);cr=mat('cream','#f8e6c6',.6,sss=.1);iris=mat('iris','#f7a80d',.25,coat=1);pup=mat('pup','#0d0806',.08,coat=1);wh=mat('wh','#ffffff',.2,emit=.7);bk=mat('beak','#f0a52e',.35,coat=.4);bl=mat('blk','#1d1d21',.32,coat=.5);pad=mat('pad','#101013',.75);led=mat('led','#ffb02e',.4,emit=3);sil=mat('sil','#6c6c74',.25,metal=1);chev=mat('chev','#b57b44',.7)
    A,B,C=1.22,1.06,1.31
    def fy(x,z):
        k=1-(x/A)**2-(z/C)**2;return -B*math.sqrt(max(.02,k))
    body=sph(1,(0,0,0),(A,B,C),fur,E)
    sph(1,(0,-.33,-.66),(.86,.80,.62),bel,E)
    P=lambda sx,sy:((sx-200)/100,(224-sy)/100)
    for s in(-1,1):
        x,z=s*.46,.24;y=fy(x,z);g=bpy.data.objects.new('eye',None);bpy.context.collection.objects.link(g);g.parent=E;g.location=(x,y,z);g.rotation_euler=(math.radians(-8),0,math.radians(s*19))
        sph(1,(0,.05,0),(.57,.20,.55),dk,g);
        if asleep:
            sph(1,(0,-.07,0),(.42,.15,.42),fur,g);tube([(-.30,-.10,-.02),(-.2,-.19,-.14),(0,-.225,-.20),(.2,-.19,-.14),(.30,-.10,-.02)],.026,pup,g)
        else:
            sph(1,(0,-.07,0),(.42,.15,.42),iris,g);sph(1,(0,-.135,-.02),(.29,.125,.29),pup,g);sph(1,(-.10,-.245,.11),(.095,.03,.095),wh,g);sph(1,(.10,-.245,-.12),(.04,.018,.04),wh,g)
        pts=bez((s*1.0,.62),(s*.62,1.02),(s*.10,.80));tube([(a,fy(a,b)-.035,b) for a,b in pts],.062,cr,E,True)
        sph(1,(s*1.13,.02,-.42),(.23,.62,.74),fur if 0 else dk,E,(0,math.radians(s*-10),math.radians(s*8)))
        sph(1,(s*.80,fy(s*.80,-.27)-.0,-.27),(.15,.05,.075),mat('ch','#d87a62',.8),E,(0,0,math.radians(s*36)))
        c=cyl(.50,.20,(s*1.36,0,.10),pad,.09,E,(0,math.pi/2,0),(1.0,.74,1));cyl(.46,.24,(s*1.52,0,.10),bl,.10,E,(0,math.pi/2,0),(1,.74,1));cyl(.30,.05,(s*1.645,0,.10),sil,.02,E,(0,math.pi/2,0),(1,.72,1));cyl(.27,.05,(s*1.66,0,.10),bl,.02,E,(0,math.pi/2,0),(1,.72,1));sph(.055,(s*1.52,-.335,.12),(1,.5,1),led,E)
        if feet:
            for k in(-1,0,1):sph(1,(s*.36+k*.12,-.58,-1.27),(.075,.17,.075),bk,E)
    tube([(0+u*.0,fy(0,z)-.03,z) for u,z in[(0,.70),(0,.6),(0,.48),(0,.36),(0,.24)]],.055,cr,E)
    bpy.ops.mesh.primitive_cone_add(vertices=64,radius1=.15,depth=.32,location=(0,fy(0,.02)-.13,.03),rotation=(math.radians(152),0,0));b=bpy.context.object;b.scale=(1,.85,1);m=b.modifiers.new('b','BEVEL');m.width=.05;m.segments=6;s=b.modifiers.new('s','SUBSURF');s.levels=s.render_levels=2;smooth(b);add(b,bk,E)
    def by(x,z):
        k=1-(x/.86)**2-((z+.66)/.62)**2;return -.33-.80*math.sqrt(max(.03,k))
    for cx,cz in[(-.2,-.55),(.2,-.55),(-.4,-.82),(0,-.82),(.4,-.82)]:
        tube([(cx-.07,by(cx-.07,cz+.04)-.008,cz+.04),(cx-.02,by(cx,cz)-.012,cz-.02),(cx+.02,by(cx,cz)-.012,cz-.02),(cx+.07,by(cx+.07,cz+.04)-.008,cz+.04)],.02,chev,E)
    band=[(1.42*math.cos(a),0,.12+1.32*math.sin(a)) for a in[math.pi*i/30 for i in range(31)]]
    tube(band,.085,bl,E);tube([(x*.955,-.0,.12+(z-.12)*.955) for x,_,z in band[5:26]],.10,pad,E);tube([(x*1.0,-.085,z) for x,_,z in band[3:28]],.014,sil,E)
    E.location=loc;E.scale=(scale,)*3;E.rotation_euler=(0,0,rotz);return E
def area(loc,rot,size,energy,col='#ffffff',sy=None):
    l=bpy.data.lights.new('a','AREA');l.size=size;l.energy=energy;l.color=srgb(col)[:3]
    if sy:l.shape='RECTANGLE';l.size_y=sy
    o=bpy.data.objects.new('a',l);o.location=loc;o.rotation_euler=rot;bpy.context.collection.objects.link(o);return o
def look(o,t):o.rotation_euler=(Vector(t)-o.location).to_track_quat('-Z','Y').to_euler()
def cam(loc,t,lens):
    c=bpy.data.cameras.new('c');c.lens=lens;o=bpy.data.objects.new('c',c);bpy.context.collection.objects.link(o);o.location=loc;look(o,t);bpy.context.scene.camera=o;return o
def render(p):bpy.context.scene.render.filepath=p;bpy.ops.render.render(write_still=True)
