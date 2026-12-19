"""Module A: Body scales, interstitial core, belly scutes, dorsal crest, finlets & neck mane."""
import math
from .common import STYLES, blend, clamp, hash2, rgb, shade_color, smoothstep


def _pal(style):
    return STYLES[style]


def scale_tile(style, tile):
    p = _pal(style)
    hi = rgb(p['scale_hi'])
    mid = rgb(p['scale_mid'])
    low = rgb(p['scale_low'])
    edge = rgb(p['scale_edge'])
    ao = rgb(p['scale_ao'])
    back_tint = rgb(p['scale_back_shadow'])
    auric_hi = rgb(p['belly_seam_hi'])
    auric_lo = rgb(p['belly_seam'])
    gem_c = rgb(p['gem_core'])
    gem_h = rgb(p['gem_hi'])

    out = []
    for y in range(24):
        d = abs(y - 11.5)
        for x in range(24):
            # Petal arch silhouette along +X; root sits at x=0..4 (under upper scale's shadow).
            arch = 22.0 - ((d / 11.5) ** 1.72) * 6.2
            n = arch - x
            # Longitudinal cold-jade directional shade + gentle central keel ridge.
            u = clamp(x / 22.0)
            ridge = max(0.0, 1.0 - d / 5.5) * 0.22
            base = blend(low, mid, smoothstep(u * 0.92 + ridge))
            base = blend(base, hi, smoothstep((u - 0.55) / 0.45) * (0.45 + ridge))

            # Subtle cast shadow (AO) where the preceding overlapping scale meets this root.
            root_ao = (1.0 - smoothstep(x / 5.5)) * 0.34
            # Slight cool side-edge bevel towards lateral margin d -> 11.5.
            side_ao = smoothstep((d - 7.0) / 4.5) * 0.36
            c = blend(base, edge, side_ao)
            c = blend(c, ao, root_ao)

            # Crisp porcelain petal lip & recessed grout groove.
            if n <= 0.0:
                c = blend(ao, edge, 0.25)
            elif n <= 1.2:
                c = edge
            elif n <= 2.6:
                c = hi
            elif 3.2 <= n <= 4.3 and d > 2.5:
                c = blend(mid, hi, 0.45)

            # Subtle longitudinal keel sheen on alternating scales for crisp MC contrast.
            if d < 1.3 and 6 <= x <= 17:
                c = blend(c, hi, 0.32 if tile in ('scale0', 'scale2', 'scale3') else 0.16)

            if tile == 'shield':
                if 1.0 <= n <= 2.2:
                    c = ao
                elif 2.2 < n <= 3.4:
                    c = hi
                diamond = abs(n - 9.0) + 0.85 * d
                if 3.4 <= diamond <= 4.3:
                    c = blend(ao, p_dark := rgb(p['metal_dark']), 0.45)
                elif 2.4 <= diamond < 3.4:
                    c = hi
                elif diamond < 2.4:
                    c = blend(gem_c, gem_h, 0.65 if y < 12 else 0.18)
            elif tile == 'auric' and 3.5 <= n <= 5.4 and d < 8.5:
                c = blend(auric_lo, auric_hi, 0.72 if n < 4.5 else 0.18)
            elif tile == 'scale2' and ((6.5 <= n <= 7.5 and d < 1.8) or (5.5 <= n <= 8.5 and y in (11, 12))):
                c = blend(c, gem_c if style == 'jade' else rgb(p['aqua']), 0.35)

            # Dorsal shadow wash on upper body rows (scale0 strongest, scale1 transitional).
            if tile in ('scale0', 'scale1'):
                depth = (0.42 if tile == 'scale0' else 0.21) if style == 'jade' else (0.24 if tile == 'scale0' else 0.10)
                shade = depth * (1.12 - 0.72 * (min(c) / 255.0) ** 4)
                c = blend(c, back_tint, shade)

            # Extremely gentle organic grain so 24x24 doesn't look flat without breaking mipmaps.
            grain = (hash2(x, y, 7) - 0.5) * 0.035
            c = shade_color(c, ao, hi, grain)
            out.append(c)
    return out


def belly_tile(style, tile):
    p = _pal(style)
    hi = rgb(p['belly_hi'])
    mid = rgb(p['belly_mid'])
    low = rgb(p['belly_low'])
    rim = rgb(p['belly_rim'])
    seam = rgb(p['belly_seam'])
    out = []
    for y in range(24):
        d = abs(y - 11.5)
        for x in range(24):
            n = x - int(d * 0.18)
            if n >= 20:
                c = rim
            elif n == 19:
                c = hi
            elif n >= 12:
                c = blend(mid, hi, (n - 12) / 10.0)
            elif n > 4:
                c = blend(low, mid, (n - 4) / 8.0)
            else:
                c = blend(rim, low, 0.45)
            if tile == 'bellyEdge' and n in (3, 4):
                c = blend(c, seam, 0.45)
            elif tile == 'bellyKeel':
                c = blend(mid, hi, 0.55 if 5 <= y <= 18 else 0.15)
                if y in (0, 23):
                    c = rim
            elif tile == 'bellySide':
                c = blend(low, rim, 0.25 + 0.35 * (y / 23.0))
            if y in (0, 23) and tile != 'bellyKeel':
                c = blend(c, rim, 0.28)
            out.append(c)
    return out


