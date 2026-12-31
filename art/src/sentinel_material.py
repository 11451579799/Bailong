"""LabPBR 1.3 data for the sentinel's packed, frequently shared cube faces."""
from io import BytesIO
from math import sqrt
from PIL import Image


def sample(rgb, glow, rim):
    # Relief in texels, ambient visibility, then smoothness / F0 / porosity / emission.
    r, g, b = rgb
    if glow:  # White runtime UVs receive the jade / fire / stagger tint in the renderer.
        return .32 - .11 * rim, 255, (235, 16, 0, 160 if r == 255 else 72)
    if r > g > b:  # Copper bands, with a dull oxide in the grooves.
        if r < 100:
            return -.16, 196, (68, 9, 32, 255)
        return .14 + r / 950 - .13 * rim, 248, (115 + r // 3, 234, 0, 255)
    if g > b and r < 200:  # Carved green stone.
        return (g - 100) / 420 - .10 * rim, min(255, 175 + g), (92 + g // 2, 12, 6, 255)
    if g > r:  # Forged weapon edge.
        return g / 800 - .17 * rim, 255, (123 + g // 2, 230, 0, 255)
    # Basalt plates. Recess the dark joints and polish worn corners.
    return (r - 65) / 255 - .13 * rim, min(255, 151 + 2*r), (42 + r // 2 + 26*rim, 10, 44, 255)


def companions(texture, islands):
    with Image.open(texture) as source:
        normal = Image.new("RGBA", source.size, (128, 128, 255, 255))
        spec = Image.new("RGBA", source.size, (0, 10, 0, 255))
        for left, top, right, bottom, glow in sorted(islands):
            # Clamp the derivative to this face even when adjacent faces touch in the atlas.
            heights = {}
            for y in range(top, bottom):
                for x in range(left, right):
                    rim = int(x in (left, right-1) or y in (top, bottom-1))
                    h, ao, material = sample(source.getpixel((x, y))[:3], glow, rim)
                    heights[x, y] = h
                    spec.putpixel((x, y), material)
                    normal.putpixel((x, y), (128, 128, ao, 255))
            for (x, y), h in heights.items():
                dx = (heights.get((x-1, y), h) - heights.get((x+1, y), h)) * .5
                dy = (heights.get((x, y-1), h) - heights.get((x, y+1), h)) * .5
                k = 127.5 / sqrt(1 + dx*dx + dy*dy)
                normal.putpixel((x, y), (round(127.5 + k*dx), round(127.5 + k*dy),
                                         normal.getpixel((x, y))[2], 255))
    for suffix, image in (("n", normal), ("s", spec)):
        buf = BytesIO()
        image.save(buf, "PNG")
        yield suffix, buf.getvalue()
