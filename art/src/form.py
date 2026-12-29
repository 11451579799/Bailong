"""Geometry in artist units, +Y up, +Z towards the main view."""
from math import *
from random import Random
from pathlib import Path
import json
ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'work'
WORK.mkdir(exist_ok=True)
class V(tuple):
    def __new__(cls,*p): return super().__new__(cls,p if len(p)==3 else tuple(p[0]))
    def __add__(a,b): return V(a[i]+b[i] for i in range(3))
    def __sub__(a,b): return V(a[i]-b[i] for i in range(3))
    def __neg__(a): return V(-x for x in a)
    def __mul__(a,b): return V(x*b for x in a)
    __rmul__=__mul__
    def __truediv__(a,b): return a*(1/b)
    def dot(a,b): return sum(x*y for x,y in zip(a,b))
    def cross(a,b): return V(a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0])
    def norm(a): return sqrt(a.dot(a))
    def unit(a): return a/a.norm()
    def proj(a,b): return a-b*b.dot(a)
    def mix(a,b,t): return a*(1-t)+b*t
    def rounded(a,n=5): return list(round(c,n)+0.0 for c in a)
X,Y,Z=V(1,0,0),V(0,1,0),V(0,0,1)
class Frame:
    def __init__(self,x=X,y=Y,z=Z):
        self.x,self.y,self.z=x,y,z
    def __call__(s,v): return s.x*v[0]+s.y*v[1]+s.z*v[2]
    def __matmul__(s,f): return Frame(s(f.x),s(f.y),s(f.z))
    def inverse(s): return Frame(*(V(p) for p in zip(s.x,s.y,s.z)))
    def euler(s):
        # Decompose Rz * Ry * Rx as required by CuboidRotation.
        y=atan2(-s.x[2],hypot(s.x[0],s.x[1]))
        if abs(cos(y))>1e-8:
            x,z=atan2(s.y[2],s.z[2]),atan2(s.x[1],s.x[0])
        else:
            x,z=0,atan2(-s.y[0],s.y[1])
        return V(map(degrees,(x,y,z)))
I=Frame()
def along(x,up=Y):
    x=x.unit()
    if abs(x.dot(up))>.9999: up=X if abs(x.dot(X))<.95 else Z
    z=x.cross(up).unit()
    return Frame(x,z.cross(x),z)
def rx(a):
    c,s=cos(radians(a)),sin(radians(a))
    return Frame(X,V(0,c,s),V(0,-s,c))
def ry(a):
    c,s=cos(radians(a)),sin(radians(a))
    return Frame(V(c,0,-s),Y,V(s,0,c))
def rz(a):
    c,s=cos(radians(a)),sin(radians(a))
    return Frame(V(c,s,0),V(-s,c,0),Z)
def rot(a,b,c): return rz(c)@ry(b)@rx(a)
def curve(pts,step,closed=False):
    # Arc-length resampling of a centripetal Catmull-Rom curve
    p=list(map(V,pts))
    q=[p[-2] if closed else p[0]*2-p[1],*p,p[1] if closed else p[-1]*2-p[-2]]
    points=[p[0]]
    for a,b,c,d in zip(q,q[1:],q[2:],q[3:]):
        t0,t1,t2=[sqrt((w-v).norm()) for v,w in [(a,b),(b,c),(c,d)]]
        m=t1*((b-a)/t0-(c-a)/(t0+t1)+(c-b)/t1)
        n=t1*((c-b)/t1-(d-b)/(t1+t2)+(d-c)/t2)
        for i in range(1,25):
            t=i/24.
            points.append(b*(1+t*t*(2*t-3))+m*(t*(1-t)**2)+c*(t*t*(3-2*t))+n*(t*t*(t-1)))
    ds=[(b-a).norm() for a,b in zip(points,points[1:])]
    length=sum(ds)
    N=max(1,round(length/step))
    j,start=0,0
    res=[points[0]]
    for i in range(1,N):
        s=length*i/N
        while j<len(ds)-1 and start+ds[j]<s:
            start+=ds[j]
            j+=1
        res.append(points[j].mix(points[j+1],(s-start)/ds[j]))
    return res+[points[-1]]
def lerp(knots,t):
    if t<=knots[0][0]: return knots[0][1]
    for (a,b),(c,d) in zip(knots,knots[1:]):
        if t<=c: return b+(d-b)*(t-a)/(c-a)
    return knots[-1][1]
boxes=[]
class Space:
    def __init__(self,pos=V(0,0,0),basis=I,group='Dragon'):
        self.p,self.f,self.g=V(pos),basis,group
    def at(self,v): return self.p+self.f(v)
    def sub(self,c=(0,0,0),r=I,g=None):
        return Space(self.at(c),self.f@r,g if g is not None else self.g)
    def box(self,c,d,mat,r=I,glow=0,name=None,detail=None):
        f=self.f@r
        a=f.euler()
        assert (rot(*a).x-f.x).norm()<.00001 and (rot(*a).y-f.y).norm()<.00001
        assert min(d)>0
        el=dict(g=self.g,n=name or mat,c=self.at(c).rounded(),s=V(d).rounded(),a=a.rounded(),mat=mat,glow=glow)
        if detail: el['detail']=detail
        boxes.append(el)
        return el
    def rod(self,start,end,h,w,mat,extra=.14,up=Y,roll=0,glow=0,name=None,detail=None):
        a,b=V(start),V(end)
        d=b-a
        f=along(d,up)@rx(roll)
        self.box((a+b)*.5,(d.norm()+extra,h,w),mat,f,glow,name,detail)
        return self.sub((a+b)*.5,f)
    def strand(self,pts,step,radii,colors,flat=1.,up=Y,glow=0,name=None):
        ps=curve(pts,step)
        if isinstance(colors,str): colors=[colors]
        last=up
        for i,(a,b) in enumerate(zip(ps,ps[1:])):
            t=(i+.5)/(len(ps)-1)
            size=lerp(radii,t)
            f=along(b-a,last)
            last=f.y
            mat=colors[min(int(t*len(colors)),len(colors)-1)]
            self.box((a+b)*.5,((b-a).norm()+.38*size,size,size*flat),mat,f,glow,name)
    def lock(self,pts,width,thick,colors,up=Y,glow=0,name='Plume'):
        ps=list(map(V,pts))
        if isinstance(colors,str): colors=[colors]
        if type(width) not in (list,tuple): width=[width*v for v in ([1,.72,.36,.16] if len(ps)==5 else [1,.67,.31] if len(ps)==4 else [1,.55])]
        last=up
        for i,(a,b) in enumerate(zip(ps,ps[1:])):
            k=i/(len(ps)-1)
            mat=colors[min(len(colors)-1,int(k*len(colors)))]
            h=width[i]
            w=thick[i] if isinstance(thick,(tuple,list)) else thick*(1-.73*k)
            f=along(b-a,last)
            last=f.y
            self.box((a+b)*.5,((b-a).norm()+min(h*.46,(b-a).norm()*.4),h,w),mat,f,glow,name)
def output():
    path=WORK/'shapes.json'
    path.write_text(json.dumps(boxes,ensure_ascii=False,separators=(',',':')),encoding='utf8')
    print('Boxes',len(boxes),'groups',len(set(b['g'] for b in boxes)))
    lo=V(min(b['c'][i]-b['s'][i]/2 for b in boxes) for i in range(3))
    hi=V(max(b['c'][i]+b['s'][i]/2 for b in boxes) for i in range(3))
    print('bounds',lo.rounded(1),hi.rounded(1))

