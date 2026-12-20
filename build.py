"""Build the Fabric mod offline against the installed, unobfuscated 26.4 client."""
from BossEnv import *
import struct
from PIL import Image
from art.src import dragon_colors, flight_storage
name='jixue-boss-1.0.0+26.4'
jar=root/(name+'.jar')
def compile_java(src,dest,extra=()):
    dest.mkdir(exist_ok=True,parents=True)
    paths=classpath()+deps()+list(extra)
    opts=['-proc:none','--release','25','-encoding','UTF-8','-g:lines,source','-cp',cp(paths),'-d',str(dest)]
    run=subprocess.run([binary('javac'),'-J-Duser.language=en',*opts,*map(str,sorted(src.rglob('*.java')))],stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
    if run.stdout:print(run.stdout.decode('utf8','replace'))
    if run.returncode:raise SystemExit(run.returncode)
def stamp(z,path,data):
    z.writestr(path,json.dumps(data, ensure_ascii=False, separators=(",", ":")))
def pixel(z,key,rows):
    import io
    im=Image.new('RGBA',(16,16))
    pal={'k':'192538','g':'a2642f','y':'efb64d','w':'fff2ad','d':'10526a','b':'147e92','t':'21c8be','l':'7afdec','s':'f6ffff'}
    for y,row in enumerate(rows):
        assert len(row)==16,row
        for x,c in enumerate(row):
            if c!='.':im.putpixel((x,y),tuple(bytes.fromhex(pal[c]+'ff')))
    buf=io.BytesIO()
    im.save(buf,format='PNG')
    z.writestr('assets/jixue/textures/item/'+key+'.png',buf.getvalue())
    stamp(z,'assets/jixue/items/'+key+'.json',dict(model={'type':'minecraft:model','model':'jixue:item/'+key}))
    stamp(z,'assets/jixue/models/item/'+key+'.json',{'parent':'minecraft:item/generated','textures':{'layer0':'jixue:item/'+key}})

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
}

def pack(src):
    dragon_colors.export()
    flight = (root / 'art/work/flight.bin').read_bytes()
    packed = flight_storage.flight(flight)
    part_count, = struct.unpack_from('>i', flight)
    with zipfile.ZipFile(jar, 'w', zipfile.ZIP_DEFLATED, compresslevel=8) as z:
        for sub in (src, root / 'resources'):
            for f in sorted(sub.rglob('*')):
                if f.is_file():
                    z.write(f, f.relative_to(sub).as_posix())
        for style in dragon_colors.TITLES:
            z.write(dragon_colors.OUTPUT / (style + '.png'), f'assets/jixue/textures/item/dragon_{style}.png')
        dragon_colors.write_models(z, part_count)
        z.writestr('assets/jixue/crest.png', dragon_colors.encode(dragon_colors.icon('jade')))
        z.writestr('dev/jixue/flight.bin', packed)
        pixel(z,'seal',[
            '.......kk.......','....k.kyyk.k....','...kwkywwykwk...','..kyyygllgyyyk..',
            '..kygtlssltgyk..','.kygtlstttltgyk.','.kwtlstbbbtltwk.','kywtltbywgbttwyk',
            'kgwttdbgygdttwgk','.kgttbbdddbtbgk.','.kygbttbbttbgyk.','..kgydttttdygk..',
            '..kgggywwygggk..','...kgkyygkgkk...','....k.kggk.k....','.......kk.......'])
        pixel(z,'heart',[
            '................','......kkkk......','....kkllltkk..k.','...kllssslttkkyk',
            '..klssttllttbywk','..klstttttbywgbk','.kltttttbywgbbbk','.kltttbywgbbbbdk',
            '.kttbywgbbbbbddk','.kbywgttbbbbdddk','.kygblttbbbdddkk','kykdbttbbddddkk.',
            'kg.kdddddddkkk..','.k..kkdddkkk....','......kkkk......','................'])
        stamp(z,'data/jixue/recipe/seal.json',{'type':'minecraft:crafting_shaped','pattern':['ASA','GEG','ASA'],
        'key':{'A':'minecraft:amethyst_shard','S':'minecraft:snow_block','G':'minecraft:gold_ingot','E':'minecraft:ender_eye'},'result':{'id':'jixue:seal'}})
        for lang,values in [('zh_cn',['霁雪 · 白龙','霁雪 · 旧存档占位','唤龙玉','霁雪龙珠','霁雪 · 龙身分节']),('en_us',['Jixue, the White Dragon','Jixue · Legacy placeholder','Jade of Awakening','Pearl of Jixue','Jixue Dragon Part'])]:
            text = dict(zip(['entity.jixue.white_dragon','entity.jixue.maiden','item.jixue.seal',
                             'item.jixue.heart','entity.jixue.dragon_part'],values,strict=True))
            text.update({'subtitles.jixue.dragon.' + key: names[0 if lang == 'zh_cn' else 1]
                         for key, names in VOICE_CAPTIONS.items()})
            stamp(z,'assets/jixue/lang/'+lang+'.json',text)
    with zipfile.ZipFile(jar) as z:
        assert not z.testzip() and len(z.namelist())==len(set(z.namelist()))
    print(jar.name,jar.stat().st_size,'bytes')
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

