# Night watch hero: the owl on a big volume knob, inside a ring of ten lights. python night.py <level 0..10> <out> [w] [spp] [lid]
import os,sys;sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
import owl3d as O
from owl3d import *
a=sys.argv[1:];LV=float(a[0]);OUT=a[1];W=int(a[2]) if len(a)>2 else 1152;SPP=int(a[3]) if len(a)>3 else 24;LID=float(a[4]) if len(a)>4 else None
H=int(W*.5278);s=reset(W,H,SPP);s.cycles.max_bounces=6;s.cycles.adaptive_threshold=.03;s.cycles.seed=3
world('#0a0a0c',.25)
def P(m):return next(x for x in m.node_tree.nodes if x.type=='BSDF_PRINCIPLED')
def glow(n,col,cam_s,light_s):
    m=bpy.data.materials.new(n);m.use_nodes=True;t=m.node_tree;t.nodes.clear();e=t.nodes.new('ShaderNodeEmission');o=t.nodes.new('ShaderNodeOutputMaterial');lp=t.nodes.new('ShaderNodeLightPath');mx=t.nodes.new('ShaderNodeMix');mx.inputs[2].default_value=light_s;mx.inputs[3].default_value=cam_s
    lw=t.nodes.new('ShaderNodeLayerWeight');lw.inputs[0].default_value=.35;cr=t.nodes.new('ShaderNodeValToRGB');hot,c=col;cr.color_ramp.elements[0].color=srgb(hot);cr.color_ramp.elements[1].color=srgb(c);cr.color_ramp.elements[1].position=.55
    t.links.new(lw.outputs['Facing'],cr.inputs[0]);t.links.new(cr.outputs[0],e.inputs[0]);t.links.new(lp.outputs['Is Camera Ray'],mx.inputs[0]);t.links.new(mx.outputs[0],e.inputs[1]);t.links.new(e.outputs[0],o.inputs[0]);return m
CZ=.12
def ringseg(R,r,a0,a1,m,y=0,n=24):
    pts=[(R*math.cos(math.radians(q)),y+.22,CZ+R*math.sin(math.radians(q))) for q in[a0+(a1-a0)*i/n for i in range(n+1)]]
    c=bpy.data.curves.new('t','CURVE');c.dimensions='3D';c.bevel_depth=r;c.bevel_resolution=8;sp=c.splines.new('POLY');sp.points.add(n)
    for i,q in enumerate(pts):sp.points[i].co=(*q,1)
    sp.use_smooth=True;o=bpy.data.objects.new('t',c);bpy.context.collection.objects.link(o);c.materials.append(m)
    for q in(pts[0],pts[-1]):
        bpy.ops.mesh.primitive_uv_sphere_add(segments=32,ring_count=16,radius=r,location=q);b=bpy.context.object;smooth(b);add(b,m)
off=mat('off','#2b2829',.22,coat=.6);on=glow('on',('#ff7a48','#fd4a22'),1.05,15);yon=glow('yon',('#ffe07a','#ffc51f'),1.0,6);won=glow('won',('#ffffff','#f4efe9'),1.0,2.2)
# ten lights over 270 degrees, clockwise from lower left
for i in range(10):
    st=225-27*i-(1.9 if i else 0);en=225-27*(i+1)+(1.9 if i<9 else 0);ringseg(2.62,.135,st,en,on if i<LV else off)
if '--novol' in sys.argv:ringseg(2.27,.07,225,-45,off,.02,90) # the app draws its own volume over this dark tube
else:ringseg(2.27,.07,225,225-270*.72,yon,.02,60);ringseg(2.27,.07,225-270*.72-3.5,-45,off,.02,30)
N=60
for i in range(N+1):
    q=math.radians(225-270*i/N);lit=i/N*10<=LV+1e-6 and LV>0;bpy.ops.mesh.primitive_uv_sphere_add(segments=12,ring_count=8,radius=1,location=(2.0*math.cos(q),.24,CZ+2.0*math.sin(q)),rotation=(0,-q,0));b=bpy.context.object;b.scale=(.075,.026,.026);smooth(b);add(b,won if lit else off)
