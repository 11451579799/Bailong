"""Procedural textures for the storm sky."""
import io
from PIL import Image


def _storm_eye():
    # A low contrast upper deck behind the six solid banks. Use native pixels
    # here, rather than enlarging a 64px mask over 166 blocks of sky.
    import math
    img = Image.new('RGBA', (160, 160))
    for y in range(160):
        for x in range(160):
            u, v = (x-79.5)/80, (y-79.5)/80
            r = math.hypot(u, v)
            if not .10 < r < 1:
                continue
            angle = math.atan2(v, u)
            curl = 6*angle + 19*r + .9*math.sin(3*angle + 4*r) + .35*math.cos(13*angle - 18*r)
            wisps = math.cos(2*curl + 8*r) + .45*math.sin(4*curl + 7*angle)
            bank = .56 + .27*math.cos(curl) + .12*wisps
            edge = min(1, (r-.10)*6, (1-r)*3.4)
            shade = 225 - 12*round(9*bank)
            alpha = round(192*edge*min(1, max(0, bank*1.1)))
            img.putpixel((x, y), (shade-7, shade, min(255, shade+15), alpha))
    buf = io.BytesIO()
    img.save(buf, format='PNG')
    return buf.getvalue()


def _storm_material(iris):
    """Small, original pixel materials for the moving cloud faces and the gold dragon iris."""
    import math
    n = 64 if iris else 32
    img = Image.new('RGBA', (n, n))
    amber = ('6b2830', 'a43920', 'dc561b', 'fa8523', 'ffae32', 'ffcd51', 'ffe682', 'fff6bc')
    for y in range(n):
        for x in range(n):
            u, v = (2*x+1)/n-1, (2*y+1)/n-1
            r = math.hypot(u, v)
            if iris:
                if r > 1:
                    continue
                a = math.atan2(v, u)
                fibre = math.sin(33*a + 1.6*math.sin(8*a) + 3*r) + .65*math.cos(67*a - 5*r)
                level = 4.4 + 1.4*fibre - 3.6*r + 1.8*v + 1.5*math.sin(4.8*r)
                color = amber[max(0, min(7, round(level)))]
                if r > .91:
                    color = '15233c'
                elif r > .85:
                    color = 'ffdc83' if math.cos(12*a) > -.72 else 'be6931'
                elif r > .78:
                    color = '813622'
                # The pointed slit remains dark at full bloom, with two stepped catchlights.
                slit = abs(u) + .36*abs(v)**1.6
                if slit < .23 and r < .78:
                    color = '0a1224' if slit < .17 else '4b1c24' if slit < .20 else 'fff2ab'
                if (u+.31)**2 + (v+.31)**2 < .109**2 or (u-.28)**2 + (v-.42)**2 < .046**2:
                    color = 'f0ffff'
                img.putpixel((x, y), (*bytes.fromhex(color), 255))
            else:
                # Chipped, shaded banks. The centre remains solid for aiming.
                ridge = math.sin(4*u + 1.7*math.sin(3*v)) + .48*math.sin(8*v + 5*u) + .24*math.cos(14*u - 9*v)
                rim = max(abs(u), abs(v), .64*(abs(u)+abs(v)))
                tone = 207 + 9*round(1.8*ridge) + (21 if rim > .84 else 0)
                alpha = round(255*max(0, min(1, (1.12 - rim + .042*ridge)*5)))
                img.putpixel((x, y), (tone-10, tone, min(255, tone+8), alpha))
    buf = io.BytesIO()
    img.save(buf, format='PNG')
    return buf.getvalue()


def write_storm(z):
    z.writestr('assets/jixue/textures/entity/storm_eye.png', _storm_eye())
    z.writestr('assets/jixue/textures/entity/storm_iris.png', _storm_material(True))
    z.writestr('assets/jixue/textures/entity/storm_bank.png', _storm_material(False))
