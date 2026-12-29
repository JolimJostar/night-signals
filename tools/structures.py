"""Generate original vanilla structure templates for the Fabric port. Python 3.9+."""
from pathlib import Path
from itertools import product
from struct import pack
import gzip
import json

ROOT = Path(__file__).resolve().parents[1] / 'src/main/resources/data/serversidehorror'
NS = 'serversidehorror:'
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

    def link(self,x,y,z,direction,final,pool='',name='socket'):
        self.put(x,y,z,'jigsaw',dict(id='minecraft:jigsaw',name=NS+name,target=NS+'socket',
            joint='aligned',final_state=MC+final,pool=NS+pool if pool else MC+'empty'),
            orientation=direction+('_north' if direction in ('up','down') else '_up'))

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

def village():
    root='village_old/plains/'
    p=Piece(7,6,7)
    p.fill((0,0,0),(6,0,6),'gravel')
    p.fill((1,1,1),(5,1,5),'mossy_stone_bricks')
    p.fill((2,0,2),(4,1,4),'water')
    for x,z in product([1,5],repeat=2):
        p.fill((x,2,z),(x,4,z),'spruce_fence')
    p.fill((0,5,0),(6,5,6),'dark_oak_slab')
    for x,z,d in [(0,3,'west'),(6,3,'east'),(3,0,'north'),(3,6,'south')]:
        p.link(x,0,z,d,'gravel',root+'streets')
    p.link(3,0,3,'down','water',root+'well_bottom')
    p.save(root+'town_centers/well')
    p=Piece(5,10,5)
    p.fill((0,0,0),(4,9,4),'cobblestone')
    p.fill((1,1,1),(3,9,3),'water')
    p.link(2,9,2,'up','water')
    p.save(root+'town_centers/well_bottom')
    for road in ('straight','straight_t'):
        p=Piece(3,1,18)
        p.fill((0,0,0),(2,0,17),'gravel')
        p.link(1,0,0,'north','gravel')
        for z in (5,14):
            p.link(0,0,z,'west','gravel',root+'houses')
            p.link(2,0,z,'east','gravel',root+'houses')
        p.link(2,0,9,'east','cobblestone',root+'decor')
        if road=='straight_t': p.link(0,0,9,'west','gravel',root+'streets')
        p.save(root+'streets/'+road)
    p=Piece(1,5,1)
    p.link(0,0,0,'north','stone_bricks')
    p.fill((0,1,0),(0,3,0),'oak_fence')
    p.put(0,4,0,'lantern')
    p.save(root+'decor/lamp')
    houses=json.loads((ROOT/'worldgen/template_pool'/root/'houses.json').read_text())
    for i,entry in enumerate(houses['elements']):
        if 'location' not in entry['element']: continue
        path=entry['element']['location'].split(':')[1]
        w=5 if 'hut' in path else 7
        h=9 if 'church' in path else 5
        p=Piece(w,h+3,7)
        p.fill((0,0,0),(w-1,0,6),'cobblestone')
        mid=w//2
        p.link(mid,0,0,'north','stone_bricks')
        if 'farm' in path:
            p.fill((1,0,1),(w-2,0,5),'farmland',moisture='7')
            p.fill((mid,0,1),(mid,0,5),'water')
            for x,z in product([1,w-2],range(1,6)):
                p.put(x,1,z,'wheat',age=str((x*z+i)%8))
        else:
            stone='stone_bricks' if i%3==0 else 'oak_planks'
            for x,z in product(range(w),range(7)):
                if x in (0,w-1) or z in (0,6):
                    p.fill((x,1,z),(x,h-1,z),'spruce_log' if x in (0,w-1) and z in (0,6) else stone)
                    if (x==mid and z==0): p.fill((x,1,z),(x,2,z),'air')
                    if z in (2,4) and x in (0,w-1): p.put(x,2,z,'glass')
                p.put(x,h-1+min(x,w-1-x),z,'spruce_planks')
                if z in (0,6) and x not in (0,w-1):
                    p.fill((x,h-1,z),(x,h-2+min(x,w-1-x),z),stone)
            p.put(1,1,5,'bookshelf' if 'library' in path else 'furnace' if 'blacksmith' in path else 'cobweb')
            p.put(w-2,1,4,'crafting_table')
        p.save(path)

if __name__=='__main__':
    dungeon()
    village()
    for pool in (ROOT/'worldgen/template_pool').rglob('*.json'):
        for entry in json.loads(pool.read_text())['elements']:
            key=entry['element'].get('location')
            if key: assert (ROOT/'structure'/(key.split(':')[1]+'.nbt')).exists(),key
    print('All pools resolved.')
