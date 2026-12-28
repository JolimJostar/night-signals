"""Generate the four eldritch particle patterns. Coordinates are in view-plane units."""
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

# The Throat. A single gaping, black jaw and a few oversized hooked fangs.
fill(0,0,15,11.4,ink,.15,lambda i:i%2,2.18)
for i in range(116):
    a=tau*i/116
    x,y=15.7*cos(a),11.9*sin(a)
    dot(x,y,'360615',2.04,.09,i%2)
    dot(.97*x,.97*y,'9a0a1a' if i%4 else 'bf1622',1.32,-.01,2)
    dot(.912*x,.912*y,'fe3320',.76,-.08,3)
for s in [-1,1]:
    for x,y,tx,ty,w in [(2.1,-10.2,1.9,-6.6,1.26),(7.2,-9.2,5.1,-.45,2.02),
                         (11.8,-6,9.5,-2.5,1.18),(2.8,10,2.3,5.7,1.39),
                         (8.7,8.4,6.9,1.7,1.74),(12.45,4.1,10.23,2.8,.93)]:
        # A warm ivory core with one shaded edge. Tangents point into the hollow.
        for k in [-1,0,1]:
            root=s*(x+k*w*.4)
            mid=s*(x+.1+w*.35*k)
            pts=[(root,y),(mid,.5*y+.5*ty),(s*tx,ty)]
            curve(pts,w*.86,'c58b65' if k==1 else 'ffffdf',-.18+.03*k,2 if k==1 else 3,.48,.42)
        # A second, narrower arc extends each tip just before the first one fades.
        tip=ty+(.65 if y<0 else -.65)
        curve([(s*x,y),(s*(x+.12),.5*y+.5*ty),(s*tx,tip)],w*.99,
              'fff9cd',-.21,7,.5,.62)
        dot(s*x,y,'fff4d5',w,-.17,4)
    curve([(s*15,-3),(s*18,-5),(s*18,-9),(s*22,-8)],1.43,'680515',.06,2,.68,.32)
    curve([(s*15,1),(s*18,3),(s*17,8),(s*20,12)],1.37,'83091b',.04,2,.76,.34)
save(2,'The Throat','One black maw opens between long hooked fangs')

# Starless. Eight irregular tentacles, curved as if pulling the disc open.
def polar(a,d,b=0):
    return (d*cos(a)-b*sin(a),d*sin(a)+b*cos(a))
for i,(a,length,bend) in enumerate([(-.12,23,7),(.53,20,-4),(1,16,6),(2.38,21,-5),
                                   (3.04,24,6),(3.64,22,5),(4.11,17,-4),(5.42,20,5)]):
    def tentacle(edge):
        return [polar(a,5,edge),polar(a,11,edge-bend*1.32),polar(a,length*.65,edge*.73+bend*1.7),
                polar(a,length+2,bend*.65),polar(a,length,-.27*bend)]
    curve(tentacle(0),2.9,'09040a',.18,lambda u:1+int(u*3),.82,.47)
    curve(tentacle(-1.25),1.03,lambda u:'ffa239' if u<.28 else 'db4714' if u<.72 else 'ff742a',
          .01,lambda u:2+int(u*3),.7,.51)
    curve(tentacle(1.13),1.1,'8c1222',.06,lambda u:1+int(u*4),.89,.37)
    curve(tentacle(-1.16),.96,'f5641b',-.04,lambda u:6+int(u*1.9),.92,.56)
    if i%2==0:
        curve([polar(a,8),polar(a,15,-bend),polar(a,14,-bend*1.43),polar(a,20,-bend*.99)],
              1.1,'d23616',.07,4,.76,.45)
fill(0,0,7.59,7.59,'020107',-.12,lambda i:i%2,1.9)
for j in range(108):
    a=tau*j/108
    dot(*polar(a,8.21),'fa5311',1.59,.02,1+j%2)
    dot(*polar(a,8.02),'ffbf39',1.1,-.07,2)
    dot(*polar(a,7.33),'020107',1.31,-.16,2)
    dot(*polar(a,7.9),'ffffcb',.7,-.2,3+j%2)
    dot(*polar(a,7.88),'ffdc75',.84,-.21,7)
    if j%3==0:
        curve([polar(a,8),polar(a,9.3,.1),polar(a,9.65+1.15*sin(a*11),1.22)],.93,'ff9815',.06,2,.72,.27)
save(5,'Starless','A burning eclipse spreads its hooked limbs')

# Resume the 0.4.0 random stream just before The Seam so edits above never change 7 or 8.
rng.seed(17)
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
