# Clay figures: shapes are soft distance functions, turned into meshes, one per lump of clay.
import numpy as np
from skimage.measure import marching_cubes
A=np.array
def smin(a,b,k):h=np.clip(.5+.5*(b-a)/k,0,1);return b*(1-h)+a*h-k*h*(1-h)
def smax(a,b,k):return -smin(-a,-b,k)
def ball(c,r):
    c,r=A(c,float),A(r if np.ndim(r) else(r,)*3,float)
    def f(p):q=p-c;a=np.sqrt(((q/r)**2).sum(-1));b=np.sqrt(((q/r**2)**2).sum(-1));return a*(a-1)/np.maximum(b,1e-6)
    return f
def tube(pts,rs,k=.0):
    pts=[A(p,float) for p in pts]
    def f(p):
        d=None
        for i in range(len(pts)-1):
            a,b=pts[i],pts[i+1];e=b-a;h=np.clip(((p-a)@e)/(e@e),0,1);q=np.linalg.norm(p-a-h[...,None]*e,axis=-1)-(rs[i]+(rs[i+1]-rs[i])*h);d=q if d is None else np.minimum(d,q)
        return d
    return f
def curve(pts,rs,n=24): # smooth curve through the points
    from scipy.interpolate import PchipInterpolator as P,CubicSpline as C
    t=np.linspace(0,1,len(pts));u=np.linspace(0,1,n);return tube(list(C(t,A(pts,float))(u)),list(P(t,A(rs,float))(u)))
def join(fs,k):
    def f(p):
        d=fs[0](p)
        for g in fs[1:]:d=smin(d,g(p),k)
        return d
    return f
def plate(body,region,t,soft=.05,front=True): # a thin pat of clay pressed on to the body; region(x,z) is a 2D distance
    def f(p):
        d=smax(np.abs(body(p))-t,region(p[...,0],p[...,2]),soft)
        return np.maximum(d,p[...,1]+.0) if front else d
    return f
def rot(f,c,deg,axis=1):
    a=np.radians(deg);c=A(c,float);C,S=np.cos(a),np.sin(a);i,j=[(1,2),(0,2),(0,1)][axis]
    def g(p):q=p-c;r=q.copy();r[...,i]=C*q[...,i]-S*q[...,j];r[...,j]=S*q[...,i]+C*q[...,j];return f(r+c)
    return g
def front(body,x,z,y0=-2.):
    y=y0
    for _ in range(80):
        d=float(body(A([[x,y,z]]))[0]);y+=d*.8
        if abs(d)<1e-4:break
    return y
def mesh(f,lo,hi,h=.022):
    ax=[np.arange(l,m+h,h) for l,m in zip(lo,hi)];p=np.stack(np.meshgrid(*ax,indexing='ij'),-1);d=np.empty(p.shape[:3])
    for i in range(0,len(ax[0]),24):d[i:i+24]=f(p[i:i+24])
    v,t,_,_=marching_cubes(d,0,spacing=(h,)*3);return v+A(lo),t[:,::-1]
