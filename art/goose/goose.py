# Number 8's joke, not its bird: one smooth lump, two beads, one big beak, nothing else on the face.
import sys
from shoot import *
import shoot
COL.update(goose='#f3f0ea',goosew='#eae6dd',bill='#ee8a1c',kiwi='#7b4a2a',kiwib='#e3c08c',duck='#f0b21e',duckw='#e4a312',bill2='#e2571b')
def padwing(s,pts,rs,flat=.5): # a flat paddle, no fingers
    f=curve(pts,rs)
    return f
def feet(m,x0=.27,w=.17):
    P=[]
    for s in(-1,1):
        x=s*x0;P.append(('foot',m,join([lambda p,x=x:smax(ball((x,-.42,.05),(w*1.25,.36,.11))(p),-p[...,2]+.01,.03),tube([(x,-.20,.08),(x,-.08,.36)],[.075,.07])],.06)))
    return P
def beads(body,x,z,r,out=.55):
    return [('f_bead','bead',ball((s*x,front(body,s*x,z)-r*out*.4,z),(r,r*.9,r))) for s in(-1,1)]
def cans(z,rx,rz,cup,t,th=.052,y=-.0): # slim headphones that keep the outline clean
    a=np.linspace(0,np.pi,30);P=[('band','orange',tube([(rx*np.cos(q),y,z+rz*np.sin(q)) for q in a],[t]*30))]
    def puck(cx,r,h,e):
        def f(p):q=p-A((cx,y-.01,z-.01));a=np.hypot(q[...,1],q[...,2]/1.12)-r+e;b=np.abs(q[...,0])-h+e;return np.minimum(np.maximum(a,b),0)+np.hypot(np.maximum(a,0),np.maximum(b,0))-e
        return f
    for s in(-1,1):P+=[('cup','orange',puck(s*(rx+.028),cup,th,.045)),('pad','dark',puck(s*(rx-.048),cup*.84,.045,.035))]
    return P
EYE=(.062,.031,.085);R0=.200;TOP=2.84
def goose(m='goose',mw='goosew',mb='bill'):
    H=TOP # neck and head are one plain tube, no separate head
    body=join([ball((0,.05,.72),(.80,.74,.68)),ball((0,.04,1.12),(.585,.545,.86)),curve([(0,.02,1.45),(0,.01,1.80),(0,.0,2.12),(0,.0,2.46),(0,.0,H)],[.36,.300,.245,.212,R0])],.34);P=[('body',m,body)]
    P+=beads(body,EYE[0],H+EYE[2],EYE[1],.7)
    zb=H-.065;y=front(body,0,zb) # small, blunt and shut
    P.append(('f_beak',mb,join([ball((0,y+.02,zb),(.112,.10,.098)),curve([(0,y-.0,zb),(0,y-.14,zb-.035),(0,y-.25,zb-.115)],[.098,.088,.055])],.04)))
    for s in(-1,1):P.append(('wing',mw,curve([(s*.33,.05,1.52),(s*.62,.04,1.22),(s*.83,.02,.80),(s*.885,-.0,.30)],[.07,.095,.100,.080])))
    P+=feet(mb,.27,.16);P+=cans(H-.005,R0+.030,R0+.065,.128,.024,.044);return P
def kiwi():
    body=join([ball((0,.10,.98),(.80,.82,.76)),ball((0,.0,1.60),(.36,.36,.52)),curve([(0,.0,1.6),(0,-.03,2.16)],[.30,.275])],.30);P=[('body','kiwi',body)]
    P+=beads(body,.098,2.23,.050,.9);y=front(body,0,2.07)
    P.append(('f_beak','kiwib',curve([(0,y+.05,2.08),(0,y-.38,1.99),(0,y-.80,1.72),(0,y-1.02,1.36)],[.110,.082,.058,.038])))
    for s in(-1,1):
        x=s*.30;P.append(('foot','kiwib',join([tube([(x,.0,.55),(x,-.10,.10)],[.10,.085])]+[tube([(x,-.12,.085),(x+d,-.52+abs(d)*.5,.07)],[.085,.065]) for d in(-.17,0,.17)],.05)))
    P+=phones(body,2.16,.315,.33,.21,.055);return P
WHO=dict(goose=goose,kiwi=kiwi,duck=lambda:goose(neck=.27,head=.34,ht=2.16,bill=1.25,m='duck',mw='duckw',mb='bill2',cup=.25))
def light(cx=0,moody=True): # one hard lamp in a dark room, like a serious film
    import mathutils;aim=lambda o,t:setattr(o,'rotation_euler',mathutils.Vector(A(t)-A(o.location)).to_track_quat('-Z','Y').to_euler())
    for o in bpy.data.objects:
        if o.type=='LIGHT':o.data.energy*=.0 if moody and o.location.y<0 else .5
    if moody:bpy.context.scene.world.node_tree.nodes['Background'].inputs[1].default_value=.16
    def spot(loc,t,e,ang,col,soft,blend):
        l=bpy.data.lights.new('k','SPOT');l.energy=e;l.spot_size=math.radians(ang);l.spot_blend=blend;l.shadow_soft_size=soft;l.color=col;o=bpy.data.objects.new('k',l);o.location=loc;aim(o,t);bpy.context.collection.objects.link(o)
    spot((-4.6,-4.6,5.0),(cx+.15,0,1.55),2300,31,(1,.93,.82),.10,.18) # key, high on the left
    spot((4.4,1.6,3.2),(cx,0,1.9),420,40,(1,.42,.22),.35,.6)          # a thin warm edge behind
def pic(who,path,W=440,H=560,samples=24,h=.026,dist=8.8,set_='#7a2c16',cz=1.5,az=0,lens=70,cx=0):
    clear();shoot.SET=set_;P=WHO[who]();add(P,0,h,(lambda n,v:turn(v,math.radians(az))) if az else None);studio(W,H,cx,dist,cz=cz,samples=samples,lens=lens);light();go(path)
if __name__=='__main__':
    for w in sys.argv[1:]:pic(w,f'/tmp/g_{w}.png',az=0);pic(w,f'/tmp/g_{w}2.png',az=28)
