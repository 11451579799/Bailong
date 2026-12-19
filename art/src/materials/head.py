"""Module B: Antlers, carved skull/snout porcelain, jewel eyes, fangs, palate, cheek mane & whiskers."""
import math
from .common import STYLES, blend, clamp, hash2, rgb, shade_color, smoothstep


def _pal(style):
    return STYLES[style]


def antler_tile(style, tile):
    """Fluted antler bone / burnished gold (Jade) or charcoal-rimmed razor silver (Violet)."""
    p = _pal(style)
    dark = rgb(p['horn_base'])
    mid_dark = rgb(p['horn_dark'])
    mid = rgb(p['horn_mid'])
    hi = rgb(p['horn_hi'])
    tip = rgb(p['horn_tip'])
    bounce = rgb(p['horn_bounce'])
    out = []
    for y in range(24):
        for x in range(24):
            # Longitudinal flutes + organic growth rings.
            seam = y - round((x - 12) ** 2 / 72.0)
            ring = math.sin(x * 0.65) * 0.5 + 0.5
            if tile == 'hornBase':
                if seam in (6, 7):
                    c = hi if style == 'jade' else tip
                elif seam in (5, 8):
                    c = mid
                else:
                    c = blend(dark, mid_dark, 0.35 * (1.0 - y / 23.0) + 0.15 * ring)
            elif tile == 'hornTip':
                base = blend(hi, tip, smoothstep(x / 18.0))
                if y <= 2:
                    c = blend(mid_dark, mid, 0.5)
                elif 4 <= y <= 8:
                    c = tip
                else:
                    c = base
            else:
                # Main shaft (`horn`) and upper branch (`hornLight`)
                is_light = tile == 'hornLight'
                if seam <= 1:
                    # Crisp 2px dark edge keeps antlers sharp against bright sky without a harsh stripe
                    c = dark if not is_light else mid_dark
                elif seam == 2:
                    c = mid_dark if not is_light else mid
                elif 3 <= seam <= 6 or seam >= 21:
                    c = tip if is_light else hi
                elif 7 <= seam <= 9:
                    c = hi if is_light else mid
                else:
                    grad = smoothstep((y - 7.0) / 15.0)
                    c = blend(mid if not is_light else hi, mid_dark if not is_light else mid, grad * 0.58)
                    # Cool sky/scale bounce light along lower bevel
                    if 16 <= seam <= 19:
                        c = blend(c, bounce, 0.26)
                c = blend(c, tip, ring * 0.08)
            out.append(c)
    return out


def eye_tile(style, tile):
    """Deep-set jewel iris, glowing rim, dark kohl socket & crisp catchlights."""
    p = _pal(style)
    if tile == 'eyeSocket':
        base = rgb(p['eye_socket'])
        sh = rgb(p['ink'])
        return [blend(base, sh, 0.45 * (y / 23.0)) for y in range(24) for _ in range(24)]
    if tile == 'eyeLilac':
        # Upper scleral / jewel rim halo
        c0 = rgb(p['eye_lilac'])
        c1 = rgb(p['eye_flare'])
        return [blend(c0, c1, y / 23.0) for y in range(24) for _ in range(24)]
    if tile == 'eyeRim':
        c0 = rgb(p['eye_rim'])
        c1 = rgb(p['ink'])
        return [blend(c0, c1, 0.25 * (y / 23.0)) for y in range(24) for _ in range(24)]
    if tile == 'eyeViolet':
        # Main glowing iris with subtle vertical crystal facet
        c0 = rgb(p['eye_rim'])
        c1 = rgb(p['eye_violet'])
        c2 = rgb(p['eye_flare'])
        out = []
        for y in range(24):
            t = y / 23.0
            for x in range(24):
                d = abs(x - 11.5) / 11.5
                c = blend(c0, c1, smoothstep(t * 0.85))
                c = blend(c, c2, smoothstep((t - 0.55) / 0.45) * (1.0 - 0.5 * d))
                out.append(c)
        return out
    # eyeFlare: bright lower iris crescent reflection
    c0 = rgb(p['eye_flare'])
    c1 = rgb(p['star'])
    return [blend(c0, c1, 0.45 * (1.0 - abs(x - 11.5) / 12.0) * (y / 23.0)) for y in range(24) for x in range(24)]


