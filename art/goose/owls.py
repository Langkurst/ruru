from sdf import *
B=((-1.9,-1.7,-.1),(1.9,1.3,3.1))
def ell(cx,cz,rx,rz):return lambda x,z:(np.hypot((x-cx)/rx,(z-cz)/rz)-1)*min(rx,rz)
def u2(*r):
    def f(x,z):
        d=r[0](x,z)
        for q in r[1:]:d=smin(d,q(x,z),.05)
        return d
    return f
def cheeky(pose='hip',mouth='smirk',gaze=(.55,-.05)):
    P=[]
    body=join([ball((0,.05,.80),(1.08,.95,.84)),ball((0,-.02,1.72),(.98,.86,.76)),ball((-.55,-.30,.34),(.50,.55,.36)),ball((.55,-.30,.34),(.50,.55,.36))],.42)
    P.append(('body','feather',body))
    P.append(('belly','cream',plate(body,ell(0,.80,.66,.56),.035,.05)))
    for x,z in((-.30,1.10),(0,1.16),(.30,1.10),(-.46,.86),(-.16,.90),(.15,.90),(.45,.86),(-.30,.63),(0,.66),(.30,.63)):
        y=front(body,x,z);P.append(('fleck','feather',rot(join([ball((x-.045,y-.030,z),(.060,.022,.028)),ball((x+.045,y-.030,z),(.060,.022,.028))],.02),(x,y,z),0)))
    # owl first: two big face discs that meet over the beak, a heavy brow
    disc=u2(ell(-.31,1.86,.40,.42),ell(.31,1.86,.40,.42));P.append(('face','tan',plate(body,disc,.055,.07)))
    E=.205;ez=1.90
    for s in(-1,1):
        x=s*.235;y=front(body,x,ez)+.02;P.append(('eye','eye',ball((x,y,ez),E)))
        g=A((gaze[0]*.62,-1,gaze[1]));g=g/np.linalg.norm(g);c=A((x,y,ez))+g*(E-.012);P.append(('pupil','black',ball(c,(.078,.04,.082))))
        tilt,cut=((-14,.035) if s<0 else (10,.125)) # one lid half down
        def lid(p,c=A((x,y,ez)),t=np.radians(tilt),cut=cut):
            q=p-c;h=q[...,2]*np.cos(t)+q[...,0]*np.sin(t);return smax(np.abs(np.linalg.norm(q,axis=-1)-(E+.022))-.024,cut-h,.02)
        P.append(('lid','feather',lid))
    y=front(body,0,1.72);P.append(('beak','beak',join([curve([(0,y+.02,1.86),(.0,y-.15,1.76),(.01,y-.20,1.63),(.015,y-.15,1.50)],[.085,.115,.085,.022]),ball((0,y-.02,1.74),(.13,.10,.13))],.05)))
    if mouth=='smirk':
        pts=[(x,front(body,x,z)-.058,z) for x,z in((-.30,1.535),(-.16,1.485),(.02,1.475),(.22,1.51),(.40,1.62),(.47,1.72))];P.append(('mouth','black',curve(pts,[.016,.024,.026,.026,.026,.018])))
        P.append(('cheek','tan',ball((.50,front(body,.50,1.66)+.0,1.66),(.13,.10,.12))))
    else:
        def mo(p):x,z=p[...,0],p[...,2];return smax(np.abs(body(p))-.062,np.maximum((np.hypot((x-.02)/.30,(z-1.56)/.25)-1)*.25,z-1.565),.02)
        P.append(('mouth','black',lambda p:np.maximum(mo(p),p[...,1])));P.append(('tongue','pink',ball((.05,front(body,.05,1.42)-.05,1.41),(.14,.05,.085))))
    def wing(pts,rs,u,name='wing'):
        a,b=A(pts[-2],float),A(pts[-1],float);d=(b-a)/np.linalg.norm(b-a);u=A(u,float);R=rs[-1]
        return (name,'wing',join([curve(pts,rs)]+[tube([b+u*k*R*.55,b+d*(.21 if k==0 else .13)+u*k*R*.85],[R*.55,R*.42]) for k in(-1,0,1)],.05))
    if pose=='hip':P+= [wing([(-.86,-.05,1.40),(-1.32,-.22,1.10),(-1.12,-.62,.74)],[.20,.22,.17],(.4,.2,.9)),wing([(.86,-.05,1.40),(1.30,-.12,1.02),(1.36,-.22,.62)],[.20,.22,.16],(1,0,0))]
    if pose=='hug':P+= [wing([(-.86,-.05,1.40),(-1.32,-.22,1.10),(-1.12,-.62,.74)],[.20,.22,.17],(.4,.2,.9)),wing([(.84,.05,1.40),(1.25,.42,1.55),(1.80,.44,1.56),(2.13,.08,1.42),(2.12,-.34,1.20)],[.20,.20,.19,.18,.16],(1,0,.1))]
    if pose=='up':P+= [wing([(s*.84,-.03,1.36),(s*1.25,-.12,1.62),(s*1.36,-.18,2.12)],[.20,.21,.17],(1,0,0)) for s in(-1,1)]
    for s in(-1,1):
        x=s*.60;P.append(('foot','beak',join([ball((x,-.92,.17),(.20,.17,.16))]+[tube([(x,-.95,.18),(x+dx,-1.10,.18+dz)],[.10,.085]) for dx,dz in((-.19,.17),(s*.03,.27),(.19,.17))],.05)))
    P+=phones(body,1.83,.985,.80,.36,.085)
    P.append(('tuft','feather',join([curve([(x,-.18,2.40),(x+dx*.5,-.24,2.40+l*.7),(x+dx,-.30,2.40+l)],[.10,.075,.03]) for x,dx,l in((-.12,-.16,.27),(.02,.04,.38),(.15,.20,.25))],.05)))
    return P
