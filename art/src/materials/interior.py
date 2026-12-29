"""Remove only faces provably inside opaque boxes in the same rigid part."""
from form import V, rot

# Leave a margin for rounding in the exported model and client transforms.
MARGIN = .003
SIDES = (('west', 'east'), ('down', 'up'), ('north', 'south'))


def _subtract(poly, planes):
    """Clip a convex polygon against one box, yielding its outside fragments."""
    for axis, offset in planes:
        inside, outside = [], []
        prev = poly[-1]
        a = axis.dot(prev) - offset
        for point in poly:
            b = axis.dot(point) - offset
            if (a > 0) != (b > 0):
                cut = prev.mix(point, a / (a - b))
                inside.append(cut)
                outside.append(cut)
            (outside if b > 0 else inside).append(point)
            prev, a = point, b
        if outside:
            yield outside
        if not inside:
            return
        poly = inside


def _solid(box):
    basis = rot(*box['a'])
    c = V(box['c'])
    radii = tuple(axis * (.5 * size) for axis, size in zip((basis.x, basis.y, basis.z), box['s']))
    planes = [(axis, axis.dot(c) + size / 2 - MARGIN)
              for unit, size in zip((basis.x, basis.y, basis.z), box['s']) for axis in (unit, -unit)]
    return c, radii, planes


def trim_interior(boxes, elements):
    solids = [_solid(box) for box in boxes]
    for i, (c, radii, _) in enumerate(solids):
        # Reject distant boxes once for all six faces.
        candidates = [planes for j, (_, _, planes) in enumerate(solids)
                      if j != i and not any(n.dot(c) - d > sum(abs(n.dot(v)) for v in radii)
                                           for n, d in planes)]
        if not candidates:
            continue
        for dim, sides in enumerate(SIDES):
            u, v = radii[(dim+1) % 3], radii[(dim+2) % 3]
            for sign, name in zip((-1, 1), sides):
                mid = c + radii[dim] * sign
                fragments = [[mid-u-v, mid+u-v, mid+u+v, mid-u+v]]
                for planes in candidates:
                    # Skip boxes separated by a supporting plane.
                    if any(n.dot(mid) - d > abs(n.dot(u)) + abs(n.dot(v)) for n, d in planes):
                        continue
                    fragments = [piece for poly in fragments for piece in _subtract(poly, planes)]
                    if not fragments:
                        del elements[i]['faces'][name]
                        break
                    if len(fragments) > 32:
                        break  # retain the face if coverage is expensive to prove
