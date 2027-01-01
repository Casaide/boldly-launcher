# Boldly's Strands backgrounds (launcher/app/src/main/assets/strands/).
# Drawn at twice the 780x1688 design size, then scaled down with Lanczos
# to 1170x2532, so the lines stay sharp on today's phone screens and
# look exactly like the first versions, only crisper.
#   python3 strands.py      writes flight, warp, calm and their night versions
import numpy as np, math, sys
from PIL import Image, ImageFilter, ImageDraw
W,H=780,1688
import os
S=1.0
SW,SH=int(round(W*S)),int(round(H*S))
def fbm_grid(sx,sy,o,seed):
    ys,xs=np.mgrid[0:H//4+2,0:W//4+2].astype(float)
    s=0;a=.5;f=1
    for i in range(o):
        g=np.random.default_rng(seed+i).random((258,258))
        x=xs*4/W*sx*f; y=ys*4/H*sy*f
        xi=np.floor(x).astype(int);yi=np.floor(y).astype(int);xf=x-xi;yf=y-yi;xi%=256;yi%=256
        u=xf*xf*(3-2*xf);v=yf*yf*(3-2*yf)
        s+=a*((g[yi,xi]*(1-u)+g[yi,xi+1]*u)*(1-v)+(g[yi+1,xi]*(1-u)+g[yi+1,xi+1]*u)*v); f*=2.02;a*=.5
    return s
N=fbm_grid(2.2,2.2*H/W,4,21)
def noise(x,y): return N[min(max(int(y)//4,0),N.shape[0]-1),min(max(int(x)//4,0),N.shape[1]-1)]
BG=(247,245,240); CA=np.array([31,108,196]); CB=np.array([255,112,77]); CC=np.array([123,92,230])
def col(t):
    t=min(max(t,0),1)
    return tuple(int(v) for v in (CA*(1-t*2)+CC*(t*2) if t<.5 else CC*(2-t*2)+CB*(t*2-1)))+(int(150+rng.random()*90),)
SUF=''; DARK=False
def out(im,name,blur=.5):
    name=name+SUF
    im=im.filter(ImageFilter.GaussianBlur(blur*S)); a=np.asarray(im).astype(float)/255
    if DARK:
        g=np.asarray(im.filter(ImageFilter.GaussianBlur(7*S))).astype(float)/255
        bg=np.array(BG)/255; glow=np.clip(g-bg,0,1)*.45
        a=1-(1-a)*(1-glow)
        yy=np.linspace(0,1,SH)[:,None,None]
        lift=(np.array([46,36,78])/255-bg)*(yy**1.5)*.8   # warmer, lighter toward the bottom, like just after sunset
        a=np.clip(a+lift*(a.sum(2,keepdims=True)<bg.sum()+.12),0,1)
    a=a+(np.random.default_rng(3).random((SH,SW,1))-.5)*.04
    Image.fromarray((np.clip(a,0,1)*255).astype(np.uint8)).save(os.environ.get('OUT','.')+f'/{name}.jpg',quality=95)
STOP=None
def trace(dr,x,y,step,n,angf,c,w=2):
    pts=[(x,y)]
    for s in range(n):
        if STOP and math.hypot(x-STOP[0],y-STOP[1])<STOP[2]: break
        a=angf(x,y,s); x+=math.cos(a)*step; y+=math.sin(a)*step
        if not(0<=x<W and 0<=y<H): break
        pts.append((x,y))
    if len(pts)>3: dr.line([(px*S,py*S) for px,py in pts],fill=c,width=max(1,round(w*S)))
rng=np.random.default_rng(11)
# 1 FLIGHT: strands streaming up and to the right, like lift-off, top kept open
def flight():
    im=Image.new('RGB',(SW,SH),BG); dr=ImageDraw.Draw(im,'RGBA')
    for i in range(1250 if not DARK else 850):
        x=rng.random()*W*1.1-60; y=H*(.42+rng.random()*.62)
        t=(x/W)*1.15-.05+rng.normal(0,.12)
        f=lambda x,y,s: -0.42-0.55*(1-y/H)*(x/W)+(noise(x,y)-.5)*1.3
        trace(dr,x,y,5,110,f,col(t),1 if rng.random()<.5 else 2)
    out(im,'flight')
# 2 WARP: wake, streaks rushing out from a point (daylight warp)
def warp():
    im=Image.new('RGB',(SW,SH),BG); dr=ImageDraw.Draw(im,'RGBA')
    cx,cy=W*.5,H*.46
    for i in range(1400):
        a=rng.random()*2*math.pi; r0=40+rng.random()**.6*900; L=r0*(.15+rng.random()*.35)
        x0=cx+math.cos(a)*r0; y0=cy+math.sin(a)*r0
        x1=cx+math.cos(a)*(r0+L); y1=cy+math.sin(a)*(r0+L)
        t=(math.cos(a)+1)/2*1.1-.05+rng.normal(0,.1)
        dr.line([(x0*S,y0*S),(x1*S,y1*S)],fill=col(t),width=max(1,round((1 if r0<300 else 2)*S)))
    out(im,'warp',.6)
# 3 GATHER: strands curving in to the Catch up point
def gather():
    im=Image.new('RGB',(SW,SH),BG); dr=ImageDraw.Draw(im,'RGBA')
    global STOP
    px,py=W*.5,H*.58; STOP=(px,py,150)
    for i in range(1000):
        x=rng.random()*W; y=H*(.30+rng.random()*.75)
        t=(x/W)*1.15-.05+rng.normal(0,.1)
        def f(x,y,s):
            d=math.atan2(py-y,px-x); fl=(noise(x,y)-.5)*3
            dist=math.hypot(px-x,py-y); k=min(1,140/max(dist,1)+.35)
            return d*k+fl*(1-k) if abs(d-fl)<math.pi else d
        trace(dr,x,y,5,90,f,col(t),1 if rng.random()<.5 else 2)
    out(im,'gather')
pass
# 4 CALM: morning, a few long soft strands lying low like a waking horizon
def calm():
    im=Image.new('RGB',(SW,SH),BG); dr=ImageDraw.Draw(im,'RGBA')
    for i in range(420):
        y0=H*(.55+rng.random()*.42); x=-20; y=y0
        t=(y0/H-.55)/.42*1.0+rng.normal(0,.08)
        c=col(t); c=c[:3]+(int(70+rng.random()*80),)
        pts=[(x,y)]; ph=rng.random()*6.28; amp=8+rng.random()*18
        while x<W+20:
            x+=6; y=y0+math.sin(x/W*3.2+ph)*amp-(x/W)*60*(1-(y0/H-.55)/.42)+(noise(x,y0)-.5)*40
            pts.append((x,y))
        dr.line([(px*S,py*S) for px,py in pts],fill=c,width=max(1,round((1 if rng.random()<.6 else 2)*S)))
    out(im,'calm',.6)


def night():
    global BG,CA,CB,CC,SUF,DARK,rng
    BG=(18,26,51); CA=np.array([92,156,255]); CC=np.array([168,140,255]); CB=np.array([255,140,102]); SUF='-night'; DARK=True
    rng=np.random.default_rng(11); flight()
    rng=np.random.default_rng(11); calm()


def run(which):
    global rng
    if which=='flight': rng=np.random.default_rng(11); flight()
    if which=='warp': rng=np.random.default_rng(11); flight(); warp()
    if which=='calm': rng=np.random.default_rng(11); calm()
    if which=='night': night()
if __name__ == '__main__':
    import tempfile
    dest = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), '../app/src/main/assets/strands')
    S = 2.0; SW, SH = int(W * S), int(H * S)
    tmp = tempfile.mkdtemp(); os.environ['OUT'] = tmp
    for w in ('flight', 'warp', 'calm', 'night'): run(w)
    for n in ('flight', 'warp', 'calm', 'flight-night', 'calm-night'):
        Image.open(f'{tmp}/{n}.jpg').resize((1170, 2532), Image.LANCZOS).save(f'{dest}/{n}.jpg', quality=88, optimize=True)
