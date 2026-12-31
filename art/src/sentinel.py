"""Bake Blockbench 5 free-model cubes and animation tracks for the client."""
import base64
import json
import math
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODEL = ROOT / "art/work/frost_sentinel.bbmodel"
TEXTURE = ROOT / "src/main/resources/assets/jixue/textures/entity/frost_sentinel.png"
CLIPS = ("idle", "walk", "sweep", "slam", "stun")
GLOW = {"head": {"eye_-1", "eye_1"}, "core": {"heart"}, "weapon": {"prism"}}


def xyz(v):
    return -v[0], v[1], -v[2]


def faces(cube):
    # Rotate north-facing Blockbench coordinates into Minecraft yaw zero.
    x, y, z = xyz(cube["origin"])
    a, b, c = (math.radians(i) for i in xyz(cube["rotation"]))
    ca, cb, cc = map(math.cos, (a, b, c))
    sa, sb, sc = map(math.sin, (a, b, c))

    def rotate(i, j, k):
        j, k = j*ca-k*sa, j*sa+k*ca
        i, k = i*cb+k*sb, k*cb-i*sb
        return i*cc-j*sc, i*sc+j*cc, k

    vertices = []
    for n in range(8):
        i, j, k = [cube["to" if n & (1 << t) else "from"][t] for t in range(3)]
        dx, dy, dz = rotate(-i-x, j-y, -k-z)
        vertices.append((x+dx, y+dy, z+dz))
    for side, indices, normal in (
        ("north", (1, 0, 2, 3), (0, 0, 1)), ("south", (4, 5, 7, 6), (0, 0, -1)),
        ("east", (5, 1, 3, 7), (-1, 0, 0)), ("west", (0, 4, 6, 2), (1, 0, 0)),
        ("up", (3, 2, 6, 7), (0, 1, 0)), ("down", (5, 4, 0, 1), (0, -1, 0))
    ):
        yield [vertices[i] for i in indices], rotate(*normal), cube["faces"][side]["uv"]


def bake(archive=None):
    model = json.loads(MODEL.read_text("utf8"))
    groups = {g["uuid"]: g for g in model["groups"]}
    cubes = {c["uuid"]: c for c in model["elements"]}
    clips = {c["name"]: c for c in model["animations"]}
    size = model["resolution"]["width"]
    assert size == model["resolution"]["height"] == 128
    assert 45 <= len(cubes) <= 75 and 10 <= len(groups) <= 14
    assert base64.b64decode(model["textures"][0]["source"].split(",")[1]) == TEXTURE.read_bytes()
    data = bytearray()
    islands = set()

    def pack(fmt, *args):
        data.extend(struct.pack(">" + fmt, *args))

    def write(node):
        group = groups.pop(node["uuid"])
        pivot = xyz(group["origin"])
        parts = [cubes.pop(i) for i in node["children"] if isinstance(i, str)]
        children = [i for i in node["children"] if isinstance(i, dict)]
        name = group["name"].encode("ascii")
        pack(f"H{len(name)}s", len(name), name)
        pack("3fHB", *pivot, len(parts), len(children))
        for cube in parts:
            glow = cube["name"] in GLOW.get(group["name"], ())
            pack("?", glow)
            for points, normal, uv in faces(cube):
                u, v, u2, v2 = uv
                # One model unit is one pixel, including rotated and mirrored faces.
                assert all(i == int(i) for i in uv)
                assert math.isclose(abs(u2-u), math.dist(points[0], points[1]), abs_tol=1e-5), cube["name"]
                assert math.isclose(abs(v2-v), math.dist(points[1], points[2]), abs_tol=1e-5), cube["name"]
                if glow:
                    # Neutral copies permit continuous vertex tinting. Keep jade in the editor.
                    uv = (u + size//2, v, u2 + size//2, v2)
                assert all(0 <= i <= size for i in uv)
                a, b, c, d = map(int, uv)
                islands.add((min(a, c), min(b, d), max(a, c), max(b, d), glow))
                pack("19f", *normal, *(v/size for v in uv), *(v for point in points for v in point))
        for name in CLIPS:
            track = clips[name]["animators"].get(group["uuid"], {})
            for channel in ("rotation", "position"):
                keys = sorted((k for k in track.get("keyframes", []) if k["channel"] == channel),
                              key=lambda k: k["time"])
                pack("B", len(keys))
                for key in keys:
                    point = key["data_points"][0]
                    pack("4f", key["time"] * 20, *xyz([float(point[a]) for a in "xyz"]))
        for child in children:
            write(child)

    pack("5f", *(clips[name]["length"] * 20 for name in CLIPS))
    write(model["outliner"][0])
    assert not groups and not cubes
    if archive is not None:
        from .sentinel_material import companions
        for suffix, png in companions(TEXTURE, islands):
            archive.writestr(f"assets/jixue/textures/entity/frost_sentinel_{suffix}.png", png)
    return data