def phones(body,z,rx,rz,cup,t,y=.0):
    th=np.linspace(0,np.pi,30);P=[('band','orange',tube([(rx*np.cos(a),y,z+rz*np.sin(a)) for a in th],[t]*30))]
    def puck(cx,r,h,e):
        def f(p):q=p-A((cx,y-.02,z-.02));a=np.hypot(q[...,1],q[...,2])-r+e;b=np.abs(q[...,0])-h+e;return np.minimum(np.maximum(a,b),0)+np.hypot(np.maximum(a,0),np.maximum(b,0))-e
        return f
    for s in(-1,1):P+=[('cup','orange',puck(s*(rx+.07),cup,.12,.08)),('pad','dark',puck(s*(rx-.07),cup*.86,.09,.07))]
    return P
def ruru(wings=None,bib=False,feet=((0,0),(0,0))):
    """The one owl. Everything about it is ordinary except the size of its head for its body, and that it never reacts.
    Names that start with f_ belong to the face and turn with the head."""
    P=[];body=join([ball((0,.03,.72),(.80,.70,.68)),ball((0,.02,1.42),(.37,.35,.80)),ball((0,-.02,2.26),(.50,.37,.37))],.40);P.append(('body','feather',body))
    def fr(x,z):t=np.clip((1.92-z)/1.2,0,1);w=.15+.40*t*t*(3-2*t);return smax(np.abs(x)-w,np.maximum(z-1.88,-(z-.42)-.34*np.sqrt(np.clip(1-(x/.62)**2,0,1))),.10)
    if bib:P.append(('front','pale',plate(body,fr,.028,.05)))
    def heart(x,z):q=np.abs(x);w=z-2.23;return smin((np.hypot((q-.205),(w-.060))-.215),np.maximum(q*.80+(-w)*.60-.300,w-.05),.05)
    P.append(('f_heart','white',plate(body,heart,.050,.05)))
    for s in(-1,1):x=s*.135;P.append(('f_bead','bead',ball((x,front(body,x,2.29)-.050,2.29),(.040,.034,.040))))
    y=front(body,0,2.15);P.append(('f_beak','beak',join([curve([(0,y-.01,2.21),(0,y-.13,2.13),(0,y-.155,2.03),(0,y-.10,1.94)],[.060,.078,.060,.016])],.03)))
    # the ruru's own fat teardrop streaks, not spots
    for x,z,k in((-.02,1.66,.8),(-.11,1.44,.9),(.12,1.40,.9),(-.22,1.17,1),(.02,1.18,1),(.25,1.13,1),(-.36,.90,1.1),(-.12,.92,1.1),(.13,.89,1.1),(.38,.88,1.1),(-.25,.64,1.1),(.01,.62,1.1),(.27,.62,1.1)):
        y=front(body,x,z);P.append(('streak','brown' if bib else 'pale',tube([(x,y-(.022 if bib else 0),z+.075*k),(x,y-(.022 if bib else 0),z-.05*k)],[.016*k,.046*k])))
    W=wings or {-1:'hang',1:'hang'}
    for s in(-1,1):
        w=W[s]
        if w=='hang':pts,rs=[(s*.36,.02,1.52),(s*.70,.00,1.18),(s*.88,-.03,.74),(s*.86,-.08,.40)],[.10,.15,.13,.06]
        if w=='point':pts,rs=[(s*.34,.0,1.46),(s*.66,-.05,1.74),(s*.92,-.10,2.16),(s*1.10,-.13,2.62)],[.11,.15,.12,.055]
        if w=='out':pts,rs=[(s*.34,.0,1.46),(s*.80,-.04,1.50),(s*1.20,-.07,1.46),(s*1.52,-.10,1.36)],[.11,.15,.12,.055]
        rs=[rs[0],rs[1],rs[2],.095];a,b=A(pts[-2]),A(pts[-1]);d=(b-a)/np.linalg.norm(b-a);u=np.cross(d,(0,1,0));u/=np.linalg.norm(u)
        P.append(('wing','wing',join([curve(pts,rs)]+[tube([b-d*.10+u*k*.05,b+d*(.13 if k==0 else .05)+u*k*.115],[.075,.052]) for k in(-1,0,1)],.03)))
    for (dx,dz),s in zip(feet,(-1,1)):
        x=s*.27+dx;P.append(('foot','beak',join([tube([(x,-.30,.09+dz*.5),(x+d,-.70+abs(d)*.5,.085+dz)],[.10,.078]) for d in(-.16,0,.16)],.05)))
    P+=phones(body,2.22,.57,.48,.27,.072);return P
def shift(P,dx):return [(n,m,(lambda p,f=f:f(p-A((dx,0,0))))) for n,m,f in P]
