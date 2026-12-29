# Not under the MIT licence. See LICENSE-OWL.md.
# Ruru, the cuter build, with joints for dancing. Everything hangs off `root` (pivot between the feet).
import os,sys,math;sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
import bpy
from mathutils import Vector
from owl3d import *
def P(m):return next(x for x in m.node_tree.nodes if x.type=='BSDF_PRINCIPLED')
def empty(n,loc,p=None):
    g=bpy.data.objects.new(n,None);bpy.context.collection.objects.link(g);g.parent=p;g.location=loc;return g
def fuzz(o,n,ln,m,child=14):
    bpy.context.view_layer.objects.active=o;o.modifiers.new('h','PARTICLE_SYSTEM');st=o.particle_systems[-1].settings;st.type='HAIR';st.count=n;st.hair_length=ln;st.hair_step=3;st.child_type='INTERPOLATED';st.rendered_child_count=child;st.child_percent=2
    st.root_radius=.9;st.tip_radius=.15;st.radius_scale=.0045;st.roughness_2=.012;st.roughness_endpoint=.02;st.roughness_1=.006;st.child_length=1;st.use_advanced_hair=True
    st.normal_factor=ln*.55;st.object_align_factor=(0,0,-ln*.75);st.factor_random=ln*.25;o.data.materials.append(m);st.material=len(o.data.materials)
def iris_mat():
    im=mat('iris','#f7a80d',.18,coat=1);t=im.node_tree;p=P(im);n=t.nodes.new;L=t.links.new
    tc=n('ShaderNodeTexCoord');sx=n('ShaderNodeSeparateXYZ');L(tc.outputs['Object'],sx.inputs[0]);at=n('ShaderNodeMath');at.operation='ARCTAN2';L(sx.outputs[2],at.inputs[0]);L(sx.outputs[0],at.inputs[1])
    cb=n('ShaderNodeCombineXYZ');L(at.outputs[0],cb.inputs[0]);nz=n('ShaderNodeTexNoise');nz.inputs['Scale'].default_value=9;nz.inputs['Detail'].default_value=4;L(cb.outputs[0],nz.inputs['Vector'])
    ln=n('ShaderNodeVectorMath');ln.operation='LENGTH';c2=n('ShaderNodeCombineXYZ');L(sx.outputs[0],c2.inputs[0]);L(sx.outputs[2],c2.inputs[2]);L(c2.outputs[0],ln.inputs[0])
    rp=n('ShaderNodeValToRGB');e=rp.color_ramp.elements;e[0].position=.6;e[0].color=srgb('#ffd84a');e[1].position=1;e[1].color=srgb('#b4520a');k=e.new(.88);k.color=srgb('#fb9f14');L(ln.outputs['Value'],rp.inputs[0])
    mx=n('ShaderNodeMix');mx.data_type='RGBA';mx.blend_type='MULTIPLY';mx.inputs[0].default_value=.4;L(rp.outputs[0],mx.inputs[6]);r2=n('ShaderNodeValToRGB');r2.color_ramp.elements[0].position=.35;r2.color_ramp.elements[0].color=(.45,.3,.2,1);r2.color_ramp.elements[1].position=.62;L(nz.outputs[0],r2.inputs[0]);L(r2.outputs[0],mx.inputs[7])
    L(mx.outputs[2],p.inputs['Base Color']);L(mx.outputs[2],p.inputs['Emission Color']);p.inputs['Emission Strength'].default_value=.5;return im
