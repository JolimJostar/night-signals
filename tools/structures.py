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
        self.entities = []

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

    def cart(self,x,y,z,count):
        self.put(x,y,z,'powered_rail',shape='east_west')
        for _ in range(count):
            self.entities.append(dict(pos=[x+.5,y+.0625,z+.5],blockPos=[x,y,z],
                nbt=dict(id=MC+'tnt_minecart',TNTFuse=-1,Motion=[0.,0.,0.])))

    def save(self,path):
        palette,blocks=[],[]
        for pos,(state,data) in self.blocks.items():
            if state not in palette: palette.append(state)
            block=dict(pos=list(pos),state=palette.index(state))
            if data: block['nbt']=data
            blocks.append(block)
        obj=dict(DataVersion=3465,size=self.size,palette=palette,blocks=blocks,entities=self.entities)
        dest=ROOT/'structure'/(path+'.nbt')
        dest.parent.mkdir(parents=True,exist_ok=True)
        dest.write_bytes(gzip.compress(b'\x0a\0\0'+encode(obj),mtime=0))

def cage(cake,base):
    r=2 if cake else 1
    n=2*r+1
    p=Piece(n,3+base,n)
    if base: p.fill((0,0,0),(n-1,0,n-1),'cracked_stone_bricks')
    for x,z in product(range(n),repeat=2):
        dx,dz=x-r,z-r
        if abs(dx)==abs(dz)==r: continue
        if max(abs(dx),abs(dz))==r:
            facing='east' if dx==r else 'west' if dx==-r else 'south' if dz==r else 'north'
            for i,half in enumerate(('lower','upper')):
                p.put(x,base+i,z,'iron_door',facing=facing,half=half,hinge='right')
        else:
            p.put(x,base,z,'cake' if cake and x==z==r else 'stone_pressure_plate')
            p.put(x,base+2,z,'cut_copper_slab')
    return p

def barrel_trap():
    p=Piece(5,3,5)
    p.fill((0,0,0),(4,0,4),'spruce_planks')
    for x,z in product(range(5),repeat=2):
        if 0 in (x,z) or 4 in (x,z): p.put(x,1,z,'barrel',facing='up')
    p.cart(2,1,2,3)
    p.put(2,2,2,'observer',facing='up')
    p.put(1,2,2,'powered_rail',shape='east_west')
    return p

def cauldrons():
    p=Piece(7,4,4)
    p.fill((0,0,0),(6,0,3),'polished_blackstone')
    p.fill((0,1,3),(6,2,3),'polished_blackstone_bricks')
    for x in (1,5):
        p.put(x,1,2,'water_cauldron' if x==1 else 'lava_cauldron',**({'level':'3'} if x==1 else {}))
        p.put(x,2,2,'spruce_trapdoor',facing='north')
        p.put(x,2,3,'ochre_froglight')
    p.put(3,1,1,'honey_block')
    return p

def shaft(n,h,cap,wide=False):
    p=Piece(n,h,n)
    r=n//2
    for x,z in product(range(n),repeat=2):
        if x in (0,n-1) or z in (0,n-1):
            p.fill((x,0,z),(x,h-1,z),'stone_bricks')
        else:
            p.fill((x,1,z),(x,h-1,z),'air')
            p.put(x,0,z,'dripstone_block')
            p.put(x,1,z,'pointed_dripstone',vertical_direction='up',thickness='tip')
            if wide:
                # Chain side-mounted signs toward a central keystone so sand is supported.
                if x != r:
                    face='west' if x < r else 'east'
                else:
                    face='north' if z < r else 'south'
                p.put(x,h-1,z,'oak_wall_sign',facing=face)
    p.link(r,h-1,r,'up',cap)
    return p

def mine(i):
    if i in (3,8):
        p=Piece(5,8,5)
        wood='oak' if i==3 else 'birch'
        p.fill((0,4,0),(4,5,4),wood+'_leaves',persistent='true')
        p.fill((1,6,1),(3,6,3),wood+'_leaves',persistent='true')
        p.put(2,7,2,wood+'_leaves',persistent='true')
        p.fill((2,1,2),(2,5,2),wood+'_log')
        p.link(2,0,2,'down','observer[facing=up]','traps/'+('tnt_minecart_bottom' if i==3 else 'trap_8_bottom'))
        return p
    p=Piece(3,2,3)
    if i in (13,16):
        for x,z in [(0,0),(0,2),(2,0),(2,2)]:
            p.put(x,0,z,'cobblestone')
            p.put(x,1,z,'torch')
    if i==16: p.put(1,0,1,'mossy_cobblestone')
    elif i==17: p.link(1,0,1,'down','tnt','traps/tnt_minecart_bottom_observer')
    else: p.link(1,0,1,'down','stone','traps/tnt_minecart_bottom')
    if i==11: p.put(1,1,1,'stone_pressure_plate')
    else: p.put(1,1,1,'trapped_chest',dict(id=MC+'trapped_chest',LootTable=MC+'chests/spawn_bonus_chest'))
    return p

