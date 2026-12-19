"""Module C: Limbs, curved talons, filigree cuffs, elbow plumes, tail fan, pearl & ear ornaments."""
import math
from .common import STYLES, blend, clamp, hash2, rgb, shade_color, smoothstep


def _pal(style):
    return STYLES[style]


def limb_scale_tile(style, tile):
    p = _pal(style)
    hi = rgb(p['scale_hi'])
    mid = rgb(p['moon'] if tile == 'limbScale' else p['pearl'])
    sh = rgb(p['scale_edge'])
    ao = rgb(p['scale_ao'])
    out = []
    for y in range(24):
        d = abs(y - 11.5)
        for x in range(24):
            arch = 21.0 - ((d / 11.5) ** 1.6) * 5.0 - x
            c = blend(mid, hi, 0.30 * (x / 23.0))
            c = blend(c, sh, (1.0 - smoothstep(x / 5.0)) * 0.25)
            if arch <= 0.5:
                c = sh
            elif arch <= 1.8:
                c = hi
            if tile == 'limbShade':
                c = blend(c, ao, 0.22)
            out.append(c)
    return out


def talon_tile(style, tile):
    """Sharp keratin/gold (Jade) or charcoal-obsidian-to-silver (Violet) claws."""
    p = _pal(style)
    root = rgb(p['talon_root'])
    mid = rgb(p['talon_mid'])
    tip = rgb(p['talon_tip'])
    dark = rgb(p['ink'])
    out = []
    for y in range(24):
        d = abs(y - 11.5) / 11.5
        for x in range(24):
            u = x / 23.0
            if tile in ('talonBase', 'talon'):
                c = blend(root, mid, smoothstep(u * 0.9))
                c = blend(c, dark, (1.0 - smoothstep(u / 0.28)) * 0.28)
            else:
                c = blend(mid, tip, smoothstep(u))
            # Sharp longitudinal dorsal ridge highlight
            if d < 0.22:
                c = blend(c, tip, 0.55)
            elif d > 0.78:
                c = blend(c, root, 0.42)
            out.append(c)
    return out