A,B,C=1.24,1.08,1.20
def fy(x,z):return -B*math.sqrt(max(.02,1-(x/A)**2-(z/C)**2))
def build(fur_on=True):
    fur=mat('fur','#8f4c22',.8,sss=.15,sheen=.5);dk=mat('fdk','#5a3019',.8,sheen=.4);wing=mat('wing','#6e3b1c',.8,sheen=.4);bel=mat('belly','#fbe6c2',.8,sss=.2,sheen=.4);cr=mat('cream','#f8e6c6',.6,sss=.1)
    pup=mat('pup','#0d0806',.05,coat=1);wh=mat('wh','#ffffff',.2,emit=.9);bk=mat('beak','#f7a92e',.3,coat=.5);bl=mat('blk','#34333a',.28,coat=.8);pad=mat('pad','#101013',.75);led=mat('led','#ffb02e',.4,emit=4);sil=mat('sil','#6c6c74',.25,metal=1);chk=mat('ch','#ff8a72',.75,emit=.12,sss=.2);im=iris_mat();lidm=mat('lid','#74411f',.8,sheen=.4)
    J={};root=empty('root',(0,0,-1.24));J['root']=root;b=empty('body',(0,0,1.24),root);J['body']=b
    body=sph(1,(0,0,0),(A,B,C),fur,b);belly=sph(1,(0,-.36,-.62),(.84,.78,.56),bel,b)
    # head fluff
    for x,z,r in((-.09,1.22,-.35),(.02,1.27,.05),(.12,1.21,.42)):tube([(x*.4,-.45,1.02),(x*.9,-.52,1.16),(x*1.5+math.sin(r)*.10,-.60,z+.06)],.05,fur,b,True)
    furry=[(body,'f'),(belly,'b')]
    for s,nm in((-1,'L'),(1,'R')):
        x,z=s*.47,.13;g=empty('eye'+nm,(x,fy(x,z)+.02,z),b);g.rotation_euler=(math.radians(-5),0,math.radians(s*19));J['eye'+nm]=g
        d=sph(1,(0,.07,0),(.62,.20,.61),dk,g);furry.append((d,'d'))
        op=empty('open'+nm,(0,0,0),g);J['open'+nm]=op
        sph(1,(0,-.07,0),(.48,.17,.48),im,op);pu=empty('pupil'+nm,(0,0,0),op);J['pupil'+nm]=pu
        sph(1,(0,-.145,-.01),(.375,.135,.375),pup,pu);sph(1,(-.13,-.268,.15),(.125,.03,.125),wh,pu);sph(1,(.13,-.270,-.14),(.06,.02,.06),wh,pu);sph(1,(.17,-.262,.10),(.03,.012,.03),wh,pu)
        sh=empty('shut'+nm,(0,0,0),g);J['shut'+nm]=sh
        c=sph(1,(0,-.07,0),(.49,.27,.49),lidm,sh)
        pts=[]
        for i in range(17):
            u=-.36+.72*i/16;v=.10-1.9*u*u;pts.append((u,-.07-.27*math.sqrt(max(.01,1-(u/.49)**2-(v/.49)**2))-.014,v))
        tube(pts,.034,pup,sh)
        # half-shut lids: a cap over the eye cut on a slant, outer end lower (sleepy, never cross)
        for lv,zc in(('A',.62),('B',.24)):
            ld=empty('lid'+lv+nm,(0,-.07,0),g);J['lid'+lv+nm]=ld;tl=s*math.radians(11);nv=Vector((math.sin(tl),0,math.cos(tl)));sx,sy,sz=.50,.285,.50
            bpy.ops.mesh.primitive_uv_sphere_add(segments=96,ring_count=48,radius=1);o=bpy.context.object;bpy.ops.object.mode_set(mode='EDIT');bpy.ops.mesh.select_all(action='SELECT');bpy.ops.mesh.bisect(plane_co=nv*zc,plane_no=nv,clear_inner=True);bpy.ops.object.mode_set(mode='OBJECT');smooth(o);o.parent=ld;o.scale=(sx,sy,sz);add(o,lidm)
            R=math.sqrt(1-zc*zc);pts=[]
            for q in range(15):
                a=math.pi*(.03+.94*q/14);x,y,z=R*math.cos(a),-R*math.sin(a),zc;pts.append((sx*(x*math.cos(tl)+z*math.sin(tl)),sy*y-.004,sz*(-x*math.sin(tl)+z*math.cos(tl))))
            tube(pts,.017,pup,ld)
        br=empty('brow'+nm,(s*.56,0,.80),b);J['brow'+nm]=br
        pts=bez((s*1.0,.60),(s*.64,1.0),(s*.16,.80));tube([(u-s*.56,fy(u,v)-.075,v-.80) for u,v in pts],.058,cr,br,True)
        sph(1,(s*.84,fy(s*.84,-.34)-.075,-.34),(.20,.075,.115),chk,b,(0,0,math.radians(s*40)))
        w=empty('wing'+nm,(s*1.08,.0,.14),b);J['wing'+nm]=w
        wo=sph(1,(s*.12,-.03,-.44),(.17,.42,.56),wing,w,(0,math.radians(s*-9),0));furry.append((wo,'w'))
        c=cyl(.50,.20,(s*1.34,0,.08),pad,.09,b,(0,math.pi/2,0),(1,.76,1));cyl(.47,.24,(s*1.50,0,.08),bl,.10,b,(0,math.pi/2,0),(1,.76,1));cyl(.31,.05,(s*1.625,0,.08),sil,.02,b,(0,math.pi/2,0),(1,.74,1));cyl(.28,.05,(s*1.64,0,.08),bl,.02,b,(0,math.pi/2,0),(1,.74,1));sph(.06,(s*1.50,-.35,.10),(1,.5,1),led,b)
        f=empty('foot'+nm,(s*.36,-.55,0),root);J['foot'+nm]=f
        for k in(-1,0,1):sph(1,(k*.125,-.40,.02),(.09,.21,.085),bk,f,(0,0,math.radians(k*12)))
    tube([(0,fy(0,z)-.045,z) for z in(.62,.52,.42,.32)],.05,cr,b)
    be=empty('beak',(0,fy(0,-.10)-.10,-.10),b);J['beak']=be
    bpy.ops.mesh.primitive_cone_add(vertices=64,radius1=.135,depth=.26,location=(0,-.06,.02),rotation=(math.radians(152),0,0));o=bpy.context.object;m=o.modifiers.new('b','BEVEL');m.width=.05;m.segments=6;q=o.modifiers.new('s','SUBSURF');q.levels=q.render_levels=2;smooth(o);add(o,bk,be)
    # open mouth (singing), hidden unless used
    mo=empty('mouth',(0,fy(0,-.36)-.02,-.33),b);J['mouth']=mo;sph(1,(0,0,0),(.12,.10,.13),mat('mth','#5a1410',.5),mo);sph(1,(0,-.06,-.05),(.075,.05,.05),mat('tng','#ff6f61',.5,sss=.2),mo)
    band=[(1.40*math.cos(a),0,.10+1.24*math.sin(a)) for a in[math.pi*i/30 for i in range(31)]]
    tube(band,.09,bl,b);tube([(x*.955,0,.10+(z-.10)*.955) for x,_,z in band[5:26]],.105,pad,b);tube([(x,-.09,z) for x,_,z in band[3:28]],.014,sil,b)
    if fur_on:
        H={'f':(mat('hfur','#b4662f',.5,sheen=.3),6500,.065,16),'d':(mat('hdk','#8f5129',.55,sheen=.3),1500,.045,14),'b':(mat('hbel','#fff3dc',.6,sheen=.3),3400,.045,14),'w':(mat('hw','#8a4d28',.55,sheen=.3),2200,.06,14)}
        for o,k in furry:m,n,l,c=H[k];fuzz(o,n,l,m,c)
    return J
def lights(J):
    k=area((-2.6,-6.5,5.2),(0,0,0),2.6,170,'#ffeedd');look(k,(0,0,0));k.visible_glossy=False
    for loc,e,col in(((4.4,1.6,2.4),560,'#ff8f5e'),((-4.4,1.6,2.4),420,'#ffc06a'),((-1.6,-6,2.6),380,'#ffe9d6'),((0,3,4.5),260,'#ff7a48')):
        k=area(loc,(0,0,0),1.4,e,col,3);look(k,(0,0,.1));k.visible_glossy=False
def setup(px,spp,transparent=True):
    s=reset(px,px,spp);s.cycles.max_bounces=5;s.cycles.adaptive_threshold=.04;s.cycles.seed=3;s.render.film_transparent=transparent;s.render.image_settings.color_mode='RGBA';s.render.use_persistent_data=True;world('#0a0a0c',.35);return s
def camera(s,view=4.1,cz=.05):
    D=17;c=bpy.data.cameras.new('c');c.lens=36*D/view;o=bpy.data.objects.new('c',c);bpy.context.collection.objects.link(o);o.location=(0,-D,1.6);o.rotation_euler=(math.pi/2,0,0);s.camera=o;c.shift_y=(cz-1.6)/view
