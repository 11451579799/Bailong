"""Regression checks for the block models and their authored 16 px faces."""
from io import BytesIO
from itertools import product
import json
from pathlib import Path
import re
from unittest import TestCase
from zipfile import ZipFile

from PIL import Image

from art.src import ruins, sprites


class BlockAssetsTest(TestCase):
    def test_relics_fit_their_collision_shapes_and_have_no_open_faces(self):
        world = Path(__file__).resolve().parents[1] / 'src/main/java/dev/jixue/world'
        neighbours = {'west': (-1, 0, 0), 'east': (1, 0, 0), 'down': (0, -1, 0),
                      'up': (0, 1, 0), 'north': (0, 0, -1), 'south': (0, 0, 1)}

        def cells(x, y, z, x1, y1, z1):
            return product(range(x, x1), range(y, y1), range(z, z1))

        for name, pieces in sprites.MODELS.items():
            cls = ''.join(word.title() for word in name.split('_')) + 'Block.java'
            source = (world / cls).read_text('utf8')
            bounds = set()
            for box in re.findall(r'\bbox\(([\d,\s]+)\)', source):
                bounds.update(cells(*map(int, box.split(','))))
            occupied = set()
            volumes = []
            for piece in pieces:
                volume = set(cells(*piece['from'], *piece['to']))
                self.assertTrue(volume and volume <= bounds, (name, piece))
                self.assertTrue(volume.isdisjoint(occupied), (name, piece))
                occupied.update(volume)
                volumes.append(volume)
            if name == 'frost_altar':
                # A closed mesh can still leave holes in the square footprint at ground level.
                self.assertEqual({p for p in bounds if p[1] == 0}, {p for p in occupied if p[1] == 0})
            for piece, volume in zip(pieces, volumes):
                visible = {face for face, (dx, dy, dz) in neighbours.items()
                           if any((x + dx, y + dy, z + dz) not in occupied for x, y, z in volume)}
                self.assertEqual(visible, set(piece['faces']), (name, piece['from']))

    def test_ruin_faces_and_weathering(self):
        root = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/jixue/textures/block'
        with ZipFile(BytesIO(), 'w') as bundle:
            ruins.write_ruins(bundle)
            faces = set()
            for path in bundle.namelist():
                if '/models/block/' in path:
                    faces.update(json.loads(bundle.read(path))['textures'].values())
            authored = {f'jixue:block/{p.stem}' for p in root.glob('ruin_*.png')}
            self.assertEqual(authored, faces)
            for name in ('ruin_stone', 'ruin_ashlar'):
                state = json.loads(bundle.read(f'assets/jixue/blockstates/{name}.json'))
                base, worn = state['variants']['']
                self.assertGreater(base['weight'], worn.get('weight', 1))
                self.assertEqual(worn['model'], base['model'] + '_weathered')
                with Image.open(root / f'{name}.png') as a, Image.open(root / f'{name}_weathered.png') as b:
                    self.assertNotEqual(a.convert('RGB').tobytes(), b.convert('RGB').tobytes())

    def test_carved_faces_and_lit_inlays(self):
        palette = sprites.PAL.copy()
        bundle = self.enterContext(ZipFile(BytesIO(), 'w'))
        sprites.write_sprites(bundle)
        self.assertEqual(palette, sprites.PAL)

        def face(key):
            data = bundle.read(f'assets/jixue/textures/block/{key}.png')
            with Image.open(BytesIO(data)) as image:
                self.assertEqual((16, 16), image.size, key)
                self.assertEqual((255, 255), image.getchannel('A').getextrema(), key)
                return image.tobytes()

        self.assertNotEqual(face('broken_stele'), face('broken_stele_top'))
        for name in ('jade_seal', 'frost_altar', 'storm_pylon'):
            state = json.loads(bundle.read(f'assets/jixue/blockstates/{name}.json'))
            self.assertEqual({'lit=false', 'lit=true'}, set(state['variants']))
            for key in (name + '_top', name if name == 'jade_seal' else name + '_side'):
                self.assertNotEqual(face(key), face(key + '_lit'), key)
