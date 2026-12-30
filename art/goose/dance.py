# The joke, taken from real owls and chickens: the head stays nailed to one spot in the air while the body does whatever it likes.
import sys,math,subprocess,wave,os
from shoot import *
import shoot
BPM=112;FPS=24;BEATS=19;N=int(BEATS*60/BPM*FPS)
REST=(-.95,-.42)
ss=lambda a,b,x:(lambda t:t*t*(3-2*t))(np.clip((x-a)/(b-a),0,1))
def owl():
    body=join([ball((0,.03,.74),(.80,.70,.69)),ball((0,.02,1.42),(.36,.34,.80)),ball((0,-.02,2.26),(.52,.38,.38))],.40);P=[('body','feather',body)]
    def disc(x,z):q=np.abs(x);w=z-2.25;return smin(np.hypot(q-.205,w-.045)-.215,smax(q*.74-w*.67-.285,w-.05,.02)+.012,.08)
    P+=[('f_rim','wing',plate(body,lambda x,z:disc(x,z)-.035,.036,.05)),('f_face','white',plate(body,disc,.058,.06))]
    for s in(-1,1):x=s*.150;P.append(('f_bead','bead',ball((x,front(body,x,2.29)-.060,2.29),(.041,.035,.041))))
    y=front(body,0,2.18);P.append(('f_beak','beak',curve([(0,y-.02,2.24),(0,y-.14,2.17),(0,y-.17,2.07),(0,y-.11,1.98)],[.055,.076,.060,.018])))
    for x,z,k in((-.12,1.50,.9),(.12,1.46,.9),(-.24,1.20,1),(.0,1.21,1),(.25,1.17,1),(-.38,.92,1.1),(-.13,.94,1.1),(.13,.92,1.1),(.39,.90,1.1),(-.26,.65,1.1),(.01,.64,1.1),(.27,.63,1.1)):P.append(('streak','pale',tube([(x,front(body,x,z)-.004,z+.075*k),(x,front(body,x,z)-.004,z-.05*k)],[.016*k,.046*k])))
    # each wing is made lying flat along x, then bent into place every frame; three broad feathers finish it
    for s in(-1,1):P.append((f'wing{s}','wing',join([rot(ball((.44,0,-.01),(.52,.11,.225)),(0,0,0),0)]+[ball((.90+dx,0,dz),(.24,.08,.10)) for dx,dz in((-.10,-.145),(.02,.0),(-.07,.135))]+[ball((.05,0,0),(.16,.12,.13))],.05)))
    for s in(-1,1):x=s*.27;P.append((f'foot{s}','beak',join([tube([(x,-.30,.09),(x+d,-.70+abs(d)*.5,.085)],[.10,.078]) for d in(-.16,0,.16)]+[tube([(x,-.22,.12),(x,-.12,.34)],[.075,.07])],.05)))
    f=phones(body,2.24,.60,.47,.275,.072);return P+[('f_'+n,m,g) for n,m,g in f]
