# The app's dial pictures: rooms r0..r10 as WebP. Quality 80 looks the same as 86 beside the originals and is a fifth smaller.
from PIL import Image
import os
D=os.path.join(os.path.dirname(os.path.abspath(__file__)),"../../app/shared/src/commonMain/composeResources/files/night/")
for l in range(11):
    p=f'rooms/r{l}.png'
    if os.path.exists(p):
        im=Image.open(p).convert('RGB'); im.save(D+f'room-{l}.webp',quality=80,method=6); print(l,im.size,os.path.getsize(D+f'room-{l}.webp')//1024)
