"""LabPBR 1.3 companion maps for the dragon's 24 px material cells."""
from math import sin, sqrt
from .common import smoothstep

SCALES = {'scale0', 'scale1', 'scale2', 'scale3', 'scale4', 'shield', 'auric'}
METALS = {'gold', 'lightgold', 'honey', 'bronze', 'sealGold', 'ornamentBase',
          'ornamentFiligree', 'ornamentLight', 'bellyGold', 'cuffMetal'}
CRYSTALS = {'sealGem', 'sealCore', 'mantleGem', 'palmGem', 'ornamentGem', 'ornamentDrop',
            'aqua', 'spark', 'star'}


def surface_sample(style, tile, x, y):
    """Return local relief in texels, perceptual smoothness and F0/metal ID."""
    metal = 231 if style == 'jade' else 237
    u, v = (x - 11.5) / 11.5, (y - 11.5) / 11.5
    d = abs(y - 11.5)
    edge = min(x, y, 23 - x, 23 - y)
    bevel = smoothstep(edge / 2.5)
    crown = 1 - v * v
    if tile in SCALES or tile in ('limbScale', 'limbShade'):
        # Match the petal boundary and inlay masks in body.py and appendages.py.
        n = (22 - 6.2 * abs(v)**1.72 if tile in SCALES else 21 - 5 * abs(v)**1.6) - x
        lip = smoothstep((n + 0.6) / 3.0)
        keel = smoothstep(1 - d / 5.5) * smoothstep(x / 7)
        h = lip * (0.74 + 0.78 * crown + 0.47 * keel) * (0.56 + 0.44 * smoothstep(x / 10))
        gloss = (174 if tile in ('scale0', 'scale1') else 153) + 30 * lip + 16 * keel
        if tile == 'auric' and 3.5 <= n <= 5.4 and d < 8.5:
            return h + 0.21, 211, metal
        if tile == 'shield':
            cut = abs(n - 9) + 0.85 * d
            if cut < 4.3:
                return h + 0.52 - 0.16 * cut, 227 if cut < 2.4 else 156, 15
        return h, gloss, 11
    if tile in ('horn', 'hornBase', 'hornLight', 'hornTip'):
        flute = y - (x - 12)**2 / 72
        h = 0.8 * crown + 0.24 * bevel + 0.17 * sin(flute * 0.86) + 0.04 * sin(x * 0.65)
        if tile == 'hornTip':
            return h, 174 + 15 * crown, 11
        return h, (151 if tile == 'hornBase' else 193) + 18 * crown, metal
    if tile in ('orbRing', 'orbRingLight'):
        return 0.58 * bevel + 0.74 * crown, 227 + 25 * bevel, metal
    if tile in ('orb', 'orbBase', 'orbLight', 'orbTip'):
        # Polish the face and lift dielectric F0 without brightening the emission.
        h = 1.34 * (2 - u*u - v*v) + 0.26 * bevel
        return h, 242 + 11 * bevel, 88
    if tile in METALS or tile == 'cuffInlay':
        if tile == 'cuffInlay' and edge > 1 and not (y in (4, 19) and 3 <= x <= 20):
            return 0.21 * bevel, 180, 13
        return 0.50 * bevel + 0.31 * crown, 174 + 37 * bevel, metal
    if tile in CRYSTALS or tile in ('eyeLilac', 'eyeViolet', 'eyeFlare'):
        return 0.82 * (2 - u*u - v*v) + 0.14 * bevel, 222 + 11 * bevel, 14
    if tile in ('bellyPlate', 'bellyEdge'):
        n = x - int(d * 0.18)
        return 0.5 * crown + 0.53 * smoothstep((21 - n) / 3), 120 + 24 * crown, 10
    if tile.startswith(('tail', 'finlet', 'limbPlume', 'neckMane', 'cheekMane', 'whisker')):
        rib = sin((y + x * 0.28) * 1.15)
        return 0.36 * crown + 0.095 * rib, 98 + 20 * crown + 11 * rib, 8
    if tile.startswith(('talon', 'fang', 'dorsal')):
        return 0.76 * crown + 0.2 * bevel, 155 + 35 * crown, 10
    if tile.startswith(('mouth', 'eyeSocket', 'browShadow', 'scaleCore')):
        return 0.08 * bevel, 62 + 14 * crown, 8
    # Porcelain skull, plate sides, brows and remaining small fittings.
    return 0.26 * bevel + 0.21 * crown, 123 + 20 * bevel, 10


def companion_tiles(style, tile):
    """Derive slopes inside one cell before padding. No baked AO, POM or emission."""
    samples = [[surface_sample(style, tile, x, y) for x in range(24)] for y in range(24)]
    normals, specular = [], []
    for y, row in enumerate(samples):
        for x, (_, gloss, f0) in enumerate(row):
            # Image rows run downwards, as does the LabPBR positive Y axis.
            nx = (row[max(x-1, 0)][0] - row[min(x+1, 23)][0]) * .5
            ny = (samples[max(y-1, 0)][x][0] - samples[min(y+1, 23)][x][0]) * .5
            k = 127.5 / sqrt(1 + nx*nx + ny*ny)
            normals.append((round(127.5 + nx*k), round(127.5 + ny*k), 255, 255))
            specular.append((round(gloss), f0, 0, 255))
    return normals, specular
