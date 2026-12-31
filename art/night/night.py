# Night watch hero: the goose on a big volume knob, inside a ring of ten lights. python night.py <level 0..10> <out> [w] [spp] [--room]
# --room leaves the goose out, for the page's live goose to stand in.
import os,sys;sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from scene3d import *
ROOM='--room' in sys.argv;a=[x for x in sys.argv[1:] if x!='--room'];LV=float(a[0]);OUT=a[1];W=int(a[2]) if len(a)>2 else 1152;SPP=int(a[3]) if len(a)>3 else 24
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
ringseg(2.27,.07,225,225-270*.72,yon,.02,60);ringseg(2.27,.07,225-270*.72-3.5,-45,off,.02,30)
N=60
for i in range(N+1):
    q=math.radians(225-270*i/N);lit=i/N*10<=LV+1e-6 and LV>0;bpy.ops.mesh.primitive_uv_sphere_add(segments=12,ring_count=8,radius=1,location=(2.0*math.cos(q),.24,CZ+2.0*math.sin(q)),rotation=(0,-q,0));b=bpy.context.object;b.scale=(.075,.026,.026);smooth(b);add(b,won if lit else off)
# the goose: its clay model from art/goose, standing on the knob. It never moves and its face never changes; only the lights do
sys.path.insert(0,os.path.join(os.path.dirname(os.path.abspath(__file__)),'../goose'))
import goose as G,shoot as S
E=bpy.data.objects.new('goose',None);bpy.context.collection.objects.link(E);before=set(bpy.data.objects);ROOM or S.add(G.goose(),0,.014 if W>1000 else .026)
for o in set(bpy.data.objects)-before:o.parent=E
E.location=(0,-.05,-1.205);E.scale=(.96,)*3
# the knob it stands on
mt=mat('knob','#1a191a',.34,metal=.9);tp=mat('ktop','#161516',.28,metal=.85,coat=.3)
cyl(1.86,.40,(0,0,-1.42),mt,.05);cyl(1.62,.03,(0,0,-1.215),tp,.012)
for i in range(150):
    q=math.tau*i/150;bpy.ops.mesh.primitive_cylinder_add(vertices=10,radius=.026,depth=.30,location=(1.865*math.cos(q),1.865*math.sin(q),-1.42));b=bpy.context.object;smooth(b);add(b,mt)
box((.05,.05,.30),(0,-1.89,-1.42),on,.015)
# floor and wall
fl=mat('floor','#0b0a0b',.16);bpy.ops.mesh.primitive_plane_add(size=1,location=(0,-4,-1.63));f=bpy.context.object;f.scale=(60,30,1);add(f,fl)
t=fl.node_tree;nz=t.nodes.new('ShaderNodeTexNoise');nz.inputs['Scale'].default_value=2.2;nz.inputs['Detail'].default_value=8;tc=t.nodes.new('ShaderNodeTexCoord');t.links.new(tc.outputs['Object'],nz.inputs['Vector']);mp=t.nodes.new('ShaderNodeMapRange');mp.inputs[3].default_value=.10;mp.inputs[4].default_value=.30;t.links.new(nz.outputs[0],mp.inputs[0]);t.links.new(mp.outputs[0],P(fl).inputs['Roughness'])
wl=mat('wall','#171516',.75);bpy.ops.mesh.primitive_plane_add(size=1,location=(0,2.6,0),rotation=(math.pi/2,0,0));w=bpy.context.object;w.scale=(60,30,1);add(w,wl)
# light: soft key from above front, warm rims from both sides
k=area((-2.6,-6.5,5.2),(0,0,0),2.6,95,'#ffeedd');look(k,(0,0,.2));k.visible_glossy=False
OC=bpy.data.collections.new('ol');[OC.objects.link(o) for o in E.children_recursive if o.type in('MESH','CURVE')]
for loc,e,col in(() if ROOM else (((4.4,1.2,2.4),250,'#ffb48c'),((-4.4,1.2,2.4),150,'#ffd9c9'),((-2.6,-6,2.6),120,'#ffe9d6'))):
    k=area(loc,(0,0,0),1.4,e,col,3);look(k,(0,0,.2));k.light_linking.receiver_collection=OC;k.visible_glossy=False
k=area((0,-1.5,6.5),(0,0,0),1.5,70,'#ffffff');look(k,(0,0,-1));k.visible_glossy=False
KC=bpy.data.collections.new('kl');[KC.objects.link(o) for o in bpy.data.objects if o.type=='MESH' and o.data.materials and o.data.materials[0].name in('knob','ktop')]
k=area((-2.5,-7,1.2),(0,0,0),1.2,420,'#ffe9dc',4);look(k,(0,-1,-1.4));k.light_linking.receiver_collection=KC
k=area((3.5,-6,2.5),(0,0,0),.8,260,'#ffd2b8',4);look(k,(0,-1,-1.4));k.light_linking.receiver_collection=KC
# straight-on camera with the frame shifted, so the ring stays a true circle: 105 css px per unit, 1440 x 760
VW=1440/105;D=17;c=bpy.data.cameras.new('c');c.lens=36*D/VW;o=bpy.data.objects.new('c',c);bpy.context.collection.objects.link(o);o.location=(0,-D,1.6);o.rotation_euler=(math.pi/2,0,0);s.camera=o
# ring centre sits 330 css px down a 760 px frame
c.shift_y=((CZ-1.6)-(380-330)/105)/VW
render(OUT)
