"""Generate the four optional eldritch particle patterns. Coordinates are in view-plane units."""
from pathlib import Path
from math import sin, cos, tau, pi, hypot, ceil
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

def save(index,name,note):
    designs[index-1]=dict(name=name,note=note,w=54,h=28,width=2.64,points=points[:])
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

def fill(cx,cy,rx,ry,col,z,t,size=1.95):
    n=int(pi*rx*ry/(size*.69)**2)
    for i in range(n):
        a=i*2.399963
        d=(i/n)**.5
        dot(cx+rx*d*cos(a),cy+ry*d*sin(a),col(d) if callable(col) else col,size,z, t(i) if callable(t) else t)

def tendril(x,y,a,length,r,col,z,t,bend=1):
    side=pick([-1,1])
    pts=[]
    for d,v in [(0,0),(.4,.65),(.69,-.7),(1,.23)]:
        v*=side*bend
        pts.append((x+length*(d*cos(a)-v*sin(a)),y+length*(d*sin(a)+v*cos(a))))
    curve(pts,r,col,z,lambda u:min(7,t+int(3*u)),.85)

# The Throat. Successive rings of curved, inward-facing hooks.
for j in range(19):
    a=j*tau/19
    tendril(11*cos(a),10*sin(a),a,rand(4,12),rand(.6,1.4),pick(blood[:2]),.06,3)
fill(0,0,12,11,lambda d:ink if d<.72 else pick(['260516','420d1b','170613']),.13,lambda i:int(i/60),2.15)
for ring,(radius,n) in enumerate([(4.7,13),(8.2,21),(12.1,27)]):
    for i in range(n):
        a=tau*(i+rand(-.16,.16))/n+.46*ring
        rad=radius+rand(-.6,.6)
        def xy(d,angle):return (1.13*d*cos(angle),.95*d*sin(angle))
        x,y=xy(rad,a)
        dist=rand(.48,.69)*rad
        end=xy(dist,a+.32)
        dot(x,y,pick(blood),1.95 if ring else 1.2,.04-ring*.027,ring+1)
        dot(*xy(rad+.55,a+.12),pick(blood),1.46,.03-ring*.027,ring+2)
        curve([(x,y),xy(rad*.85,a+.015),end],rand(.78,1.07) if ring else .73,
              lambda u:pick(bone[1:]) if u<.35 else pick(bone[:3]),-.03-ring*.068,3+ring*2,.51,.43)
save(2,'The Throat','Three rings of hooks uncoil toward you')

# Starless. A black solar disc, rim fire and a corona of branching roots.
for i in range(25):
    a=i*tau/25+rand(-.11,.11)
    length=rand(9,20)
    x=5*cos(a);y=5*sin(a)
    bend=pick([-1,1])*rand(.25,.53)
    def root(d,off=0):
        b=bend*sin(d*6.2)+off
        return (x+length*(d*cos(a)-b*sin(a)),y+length*(d*sin(a)+b*cos(a)))
    curve([root(0),root(.3),root(.43),root(.84),root(1)],rand(1.4,2.4),ink,.12,lambda u:1+int(u*5),.91,.45)
    edge=.037 if i%2==0 else -.037
    curve([root(0,edge),root(.3,edge),root(.43,edge),root(.84,edge),root(1,edge)],.82,
          lambda u:'ffb548' if u<.28 else 'de521c' if u<.56 else '982334',-.05,lambda u:4+int(u*3),.95,.49)
    if i%2==0:
        tendril(x,y,a+.15,length*.83,.93,'80202a',.1,3,.48)
for j in range(84):
    a=tau*j/84
    d=7.3+rand(-.26,.26)
    dot(d*cos(a),d*sin(a),pick(['ff7a19','ffcc65','ef4309']),1.53,.03,1+j%3)
    if j%3==0:
        curve([(7*cos(a),7*sin(a)),(10*cos(a-.19),10*sin(a-.19)),(rand(9,13)*cos(a-.28),11*sin(a-.28))],.75,'fa832a',.01,4,.59)
fill(0,0,6.7,6.7,'020107',-.08,0,1.82)
for j in range(80):
    a=tau*j/80
    dot(6.78*cos(a),6.78*sin(a),'020107',1.26,-.13,1)
    dot(7.38*cos(a),7.38*sin(a),pick(['fff9ba','fff4b9','ffffe3']),.62,-.17,4)
save(5,'Starless','A solar eclipse puts down roots')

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

# False Heaven. Three pairs of ossified wings unfold around a single narrow pupil.
for sign in (-1,1):
    for wing,(end,base,span) in enumerate([((15,-16),-3,9),((26,-7),-1,13),((18,13),3,9)]):
        ex,ey=end
        for i in range(span):
            u=i/span
            start=sign*(2.8+u*4),base+u*(wing-1)
            x=sign*(ex-(i*.94 if wing!=1 else i*.84))
            y=ey+(i*.73 if wing==0 else i*.99 if wing==1 else i*.5)
            bend= -5 if wing!=2 else -1.5
            pts=[start,(sign*10,base+bend),(x*.87,y+bend), (x,y)]
            shade=pick(['fff1cc','e7d4a5','c5a788','897269']) if i%2==0 else pick(['6d5a54','594647','a18674'])
            curve(pts,1.25,shade,.08+.007*i,lambda v:1+int(v*5),.83,.23)
for i in range(36):
    a=tau*i/36
    d=rand(7.6,10.8)
    curve([(4*cos(a),5*sin(a)),(d*cos(a),d*sin(a))],.83,pick(['f4c470','ae6b3c','432134']),.02,3,.73)
fill(0,0,6.35,8.8,ink,-.08,lambda i:i%3,1.91)
for j in range(64):
    a=tau*j/64
    dot(5.95*cos(a),8.42*sin(a),'e5c187',.78,-.14,4)
for j in range(9):
    a=tau*j/9
    eye(4.42*cos(a),6.47*sin(a),1.35,a+pi/2,6,'a6020c')
for j in range(39):
    a=tau*j/39
    dot(2.1*cos(a),5.1*sin(a),pick(['aa1d15','ec421c','ffa731']),1.3,-.21,4)
    dot(1.12*cos(a),3.85*sin(a),'ffe596',.79,-.26,6)
save(8,'False Heaven','Six wings unfold around a ring of eyes')

file.write_text(json.dumps(designs,separators=(',',':')),encoding='utf8')