def pose(b):
    q=dict(x=0.,y=0.,dip=0.,twist=0.,L=REST,R=REST,lift=[0.,0.],step=[0.,0.])
    hit=lambda v:abs(math.cos(math.pi*v))**1.5 # 1 on the beat
    tap=ss(1.6,1.9,b)*(1-ss(3.9,4.1,b));q['lift'][1]=.12*tap*(1-hit(b))
    a=ss(3.8,4.3,b)*(1-ss(7.6,8.1,b));c=ss(7.7,8.2,b)*(1-ss(11.7,12.1,b));d=ss(11.7,12.2,b)*(1-ss(15.85,16.0,b))
    # 1. hips, one side a beat
    side=lambda v:(lambda f,n:(1 if n%2 else -1)*(1-2*(1-ss(0,.55,f))) )(v%1,int(v//1))
    q['x']+=a*.30*side(b);q['dip']+=a*.05*hit(b+.0)
    # 2. bigger, with steps and wings like a slow wave
    q['x']+=c*.50*side(b);q['dip']+=c*.12*hit(b);q['twist']+=c*.45*side(b);n=int(b)%2;up=math.sin(math.pi*min(1,(b%1)/.55)) if b%1<.55 else 0
    q['lift'][n]+=c*.22*up;w=math.sin(math.pi*b)
    q['L']=mix(q['L'],(.10+.55*w,.75*math.sin(math.pi*b-.9)),c);q['R']=mix(q['R'],(.10-.55*w,-.75*math.sin(math.pi*b-.9)),c)
    # 3. the body goes round and round underneath, twice as fast, wings going like mad
    q['x']+=d*.50*math.sin(2*math.pi*b/1);q['y']+=d*.30*math.cos(2*math.pi*b);q['dip']+=d*(.08+.06*hit(2*b));q['twist']+=d*.55*math.sin(2*math.pi*b+1)
    f=math.sin(4*math.pi*b);q['L']=mix(q['L'],(.45+.75*f,.5*math.sin(4*math.pi*b-1.1)),d);q['R']=mix(q['R'],(.45-.75*f,-.5*math.sin(4*math.pi*b-1.1)),d)
    for i in(0,1):q['lift'][i]+=d*.16*max(0,math.sin(2*math.pi*b+i*math.pi))
    return q
def mix(a,b,k):return tuple(x+(y-x)*k for x,y in zip(a,b))
def under(v,q): # everything below the neck moves; the head never does
    z=v[:,2];up=1-ss(.95,1.98,z);lo=ss(.0,.62,z);w=up*lo;C,S=np.cos(q['twist']*w),np.sin(q['twist']*w)
    return np.c_[C*v[:,0]-S*v[:,1]+q['x']*w,S*v[:,0]+C*v[:,1]+q['y']*w,z-q['dip']*w]
def deform(n,v,q):
    if n.startswith('f_'):return v
    if n.startswith('foot'):i=0 if n[4]=='-' else 1;return v+A((0,0,q['lift'][i]*1.))*(1-.35*ss(.1,.34,v[:,2]))[:,None]
    if n.startswith('wing'):
        s=-1 if n[4]=='-' else 1;a,k=q['L'] if s<0 else q['R'];l=np.clip(v[:,0],0,1.2);T=np.linspace(0,1.2,60);an=a+k*T;cx=np.r_[0,np.cumsum(np.cos(an[:-1])*np.diff(T))];cz=np.r_[0,np.cumsum(np.sin(an[:-1])*np.diff(T))];t=a+k*l
        x=np.interp(l,T,cx)-np.sin(t)*v[:,2]+np.minimum(v[:,0],0)*np.cos(a);z=np.interp(l,T,cz)+np.cos(t)*v[:,2]+np.minimum(v[:,0],0)*np.sin(a);p0=A([[s*(.40 if a>-.6 else .44),-.02,1.36]]);d=under(p0,q)[0]
        y=v[:,1]-.30*ss(0,1,l)*(1 if a>-.8 else .15);return np.c_[s*x+d[0],y+d[1],z+d[2]]
    return under(v,q)
def build(h=.016):
    clear();COL.update(PAL['brown']);R={}
    for i,(n,m,f) in enumerate(owl()):
        g=np.mgrid[-2:2.5:.1,-1.8:1.4:.1,-.4:3.6:.1].transpose(1,2,3,0);k=f(g)<.12;q=g[k];sm=n in('f_bead','f_beak','streak');v,t=mesh(f,q.min(0)-.12,q.max(0)+.12,h*.45 if sm else h);v=relax(v,t);nm=f'{n}|{i}'
        me=bpy.data.meshes.new(nm);t=t[:,::-1] if n=='wing-1' else t;me.from_pydata(v.tolist(),[],t.tolist());me.polygons.foreach_set('use_smooth',[True]*len(t));me.attributes.new('rest','FLOAT_VECTOR','POINT').data.foreach_set('vector',v.astype('f').ravel());o=bpy.data.objects.new(nm,me);bpy.context.collection.objects.link(o);me.materials.append(mat(m));R[nm]=(n,v,me)
    return R
def put(R,b):
    q=pose(b)
    for n,v,me in R.values():
        if n.startswith('f_'):continue
        me.vertices.foreach_set('co',deform(n,v,q).astype('f').ravel());me.update()
def beat(path):
    sr=44100;L=int(N/FPS*sr);x=np.zeros(L+sr);r=np.random.default_rng(3);g=lambda n:np.arange(int(n*sr))/sr
    def ad(b,s,k):i=int(b*60/BPM*sr);x[i:i+len(s)]+=s[:max(0,len(x)-i)]*k
    t=g(.30);kick=np.sin(2*np.pi*(46*t+5.2*(1-np.exp(-t*30))))*np.exp(-t*9);t=g(.16);clap=np.diff(r.normal(size=len(t)+1))*np.exp(-t*30);t=g(.05);hat=np.diff(r.normal(size=len(t)+1))*np.exp(-t*80)
    def bass(f,d):t=g(d);return (np.sin(2*np.pi*f*t)+.4*np.sin(4*np.pi*f*t)+.15*np.sin(6*np.pi*f*t))*np.exp(-t*5)*np.minimum(1,t*200)
    def stab(fs):t=g(.22);return sum(np.sign(np.sin(2*np.pi*f*t))*.3+np.sin(2*np.pi*f*t) for f in fs)*np.exp(-t*14)*np.minimum(1,t*300)
    for b in range(16):
        ad(b,kick,.85);ad(b+.5,hat,.16)
        if b%2 and b>=4:ad(b,clap,.22)
        if b>=4:
            for o,f in((.5,55),(.75,55 if b%4<3 else 65.4)):ad(b+o,bass(f,.25),.34)
        if b>=8:ad(b+.5,stab([220,261.6,329.6] if b%4<2 else [196,246.9,293.7]),.07);ad(b+.25,hat,.07);ad(b+.75,hat,.09)
        if b>=12:ad(b+.75,stab([440,523.3]),.05)
    ad(16,kick,.85);w=wave.open(path,'wb');w.setnchannels(1);w.setsampwidth(2);w.setframerate(sr);w.writeframes((np.tanh(x[:L]*1.1)*30000).astype('<i2').tobytes());w.close()
SETUP=dict(cx=0,dist=8.6,cz=1.40)
if __name__=='__main__':
    mode=sys.argv[1]
    if mode=='test':
        R=build(.026);studio(450,480,samples=16,**SETUP);from PIL import Image;im=[]
        for i,b in enumerate((1,4.7,8.7,13.0)):put(R,b);go(f'/tmp/k{i}.png');im.append(np.array(Image.open(f'/tmp/k{i}.png').convert('RGB')))
        Image.fromarray(np.vstack([np.hstack(im)])).save('/tmp/keys.png')
    else:
        a,z=int(sys.argv[2]),int(sys.argv[3]);R=build(.017);studio(560,560,samples=12,**SETUP);bpy.context.scene.render.use_persistent_data=True;bpy.context.scene.render.image_settings.file_format='PNG';os.makedirs('fr',exist_ok=True)
        for i in range(a,min(z,N)):
            if not os.path.exists(f'fr/{i:04d}.png'):put(R,i/FPS*BPM/60);go(f'fr/{i:04d}.png')
