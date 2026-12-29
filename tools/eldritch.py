"""Generate The Seam particle pattern. Coordinates are in view-plane units."""
from pathlib import Path
from math import sin, cos, tau, ceil
from random import Random
import json

file = Path(__file__).resolve().parents[1] / 'src/main/resources/night-signals-masks.json'
designs = json.loads(file.read_text(encoding='utf8'))
rng = Random(17)
pick, rand = rng.choice, rng.uniform
ink='05030b'
blood=['571021','991127','c33230','480b1e']
bone=['fff5cf','efcca0','fffbe0','c79673']
points=[]

def dot(x,y,c,r=1,z=0,t=2):
    if abs(x)>28 or abs(y)>16: return
    points.append(dict(x=round(x,3),y=round(y,3),c=int(c,16),r=round(r,2),z=round(z,3),t=int(t)))

def save(design_id,name,note):
    index=next(i for i,d in enumerate(designs) if d['id']==design_id)
    designs[index]=dict(id=design_id,name=name,note=note,w=54,h=28,width=2.64,points=points[:])
    print(name,len(points),[sum(p['t']==i for p in points) for i in range(8)])
    points.clear()

def curve(coords,thick,color,z,t,step=.74,tip=.14):
    vertices=[complex(x,y) for x,y in coords]
    n=max(2,ceil(sum(abs(a-b) for a,b in zip(vertices,vertices[1:]))/step))
    for j in range(n):
        u=j/(n-1)
        pts=vertices
        while len(pts)>1: pts=[a+(b-a)*u for a,b in zip(pts,pts[1:])]
        a=pts[0]
        dot(a.real,a.imag,color(u) if callable(color) else color,thick*(1-u)+tip*u,z-.06*u,t(u) if callable(t) else t)

# Resume the original random stream for The Seam.
for _ in range(2494):
    rng.getrandbits(32)

# The Seam. A rent through the view, with several separate things on the far side.
def spine(y):return .38*y+.65*sin(.57*y)
def width(y):return 1.05+6*max(0,1-(abs(y)/15)**1.6)**.8
for i in range(41):
    y=i*.76-15
    x=spine(y);w=width(y)
    for j in range(-int(w/1.23),int(w/1.23)+1):
        dot(x+j*1.23,y,ink,1.67,.13,abs(j)//2)
    for sign in [-1,1]:
        u=x+sign*(w+rand(-.38,.38))
        dot(u,y,pick(blood),1.54,-.04,3)
        dot(u+sign*.68,y,pick(['c51324','6b1218','fc4434']),.66,-.13,4)
        if i%4==0:
            dy=rand(-6,6);L=rand(7,16)
            curve([(u,y),(u+sign*3,y-dy),(u+sign*L*.66,y+dy),(u+sign*L,y+dy*.53)],1.3,'390713',-.03,lambda t:3+int(t*3),.72)
            curve([(u,y),(u+sign*2.7,y-dy),(u+sign*L*.45,y+dy)],.53,'c72327',-.09,5,.74)
        if i%3==0:
            curve([(u,y),(u-sign*1.2,y),(u-sign*rand(1,2.4),y+sign*1.6)],.75,pick(bone),-.17,6,.46)
def eye(x,y,r,angle,t,shade='e87c24'):
    def pt(u,v,c,size,z):
        dot(x+r*(u*cos(angle)-v*sin(angle)),y+r*(v*cos(angle)+u*sin(angle)),c,size,z,t)
    for j in range(16):
        a=j*tau/16
        pt(cos(a)*.78,sin(a)*.42,'ffe5ad',r*.33,-.09)
    for j in range(11):
        a=j*tau/11
        pt(cos(a)*.33,sin(a)*.35,shade,r*.29,-.16)
    pt(0,0,ink,.39*r,-.22)
    pt(-.17,-.19,'ffffff',r*.19,-.25)
for x,y,r,a in [(0,-9,2.55,.1),(-1,-4,3.2,-.27),(.35,1,4.9,.18),(.55,6.3,2.1,-.4),(0,10.4,1.64,0)]:
    eye(x+spine(y),y,r,a,5 if y<0 else 6)
save(7,'The Seam','An opening splits the air from inside')

file.write_text(json.dumps(designs,separators=(',',':')),encoding='utf8')
