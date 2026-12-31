# encode: python enc.py  (nf/r*.png -> site/img/night)
import os
from PIL import Image
O=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../site/img/night/');os.makedirs(O,exist_ok=True)
D=os.path.dirname(os.path.abspath(__file__))+'/nf/'
def sv(im,n,qa=62,qw=80):
    im.save(O+n+'.avif',quality=qa,speed=3);im.save(O+n+'.webp',quality=qw,method=6)
for f in sorted(os.listdir(D)):
    k,n=f[0],f[1:-4]
    if k!='r' or os.path.exists(O+f'r{n}.avif'):continue
    im=Image.open(D+f).convert('RGB');W,H=im.size;sv(im,f'r{n}')
    sv(im.crop((round(W/2-441.5),0,round(W/2-441.5)+883,H)).resize((880,round(H*880/883)),Image.LANCZOS),f'r{n}-m')
