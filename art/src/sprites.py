"""Bake the altar meshes, hand-painted icons and grove blocks."""
import io
import json
from PIL import Image

PAL = {
    'o': '663b28',  # shaded brass
    'a': '425977',  # blue steel
    'u': '647e96',  # stone bevel
    'i': '719fc2',  # shadowed ice
    'h': 'b6dbed',  # silver
    'r': '9d2836',  # lacquering
    'c': 'ed5541',  # vermilion
    'k': '141d2e',  # deep obsidian ink
    'n': '26354d',  # slate shadow
    'g': 'a2642f',  # antique bronze
    'y': 'efb64d',  # celestial gold
    'w': 'fff2ad',  # pale gold glint
    'd': '10526a',  # glacial deep teal
    'b': '147e92',  # frost azure
    't': '21c8be',  # jade cyan
    'l': '7afdec',  # luminous mint
    's': 'f6ffff',  # pure snow white
    'v': '6542a8',  # storm violet
    'p': 'b88cff',  # luminous lilac
    'A': '394a56', 'B': '485c65', 'C': '657981', 'D': '839699',
    'E': 'b4c6c2', 'F': 'dde5d8', 'G': '8c6942', 'H': 'c19b5c', 'I': 'ead293',
    'J': '306463', 'K': '48978a', 'L': '9cd5bd', 'M': '2a3541',
    'm': '3c2564',  # deep dusk purple
    '0': '131216', '1': '242328', '2': '343338', '3': '454449', '4': '5b5a60',  # vinyl
}


def _stamp(z, path, data):
    z.writestr(path, json.dumps(data, ensure_ascii=False, separators=(",", ":")))


def _png_from_rows(rows):
    h, w = len(rows), len(rows[0])
    im = Image.new('RGBA', (w, h))
    for y, row in enumerate(rows):
        assert len(row) == w, (y, len(row), w)
        for x, c in enumerate(row):
            if c != '.':
                im.putpixel((x, y), tuple(bytes.fromhex(PAL[c] + 'ff')))
    buf = io.BytesIO()
    im.save(buf, format='PNG')
    return buf.getvalue()


def _item_pixel(z, key, rows, handheld=False):
    z.writestr(f'assets/jixue/textures/item/{key}.png', _png_from_rows(rows))
    model = {'type': 'minecraft:model', 'model': f'jixue:item/{key}'}
    if key == 'cloud_cleaver':
        model = {'type': 'minecraft:condition', 'property': 'minecraft:component',
                 'predicate': 'minecraft:custom_data', 'value': '{whip:1b}',
                 'on_false': model, 'on_true': {'type': 'minecraft:model', 'model': 'jixue:item/spine_whip'}}
    if key != 'spine_whip':
        _stamp(z, f'assets/jixue/items/{key}.json', {'model': model})
    parent = 'minecraft:item/handheld' if handheld else 'minecraft:item/generated'
    _stamp(z, f'assets/jixue/models/item/{key}.json',
           {'parent': parent, 'textures': {'layer0': f'jixue:item/{key}'}})


# Pixel coordinates match the selection and collision shapes in ModBlocks.
def _piece(x, y, z, width, height, side_uv=None, *, top=False, bottom=False):
    uv = side_uv or [x, 16-y-height, x+width, 16-y]
    faces = {face: {'texture': '#side', 'uv': uv} for face in ('north', 'south', 'west', 'east')}
    if top:
        faces['up'] = {'texture': '#top', 'uv': [0, 0, 16, 16] if top == 'full'
                       else [x, z, x+width, z+width]}
    if bottom:
        faces['down'] = {'texture': '#bottom', 'uv': [x, z, x+width, z+width]}
        if y == 0:
            faces['down']['cullface'] = 'down'
    return {'from': [x, y, z], 'to': [x+width, y+height, z+width], 'faces': faces}


