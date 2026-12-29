# Each dance is a loop of whole beats. u runs 0..1 over the loop. t: move, r: degrees (x nod, y lean, z turn), s: size. Lean + is to the viewer's right.
from math import sin,cos,pi,exp
N=48
T=2*pi
def S(u,n=1,p=0):return sin(T*(u*n+p))
def hump(x):x%=1;return sin(pi*x)          # one bounce per unit
def kick(x,k=5):x%=1;return exp(-k*x)*(1-x)**.5 # hits on the beat and dies away
def ease(x):x=max(0,min(1,x));return x*x*(3-2*x)
def sq(a):return(1+a*.55,1+a*.55,1-a)       # squash (+) or stretch (-) keeping the bulk
def wings(l,r,fl=0,fr=0):return{'wingL':{'r':(fl,l,0)},'wingR':{'r':(fr,-r,0)}}  # degrees out from the body
def pop(u):
    # two-step bounce, wings flick up on the beat
    b=u*4;side=1 if int(b)%2==0 else -1;h=hump(b);land=kick(b,9)
    p={'body':{'t':(side*.10*h,0,.20*h),'r':(0,side*8*h,side*6*h),'s':sq(.13*land-.05*h)},**wings(18+50*h,18+50*h)}
    p['footL']={'t':(0,0,.14*h if side>0 else 0)};p['footR']={'t':(0,0,.14*h if side<0 else 0)};p['eyes']='shut' if 2<=b<3.9 else 'open'
    p['browL']=p['browR']={'t':(0,0,.05*h)};return p
def rock(u):
    # headbang: down hard on each beat, wings strumming
    b=u*4;d=kick(b,3.2);x=b%1;st=S(u,8)
    p={'body':{'t':(0,-.10*d,-.03*d),'r':(26*d-7*(1-d),0,5*S(u,1)),'s':sq(.08*d)},'wingL':{'r':(-55,42,0)},'wingR':{'r':(-42+20*st,-22-8*st,0)}}
    p['eyes']='shut' if d>.33 else 'open';p['browL']={'t':(0,0,-.07),'r':(0,14,0)};p['browR']={'t':(0,0,-.07),'r':(0,-14,0)};p['footR']={'t':(0,0,.10*hump(b+.5))};p['sing']=.9*(1-d) if x>.35 else 0;return p
def hiphop(u):
    # lazy lean, two low nods a side, one wing up
    side=S(u,1);b=u*4;d=hump(b);w=ease((side+1)/2)
    p={'body':{'t':(.13*side,0,-.10*d),'r':(9*d,11*side,-12*side),'s':sq(.09*d)},'wingL':{'r':(-20,14+72*(1-w),0)},'wingR':{'r':(-20,-(14+72*w),0)}}
    p['lid']=.2;p['browL']={'t':(0,0,.06*(1-w))};p['browR']={'t':(0,0,.06*w)};p['pupilL']=p['pupilR']={'t':(.05*side,0,0)};return p
def dance(u):
    # four on the floor: big jumps, wings straight up
    b=u*4;h=hump(b)**.8;l=kick(b,8);a=112+18*S(u,8)
    p={'body':{'t':(0,0,.42*h),'r':(-5*h,5*S(u,2),0),'s':sq(.18*l-.08*h)},**wings(a,a,-10,-10)}
    for f in('footL','footR'):p[f]={'t':(0,0,.36*h),'r':(-25*h,0,0)}
    p['eyes']='shut' if 1<=b%4<3 else 'open';p['sing']=.4+.6*h;p['browL']=p['browR']={'t':(0,0,.07*h)};return p
def jazz(u):
    # slow swing side to side, a wing click, a wink
    side=S(u,1);b=u*4;tr=(b%1);sw=hump(b)*(1 if tr<.66 else .8)
    p={'body':{'t':(.16*side,0,.03*sw),'r':(0,14*side,10*S(u,1,.1)),'s':sq(.04*S(u,4))},'wingL':{'r':(-35,30+24*hump(b+.5)*(b%2>=1),0)},'wingR':{'r':(-35,-30-24*hump(b+.5)*(b%2<1),0)}}
    p['eyes']='winkR' if 1.0<=b<2.0 else 'open';p['footR']={'t':(0,0,.10*hump(b)),'r':(-14*hump(b),0,0)};p['browL']={'t':(0,0,.07)};p['lid']=.18;return p
def classical(u):
    # conducting: long arcs, eyes shut, up on the toes
    a=S(u,1);c=cos(T*u);up=.5-.5*c
    p={'body':{'t':(.05*a,0,.09*up),'r':(-5*up,8*a,5*a),'s':sq(-.05*up+.02)},'wingL':{'r':(-30+15*c,55+42*a,0)},'wingR':{'r':(-30-15*c,-(55+42*S(u,1,.18)),0)}}
    p['eyes']='shut';p['browL']=p['browR']={'t':(0,0,.09*up)};return p
def chill(u):
    # lo-fi: a small slow nod
    b=u*2;d=hump(b);p={'body':{'t':(0,0,-.03*d),'r':(7*d,4*S(u,1),0),'s':sq(.05*d)},**wings(6+5*d,6+5*d)};p['eyes']='shut' if .12<u<.88 else 'open';p['browL']=p['browR']={'t':(0,0,.05+.03*d)};return p
def latin(u):
    # hips: figure of eight with a shimmy
    p={'body':{'t':(.17*S(u,2),0,.04*S(u,4)),'r':(0,-13*S(u,2),14*S(u,2,.12)),'s':sq(.05*S(u,4,.25))},**wings(48+12*S(u,8),48-12*S(u,8),-25,-25)}
    p['footL']={'t':(0,0,.10*max(0,S(u,2)))};p['footR']={'t':(0,0,.10*max(0,-S(u,2)))};p['eyes']='shut' if .5<=u<.98 else 'open';return p
D=dict(pop=pop,rock=rock,hiphop=hiphop,dance=dance,jazz=jazz,classical=classical,chill=chill,latin=latin,idle=lambda u:{})
D['calm']=lambda u:{'body':{'r':(4,3,0),'s':sq(.03)},'eyes':'shut','browL':{'t':(0,0,.05)},'browR':{'t':(0,0,.05)},**wings(4,4)}
D['aware']=lambda u:{'body':{'r':(-3,-5,8),'s':sq(-.02)},'browL':{'t':(0,0,.12),'r':(0,-6,0)},'browR':{'t':(0,0,-.02)},'pupilL':{'t':(.05,0,.02)},'pupilR':{'t':(.05,0,.02)},**wings(10,10)}
def at(name,u):return D[name](u)
