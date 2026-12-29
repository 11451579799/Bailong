"""Regression checks for both full-body LabPBR atlases, including atlas seams."""
import unittest

from art.src.dragon_colors import PALETTE_TILES, TITLES, UV, pbr_for, validate_atlas_layout


class DragonPbrTest(unittest.TestCase):
    def test_labpbr(self):
        self.assertGreater(validate_atlas_layout(), 0)
        for style in TITLES:
            normal, spec = pbr_for(style)
            for image in normal, spec:
                self.assertEqual((image.mode, image.size), ('RGBA', (512, 512)))
                self.assertEqual(image.getchannel('A').getextrema(), (255, 255))
            self.assertEqual(normal.getchannel('B').getextrema(), (255, 255))
            self.assertEqual(spec.getchannel('B').getextrema(), (0, 0))
            metal = 231 if style == 'jade' else 237
            for tile in PALETTE_TILES:
                with self.subTest(style=style, tile=tile):
                    x, y, r, b = UV[tile]
                    for image in normal, spec:
                        # Gutter texels must extend the nearest sample, even at corners.
                        for u, v in [(-4, -4), (27, 27), (10, -3), (14, 26), (-1, 5), (24, 15)]:
                            self.assertEqual(image.getpixel((x+u, y+v)), image.getpixel(
                                (x + min(23, max(0, u)), y + min(23, max(0, v)))))
                    slopes = normal.crop((x, y, r, b))
                    self.assertGreater(len(slopes.getcolors(576)), 1)
                    for _, (nx, ny, _, _) in slopes.getcolors(576):
                        self.assertLess((nx-127.5)**2 + (ny-127.5)**2, 127.5**2)
                    self.assertTrue(all(0 < smooth < 255 and f0 in (8, 10, 11, 13, 14, 15, 88, metal)
                                        for _, (smooth, f0, _, _) in spec.crop((x, y, r, b)).getcolors(576)))

            def sample(tile, x=12, y=12, image=spec):
                i, j, _, _ = UV[tile]
                return image.getpixel((i+x, j+y))

            self.assertEqual(sample('horn')[1], metal)
            self.assertGreater(sample('horn')[0], sample('hornBase')[0])
            self.assertEqual(sample('hornLight')[0], 211)
            self.assertEqual(sample('hornTip')[1], 11)
            self.assertEqual(sample('orbRing')[1], metal)
            self.assertGreater(sample('orb')[1], sample('sealGem')[1])
            self.assertEqual(sample('sealGem')[1], 14)
            self.assertEqual(sample('orbRing')[0], 252)
            for tile in ('orb', 'orbBase', 'orbLight', 'orbTip'):
                self.assertEqual(sample(tile)[:2], (253, 88))
            self.assertEqual(sample('auric', 18)[1], metal)
            self.assertEqual(sample('auric', 12)[1], 11)
            self.assertGreater(sample('orb')[0], sample('scale2')[0])
            self.assertGreater(sample('scale2')[0], sample('tailMid')[0])
            self.assertLess(sample('scale2', 11, 8, normal)[1], 128)
            self.assertGreater(sample('scale2', 11, 15, normal)[1], 128)
            self.assertGreater(sample('scale2', 21, 11, normal)[0], 128)


    def test_pearl_caps_are_separated(self):
        import json
        from art.src.dragon_colors import ART, _dragon_element
        boxes = [b for b in json.loads((ART / 'work/dragon.json').read_text('utf8'))
                 if b['g'] == '06 Pearl/Moon']
        self.assertEqual(len(boxes), 72)
        heights = [e['to'][1] - e['from'][1] for e in map(_dragon_element, boxes)]
        for start in range(0, 36, 4):
            row = sorted(heights[start:start + 4])
            self.assertGreater(min(b-a for a, b in zip(row, row[1:])), .009)
        for start in (38, 54):
            for i in range(start, start + 14):
                self.assertGreater(abs(heights[i]-heights[i+1]), .008)
    def test_pearl_radial_normals(self):
        from art.src.dragon_colors import PEARL_CELLS, atlas_for
        self.assertEqual(len(PEARL_CELLS), 90)
        for style in TITLES:
            normal, spec = pbr_for(style)
            color = atlas_for(style)
            for (_, face, _), (rect, tile, size, dy) in PEARL_CELLS.items():
                for atlas in (color, spec):
                    self.assertEqual(atlas.crop(rect).tobytes(), atlas.crop(UV[tile]).tobytes())
                x, y = rect[:2]
                a, b, ao, height = normal.getpixel((x+12, y+12))
                self.assertEqual((ao, height), (255, 255))
                if face in ('x', 'z') and abs(dy) > 1:
                    self.assertLess((b - 127.5) * dy, 0)
                self.assertGreater(normal.getpixel((x+20, y+12))[0], a)