MODELS = {
    'frost_altar': [
        _piece(0, 0, 0, 16, 3, top=True, bottom=True),
        _piece(2, 3, 2, 12, 7, [2, 4, 14, 12]),
        _piece(0, 10, 0, 16, 3, [0, 0, 16, 3], top=True, bottom=True),
        *(_piece(x, 13, z, 3, 3, [0, 0, 3, 3], top=True) for x in (0, 13) for z in (0, 13)),
    ],
    'storm_pylon': [
        _piece(1, 0, 1, 14, 3, top=True, bottom=True),
        _piece(4, 3, 4, 8, 10),
        _piece(3, 13, 3, 10, 2, top=True, bottom=True),
        _piece(5, 15, 5, 6, 1, top=True),
    ],
    'dragon_trophy': [
        _piece(1, 0, 1, 14, 2, top=True, bottom=True),
        _piece(3, 2, 3, 10, 2, top=True),
        _piece(5, 4, 5, 6, 5, [5, 5, 11, 11]),
        _piece(2, 9, 2, 12, 2, [2, 0, 14, 2], top='full', bottom=True),
    ],
}


def _block_assets(z, name, top, side, glow=None):
    base = f'jixue:block/{name}'
    variants = {}
    for lit in (False, True) if glow else (False,):
        suffix = '_lit' if lit else ''
        textures = {}
        for face, rows in (('top', top), ('side', side)):
            key = f'{name}_{face}{suffix}'
            z.writestr(f'assets/jixue/textures/block/{key}.png', _png_from_rows(_lit(rows, glow) if lit else rows))
            textures[face] = f'jixue:block/{key}'
        textures.update(particle=textures['side'], bottom=base+'_top')
        model = {'textures': textures}
        if lit:
            model['parent'] = base
        else:
            model.update(parent='minecraft:block/block', elements=MODELS[name])
        _stamp(z, f'assets/jixue/models/block/{name}{suffix}.json', model)
        variants['lit=' + str(lit).lower() if glow else ''] = {'model': base+suffix}
    _stamp(z, f'assets/jixue/blockstates/{name}.json', {'variants': variants})
    _stamp(z, f'assets/jixue/items/{name}.json', {'model': {'type': 'minecraft:model', 'model': base}})
def _mirror(*rows):
    return [row + row[::-1] for row in rows]