# owl
lid=LID if LID is not None else (1 if LV>=10 else {8:.2,9:.5}.get(int(LV),0))
E=owl((0,-.15,.12),.98,0,True,False);E.rotation_euler=(math.radians(1),0,0)
mm=bpy.data.materials
wg=mat('wing','#6e3b1c',.8,sheen=.4)
for o in E.children:
    if o.type=='MESH' and o.data.materials and o.data.materials[0].name=='fdk':add(o,wg,E)
P(mm['fur']).inputs['Base Color'].default_value=srgb('#8f4c22');P(mm['fdk']).inputs['Base Color'].default_value=srgb('#4a2816')
# iris: amber with fine spokes, a little light of its own
im=mm['iris'];t=im.node_tree;p=P(im);tc=t.nodes.new('ShaderNodeTexCoord');sx=t.nodes.new('ShaderNodeSeparateXYZ');t.links.new(tc.outputs['Object'],sx.inputs[0])
at=t.nodes.new('ShaderNodeMath');at.operation='ARCTAN2';t.links.new(sx.outputs[2],at.inputs[0]);t.links.new(sx.outputs[0],at.inputs[1])
cb=t.nodes.new('ShaderNodeCombineXYZ');t.links.new(at.outputs[0],cb.inputs[0]);nz=t.nodes.new('ShaderNodeTexNoise');nz.inputs['Scale'].default_value=9;nz.inputs['Detail'].default_value=4;t.links.new(cb.outputs[0],nz.inputs['Vector'])
ln=t.nodes.new('ShaderNodeVectorMath');ln.operation='LENGTH';c2=t.nodes.new('ShaderNodeCombineXYZ');t.links.new(sx.outputs[0],c2.inputs[0]);t.links.new(sx.outputs[2],c2.inputs[2]);t.links.new(c2.outputs[0],ln.inputs[0])
rp=t.nodes.new('ShaderNodeValToRGB');e=rp.color_ramp.elements;e[0].position=.55;e[0].color=srgb('#ffcf3a');e[1].position=1;e[1].color=srgb('#a84a08');k=e.new(.86);k.color=srgb('#f79a12');t.links.new(ln.outputs['Value'],rp.inputs[0])
mx=t.nodes.new('ShaderNodeMix');mx.data_type='RGBA';mx.blend_type='MULTIPLY';mx.inputs[0].default_value=.55;t.links.new(rp.outputs[0],mx.inputs[6]);r2=t.nodes.new('ShaderNodeValToRGB');r2.color_ramp.elements[0].position=.35;r2.color_ramp.elements[0].color=(.45,.3,.2,1);r2.color_ramp.elements[1].position=.62;t.links.new(nz.outputs[0],r2.inputs[0]);t.links.new(r2.outputs[0],mx.inputs[7])
t.links.new(mx.outputs[2],p.inputs['Base Color']);t.links.new(mx.outputs[2],p.inputs['Emission Color']);p.inputs['Emission Strength'].default_value=.45;p.inputs['Coat Weight'].default_value=1
# eyelids: a cap over each eye, cut level, that comes down as the noise goes
eyes=[o for o in bpy.data.objects if o.name.startswith('eye')]
def lidcap(g,zc,up,tilt,m):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=96,ring_count=48,radius=1);o=bpy.context.object;o.rotation_euler=(0,0,0);bpy.ops.object.mode_set(mode='EDIT');bpy.ops.mesh.select_all(action='SELECT')
    n=Vector((math.sin(tilt),0,math.cos(tilt)));bpy.ops.mesh.bisect(plane_co=n*zc,plane_no=n,clear_inner=up,clear_outer=not up);bpy.ops.object.mode_set(mode='OBJECT');smooth(o);o.parent=g;o.location=(0,-.07,0);o.scale=(.45,.30,.45);add(o,m)
    R=math.sqrt(max(0,1-zc*zc));pts=[]
    for i in range(15):
        q=math.pi*(.05+.9*i/14);x,y,z=R*math.cos(q),-R*math.sin(q),zc;pts.append((.45*(x*math.cos(tilt)+z*math.sin(tilt)),-.07-.303*(-y),.45*(-x*math.sin(tilt)+z*math.cos(tilt))))
    tube(pts,.014,mm['pup'],g)
