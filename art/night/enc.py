# encode: python enc.py <level...>  (nf/l*.png, nf/b*.png -> site/img/night)
import sys,os
from PIL import Image,features
O=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../site/img/night/');os.makedirs(O,exist_ok=True)
D=os.path.dirname(os.path.abspath(__file__))+'/nf/'
def sv(im,n,qa=62,qw=80):
    im.save(O+n+'.avif',quality=qa,speed=3);im.save(O+n+'.webp',quality=qw,method=6)
for f in sorted(os.listdir(D)):
    k,n=f[0],int(f[1:-4]);im=Image.open(D+f).convert('RGB');W,H=im.size
    if os.path.exists(O+f'{k}{n}.avif'):continue
    if k=='l':
        sv(im,f'l{n}')
        m=im.crop((round(W/2-441.5),0,round(W/2-441.5)+883,H)).resize((880,round(H*880/883)),Image.LANCZOS);sv(m,f'l{n}-m')
        if n==10: sv(im.crop((560,30,1360,830)).resize((1000,1000),Image.LANCZOS).crop((0,70,1000,930)),'asleep',58,78)
    else:
        sv(im,f'b{n}');sv(im.resize((round(W*880/883),round(H*880/883)),Image.LANCZOS),f'b{n}-m')
