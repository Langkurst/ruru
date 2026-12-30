# The goose's first dance: same joke, longer neck. Head nailed to the spot, body does as it likes.
import sys,os
import dance as D
from dance import *
from goose import *
import shoot
shoot.REST=True;shoot.PRINTS=0;shoot.SMOOTH=60;shoot.DENTS=.10;shoot.SSS=0
def rig():
    P=[]
    for n,m,f in goose():
        if n=='wing' or n=='foot':continue
        P.append((n if n in('body',) or n.startswith('f_') else 'f_'+n,m,f))
    for s in(-1,1):
        P.append((f'wing{s}','goosew',curve([(0,0,0),(.40,0,.0),(.82,0,-.01),(1.20,0,-.02)],[.085,.098,.100,.078])))
        x=s*.27;w=.16;P.append((f'foot{s}','bill',join([lambda p,x=x,w=w:smax(ball((x,-.42,.05),(w*1.25,.36,.11))(p),-p[...,2]+.01,.03),tube([(x,-.20,.08),(x,-.08,.36)],[.075,.07])],.06)))
    return P
def under(v,q):
    z=v[:,2];up=1-ss(1.10,2.50,z);lo=ss(.0,.62,z);w=up*lo;C,S=np.cos(q['twist']*w),np.sin(q['twist']*w)
    return np.c_[C*v[:,0]-S*v[:,1]+q['x']*w,S*v[:,0]+C*v[:,1]+q['y']*w,z-q['dip']*w]
D.under=under;D.REST=(-.62,-.86)
def deform(n,v,q):
    if n.startswith('wing'):
        s=-1 if n[4]=='-' else 1;a,k=q['L'] if s<0 else q['R'];l=np.clip(v[:,0],0,1.3);T=np.linspace(0,1.3,60);an=a+k*T;cx=np.r_[0,np.cumsum(np.cos(an[:-1])*np.diff(T))];cz=np.r_[0,np.cumsum(np.sin(an[:-1])*np.diff(T))];t=a+k*l;e=v[:,0]-l
        x=np.interp(l,T,cx)-np.sin(t)*v[:,2]+e*np.cos(t);z=np.interp(l,T,cz)+np.cos(t)*v[:,2]+e*np.sin(t);d=under(A([[s*.33,.03,1.52]]),q)[0]
        return np.c_[s*x+d[0],v[:,1]+d[1]-.22*ss(0,1,l)*(1 if a>-.8 else .15),z+d[2]]
    if n.startswith('foot'):r=D_deform(n,v,q);return r+(under(v,q)-v)*ss(.08,.34,v[:,2])[:,None] # the top of the leg stays inside the body
    return D_deform(n,v,q)
D_deform=D.deform;D.deform=deform;D.owl=rig
_p=D.pose
def pose(b):
    q=_p(b);rest=(-.98,-.42);q['x']*=1.12;return q
D.pose=pose
S=dict(cx=0,dist=9.3,cz=1.60)
if __name__=='__main__':
    shoot.SET='#7a2c16'
    if sys.argv[1]=='one':
        R=D.build(.015);studio(900,1000,samples=40,**S);light();D.put(R,float(sys.argv[2]));go('/tmp/one.png')
    elif sys.argv[1]=='test':
        R=D.build(.03);studio(400,440,samples=10,**S);light();from PIL import Image;im=[]
        for i,b in enumerate((1,4.7,8.3,8.7,9.4,13.0,13.4,13.7)):D.put(R,b);go(f'/tmp/k{i}.png');im.append(np.array(Image.open(f'/tmp/k{i}.png').convert('RGB')))
        Image.fromarray(np.vstack([np.hstack(im[:4]),np.hstack(im[4:])])).save('/tmp/keys.png')
    else:
        a,z=int(sys.argv[2]),int(sys.argv[3]);out=sys.argv[4];R=D.build(.024);studio(576,652,samples=9,**S);light();bpy.context.scene.render.use_persistent_data=True;os.makedirs(out,exist_ok=True)
        for i in range(a,min(z,N)):
            if not os.path.exists(f'{out}/{i:04d}.png'):D.put(R,i/FPS*BPM/60);go(f'{out}/{i:04d}.png')

