"""Two procedural dragon-only material atlases and vanilla resource-pack selectors for 26.4."""
from collections import defaultdict
from io import BytesIO
import json
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile

SRC = Path(__file__).resolve().parent
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))

from materials import BASE_UV, PALETTE_TILES, STYLES, UV, render_tile, surface
from form import V, rot, rz

ROOT = SRC.parents[1]
ART = ROOT / 'art'
OUTPUT = ART / 'variants'
PACKS = ROOT / 'resourcepacks'
TITLES = {'jade': '碧霄 · 金角碧瞳', 'violet': '月白 · 银角紫瞳'}


def validate_atlas_layout():
    """Verify every box/face in dragon.json maps cleanly to non-overlapping 24x24+4px slots."""
    raw = json.loads((ART / 'work/dragon.json').read_text('utf8'))
    used = set()
    for box in raw:
        for side in ('up', 'south', 'north', 'east', 'west', 'down'):
            original = box.get('detail', {}).get(side, box['mat'])
            tile = surface(box['g'], original, side, box.get('n'))
            assert tile in UV and tile in PALETTE_TILES, (box['g'], box.get('n'), original, side, tile)
            used.add(tile)
    cells = []
    for tile in PALETTE_TILES:
        x0, y0, x1, y1 = UV[tile]
        assert x1 - x0 == 24 and y1 - y0 == 24, (tile, UV[tile])
        assert x0 >= 4 and y0 >= 4 and x1 + 4 <= 512 and y1 + 4 <= 512, (tile, UV[tile])
        cells.append((tile, x0 - 4, y0 - 4, x1 + 4, y1 + 4))
    for i, (t1, ax0, ay0, ax1, ay1) in enumerate(cells):
        for t2, bx0, by0, bx1, by1 in cells[i + 1:]:
            overlap = ax0 < bx1 and ax1 > bx0 and ay0 < by1 and ay1 > by0
            assert not overlap, (t1, t2, UV[t1], UV[t2])
    return len(used)


def atlas_for(style, _source=None):
    """Build a standalone 512x512 procedural dragon texture atlas for `style`."""
    from PIL import Image
    assert style in STYLES, style
    out = Image.new('RGB', (512, 512), '#2c253f' if style == 'violet' else '#142e3f')
    for tile in PALETTE_TILES:
        x, y, _, _ = UV[tile]
        cell = Image.new('RGB', (24, 24))
        cell.putdata(render_tile(style, tile))
        # Four-pixel gutters keep mipmap seams off every UV boundary.
        for v in range(-4, 28):
            for u in range(-4, 28):
                out.putpixel((x + u, y + v), cell.getpixel((min(23, max(0, u)), min(23, max(0, v)))))
    return out


def icon(style):
    from PIL import Image, ImageDraw
    jade = style == 'jade'
    dark, mid, metal, light, heart = (
        ('#0b2236', '#1c6072', '#f4bd69', '#fff6e3', '#33ecdd') if jade else
        ('#211732', '#5b5184', '#bfb7ea', '#fff9ff', '#b07dff')
    )
    im = Image.new('RGB', (48, 48), dark)
    d = ImageDraw.Draw(im)
    for side in (-1, 1):
        def trace(points, c, w=2):
            d.line([(24 + side * x, y) for x, y in points], fill=c, width=w)
        trace([(2, 40), (7, 35), (11, 26), (15, 22), (21, 21)], mid, 3)
        trace([(7, 21), (11, 15), (18, 10), (19, 5)], metal, 3)
        trace([(11, 14), (10, 9), (12, 5)], light)
        trace([(16, 11), (20, 12), (22, 10)], light)
        trace([(2, 21), (10, 26), (16, 24)], light, 3)
        trace([(11, 29), (6, 28), (3, 34)], heart)
        trace([(9, 31), (16, 29), (20, 34)], metal, 1)
        trace([(1, 39), (5, 37), (6, 34)], light)
    for r, c in [(6, metal), (4, mid), (3, heart)]:
        d.polygon([(24, 18 - r), (24 + r, 18), (24, 18 + r), (24 - r, 18)], fill=c)
    d.point((23, 17), light)
    return im.resize((144, 144), Image.Resampling.NEAREST)