ITEM_SPRITES = {
    'music_disc_frost_thunder': (False, [
        '................', '................', '................', '.....000000.....',
        '...0033222200...', '..034322222210..', '.03322ilht21110.', '.02221t00b12220.',
        '.02221b00t12220.', '.01112tlii22330.', '..011222223430..', '...0011222200...',
        '.....000000.....', '................', '................', '................',
    ]),
    'music_disc_frost_thunder_hifi': (False, [
        '................', '.....kkkkkk.....', '...kknaaaankk...', '..knuukkkknnnk..',
        '..kunknnnnknnk..', '.knuknbtlwknknk.', '.kaknbltwytknnk.', '.kaknltkkbbknnk.',
        '.knnkbbkktlnkak.', '.knnktywtlbnkak.', '.knknkwltbnkunk.', '..knnknnnnknuk..',
        '..knnnkkkkuunk..', '...kknaaaankk...', '.....kkkkkk.....', '................',
    ]),
    'dragon_sinew': (False, [
        '................', '.......kkkkk....', '.....kkwwyygk...', '....kwygkkkygk..',
        '...kwgkkwwwgyk..', '..kwgkwykkgygk..', '..kykwgk..kygk..', '..kgwyk..kwgk...',
        '...klltkkygkk...', '...kstbgygkgyk..', '..kybkoygkkkwk..', '.kwkgygkk.kygk..',
        '.kykkk..kkwgk...', '..kgwwwwygkk....', '...kkkkkkk......', '................',
    ]),
    'seal': (False, [
        '......kkkk......', '.....kgwwyk.....', '....kgykkygk....', '...kkkgywgkkk...',
        '..kglssttllbgk..', '.kylstbbbbbtbyk.', '.kwtlbk..kbtbgk.', '.kytlbk..kbtbdk.',
        '..kbbtkkkkbbdk..', '...kdtltttbdk...', '....kgdbbdgk....', '.....kgyygk.....',
        '......kgwk......', '.....krcork.....', '.....kcorkk.....', '.....krk.k......',
    ]),
    'heart': (False, [
        '................', '......kkkk......', '....kkllltkk....', '...klssllttbk...',
        '..klssttbbbbdk..', '..klstbbblltdk..', '.klsttbblstbdnk.', '.kltbbblstbbdnk.',
        '.ktbbblltblddnk.', '.kbbbbttblsldnk.', '..kbbbbbbdldak..', '..kdbbddddaank..',
        '...kdddaaaank...', '....kknnnnkk....', '......kkkk......', '................',
    ]),
    'astrolabe': (False, [
        '.......kk.......', '.....kkwykk.....', '...kgykwykggk...', '..kwg.krrk.gyk..',
        '..kg.kgrrgk.gk..', '.ky.kdgccgdk.yk.', '.kkkgbkwwkbgkkk.', 'kyyyggwsswgggygk',
        'kgggggwsswgggggk', '.kkkgbkwwkbgkkk.', '.kg.kdgllgdk.gk.', '..kg.kgttgk.gk..',
        '..kyg.kbbk.gyk..', '...kggkgykggk...', '.....kkgykk.....', '.......kk.......',
    ]),
    'eclipse_edict': (False, [
        '..kkkkkkkkkkkk..', '.kgywwyyyyyygk..', '..kkgmmmmvgkk...', '...kypvppmyk....',
        '...kgvppvvgk....', '...kympwwmyk....', '...kgpwwpmgk....', '...kymwwwwyk....',
        '...kgmvpwmgk....', '...kyvpwmmgk....', '...kympmvmgk....', '...kgvmccmgk....',
        '..kkgyyrrygkk...', '.kywwyyyyyyggk..', '..kkkkkcckkkk...', '......krk.......',
    ]),
    'frost_scale': (False, [
        '.......kk.......', '.....kksskk.....', '...kkshllhskk...', '..kshltbbtlhsk..',
        '.kshlbbddbbthsk.', '.khlbdissidbthk.', '.klbdhsllshdbtk.', '.kbdislbltlsidk.',
        '..khlbtditblhk..', '..kltbdhihbtlk..', '...kbdililidk...', '...kdbhlilbdk...',
        '....kdbhihdk....', '.....kdtldk.....', '......khhk......', '.......kk.......',
    ]),
    'thunder_horn': (False, [
        '..............kk', '............kkwk', '..........kkwwyk', '.........kwwyygk',
        '...kk.kkkwyyggk.', '...kwkwyyyggok..', '...kywwygggok...', '....kyggoyyk....',
        '...kwyoyyggk....', '...kyyggook.....', '..kgywgygok.....', '..kyyyggok......',
        '.kgbllbyk.......', '.kygbtdgk.......', '.kgyygok........', '..kkkkk.........',
    ]),
    'cloud_cleaver': (True, [
        '..............kk', '.............ksk', '............kslk', '...........kslhk',
        '..........kslhbk', '.........kslhbk.', '........kslhbk..', '.......kslhbk...',
        '..kk..ksihbdk...', '..kwkksihbdk....', '..kgywihbdk.....', '...kgltgykk.....',
        '..kbtgyyggk.....', '.kltk.kkkkk.....', 'kybk............', 'kkk.............',
    ]),
    'spine_whip': (True, [
        '...........k..ks', '...........kkslk', '....kkk.....kyk.', '...kywkkkk.kpk..',
        '..klslkpvkkshk..', '..kbtkkkgyybk...', '...kygk.kkk.....', '....kshk........',
        '...kkpvk........', '..kwkyyk........', '..kgywkk........', '...kltgyk.......',
        '..kvgykygk......', '.kpk..kkk.......', 'kyk.............', 'kk..............',
    ]),
    'frost_smithing_template': (False, _mirror(
        '....kkkk', '..kkhuui', '.khsaang', '.kuakgyw', '.kakytlk', '.knkgtkk', '.knngkks', '.kakknsl',
        '.khkkslt', '.kuanslt', '.kaakgtt', '.knnkkgy', '.kannakk', '.kkuihaa', '..kkknnn', '.....kkk')),
    'parry_jade': (False, _mirror(
        '.......k', '......ky', '.....kyo', '....kgyw', '...kylss', '..kglttb', '..kltbdk', '..kstbk.',
        '..khtdk.', '..kithdk', '...kbtbl', '....kdtt', '.....kyg', '......kr', '......kc', '......kr')),
    'gale_plume': (False, [
        '..............ks', '............kllk', '..........ktslhk', '.........klslhk.', '.......ktsllihk.',
        '......kssllidk..', '.....kslklihkk..', '....khlklihbk...', '...kiskliik.....', '...khllikbk.....',
        '...kllikbk......', '..kgygdk........', '..kywkk.........', '.kgyk...........', '.kyk............', 'kk..............',
    ]),
    'thunder_seal': (False, [
        '.......kk.......','.....kkyykk.....','...kkywppwykk...','..kywpmvsvmwyk..',
        '.kgyvmvssvmvygk.','.kvpvvlsvvmmpvk.','.kpvvlsskkmmvpk.','.kvklsswwwwkkvk.',
        '.kmkwwwwsslkmvk.','..kvmmkkssvmpk..','..kyvmvslvmvyk..','...kgvslvmvyk...',
        '....kysvmvyk....','.....kgyygk.....','......kyyk......','.......kk.......',
    ]),
    'sky_pearl': (False, [
        '........kk......', '....kk.kpk.kk...', '...kpk.kwk.kpk..', '..kvkkkklkkkvk..',
        '..kmkllssllkmk..', '.kvklpppppvkkvk.', '.kmkpvvvywmkkmk.', 'kgkkpvvwwvmvkkgk',
        'kykkpvwwwyvmkkyk', '.kmkpvmwwvmkkmk.', '.kvkvvywvvmmkvk.', '..kmkvwvvmmkmk..',
        '..kvkkkmmkkkvk..', '...kpgkyykgpk...', '....kkkwwkkk....', '.......kk.......',
    ]),
    'mirror_aegis': (False, [
        '.....kkkkkk.....', '...kkyywwyykk...', '..kyggkttkggyk..', '.kwgkllsslldkgk.',
        '.kyklslhhiabkyk.', 'kgklslhhiabbtkgk', 'kykllhhiaabbbkyk', 'kwkshhiabbbdtkwk',
        'kyklhiabbbdtlkyk', 'kgktiabbbdtllkgk', '.kykbbbdtllhkyk.', '.kggktdlllhkggk.',
        '..kyggkttkggyk..', '...kkggwwggkk...', '.....kkggkk.....', '.......kk.......',
    ]),
}


