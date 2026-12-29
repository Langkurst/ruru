import sys,json,os
from PIL import Image
NAMES='dance pop hiphop rock latin jazz chill classical'.split();M={}
Image.open('stage/s7.png').convert('RGB').save('page/img/stage.webp',quality=86,method=6)
for d in NAMES:
    fs=[f'out/{d}/{i:03d}.png' for i in range(48)]
    if not all(map(os.path.exists,fs)):continue
    im=[Image.open(f).convert('RGBA') for f in fs];bb=[i.getbbox() for i in im]
    x0=min(b[0] for b in bb)-2;y0=min(b[1] for b in bb)-2;x1=max(b[2] for b in bb)+2;y1=max(b[3] for b in bb)+2
    w,h=x1-x0,y1-y0;C=7;A=Image.new('RGBA',(w*C,h*7))
    for i,m in enumerate(im):A.paste(m.crop((x0,y0,x1,y1)),(i%C*w,i//C*h))
    A.save(f'page/img/{d}.webp',quality=84,alpha_quality=88,method=5)
    M[d]=dict(x=x0,y=y0,w=w,h=h,b=[b[3] for b in bb]);print(d,A.size,os.path.getsize(f'page/img/{d}.webp')//1024,'KB')
open('page/frames.js','w').write('const FRAMES='+json.dumps(M,separators=(',',':'))+';\n')