def traps():
    p=Piece(5,5,5)
    p.fill((0,0,0),(4,4,4),'deepslate_bricks')
    p.fill((1,1,1),(3,3,3),'air')
    for x,z in [(1,1),(3,3),(1,3),(3,1)]: p.put(x,1,z,'redstone_torch')
    p.put(2,3,2,'chain')
    p.save('rejoin_dungeon')
    for i,small in enumerate([cage(False,0),cage(True,0),cauldrons(),barrel_trap()],1):
        small.save('small_traps/trap_'+str(i))
    for i in (1,7): cage(i==7,1).save('traps/trap_'+str(i))
    for i in (3,8,10,11,13,16,17): mine(i).save('traps/trap_'+str(i)+('_top' if i==8 else ''))
    for k in (0,1):
        p=Piece(3,3+k,3)
        p.fill((0,0,0),(2,2+k,2),'dirt')
        p.put(0,1,1,'powered_rail',shape='east_west')
        p.cart(1,1,1,3 if k else 5)
        if k:p.put(1,2,1,'observer',facing='up')
        p.link(1,2+k,1,'up','observer[facing=up]' if k else 'tnt')
        p.save('traps/tnt_minecart_bottom'+('_observer' if k else ''))
    p=Piece(3,3,3)
    p.fill((0,0,0),(2,2,2),'dirt')
    p.fill((0,1,0),(2,1,2),'lava')
    p.link(1,2,1,'up','tnt')
    p.save('traps/trap_8_bottom')
    for i,material,n in [(2,'gravel',1),(4,'sand',3),(5,'gravel',3),(14,'red_sand',3),(9,'sand',9)]:
        p=Piece(n,2,n)
        p.fill((0,0,0),(n-1,0,n-1),material)
        p.link(n//2,0,n//2,'down',material,'traps/trap_'+str(i if i in (2,9) else 4)+'_bottom')
        if i==9:
            p.link(n//2,0,n//2,'down','observer[facing=up]','traps/trap_9_bottom')
        p.put(n//2,1,n//2,'diamond_ore' if i==9 else 'stone_pressure_plate')
        p.save('traps/trap_'+str(i)+'_top')
    for i,n in [(2,3),(4,5),(9,11),(15,5)]:
        shaft(n,32,'tnt',i in (4,9)).save('traps/trap_'+str(i)+'_bottom')
    p=Piece(7,4,7)
    p.fill((0,0,0),(6,0,6),'mossy_stone_bricks')
    for x,z in product([0,6],repeat=2): p.fill((x,1,z),(x,3,z),'mossy_cobblestone')
    p.link(3,0,3,'down','stone','traps/trap_6_bottom')
    p.put(3,1,3,'trapped_chest',dict(id=MC+'trapped_chest',LootTable=MC+'chests/simple_dungeon'))
    p.save('traps/trap_6_top')
    p=Piece(5,32,5)
    p.fill((0,0,0),(4,31,4),'mossy_cobblestone')
    p.fill((1,1,1),(3,31,3),'air')
    p.put(2,1,2,'slime_block')
    p.link(2,31,2,'up','tnt')
    p.save('traps/trap_6_bottom')
    p=Piece(7,4,7)
    p.fill((0,0,0),(6,0,6),'obsidian')
    for x in range(1,6):
        p.put(x,1,5,'diamond_ore')
        p.put(x,1,3,'stone_pressure_plate')
        for z in (2,4):
            p.put(x,1,z,'dispenser',dict(id=MC+'dispenser', Items=[dict(id=MC+'tnt',Slot=Byte(0),Count=Byte(1))]),facing='up')
    p.save('traps/trap_12')
    p=Piece(7,3,7)
    p.fill((0,0,0),(6,0,6),'deepslate_tiles')
    p.link(3,0,3,'down','gravel','traps/trap_15_bottom')
    p.put(3,1,3,'stone_pressure_plate')
    p.put(3,1,4,'chest',dict(id=MC+'chest',LootTable=MC+'chests/abandoned_mineshaft'))
    p.save('traps/trap_15_top')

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
    traps()
    village()
    for pool in (ROOT/'worldgen/template_pool').rglob('*.json'):
        for entry in json.loads(pool.read_text())['elements']:
            key=entry['element'].get('location')
            if key: assert (ROOT/'structure'/(key.split(':')[1]+'.nbt')).exists(),key
    print('All pools resolved.')