def _plume_vane(style, root_key, mid_key, tip_key, phase=0.0, root_ao=0.35, tip_fade=0.35):
    """Smooth longitudinal vane gradient (root AO -> mid hue -> crisp translucent tip)."""
    p = _pal(style)
    c_root = rgb(p[root_key])
    c_mid = rgb(p[mid_key])
    c_tip = rgb(p[tip_key])
    shine = rgb(p['snow'])
    shadow = rgb(p['lagoon'])
    out = []
    for y in range(24):
        # Longitudinal axis along X in lock() cuboids; y is width.
        u = y / 23.0
        edge_d = abs(u - 0.5) * 2.0
        for x in range(24):
            v = x / 23.0
            # Multi-stop longitudinal transition along X
            if v < 0.45:
                c = blend(c_root, c_mid, smoothstep(v / 0.45))
            else:
                c = blend(c_mid, c_tip, smoothstep((v - 0.45) / 0.55))
            # Soft feather barb striations running diagonally along flow
            rib = math.sin((y + x * 0.28 + phase) * 1.15) * 0.5 + 0.5
            c = blend(c, shine, rib * 0.12 * (0.4 + 0.6 * v))
            # Root occlusion + slight lateral edge dark/light crispness
            c = blend(c, shadow, (1.0 - smoothstep(v / 0.30)) * root_ao)
            c = blend(c, shadow, smoothstep((edge_d - 0.72) / 0.28) * 0.20)
            c = blend(c, shine, smoothstep((v - 0.72) / 0.28) * tip_fade)
            out.append(c)
    return out


def _solid_carved(style, key, shadow_key='scale_ao', hi_key='scale_hi', edge_amt=0.18):
    p = _pal(style)
    base = rgb(p[key])
    sh = rgb(p[shadow_key])
    hi = rgb(p[hi_key])
    out = []
    for y in range(24):
        for x in range(24):
            edge = min(x, 23 - x, y, 23 - y)
            t = (edge_amt if edge == 0 else edge_amt * 0.4 if edge == 1 else 0.0) + 0.09 * ((y / 23.0) ** 2 - 0.3)
            t += (hash2(x, y, 19) - 0.5) * 0.03
            out.append(shade_color(base, sh, hi, t))
    return out


def _belly_gold(style, _tile):
    p = _pal(style)
    lo = rgb(p['belly_seam_lo'])
    mid = rgb(p['belly_seam'])
    hi = rgb(p['belly_seam_hi'])
    out = []
    for y in range(24):
        for x in range(24):
            streak = (x + y * 2) % 16
            if streak <= 1:
                c = hi
            elif streak <= 4:
                c = blend(mid, hi, 0.45)
            elif streak >= 13:
                c = blend(mid, lo, 0.45)
            else:
                c = mid
            if y in (0, 23):
                c = lo
            out.append(c)
    return out


def fallback_tile(style, tile):
    p = _pal(style)
    key = tile if tile in p else 'moon'
    return _solid_carved(style, key)


