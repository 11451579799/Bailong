import unittest

from art.src.dragon_colors import _dragon_element, trim_interior


def box(x, y, size, angle=0):
    return dict(c=(x, y, 0), s=size, a=(0, 0, angle), glow=0, mat='ice',
                g='04 Body/Ring 01', n='Core')


def remaining(*boxes):
    elements = [_dragon_element(b) for b in boxes]
    trim_interior(boxes, elements)
    return set(elements[0]['faces'])


class InteriorTest(unittest.TestCase):
    def test_crossing_rotated_boxes(self):
        inner = box(0, 0, (1, 1, 1), 37)
        self.assertFalse(remaining(inner, box(0, 0, (2, 2, 2))))
        outer = box(0, 0, (3, 3, 3))
        self.assertEqual(len(remaining(outer, inner)), 6)

    def test_direction_and_margin(self):
        cube = box(0, 0, (2, 2, 2))
        self.assertEqual(remaining(cube, box(1, 0, (1, 3, 3))),
                         {'up', 'down', 'north', 'south', 'west'})
        for x in (1.5, 1.499, 2):
            self.assertEqual(len(remaining(cube, box(x, 0, (1, 3, 3)))), 6)

    def test_union_preserves_narrow_gap(self):
        cube = box(0, 0, (2, 2, 2))
        for shift, visible in ((.498, False), (.505, True), (.509, True)):
            pair = [box(1, y, (1, 1.015, 3)) for y in (-shift, shift)]
            self.assertEqual('east' in remaining(cube, *pair), visible)
