"""Regression checks for the seven painted scale faces in both palettes."""
import unittest
from unittest.mock import patch

from art.src.materials import STYLES, render_tile
from art.src.materials.common import rgb


class ScaleMaterialTest(unittest.TestCase):
    def test_faces_do_not_bake_occlusion(self):
        for style, colors in STYLES.items():
            for tile in ('scale0', 'scale1', 'scale2', 'scale3', 'scale4', 'shield', 'auric'):
                with self.subTest(style=style, tile=tile):
                    face = render_tile(style, tile)
                    with patch.dict(colors, scale_ao='ff00ff'):
                        self.assertEqual(face, render_tile(style, tile))

    def test_roots_and_rims_keep_the_scale_color(self):
        for style, colors in STYLES.items():
            with self.subTest(style=style):
                face = render_tile(style, 'scale2')
                low = rgb(colors['scale_low'])
                # Exposed roots should only differ from the base by fine grain.
                for y in (0, 11, 23):
                    for channel, base in zip(face[y * 24], low):
                        self.assertLessEqual(abs(channel - base), 5)
                # The lip is still visible, but closer to white than to the old edge.
                white, edge = rgb(colors['scale_hi']), rgb(colors['scale_edge'])
                for y in (0, 11, 23):
                    for c, w, e in zip(face[y * 24 + 23], white, edge):
                        self.assertTrue((w + e) / 2 < c < w)
