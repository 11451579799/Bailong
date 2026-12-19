"""Shared color math, style palettes, and part+face UV slot decoupling."""
import json
import math
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
BASE_UV = json.loads((ROOT / 'art/work/uv.json').read_text('utf8'))


def rgb(code):
    return tuple(bytes.fromhex(code))


def clamp(x, lo=0.0, hi=1.0):
    return lo if x < lo else hi if x > hi else x


def blend(a, b, t):
    t = clamp(t, 0.0, 1.0)
    return tuple(round(i + (j - i) * t) for i, j in zip(a, b))


def smoothstep(t):
    t = clamp(t, 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def hash2(x, y, seed=0):
    n = (x * 374761393 + y * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFFFF) / 65535.0


def shade_color(base, shadow, highlight, t):
    if t >= 0.0:
        return blend(base, shadow, t)
    return blend(base, highlight, -t)


# Unified dual-palette token tables (no external image cropping).
STYLES = {
    'jade': {
        # Whites & cool-jade porcelain tones (hue-shifted shadows, never muddy grey)
        'snow': 'ffffff',
        'moon': 'f4fbfe',
        'pearl': 'e4f3f8',
        'frost': '9ec2d2',
        'cream': 'fbf1d9',
        'ivory': 'fffaf0',
        'scale_hi': 'ffffff',
        'scale_mid': 'eef9fc',
        'scale_low': 'd5ebf3',
        'scale_edge': '86b3c6',
        'scale_ao': '548399',
        'scale_side': 'b5d6e3',
        'scale_core': '6b98ad',
        'scale_back_shadow': '14586f',
        'belly_hi': 'fffdf5',
        'belly_mid': 'f7ebd0',
        'belly_low': 'e3caa0',
        'belly_rim': 'c89d64',
        'belly_seam': 'dfac4f',
        'belly_seam_hi': 'ffebaa',
        'belly_seam_lo': '8f5823',
        # Cyan-jade dorsal/mane/tail gradient (rich teal root -> vibrant lake-aqua -> ice -> snow)
        'lagoon': '11485c',
        'king': '166b83',
        'river': '278fa5',
        'mint': '5cd6d3',
        'ice': 'b6ecef',
        'mist': '6ebfcf',
        'aqua': '21e0d0',
        'spark': 'b8fff5',
        'foam': '8dfaf0',
        'star': 'ffffff',
        # Burnished gold antlers & filigree metalwork
        'horn_base': '7d481e',
        'horn_dark': 'a86729',
        'horn_mid': 'eab14d',
        'horn_hi': 'ffdf8e',
        'horn_tip': 'fff8e4',
        'horn_bounce': '87c9d4',
        'metal_dark': '78441c',
        'metal_mid': 'e6ab47',
        'metal_hi': 'fff0b8',
        'talon_root': '8a5223',
        'talon_mid': 'deb05b',
        'talon_tip': 'fff6dd',
        # Dark slate-teal inks & warm mouth/ear accents
        'deep': '102940',
        'ink': '081422',
        'plum': '3d162c',
        'wine': '6b2236',
        'rose': 'a83c4b',
        'coral': 'd96660',
        'blush': 'ffbbb2',
        'rosepink': 'de8c90',
        # Eyes (jade-cyan jewel iris)
        'eye_socket': '103848',
        'eye_lilac': 'b7fff6',
        'eye_rim': '0f5d6c',
        'eye_violet': '1edac9',
        'eye_flare': 'a8fff2',
        'brow_base': '7d481e',
        'brow_mid': 'e8af4c',
        'lid_light': 'fff0c2',
        # Pearl & ornament
        'orb_base': '1e7d92',
        'orb_mid': '2ed7c9',
        'orb_light': '9cfbf0',
        'orb_tip': 'e6fffa',
        'orb_ring': 'e3aa4a',
        'orb_ring_hi': 'fff2c4',
        'knot_dark': '174c5e',
        'knot_mid': 'e8f7fb',
        'knot_hi': 'ffffff',
        'gem_core': '21e0d0',
        'gem_hi': 'c8fff8',
    },
    'violet': {
        # 85% luminous moon-white porcelain (strictly aligned with maiden Jixue-Final-Full)
        'snow': 'fffcff',
        'moon': 'f8f5ff',
        'pearl': 'efeafd',
        'frost': 'b5add4',
        'cream': 'e6e0f5',
        'ivory': 'fff8fc',
        'scale_hi': 'ffffff',
        'scale_mid': 'f5f1ff',
        'scale_low': 'e3dcf7',
        'scale_edge': 'a69cc9',
        'scale_ao': '7b6fa8',
        'scale_side': 'ccc3e8',
        'scale_core': '8478b0',
        'scale_back_shadow': '66549c',
        'belly_hi': 'fffdff',
        'belly_mid': 'f7f2fc',
        'belly_low': 'e2d8ee',
        'belly_rim': 'b6a8cb',
        'belly_seam': 'd4cbe6',
        'belly_seam_hi': 'ffffff',
        'belly_seam_lo': '5c4e78',
        # Airy pastel lilac mane & tail gradient (matches maiden wings & skirt)
        'lagoon': '5e4e8c',
        'king': '8473c2',
        'river': 'a492e3',
        'mint': 'd0c2f7',
        'ice': 'efe8ff',
        'mist': 'd8cef8',
        'aqua': 'a57df5',
        'spark': 'f5ecff',
        'foam': 'e4e2ff',
        'star': 'ffffff',
        # Maiden-style filigree metalwork: charcoal-violet base + razor-bright pure silver ridges
        'horn_base': '3b2e4d',
        'horn_dark': '5b4b75',
        'horn_mid': 'b8aed4',
        'horn_hi': 'efeaff',
        'horn_tip': 'ffffff',
        'horn_bounce': 'd4c6f5',
        'metal_dark': '443559',
        'metal_mid': 'aea2c9',
        'metal_hi': 'ffffff',
        'talon_root': '423357',
        'talon_mid': '988cb5',
        'talon_tip': 'f8f4ff',
        # Deep charcoal-violet ink & refined mouth/ear accents
        'deep': '2d2440',
        'ink': '191329',
        'plum': '3d1b33',
        'wine': '6b2c44',
        'rose': 'aa526d',
        'coral': 'd88296',
        'blush': 'ffdce4',
        'rosepink': 'dc9db2',
        # Eyes (vivid amethyst-violet jewel iris)
        'eye_socket': '32264f',
        'eye_lilac': 'e4d4ff',
        'eye_rim': '56239c',
        'eye_violet': '9f45ff',
        'eye_flare': 'e0a6ff',
        'brow_base': '4a3b61',
        'brow_mid': 'a89cc2',
        'lid_light': 'f0e6f5',
        # Pearl & ornament (maiden knot & soft lavender orb)
        'orb_base': '6961b8',
        'orb_mid': '9f8cf7',
        'orb_light': 'cdd9ff',
        'orb_tip': 'f4f9ff',
        'orb_ring': '9a8eb8',
        'orb_ring_hi': 'ffffff',
        'knot_dark': '463759',
        'knot_mid': 'ebe4fa',
        'knot_hi': 'ffffff',
        'gem_core': 'a97eff',
        'gem_hi': 'f3e8ff',
    },
}

# Original dragon tiles in uv.json whose coordinates remain unchanged.
BASE_DRAGON_TILES = (
    'snow', 'moon', 'pearl', 'frost', 'cream', 'ivory', 'mist', 'ice',
    'river', 'lagoon', 'king', 'mint', 'gold', 'honey', 'lightgold', 'bronze',
    'deep', 'ink', 'plum', 'wine', 'rose', 'coral', 'aqua', 'spark', 'star',
    'blush', 'rosepink', 'scale0', 'scale1', 'scale2', 'scale3', 'scale4',
    'shield', 'auric', 'bellyPlate', 'bellyEdge',
    'eyeSocket', 'eyeLilac', 'eyeRim', 'eyeViolet', 'eyeFlare',
)

# Decoupled part+face tiles laid out in a multi-row 24x24 grid (+4px gutter) at y >= 196.
EXTRA_TILES = (
    # Legacy alias names kept compatible + head/antler decoupling
    'hornBase', 'horn', 'hornLight', 'hornTip', 'hornCollar',
    'brow', 'browRoot', 'lid', 'lidLight', 'browBone', 'browShadow',
    'skullWhite', 'skullShade', 'snoutBridge', 'snoutIce',
    'fangIvory', 'fangTip', 'mouthPlum', 'mouthWine', 'mouthRose', 'earBlush',
    'sealFrame', 'sealGold', 'sealGem', 'sealCore',
    'cheekManeBase', 'cheekManeMid', 'cheekManeLight', 'cheekManeTip',
    'whiskerRoot', 'whiskerMid', 'whiskerTip', 'whiskerIce',
    # Mane ornaments
    'ornamentBase', 'ornamentFiligree', 'ornamentLight', 'ornamentGem', 'ornamentDrop',
    # Body (Module A)
    'scaleSide', 'scaleSideIce', 'scaleCore', 'bellyKeel', 'bellySide', 'bellyGold',
    'dorsalBase', 'dorsalMid', 'dorsalLight', 'dorsalTip',
    'finletBase', 'finletMid', 'finletTip',
    'neckManeBase', 'neckManeMid', 'neckManeLight', 'neckManeTip',
    'mantleRim', 'mantleGem',
    # Limbs & claws (Module C)
    'limbScale', 'limbShade', 'talon', 'talonBase', 'talonTip',
    'cuffMetal', 'cuffInlay', 'palmGem',
    'limbPlumeBase', 'limbPlumeMid', 'limbPlumeTip',
    # Tail plumes (Module C)
    'tailBase', 'tailMid', 'tailLight', 'tailTip',
    # Pearl (Module C)
    'orbBase', 'orb', 'orbLight', 'orbTip', 'orbRing', 'orbRingLight',
)

assert len(EXTRA_TILES) <= 160, f'Too many extra tiles: {len(EXTRA_TILES)}'

UV = dict(BASE_UV)
for idx, tile in enumerate(EXTRA_TILES):
    col, row = idx % 16, idx // 16
    x, y = 4 + 32 * col, 196 + 32 * row
    assert x + 28 <= 512 and y + 28 <= 512
    UV[tile] = [x, y, x + 24, y + 24]

PALETTE_TILES = tuple(dict.fromkeys((*BASE_DRAGON_TILES, *EXTRA_TILES)))


def surface(group, material, side=None, name=None):
    """Map (group, base material, optional cube face side, optional box name) to a decoupled UV tile."""
    # Preserve explicit scale/belly/eye detail maps first, except non-up faces on scales/belly.
    if material in ('scale0', 'scale1', 'scale2', 'scale3', 'scale4', 'shield', 'auric',
                    'bellyPlate', 'bellyEdge', 'eyeSocket', 'eyeLilac', 'eyeRim',
                    'eyeViolet', 'eyeFlare', 'star'):
        return material

    # 1. Head & Antlers
    if group.startswith('01 Head/Golden antlers'):
        if name == 'Antler':
            return {'honey': 'hornBase', 'gold': 'horn', 'lightgold': 'hornLight', 'ivory': 'hornTip'}.get(material, material)
        return {'gold': 'horn', 'lightgold': 'hornLight', 'lagoon': 'hornCollar'}.get(material, material)

    if group.startswith('01 Head/Eyes'):
        if material == 'ink':
            return 'ink'
        return {
            'mist': 'browShadow', 'ice': 'browBone', 'ivory': 'lidLight',
            'cream': 'lid', 'snow': 'browBone',
        }.get(material, material)

    if group.startswith('01 Head/Skull'):
        if name == 'Upper fang':
            return 'fangTip' if material == 'snow' else 'fangIvory'
        if name == 'Brow seal':
            return 'sealGem'
        if name == 'Brow light':
            return 'sealCore'
        if name == 'Plume':
            return {'cream': 'cheekManeBase', 'ivory': 'cheekManeTip', 'snow': 'cheekManeTip',
                    'moon': 'cheekManeLight', 'ice': 'cheekManeMid', 'mist': 'cheekManeBase'}.get(material, material)
        return {
            'gold': 'sealGold', 'lagoon': 'sealFrame', 'aqua': 'sealGem', 'spark': 'sealCore',
            'wine': 'mouthWine', 'plum': 'mouthPlum', 'rose': 'mouthRose',
            'moon': 'skullWhite', 'pearl': 'skullShade', 'snow': 'snoutBridge',
            'ice': 'snoutIce', 'ivory': 'skullWhite', 'cream': 'skullShade', 'mist': 'skullShade',
        }.get(material, material)

    if group.startswith('01 Head/Chin and teeth'):
        if name == 'Lower fang':
            return 'fangTip' if material == 'snow' else 'fangIvory'
        if name == 'Plume':
            return {'king': 'dorsalBase', 'river': 'dorsalMid', 'mint': 'dorsalLight',
                    'ice': 'dorsalTip', 'mist': 'cheekManeBase', 'moon': 'cheekManeLight',
                    'pearl': 'skullShade', 'snow': 'cheekManeTip', 'cream': 'cheekManeMid'}.get(material, material)
        return {
            'wine': 'mouthWine', 'plum': 'mouthPlum', 'rose': 'mouthRose',
            'pearl': 'skullShade', 'moon': 'skullWhite', 'ivory': 'skullWhite', 'ice': 'snoutIce',
        }.get(material, material)

    if group.startswith('01 Head/Ears'):
        return {'rosepink': 'earBlush', 'blush': 'earBlush', 'cream': 'skullShade',
                'pearl': 'skullShade', 'ice': 'snoutIce', 'snow': 'skullWhite'}.get(material, material)

    # 2. Mane, Whiskers, Ornaments
    if group.startswith('02 Mane/Ornaments'):
        return {'lagoon': 'ornamentBase', 'moon': 'ornamentFiligree', 'mist': 'ornamentFiligree',
                'ice': 'ornamentLight', 'snow': 'ornamentLight', 'mint': 'ornamentGem',
                'aqua': 'ornamentDrop'}.get(material, material)

    if group.startswith('02 Mane/Silk'):
        return {'king': 'cheekManeBase', 'river': 'cheekManeBase', 'mist': 'cheekManeMid',
                'mint': 'cheekManeMid', 'ice': 'cheekManeLight', 'moon': 'cheekManeLight',
                'snow': 'cheekManeTip', 'ivory': 'cheekManeTip'}.get(material, material)

    if group.startswith('02 Mane/Whiskers'):
        return {'cream': 'whiskerRoot', 'ivory': 'whiskerMid', 'snow': 'whiskerTip',
                'ice': 'whiskerIce'}.get(material, material)

    # 3. Limbs & Claws
    if group.startswith('03 Limbs'):
        if group.endswith(' | Claws'):
            if name == 'Plume':
                return {'gold': 'talonBase', 'lightgold': 'talonTip', 'moon': 'talonBase'}.get(material, material)
            return {'gold': 'cuffMetal', 'aqua': 'palmGem', 'pearl': 'limbScale',
                    'moon': 'limbScale', 'cream': 'talonTip'}.get(material, material)
        if group.endswith(' | Wrist'):
            if name == 'Plume':
                return {'mint': 'limbPlumeBase', 'ice': 'limbPlumeMid', 'snow': 'limbPlumeTip'}.get(material, material)
            return {'gold': 'cuffMetal', 'king': 'cuffInlay', 'ivory': 'limbScale', 'pearl': 'limbScale'}.get(material, material)
        if group.endswith(' | Elbow'):
            if name == 'Plume':
                return {'river': 'limbPlumeBase', 'mint': 'limbPlumeBase', 'mist': 'limbPlumeMid',
                        'ice': 'limbPlumeMid', 'snow': 'limbPlumeTip'}.get(material, material)
            return {'pearl': 'limbScale', 'moon': 'limbShade'}.get(material, material)
        if name == 'Plume':
            return {'river': 'limbPlumeBase', 'ice': 'limbPlumeMid', 'snow': 'limbPlumeTip'}.get(material, material)
        return {'pearl': 'limbScale', 'moon': 'limbShade'}.get(material, material)

    # 4. Body
    if group.startswith('04 Body'):
        if name == 'Core':
            return 'scaleCore'
        if name == 'Keel':
            return 'bellyKeel'
        if name in ('Lapped scale', 'Mantle scale'):
            return 'scaleSideIce' if material == 'ice' else 'scaleSide'
        if material == 'honey':
            return 'bellyGold'
        if material in ('ivory', 'cream') and side != 'up':
            return 'bellySide'
        if name == 'Dorsal flame' or material in ('king', 'river'):
            if name in ('Finlet', 'Side covert'):
                return {'river': 'finletBase', 'mint': 'finletMid', 'ice': 'finletMid',
                        'snow': 'finletTip', 'king': 'finletBase'}.get(material, material)
            if name == 'Neck mane':
                return {'king': 'neckManeBase', 'river': 'neckManeMid', 'mist': 'neckManeMid',
                        'ice': 'neckManeLight', 'snow': 'neckManeTip'}.get(material, material)
            return {'king': 'dorsalBase', 'river': 'dorsalMid', 'mint': 'dorsalLight',
                    'ice': 'dorsalTip'}.get(material, material)
        if name in ('Finlet', 'Side covert'):
            return {'mint': 'finletBase', 'ice': 'finletMid', 'snow': 'finletTip'}.get(material, material)
        if name == 'Neck mane':
            return {'mist': 'neckManeMid', 'ice': 'neckManeLight', 'snow': 'neckManeTip'}.get(material, material)
        if name == 'Plume':
            return {'lagoon': 'mantleRim', 'king': 'dorsalBase', 'river': 'dorsalMid',
                    'mint': 'dorsalLight', 'mist': 'neckManeMid', 'ice': 'dorsalTip',
                    'moon': 'neckManeLight', 'pearl': 'scaleSide', 'snow': 'neckManeTip'}.get(material, material)
        if material in ('mist', 'aqua', 'spark'):
            return {'mist': 'mantleRim', 'aqua': 'mantleGem', 'spark': 'sealCore'}.get(material, material)

    # 5. Tail
    if group.startswith('05 Tail'):
        return {'king': 'tailBase', 'river': 'tailMid', 'mint': 'tailLight',
                'ice': 'tailLight', 'moon': 'tailTip', 'snow': 'tailTip'}.get(material, material)

    # 6. Pearl
    if group.startswith('06 Pearl'):
        return {'river': 'orbBase', 'aqua': 'orb', 'foam': 'orbLight', 'spark': 'orbTip',
                'gold': 'orbRing', 'lightgold': 'orbRingLight'}.get(material, material)

    return material
