"""Bake one declared Gradle resource bundle. The game never reads authoring files."""
from pathlib import Path
from zipfile import ZipFile
import struct
import sys

ROOT = Path(__file__).resolve().parents[2]
WORK = ROOT / 'art/work'


def dragon(archive):
    from . import dragon_colors as palette

    palette.export()
    with (WORK / 'flight.bin').open('rb') as flight:
        parts, = struct.unpack('>i', flight.read(4))
    for style in palette.TITLES:
        for suffix in palette.MAP_SUFFIXES:
            name = f'{style}{suffix}.png'
            archive.write(palette.OUTPUT / name, f'assets/jixue/textures/item/dragon_{name}')
    palette.write_models(archive, parts)
    archive.writestr('assets/jixue/crest.png', palette.encode(palette.icon('jade')))


def motion(archive):
    from . import flight_storage, sentinel

    archive.writestr('dev/jixue/flight.bin', flight_storage.flight((WORK / 'flight.bin').read_bytes()))
    archive.writestr('dev/jixue/sentinel.bin', sentinel.bake(archive))


def sprites(archive):
    from . import ruins, sprites, storm

    sprites.write_sprites(archive)
    ruins.write_ruins(archive)
    storm.write_storm(archive)


if __name__ == '__main__':
    variant, = sys.argv[1:]
    generate = {'dragon': dragon, 'motion': motion, 'sprites': sprites}[variant]
    folder = ROOT / 'build/baked'
    folder.mkdir(parents=True, exist_ok=True)
    with ZipFile(folder / f'{variant}.zip', 'w') as archive:
        generate(archive)
