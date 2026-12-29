"""Build the Fabric mod offline against the installed, unobfuscated 26.4 client."""
from BossEnv import *
import struct
from art.src import content_pack, dragon_colors, flight_storage, sentinel
name='jixue-boss-'+json.loads((root/'resources/fabric.mod.json').read_text('utf8'))['version']
jar=root/(name+'.jar')
def compile_java(src,dest,extra=()):
    dest.mkdir(exist_ok=True,parents=True)
    paths=classpath()+deps()+list(extra)
    opts=['-proc:none','--release','25','-encoding','UTF-8','-g:lines,source','-cp',cp(paths),'-d',str(dest)]
    files = src.rglob('*.java') if isinstance(src, Path) else src
    run=subprocess.run([binary('javac'),'-J-Duser.language=en',*opts,*map(str,sorted(files))],stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
    if run.stdout:print(run.stdout.decode('utf8','replace'))
    if run.returncode:raise SystemExit(run.returncode)
def stamp(z,path,data):
    z.writestr(path,json.dumps(data, ensure_ascii=False, separators=(",", ":")))

VOICE_CAPTIONS = {
    'aloft': ('霁雪长吟', 'Jixue sings overhead'),
    'challenge': ('霁雪怒啸', 'Jixue roars'),
    'inhale': ('霁雪吸气', 'Jixue inhales'),
    'fang': ('霁雪扑咬', 'Jixue lunges'),
    'return': ('霁雪回扑', 'Jixue doubles back'),
    'exposed': ('霁雪显露逆鳞', 'Jixue exposes her weak spot'),
    'hurt': ('霁雪受伤', 'Jixue hurts'),
    'shatter': ('霁雪失衡', 'Jixue staggers'),
    'tempest': ('霁雪唤起天劫', 'Jixue calls the storm'),
    'slam': ('霁雪撼地', 'Jixue slams the ground'),
    'death': ('霁雪哀鸣', 'Jixue falls'),
    'body_fall': ('龙躯砸入积雪', 'The dragon crashes into snow'),
    'strain': ('龙筋绷紧', 'Dragon sinew strains'),
    'unbind': ('龙筋脱出，龙吟渐远', 'Sinew snaps free with a fading roar'),
}

def write_models(z):
    dragon_colors.export()
    with (root / 'art/work/flight.bin').open('rb') as flight:
        part_count, = struct.unpack('>i', flight.read(4))
    for style in dragon_colors.TITLES:
        for suffix in dragon_colors.MAP_SUFFIXES:
            z.write(dragon_colors.OUTPUT / f'{style}{suffix}.png', f'assets/jixue/textures/item/dragon_{style}{suffix}.png')
    dragon_colors.write_models(z, part_count)
    z.writestr('assets/jixue/crest.png', dragon_colors.encode(dragon_colors.icon('jade')))
def write_motion(z):
    z.writestr('dev/jixue/flight.bin', flight_storage.flight((root/'art/work/flight.bin').read_bytes()))

def write_assets(z):
    z.writestr('dev/jixue/sentinel.bin', sentinel.bake())
    write_tree(z, root / 'resources')
    content_pack.write_all(z, VOICE_CAPTIONS)

def write_tree(z, folder):
    for f in sorted(folder.rglob('*')):
        if f.is_file():
            z.write(f, f.relative_to(folder).as_posix())

def pack(src, target=jar):
    with zipfile.ZipFile(target, 'w', zipfile.ZIP_DEFLATED, compresslevel=8) as z:
        write_tree(z, src)
        write_models(z)
        write_motion(z)
        write_assets(z)
    with zipfile.ZipFile(target) as z:
        if z.testzip() or len(z.namelist()) != len(set(z.namelist())):
            raise ValueError("Invalid or duplicate entry in mod JAR")
    print(target.name,target.stat().st_size,'bytes')
if __name__=='__main__':
    import tempfile
    with tempfile.TemporaryDirectory(dir=out, prefix='class-') as temp:
        target = Path(temp)
        compile_java(root / 'src', target)
        pack(target)
    if 'test' in sys.argv:
        tests=out/'tests'
        compile_java(root/'test',tests,[jar])
        result=subprocess.run([binary('java'),'-ea','-cp',cp([jar,tests]+classpath()+deps()),'dev.jixue.SelfTest'],stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
        print(result.stdout.decode('utf8','replace'))
        raise SystemExit(result.returncode)

