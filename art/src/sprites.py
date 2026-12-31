"""Bake the altar meshes, hand-painted icons and grove blocks."""
import io
import json
from itertools import product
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
    '2': '4a504a', '3': '5a625c', '4': '6a7269',  # sentinel shell
}


def _stamp(z, path, data):
    z.writestr(path, json.dumps(data, ensure_ascii=False, separators=(",", ":")))


def _png_from_rows(rows, palette=PAL):
    h, w = len(rows), len(rows[0])
    im = Image.new('RGBA', (w, h))
    for y, row in enumerate(rows):
        assert len(row) == w, (y, len(row), w)
        for x, c in enumerate(row):
            if c != '.':
                im.putpixel((x, y), tuple(bytes.fromhex(palette[c] + 'ff')))
    buf = io.BytesIO()
    im.save(buf, format='PNG')
    return buf.getvalue()


def _item_pixel(z, key, rows, handheld=False):
    disc = key.startswith('music_disc_')
    z.writestr(f'assets/jixue/textures/item/{key}.png', _png_from_rows(rows, VINYL if disc else PAL))
    model = {'type': 'minecraft:model', 'model': f'jixue:item/{key}'}
    if key == 'cloud_cleaver':
        model = {'type': 'minecraft:condition', 'property': 'minecraft:component',
                 'predicate': 'minecraft:custom_data', 'value': '{whip:1b}',
                 'on_false': model, 'on_true': {'type': 'minecraft:model', 'model': 'jixue:item/spine_whip'}}
    if key != 'spine_whip':
        _stamp(z, f'assets/jixue/items/{key}.json', {'model': model})
    parent = 'minecraft:item/handheld' if handheld else 'minecraft:item/generated'
    if disc:
        parent = 'minecraft:item/template_music_disc'
    _stamp(z, f'assets/jixue/models/item/{key}.json',
           {'parent': parent, 'textures': {'layer0': f'jixue:item/{key}'}})


def _piece(x, y, z, width, height, depth=None):
    return [x, y, z], [x + width, y + height, z + (depth or width)]


def _mesh(boxes):
    # Check the layer just outside each face at bake time. Any exposed pixel
    # keeps the whole quad and its vanilla UV projection.
    axes = (('west', 'east'), ('down', 'up'), ('north', 'south'))
    textures = {'up': '#top', 'down': '#bottom'}
    volumes = [[range(a, b) for a, b in zip(lo, hi)] for lo, hi in boxes]
    occupied = {p for volume in volumes for p in product(*volume)}
    elements = []
    for (lo, hi), volume in zip(boxes, volumes):
        faces = {}
        for axis, (negative, positive) in enumerate(axes):
            layer = volume.copy()
            for face, edge in ((negative, lo[axis] - 1), (positive, hi[axis])):
                layer[axis] = (edge,)
                if any(p not in occupied for p in product(*layer)):
                    faces[face] = {'texture': textures.get(face, '#side')}
        if lo[1] == 0:
            faces['down']['cullface'] = 'down'
        elements.append({'from': lo, 'to': hi, 'faces': faces})
    return elements


def _octagon(inset, y, height, cut):
    span = 16 - 2 * inset
    yield _piece(inset, y, inset + cut, span, height, span - 2 * cut)
    for z in (inset, 16 - inset - cut):
        yield _piece(inset + cut, y, z, span - 2 * cut, height, cut)


def _corners(inset, y, width, height):
    for x, z in product((inset, 16 - inset - width), repeat=2):
        yield _piece(x, y, z, width, height)


def _rails(inset, y, width, height, depth):
    start = (16 - width) // 2
    for edge in (inset, 16 - inset - depth):
        yield _piece(start, y, edge, width, height, depth)
        yield _piece(edge, y, start, depth, height, width)


MODELS = {
    'frost_altar': _mesh([
        # Four dragon faces stand one pixel proud of the stone, below a recessed jade pool.
        _piece(0, 0, 0, 16, 2),
        _piece(1, 2, 1, 14, 1),
        _piece(3, 3, 3, 10, 7),
        *_corners(2, 3, 1, 7),
        *_rails(2, 4, 8, 5, 1),
        _piece(0, 10, 0, 16, 2),
        *_rails(0, 12, 10, 1, 2),
        *_corners(0, 12, 3, 2),
        *_corners(0, 14, 2, 2),
    ]),
    'storm_pylon': _mesh([
        # A narrow lightning core hangs between the four conductors.
        *_octagon(1, 0, 2, 2),
        _piece(3, 2, 3, 10, 1),
        _piece(4, 3, 4, 8, 1),
        _piece(6, 4, 6, 4, 8),
        *_corners(4, 4, 2, 8),
        _piece(4, 12, 4, 8, 1),
        *_octagon(3, 13, 2, 2),
        _piece(5, 15, 5, 6, 1),
    ]),
    'dragon_trophy': _mesh([
        # A faceted stem and four raised cardinal points cradle the orbiting pearl.
        *_octagon(1, 0, 2, 3),
        *_octagon(3, 2, 2, 2),
        *_octagon(5, 4, 5, 1),
        *_octagon(2, 9, 1, 3),
        *_rails(2, 10, 4, 1, 2),
    ]),
}


