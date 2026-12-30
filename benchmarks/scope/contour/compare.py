from pathlib import Path
import csv, hashlib, sys, zipfile
import numpy as np, moderngl as m
dest=Path(__file__).resolve().parent
if len(sys.argv) != 3:
    sys.exit('Usage: python compare.py forge-tacz.jar neoforge-tacz.jar')
jars = list(map(Path, sys.argv[1:]))
ctx=m.create_standalone_context(require=400)
print(ctx.info['GL_RENDERER'],ctx.info['GL_VERSION'])
ctx.disable_direct(0x0BD0)  # GL_DITHER
vertex="""#version 150
void main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);gl_Position=vec4(p*2.-1.,0.,1.);}"""
def src(name):
    shaders=[]
    for jar in jars:
        with zipfile.ZipFile(jar) as z:
            shaders.append(z.read('assets/tacz/shaders/core/scope_lens'+name+'.fsh').decode().replace('\r\n','\n'))
    assert shaders[0]==shaders[1]
    print(name,hashlib.sha256(shaders[0].encode()).hexdigest())
    return shaders[0]
def program(s):
    prog=ctx.program(vertex_shader=vertex,fragment_shader=s)
    return prog,ctx.vertex_array(prog,[])
sp,sv=program(src('_seed'))
distance=src('_distance')
dp,dv=program(distance)
lp,lv=program(src(''))
W,H=1920,1080
rng=np.random.default_rng(200)
screen=ctx.texture((W,H),4,rng.integers(0,256,(H,W,4),dtype=np.uint8).tobytes())
screen.filter=(m.LINEAR,m.LINEAR)
output=ctx.simple_framebuffer((W,H),components=4)
tex=[ctx.texture((512,512),4) for _ in range(2)]
targets=[ctx.framebuffer([t]) for t in tex]
for t in tex:
    t.filter=(m.NEAREST,m.NEAREST)

def flood(first):
    mask.use(0)
    targets[0].use()
    ctx.viewport=(0,0,mw,mh)
    sv.render(vertices=3)
    i=0
    for step in [1<<k for k in range(first.bit_length()-1,-1,-1)]+[1]:
        tex[i].use(0)
        i=1-i
        targets[i].use()
        ctx.viewport=(0,0,mw,mh)
        dp['JumpStep'].value=step
        dv.render(vertices=3)
    return i

def lens(first,mode):
    i=flood(first)
    output.use()
    ctx.viewport=rect
    screen.use(0)
    screen.use(1)
    tex[i].use(2)
    for k,v in dict(Sampler0=0,Sampler1=1,Sampler2=2,ScreenSize=(W,H),
                    LensCenter=((x+w/2)/W,(y+h/2)/H),LensRadius=(w/2/W,h/2/H),
                    ContourReady=1,ContourRect=rect,ContourSize=(mw,mh),
                    Distortion=.05,Aberration=.007,EdgeWidth=.35,VignetteStrength=1.,
                    VignetteWidth=.35,LensTint=(.89,.94,.98),VisionMode=mode,
                    ThermalReady=1,VisionGain=3.,VisionNoise=.025,SensorTime=0.).items():
        lp[k].value=v
    lv.render(vertices=3)
    return np.frombuffer(output.read(viewport=rect,components=3),dtype=np.uint8).reshape(h,w,3)

rows=[]
for w,h in [(63,63),(65,65),(128,128),(256,256),(127,89),(227,226),(257,257),(380,379),(512,512),(768,768),(849,231),(241,887)]:
    x,y=(W-w)//2,(H-h)//2
    rect=x,y,w,h
    scale=min(1.,512/max(w,h))
    mw,mh=[min(512,int(np.ceil(np.float32(n)*np.float32(scale)))) for n in (w,h)]
    n=max(mw,mh)
    stock=1<<((n-1).bit_length()-1)
    lite=stock//8 if 64 <= stock <= 256 else stock
    mask=ctx.texture((w,h),1)
    for k,v in dict(Sampler0=0,SourceSize=(w,h),MapSize=(mw,mh),MaskRect=(0,0,w,h)).items():
        sp[k].value=v
    for k,v in dict(Sampler0=0,MapSize=(mw,mh),PixelScale=(w/mw,h/mh)).items():
        dp[k].value=v
    Y,X=np.indices((h,w),dtype=np.float32)
    a,b=(X+.5-w/2)/(w/2-2),(Y+.5-h/2)/(h/2-2)
    circle=a*a+b*b<1
    masks={'circle':circle,'cut':circle&(a+b<1.05)&(a>-.75),'roundrect':a**6+b**6<1,
           'thin':a*a+4*b*b<1,'solid':np.ones_like(circle),'holes':rng.random((h,w))>.002}
    for name,shape in masks.items():
        mask.write((shape*255).astype('u1').tobytes())
        for mode in [0,1,5]:
            ref=lens(stock,mode)
            candidate=lens(lite,mode)
            diff=np.abs(ref[shape].astype('i2')-candidate[shape])
            changed=np.any(diff,axis=1).sum()
            rows.append((w,h,mw,mh,name,mode,stock,lite,len(diff),changed,diff.max(),diff.mean()))
            if changed:
                print(rows[-1])
        assert ctx.error=='GL_NO_ERROR'
    mask.release()
with (dest/'pixels.csv').open('w',newline='') as f:
    writer=csv.writer(f)
    writer.writerow('w h mw mh shape mode stock lite pixels changed max mean'.split())
    writer.writerows(rows)
print(len(rows),'cases,',sum(r[-3] for r in rows),'changed of',sum(r[-4] for r in rows),'lens pixels')