SHUT=lid>=.99
lm=mm['fdk'].copy();P(lm).inputs['Base Color'].default_value=srgb('#6a3c22')
for g in eyes:
    sd=1 if g.location.x>0 else -1
    if SHUT:
        bpy.ops.mesh.primitive_uv_sphere_add(segments=96,ring_count=48,radius=1,location=(0,-.07,0));o=bpy.context.object;smooth(o);o.parent=g;o.scale=(.45,.30,.45);add(o,lm)
        # shut in a smile: the line curves up in the middle
        pts=[]
        for i in range(17):
            x=-.34+.68*i/16;z=.07-1.15*x*x*1.1;y=-.07-.30*math.sqrt(max(.01,1-(x/.45)**2-(z/.45)**2))-.012;pts.append((x,y,z))
        tube(pts,.030,mm['pup'],g)
    elif lid>.02:
        lidcap(g,.99-1.15*lid,True,sd*math.radians(4),lm)
# feet, beak, chest marks and cheeks forward of the fur
for o in bpy.data.objects:
    if o.parent!=E:continue
    n=o.data.materials[0].name if getattr(o.data,'materials',None) else ''
    if n=='beak' and o.location.z<-1:o.location.y=-.98;o.scale=(.085,.2,.085)
    elif n=='beak':o.location.y-=.10;o.scale=(1.15,1.1,1.15)
    elif n=='chev':o.location.y-=.045
    elif n.startswith('ch'):o.location.y-=.03
    elif n=='cream':o.location.y-=.05
# fur: short hair on every furry part
def fuzz(o,n,ln,m,child=14):
    bpy.context.view_layer.objects.active=o;md=o.modifiers.new('h','PARTICLE_SYSTEM');ps=o.particle_systems[-1];st=ps.settings;st.type='HAIR';st.count=n;st.hair_length=ln;st.hair_step=3;st.child_type='INTERPOLATED';st.rendered_child_count=child;st.child_percent=2
    st.root_radius=.9;st.tip_radius=.15;st.radius_scale=.0045;st.roughness_2=.012;st.roughness_endpoint=.02;st.roughness_1=.006;st.child_length=1;st.use_advanced_hair=True
    st.normal_factor=ln*.55;st.object_align_factor=(0,0,-ln*.75);st.factor_random=ln*.25
    o.data.materials.append(m);st.material=len(o.data.materials)
if '--nofur' not in sys.argv and '--stage' not in sys.argv:
    hf=mat('hfur','#b4662f',.5,sheen=.3);hd=mat('hdk','#8a4d28',.55,sheen=.3);hb=mat('hbel','#ffe9c4',.55,sheen=.3)
    for o in list(bpy.data.objects):
        if o.type!='MESH' or not o.data.materials:continue
        n=o.data.materials[0].name
        if n=='fur' and o.parent==E:fuzz(o,6500,.06,hf,16)
        elif n=='belly':fuzz(o,3400,.04,hb)
        elif n=='wing':fuzz(o,2200,.055,hd)
        elif n=='fdk' and o.parent in eyes and o.location.y>0:fuzz(o,1500,.045,hd)
# knob he stands on
mt=mat('knob','#1a191a',.34,metal=.9);tp=mat('ktop','#161516',.28,metal=.85,coat=.3)
cyl(1.86,.40,(0,0,-1.42),mt,.05);cyl(1.62,.03,(0,0,-1.215),tp,.012)
for i in range(150):
    q=math.tau*i/150;bpy.ops.mesh.primitive_cylinder_add(vertices=10,radius=.026,depth=.30,location=(1.865*math.cos(q),1.865*math.sin(q),-1.42));b=bpy.context.object;smooth(b);add(b,mt)