def porcelain_skull(style, tile):
    p = _pal(style)
    hi = rgb(p['scale_hi'])
    mid = rgb(p['moon'])
    shade = rgb(p['scale_low'])
    edge = rgb(p['scale_edge'])
    if tile == 'snoutBridge':
        base, sh = hi, shade
    elif tile == 'snoutIce':
        base, sh = rgb(p['ice']), rgb(p['mist'])
    elif tile == 'skullWhite':
        base, sh = mid, shade
    elif tile == 'browBone':
        base, sh = blend(mid, rgb(p['ice']), 0.4), edge
    elif tile == 'browShadow':
        base, sh = rgb(p['mist']), rgb(p['scale_ao'])
    elif tile == 'lidLight':
        base, sh = rgb(p['lid_light']), rgb(p['cream'])
    elif tile == 'lid':
        base, sh = rgb(p['cream']), rgb(p['brow_mid'])
    else:  # skullShade
        base, sh = rgb(p['pearl']), edge

    out = []
    for y in range(24):
        for x in range(24):
            b = min(x, 23 - x, y, 23 - y)
            t = (0.20 if b == 0 else 0.08 if b == 1 else 0.0) + 0.14 * ((y / 23.0) ** 2) - 0.16 * (1.0 - y / 23.0) ** 2
            t += (hash2(x, y, 31) - 0.5) * 0.025
            out.append(shade_color(base, sh, hi, t))
    return out


def fang_tile(style, tile):
    p = _pal(style)
    root = rgb(p['belly_low'])
    mid = rgb(p['ivory'])
    tip = rgb(p['snow'])
    out = []
    for y in range(24):
        for x in range(24):
            u = y / 23.0
            base = mid if tile == 'fangIvory' else blend(mid, tip, 0.55)
            c = blend(root, base, smoothstep(u / 0.45))
            c = blend(c, tip, smoothstep((u - 0.55) / 0.45) * 0.85)
            if abs(x - 10) <= 2:
                c = blend(c, tip, 0.45)
            elif x <= 2 or x >= 21:
                c = blend(c, root, 0.35)
            out.append(c)
    return out


def mouth_tile(style, tile):
    """Organic shadowed palate/throat/tongue with subtle wet sheen (no flat red brick)."""
    p = _pal(style)
    if tile == 'earBlush':
        base, sh, hi = rgb(p['rosepink']), rgb(p['rose']), rgb(p['blush'])
    elif tile == 'mouthPlum':
        base, sh, hi = rgb(p['plum']), rgb(p['ink']), rgb(p['wine'])
    elif tile == 'mouthWine':
        base, sh, hi = rgb(p['wine']), rgb(p['plum']), rgb(p['rose'])
    else:  # mouthRose (tongue)
        base, sh, hi = rgb(p['rose']), rgb(p['wine']), rgb(p['coral'])
    out = []
    for y in range(24):
        for x in range(24):
            d = abs(y - 11.5) / 11.5
            ridge = math.sin(x * 0.85) * 0.5 + 0.5
            # Deepen center throat & margins; add subtle wet highlight along median
            c = blend(base, sh, 0.32 * d + 0.14 * (1.0 - x / 23.0))
            if d < 0.32 and (x + y) % 9 < 2:
                c = blend(c, hi, 0.28)
            else:
                c = blend(c, hi, ridge * 0.10)
            out.append(c)
    return out


def seal_tile(style, tile):
    p = _pal(style)
    if tile in ('sealGold', 'hornCollar'):
        dark, mid, hi = rgb(p['metal_dark']), rgb(p['metal_mid']), rgb(p['metal_hi'])
        if tile == 'hornCollar':
            dark, mid, hi = rgb(p['knot_dark']), rgb(p['lagoon']), rgb(p['knot_hi'])
        out = []
        for y in range(24):
            for x in range(24):
                edge = min(x, 23 - x, y, 23 - y)
                if edge <= 1:
                    c = dark
                elif edge == 2 or (x + y) in (10, 11, 22, 23):
                    c = hi
                else:
                    c = blend(mid, dark, 0.28 * (y / 23.0))
                out.append(c)
        return out
    if tile == 'sealFrame':
        dark, mid, hi = rgb(p['knot_dark']), rgb(p['lagoon']), rgb(p['mint'])
        return [blend(mid, dark, 0.45 if min(x, 23 - x, y, 23 - y) <= 2 else 0.15 * y / 23.0) for y in range(24) for x in range(24)]
    # sealGem / sealCore
    c0 = rgb(p['gem_core'])
    c1 = rgb(p['gem_hi'])
    c2 = rgb(p['star'])
    out = []
    for y in range(24):
        for x in range(24):
            dist = (abs(x - 11.5) + abs(y - 11.5)) / 23.0
            c = blend(c1, c0, smoothstep(dist))
            if tile == 'sealCore' or (abs(x - 8) + abs(y - 8) <= 2):
                c = blend(c, c2, 0.72)
            out.append(c)
    return out