TILES = {
    'scale0': scale_tile,
    'scale1': scale_tile,
    'scale2': scale_tile,
    'scale3': scale_tile,
    'scale4': scale_tile,
    'shield': scale_tile,
    'auric': scale_tile,
    'bellyPlate': belly_tile,
    'bellyEdge': belly_tile,
    'bellyKeel': belly_tile,
    'bellySide': belly_tile,
    'bellyGold': _belly_gold,
    'scaleSide': lambda s, _: _solid_carved(s, 'scale_side', 'scale_ao', 'scale_hi', 0.24),
    'scaleSideIce': lambda s, _: _solid_carved(s, 'ice', 'scale_edge', 'scale_hi', 0.20),
    'scaleCore': lambda s, _: _solid_carved(s, 'scale_core', 'lagoon', 'scale_side', 0.26),
    'dorsalBase': lambda s, _: _plume_vane(s, 'lagoon', 'king', 'river', phase=0.0, root_ao=0.38, tip_fade=0.10),
    'dorsalMid': lambda s, _: _plume_vane(s, 'king', 'river', 'mint', phase=1.1, root_ao=0.25, tip_fade=0.18),
    'dorsalLight': lambda s, _: _plume_vane(s, 'river', 'mint', 'ice', phase=2.2, root_ao=0.15, tip_fade=0.28),
    'dorsalTip': lambda s, _: _plume_vane(s, 'mint', 'ice', 'snow', phase=3.1, root_ao=0.08, tip_fade=0.45),
    'finletBase': lambda s, _: _plume_vane(s, 'king', 'river', 'mint', phase=0.5, root_ao=0.28, tip_fade=0.14),
    'finletMid': lambda s, _: _plume_vane(s, 'river', 'mint', 'ice', phase=1.7, root_ao=0.14, tip_fade=0.25),
    'finletTip': lambda s, _: _plume_vane(s, 'ice', 'moon', 'snow', phase=2.8, root_ao=0.06, tip_fade=0.42),
    'neckManeBase': lambda s, _: _plume_vane(s, 'king', 'river', 'mist', phase=0.4, root_ao=0.26, tip_fade=0.18),
    'neckManeMid': lambda s, _: _plume_vane(s, 'mist', 'ice', 'moon', phase=1.5, root_ao=0.12, tip_fade=0.28),
    'neckManeLight': lambda s, _: _plume_vane(s, 'ice', 'moon', 'snow', phase=2.6, root_ao=0.06, tip_fade=0.40),
    'neckManeTip': lambda s, _: _plume_vane(s, 'moon', 'snow', 'snow', phase=3.5, root_ao=0.04, tip_fade=0.50),
    'mantleRim': lambda s, _: _solid_carved(s, 'lagoon', 'deep', 'mint', 0.22),
    'mantleGem': lambda s, _: _solid_carved(s, 'gem_core', 'river', 'gem_hi', 0.14),
    'snow': lambda s, _: _solid_carved(s, 'snow', 'scale_low', 'scale_hi', 0.10),
    'moon': lambda s, _: _solid_carved(s, 'moon', 'scale_edge', 'scale_hi', 0.14),
    'pearl': lambda s, _: _solid_carved(s, 'pearl', 'scale_edge', 'scale_hi', 0.16),
    'frost': lambda s, _: _solid_carved(s, 'frost', 'lagoon', 'scale_mid', 0.20),
    'cream': lambda s, _: _solid_carved(s, 'cream', 'belly_rim', 'belly_hi', 0.14),
    'ivory': lambda s, _: _solid_carved(s, 'ivory', 'belly_low', 'belly_hi', 0.12),
    'mist': lambda s, _: _solid_carved(s, 'mist', 'king', 'ice', 0.18),
    'ice': lambda s, _: _solid_carved(s, 'ice', 'mist', 'snow', 0.15),
    'river': lambda s, _: _plume_vane(s, 'king', 'river', 'mint', phase=0.9, root_ao=0.20, tip_fade=0.16),
    'lagoon': lambda s, _: _plume_vane(s, 'lagoon', 'king', 'river', phase=0.2, root_ao=0.30, tip_fade=0.10),
    'king': lambda s, _: _plume_vane(s, 'lagoon', 'king', 'mint', phase=0.7, root_ao=0.26, tip_fade=0.14),
    'mint': lambda s, _: _plume_vane(s, 'river', 'mint', 'ice', phase=1.9, root_ao=0.14, tip_fade=0.24),
    'honey': _belly_gold,
    'gold': lambda s, _: _solid_carved(s, 'metal_mid', 'metal_dark', 'metal_hi', 0.22),
    'lightgold': lambda s, _: _solid_carved(s, 'horn_hi', 'horn_mid', 'horn_tip', 0.14),
    'bronze': lambda s, _: _solid_carved(s, 'metal_dark', 'ink', 'metal_mid', 0.24),
    'deep': lambda s, _: _solid_carved(s, 'deep', 'ink', 'lagoon', 0.15),
    'ink': lambda s, _: [rgb(_pal(s)['ink'])] * (24 * 24),
    'aqua': lambda s, _: _solid_carved(s, 'aqua', 'river', 'spark', 0.12),
    'spark': lambda s, _: _solid_carved(s, 'spark', 'aqua', 'star', 0.08),
    'foam': lambda s, _: _solid_carved(s, 'foam', 'river', 'star', 0.10),
    'star': lambda s, _: [rgb(_pal(s)['star'])] * (24 * 24),
    'plum': lambda s, _: _solid_carved(s, 'plum', 'ink', 'wine', 0.14),
    'wine': lambda s, _: _solid_carved(s, 'wine', 'plum', 'rose', 0.14),
    'rose': lambda s, _: _solid_carved(s, 'rose', 'wine', 'coral', 0.14),
    'coral': lambda s, _: _solid_carved(s, 'coral', 'rose', 'blush', 0.14),
    'blush': lambda s, _: _solid_carved(s, 'blush', 'rosepink', 'snow', 0.12),
    'rosepink': lambda s, _: _solid_carved(s, 'rosepink', 'rose', 'blush', 0.14),
}
