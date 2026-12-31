# Clothes, as a sample picture only: python outfits.py [size] [samples] out.png. Nothing here is in the app.
import sys
from goose import *
import shoot
from PIL import Image
shoot.PRINTS=0;shoot.DENTS=.06;shoot.SSS=0;shoot.SMOOTH=30
COL.update(felt='#8a5a2e',ribbon='#2a1511',denim='#3f6ea8',knit='#7a2f55',cuff='#e9c33c',cap='#5b6fc4',pom='#f4efe4')
def lathe(P,t,c=(0,0,0),tilt=0,sad=0): # a turned shape: P is the outline as (radius, height); sad lifts the two sides, like a cowboy brim
    P=[A(q,float) for q in P];C,S=math.cos(math.radians(tilt)),math.sin(math.radians(tilt))
    def f(p):
        q=p-A(c,float);x=C*q[...,0]-S*q[...,2];z=S*q[...,0]+C*q[...,2];z=z-sad*x*x*(np.abs(x)>0);w=np.stack([np.hypot(x,q[...,1]),z],-1);d=None
        for a,b in zip(P,P[1:]):
            e=b-a;h=np.clip(((w-a)@e)/(e@e),0,1);k=np.linalg.norm(w-a-h[...,None]*e,axis=-1)-t;d=k if d is None else smin(d,k,.02)
        return d
    return f
def cowboy(P): # much too small, and level
    c=(0,.0,3.085);crown=lathe([(0,.25),(.10,.27),(.155,.21),(.185,.02)],.030,c)
    dent=ball((0,0,3.43),(.045,.22,.09));P+=[('f_hat','felt',lambda p:smax(crown(p),-dent(p),.04)),('f_brim','felt',lathe([(.10,.0),(.40,.0)],.024,c,sad=.75)),('f_band','ribbon',lathe([(.198,.045),(.193,.085)],.022,c))]
def bucket(P):
    c=(0,.03,3.085);P.append(('f_hat','denim',lathe([(0,.31),(.20,.30),(.235,.27),(.285,.06),(.42,-.045)],.026,c,tilt=-4)));P.append(('f_band','cuff',lathe([(.283,.085),(.270,.135)],.034,c,tilt=-4)))
def jumper(P): # knitted for a goose: nearly all of it is neck
    body=[f for n,m,f in P if n=='body'][0]
    def shell(f,o,lo,hi,rib=0,k=70):
        def g(p):
            z=p[...,2];a=np.arctan2(p[...,1],p[...,0]);return smax(f(p)-o-(rib*np.cos(a*k)if rib else 0),np.maximum(lo-z,z-hi),.02)
        return g
    P+=[('knit','knit',shell(body,.045,.42,2.42)),('hem','knit',shell(body,.066,.36,.52)),('collar','knit',shell(body,.075,2.26,2.52)),]+[('stripe','cuff',shell(body,.056,z,z+.10)) for z in(.72,.98,1.24,1.50,1.76,2.02)]
    for w in[f for n,m,f in P if n=='wing']:P+=[('sleeve','knit',shell(w,.036,.50,1.75)),('cuffs','knit',shell(w,.050,.44,.56))]
def night(P): # asleep on its feet, eyes open
    P+=[('f_hat','cap',join([lathe([(0,.10),(.20,.06),(.245,.0)],.03,(0,.02,3.09)),curve([(0,.02,3.13),(.05,0,3.33),(.24,0,3.45),(.43,0,3.29),(.50,0,3.0)],[.22,.165,.115,.08,.045])],.06)),('f_band','pom',lathe([(.262,-.02),(.262,.03)],.042,(0,.02,3.09))),('f_pom','pom',ball((.51,-.01,2.88),.095))]
SET4=((cowboy,'#7a2c16'),(bucket,'#1f4a4a'),(jumper,'#b98a2a'),(night,'#262a52'))
if __name__=='__main__':
    W=int(sys.argv[1]);n=int(sys.argv[2]);H=W*7//5;im=[]
    for f,bg in SET4:
        clear();shoot.SET=bg;P=goose();f(P);add(P,0,.03 if W<400 else .016);studio(W,H,0,9.3,cz=1.72,samples=n);light();go(f'/tmp/o_{f.__name__}.png');im.append(np.array(Image.open(f'/tmp/o_{f.__name__}.png').convert('RGB')))
    Image.fromarray(np.hstack(im)).save(sys.argv[3])
