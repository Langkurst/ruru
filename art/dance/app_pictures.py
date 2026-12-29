# The app's dial pictures: rooms r0..r10 and three still owls, as WebP.
from PIL import Image
import os
D=os.path.join(os.path.dirname(os.path.abspath(__file__)),"../../app/shared/src/commonMain/composeResources/files/night/")
for l in range(11):
    p=f'rooms/r{l}.png'
    if os.path.exists(p):
        im=Image.open(p).convert('RGB'); im.save(D+f'room-{l}.webp',quality=86,method=6); print(l,im.size,os.path.getsize(D+f'room-{l}.webp')//1024)
for a,b in [('idle','awake'),('calm','calm'),('aware','aware')]:
    im=Image.open(f'out/{a}/000.png').convert('RGBA'); im.save(D+f'owl-{b}.webp',quality=90,method=6); print(b,im.size,im.getbbox(),os.path.getsize(D+f'owl-{b}.webp')//1024)
