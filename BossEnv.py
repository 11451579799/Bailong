"""Offline build helpers for a local 26.4 Fabric installation. No launcher profile secrets."""
import os,sys,zipfile,shutil,subprocess,json,pathlib,zlib
from pathlib import Path
root=Path(__file__).resolve().parent
out=root/'build'
out.mkdir(exist_ok=True)
os.chdir(root)
home=Path(os.getenv('MC_HOME',r'D:\minecraft\.minecraft'))
version=os.getenv('MC_VERSION_DIR','26.4-Fabric_0.20.1')
ver=home/'versions'/version
jdk=Path(os.getenv('JIXUE_JDK',r'C:\Program Files\Java\jdk-25.0.5.1'))/'bin'
def binary(name):
    return str(jdk/(name+('.exe' if os.name=='nt' else '')))
spec=json.loads((ver/(version+'.json')).read_text(encoding='utf-8'))
def library(d):
    if 'artifact' in d.get('downloads',{}):return home/'libraries'/d['downloads']['artifact']['path']
    g,n,v=d['name'].split(':')[:3]
    return home/'libraries'/g.replace('.','/')/n/v/(n+'-'+v+'.jar')
def classpath():
    arr=[ver/(version+'.jar')]
    for mod in spec['libraries']:
        jar=library(mod)
        if ':natives-' in mod['name'] and not mod['name'].endswith('natives-windows'):continue
        if jar.is_file() and 'osx-' not in mod['name']:arr.append(jar)
    return list(dict.fromkeys(arr))
def cp(paths):return os.pathsep.join(map(str,paths))
def fab():
    return next((ver/'mods').glob('fabric-api-*.jar'))
def deps():
    jars=[]
    with zipfile.ZipFile(fab()) as z:
        for f in json.loads(z.read('fabric.mod.json'))['jars']:
            jar=out/'deps'/Path(f['file']).name
            jar.parent.mkdir(exist_ok=True)
            info=z.getinfo(f['file'])
            if not jar.exists() or jar.stat().st_size!=info.file_size or zlib.crc32(jar.read_bytes())!=info.CRC:
                jar.write_bytes(z.read(f['file']))
            jars.append(jar)
    return jars
if __name__=='__main__':
    dest=out/'javap'
    dest.mkdir(exist_ok=True)
    paths=classpath()+deps()
    names=[]
    for jar in [paths[0]]+deps():
        with zipfile.ZipFile(jar) as z:
            names.extend(c[:-6].replace('/', '.') for c in z.namelist() if c.endswith('.class'))
    (out/'all.txt').write_text('\n'.join(names))
    flags=['-p','-c'] if '-c' in sys.argv else ['-protected']
    req=[]
    for k in sys.argv[1:]:
        if k.startswith('-'):continue
        found=[n for n in names if n.endswith('.'+k) or n==k]
        if not found:print('missing',k)
        req+=found
    if req:
        p=subprocess.run([binary('javap'),'-cp',cp(paths),*flags,*req],stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
        for t in p.stdout.decode('utf-8','replace').split('Compiled from ')[1:]:
            import re
            m=re.search(r'(?:class|interface|enum|record)\s+([\w.$]+)',t)
            if m:
                name=m[1].split('.')[-1]
                (dest/(name+('.code' if '-c' in sys.argv else '.txt'))).write_text(t,encoding='utf8')
        print('inspected',len(req),p.returncode)
    print('mc',paths[0],len(paths),[j.name for j in paths if 'fabric-loader' in j.name])