def _tile(*quadrant):
    return _mirror(*quadrant, *reversed(quadrant))


def _lit(rows, glow):
    # Illuminate only the inlay, leaving the carved stone border intact.
    colors = str.maketrans('dbtlgoy', glow + 'ygy')
    return [row.translate(colors) for row in rows]


# Recessed jade seal, split thunderbolt and eight-pointed star. Quiet stone around each glyph.
ALTAR_TOP = _tile(
    'IHGDDDDD', 'HGDFFFFF', 'GDEEEGGH', 'DFEEGAAH',
    'DFEGAAJJ', 'DFGAABJb', 'DFGAJJbt', 'DFHHJbtl',
)
ALTAR_SIDE = _mirror(
    'IHHHHHHH', 'GDEFFFFF', 'GAACDCCC', 'MAAAAAAA',
    'AAGHAAAA', 'AAGBAAAG', 'AAGBAAGJ', 'AAGBAGJb',
    'AAGBAAGJ', 'AAGBAAAG', 'AAGBAAAA', 'AAGHAAAA',
    'MMMMMMMM', 'CCCHHHHH', 'ABBBBBBB', 'MAAAAAAA',
)
PYLON_TOP = _tile(
    'MMMMMMMM', 'MAAAAAAA', 'MABBBBBB', 'MABHHHGI',
    'MABHEEFG', 'MABHEAAJ', 'MABGFAJb', 'MABIGJbt',
)
PYLON_SIDE = _mirror(
    'AAAAAGHI', 'AAAGEFFF', 'AAAHCCCC', 'AAAMAMMM',
    'AAAAHEEG', 'AAAAHEGb', 'AAAAGAGb', 'AAAABAGt',
    'AAAABAGb', 'AAAABAGJ', 'AAAAHDAA', 'AAAAHEDG',
    'AAAAGCCC', 'ACHHHHHH', 'ABCCCCCC', 'AMAAAAAA',
)
TROPHY_TOP = _tile(
    'AGHHHHHI', 'GHAAAAGI', 'HABBBBHG', 'HABGABGA',
    'HABAHAAm', 'HABBAHmv', 'HGHGAmvp', 'IIGAmvpw',
)
TROPHY_SIDE = _mirror(
    'AGHHHHHI', 'AGGAAAGH', 'AAAAAAAA', 'BBBBBBBB',
    'AAAAHGAG', 'AAAAAGHA', 'AAAAAGDA', 'AAAAAGDH',
    'AAAAAGDA', 'AAAAAGHA', 'AAAAAGAG', 'AAAAAAAA',
    'AABGGGGH', 'AACCDEEE', 'AHHHHHHI', 'AMAAAAAA',
)

