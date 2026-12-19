"""Procedural dual-palette material generator for Bai Long (Jade & Violet)."""
from .common import BASE_UV, EXTRA_TILES, PALETTE_TILES, STYLES, UV, surface
from . import appendages, body, head

_GENERATORS = {}
_GENERATORS.update(body.TILES)
_GENERATORS.update(head.TILES)
_GENERATORS.update(appendages.TILES)


def render_tile(style, tile):
    """Render a 24x24 RGB list of pixel tuples for a given style and UV tile."""
    fn = _GENERATORS.get(tile)
    if fn is not None:
        return fn(style, tile)
    return body.fallback_tile(style, tile)


__all__ = [
    'BASE_UV',
    'EXTRA_TILES',
    'PALETTE_TILES',
    'STYLES',
    'UV',
    'render_tile',
    'surface',
]
