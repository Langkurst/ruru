# python dance.py <dance> <outdir> [px] [spp] [frames...]   frames omitted = all
import sys,os,time
from ruru import *
import moves
name,out=sys.argv[1],sys.argv[2];px=int(sys.argv[3]);spp=int(sys.argv[4]);fr=[int(x) for x in sys.argv[5:] if x.isdigit()] or list(range(moves.N))
os.makedirs(out,exist_ok=True);s=setup(px,spp);J=build('--nofur' not in sys.argv);lights(J);camera(s,5.6,.30)
REST={k:(o.location.copy(),o.rotation_euler.copy(),o.scale.copy()) for k,o in J.items()}
def show(k,on):
    for o in J[k].children_recursive:o.hide_render=not on
def pose(p):
    for k,o in J.items():
        l,r,sc=REST[k];q=p.get(k,{});o.location=l+Vector(q.get('t',(0,0,0)));o.rotation_euler=(r[0]+math.radians(q.get('r',(0,0,0))[0]),r[1]+math.radians(q.get('r',(0,0,0))[1]),r[2]+math.radians(q.get('r',(0,0,0))[2]));o.scale=q.get('s',(1,1,1))
    for e in'LR':
        shut=p.get('eyes','open')=='shut' or p.get('eyes')==('wink'+e);show('shut'+e,shut);show('open'+e,not shut)
    L=p.get('lid',0)
    for e in'LR':
        op=not p.get('eyes','open') in('shut','wink'+e);show('lidA'+e,op and .1<L<=.3);show('lidB'+e,op and L>.3)
    show('mouth',p.get('sing',0)>.05);m=max(.05,p.get('sing',0));J['mouth'].scale=(1,1,m)
for f in fr:
    t=time.time();p=moves.at(name,f/moves.N);pose(p);render(os.path.join(out,f'{f:03d}.png'));print(name,f,round(time.time()-t,1),flush=True)
