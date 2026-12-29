# Not under the MIT licence. See LICENSE-OWL.md.
# Packs the baked balls, eye pictures and light tables into one small picture (512 x 256) plus light.js
from PIL import Image,ImageFilter;import numpy as np,json,os
S=84;P=2 # each ball: 80 px + 2 px gutter
A=np.zeros((256,512,4),float);R={}
def put(n,im,x,y):
    h,w=im.shape[:2];A[y:y+h,x:x+w]=im;R[n]=[x+P,y+P,w-2*P,h-2*P]
def ball(n):
    a=np.asarray(Image.open(f'mc/{n}.png').convert('RGBA').resize((S-2*P,S-2*P),Image.LANCZOS)).astype(float)/255
    # spread the colour past the edge so nothing dark bleeds in
    rgb=a[...,:3].copy();yy,xx=np.mgrid[0:S-4,0:S-4];c=(S-5)/2;dx,dy=xx-c,yy-c;r=np.hypot(dx,dy)/(c+.5);k=np.where(r>.965,.965/np.maximum(r,1e-6),1)
    rgb=rgb[np.clip((c+dy*k).round().astype(int),0,S-5),np.clip((c+dx*k).round().astype(int),0,S-5)]
    o=np.ones((S-4,S-4,4));o[...,:3]=rgb
    if n=='gls':v=np.clip((rgb.max(-1)-.03)*1.15,0,1);o[...,:3]=rgb/np.maximum(rgb.max(-1,keepdims=True),1e-3);o[...,3]=v
    return np.pad(o,((P,P),(P,P),(0,0)),'edge')
for i,n in enumerate(['blk','pad','sil','beak','foot','lid']):put(n,ball(n),i*S,0)
for i,n in enumerate(['cream','gls','wht']):put(n,ball(n),i*S,S)
def disc(f,n=80):
    yy,xx=np.mgrid[0:n,0:n];x=(xx+.5)/n*2-1;y=1-(yy+.5)/n*2;return np.pad(f(x,y,np.hypot(x,y)),((P,P),(P,P),(0,0)),'edge')
ss=lambda a,b,v:(lambda t:t*t*(3-2*t))(np.clip((v-a)/(b-a),0,1))
hx=lambda h:np.array([int(h[i:i+2],16)/255 for i in(1,3,5)])
def mixs(r,st):
    o=np.zeros(r.shape+(4,));o[...,3]=1;o[...,:3]=hx(st[0][1])
    for (a,ca),(b,cb) in zip(st,st[1:]):t=ss(a,b,r)[...,None];o[...,:3]=np.where((r>=a)[...,None],hx(ca)*(1-t)+hx(cb)*t,o[...,:3])
    return o
def amber(x,y,r):
    o=mixs(r,[(0,'#ffd65a'),(.55,'#ffc02e'),(.86,'#f59a14'),(.97,'#8a3f0c'),(1,'#5a2608')]);o[...,:3]*=(1-.16*ss(.0,.9,y))[...,None];return o
def white(x,y,r):
    o=mixs(r,[(0,'#fffaf0'),(.7,'#f8ecd8'),(.94,'#d8b08a'),(1,'#7a4a2c')]);o[...,:3]*=(1-.14*ss(.0,.9,y))[...,None];return o
put('amber',disc(amber),3*S,S);put('white',disc(white),4*S,S)
def dot(x,y,r):o=np.ones(r.shape+(4,));o[...,3]=1-ss(.90,1.0,r);return o
def blob(x,y,r):o=np.ones(r.shape+(4,));o[...,3]=(1-ss(0,1,r))**1.3;return o
put('dot',disc(dot),0,2*S);put('blob',disc(blob),S,2*S);put('flat',np.ones((12,12,4)),2*S,2*S)
# a strip of hairs seen from the side, for the outline
import random;random.seed(4);W,H,K=160,56,4;im=np.zeros((H*K,(W)*K,2))
from PIL import ImageDraw
hair=Image.new('LA',(W*K,H*K),(150,0));d=ImageDraw.Draw(hair)
for q in sorted([random.random() for _ in range(230)]):
    x=random.random()*W*K;h=(.35+.62*random.random()**.8)*H*K;b=int(105+110*random.random());lean=(random.random()-.5)*16*K;w=(1.7+1.5*random.random())*K
    for ox in(-W*K,0,W*K):
        L=[];R2=[]
        for i in range(9):
            t=i/8;cx=x+ox+lean*t*t;y=H*K-h*t;r=w*(1-t)**.7/1.0;L.append((cx-r,y));R2.append((cx+r,y))
        d.polygon(L+R2[::-1],fill=(b,255))
hair=np.asarray(hair.resize((W,H),Image.LANCZOS)).astype(float)/255;o=np.ones((H,W,4));o[...,:3]=hair[...,:1];o[...,3]=hair[...,1]
A[2*S:2*S+H,340:340+W]=o;R['fin']=[340,2*S,W,H]
Image.fromarray((np.clip(A,0,1)*255).round().astype('uint8')).save('ruru.png')
Image.open('ruru.png').save('ruru.webp',quality=90,alpha_quality=90,method=6,exact=True)
T={}
for n in 'fbdw':
    im=Image.open(f'mc/{n}.png').convert('RGB').filter(ImageFilter.GaussianBlur(9)).resize((17,17),Image.BICUBIC);T[n]=np.asarray(im).reshape(-1).tolist()
open('light.js','w').write('const RECT='+json.dumps(R)+',LIGHT='+json.dumps(T,separators=(',',':'))+';\n')
print(os.path.getsize('ruru.webp'),R)