def _block_texture(z, name, rows, palette=PAL):
    z.writestr(f'assets/jixue/textures/block/{name}.png', _png_from_rows(rows, palette))
    return f'jixue:block/{name}'


def _block_assets(z, name, top, side, glow=None):
    base = f'jixue:block/{name}'
    variants = {}
    for lit in (False, True) if glow else (False,):
        suffix = '_lit' if lit else ''
        # Only the recessed inlay changes when the block is powered.
        palette = {**PAL, **glow} if lit else PAL
        textures = {'top': _block_texture(z, name + '_top' + suffix, top, palette),
                    'side': _block_texture(z, name + '_side' + suffix, side, palette)}
        model = {'textures': textures}
        if lit:
            model['parent'] = base
        else:
            textures.update(particle='#side', bottom=textures['top'])
            model.update(parent='minecraft:block/block', elements=MODELS[name])
        _stamp(z, f'assets/jixue/models/block/{name}{suffix}.json', model)
        variants['lit=' + str(lit).lower() if glow else ''] = {'model': base+suffix}
    _stamp(z, f'assets/jixue/blockstates/{name}.json', {'variants': variants})
    _stamp(z, f'assets/jixue/items/{name}.json', {'model': {'type': 'minecraft:model', 'model': base}})


def _mirror(*rows):
    return [row + row[::-1] for row in rows]


# Keep vinyl independent of the grove's numbered stone swatches.
VINYL = dict(zip('012345', ('101322', '191e30', '252e42', '354259', '546884', '899dbc')))
VINYL.update({'t': '49e3ed', 'b': '278bb8', 'l': 'c5faff', 'w': 'f5ffff',
              'd': '24587c', 'y': 'ffcf65', 'g': 'bc703b', 'o': '784244'})


def _record(hifi=False):
    rows = [
        '................', '................', '................',
        '.....11111......',
        '..11133443111...',
        '.1345332233441..',
        '144321lwl123331.',
        '15321tb0bt12341.',
        '133321ltl123451.',
        'd1223322233421d.',
        '.bt112333211tb..',
        '..dbtltttltbd...',
        '.....ddbdd......',
        '................', '................', '................',
    ]
    if hifi:
        gold = str.maketrans('dtb', 'oyg')
        return [row.translate(gold) for row in rows]
    return rows