def encode(im):
    b = BytesIO()
    im.save(b, 'PNG', optimize=True)
    return b.getvalue()


def export():
    OUTPUT.mkdir(exist_ok=True)
    PACKS.mkdir(exist_ok=True)
    used_count = validate_atlas_layout()
    for style, title in TITLES.items():
        image = atlas_for(style)
        data = encode(image)
        (OUTPUT / (style + '.png')).write_bytes(data)
        meta = {'pack': {'description': f'霁雪  ·  {title}   |   白龙 26.4', 'min_format': [104, 0], 'max_format': [104, 0]}}
        path = PACKS / f'Jixue-{style.title()}-26.4.zip'
        with ZipFile(path, 'w', ZIP_DEFLATED) as z:
            z.writestr('pack.mcmeta', json.dumps(meta, ensure_ascii=False))
            z.writestr('pack.png', encode(icon(style)))
            z.writestr('assets/jixue/dragon_palette.txt', style + '\n')
            item = 'dragon_jade' if style == 'jade' else 'dragon'
            z.writestr('assets/jixue/items/dragon.json', json.dumps(
                {'model': {'type': 'minecraft:model', 'model': 'jixue:item/' + item}}))
            z.writestr(f'assets/jixue/textures/item/dragon_{style}.png', data)
        print('Dragon palette', style, len(data), 'bytes', f'({used_count} active tiles)')


def _dragon_element(box):
    """Convert one authored cuboid directly to 26.4 model coordinates."""
    center = [(value - origin) * .164 + 8 for value, origin in zip(box['c'], (0, 12, 0), strict=True)]
    half = [value * .082 for value in box['s']]
    low = [round(c - h, 6) for c, h in zip(center, half, strict=True)]
    high = [round(c + h, 6) for c, h in zip(center, half, strict=True)]
    if min(low) < -16 or max(high) > 32 or min(half) <= .0009:
        raise ValueError(f"Out-of-bounds cuboid in {box['g']}")
    el = {'from': low, 'to': high}
    if any(box['a']):
        el['rotation'] = {'origin': [round(c, 6) for c in center], **dict(zip('xyz', box['a'], strict=True))}
    light = box['glow']
    if box['n'] == 'Antler' and box['mat'] != 'honey':
        light = {'gold': 4, 'lightgold': 7, 'ivory': 9}[box['mat']]
    elif box['g'].startswith('02 Mane/Ornaments') and box['mat'] == 'moon':
        light = 7
    if light:
        el['light_emission'] = light
    faces = {}
    for side in ('up', 'south', 'north', 'east', 'west', 'down'):
        material = box.get('detail', {}).get(side, box['mat'])
        tile = surface(box['g'], material, side, box['n'])
        faces[side] = {'uv': [v / 32 for v in UV[tile]], 'texture': '#atlas'}
    el['faces'] = faces
    return el


def _display():
    def view(scale, rotation=(0, 0, 0), y=0):
        return {'rotation': rotation, 'translation': [0, y, 0], 'scale': [scale] * 3}

    views = {'gui': view(.343, (8, -7, 0)), 'ground': view(.177, y=2.2),
             'fixed': view(.361, (0, 180, 0)), 'head': view(.34, (0, 180, 0), 14)}
    for hand in ('left', 'right'):
        views[f'firstperson_{hand}hand'] = view(.228, (0, 154, 0), 2)
        views[f'thirdperson_{hand}hand'] = view(.21, (0, 180, 0), 3)
    return views


