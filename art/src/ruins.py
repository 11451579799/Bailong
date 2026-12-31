"""Derive block models from the ruin tag and the authored 16 px textures."""
import json
from pathlib import Path


def write_ruins(archive):
    resources = Path(__file__).resolve().parents[2] / 'src/main/resources'
    tag = resources / 'data/jixue/tags/block/ruin_blocks.json'
    textures = resources / 'assets/jixue/textures/block'

    def write(key, model):
        archive.writestr(f'assets/jixue/{key}.json', json.dumps(model, separators=(',', ':')))

    for entry in json.loads(tag.read_text('utf8'))['values']:
        name = entry.removeprefix('jixue:')
        base = f'jixue:block/{name}'
        if name == 'ruin_snow_stone':
            parent = 'cube_bottom_top'
            faces = {'top': base + '_top', 'side': base + '_side', 'bottom': 'jixue:block/ruin_stone'}
        elif (textures / f'{name}_top.png').is_file():
            parent = 'cube_column'
            faces = {'side': base, 'end': base + '_top'}
        else:
            parent = 'cube_all'
            faces = {'all': base}
        write(f'models/block/{name}', {'parent': 'minecraft:block/' + parent, 'textures': faces})
        variant = {'model': base}
        if name in ('ruin_stone', 'ruin_ashlar'):
            # Keep mortar courses aligned. Only the worn face varies, at one block in four.
            worn = base + '_weathered'
            write(f'models/block/{name}_weathered', {'parent': base, 'textures': {'all': worn}})
            variant = [{'model': base, 'weight': 3}, {'model': worn}]
        write(f'blockstates/{name}', {'variants': {'': variant}})
