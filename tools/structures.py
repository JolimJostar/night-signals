"""Generate the event-only dungeon template for the Fabric port. Python 3.9+."""
from pathlib import Path
from itertools import product
from struct import pack
import gzip

ROOT = Path(__file__).resolve().parents[1] / 'src/main/resources/night-signals/data/serversidehorror'
MC = 'minecraft:'

class Byte(int): pass

def string(s):
    data = s.encode('utf8')
    return pack('>H', len(data)) + data

def tag(v):
    return {Byte:1, int:3, float:6, str:8, list:9, dict:10}[type(v)]

def encode(v):
    if isinstance(v, dict):
        return b''.join(bytes([tag(x)])+string(k)+encode(x) for k,x in v.items())+b'\0'
    if isinstance(v, list):
        assert len(set(map(tag,v))) <= 1
        return pack('>Bi', tag(v[0]) if v else 0, len(v))+b''.join(map(encode,v))
    if isinstance(v, str): return string(v)
    return pack({1:'>b',3:'>i',6:'>d'}[tag(v)], v)

class Piece:
    def __init__(self,w,h,d):
        self.size = [w,h,d]
        self.blocks = {}

    def put(self,x,y,z,name,nbt=None,**properties):
        assert all(0<=v<lim for v,lim in zip((x,y,z),self.size))
        state = dict(Name=MC+name)
        if properties: state['Properties']=properties
        self.blocks[x,y,z]=(state,nbt)

    def fill(self,a,b,name,**props):
        for pos in product(*(range(i,j+1) for i,j in zip(a,b))):
            self.put(*pos,name,**props)

    def save(self,path):
        palette,blocks=[],[]
        for pos,(state,data) in self.blocks.items():
            if state not in palette: palette.append(state)
            block=dict(pos=list(pos),state=palette.index(state))
            if data: block['nbt']=data
            blocks.append(block)
        obj=dict(DataVersion=3465,size=self.size,palette=palette,blocks=blocks,entities=[])
        dest=ROOT/'structure'/(path+'.nbt')
        dest.parent.mkdir(parents=True,exist_ok=True)
        dest.write_bytes(gzip.compress(b'\x0a\0\0'+encode(obj),mtime=0))

def dungeon():
    p=Piece(5,5,5)
    p.fill((0,0,0),(4,4,4),'deepslate_bricks')
    p.fill((1,1,1),(3,3,3),'air')
    for x,z in [(1,1),(3,3),(1,3),(3,1)]: p.put(x,1,z,'redstone_torch')
    p.put(2,3,2,'chain')
    p.save('rejoin_dungeon')

if __name__ == '__main__':
    dungeon()