def _eyelids(sockets):
    """Two non-emissive porcelain lids, fitted to the left and right eye sockets."""
    result = []
    for side, box in zip((-1, 1), sorted(sockets, key=lambda b: b['c'][2]), strict=True):
        axes = rot(*box['a'])
        unit = box['s'][0] / 10.21
        # Local heights use the eye coordinates in long.face. The glints project
        # further from the skull than the iris. Cover both with the moving shell.
        for name, x, y, z, width, height, depth, angle in (
                ('ivory', -.15, -.09, 2.64, 9.63, 3.86, 1.18, 0),
                ('mist', -.12, -1.47, 2.98, 9.55, .64, .64, 1),
                ('ink', -.25, -1.97, 2.94, 9.84, .69, .81, 3)):
            center = V(box['c']) + axes(V(x, y, side * z)) * unit
            size = V(width, height, depth) * unit
            result.append(_dragon_element(dict(box, c=center, s=size, a=(axes @ rz(angle)).euler(),
                                                n=name, mat=name, glow=0)))
    return result


def write_models(archive, part_count):
    """Build the two palettes directly from dragon.json, in flight.bin joint order."""
    def write(path, model):
        archive.writestr(f'assets/jixue/{path}.json', json.dumps(model, separators=(',', ':')))

    def textures(style):
        texture = 'jixue:item/dragon_' + style
        return {'atlas': texture, 'particle': texture}

    def mesh(key, elements, **options):
        path = 'models/item/' + key
        write(path, {'textures': textures('violet'), **options, 'elements': elements})
        write(path.replace('/dragon', '/dragon_jade'), {
            'parent': 'jixue:item/' + key, 'textures': textures('jade')})

    groups = defaultdict(list)
    body, sockets = [], []
    branches = [[], []]
    antlers = 0
    for box in json.loads((ART / 'work/dragon.json').read_text('utf8')):
        element = _dragon_element(box)
        body.append(element)
        if box['n'] == 'Antler':
            # long.antler emits R then L. Leave two basal segments and the gold collars
            # on the skull. Keep the same pivots and side order as flight.py.
            side, joint = divmod(antlers, 16)
            antlers += 1
            if joint >= 2:
                branches[1 - side].append(element)
                continue
        # The skull is a single rigid part, with the jaw animated separately.
        key = box['g']
        if key.startswith('01 Head/') and 'Chin' not in key:
            key = 'head'
        groups[key].append(element)
        if box['n'] == 'eyeSocket':
            sockets.append(box)
    if len(groups) != part_count or len(sockets) != 2 or antlers != 32:
        raise ValueError('Dragon cuboids do not match the flight rig')
    lids = _eyelids(sockets)

    mesh('dragon', body, display=_display())
    write('items/dragon', {'model': {'type': 'minecraft:model', 'model': 'jixue:item/dragon_jade'}})
    for i, key in enumerate(sorted(groups)):
        mesh(f'motion/dragon/p{i}', groups[key])
    for style, suffix in [('violet', ''), ('jade', '_jade')]:
        for side, pieces in enumerate(branches):
            key = f'dragon_horn_{side}{suffix}'
            write('models/item/' + key, {'textures': textures(style), 'elements': pieces})
            write('items/' + key, {'model': {'type': 'minecraft:model', 'model': 'jixue:item/' + key}})
        key = 'dragon_lids' + suffix
        write('models/item/' + key, {'textures': textures(style), 'elements': lids})
        write('items/' + key, {'model': {'type': 'minecraft:model', 'model': 'jixue:item/' + key}})
        entries = [
            {'threshold': i, 'model': {'type': 'minecraft:model', 'model': f'jixue:item/motion/dragon{suffix}/p{i}'}}
            for i in range(part_count)
        ]
        write('items/dragon_parts' + suffix, {'model': {
            'type': 'minecraft:range_dispatch', 'property': 'minecraft:custom_model_data',
            'index': 0, 'entries': entries, 'fallback': entries[0]['model']}})


if __name__ == '__main__':
    export()