def cuff_tile(style, tile):
    """Ornate wrist cuffs & knot filigree matching Jixue maiden contrast."""
    p = _pal(style)
    dark = rgb(p['metal_dark'])
    mid = rgb(p['metal_mid'])
    hi = rgb(p['metal_hi'])
    inlay = rgb(p['lagoon'])
    gem = rgb(p['gem_core'])
    out = []
    for y in range(24):
        for x in range(24):
            edge = min(x, 23 - x, y, 23 - y)
            if tile == 'cuffInlay':
                c = dark if edge <= 1 else blend(inlay, gem, 0.35 if 8 <= y <= 15 else 0.0)
                if y in (4, 19) and 3 <= x <= 20:
                    c = hi
            else:
                # Burnished metal with recessed dark rim and sharp diagonal glint
                if edge <= 1:
                    c = dark
                elif (x + y // 2) % 18 <= 2 or edge == 2:
                    c = hi
                else:
                    c = blend(mid, dark, 0.28 * (y / 23.0))
            out.append(c)
    return out


def feather_tile(style, root_key, mid_key, tip_key, root_ao=0.30, tip_fade=0.35):
    p = _pal(style)
    c0, c1, c2 = rgb(p[root_key]), rgb(p[mid_key]), rgb(p[tip_key])
    sh, hi = rgb(p['lagoon']), rgb(p['snow'])
    out = []
    for y in range(24):
        edge = abs(y - 11.5) / 11.5
        vane = math.sin((y * 1.25)) * 0.5 + 0.5
        for x in range(24):
            u = x / 23.0
            c = blend(c0, c1, smoothstep(u / 0.45)) if u < 0.45 else blend(c1, c2, smoothstep((u - 0.45) / 0.55))
            c = blend(c, hi, vane * 0.14 * (0.35 + 0.65 * u))
            c = blend(c, sh, (1.0 - smoothstep(u / 0.32)) * root_ao)
            c = blend(c, sh, smoothstep((edge - 0.72) / 0.28) * 0.18)
            c = blend(c, hi, smoothstep((u - 0.74) / 0.26) * tip_fade)
            out.append(c)
    return out


def ornament_tile(style, tile):
    """Maiden-aligned filigree knot and jade/amethyst drop."""
    p = _pal(style)
    dark = rgb(p['knot_dark'])
    mid = rgb(p['knot_mid'])
    hi = rgb(p['knot_hi'])
    gem = rgb(p['gem_core'])
    gem_hi = rgb(p['gem_hi'])
    out = []
    for y in range(24):
        for x in range(24):
            edge = min(x, 23 - x, y, 23 - y)
            if tile == 'ornamentBase':
                c = dark if edge <= 1 else blend(rgb(p['lagoon']), dark, 0.45)
                if edge == 2:
                    c = rgb(p['metal_mid'])
            elif tile == 'ornamentFiligree':
                # Sharp maiden filigree contrast: 2px charcoal rim + luminous silver-white core
                c = dark if edge <= 1 else blend(mid, dark, 0.20 if edge == 2 else 0.0)
                if 4 <= x <= 19 and 4 <= y <= 19 and (x + y) % 6 == 0:
                    c = hi
            elif tile == 'ornamentLight':
                c = blend(mid, hi, 0.65) if edge > 0 else dark
            else:
                # ornamentGem / ornamentDrop
                dist = ((x - 11.5) ** 2 + (y - 11.5) ** 2) ** 0.5 / 15.0
                c = blend(gem_hi, gem, smoothstep(dist))
                if abs(x - 8) + abs(y - 8) <= 2:
                    c = rgb(p['star'])
            out.append(c)
    return out


def orb_tile(style, tile):
    p = _pal(style)
    if tile in ('orbRing', 'orbRingLight'):
        base = rgb(p['orb_ring'])
        hi = rgb(p['orb_ring_hi'])
        dark = rgb(p['metal_dark'])
        out = []
        for y in range(24):
            for x in range(24):
                c = hi if tile == 'orbRingLight' or (x + y) % 10 < 2 else blend(base, dark, 0.25 * y / 23.0)
                out.append(c)
        return out

    key = {'orbBase': 'orb_base', 'orb': 'orb_mid', 'orbLight': 'orb_light', 'orbTip': 'orb_tip'}[tile]
    base = rgb(p[key])
    deep = rgb(p['orb_base'])
    glow = rgb(p['orb_tip'])
    star = rgb(p['star'])
    out = []
    for y in range(24):
        for x in range(24):
            # Soft inner radial luminescence + crisp off-center specular glint
            r = (((x - 10.5) ** 2 + (y - 10.5) ** 2) ** 0.5) / 16.0
            c = blend(glow, base, smoothstep(clamp(r * 0.95)))
            c = blend(c, deep, 0.24 * smoothstep((y - 13.0) / 10.0))
            glint = abs(x - 7) + abs(y - 7)
            if (glint <= 2 and tile != 'orbBase') or (x == 17 and 15 <= y <= 16):
                c = star
            out.append(c)
    return out


TILES = {
    'limbScale': limb_scale_tile,
    'limbShade': limb_scale_tile,
    'talon': talon_tile,
    'talonBase': talon_tile,
    'talonTip': talon_tile,
    'cuffMetal': cuff_tile,
    'cuffInlay': cuff_tile,
    'palmGem': lambda s, _: ornament_tile(s, 'ornamentGem'),
    'limbPlumeBase': lambda s, _: feather_tile(s, 'king', 'river', 'mint', root_ao=0.25, tip_fade=0.18),
    'limbPlumeMid': lambda s, _: feather_tile(s, 'mist', 'ice', 'moon', root_ao=0.12, tip_fade=0.28),
    'limbPlumeTip': lambda s, _: feather_tile(s, 'ice', 'moon', 'snow', root_ao=0.06, tip_fade=0.42),
    # Violet tail stays airy & pastel-lilac (no heavy dark purple); Jade keeps rich teal root -> snow tip
    'tailBase': lambda s, _: feather_tile(s, 'king' if s == 'violet' else 'lagoon', 'river' if s == 'violet' else 'king', 'mint' if s == 'violet' else 'river', root_ao=0.18 if s == 'violet' else 0.36, tip_fade=0.18),
    'tailMid': lambda s, _: feather_tile(s, 'river', 'mint', 'ice', root_ao=0.12 if s == 'violet' else 0.22, tip_fade=0.26),
    'tailLight': lambda s, _: feather_tile(s, 'mint', 'ice', 'snow', root_ao=0.08, tip_fade=0.38),
    'tailTip': lambda s, _: feather_tile(s, 'ice', 'moon', 'snow', root_ao=0.04, tip_fade=0.52),
    'ornamentBase': ornament_tile,
    'ornamentFiligree': ornament_tile,
    'ornamentLight': ornament_tile,
    'ornamentGem': ornament_tile,
    'ornamentDrop': ornament_tile,
    'orbBase': orb_tile,
    'orb': orb_tile,
    'orbLight': orb_tile,
    'orbTip': orb_tile,
    'orbRing': orb_tile,
    'orbRingLight': orb_tile,
}