EFFECT_FROST_MARK = [
    '..................', '........kk........', '.......kllk.......', '......klsslk......',
    '.....klsttslk.....', '....klstlltslk....', '...klstlssltslk...', '..klstlswwsltslk..',
    '.klstlswwwwsltslk.', '.klstlswwwwsltslk.', '..klstlswwsltslk..', '...klstlssltslk...',
    '....klstlltslk....', '.....klsttslk.....', '......klsslk......', '.......kllk.......',
    '........kk........', '..................',
]
EFFECT_STORM_RESONANCE = [
    '..................', '.........kk.......', '........kwwk......', '.......kwyyk......',
    '......kwyyk.......', '.....kwyykk.......', '....kwyywwyk......', '...kwyyyywwyk.....',
    '..kwwyyyyywwyk....', '...kkkyywwyyk.....', '......kwwyyk......', '.....kwyyyk.......',
    '....kwyyyk........', '...kwyykk.........', '..kwwyk...........', '..kykk............',
    '...k..............', '..................',
]


def _grove_blocks(z):
    # Bronze thunder scroll cut into grey-green stone. The upper edge is invaded by moss.
    PAL.update({'1':'343b39', '2':'4a504a', '3':'5a625c', '4':'6a7269', '5':'848980',
                '6':'404e2a', '7':'586d34', '8':'778d40', '9':'919e50'})
    script = [
        '8778655445345788', '7642111111111277', '6421GGGGG1GG1246', '341G12322231G133',
        '431G21KKK124G143', '341G3111J132G142', '341121KJKJ121144', '231G13K1K1K1G143',
        '331G21J1K1J1G134', '431G2311J132G133', '341G421HKH12G143', '431G3221J132G134',
        '3411G1322321G143', '33211GGG1GGG1234', '3422111111112234', '2213223323232212',
    ]
    seal = _tile('67885543','78721111','6311GGGG','341G1222','341G21JJ','431G1JK1','331G1K1G','341G1J1H')
    fracture = [
        '7688745447654433', '8676655537645534', '6753465336434334', '6534414334345434',
        '3433215532124334', '3343244131445434', '4432334213554323', '3423543324255434',
        '3312233212433243', '4415323341355243', '3415334243135334', '3313241333134434',
        '2341113333111234', '3454544454445544', '3233334233433233', '2122232322212212',
    ]
    for name, side, top in [('jade_seal', script, seal), ('broken_stele', fracture, fracture)]:
        base = 'jixue:block/' + name
        for suffix, rows in [('', side), ('_top', top)]:
            z.writestr('assets/jixue/textures/block/' + name + suffix + '.png', _png_from_rows(rows))
        model = {'parent': 'minecraft:block/cube_column', 'textures': {'end': base+'_top', 'side': base}}
        if name == 'broken_stele':
            elements = []
            for y, width, height in [(0,16,6), (6,12,3), (9,9,3), (12,5,3)]:
                faces = {f: {'texture':'#end' if f in ('up','down') else '#side'}
                         for f in ('up','down','east','west','north','south')}
                elements.append({'from':[0,y,0], 'to':[width,y+height,16], 'faces':faces})
            model.update(parent='minecraft:block/block', elements=elements)
            model['textures']['particle'] = base
        _stamp(z, 'assets/jixue/models/block/' + name + '.json', model)
        states = {'': {'model': base}}
        if name == 'jade_seal':
            states = {'lit=false': {'model':base}, 'lit=true': {'model':base+'_lit'}}
            for suffix, rows in [('_lit', side), ('_top_lit', top)]:
                ice = [row.translate(str.maketrans('JKH', 'tls')) for row in rows]
                z.writestr('assets/jixue/textures/block/'+name+suffix+'.png', _png_from_rows(ice))
            # Ice grows out of the seams. Leave the entire walking surface and collision box intact.
            faces = {d: {'texture':'#ice', 'uv':[1, 2, 5, 10]} for d in ('north','south','west','east','up')}
            elements = [{'from':[0,0,0], 'to':[16,16,16], 'faces':{
                d: {'texture':'#end' if d in ('up','down') else '#side', 'cullface':d}
                for d in ('up','down','north','south','west','east')}}]
            for x, z0, w, h, angle in [(1,11,2,4,-22.5),(3,12,1,2,0),(12,2,2,3,22.5),(14,1,1,2,0)]:
                elements.append({'from':[x,15.5,z0], 'to':[x+w,16+h,z0+w], 'faces':faces,
                                 'rotation':{'origin':[x,16,z0], 'axis':'z', 'angle':angle}})
            _stamp(z, 'assets/jixue/models/block/jade_seal_lit.json', {
                'parent':'minecraft:block/block', 'elements':elements,
                'textures':{'particle':base, 'side':base+'_lit', 'end':base+'_top_lit',
                            'ice':'minecraft:block/blue_ice'}})
        _stamp(z, 'assets/jixue/blockstates/' + name + '.json', {'variants':states})


