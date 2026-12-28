"""Compare gameplay defaults, commands and worldgen registrations to the audited upstream binary.
Usage: python3 tools/check_reference.py /path/to/serversidehorror-1.20.1-fabric-5.4.jar
"""
import hashlib, json, re, subprocess, sys, zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1] / 'src/main'
java = root / 'java/com/mars/serversidehorror'
jar = Path(sys.argv[1])
digest = '1ff6aa11ecbcd4426f89d7e874b7f51d540e379f62c57d0ac422256434670f49480eb3e26ed86c144631878112b927dbe7e0af3fb43dc6751164d139df01d405'
assert hashlib.sha512(jar.read_bytes()).hexdigest()==digest, 'Expected Modrinth file ImvtSIzV'

def dis(classname):
    return subprocess.check_output(['javap','-p','-c','-classpath',str(jar),'com.mars.serversidehorror.'+classname],text=True)

cfg=(java/'ServersideHorrorConfig.java').read_text()
fields=re.findall(r'public static (?:int|boolean|List<String>) (\w+) = ',cfg)
code=dis('ServersideHorrorConfig')
assert set(fields)==set(re.findall(r'putstatic .*// Field (\w+):',code))
for name,default in re.findall(r'public static (?:int|boolean) (\w+) = (\w+);',cfg):
    prev=code.split('// Field '+name+':')[0].splitlines()[-2]
    n=int(re.search(r'(?:iconst_|push\s+|int )(\d+)',prev)[1])
    assert str(n)=={'true':'1','false':'0'}.get(default,default),name

cmds=set(re.findall(r'literal\("(\w+)"\)',(java/'CommandRegistry.java').read_text()))
instructions=dis('CommandRegistry')
assert len(cmds)==18
assert all('// String '+cmd+'\n' in instructions for cmd in cmds)
with zipfile.ZipFile(jar) as f:
    for name in f.namelist():
        if name.startswith('data/') and name.endswith('.json'):
            assert json.loads(f.read(name))==json.loads((root/'resources'/name).read_text()),name
    print('All',len(fields),'config field names, 46 scalar defaults, 18 command names and worldgen JSON agree.')
    print('No equivalence claim for visuals, NBT layouts, Java control flow or gameplay.')
