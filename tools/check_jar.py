"""Verify a Gradle-built mod against its runtime resources and authored inputs."""
import argparse
from io import BytesIO
import json
import tomllib
from pathlib import Path
from struct import unpack_from
from zipfile import ZipFile, ZIP_DEFLATED
from copy import copy

from PIL import Image

from art.src import flight_storage
from art.src.dragon_voice import EVENTS
from art.src.sprites import ITEM_SPRITES, MODELS

ROOT = Path(__file__).resolve().parents[1]
ASSETS = 'assets/jixue/'


def require(condition, message):
    if not condition:
        raise ValueError(message)


def check_classes(jar):
    require('fabric.mod.json' not in jar.namelist(), 'Fabric metadata in NeoForge build')
    mod = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode('utf8'))
    require([entry['modId'] for entry in mod['mods']] == ['jixue'], 'Unexpected NeoForge mod ID')
    deps = {dep['modId']: dep['versionRange'] for dep in mod['dependencies']['jixue']
            if dep['type'] == 'required' and dep['side'] == 'BOTH'}
    require(deps.get('minecraft') == '[26.4.1]' and 'neoforge' in deps, 'Incorrect target versions')
    for name in ('dev/jixue/Jixue', 'dev/jixue/client/JixueClient'):
        require(b'Lnet/neoforged/fml/common/Mod;' in jar.read(name + '.class'), f'Missing @Mod on {name}')
    jar.getinfo('dev/jixue/content/Setsu.class')
    namespace, icon = mod['mods'][0]['iconFile'].split(':', 1)
    jar.getinfo(f'assets/{namespace}/{icon}')
    for entry in mod['mixins']:
        config = json.loads(jar.read(entry['config']))
        for section in ('mixins', 'client', 'server'):
            for name in config.get(section, []):
                jar.getinfo((config['package'] + '.' + name).replace('.', '/') + '.class')
    # Fixtures sit in the same packages as production code to access internal state.
    fixtures = {path.relative_to(root).with_suffix('').as_posix()
                for root in (ROOT / 'src/preview/java', ROOT / 'src/test/java')
                for path in root.rglob('*.java')}
    for name in jar.namelist():
        if name.endswith('.class'):
            require(b'net/fabricmc/' not in jar.read(name), f'Fabric reference in {name}')
            require(name[:-6].partition('$')[0] not in fixtures and '/preview/' not in name,
                    f'Development class in mod: {name}')


def check_sounds(jar):
    bank = json.loads(jar.read(ASSETS + 'sounds.json'))
    languages = [json.loads(jar.read(ASSETS + f'lang/{lang}.json')) for lang in ('en_us', 'zh_cn')]
    for event, variants in EVENTS.items():
        voices = bank['entity.white_dragon.' + event]['sounds']
        require([s['name'] for s in voices] == ['jixue:dragon/' + v for v in variants],
                f'Stale voice event: {event}')
    for event, entry in bank.items():
        if 'subtitle' in entry:
            require(all(entry['subtitle'] in lang for lang in languages), f'Missing subtitle: {event}')
        require(entry['sounds'], f'Empty sound event: {event}')
        for sound in entry['sounds']:
            name = sound if isinstance(sound, str) else sound['name']
            if name.startswith('jixue:'):
                with jar.open(ASSETS + 'sounds/' + name[6:] + '.ogg') as stream:
                    require(stream.read(4) == b'OggS', f'Invalid OGG: {name}')


def references(node):
    if isinstance(node, list):
        for value in node:
            yield from references(value)
    elif isinstance(node, dict):
        for key, value in node.items():
            if key == 'model' and isinstance(value, str):
                yield value
            else:
                yield from references(value)


def check_models(jar):
    models = {}
    roots = set()
    for path in jar.namelist():
        if not path.endswith('.json'):
            continue
        if path.startswith((ASSETS + 'items/', ASSETS + 'blockstates/')):
            roots.update(references(json.loads(jar.read(path))))
        elif path.startswith(ASSETS + 'models/'):
            models['jixue:' + path.removeprefix(ASSETS + 'models/')[:-5]] = json.loads(jar.read(path))

    used = set()
    textures = {f'jixue:item/{name}' for name in ITEM_SPRITES}
    for root in sorted(roots):
        key = root
        chain = set()
        while key.startswith('jixue:'):
            require(key in models, f'Missing model {key} referenced by {root}')
            require(key not in chain, f'Model parent cycle at {key}')
            chain.add(key)
            model = models[key]
            textures.update(model.get('textures', {}).values())
            key = model.get('parent', '')
        used.update(chain)
    require(used == models.keys(), f'Unreferenced models: {sorted(models.keys() - used)[:5]}')
    for key in sorted(textures):
        if key.startswith('jixue:'):
            with Image.open(BytesIO(jar.read(ASSETS + 'textures/' + key[6:] + '.png'))) as image:
                expected = 512 if key in ('jixue:item/dragon_jade', 'jixue:item/dragon_violet') else 16
                require(image.size == (expected, expected) and image.getbbox(), f'Bad texture: {key}')

    pickaxe = json.loads(jar.read('data/minecraft/tags/block/mineable/pickaxe.json'))['values']
    for name, elements in MODELS.items():
        key = 'jixue:' + name
        loot = json.loads(jar.read(f'data/jixue/loot_table/blocks/{name}.json'))
        require(key in pickaxe and loot['pools'][0]['entries'][0]['name'] == key, f'Broken harvest: {name}')
        require(models['jixue:block/' + name]['elements'] == elements, f'Stale block model: {name}')
        jar.getinfo(ASSETS + f'blockstates/{name}.json')
    for block in json.loads(jar.read('data/jixue/tags/block/ruin_blocks.json'))['values']:
        jar.getinfo(ASSETS + f'blockstates/{block[6:]}.json')
    return models


