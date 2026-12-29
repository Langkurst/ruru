# Not under the MIT licence. See LICENSE-OWL.md.
# Bakes the light for the live Ruru: each material on a ball, lit by the same lamps as the big pictures.
import sys,os,math;sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
import bpy
from ruru import *
os.makedirs('mc',exist_ok=True)
SM=dict(blk=lambda:mat('b','#34333a',.28,coat=.8),pad=lambda:mat('p','#101013',.75),sil=lambda:mat('s','#6c6c74',.25,metal=1),beak=lambda:mat('k','#f7a92e',.3,coat=.5,sss=.1),foot=lambda:mat('k','#f79a22',.45,coat=.25,sss=.15),lid=lambda:mat('l','#a55f31',.75,sheen=.4,sss=.1),wht=lambda:mat('w','#f6ead6',.22,coat=1,sss=.1),gls=lambda:mat('g','#000000',.06,coat=1),
 cream=lambda:mat('c','#f8e6c6',.6,sss=.1,sheen=.3))
FU=dict(f=('#8f4c22','#b4662f'),b=('#fbe6c2','#fff3dc'),d=('#5a3019','#8f5129'),w=('#6e3b1c','#8a4d28'))
def run(n,m,fz=None,px=128,spp=96):
    s=setup(px,spp);o=sph(1,(0,0,0),(1,1,1),m())
    if fz:fuzz(o,9000,.075,mat('h',fz,.5,sheen=.3),14)
    k=area((-2.6,-6.5,5.2),(0,0,0),2.6,170,'#ffeedd');look(k,(0,0,0))
    for loc,e,col in(((4.4,1.6,2.4),560,'#ff8f5e'),((-4.4,1.6,2.4),420,'#ffc06a'),((-1.6,-6,2.6),380,'#ffe9d6'),((0,3,4.5),260,'#ff7a48')):
        a=area(loc,(0,0,0),1.4,e,col,3);look(a,(0,0,.1))
    area((0,-1.5,-3.2),(math.pi,0,0),3,40,'#ff6a30')
    c=bpy.data.cameras.new('c');c.type='ORTHO';c.ortho_scale=2.04 if not fz else 2.0;q=bpy.data.objects.new('c',c);bpy.context.collection.objects.link(q);q.location=(0,-10,.94);look(q,(0,0,0));s.camera=q
    s.render.filepath=os.path.abspath(f'mc/{n}.png');bpy.ops.render.render(write_still=True)
for n in(sys.argv[1:] or [*SM,*FU]):
    run(n,SM[n] if n in SM else (lambda n=n:mat(n,FU[n][0],.8,sss=.15,sheen=.5)),FU[n][1] if n in FU else None)
