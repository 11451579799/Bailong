"""Package just the artwork, clean source, build inputs, instructions and tested mod."""
import argparse
from pathlib import Path
from hashlib import sha256
from zipfile import ZipFile, ZIP_DEFLATED
from struct import unpack
import json,os
from art.src import flight_storage
root=Path(__file__).resolve().parent
os.chdir(root)
version=json.loads(Path('resources/fabric.mod.json').read_text('utf8'))['version']
jar=Path(f'jixue-boss-{version}.jar')
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--tested", type=Path, help="JAR used by an independent client fixture")
parser.add_argument("--compact", action="store_true", help="Omit optional Blender projects")
args = parser.parse_args()
tested = args.tested or Path("build/arena/mods") / jar
digest=sha256(jar.read_bytes()).hexdigest()
if args.tested is not None or tested.exists():
    if tested.read_bytes() != jar.read_bytes():
        raise SystemExit(f"Selected test build differs from {jar}: {tested}")
with ZipFile(jar) as z:
    assert z.testzip()==None
    assert not any('Probe' in x or '/preview/' in x or 'SelfTest' in x for x in z.namelist())
    from art.src.content_pack import MODELS, ITEM_SPRITES
    from art.src.dragon_voice import EVENTS
    bank = json.loads(z.read('assets/jixue/sounds.json'))
    languages = [json.loads(z.read(f'assets/jixue/lang/{lang}.json')) for lang in ('en_us', 'zh_cn')]
    for event, variants in EVENTS.items():
        entry = bank['entity.white_dragon.' + event]
        assert all(entry['subtitle'] in lang for lang in languages), event
        assert [s['name'] for s in entry['sounds']] == ['jixue:dragon/' + key for key in variants], event
        for key in variants:
            assert z.read(f'assets/jixue/sounds/dragon/{key}.ogg').startswith(b'OggS'), key
    import io
    from PIL import Image
    pickaxe = json.loads(z.read('data/minecraft/tags/block/mineable/pickaxe.json'))['values']
    textures = {f'item/{key}' for key in ITEM_SPRITES}
    for name, elements in MODELS.items():
        key = f'jixue:{name}'
        loot = json.loads(z.read(f'data/jixue/loot_table/blocks/{name}.json'))
        if key not in pickaxe or loot['pools'][0]['entries'][0]['name'] != key:
            raise ValueError(f'Broken harvest: {name}')
        states = json.loads(z.read(f'assets/jixue/blockstates/{name}.json'))['variants']
        for state in states.values():
            path = state['model'].removeprefix('jixue:')
            model = json.loads(z.read(f'assets/jixue/models/{path}.json'))
            textures.update(t.removeprefix('jixue:') for t in model['textures'].values())
            if path == f'block/{name}' and model.get('elements') != elements:
                raise ValueError(f'Stale block model: {name}')
    for key in textures:
        with Image.open(io.BytesIO(z.read(f'assets/jixue/textures/{key}.png'))) as im:
            im.load()
            if im.size != (16, 16) or not im.getbbox():
                raise ValueError(f'Bad sprite: {key}')
    data = z.read('dev/jixue/flight.bin')
    assert data == flight_storage.flight(Path('art/work/flight.bin').read_bytes())
    print('flight', unpack('>iii', data[:12]))
    assert 'dev/jixue/Regent.class' not in z.namelist()
    assert 'dev/jixue/Setsu.class' in z.namelist()
    assert not any('maiden' in key.lower() or 'visage' in key.lower() for key in z.namelist())
    for style in ('jade','violet'):
        item='dragon_parts_jade' if style=='jade' else 'dragon_parts'
        texture='jixue:item/dragon_'+style
        with ZipFile(f'resourcepacks/Jixue-{style.title()}-26.4.zip') as pack:
            assert pack.testzip() is None
            for suffix in ('', '_n', '_s'):
                path=f'assets/jixue/textures/item/dragon_{style}{suffix}.png'
                assert pack.read(path)==z.read(path)==Path(f'art/variants/{style}{suffix}.png').read_bytes()
            assert pack.read('assets/jixue/dragon_palette.txt').decode().strip()==style
        parts=json.loads(z.read(f'assets/jixue/items/{item}.json'))['model']['entries']
        lids='dragon_lids_jade' if style=='jade' else 'dragon_lids'
        assert json.loads(z.read(f'assets/jixue/items/{lids}.json'))['model']['model']==f'jixue:item/{lids}'
        shell=json.loads(z.read(f'assets/jixue/models/item/{lids}.json'))
        assert shell['textures']['atlas']==texture and len(shell['elements'])==6
        assert not any(e.get('light_emission', 0) for e in shell['elements'])
        assert len(parts)==unpack('>i',z.read('dev/jixue/flight.bin')[:4])[0]
        for i,entry in enumerate(parts):
            key=entry['model']['model'].removeprefix('jixue:')
            assert entry['threshold']==i and key.endswith(f'/p{i}')
            mesh=json.loads(z.read(f'assets/jixue/models/{key}.json'))
            assert mesh['textures']['atlas']==texture
            if style=='jade':assert mesh['parent']==f'jixue:item/motion/dragon/p{i}'
            else:assert mesh['elements']
files = [jar, Path("README.md"), Path("build.py"), Path("BossEnv.py"), Path("release.py"),
         Path("art/src/content_pack.py"), Path("art/src/dragon_colors.py"), Path("art/src/form.py"),
         Path("art/src/flight_storage.py"), Path("art/src/dragon_voice.py"), Path("art/src/sentinel.py")]
for pattern in ("src/**/*.java", "resources/**/*", "test/**/*.java", "test/test_*.py", "art/src/materials/*.py",
                "tools/*.py", "tools/preview/*.java", "tools/preview/*.txt", "PROJECT_MAP.md", "AGENTS.md"):
    files.extend(f for f in sorted(Path(".").glob(pattern)) if f.is_file())
for name in ("dragon.json", "uv.json", "flight.bin", "frost_sentinel.bbmodel"):
    files.append(Path("art/work") / name)
for style in ("Jade", "Violet"):
    files.extend(Path(f"art/variants/{style.lower()}{suffix}.png") for suffix in ("", "_n", "_s"))
    files.append(Path(f"resourcepacks/Jixue-{style}-26.4.zip"))

if not args.compact:
    for name in ("Bailong", "Sentinel", "Flight", "Pursuit", "variants/Jade", "variants/Violet"):
        blend = Path("art") / (name + ".blend")
        if blend.is_file():
            files.append(blend)

suffix = "-Compact" if args.compact else ""
outfile = Path(f"Jixue-Boss-{version}{suffix}.zip")
# Keep the previous release intact until all entries have been checked.
staging = outfile.with_suffix(".zip.tmp")
with ZipFile(staging, "w", ZIP_DEFLATED, compresslevel=6) as z:
    for f in files:
        z.write(f, f.as_posix())
with ZipFile(staging) as z:
    if len(files) != len(set(z.namelist())):
        raise ValueError("Duplicate paths in release")
    for f in files:
        if z.read(f.as_posix()) != f.read_bytes():
            raise ValueError(f"Archive mismatch: {f}")
    if sha256(z.read(jar.as_posix())).hexdigest() != digest:
        raise ValueError("JAR changed during packaging")
staging.replace(outfile)
print("Verified", len(files), "entries", outfile, outfile.stat().st_size, "bytes")
print("Jar SHA-256", digest)
