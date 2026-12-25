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
    _stamp(z, f'assets/jixue/items/{key}.json',
           {'model': {'type': 'minecraft:model', 'model': f'jixue:item/{key}'}})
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


ITEM_SPRITES = {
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


def _mirror(*rows):
    return [row + row[::-1] for row in rows]


def _tile(*quadrant):
    return _mirror(*quadrant, *reversed(quadrant))


def _lit(rows, glow):
    # Illuminate only the inlay, leaving the carved stone border intact.
    colors = str.maketrans('dbtlgoy', glow + 'ygy')
    return [row.translate(colors) for row in rows]


ALTAR_TOP = _tile(
    'nauuuuun', 'ayggnngg', 'ugankkgy', 'ugnkdbkb',
    'unkdbtkd', 'unkbtkgb', 'uggkkgyt', 'ngybdbtl',
)
ALTAR_SIDE = _mirror(
    'naaauuui', 'ugaaaggy', 'ankkokkn', 'knkkaddk',
    'uankdbbk', 'unbkkdtb', 'unkbbkkt', 'nkgkbtkg',
    'nkogkkgy', 'unkddkgb', 'unbdkakt', 'uankdbdk',
    'knkkaaan', 'agggkkgg', 'ngooggyy', 'kknnnnnn',
)
PYLON_TOP = _tile(
    'knauuank', 'nkgddgkn', 'agkyykgb', 'udykkytb',
    'udykdkdb', 'agkykkdt', 'nkgtddbt', 'knbbbtll',
)
PYLON_SIDE = _mirror(
    'nnuaaatl', 'nnnuiahh', 'nnnaknaa', 'nnnkaadb',
    'nnnkuhkd', 'nnnkaubk', 'nnnknkdt', 'nnnkaatl',
    'nnnknkdt', 'nnnkaubk', 'nnnkuhkd', 'nnnkaadb',
    'nnnknaaa', 'naiuuuui', 'nagoonna', 'knnnnnnn',
)

TROPHY_TOP = _tile(
    'knggyggk', 'ngyokogy', 'gykmmkgy', 'gomvpkmg',
    'ykmpkygv', 'gokkygyp', 'gggmgykw', 'kyygvpws',
)
TROPHY_SIDE = _mirror(
    'nuiggyww', 'angooggo', 'ogkmmvkg', 'kmgkvgkg',
    'nmypggky', 'nmkgygkp', 'nmvkggpw', 'nmpvkyws',
    'nmvkgypw', 'nmkgggkp', 'nmgkvpkg', 'kogkmvmk',
    'ngygkkgg', 'gyogyyww', 'oggggooo', 'kknnnnnn',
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


def write_all(z, voice_captions):
    # 1. Item sprites & models
    for key, (handheld, rows) in ITEM_SPRITES.items():
        _item_pixel(z, key, rows, handheld=handheld)

    # 2. Block textures, blockstates & block-item models
    _block_assets(z, 'frost_altar', ALTAR_TOP, ALTAR_SIDE, 'tlss')
    _block_assets(z, 'storm_pylon', PYLON_TOP, PYLON_SIDE, 'vpls')
    _block_assets(z, 'dragon_trophy', TROPHY_TOP, TROPHY_SIDE)
    _stamp(z, 'data/minecraft/tags/block/mineable/pickaxe.json',
           {'replace': False, 'values': [f'jixue:{name}' for name in MODELS]})

    # 3. Mob effect 18x18 icons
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

    # 5. Handcrafted 11-node Advancement Tree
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
    _advancement(z, 'horn_sever', 'awaken', 'jixue:thunder_horn', 'challenge', impossible)
    _advancement(z, 'slay_dragon', 'awaken', 'jixue:frost_scale', 'goal', impossible)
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
    _advancement(z, 'slay_ascended', 'slay_dragon', 'jixue:dragon_trophy', 'challenge', impossible)
    _advancement(z, 'no_hit', 'slay_dragon', 'jixue:eclipse_edict', 'challenge', impossible, hidden=True)

    # 6. Complete bilingual zh_cn / en_us localization
    zh = {
        'itemGroup.jixue': '霁雪 · 白龙降世',
        'entity.jixue.white_dragon': '霁雪 · 白龙',
        'entity.jixue.maiden': '霁雪 · 旧存档占位',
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
        'block.jixue.frost_altar': '霜天祭坛',
        'block.jixue.storm_pylon': '引雷镇龙碑',
        'block.jixue.dragon_trophy': '霁雪星盘奖杯',
        'effect.jixue.frost_mark': '寒霜印记',
        'effect.jixue.storm_resonance': '雷返共鸣',
        'advancements.jixue.root.title': '叩玉寻云',
        'advancements.jixue.root.description': '铸就唤龙玉或寻龙星盘，踏上寻访云海霜天台之路',
        'advancements.jixue.awaken.title': '云海初醒',
        'advancements.jixue.awaken.description': '直面凌空盘踞的霁雪白龙',
        'advancements.jixue.double_parry.title': '照返惊雷',
        'advancements.jixue.double_parry.description': '短时间内连续两次精准照返白龙攻势，触发双照返反噬',
        'advancements.jixue.lightning_reversal.title': '凌空雷返',
        'advancements.jixue.lightning_reversal.description': '在半空截留古龙天雷，于落地前挥击反劈白龙',
        'advancements.jixue.pylon_snare.title': '锁龙雷链',
        'advancements.jixue.pylon_snare.description': '引诱白龙落雷充能两座镇龙碑，拉出锁龙雷链拽停白龙',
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
        'itemGroup.jixue': 'Jixue · White Dragon',
        'entity.jixue.white_dragon': 'Jixue, the White Dragon',
        'entity.jixue.maiden': 'Jixue · Legacy placeholder',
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
        'advancements.jixue.pylon_snare.description': 'Snare Jixue between two charged Storm-Binding Pylons',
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