box((.05,.05,.30),(0,-1.89,-1.42),on,.015)
# floor and wall
fl=mat('floor','#0b0a0b',.16);bpy.ops.mesh.primitive_plane_add(size=1,location=(0,-4,-1.63));f=bpy.context.object;f.scale=(60,30,1);add(f,fl)
t=fl.node_tree;nz=t.nodes.new('ShaderNodeTexNoise');nz.inputs['Scale'].default_value=2.2;nz.inputs['Detail'].default_value=8;tc=t.nodes.new('ShaderNodeTexCoord');t.links.new(tc.outputs['Object'],nz.inputs['Vector']);mp=t.nodes.new('ShaderNodeMapRange');mp.inputs[3].default_value=.10;mp.inputs[4].default_value=.30;t.links.new(nz.outputs[0],mp.inputs[0]);t.links.new(mp.outputs[0],P(fl).inputs['Roughness'])
wl=mat('wall','#171516',.75);bpy.ops.mesh.primitive_plane_add(size=1,location=(0,2.6,0),rotation=(math.pi/2,0,0));w=bpy.context.object;w.scale=(60,30,1);add(w,wl)
# light: soft key from above front, cool rims from both sides
k=area((-2.6,-6.5,5.2),(0,0,0),2.6,150,'#ffeedd');look(k,(0,0,.2));k.visible_glossy=False
OC=bpy.data.collections.new('ol');[OC.objects.link(o) for o in E.children_recursive if o.type in('MESH','CURVE')]
for loc,e,col in(((4.4,1.2,2.4),460,'#ffc9ab'),((-4.4,1.2,2.4),260,'#ffd9c9'),((-1.6,-6,2.6),330,'#ffe9d6')):
    k=area(loc,(0,0,0),1.4,e,col,3);look(k,(0,0,.2));k.light_linking.receiver_collection=OC;k.visible_glossy=False
k=area((0,-1.5,6.5),(0,0,0),1.5,70,'#ffffff');look(k,(0,0,-1));k.visible_glossy=False
KC=bpy.data.collections.new('kl');[KC.objects.link(o) for o in bpy.data.objects if o.type=='MESH' and o.data.materials and o.data.materials[0].name in('knob','ktop')]
k=area((-2.5,-7,1.2),(0,0,0),1.2,420,'#ffe9dc',4);look(k,(0,-1,-1.4));k.light_linking.receiver_collection=KC
k=area((3.5,-6,2.5),(0,0,0),.8,260,'#ffd2b8',4);look(k,(0,-1,-1.4));k.light_linking.receiver_collection=KC
# straight-on camera with the frame shifted, so the ring stays a true circle: 105 css px per unit, 1440 x 760
VW=1440/105;D=17;c=bpy.data.cameras.new('c');c.lens=36*D/VW;o=bpy.data.objects.new('c',c);bpy.context.collection.objects.link(o);o.location=(0,-D,1.6);o.rotation_euler=(math.pi/2,0,0);s.camera=o
# ring centre sits 330 css px down a 760 px frame
c.shift_y=((CZ-1.6)-(380-330)/105)/VW
if '--stage' in sys.argv:
    for o in E.children_recursive:o.hide_render=True
if '--eyes' in sys.argv:s.render.use_border=True;s.render.use_crop_to_border=True;s.render.border_min_x=.40;s.render.border_max_x=.60;s.render.border_min_y=.48;s.render.border_max_y=.68
if '--crop' in sys.argv:s.render.use_border=True;s.render.use_crop_to_border=True;s.render.border_min_x=.10;s.render.border_max_x=.90;s.render.border_min_y=0;s.render.border_max_y=1
render(OUT)
