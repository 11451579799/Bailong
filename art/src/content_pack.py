"""Procedural Eastern frost-lightning pixel art, block models, recipes, advancements, and bilingual lang for Jixue."""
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
    _stamp(z, f'data/jixue/loot_table/blocks/{name}.json', {
        'type': 'minecraft:block', 'pools': [{
            'rolls': 1, 'condition': {'type': 'minecraft:survives_explosion'},
            'entries': [{'type': 'minecraft:item', 'name': f'jixue:{name}'}],
        }],
    })


def _mirror(*rows):
    return [row + row[::-1] for row in rows]


ITEM_SPRITES = {
    'music_disc_frost_thunder': (False, [
        '.....kkkkkk.....', '...knaaaannkk...', '..kaihnkkkkknk..', '.kaianknnnkkknk.',
        '.khaknddddbnkkk.', 'kankdbtlwytdnknk', 'kaknbllwybbdnknk', 'knkndtwkkytdnknk',
        'knkndbykkwldnknk', 'knknbdbywltbnkak', 'kknkndtywtdnkaik', '.kkknnddddnkaih.',
        '.knkkknnnnkahik.', '..knkkkkknaauk..', '...kknnnnaakk...', '.....kkkkkk.....',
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


def _advancement(z, key, parent, icon_id, frame, trigger, announce=True, toast=True, hidden=False):
    obj = {
        'display': {
            'icon': {'id': icon_id},
            'title': {'translate': f'advancements.jixue.{key}.title'},
            'description': {'translate': f'advancements.jixue.{key}.description'},
            'frame': frame,
            'show_toast': toast,
            'announce_to_chat': announce,
            'hidden': hidden,
        },
        'criteria': trigger,
        'requirements': [list(trigger.keys())],
    }
    if parent is None:
        obj['display']['background'] = 'minecraft:gui/advancements/backgrounds/stone'
    else:
        obj['parent'] = f'jixue:{parent}'
    _stamp(z, f'data/jixue/advancement/{key}.json', obj)


RUIN_PAL = {
    '0': '1f2530', '1': '2c3442', '2': '3e4756', '3': '525c6d', '4': '697588',
    'a': '5f625d', 'b': '787a73', 'c': '92938a', 'd': 'adada2', 'e': 'c4c3b6',
    'f': '143235', 'g': '1d4b4a', 'h': '2c6a64', 'i': '438b7f', 'j': '6ab19e',
    'k': '4f321e', 'l': '7d522b', 'm': 'a97538', 'n': 'd4a24d', 'o': 'f0ca72', 'p': 'fff0b3',
    'q': '8c8e83', 'r': 'aba996', 's': 'cac6b0', 't': 'e0dcc5', 'u': 'f0ecd8',
    'v': '2b1514', 'w': '47211d', 'x': '632f27', 'y': '823e31',
    'C': '4d1818', 'D': '6f2321', 'E': '93312c', 'F': 'b5453b',
    'A': 'c87124', 'B': 'eb9b34', 'G': 'ffd066', 'H': 'fff3b8',
    'I': '20a89b', 'J': '58ebd5', 'K': 'c8fff6',
    'L': '25272d', 'M': '3a3d45', 'N': '535760', 'O': '737882',
    'S': 'dce8ee', 'T': 'edf4f7', 'U': 'f9fcfe',
}

RUIN_NAMES = (
    'ruin_stone', 'ruin_ashlar', 'ruin_tile', 'ruin_copper',
    'ruin_gold', 'ruin_ivory', 'ruin_key_fret', 'ruin_timber',
    'ruin_seal', 'ruin_silk', 'ruin_lantern', 'ruin_mask',
    'ruin_slate', 'ruin_snow_stone', 'ruin_iron', 'ruin_stud',
)
RUIN_PICKAXE = tuple(n for n in RUIN_NAMES if n not in ('ruin_timber', 'ruin_silk', 'ruin_snow_stone'))


def _ruin_png(rows):
    assert len(rows) == 16, len(rows)
    im = Image.new('RGBA', (16, 16))
    for y, row in enumerate(rows):
        assert len(row) == 16, (y, len(row))
        for x, c in enumerate(row):
            im.putpixel((x, y), tuple(bytes.fromhex(RUIN_PAL[c] + 'ff')))
    buf = io.BytesIO()
    im.save(buf, format='PNG')
    return buf.getvalue()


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


def _ruin_blocks(z):
    """Native 16x16 pixel-art blocks, models, and blockstates for the 16 architectural ruin blocks."""
    stone = (
        '3444332344433210',
        '3222222233222220',
        '2223322222223220',
        '2222222122222220',
        '2212222222222120',
        '2222222221222220',
        '1222212222222210',
        '0000000000000000',
        '3323444332103443',
        '2222222222203222',
        '2222222222202222',
        '2223222222202212',
        '2222221222202222',
        '2122222222202222',
        '1222222222101221',
        '0000000000000000',
    )
    ashlar = (
        'deeeedddccddeeba',
        'dcccccccddccccba',
        'dccccbcccccccdba',
        'dcccccccccccccba',
        'dcccddccccccbcba',
        'bcccccccccccccba',
        'bbccccccccccbbba',
        'aaaaaaaaaaaaaaaa',
        'cddeebaddeeeddcc',
        'dccccbacccccccdc',
        'dccccbacccbccccc',
        'dccbcbadcccccccc',
        'dccccbadcccccccb',
        'dccccbaccccccccc',
        'bccccbabccccccbb',
        'aaaaaaaaaaaaaaaa',
    )
    tile_side = (
        'fghifghifghifghi',
        'fghjfghjfghjfghj',
        'fghifghifghifghi',
        'fghifghifghifghi',
        'fghjfghjfghjfghj',
        'fghifghifghifghi',
        'fhjjfhjjfhjjfhjj',
        'ffffffffffgfffff',
        'fghifghifghifghi',
        'fghjfghjfghjfghj',
        'fghifghifghifghi',
        'fghifghifghifghi',
        'fghjfghjfghjfghj',
        'fghifghifghifghi',
        'fhjjfhjjfhjjfhjj',
        'ffffffffffffffff',
    )
    tile_top = (
        'ffffffffffffffff',
        'jjjjjjjjjjjjjjjj',
        'iiiiiiiiiiiiiiii',
        'hhhhhhhhhhhhhhhh',
        'gggggggggggggggg',
        'ffffffffffffffff',
        'jjjjjjjjjjjjjjjj',
        'iiiiiiiiiiiiiiii',
        'hhhhhhhhhhhhhhhh',
        'gggggggggggggggg',
        'ffffffffffffffff',
        'jjjjjjjjjjjjjjjj',
        'iiiiiiiiiiiiiiii',
        'hhhhhhhhhhhhhhhh',
        'gggggggggggggggg',
        'ffffffffffffffff',
    )
    copper = (
        'kkkkkkkkkkkkkkkk',
        'kjjjjjjjjjjjjjik',
        'kjopjiiiiiiijpok',
        'kjpmigggggggimpk',
        'kjigghhhhhhhgihk',
        'kjighjiiiiijhihk',
        'kjighihhhhhihihk',
        'kjighihjjjhihihk',
        'kjighihjijhihihk',
        'kjighihhhhhihihk',
        'kjighiiiiiiihihk',
        'kjigghhhhhhhgihk',
        'kjpmigggggggimpk',
        'kjopjhhhhhhhjpok',
        'kiiiiiiihhhhhhhk',
        'kkkkkkkkkkkkkkkk',
    )
    gold = (
        'kkkkkkkkkkkkkkkk',
        'knoooooooooooonk',
        'knpnmlllllllmnpk',
        'knmlnnnnnnnnlmnk',
        'knlnnooooooonlnk',
        'knlnonmmmmmnonlk',
        'knlnomnooonmonlk',
        'knlnomnoponmonlk',
        'knlnomnooonmonlk',
        'knlnommnmnmmonlk',
        'knlnnnnnnnnnnlnk',
        'knlmmmmmmmmmmlnk',
        'knmlmmmmmmmmmmnk',
        'knpnlllllllllnpk',
        'kmmmnnnnnnnnnmmk',
        'kkkkkkkkkkkkkkkk',
    )
    ivory = (
        'tuuuuutttsssrqqq',
        'tssssstsssssrssq',
        'tssssssrsssssssq',
        'tssstssssssssssq',
        'rssssssssssssrrq',
        'qqqqqqqqqqqqqqqq',
        'srssqtuuuutttssr',
        'tsssqtssssssstss',
        'tsssqtsssstsssss',
        'rsssqrssssssssrs',
        'qqqqqqqqqqqqqqqq',
        'uuutttssrrqtuuuu',
        'sssssssrssqtssss',
        'ssstssssssqtssss',
        'ssssssrsssqrssss',
        'qqqqqqqqqqqqqqqq',
    )
    key_fret = (
        'oooooooooooooooo',
        'nnnnnnnnnnnnnnnn',
        'llllllllllllllll',
        'ffffffffffffffff',
        'fnnnnnnffnnnnnnf',
        'fnffffnffnffffnf',
        'fnfnnfnffnfnnfnf',
        'fnfnffnffnfnffnf',
        'fnfnnnnffnfnnnnf',
        'fnfffffffnffffnf',
        'fnnnnnnnffnnnnnf',
        'fhhhhhhffhhhhhhf',
        'gggggggggggggggg',
        'llllllllllllllll',
        'nnnnnnnnnnnnnnnn',
        'kkkkkkkkkkkkkkkk',
    )
    key_fret_top = (
        'kkkkkkkkkkkkkkkk',
        'kooooooooooooook',
        'konnnnnnnnnnnnok',
        'knlhhhhhhhhhhlkn',
        'knlhiiiiiiiiilkn',
        'knlhigggggggilkn',
        'knlhigfhhhhfilkn',
        'knlhigfhhhhfilkn',
        'knlhigfhhhhfilkn',
        'knlhigfhhhhfilkn',
        'knlhigggggggilkn',
        'knlhiiiiiiiiilkn',
        'knlhhhhhhhhhhlkn',
        'konnnnnnnnnnnnok',
        'kmmmmmmmmmmmmmmk',
        'kkkkkkkkkkkkkkkk',
    )
    timber = (
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
        'llllllllllllllll',
        'nmmomnmmomnmmomn',
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
        'nmmomnmmomnmmomn',
        'llllllllllllllll',
        'vxywvxwvyxwvxwvy',
        'vxywvxwvyxwvxwvy',
    )
    timber_top = (
        'vvvvvvvvvvvvvvvv',
        'vwwwwwwwwwwwwwwv',
        'vwxxxxxxxxxxxxwv',
        'vwxyyyyyyyyyyxwv',
        'vwxyxxxxxxxxxxwv',
        'vwxyxwwwwwxxyxwv',
        'vwxyxwxxwxwxyxwv',
        'vwxyxwxvvxwxyxwv',
        'vwxyxwxvvxwxyxwv',
        'vwxyxwxxwxwxyxwv',
        'vwxyxwwwwwxxyxwv',
        'vwxyxxxxxxxxxxwv',
        'vwxyyyyyyyyyyxwv',
        'vwxxxxxxxxxxxxwv',
        'vwwwwwwwwwwwwwwv',
        'vvvvvvvvvvvvvvvv',
    )
    seal = (
        'kooooooooooooook',
        'onnnnnnnnnnnnnno',
        'onlffgIIIIgffln0',
        'onffJJIIIIJJffno',
        'onfgJffKKffJgfno',
        'onIIfJKKKKJfIIno',
        'onIIfKJJJJKfIIno',
        'onIIgKJKKJKgIIno',
        'onIIgKJKKJKgIIno',
        'onIIfKJJJJKfIIno',
        'onIIfJKKKKJfIIno',
        'onfgJffKKffJgfno',
        'onffJJIIIIJJffno',
        'onlffgIIIIgffln0',
        'onmmmmmmmmmmmmno',
        'kllllllllllllllk',
    )
    silk = (
        'oooooooooooooooo',
        'CDEFDCnnnnCDEFDC',
        'CDEFDCnnnnCDEFDC',
        'CDnFDCDEEDCDFnDC',
        'CDnFDCEFFECDnFDC',
        'CDnFDEFooFEDnFDC',
        'CDnFEFopooFEnFDC',
        'CDnFEFopopFEnFDC',
        'CDnFEFopooFEnFDC',
        'CDnFDEFooFEDnFDC',
        'CDnFDCEFFECDnFDC',
        'CDnFDCDEEDCDFnDC',
        'CDEFDCnnnnCDEFDC',
        'CDnFDCmmmmCDnFDC',
        'nnnnnnnnnnnnnnnn',
        'kkkkkkkkkkkkkkkk',
    )
    silk_top = (
        'vvvvvvvvvvvvvvvv',
        'vCCCCCCCCCCCCCCv',
        'vCDDDDDDDDDDDDCv',
        'vCDDEEEEEEEEDDCv',
        'vCDDEFFFFFFEDDCv',
        'vCDDEEEEEEEEDDCv',
        'kllllllllllllllk',
        'onnnnnppppnnnnno',
        'nmmmmmopoommmmmn',
        'kllllllllllllllk',
        'vCDDEEEEEEEEDDCv',
        'vCDDEFFFFFFEDDCv',
        'vCDDEEEEEEEEDDCv',
        'vCDDDDDDDDDDDDCv',
        'vCCCCCCCCCCCCCCv',
        'vvvvvvvvvvvvvvvv',
    )
    lantern = (
        'kkkkkkkkkkkkkkkk',
        'knnnnnnnnnnnnnnk',
        'klAGGBkGGkBGGA1k',
        'klGHHGkHHkGHHGlk',
        'klGHHGkHHkGHHGlk',
        'klAGGBkGGkBGGAlk',
        'kkkkkkkkkkkkkkkk',
        'klBGGHkHHkHGGBlk',
        'klGHHHkHHkHHHHlk',
        'klGHHHkHHkHHHHlk',
        'klBGGHkHHkHGGBlk',
        'kkkkkkkkkkkkkkkk',
        'klAGGBkGGkBGGAlk',
        'klBBBBkBBkBBBBlk',
        'kmmmmmmmmmmmmmmk',
        'kkkkkkkkkkkkkkkk',
    )
    lantern_top = (
        'kkkkkkkkkkkkkkkk',
        'kllllllllllllllk',
        'klmmmmmmmmmmmmlk',
        'klmnnnnnnnnnnmlk',
        'klmnkkkkkkkkmmlk',
        'klmnklloooolkmlk',
        'klmnklonnnnlkmlk',
        'klmnklonpnnlkmlk',
        'klmnklonnnnlkmlk',
        'klmnklommmmlkmlk',
        'klmnklllllllkmlk',
        'klmnnnnnnnnnnmlk',
        'klmmmmmmmmmmmmlk',
        'kllllllllllllllk',
        'kmmmmmmmmmmmmmmk',
        'kkkkkkkkkkkkkkkk',
    )
    mask = (
        'kmmnnnnnnnnnnmmk',
        'mllffffffffffllm',
        'mnffgnnfgnngffnm',
        'mffggngffgnggffm',
        'mfggnnmffmnnggfm',
        'mfgnffkggkffngfm',
        'mfgnfkJggJkfnfgm',
        'mfgnfkjggjkfnfgm',
        'mfgffggnnffgfgfm',
        'mfggngnoongnggfm',
        'mfgnfggmmggfngfm',
        'mfgnfgfkkfgfngfm',
        'mffgnnfggfnnfgfm',
        'mnffgffffffgffnm',
        'mllggggggggggllm',
        'kllllllllllllllk',
    )
    slate = (
        '2333221233321000',
        '2111111122111110',
        '1112211111112110',
        '1111111011111110',
        '0000000000000000',
        '2210233322123320',
        '1110211111111110',
        '1110111211111110',
        '1110111111110110',
        '0000000000000000',
        '3322123332102330',
        '1111111111102110',
        '1121111111101110',
        '1111111011101110',
        '0111111111000110',
        '0000000000000000',
    )
    snow_top = (
        'UUUUUUTTTUUUUTTS',
        'UUUTTTSSSTUUTTTU',
        'UTTSSSSSSTUUTTUU',
        'UUUUUTTTTUUUTTTU',
        'UUUUTTTTTUUTSSST',
        'UUTTTTSSSTTUSSSU',
        'UUTTTUUUUUUUUUTU',
        'UTUUUUUUUUTTTTTU',
        'UUUUUUTTTTTUUUUT',
        'UUUTTTSSSTUUUUUT',
        'UTTUUUTTTTTUUUTU',
        'UUUUUUUUUUUTSSSU',
        'UUTTTTTUUUUSSSTU',
        'UTTSSSTTUUTTTTUU',
        'UUTTTUUUUUUUUUTU',
        'STUUUUUUUUUTTTSS',
    )
    snow_side = (
        'UUUUUTTUUUUUUUTT',
        'UUTTTUUUUUTTTUUU',
        'UTTTUTTTTTUUTTUU',
        'STTSSSSTTTUUUTTS',
        '44STTTSSSSTTSSS4',
        '3222SSTTTSSSST20',
        '222222SSSSTTT220',
        '0000000000000000',
        '3323444332103443',
        '2222222222203222',
        '2222222222202222',
        '2223222222202212',
        '2222221222202222',
        '2122222222202222',
        '1222222222101221',
        '0000000000000000',
    )
    iron = (
        'LLLLLLLLLLLLLLLL',
        'LOOOOOOOOOOOOOML',
        'LOONMMMMMMMMNOGL',
        'LOoMMNNNNNNMMoML',
        'LOMMNOOOOOONMMML',
        'LOMNONLLLLNONMML',
        'LOMNOMNLLNMOMMML',
        'LOMNOMLLLLMONMML',
        'LOMNOMLLLLMONMML',
        'LOMNOMNLLNMOMMML',
        'LOMNONLLLLNONMML',
        'LOMMNOOOOOONMMML',
        'LOoMMNNNNNNMMoML',
        'LONNMMMMMMMMNNGL',
        'LMMMMMMMMMMMMMML',
        'LLLLLLLLLLLLLLLL',
    )
    stud = (
        'kkkkkkkkkkkkkkkk',
        'kmmmmmmmmmmmmmmk',
        'kmomlllnnnllmonk',
        'kmmlnnoooonnlmnk',
        'kmlnnooooooonlnk',
        'kmlnooopppooonlk',
        'kmnnooppppoonnmk',
        'kmnnopppppponnmk',
        'kmnnopppppponnmk',
        'kmnnooppppoonnmk',
        'kmlnooopppooonlk',
        'kmlnnooooooonlnk',
        'kmmlnnoooonnlmnk',
        'kmomlllnnnllmonk',
        'kllllllllllllllk',
        'kkkkkkkkkkkkkkkk',
    )

    # Patch the 2 typo digits in seal/iron/lantern rows cleanly
    seal = tuple(r.replace('0', 'o') for r in seal)
    lantern = tuple(r.replace('1', 'l') for r in lantern)
    iron = tuple(r.replace('G', 'N').replace('g', 'n') for r in iron)

    cube_all = {
        'ruin_stone': stone,
        'ruin_ashlar': ashlar,
        'ruin_copper': copper,
        'ruin_gold': gold,
        'ruin_ivory': ivory,
        'ruin_seal': seal,
        'ruin_mask': mask,
        'ruin_slate': slate,
        'ruin_iron': iron,
        'ruin_stud': stud,
    }
    cube_col = {
        'ruin_tile': (tile_side, tile_top),
        'ruin_key_fret': (key_fret, key_fret_top),
        'ruin_timber': (timber, timber_top),
        'ruin_silk': (silk, silk_top),
        'ruin_lantern': (lantern, lantern_top),
    }

    for name, rows in cube_all.items():
        tex = f'jixue:block/{name}'
        _stamp(z, f'assets/jixue/blockstates/{name}.json', {'variants': {'': {'model': tex}}})
        _stamp(z, f'assets/jixue/models/block/{name}.json', {
            'parent': 'minecraft:block/cube_all',
            'textures': {'all': tex},
        })
        z.writestr(f'assets/jixue/textures/block/{name}.png', _ruin_png(rows))

    for name, (side_rows, top_rows) in cube_col.items():
        tex = f'jixue:block/{name}'
        _stamp(z, f'assets/jixue/blockstates/{name}.json', {'variants': {'': {'model': tex}}})
        _stamp(z, f'assets/jixue/models/block/{name}.json', {
            'parent': 'minecraft:block/cube_column',
            'textures': {'side': tex, 'end': tex + '_top'},
        })
        z.writestr(f'assets/jixue/textures/block/{name}.png', _ruin_png(side_rows))
        z.writestr(f'assets/jixue/textures/block/{name}_top.png', _ruin_png(top_rows))

    _stamp(z, 'assets/jixue/blockstates/ruin_snow_stone.json',
           {'variants': {'': {'model': 'jixue:block/ruin_snow_stone'}}})
    _stamp(z, 'assets/jixue/models/block/ruin_snow_stone.json', {
        'parent': 'minecraft:block/cube_bottom_top',
        'textures': {
            'top': 'jixue:block/ruin_snow_stone_top',
            'side': 'jixue:block/ruin_snow_stone_side',
            'bottom': 'jixue:block/ruin_stone',
        },
    })
    z.writestr('assets/jixue/textures/block/ruin_snow_stone_top.png', _ruin_png(snow_top))
    z.writestr('assets/jixue/textures/block/ruin_snow_stone_side.png', _ruin_png(snow_side))


def _storm_eye():
    # A low contrast upper deck behind the six solid banks. Use native pixels
    # here, rather than enlarging a 64px mask over 166 blocks of sky.
    import math
    img = Image.new('RGBA', (160, 160))
    for y in range(160):
        for x in range(160):
            u, v = (x-79.5)/80, (y-79.5)/80
            r = math.hypot(u, v)
            if not .10 < r < 1:
                continue
            angle = math.atan2(v, u)
            curl = 6*angle + 19*r + .9*math.sin(3*angle + 4*r) + .35*math.cos(13*angle - 18*r)
            wisps = math.cos(2*curl + 8*r) + .45*math.sin(4*curl + 7*angle)
            bank = .56 + .27*math.cos(curl) + .12*wisps
            edge = min(1, (r-.10)*6, (1-r)*3.4)
            shade = 225 - 12*round(9*bank)
            alpha = round(192*edge*min(1, max(0, bank*1.1)))
            img.putpixel((x, y), (shade-7, shade, min(255, shade+15), alpha))
    buf = io.BytesIO()
    img.save(buf, format='PNG')
    return buf.getvalue()


def _storm_material(iris):
    """Small, original pixel materials for the moving cloud faces and the gold dragon iris."""
    import math
    n = 64 if iris else 32
    img = Image.new('RGBA', (n, n))
    amber = ('6b2830', 'a43920', 'dc561b', 'fa8523', 'ffae32', 'ffcd51', 'ffe682', 'fff6bc')
    for y in range(n):
        for x in range(n):
            u, v = (2*x+1)/n-1, (2*y+1)/n-1
            r = math.hypot(u, v)
            if iris:
                if r > 1:
                    continue
                a = math.atan2(v, u)
                fibre = math.sin(33*a + 1.6*math.sin(8*a) + 3*r) + .65*math.cos(67*a - 5*r)
                level = 4.4 + 1.4*fibre - 3.6*r + 1.8*v + 1.5*math.sin(4.8*r)
                color = amber[max(0, min(7, round(level)))]
                if r > .91:
                    color = '15233c'
                elif r > .85:
                    color = 'ffdc83' if math.cos(12*a) > -.72 else 'be6931'
                elif r > .78:
                    color = '813622'
                # The pointed slit remains dark at full bloom, with two stepped catchlights.
                slit = abs(u) + .36*abs(v)**1.6
                if slit < .23 and r < .78:
                    color = '0a1224' if slit < .17 else '4b1c24' if slit < .20 else 'fff2ab'
                if (u+.31)**2 + (v+.31)**2 < .109**2 or (u-.28)**2 + (v-.42)**2 < .046**2:
                    color = 'f0ffff'
                img.putpixel((x, y), (*bytes.fromhex(color), 255))
            else:
                # Chipped, shaded banks. The centre remains solid for aiming.
                ridge = math.sin(4*u + 1.7*math.sin(3*v)) + .48*math.sin(8*v + 5*u) + .24*math.cos(14*u - 9*v)
                rim = max(abs(u), abs(v), .64*(abs(u)+abs(v)))
                tone = 207 + 9*round(1.8*ridge) + (21 if rim > .84 else 0)
                alpha = round(255*max(0, min(1, (1.12 - rim + .042*ridge)*5)))
                img.putpixel((x, y), (tone-10, tone, min(255, tone+8), alpha))
    buf = io.BytesIO()
    img.save(buf, format='PNG')
    return buf.getvalue()


def write_all(z, voice_captions):
    z.writestr('assets/jixue/textures/entity/storm_eye.png', _storm_eye())
    z.writestr('assets/jixue/textures/entity/storm_iris.png', _storm_material(True))
    z.writestr('assets/jixue/textures/entity/storm_bank.png', _storm_material(False))
    _ruin_blocks(z)
    _grove_blocks(z)
    # 1. Item sprites & models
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
    # 2. Block textures, blockstates & block-item models
    _block_assets(z, 'frost_altar', ALTAR_TOP, ALTAR_SIDE, 'tlss')
    _block_assets(z, 'storm_pylon', PYLON_TOP, PYLON_SIDE, 'vpls')
    _block_assets(z, 'dragon_trophy', TROPHY_TOP, TROPHY_SIDE)
    _stamp(z, 'data/jixue/tags/block/ruin_blocks.json', {
        'replace': False,
        'values': [f'jixue:{name}' for name in RUIN_NAMES],
    })
    _stamp(z, 'data/minecraft/tags/block/mineable/pickaxe.json', {
        'replace': False,
        'values': [f'jixue:{name}' for name in (*MODELS, *RUIN_PICKAXE)],
    })
    _stamp(z, 'data/minecraft/tags/block/mineable/axe.json', {
        'replace': False,
        'values': ['jixue:ruin_timber'],
    })
    _stamp(z, 'data/minecraft/tags/block/mineable/shovel.json', {
        'replace': False,
        'values': ['jixue:ruin_snow_stone'],
    })

    # 3. Mob effect 18x18 icons
    z.writestr('assets/jixue/textures/mob_effect/snow_blessing.png', _png_from_rows(_tile(
        '.........', '........t', '...l..t.s', '...st..sl', '....ls.sl', '.....lssl', '..tl..lsl', '...lsl.ts', '.tssllslw')))
    z.writestr('assets/jixue/textures/mob_effect/frost_mark.png', _png_from_rows(EFFECT_FROST_MARK))
    z.writestr('assets/jixue/textures/mob_effect/storm_resonance.png', _png_from_rows(EFFECT_STORM_RESONANCE))

    # 4. Survival crafting recipes
    recipes = {
        'seal': (['ASA', 'GEG', 'ASA'], {
            'A': 'minecraft:amethyst_shard', 'S': 'minecraft:snow_block',
            'G': 'minecraft:gold_ingot', 'E': 'minecraft:ender_eye',
        }, 'jixue:seal', 'misc'),
        'astrolabe': ([' G ', 'ACA', ' S '], {
            'G': 'minecraft:gold_ingot', 'A': 'minecraft:amethyst_shard',
            'C': 'minecraft:compass', 'S': 'minecraft:snow_block',
        }, 'jixue:astrolabe', 'equipment'),
        'frost_altar': (['AGA', 'PIP', 'DDD'], {
            'A': 'minecraft:amethyst_shard', 'G': 'minecraft:gold_block',
            'P': 'minecraft:packed_ice', 'I': 'minecraft:blue_ice', 'D': 'minecraft:polished_deepslate',
        }, 'jixue:frost_altar', 'building'),
        'storm_pylon': ([' L ', 'AQA', 'BQP'], {
            'L': 'minecraft:lightning_rod', 'A': 'minecraft:amethyst_shard',
            'Q': 'minecraft:quartz_pillar', 'B': 'minecraft:blue_ice', 'P': 'minecraft:polished_deepslate',
        }, 'jixue:storm_pylon', 'building'),
        'eclipse_edict': (['FGF', 'AHT', 'FGF'], {
            'F': 'jixue:frost_scale', 'G': 'minecraft:gold_ingot',
            'A': 'minecraft:amethyst_shard', 'H': 'jixue:thunder_horn', 'T': 'minecraft:blue_ice',
        }, 'jixue:eclipse_edict', 'misc'),
        'cloud_cleaver': ([' HF', 'FHF', 'SG '], {
            'H': 'jixue:thunder_horn', 'F': 'jixue:frost_scale',
            'S': 'minecraft:diamond_sword', 'G': 'minecraft:gold_ingot',
        }, 'jixue:cloud_cleaver', 'equipment'),
        'sky_pearl': (['AFA', 'HEH', 'BGB'], {
            'A': 'minecraft:amethyst_shard', 'F': 'jixue:frost_scale',
            'H': 'jixue:thunder_horn', 'E': 'minecraft:ender_pearl',
            'B': 'minecraft:blue_ice', 'G': 'minecraft:gold_ingot',
        }, 'jixue:sky_pearl', 'equipment'),
        'mirror_aegis': (['GFG', 'HSH', 'AFA'], {
            'G': 'minecraft:gold_ingot', 'F': 'jixue:frost_scale',
            'H': 'jixue:thunder_horn', 'S': 'minecraft:shield', 'A': 'minecraft:amethyst_shard',
        }, 'jixue:mirror_aegis', 'equipment'),
    }
    for name, (pattern, keymap, result_id, category) in recipes.items():
        _stamp(z, f'data/jixue/recipe/{name}.json', {
            'type': 'minecraft:crafting_shaped',
            'category': category,
            'pattern': pattern,
            'key': keymap,
            'result': {'id': result_id},
        })

    template = 'jixue:frost_smithing_template'
    scale = 'jixue:frost_scale'
    _stamp(z, 'data/jixue/recipe/copy_frost_template.json', {
        'type': 'minecraft:crafting_shaped', 'category': 'misc', 'pattern': ['DTD', 'DSD', 'DDD'],
        'key': {'D': 'minecraft:diamond', 'T': template, 'S': scale}, 'result': {'id': template, 'count': 2}})
    for material, charm in [('emerald', 'parry_jade'), ('feather', 'gale_plume'), ('lightning_rod', 'thunder_seal')]:
        _stamp(z, f'data/jixue/recipe/{charm}.json', {
            'type': 'minecraft:crafting_shaped', 'category': 'equipment', 'pattern': [' G ', 'SCS', ' G '],
            'key': {'C': 'minecraft:' + material, 'G': 'minecraft:gold_ingot', 'S': scale},
            'result': {'id': 'jixue:' + charm}})
    transforms = {'netherite_sword': 'jixue:cloud_cleaver', 'shield': 'jixue:mirror_aegis'}
    for slot in ('helmet', 'chestplate', 'leggings', 'boots', 'sword', 'pickaxe', 'axe', 'shovel', 'hoe'):
        transforms['diamond_' + slot] = 'minecraft:netherite_' + slot
    for base, result in transforms.items():
        _stamp(z, f'data/jixue/recipe/frost_{base}.json', {
            'type': 'minecraft:smithing_transform', 'template': template, 'base': 'minecraft:' + base,
            'addition': scale, 'result': {'id': result}})

    # 5. Advancement tree
    impossible = {'done': {'trigger': 'minecraft:impossible'}}
    _stamp(z, 'data/jixue/advancement/root.json', {
        'display': {
            'icon': {'id': 'jixue:seal'},
            'title': {'translate': 'advancements.jixue.root.title'},
            'description': {'translate': 'advancements.jixue.root.description'},
            'background': 'minecraft:gui/advancements/backgrounds/stone',
            'frame': 'task',
            'show_toast': True,
            'announce_to_chat': False,
        },
        'criteria': {
            'has_seal': {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': 'jixue:seal'}]}},
            'has_astrolabe': {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': 'jixue:astrolabe'}]}},
        },
        'requirements': [['has_seal', 'has_astrolabe']],
    })
    _advancement(z, 'awaken', 'root', 'jixue:frost_altar', 'task', impossible)
    _advancement(z, 'double_parry', 'awaken', 'jixue:mirror_aegis', 'goal', impossible)
    _advancement(z, 'lightning_reversal', 'awaken', 'jixue:sky_pearl', 'challenge', impossible)
    _advancement(z, 'pylon_snare', 'awaken', 'jixue:storm_pylon', 'goal', impossible)
    _advancement(z, 'pearl_disrupt', 'awaken', 'jixue:heart', 'goal', impossible)
    # The victory banner covers the base kill. Keep the special challenge
    # toasts without stacking three chat announcements over the falling body.
    _advancement(z, 'horn_sever', 'awaken', 'jixue:thunder_horn', 'challenge', impossible, announce=False)
    _advancement(z, 'slay_dragon', 'awaken', 'jixue:frost_scale', 'goal', impossible, announce=False, toast=False)
    _stamp(z, 'data/jixue/advancement/forge_relic.json', {
        'parent': 'jixue:slay_dragon',
        'display': {
            'icon': {'id': 'jixue:cloud_cleaver'},
            'title': {'translate': 'advancements.jixue.forge_relic.title'},
            'description': {'translate': 'advancements.jixue.forge_relic.description'},
            'frame': 'goal',
            'show_toast': True,
            'announce_to_chat': True,
        },
        'criteria': {
            'cleaver': {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': 'jixue:cloud_cleaver'}]}},
            'pearl': {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': 'jixue:sky_pearl'}]}},
            'mirror': {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': 'jixue:mirror_aegis'}]}},
        },
        'requirements': [['cleaver', 'pearl', 'mirror']],
    })
    _advancement(z, 'slay_ascended', 'slay_dragon', 'jixue:dragon_trophy', 'challenge', impossible, announce=False)
    _advancement(z, 'farewell_cloud', 'slay_dragon', 'jixue:dragon_trophy', 'challenge', impossible, hidden=True)
    _advancement(z, 'no_hit', 'slay_dragon', 'jixue:eclipse_edict', 'challenge', impossible, hidden=True)

    # 6. Complete bilingual zh_cn / en_us localization
    # 26.4 swords inherit melee_weapon, sharp_weapon, sweeping, durability and vanishing.
    _stamp(z, 'data/minecraft/tags/item/swords.json',
           {'replace': False, 'values': ['jixue:cloud_cleaver']})
    _stamp(z, 'data/minecraft/tags/item/enchantable/durability.json',
           {'replace': False, 'values': ['jixue:mirror_aegis', 'jixue:sky_pearl']})
    zh = {
        'book.jixue.title': '云海镇龙纪',
        'book.jixue.author': '守山旧卒',
        'book.jixue.page.1': '云海镇龙纪\u3000残卷\n\n一\u3000御\n\n余戍雪关三十载，初见石傀，盾已碎三面。后知金光将落，方举盾照返。若天雷在手，须趁足未沾地，挥刃还之。',
        'book.jixue.page.2': '二\u3000引\n\n师尝曰，碑中有雷，龙闻其声必至。潜身鸣之，旋避其锋。两碑皆明，空手伏按桥头印，雷链横江，足截低飞之龙。',
        'book.jixue.page.3': '三\u3000射\n\n尝见云行逆风，知是龙藏雷处。一矢破云，则天少一雷。及金瞳开，射其云带可断法。真龙垂危，鳞合如城，四术得一，长风乃息。',
        'book.jixue.page.4': '四\u3000登\n\n旧卒无翼，踏青纹风眼亦可上青冥。乘龙俯首，攀颈循脊而前。左角司雷，右角司风，临首择其一而斩。',
        'book.jixue.page.5': '卷尾\u3000雪霁\n\n龙眠，颈下留一逆鳞。执而却行，抽筋可越千仞。\n\n余独俯身长揖，送龙归云。翌年重来，空手叩坛，仍有清风托我。',
        'entity.jixue.frost_sentinel': '镇龙石傀',
        'block.jixue.wind_eye': '风眼',
        'block.jixue.broken_stele': '镇龙残碑',
        'block.jixue.jade_seal': '青玉篆石',
        'effect.jixue.snow_blessing': '霁雪遗风',
        'item.jixue.frost_smithing_template': '霜天锻造模板',
        'item.jixue.parry_jade': '照返玉佩',
        'item.jixue.gale_plume': '乘风龙羽',
        'item.jixue.thunder_seal': '逆鳞雷印',
        'tip.jixue.frost_smithing_template': '§b配逆鳞升级钻石装备，或重铸下界合金剑、盾牌。',
        'tip.jixue.copy': '§7复制需七枚钻石与一片逆鳞。',
        'tip.jixue.parry_jade': '§b快捷栏或副手 · 照返宽限两刻，成功少量回血。',
        'tip.jixue.gale_plume': '§b快捷栏或副手 · 空中增伤，落下时按住跳跃缓降。',
        'tip.jixue.thunder_seal': '§b快捷栏或副手 · 霜雷引爆后短暂加速。',
        'advancements.jixue.farewell_cloud.title': '雪霁云归',
        'advancements.jixue.farewell_cloud.description': '留龙筋，送霁雪归云。空手叩问流雪祭坛，重逢旧日长风。',
        'hud.jixue.ward': '苍穹龙鳞结界',
        'combat.jixue.ward': '§6苍穹龙鳞结界 §f· 双雷对返  雷链截龙  射破天眼  登背断角',
        'hud.jixue.pray': '空手祈福 · 霁雪遗风',
        'item.jixue.music_disc_frost_thunder': '音乐唱片',
        'jukebox_song.jixue.frost_thunder': '霁雪 · 霜天听雷',
        'tip.jixue.disc': '置于唱片机，重听云海之上的雷声。',
        'subtitles.jixue.parry_clang': '照返，金铁交鸣',
        'subtitles.jixue.double_parry': '双照返，霜雷共鸣',
        'subtitles.jixue.reversal_catch': '凌空截雷',
        'subtitles.jixue.reversal_release': '雷返反劈',
        'subtitles.jixue.horn_break': '龙角迸裂',
        'subtitles.jixue.frost_shatter': '霜雷引爆',
        'altar.jixue.ascend': '§d天劫玉简共鸣  §7·  §f百刻后「天劫真龙」降世',
        'altar.jixue.busy': '§7霜天祭坛正在聚雷唤醒……',
        'altar.jixue.charged': '§b引雷镇龙碑  §7·  §e已充能（剩余 %s 秒）— 潜行鸣碑引龙穿过双碑可锁龙！',
        'altar.jixue.court': '§b四碑聚雷  §f·  右键任选一碑，引白龙首扑',
        'altar.jixue.empty': '§b引雷镇龙碑  §7·  §f引诱白龙落雷劈中此碑以充能点亮。',
        'altar.jixue.jade': '§b唤龙玉升空  §7·  §f霜天聚雷，白龙将至',
        'altar.jixue.medal': '  §6★ 无伤伏龙',
        'altar.jixue.occupied': '§7附近已有一条白龙盘踞。',
        'altar.jixue.offer': '§b霜天祭坛 §8· §f手持「唤龙玉」右键唤醒白龙，或以「天劫玉简」开启高阶重战。',
        'altar.jixue.peaceful': '§7和平难度下白龙不会应战。',
        'altar.jixue.record': '§b霜天试炼碑 §8· §f累计讨伐 %s 次  §7|  §f最快 §e%s  §7|  §f最高照返/雷返 §b%s 次%s',
        'combat.jixue.ring': '§6碑鸣  §f·  白龙首扑此碑，侧移后追击',
        'altar.jixue.sinking': '§7镇龙遗址尚未沉降，请稍候。',
        'bar.jixue.ascended': '§d天劫真龙 · 霁雪 §7· §d%s  §6◇ %s%%%s',
        'bar.jixue.normal': '§f霁雪 §7· §b%s  §6◇ %s%%%s',
        'combat.jixue.aftershock': '  §b裂地回雷',
        'combat.jixue.answer': '§6应战  §f·  侧移让它扑空，抢攻龙眼',
        'combat.jixue.awakening': '云海初开',
        'combat.jixue.backfire': '§c雷返未发，天雷反噬！',
        'combat.jixue.blind': '§6云眼已破  §f·  天劫中断，追击龙首',
        'combat.jixue.blocked': '§7龙背太远或上方受阻，蓄雷已保留',
        'combat.jixue.borrow': '§6御 §f· 挥击雷返',
        'combat.jixue.brace': '  §6收鳞 · 迎爪',
        'combat.jixue.call_cd': '§7再等 %s 秒即可叫阵',
        'combat.jixue.catch': '§6御 §f· 落地前挥击雷返',
        'combat.jixue.challenge': '§6叫阵  §f·  白龙将扑向此处，侧移绕到脸侧',
        'combat.jixue.choice': '左断雷 · 右削风',
        'combat.jixue.climb': '§6按前进奔向龙首  §f·  左右选角，潜行脱离',
        'combat.jixue.closed': '§7金瞳未开或正在回震，蓄雷已保留',
        'combat.jixue.cloud': '§b破云反雷  §f·  召雷将少 %s 道',
        'combat.jixue.cruise': '游弋',
        'combat.jixue.cut': '§b断雷 %s/3  §f·  雷环过后，青线内免震波与回雷',
        'combat.jixue.dissipated': '§b风柱借雷已散',
        'combat.jixue.dragon': '霁雪 · 白龙',
        'combat.jixue.duel': '长风止息',
        'combat.jixue.empty': '§7碑中无雷  §f·  可射击金瞳',
        'combat.jixue.eternal': '逆鳞天劫',
        'combat.jixue.eye': '§6射 §f· 瞄准金瞳或云带',
        'combat.jixue.farewell': '§b送龙归云  §f·  长风再起，故鳞归雪',
        'combat.jixue.final': '§b引最后一道雷落在碑旁  §f·  连通对面镇龙碑',
        'combat.jixue.grip': '§6逆鳞  §f·  腾出主手，右键握住龙筋',
        'combat.jixue.guard': '§c重击破盾！ §7· §e精准弹反或凌空雷返可完破此招',
        'combat.jixue.heal': '§6补给时受击加重  §f·  借掩体或等收招再补给',
        'combat.jixue.heard': '§b白龙已听见叫阵',
        'combat.jixue.interrupt': '§6引 §f· 右键亮印截龙',
        'combat.jixue.last': '§6长风止息  §f·  迎击龙首，或趁收招登龙',
        'combat.jixue.leap': '§6霁雪龙筋  §f·  对准高处的方块右键借力',
        'combat.jixue.left': '左角 · 断召雷',
        'combat.jixue.left_broken': '§6左角已断  §f召雷只剩首尾两击',
        'combat.jixue.left_crack': '§b左角裂痕  §f%s/%s',
        'combat.jixue.link': '§b双碑引雷  §f诱使白龙低飞穿过雷链',
        'combat.jixue.low': '§6低飞时可近身登龙  §f·  升空后右键亮碑借雷',
        'combat.jixue.lure': '§6鸣碑引龙  §f·  下次扑向此碑，离开白线后反击',
        'combat.jixue.missing': '§7这对镇龙碑缺失或已连线，符印已保留。',
        'combat.jixue.mount': '§6登 §f· 按住跳跃借风，右键颈背',
        'combat.jixue.occupied': '§7有人正守在龙首旁',
        'combat.jixue.recover': '破绽',
        'combat.jixue.released': '§7已松手，可以重新靠近逆鳞',
        'combat.jixue.respect': '§6霁雪  §f……好。',
        'combat.jixue.reversal': '§6⚡ 凌空雷返命中！',
        'combat.jixue.ride': '§6登 §f· 前进攀背\u3000%s\u3000§7潜行脱离',
        'combat.jixue.right': '右角 · 削风压',
        'combat.jixue.right_broken': '§6右角已断  §f天劫风压减半',
        'combat.jixue.right_crack': '§b右角裂痕  §f%s/%s',
        'combat.jixue.scale': '逆鳞',
        'combat.jixue.seal': '§b引 §f· 右键截龙，潜行空手右键连碑',
        'combat.jixue.shoot': '§b射 §f· 射散乌云，截断天雷',
        'combat.jixue.stagger': '§6镇龙印破势  §f瞄准龙眼！',
        'combat.jixue.stand': '§6长风止息  §f·  迎爪弹反或登龙',
        'combat.jixue.status': '霁雪 · %s  %s/%s  第%s式  %s',
        'combat.jixue.strike': '§6%s  §f·  现在挥击',
        'combat.jixue.taunt': '§6引 §f· 潜行仰望龙首挥击',
        'combat.jixue.triple': '§6苍雷三叠  §f%s',
        'combat.jixue.triple_pylon': '§6苍雷三叠  §f%s  §b末雷引至碑旁',
        'combat.jixue.unstable': '§7雷链尚未平息，符印已保留。',
        'combat.jixue.updraft': '§b御 §f· 按住跳跃借雷，升空挥击',
        'combat.jixue.vault': '§b借雷登龙  §f·  按前进攀背，潜行可脱离',
        'combat.jixue.vault_cd': '§b雷路回稳中  §f·  %s 秒后可再登龙',
        'combat.jixue.weak': '  §6逆鳞显露',
        'combat.jixue.winter': '天门失守',
        'command.jixue.absent': '96 格内没有白龙。',
        'command.jixue.dismissed': '白龙已归云，无掉落。',
        'command.jixue.failed': '白龙暂时无法应战。',
        'command.jixue.maiden': '§b霁雪 §8· §f龙娘已应召。',
        'command.jixue.nearby': '附近已有一条白龙。',
        'command.jixue.peaceful': '和平难度下白龙不会应战。',
        'command.jixue.reload': '§b霁雪配置 §8· §f已热重载 jixue-boss.properties。',
        'command.jixue.reload_failed': '无法重载 jixue-boss.properties。',
        'command.jixue.sanctum': '§b竹海遗坛 §8· §f已于 (%s, %s, %s) 显现。',
        'command.jixue.setsu': '召唤龙娘需要安装独立模组霁雪（setsu），龙珠不会消耗。',
        'command.jixue.space': '前方空间不足，换一处开阔地。',
        'command.jixue.summon': '§b霁雪 §8· §f击中龙首。留意地面的霜纹，避开蓄势区。',
        'hud.jixue.ascended': '天 劫 真 龙 · 霁 雪',
        'hud.jixue.ascension': '第一幕 · 云海初开',
        'hud.jixue.away': '天劫 · 退至外沿',
        'hud.jixue.bound': '天雷缚身，追击龙眼！',
        'hud.jixue.brace': '收鳞 · 准备迎爪',
        'hud.jixue.brace_wave': '冲击波 · 准备跳跃',
        'hud.jixue.call': '引 · 挥击叫阵',
        'hud.jixue.centre': '进入内圈',
        'hud.jixue.clear': '回雷 · 避开亮线',
        'hud.jixue.cloud': '射 · 破云断法',
        'hud.jixue.crouch': '引 · 潜行右键鸣碑',
        'hud.jixue.dodge': '侧闪',
        'hud.jixue.duel': '长风止息',
        'hud.jixue.edict': '天关既开，雷劫降世。',
        'hud.jixue.empty': '射 · 碑空，瞄准金瞳',
        'hud.jixue.eternal': '第三幕 · 逆鳞天劫',
        'hud.jixue.exit': '离开中心',
        'hud.jixue.fault': '避开裂隙',
        'hud.jixue.flank': '绕侧',
        'hud.jixue.frozen': '天门既破，霜穹覆世。',
        'hud.jixue.gale': '卷雪 · 蹲伏避风',
        'hud.jixue.gate': '双阙俱折，劫雷复临。',
        'hud.jixue.ground': '引 · 右键截雷',
        'hud.jixue.hold': '雷环 · 保持站位',
        'hud.jixue.in': '天劫 · 回到中心',
        'hud.jixue.inside': '进内圈',
        'hud.jixue.inward': '进圈',
        'hud.jixue.jump': '跳跃',
        'hud.jixue.jump_now': '冲击波 · 起跳',
        'hud.jixue.leave': '离开落点',
        'hud.jixue.lure': '引 · 右键鸣碑',
        'hud.jixue.mount': '登 · 近身右键攀背',
        'hud.jixue.name': '霁 雪',
        'hud.jixue.opening': '第一幕 · 云海初开',
        'hud.jixue.out': '天劫 · 退出内圈',
        'hud.jixue.outside': '退至外沿',
        'hud.jixue.outward': '出圈',
        'hud.jixue.parry': '御 · 举盾照返',
        'hud.jixue.peace': '霁雪已伏，万里天清。',
        'hud.jixue.quiet': '破云 · 此雷已消',
        'hud.jixue.rays': '避开雷线',
        'hud.jixue.recharge': '雷路回稳中',
        'hud.jixue.rise': '御 · 按住跳跃借雷',
        'hud.jixue.safe': '已在安全区',
        'hud.jixue.sever': '天 坠 断 角',
        'hud.jixue.shattered': '逆鳞已碎！',
        'hud.jixue.shelter': '青线内 · 震波已断',
        'hud.jixue.sidestep': '已鸣碑 · 侧移避开白线',
        'hud.jixue.snare': '锁 龙 雷 链',
        'hud.jixue.snow': '风雪，听令。',
        'hud.jixue.stagger': '❖ 破势 · 攻眼',
        'hud.jixue.step': '回雷 · 横移离线',
        'hud.jixue.store': '射 · 破云消雷',
        'hud.jixue.stored': '射 · 已抵两雷',
        'hud.jixue.talon': '御 · 迎爪照返',
        'hud.jixue.vault': '登 · 右键借雷登背',
        'hud.jixue.victory': '长 风 止 息',
        'hud.jixue.wave': '裂冰爪震 · 留意双波',
        'hud.jixue.weak': '✦ 逆鳞显露',
        'hud.jixue.winter': '第二幕 · 天门失守',
        'hud.jixue.fourth': '第四幕 · 长风止息',
        'hud.jixue.silence': '云散天清，惟余一刃。',
        'hud.jixue.land': '落地避绞',
        'hud.jixue.return': '跃起再接',
        'move.jixue.skyfall': '九霄龙坠',
        'move.jixue.cyclone': '苍穹绞杀',
        'move.jixue.rebound': '吞雷反斥',
        'combat.jixue.repulse': '逆鳞震退 · 龙归云海',
        'combat.jixue.gale': '九天罡风 · 趁收招登背',
        'combat.jixue.rebound': '吞雷反斥 · 凌空挥击接雷，再挥反劈',
        'combat.jixue.cyclone': '苍穹绞杀 · 速降避开风眼',
        'combat.jixue.read': '雷返已被看破 · 照返、射云、连碑或登背',
        'combat.jixue.half': '雷返减半 · 变招破势',
        'combat.jixue.double': '双雷对返 · 破势',
        'combat.jixue.dome': '灭世霜穹 · 躲入檐下或借墙遮断龙首视线',
        'combat.jixue.cover': '灭世霜穹 · 已入掩体',
        'move.jixue.dash': '雷爪掠袭',
        'move.jixue.eclipse': '亢龙天劫',
        'move.jixue.frost': '亢龙扫息',
        'move.jixue.hail': '落雷冰霰',
        'move.jixue.lance': '雷牙双噬',
        'move.jixue.petal': '照鉴雷环',
        'move.jixue.ring': '盘龙雷涡',
        'move.jixue.star': '亢宿六雷',
        'move.jixue.tail': '扫冰摆尾',
        'move.jixue.thunder': '亢首召雷',
        'move.jixue.wave': '裂冰爪震',
        'nav.jixue.altar': '§b霜天祭坛',
        'nav.jixue.arrived': '已抵达',
        'nav.jixue.back': '↓ 回头',
        'nav.jixue.disabled': '§7竹海遗坛自然生成已关闭，未发现已知祭坛',
        'nav.jixue.forward': '↑ 直行',
        'nav.jixue.guide': '%s  §f%s  §e%s格%s  §7X %s  Z %s',
        'nav.jixue.higher': ' ↑%s格',
        'nav.jixue.left': '← 左转 %s°',
        'nav.jixue.level': '水平已到达',
        'nav.jixue.lower': ' ↓%s格',
        'nav.jixue.missing': '§7附近未发现竹海遗坛，向竹林前进后重试',
        'nav.jixue.overworld': '§b寻龙星盘 §7· 请回主世界寻龙',
        'nav.jixue.pending': '等待确认',
        'nav.jixue.predicted': '§7竹海遗坛·推测',
        'nav.jixue.right': '→ 右转 %s°',
        'palette.jixue.auto': '跟随资源包',
        'palette.jixue.jade': '碧霄 · 金角碧瞳',
        'palette.jixue.violet': '月白 · 银角紫瞳',
        'relic.jixue.aim': '§b霁雪龙筋  §f·  瞄准 24 格内高于视线的方块',
        'relic.jixue.blade': '§b霜霄断云 §7〔霜刃太刀〕',
        'relic.jixue.charged': '§6玄镜满蓄（%s%%） §7· §e潜行右键释放「镜界返照」！',
        'relic.jixue.charging': '§b玄霄照返镜 §7〔雷蓄 %s%%〕',
        'relic.jixue.parry': '§b玄镜照返  §7·  §f雷蓄 §e%s%%',
        'relic.jixue.ready': '§6玄霄照返镜 §e〔满蓄 · 潜行右键返照〕',
        'relic.jixue.to_blade': '§b霜霄断云  §7·  §f化形为 §b霜刃太刀 §7（叠霜印 · 缩地斩）',
        'relic.jixue.to_whip': '§d霜霄断云  §7·  §f化形为 §d龙脊雷鞭 §7（七格弧扫 · 连锁霜雷引爆）',
        'relic.jixue.whip': '§d霜霄断云 §7〔龙脊雷鞭〕',
        'tip.jixue.aegis': '§7抬镜 10 刻内精准照返：寸劲定身并积蓄雷能。',
        'tip.jixue.aegis_use': '§6雷蓄达到 70 时，潜行右键释放「镜界返照」。',
        'tip.jixue.altar': '§7供奉唤龙玉/天劫玉简的霜天祭坛，铭刻试炼战绩。',
        'tip.jixue.astrolabe': '§7观星测脉，循霜赴阙。',
        'tip.jixue.astrolabe_use': '§3右键寻台，手持持续导航，收起停止。',
        'tip.jixue.cleaver': '§7潜行右键切换霜刃太刀与龙脊雷鞭。',
        'tip.jixue.cleaver_use': '§3太刀叠霜印，雷鞭横扫七格引爆霜印。',
        'tip.jixue.edict': '§7紫金天劫敕令，唯伏龙者可启。',
        'tip.jixue.edict_use': '§d对霜天祭坛右键，唤醒「天劫真龙」。',
        'tip.jixue.heart': '§7白龙遗魄所凝，犹存霜雷余温。',
        'tip.jixue.heart_use': '§b与独立模组「霁雪」同装时，右键可召龙娘。',
        'tip.jixue.horn': '§7古龙天雷玉角，踏鳞断角可额外斩落。',
        'tip.jixue.override': '霁雪 · %s（本地指定）',
        'tip.jixue.pack': '霁雪 · %s（跟随资源包）',
        'tip.jixue.palette_error': '无法更新白龙配色，请检查 %s 和 palette 设置。',
        'tip.jixue.pearl': '§7短按掷珠，刀箭击中折射三道追踪雷链。',
        'tip.jixue.pearl_use': '§3长按借上升气流腾空。',
        'tip.jixue.pylon': '§7落雷充能。双碑亮起后潜行空手鸣碑，引龙扑入雷链。',
        'tip.jixue.scale': '§7锻造三神器，也可在铁砧上修复它们。',
        'tip.jixue.seal': '§7寒玉刻星，叩之云开。',
        'tip.jixue.seal_use': '§3于霜天祭坛或开阔地右键唤起白龙降世。',
        'tip.jixue.trophy': '§6天劫真龙讨伐印记，置地呈现星盘浮珠奇景。',
        'itemGroup.jixue': '霁雪 · 白龙降世',
        'entity.jixue.white_dragon': '霁雪 · 白龙',
        'entity.jixue.dragon_remains': '霁雪遗骸',
        'entity.jixue.storm_eye': '天劫云眼',
        'item.jixue.dragon_sinew': '霁雪龙筋',
        'tip.jixue.sinew.aim': '瞄准 24 格内高于视线的方块，右键借力腾跃。',
        'tip.jixue.sinew.glide': '腾跃后短暂缓降。可重复使用，冷却 6 秒。',
        'tip.jixue.sinew.grip': '右键抽龙筋  ·  潜行右键送别',
        'tip.jixue.sinew.empty': '颈侧逆鳞  ·  请先腾出主手',
        'tip.jixue.sinew.draw': '抽龙筋 %s%%  ·  后退拉紧，潜行松手',
        'tip.jixue.sinew.bow': '送龙归云 %s%%  ·  保持潜行，不取龙筋',
        'tip.jixue.sinew.busy': '已有同行者握住逆鳞',
        'entity.jixue.dragon_part': '霁雪 · 龙身分节',
        'entity.jixue.sky_pearl': '九霄悬珠',
        'entity.jixue.storm_wisp': '雷珠灵影',
        'item.jixue.seal': '唤龙玉',
        'item.jixue.heart': '霁雪龙珠',
        'item.jixue.eclipse_edict': '天劫玉简',
        'item.jixue.astrolabe': '寻龙星盘',
        'item.jixue.frost_scale': '寒龙逆鳞',
        'item.jixue.thunder_horn': '天雷龙角',
        'item.jixue.cloud_cleaver': '霜霄断云',
        'item.jixue.sky_pearl': '九霄御雷珠',
        'item.jixue.mirror_aegis': '玄霄照返镜',
        'block.jixue.rime_bank': '霜棱',
        'block.jixue.ruin_stone': '镇龙青砖',
        'block.jixue.ruin_ashlar': '镇龙荒石',
        'block.jixue.ruin_tile': '镇龙琉璃瓦',
        'block.jixue.ruin_copper': '镇龙铜饰',
        'block.jixue.ruin_gold': '镇龙鎏金',
        'block.jixue.ruin_ivory': '镇龙霜玉石',
        'block.jixue.ruin_key_fret': '镇龙回纹砖',
        'block.jixue.ruin_timber': '镇龙朱漆柱',
        'block.jixue.ruin_seal': '镇龙雷印',
        'block.jixue.ruin_silk': '镇龙绛幡',
        'block.jixue.ruin_lantern': '镇龙宫灯',
        'block.jixue.ruin_mask': '镇龙兽面',
        'block.jixue.ruin_slate': '镇龙玄石',
        'block.jixue.ruin_snow_stone': '覆雪镇龙砖',
        'block.jixue.ruin_iron': '镇龙玄铁',
        'block.jixue.ruin_stud': '镇龙金钉',
        'block.jixue.frost_altar': '霜天祭坛',
        'block.jixue.storm_pylon': '引雷镇龙碑',
        'block.jixue.dragon_trophy': '霁雪星盘奖杯',
        'effect.jixue.frost_mark': '寒霜印记',
        'effect.jixue.storm_resonance': '雷返共鸣',
        'advancements.jixue.root.title': '叩玉寻云',
        'advancements.jixue.root.description': '铸就唤龙玉或寻龙星盘，踏上寻访竹海遗坛之路',
        'advancements.jixue.awaken.title': '云海初醒',
        'advancements.jixue.awaken.description': '直面凌空盘踞的霁雪白龙',
        'advancements.jixue.double_parry.title': '照返惊雷',
        'advancements.jixue.double_parry.description': '短时间内连续两次精准照返白龙攻势，触发双照返反噬',
        'advancements.jixue.lightning_reversal.title': '凌空雷返',
        'advancements.jixue.lightning_reversal.description': '在半空截留古龙天雷，于落地前挥击反劈白龙',
        'advancements.jixue.pylon_snare.title': '锁龙雷链',
        'advancements.jixue.pylon_snare.description': '鸣碑引龙或用镇龙印连通双碑，让锁龙雷链截住白龙',
        'advancements.jixue.pearl_disrupt.title': '断珠破法',
        'advancements.jixue.pearl_disrupt.description': '在白龙借龙珠引导天雷时重创龙首，打断聚雷',
        'advancements.jixue.horn_sever.title': '天坠断角',
        'advancements.jixue.horn_sever.description': '踏鳞登背冲抵龙首逆鳞，完成断角处决',
        'advancements.jixue.slay_dragon.title': '白龙伏诛',
        'advancements.jixue.slay_dragon.description': '讨伐霁雪白龙，令风雪归云',
        'advancements.jixue.forge_relic.title': '神兵初成',
        'advancements.jixue.forge_relic.description': '以寒龙逆鳞与天雷龙角锻造任意一件招牌神器',
        'advancements.jixue.slay_ascended.title': '天关问鼎',
        'advancements.jixue.slay_ascended.description': '以天劫玉简唤醒并讨伐高阶「天劫真龙」',
        'advancements.jixue.no_hit.title': '雪落无痕',
        'advancements.jixue.no_hit.description': '在全程未受白龙招式伤害的情况下完成讨伐',
    }
    en = {
        'book.jixue.title': 'Chronicle of the Cloudsea',
        'book.jixue.author': 'The Last Warden',
        'book.jixue.page.1': 'I · Guard\n\nThree shields I lost at the pass. Raise yours just as gold falls. Should you catch a bolt aloft, swing before your boots touch snow.',
        'book.jixue.page.2': 'II · Lure\n\nCrouch and ring a lit stone. Step aside. With two alight, kneel empty-handed at the bridge seal. A chain will catch her low flight.',
        'book.jixue.page.3': 'III · Shoot\n\nPierce a cloud to still a bolt. When the golden eye opens, shoot its veil. Any one of our four arts can break the last ward.',
        'book.jixue.page.4': 'IV · Mount\n\nWe had no wings. A jade vent bore us up. Take the nape and climb to the brow. The left horn calls thunder, the right rules wind. Choose your cut.',
        'book.jixue.page.5': 'V · Clear skies\n\nGrip the neck scale and draw back for sinew. I bowed instead, and she went home to the clouds. At her altar my empty hands still find the wind.',
        'entity.jixue.frost_sentinel': 'Frost Sentinel',
        'block.jixue.wind_eye': 'Wind Eye',
        'block.jixue.broken_stele': 'Broken Stele',
        'block.jixue.jade_seal': 'Jade Inscription',
        'effect.jixue.snow_blessing': 'Jixue’s Blessing',
        'item.jixue.frost_smithing_template': 'Frost Smithing Template',
        'item.jixue.parry_jade': 'Parry Jade',
        'item.jixue.gale_plume': 'Gale Plume',
        'item.jixue.thunder_seal': 'Thunder Seal',
        'tip.jixue.frost_smithing_template': '§bAdd a scale to diamond gear, a netherite sword or a shield.',
        'tip.jixue.copy': '§7Copy with seven diamonds and a scale.',
        'tip.jixue.parry_jade': '§bHotbar or offhand · Two extra parry ticks. Parrying heals you.',
        'tip.jixue.gale_plume': '§bHotbar or offhand · Strike harder aloft. Hold jump to drift.',
        'tip.jixue.thunder_seal': '§bHotbar or offhand · Gain speed after Frost Shatter.',
        'advancements.jixue.farewell_cloud.title': 'Home Above the Snow',
        'advancements.jixue.farewell_cloud.description': 'Spare the sinew and bid Jixue farewell. Return empty-handed to the blessed altar.',
        'hud.jixue.ward': 'Sky Ward',
        'combat.jixue.ward': '§6Ward §f· Twin reversal, snare, shoot the eye or sever a horn.',
        'hud.jixue.pray': 'Pray empty-handed · Jixue’s Blessing',
        'item.jixue.music_disc_frost_thunder': 'Music Disc',
        'jukebox_song.jixue.frost_thunder': 'Jixue — Thunder on the Frostwind',
        'tip.jixue.disc': 'Play in a jukebox to hear the thunder above the sea of clouds.',
        'subtitles.jixue.parry_clang': 'Perfect parry rings out',
        'subtitles.jixue.double_parry': 'Twin parries resonate',
        'subtitles.jixue.reversal_catch': 'Lightning caught in midair',
        'subtitles.jixue.reversal_release': 'Lightning strikes back',
        'subtitles.jixue.horn_break': 'Dragon horn splinters',
        'subtitles.jixue.frost_shatter': 'Rime detonates',
        'altar.jixue.ascend': '§dThe edict resonates §7· §fAscended Jixue descends in 100 ticks.',
        'altar.jixue.busy': '§7The altar is gathering lightning…',
        'altar.jixue.charged': '§bPylon §7· §eCharged for %s s. Sneak and ring to lure Jixue between the pylons.',
        'altar.jixue.court': '§bFour pylons awaken §f· Use one to lure the first dive.',
        'altar.jixue.empty': '§bPylon §7· §fDraw a lightning strike here to charge it.',
        'altar.jixue.jade': '§bThe jade rises §7· §fThunder heralds the White Dragon.',
        'altar.jixue.medal': '  §6★ Untouched',
        'altar.jixue.occupied': '§7A white dragon already holds this sky.',
        'altar.jixue.offer': '§bFrostheaven Altar §8· §fOffer the Jade of Awakening or the Edict of the Celestial Eclipse.',
        'altar.jixue.peaceful': '§7The White Dragon will not fight on Peaceful.',
        'altar.jixue.record': '§bFrostheaven Trials §8· §fVictories %s §7| §fBest §e%s §7| §fMost reversals §b%s%s',
        'combat.jixue.ring': '§6The pylon rings §f· Sidestep the dive and strike back.',
        'altar.jixue.sinking': '§7Wait for the ruins to sink.',
        'bar.jixue.ascended': '§dAscended Jixue §7· §d%s  §6◇ %s%%%s',
        'bar.jixue.normal': '§fJixue §7· §b%s  §6◇ %s%%%s',
        'combat.jixue.aftershock': '  §bAftershock',
        'combat.jixue.answer': '§6She answers §f· Sidestep and strike the eye!',
        'combat.jixue.awakening': 'Cloudsea Rising',
        'combat.jixue.backfire': '§cToo late! The lightning recoils.',
        'combat.jixue.blind': '§6Eye pierced §f· Eclipse broken. Strike the head!',
        'combat.jixue.blocked': '§7Back out of reach or overhead path blocked. Charge retained.',
        'combat.jixue.borrow': '§6Guard §f· Swing now to reverse.',
        'combat.jixue.brace': '  §6Brace for claws',
        'combat.jixue.call_cd': '§7Challenge again in %s s.',
        'combat.jixue.catch': '§6Guard §f· Swing before landing.',
        'combat.jixue.challenge': '§6Challenge §f· She dives here. Dodge toward her cheek.',
        'combat.jixue.choice': 'Left breaks thunder · Right weakens wind',
        'combat.jixue.climb': '§6Move forward §f· Steer toward a horn. Sneak to dismount.',
        'combat.jixue.closed': '§7The eye is closed or recoiling. Charge retained.',
        'combat.jixue.cloud': '§bCloud shattered §f· Bolts averted %s',
        'combat.jixue.cruise': 'Circling',
        'combat.jixue.cut': '§bChannels cut %s/3 §f· After the rings, jade paths shelter you from both shocks.',
        'combat.jixue.dissipated': '§bThe borrowed lightning fades.',
        'combat.jixue.dragon': 'Jixue · White Dragon',
        'combat.jixue.duel': 'Wind’s End',
        'combat.jixue.empty': '§7Pylon unwound §f· Shoot the golden eye.',
        'combat.jixue.eternal': 'Wrath of the Scales',
        'combat.jixue.eye': '§6Shoot §f· Aim at the golden eye or its veil.',
        'combat.jixue.farewell': '§bReturn to the Clouds §f· The wind rises. Her scales return to snow.',
        'combat.jixue.final': '§bDraw the last bolt to a pylon §f· Bind its twin.',
        'combat.jixue.grip': '§6Reverse Scale §f· Empty your main hand and use to grip the sinew.',
        'combat.jixue.guard': '§cGuard broken! §eParry precisely or reverse lightning in midair.',
        'combat.jixue.heal': '§6Supplies leave you vulnerable §f· Take cover or wait for recovery.',
        'combat.jixue.heard': '§bJixue has heard your challenge.',
        'combat.jixue.interrupt': '§6Use the glowing seal to halt the charge!',
        'combat.jixue.last': '§6Wind’s End §f· Face the claws or mount as she recovers.',
        'combat.jixue.leap': '§6Sinew of Jixue §f· Aim at a high block and use to leap.',
        'combat.jixue.left': 'Left horn · Break thunder',
        'combat.jixue.left_broken': '§6Left horn severed §f· Only the first and last bolts remain.',
        'combat.jixue.left_crack': '§bLeft horn §f%s/%s',
        'combat.jixue.link': '§bPylons linked §f· Lure Jixue low through the chain.',
        'combat.jixue.low': '§6Mount at low altitude §f· Use a lit pylon when she climbs.',
        'combat.jixue.lure': '§6Pylon call §f· Sidestep the white line, then counter.',
        'combat.jixue.missing': '§7Pylons missing or already linked. Seal retained.',
        'combat.jixue.mount': '§6Mount §f· Hold jump, then use on the nape.',
        'combat.jixue.occupied': '§7Another stands watch at the dragon’s head.',
        'combat.jixue.recover': 'Exposed',
        'combat.jixue.released': '§7Grip released. Approach the reverse scale to try again.',
        'combat.jixue.respect': '§6Jixue §f…Well struck.',
        'combat.jixue.reversal': '§6⚡ Lightning reversed!',
        'combat.jixue.ride': '§6Mount §f· Climb forward · %s · Sneak to leave',
        'combat.jixue.right': 'Right horn · Weaken wind',
        'combat.jixue.right_broken': '§6Right horn severed §f· The eclipse gale loses half its force.',
        'combat.jixue.right_crack': '§bRight horn §f%s/%s',
        'combat.jixue.scale': 'Reverse scale',
        'combat.jixue.seal': '§bLure §f· Use to snare. Sneak and use empty-handed to link.',
        'combat.jixue.shoot': '§bShoot §f· Pierce a dark cloud to thwart a bolt.',
        'combat.jixue.stagger': '§6Seal stagger §f· Strike the eye!',
        'combat.jixue.stand': '§6Wind’s End §f· Parry the claws or mount her back.',
        'combat.jixue.status': 'Jixue · %s  %s/%s  Move %s · %s',
        'combat.jixue.strike': '§6%s §f· Strike now!',
        'combat.jixue.taunt': '§6Lure §f· Crouch, look up at her and swing.',
        'combat.jixue.triple': '§6Thunder Triad §f%s',
        'combat.jixue.triple_pylon': '§6Thunder Triad §f%s §b· Draw the last bolt to a pylon.',
        'combat.jixue.unstable': '§7The chain still crackles. Seal retained.',
        'combat.jixue.updraft': '§bGuard §f· Hold jump, then swing aloft.',
        'combat.jixue.vault': '§bThunder Vault §f· Move forward to climb. Sneak to dismount.',
        'combat.jixue.vault_cd': '§bLightning gathers §f· Vault again in %s s.',
        'combat.jixue.weak': '  §6Scale exposed',
        'combat.jixue.winter': 'Heaven’s Gate Falls',
        'command.jixue.absent': 'No white dragon within 96 blocks.',
        'command.jixue.dismissed': 'The dragon returns to the clouds, leaving no spoils.',
        'command.jixue.failed': 'The White Dragon cannot answer your call.',
        'command.jixue.maiden': '§bJixue §8· §fThe maiden has answered.',
        'command.jixue.nearby': 'A white dragon already holds this sky.',
        'command.jixue.peaceful': 'The White Dragon will not fight on Peaceful.',
        'command.jixue.reload': '§bJixue §8· §fReloaded jixue-boss.properties.',
        'command.jixue.reload_failed': 'Could not reload jixue-boss.properties.',
        'command.jixue.sanctum': '§bBamboo Sanctuary §8· §fRaised at (%s, %s, %s).',
        'command.jixue.setsu': 'Install the standalone Setsu mod to summon the maiden. Your pearl is safe.',
        'command.jixue.space': 'The path is blocked. Seek open ground.',
        'command.jixue.summon': '§bJixue §8· §fStrike the head. Keep clear of the frost sigils.',
        'hud.jixue.ascended': 'Jixue · Ascended',
        'hud.jixue.ascension': 'I · Cloudsea Rising',
        'hud.jixue.away': 'Eclipse · Reach the edge',
        'hud.jixue.bound': 'Heaven binds her. Strike the eye!',
        'hud.jixue.brace': 'Brace for claws',
        'hud.jixue.brace_wave': 'Wave · Ready to jump',
        'hud.jixue.call': 'Lure · Swing to challenge',
        'hud.jixue.centre': 'Enter the ring',
        'hud.jixue.clear': 'Avoid the glowing lines',
        'hud.jixue.cloud': 'Shoot · Break the veil',
        'hud.jixue.crouch': 'Lure · Sneak and use',
        'hud.jixue.dodge': 'Sidestep',
        'hud.jixue.duel': 'Wind’s End',
        'hud.jixue.edict': 'The gates of heaven open. Thunder descends.',
        'hud.jixue.empty': 'Shoot · Aim at the eye',
        'hud.jixue.eternal': 'III · Wrath of the Scales',
        'hud.jixue.exit': 'Leave the center',
        'hud.jixue.fault': 'Avoid fissures',
        'hud.jixue.flank': 'Flank',
        'hud.jixue.frozen': 'The gate lies broken. Frost veils the earth.',
        'hud.jixue.gale': 'Gale · Crouch',
        'hud.jixue.gate': 'Two towers fall. The storm returns.',
        'hud.jixue.ground': 'Lure · Ground the bolt',
        'hud.jixue.hold': 'Ring · Hold position',
        'hud.jixue.in': 'Eclipse · Return to center',
        'hud.jixue.inside': 'Move inside',
        'hud.jixue.inward': 'Move in',
        'hud.jixue.jump': 'Jump',
        'hud.jixue.jump_now': 'Wave · Jump now',
        'hud.jixue.leave': 'Leave the marks',
        'hud.jixue.lure': 'Lure · Use pylon',
        'hud.jixue.mount': 'Mount · Use on the nape',
        'hud.jixue.name': 'Jixue',
        'hud.jixue.opening': 'I · Cloudsea Rising',
        'hud.jixue.out': 'Eclipse · Leave the inner ring',
        'hud.jixue.outside': 'Reach the edge',
        'hud.jixue.outward': 'Move out',
        'hud.jixue.parry': 'Guard · Parry now',
        'hud.jixue.peace': 'Jixue bows. The sky clears from horizon to horizon.',
        'hud.jixue.quiet': 'Cloud broken · Bolt averted',
        'hud.jixue.rays': 'Avoid the rays',
        'hud.jixue.recharge': 'Lightning is gathering',
        'hud.jixue.rise': 'Guard · Hold jump to catch',
        'hud.jixue.safe': 'Safe',
        'hud.jixue.sever': 'Hornfall',
        'hud.jixue.shattered': 'The reverse scale shatters!',
        'hud.jixue.shelter': 'Jade path · Sheltered',
        'hud.jixue.sidestep': 'Pylon struck · Dodge sideways',
        'hud.jixue.snare': 'Chains of Thunder',
        'hud.jixue.snow': 'Wind and snow, heed me.',
        'hud.jixue.stagger': '❖ Stagger · Strike the eye',
        'hud.jixue.step': 'Aftershock · Sidestep',
        'hud.jixue.store': 'Shoot · Disperse a cloud',
        'hud.jixue.stored': 'Shoot · Two bolts averted',
        'hud.jixue.talon': 'Guard · Face the claw',
        'hud.jixue.vault': 'Mount · Use to vault',
        'hud.jixue.victory': 'The Long Wind Falls Silent',
        'hud.jixue.wave': 'Jump both waves',
        'hud.jixue.weak': '✦ Scale exposed',
        'hud.jixue.winter': 'II · Heaven’s Gate Falls',
        'hud.jixue.fourth': 'IV · Wind’s End',
        'hud.jixue.silence': 'The sky clears. One blade remains.',
        'hud.jixue.land': 'Land now',
        'hud.jixue.return': 'Jump and catch',
        'move.jixue.skyfall': 'Skyfall',
        'move.jixue.cyclone': 'Sky Reaver',
        'move.jixue.rebound': 'Thunder Rebound',
        'combat.jixue.repulse': 'Scale Burst · She takes flight',
        'combat.jixue.gale': 'Razor Gale · Mount during recovery',
        'combat.jixue.rebound': 'Rebound · Swing in air to catch, swing again to return',
        'combat.jixue.cyclone': 'Sky Reaver · Land before the vortex closes',
        'combat.jixue.read': 'Counter read · Parry, shoot a cloud, link pylons or mount',
        'combat.jixue.half': 'Half impact · Change your counter',
        'combat.jixue.double': 'Twin Reversal · Guard shattered',
        'combat.jixue.dome': 'Frostfall · Find a roof or hide from her gaze',
        'combat.jixue.cover': 'Frostfall · Sheltered',
        'move.jixue.dash': 'Thunderclaw Dive',
        'move.jixue.eclipse': 'Celestial Eclipse',
        'move.jixue.frost': 'Breath of the Azure Horn',
        'move.jixue.hail': 'Hail of Heaven',
        'move.jixue.lance': 'Twin Thunderfangs',
        'move.jixue.petal': 'Mirror Rings',
        'move.jixue.ring': 'Coiling Tempest',
        'move.jixue.star': 'Six Bolts of the Horn',
        'move.jixue.tail': 'Rime Sweep',
        'move.jixue.thunder': 'Call of Thunder',
        'move.jixue.wave': 'Sundering Claws',
        'nav.jixue.altar': '§bFrostheaven Altar',
        'nav.jixue.arrived': 'Arrived',
        'nav.jixue.back': '↓ Turn back',
        'nav.jixue.disabled': '§7Sanctum generation is off. No known altar nearby.',
        'nav.jixue.forward': '↑ Straight ahead',
        'nav.jixue.guide': '%s  §f%s  §e%s blocks%s  §7X %s  Z %s',
        'nav.jixue.higher': ' ↑%s blocks',
        'nav.jixue.left': '← Left %s°',
        'nav.jixue.level': 'Above or below',
        'nav.jixue.lower': ' ↓%s blocks',
        'nav.jixue.missing': '§7No sanctum found. Try the bamboo jungle.',
        'nav.jixue.overworld': '§bDragonseeker §7· Seek the dragon in the Overworld.',
        'nav.jixue.pending': 'Awaiting confirmation',
        'nav.jixue.predicted': '§7Possible Sanctum',
        'nav.jixue.right': '→ Right %s°',
        'palette.jixue.auto': 'Resource pack',
        'palette.jixue.jade': 'Jade Sky · Golden horns, jade eyes',
        'palette.jixue.violet': 'Moonwhite · Silver horns, violet eyes',
        'relic.jixue.aim': '§bSinew of Jixue §f· Aim above eye level within 24 blocks.',
        'relic.jixue.blade': '§bCloud Cleaver §7[Frostblade]',
        'relic.jixue.charged': '§6Aegis ready (%s%%) §7· §eSneak and use to release the beam.',
        'relic.jixue.charging': '§bMirror Aegis §7[%s%% charged]',
        'relic.jixue.parry': '§bMirror Parry §7· §fCharge §e%s%%',
        'relic.jixue.ready': '§6Mirror Aegis §e[Ready · Sneak and use]',
        'relic.jixue.to_blade': '§bFrostblade §7· Build Frost Marks and dash through foes.',
        'relic.jixue.to_whip': '§dSpine Lash §7· Sweep seven blocks to detonate Frost Marks.',
        'relic.jixue.whip': '§dCloud Cleaver §7[Spine Lash]',
        'tip.jixue.aegis': '§7Parry within 10 ticks to stun foes and store lightning.',
        'tip.jixue.aegis_use': '§6At 70 charge, sneak and use to unleash the mirror beam.',
        'tip.jixue.altar': '§7Offer jade or an edict. The altar remembers your victories.',
        'tip.jixue.astrolabe': '§7Read the stars. Follow the frost.',
        'tip.jixue.astrolabe_use': '§3Use to seek an altar. Hold to navigate.',
        'tip.jixue.cleaver': '§7Sneak and use to switch between blade and lash.',
        'tip.jixue.cleaver_use': '§3The blade marks foes. The lash detonates marks within seven blocks.',
        'tip.jixue.edict': '§7An imperial writ of violet and gold.',
        'tip.jixue.edict_use': '§dUse at the Frostheaven Altar to awaken Ascended Jixue.',
        'tip.jixue.heart': '§7The dragon’s last breath, warm with thunder.',
        'tip.jixue.heart_use': '§bUse with the standalone Setsu mod to summon the maiden.',
        'tip.jixue.horn': '§7Sever a horn from the dragon’s back for an extra shard.',
        'tip.jixue.override': 'Jixue · %s (local override)',
        'tip.jixue.pack': 'Jixue · %s (resource pack)',
        'tip.jixue.palette_error': 'Could not change the dragon’s colors. Check %s and the palette setting.',
        'tip.jixue.pearl': '§7Tap to cast. Strike or shoot the pearl to split the bolt three ways.',
        'tip.jixue.pearl_use': '§3Hold to ride the updraft.',
        'tip.jixue.pylon': '§7Charge with lightning. Ring it empty-handed while sneaking to lure Jixue.',
        'tip.jixue.scale': '§7Forge relics or mend them at an anvil.',
        'tip.jixue.seal': '§7Stars carved in jade part the clouds.',
        'tip.jixue.seal_use': '§3Use at an altar or in open ground to summon Jixue.',
        'tip.jixue.trophy': '§6Place to reveal the floating pearl of the celestial astrolabe.',
        'itemGroup.jixue': 'Jixue · White Dragon',
        'entity.jixue.white_dragon': 'Jixue, the White Dragon',
        'entity.jixue.dragon_remains': 'Remains of Jixue',
        'entity.jixue.storm_eye': 'Eye of the Storm',
        'item.jixue.dragon_sinew': 'Sinew of Jixue',
        'tip.jixue.sinew.aim': 'Use on a block above eye level within 24 blocks to leap toward it.',
        'tip.jixue.sinew.glide': 'Grants brief Slow Falling. Reusable with a 6 second cooldown.',
        'tip.jixue.sinew.grip': 'Use to draw sinew  ·  Sneak and use to bid farewell',
        'tip.jixue.sinew.empty': 'Reverse scale  ·  Empty your main hand',
        'tip.jixue.sinew.draw': 'Sinew %s%%  ·  Back away to pull, sneak to release',
        'tip.jixue.sinew.bow': 'Farewell %s%%  ·  Stay crouched to let the sinew go',
        'tip.jixue.sinew.busy': 'Another player is holding the scale',
        'entity.jixue.dragon_part': 'Jixue Dragon Part',
        'entity.jixue.sky_pearl': 'Suspended Sky Pearl',
        'entity.jixue.storm_wisp': 'Storm Pearl Wisp',
        'item.jixue.seal': 'Jade of Awakening',
        'item.jixue.heart': 'Pearl of Jixue',
        'item.jixue.eclipse_edict': 'Edict of the Celestial Eclipse',
        'item.jixue.astrolabe': 'Dragonseeker Astrolabe',
        'item.jixue.frost_scale': 'Frostwyrm Reverse Scale',
        'item.jixue.thunder_horn': 'Thunderclad Dragon Horn',
        'item.jixue.cloud_cleaver': 'Cloud Cleaver',
        'item.jixue.sky_pearl': 'Sky-Sovereign Pearl',
        'item.jixue.mirror_aegis': 'Mirror Aegis of Reversal',
        'block.jixue.rime_bank': 'Rime Bank',
        'block.jixue.ruin_stone': 'Dragon Seal Stone',
        'block.jixue.ruin_ashlar': 'Weathered Seal Ashlar',
        'block.jixue.ruin_tile': 'Jade Glazed Roof Tile',
        'block.jixue.ruin_copper': 'Oxidized Seal Copper',
        'block.jixue.ruin_gold': 'Gilded Seal Bronze',
        'block.jixue.ruin_ivory': 'Frost Ivory Stone',
        'block.jixue.ruin_key_fret': 'Key-Fret Frieze',
        'block.jixue.ruin_timber': 'Lacquer Ruin Timber',
        'block.jixue.ruin_seal': 'Live Thunder Seal',
        'block.jixue.ruin_silk': 'Ceremonial Silk Banner',
        'block.jixue.ruin_lantern': 'Palace Lattice Lantern',
        'block.jixue.ruin_mask': 'Dormant Dragon Mask',
        'block.jixue.ruin_slate': 'Deep Seal Slate',
        'block.jixue.ruin_snow_stone': 'Snow-Capped Seal Stone',
        'block.jixue.ruin_iron': 'Forged Seal Iron',
        'block.jixue.ruin_stud': 'Luminous Gilded Boss',
        'block.jixue.frost_altar': 'Frostheaven Altar',
        'block.jixue.storm_pylon': 'Storm-Binding Pylon',
        'block.jixue.dragon_trophy': 'Celestial Astrolabe Trophy',
        'effect.jixue.frost_mark': 'Frost Mark',
        'effect.jixue.storm_resonance': 'Storm Resonance',
        'advancements.jixue.root.title': 'Seeking the Cloudsea',
        'advancements.jixue.root.description': 'Craft a Jade of Awakening or Dragonseeker Astrolabe',
        'advancements.jixue.awaken.title': 'Awakening Above the Clouds',
        'advancements.jixue.awaken.description': 'Confront Jixue, the White Dragon',
        'advancements.jixue.double_parry.title': 'Resonant Deflection',
        'advancements.jixue.double_parry.description': 'Chain two Perfect Deflects to unleash Resonant Riposte',
        'advancements.jixue.lightning_reversal.title': 'Mid-Air Lightning Reversal',
        'advancements.jixue.lightning_reversal.description': 'Catch ancient dragon lightning mid-air and hurl it back before landing',
        'advancements.jixue.pylon_snare.title': 'Chains of Thunder',
        'advancements.jixue.pylon_snare.description': 'Call Jixue to a charged pylon or link two pylons with a seal to snare her',
        'advancements.jixue.pearl_disrupt.title': 'Shatter the Channel',
        'advancements.jixue.pearl_disrupt.description': 'Disrupt Jixue while channeling storm energy through her Pearl',
        'advancements.jixue.horn_sever.title': 'Crown of the Skyfall',
        'advancements.jixue.horn_sever.description': 'Mount the moving dragon spine and execute a Horn Sever at her skull',
        'advancements.jixue.slay_dragon.title': 'Dragon Felled',
        'advancements.jixue.slay_dragon.description': 'Vanquish Jixue, the White Dragon',
        'advancements.jixue.forge_relic.title': 'Frost-Thunder Armaments',
        'advancements.jixue.forge_relic.description': 'Forge Cloud Cleaver, Sky-Sovereign Pearl, or Mirror Aegis',
        'advancements.jixue.slay_ascended.title': 'Sovereign of the Eclipse',
        'advancements.jixue.slay_ascended.description': 'Vanquish the Ascended Eclipse Dragon via the Edict',
        'advancements.jixue.no_hit.title': 'Untouched Snowfall',
        'advancements.jixue.no_hit.description': 'Vanquish Jixue without taking a single hit',
    }
    for key, names in voice_captions.items():
        zh['subtitles.jixue.dragon.' + key] = names[0]
        en['subtitles.jixue.dragon.' + key] = names[1]
    _stamp(z, 'assets/jixue/lang/zh_cn.json', zh)
    _stamp(z, 'assets/jixue/lang/en_us.json', en)