def check_dragon(jar, models):
    data = jar.read('dev/jixue/flight.bin')
    require(data == flight_storage.flight((ROOT / 'art/work/flight.bin').read_bytes()), 'Stale flight.bin')
    count, = unpack_from('>i', data)
    for style, variant in [('jade', '_jade'), ('violet', '')]:
        atlas = 'jixue:item/dragon_' + style
        with ZipFile(ROOT / f'resourcepacks/Jixue-{style.title()}-26.4.zip') as pack:
            require(pack.testzip() is None, f'Corrupt pack: {style}')
            for suffix in ('', '_n', '_s'):
                path = ASSETS + f'textures/item/dragon_{style}{suffix}.png'
                source = ROOT / f'art/variants/{style}{suffix}.png'
                require(pack.read(path) == jar.read(path) == source.read_bytes(), f'Stale {path}')
            require(pack.read(ASSETS + 'dragon_palette.txt').decode().strip() == style, f'Bad palette: {style}')
        for piece in ('lids', 'horn_0', 'horn_1'):
            key = f'dragon_{piece}{variant}'
            item = json.loads(jar.read(ASSETS + f'items/{key}.json'))
            require(item['model']['model'] == 'jixue:item/' + key, f'Bad binding: {key}')
            mesh = models['jixue:item/' + key]
            require(mesh['textures']['atlas'] == atlas and mesh['elements'], f'Bad mesh: {key}')
            if piece == 'lids':
                require(len(mesh['elements']) == 6 and not any(e.get('light_emission') for e in mesh['elements']),
                        f'Bad eyelids: {key}')
        parts = json.loads(jar.read(ASSETS + f'items/dragon_parts{variant}.json'))['model']['entries']
        require(len(parts) == count, f'Wrong part count: {style}')
        for i, entry in enumerate(parts):
            key = f'jixue:item/motion/dragon{variant}/p{i}'
            require(entry['threshold'] == i and entry['model']['model'] == key, f'Bad dispatch: {key}')
            mesh = models[key]
            require(mesh['textures']['atlas'] == atlas, f'Bad atlas: {key}')
            if variant:
                require(mesh['parent'] == f'jixue:item/motion/dragon/p{i}', f'Bad parent: {key}')
            else:
                require(mesh['elements'], f'Empty mesh: {key}')


def check_jar(path):
    with ZipFile(path) as jar:
        require(jar.testzip() is None and len(jar.namelist()) == len(set(jar.namelist())), 'Corrupt or duplicate JAR entry')
        for file in (ROOT / 'src/main/resources').rglob('*'):
            if file.is_file():
                key = file.relative_to(ROOT / 'src/main/resources').as_posix()
                require(jar.read(key) == file.read_bytes(), f'Stale resource: {key}')
        check_classes(jar)
        check_sounds(jar)
        require(jar.getinfo('dev/jixue/sentinel.bin').file_size > 0, 'Empty sentinel.bin')
        models = check_models(jar)
        check_dragon(jar, models)
        print(f'Checked {path.name}, {len(models)} models')


def pack(source, target):
    # A seekable output avoids per-entry data descriptors. Keep the JAR manifest first.
    require(source.resolve() != target.resolve(), 'Pack into a separate file')
    with ZipFile(source) as src, ZipFile(target, 'w') as dst:
        for entry in src.infolist():
            # Level 8 keeps more of the shared JSON model structure in this asset set.
            level = 8 if entry.filename.endswith('.json') else 9
            dst.writestr(copy(entry), src.read(entry), ZIP_DEFLATED, compresslevel=level)
    with ZipFile(source) as src, ZipFile(target) as dst:
        require(src.namelist() == dst.namelist(), 'JAR entry order changed')
        for name in src.namelist():
            require(src.read(name) == dst.read(name), f'Packing changed {name}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('jar', type=Path)
    parser.add_argument('--pack', type=Path)
    args = parser.parse_args()
    if args.pack:
        pack(args.jar, args.pack)
    check_jar(args.pack or args.jar)