def write_sprites(z):
    _grove_blocks(z)
    for key, (handheld, rows) in ITEM_SPRITES.items():
        _item_pixel(z, key, rows, handheld=handheld)

    _stamp(z, 'assets/jixue/blockstates/wind_eye.json', {'variants': {'': {'model': 'jixue:block/wind_eye'}}})
    _stamp(z, 'assets/jixue/models/block/wind_eye.json', {
        'parent': 'minecraft:block/cube_all', 'textures': {'all': 'jixue:block/wind_eye'}})
    z.writestr('assets/jixue/textures/block/wind_eye.png', _png_from_rows(_tile(
        'GHABJJKL', 'HGABJLss', 'AABKtslt', 'BBKlslbJ', 'JJtsbJAH', 'JLslJGHs', 'KslbAHsl', 'LstJHslt')))
    _stamp(z, 'assets/jixue/blockstates/rime_bank.json',
           {'variants': {f'age={age}': {'model': f'minecraft:block/brittle_ice_{age}' if age else 'jixue:block/rime_bank'}
                         for age in range(4)}})
    _stamp(z, 'assets/jixue/models/block/rime_bank.json',
           {'parent': 'minecraft:block/cube_all', 'textures': {'all': 'jixue:block/rime_bank'}})
    z.writestr('assets/jixue/textures/block/rime_bank.png', _png_from_rows(_mirror(
        'shhhhhsh', 'hhhiihhh', 'ihiiiihh', 'iiiuhihi', 'uiiuhiui', 'iuiihiui', 'iuiihiii', 'iuuiiiii',
        'uiuiiiii', 'uuiiuuii', 'uuiiuuii', 'auiuuuiu', 'uuiuuuiu', 'uuuuuuiu', 'uauuuuuu', 'aauuuaau')))
    # Block textures and models
    _block_assets(z, 'frost_altar', ALTAR_TOP, ALTAR_SIDE, 'tlss')
    _block_assets(z, 'storm_pylon', PYLON_TOP, PYLON_SIDE, 'vpls')
    _block_assets(z, 'dragon_trophy', TROPHY_TOP, TROPHY_SIDE)
    # Mob effect icons
    z.writestr('assets/jixue/textures/mob_effect/snow_blessing.png', _png_from_rows(_tile(
        '.........', '........t', '...l..t.s', '...st..sl', '....ls.sl', '.....lssl', '..tl..lsl', '...lsl.ts', '.tssllslw')))
    z.writestr('assets/jixue/textures/mob_effect/frost_mark.png', _png_from_rows(EFFECT_FROST_MARK))
    z.writestr('assets/jixue/textures/mob_effect/storm_resonance.png', _png_from_rows(EFFECT_STORM_RESONANCE))