def silk_mane_tile(style, tile):
    p = _pal(style)
    stops = {
        'cheekManeBase': ('lagoon', 'king', 'river'),
        'cheekManeMid': ('king', 'river', 'mist'),
        'cheekManeLight': ('mist', 'ice', 'moon'),
        'cheekManeTip': ('ice', 'moon', 'snow'),
    }[tile]
    c0, c1, c2 = rgb(p[stops[0]]), rgb(p[stops[1]]), rgb(p[stops[2]])
    sh, hi = rgb(p['lagoon']), rgb(p['snow'])
    out = []
    for y in range(24):
        strand = math.sin(y * 1.35) * 0.5 + 0.5
        for x in range(24):
            u = x / 23.0
            c = blend(c0, c1, smoothstep(u / 0.5)) if u < 0.5 else blend(c1, c2, smoothstep((u - 0.5) / 0.5))
            c = blend(c, hi, strand * 0.18)
            c = blend(c, sh, (1.0 - smoothstep(u / 0.35)) * (0.24 if tile == 'cheekManeBase' else 0.08))
            out.append(c)
    return out


def whisker_tile(style, tile):
    p = _pal(style)
    if tile == 'whiskerIce':
        base, hi, sh = rgb(p['ice']), rgb(p['snow']), rgb(p['mist'])
    elif tile == 'whiskerRoot':
        base, hi, sh = rgb(p['cream']), rgb(p['ivory']), rgb(p['scale_edge'])
    elif tile == 'whiskerMid':
        base, hi, sh = rgb(p['ivory']), rgb(p['snow']), rgb(p['cream'])
    else:
        base, hi, sh = rgb(p['snow']), rgb(p['star']), rgb(p['moon'])
    out = []
    for y in range(24):
        d = abs(y - 11.5) / 11.5
        for x in range(24):
            c = blend(hi, base, smoothstep(d * 0.85))
            if y >= 19:
                c = blend(c, sh, 0.35)
            out.append(c)
    return out


TILES = {
    'hornBase': antler_tile,
    'horn': antler_tile,
    'hornLight': antler_tile,
    'hornTip': antler_tile,
    'hornCollar': seal_tile,
    'brow': lambda s, _: porcelain_skull(s, 'lid'),
    'browRoot': lambda s, _: antler_tile(s, 'hornBase'),
    'lid': porcelain_skull,
    'lidLight': porcelain_skull,
    'browBone': porcelain_skull,
    'browShadow': porcelain_skull,
    'skullWhite': porcelain_skull,
    'skullShade': porcelain_skull,
    'snoutBridge': porcelain_skull,
    'snoutIce': porcelain_skull,
    'fangIvory': fang_tile,
    'fangTip': fang_tile,
    'mouthPlum': mouth_tile,
    'mouthWine': mouth_tile,
    'mouthRose': mouth_tile,
    'earBlush': mouth_tile,
    'sealFrame': seal_tile,
    'sealGold': seal_tile,
    'sealGem': seal_tile,
    'sealCore': seal_tile,
    'cheekManeBase': silk_mane_tile,
    'cheekManeMid': silk_mane_tile,
    'cheekManeLight': silk_mane_tile,
    'cheekManeTip': silk_mane_tile,
    'whiskerRoot': whisker_tile,
    'whiskerMid': whisker_tile,
    'whiskerTip': whisker_tile,
    'whiskerIce': whisker_tile,
    'eyeSocket': eye_tile,
    'eyeLilac': eye_tile,
    'eyeRim': eye_tile,
    'eyeViolet': eye_tile,
    'eyeFlare': eye_tile,
}