ITEM_SPRITES = {
    'frost_sentinel_spawn_egg': (False, [
        '......kkkk......',
        '..kk.k4uu4k.kk..',
        '.kHIk4u4433kIHk.',
        '.kLKJ4u4333JKLk.',
        '..kKLJ4333JKKk..',
        '..k3JKK33KKJ2k..',
        '..k4kkkkkkkk2k..',
        '.k4u3llkktl23nk.',
        '.ku43Jt33tJ32nk.',
        '.k44332222332nk.',
        '.kK4433HH3322Jk.',
        '.kLKK3HltH2JJJk.',
        '..kJKGyttgGJJk..',
        '..k33JGggJ222k..',
        '...kk32222nkk...',
        '.....kkkkkk.....',
    ]),
    'music_disc_frost_thunder': (False, _record()),
    'music_disc_frost_thunder_hifi': (False, _record(hifi=True)),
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


# Side rows run from the top of each block down to its feet. The inlay colours
# d/b/t/l are reserved for the pearl and lightning, so the stone keeps its value.
ALTAR_TOP = _tile(
    'IHGDEEGH', 'HGMDCCGM', 'GMIHAMAH', 'DDHMHHMA',
    'ECAHkJdb', 'ECMHJdbt', 'GGAMdbtl', 'HMHAbtls',
)
ALTAR_SIDE = _mirror(
    'IHAAAAAA', 'HGAAAAAA', 'GHGAAAAA', 'GIGEFFDC',
    'DDDCCDCC', 'AAGGHGGH', 'AAGAMBMM', 'AAGBIHMA',
    'AAHBAIHH', 'AAGBMtbG', 'AAGBAHHI', 'AAGBAMGH',
    'AAMMAAMB', 'BGHHGHHG', 'CBCCDDCC', 'MAAABBAA',
)
PYLON_TOP = _tile(
    'AAAAAAAA', 'AACDDDBH', 'ACBBGGGH', 'ADBHGMMC',
    'ADGGIHHG', 'ADGMHHMJ', 'ABGMHMdb', 'AHHCGJbt',
)
PYLON_SIDE = [
    'AAAAAHDFFDHAAAAA', 'AAAIHCDCEDCCHIAA', 'AAAGHGGHHGGHGAAA', 'AAAACBAJJABCAAAA',
    'AAAAHGkkdbHGAAAA', 'AAAACMkkbtMCAAAA', 'AAAABMkbtkMBAAAA', 'AAAAAMdtbbMAAAAA',
    'AAAAAMbbtdMAAAAA', 'AAAABMktbkMBAAAA', 'AAAACMtbkkMCAAAA', 'AAAAHGbdkkGHAAAA',
    'AAAACHGMMGHCAAAA', 'AAAHGHHIIHHGHAAA', 'ADCCDCCBBCCDCCDA', 'AAMABBAAAABBAMAA',
]
TROPHY_TOP = _tile(
    'AAAAAAAA', 'ABCDCGHH', 'ACMGGHIG', 'ADGAMHGI',
    'ACGMpMMv', 'AGHHMvmv', 'AHIGMmpI', 'AHGIvvIw',
)
TROPHY_SIDE = _mirror(
    'AAAAAAAA', 'AAAAAAAA', 'AAAAAAAA', 'AAAAAAAA',
    'AAAAAAAA', 'AAAAAAHI', 'AAHIHGHG', 'AAAAAGIH',
    'AAAAAHMv', 'AAAAAGvp', 'AAAAAHMv', 'AAAAAGHI',
    'AAADCHGG', 'AAABAMGH', 'AGHHIHGG', 'AMABCCBA',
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


# Grey-green tuff and moss stay local to the grove. The lit model uses the same carving.
GROVE = {**PAL, '1': '353d3d', '5': '83887b', '6': '414e34', '7': '58693d',
         '8': '78894e', '9': '9aa55f'}
SEAL_SIDE = [
    '8875544555554788', '7632222222222367', '621GHHHGGHHHG126', '32G1222222221G23',
    '42H21KKKKKK12H24', '42G2121KJ1212G23', '32G2KJ1KJ1JK2G23', '32G2KJ1KK1JK2G24',
    '42G211JKJ2112G24', '42H22KKK1JK22H23', '32G2JK1K1JK12G23', '32G2111KJ1112G23',
    '421G22212222G134', '3321GGGHHGGG1223', '2332111111112332', '2223222233222222',
]
SEAL_TOP = _tile(
    '87745554', '76222222', '721GHHGG', '42G12221',
    '52H21JKK', '52H2JKK1', '52G2KK1G', '42G1K1GH',
)
STELE_SIDE = [
    '8785544554786554', '7664553444677544', '7633442334566443', '6334323344443343',
    '4333214554432234', '3434213444432434', '4443323445532344', '3454433224423433',
    '3444433212234344', '3344332144433344', '4333331244443333', '3332223344333233',
    '2211123333221122', '4555444555554445', '3433333444333334', '2223322222233222',
]
STELE_TOP = [
    '8776455444554788', '7655444344544467', '6544334323444346', '4433344213443344',
    '5433245214433444', '5544212134554334', '4455431124455433', '3444332144433443',
    '3344433212344433', '4334554322333344', '4433455443212445', '3443444333423455',
    '6434333444323444', '7643344444433346', '8764455544333467', '8876554433445678',
]


def _grove_blocks(z):
    directions = ('up', 'down', 'east', 'west', 'north', 'south')
    faces = {d: {'texture': '#end' if d in ('up', 'down') else '#side'} for d in directions}
    stele = _block_texture(z, 'broken_stele', STELE_SIDE, GROVE)
    top = _block_texture(z, 'broken_stele_top', STELE_TOP, GROVE)
    steps = [_piece(0, 0, 0, 16, 6), _piece(0, 6, 0, 12, 3, 16),
             _piece(0, 9, 0, 9, 3, 16), _piece(0, 12, 0, 5, 3, 16)]
    _stamp(z, 'assets/jixue/models/block/broken_stele.json', {
        'parent': 'minecraft:block/block', 'elements': _mesh(steps),
        'textures': {'particle': '#side', 'side': stele, 'top': top, 'bottom': '#top'}})
    _stamp(z, 'assets/jixue/blockstates/broken_stele.json', {'variants': {'': {'model': stele}}})

    seal = _block_texture(z, 'jade_seal', SEAL_SIDE, GROVE)
    top = _block_texture(z, 'jade_seal_top', SEAL_TOP, GROVE)
    _stamp(z, 'assets/jixue/models/block/jade_seal.json', {
        'parent': 'minecraft:block/cube_column', 'textures': {'side': seal, 'end': top}})

    # Ice grows from opposite corners without changing the walking surface.
    lit = {**GROVE, 'J': PAL['t'], 'K': PAL['l'], 'H': PAL['I']}
    side = _block_texture(z, 'jade_seal_lit', SEAL_SIDE, lit)
    end = _block_texture(z, 'jade_seal_top_lit', SEAL_TOP, lit)
    elements = [{'from': [0, 0, 0], 'to': [16, 16, 16],
                 'faces': {d: dict(face, cullface=d) for d, face in faces.items()}}]
    ice = {d: {'texture': '#ice', 'uv': [1, 2, 5, 10]} for d in directions if d != 'down'}
    for x, z0, w, h, angle in ((1, 11, 2, 4, -22.5), (3, 12, 1, 2, 0), (12, 2, 2, 3, 22.5), (14, 1, 1, 2, 0)):
        elements.append({'from': [x, 15.5, z0], 'to': [x+w, 16+h, z0+w], 'faces': ice,
                         'rotation': {'origin': [x, 16, z0], 'axis': 'z', 'angle': angle}})
    _stamp(z, 'assets/jixue/models/block/jade_seal_lit.json', {
        'parent': 'minecraft:block/block', 'elements': elements,
        'textures': {'particle': side, 'side': side, 'end': end, 'ice': 'minecraft:block/blue_ice'}})
    _stamp(z, 'assets/jixue/blockstates/jade_seal.json', {
        'variants': {'lit=false': {'model': seal}, 'lit=true': {'model': side}}})


def _cube(z, name, rows, variants=None):
    base = _block_texture(z, name, rows)
    _stamp(z, f'assets/jixue/models/block/{name}.json',
           {'parent': 'minecraft:block/cube_all', 'textures': {'all': base}})
    _stamp(z, f'assets/jixue/blockstates/{name}.json', {'variants': variants or {'': {'model': base}}})


def write_sprites(z):
    _grove_blocks(z)
    for key, (handheld, rows) in ITEM_SPRITES.items():
        _item_pixel(z, key, rows, handheld=handheld)

    _cube(z, 'wind_eye', _tile(
        'IHGMBBJG', 'HGMABGKt', 'GMAMGJtl', 'MAMGKtlb', 'BBGKlsbM', 'BGJtsbMG', 'JKtlbMGI', 'GtlbMGIs'))
    _cube(z, 'rime_bank', _mirror(
        'shhhhhsh', 'hhhiihhh', 'ihiiiihh', 'iiiuhihi', 'uiiuhiui', 'iuiihiui', 'iuiihiii', 'iuuiiiii',
        'uiuiiiii', 'uuiiuuii', 'uuiiuuii', 'auiuuuiu', 'uuiuuuiu', 'uuuuuuiu', 'uauuuuuu', 'aauuuaau'),
        {f'age={age}': {'model': f'minecraft:block/brittle_ice_{age}' if age else 'jixue:block/rime_bank'}
         for age in range(4)})
    # Block textures and models
    _block_assets(z, 'frost_altar', ALTAR_TOP, ALTAR_SIDE, {'d': PAL['t'], 'b': PAL['l'], 't': PAL['s'], 'l': PAL['s']})
    _block_assets(z, 'storm_pylon', PYLON_TOP, PYLON_SIDE, {'d': PAL['v'], 'b': PAL['p'], 't': PAL['s']})
    _block_assets(z, 'dragon_trophy', TROPHY_TOP, TROPHY_SIDE)
    # Mob effect icons
    z.writestr('assets/jixue/textures/mob_effect/snow_blessing.png', _png_from_rows(_tile(
        '.........', '........t', '...l..t.s', '...st..sl', '....ls.sl', '.....lssl', '..tl..lsl', '...lsl.ts', '.tssllslw')))
    z.writestr('assets/jixue/textures/mob_effect/frost_mark.png', _png_from_rows(EFFECT_FROST_MARK))
    z.writestr('assets/jixue/textures/mob_effect/storm_resonance.png', _png_from_rows(EFFECT_STORM_RESONANCE))
