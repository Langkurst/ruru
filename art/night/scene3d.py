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
def area(loc,rot,size,energy,col='#ffffff',sy=None):
    l=bpy.data.lights.new('a','AREA');l.size=size;l.energy=energy;l.color=srgb(col)[:3]
    if sy:l.shape='RECTANGLE';l.size_y=sy
    o=bpy.data.objects.new('a',l);o.location=loc;o.rotation_euler=rot;bpy.context.collection.objects.link(o);return o
def look(o,t):o.rotation_euler=(Vector(t)-o.location).to_track_quat('-Z','Y').to_euler()
def cam(loc,t,lens):
    c=bpy.data.cameras.new('c');c.lens=lens;o=bpy.data.objects.new('c',c);bpy.context.collection.objects.link(o);o.location=loc;look(o,t);bpy.context.scene.camera=o;return o
def render(p):bpy.context.scene.render.filepath=p;bpy.ops.render.render(write_still=True)
