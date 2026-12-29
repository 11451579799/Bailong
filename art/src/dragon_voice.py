"""Rebuild the original white-dragon voice bank with Python and FFmpeg. No samples are required."""
from array import array
from math import cos, exp, pi, sin, sqrt, tanh, tau
from pathlib import Path
from random import Random
import json
import subprocess

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'src/main/resources/assets/jixue'
DEST = ASSETS / 'sounds/dragon'
RATE = 32000

# Duration, pitch contour (seconds, Hz), throat pressure, upper call, exhalation, ice grains.
# The paired upward inflection and falling fifth recur at different speeds across the calls.
SCORES = {
    'aloft': (2.82, [(0,51),(.32,73),(.55,69),(.95,104),(1.22,97),(1.53,73),(2.17,62),(2.82,48)],
              .33, .97, .38, [.55,1.52,1.61]),
    'aloft_far': (2.45, [(0,63),(.26,82),(.55,78),(.84,96),(1.34,65),(2.45,45)],
                  .41, .75, .55, [.81,1.35]),
    'challenge': (2.17, [(0,45),(.12,74),(.22,65),(.46,107),(.78,93),(.94,102),(1.17,68),(1.66,52),(2.17,39)],
                  .94, .89, .66, [.18,.29,.49,1.19]),
    'inhale': (.94, [(0,40),(.22,51),(.56,62),(.80,86),(.94,98)], .52, .24, .97, [.61,.69,.78]),
    'fang': (.57, [(0,67),(.06,104),(.15,85),(.27,55),(.57,38)], .88, .37, .95, [.055,.094]),
    'return': (.63, [(0,93),(.08,124),(.23,83),(.36,61),(.63,45)], .93, .64, .88, [.04,.08,.11]),
    'exposed': (.40, [(0,70),(.06,114),(.14,99),(.4,79)], .20, .73, .17, [.012,.045,.064,.11]),
    'hurt': (.42, [(0,81),(.046,116),(.13,74),(.42,47)], .84, .30, .42, []),
    'hurt_low': (.46, [(0,61),(.055,84),(.14,82),(.21,63),(.46,42)], .90, .25, .57, []),
    'shatter': (1.32, [(0,75),(.075,131),(.23,109),(.35,75),(.46,77),(.65,50),(1.32,35)],
                .85, .82, .58, [.009,.029,.04,.067,.085,.21,.27,.41,.48,.52]),
    'tempest': (1.92, [(0,43),(.27,52),(.6,62),(.86,58),(1.30,87),(1.67,115),(1.92,88)],
                .68, .94, .74, [.56,.77,1.11,1.31,1.48,1.56]),
    'slam': (1.24, [(0,98),(.05,81),(.17,55),(.32,48),(.62,43),(1.24,33)],
             .98, .46, 1., [.002,.015,.026,.059,.093,.14,.26,.32]),
    'death': (3.65, [(0,64),(.17,87),(.39,80),(.69,101),(1.05,95),(1.31,66),(1.62,58),(2.2,49),(3.65,34)],
              .65, .98, .46, [.26,1.31,1.54,1.84,2.11,2.48,2.64]),
    'unbind': (2.46, [(0,43),(.18,52),(.44,69),(.86,58),(1.63,43),(2.46,32)],
               .39, .61, .39, [.015,.047,.073,.11,.32]),
}
ENDING = ('body_fall', 'strain', 'unbind')
EVENTS = {k: [k] for k in SCORES if k not in ('aloft_far','hurt_low')}
EVENTS.update(body_fall=['body_fall'], strain=['strain'])
EVENTS['aloft'].append('aloft_far')
EVENTS['hurt'].append('hurt_low')


def smooth(x):
    x = max(0., min(1., x))
    return x * x * (3 - 2 * x)


class Resonator:
    """A damped air column. Retune every 2 ms as the throat opens."""
    def __init__(self):
        self.y1 = self.y2 = 0.

    def tune(self, hz, width):
        radius = exp(-pi * width / RATE)
        self.a = 2 * radius * cos(tau * hz / RATE)
        self.b = -radius * radius
        self.gain = (1 - radius) * sin(tau * hz / RATE) * 2

    def ring(self, x):
        y = self.gain * x + self.a * self.y1 + self.b * self.y2
        self.y2, self.y1 = self.y1, y
        return y


def foley(key):
    """Snow compressed under a heavy landing, twisted fibres and the final recoil."""
    rng = Random('jixue/foley/' + key)
    snow, snap = key == 'body_fall', key == 'unbind'
    duration = .82 if snow else .64 if snap else .36
    low, rasp, air = Resonator(), Resonator(), Resonator()
    low.tune(108 if snow else 311, 59)
    air.tune(2380 if snow else 3250, 1730)
    phase = fuzz = 0.
    grains = [(.0, 1.)]
    for _ in range(17 if snow else 9):
        grains.append((rng.random() ** 1.6 * (.39 if snow else .105 if snap else .25), rng.uniform(.16, .51)))
    energy = [0.] * round(RATE * duration)
    for start, gain in grains:
        offset = int(start * RATE)
        for j in range(int(.073 * RATE)):
            energy[offset+j] += gain * exp(-j / RATE * (76 if snow else 198))
    out = []
    for i, grain in enumerate(energy):
        t, u = i / RATE, i / len(energy)
        n = rng.uniform(-1, 1)
        fuzz += .015 * (n - fuzz)
        if i % 64 == 0:
            rasp.tune(640 - 270 * u if snow else 910 + 750 * u + 440 * fuzz, 360)
        if snow:
            phase += tau / RATE * (46 + 77 * exp(-27*t) + 28*fuzz)
            thud = (.68*sin(phase) + .24*sin(phase*1.91)) * exp(-7*t)
            spray = (.4*air.ring(n) + .65*rasp.ring(n)) * (exp(-6*t) + .68*grain)
            sample = thud + spray + low.ring(n) * (3.8*exp(-9*t) + 1.15*grain)
        else:
            f = 72 + 106*exp(-36*t) if snap else 116 + 55*smooth(u)
            phase += tau / RATE * f * (1 + .13*fuzz)
            ring = sin(phase + 1.4*fuzz) + .37*sin(phase*2.063) + .22*sin(phase*4.18)
            grip = exp(-11*t) if snap else smooth(t/.12)*smooth((duration-t)/.10)
            rub = 1.4*rasp.ring(n) + 1.7*low.ring(n) + .58*air.ring(n)
            creak = .6 + .4*sin(phase*.23 + 5*fuzz)
            sample = (.47 if snap else .16*creak)*ring*grip + rub*(.95*grip*creak + 2.4*grain)
        out.append(tanh(sample * 1.38) * smooth(t/.002) * smooth((duration-t)/.053))
    return out


def call(key):
    if key in ('body_fall', 'strain'):
        return master(key, foley(key))
    length, notes, force, cry, air, ice = SCORES[key]
    rng = Random('jixue/' + key)
    sustained = key in ('aloft', 'aloft_far', 'challenge', 'tempest', 'death', 'unbind')
    gathering = key in ('inhale', 'tempest')
    distant = key.startswith('aloft')
    attack = .32 if distant else .18 if gathering else .046 if sustained else .006
    fall = .06 if gathering else length * (.48 if sustained else .74)
    voiced = [Resonator() for _ in range(5)]
    p = p2 = upper = rumble = flutter = slow = fast = breath = 0.
    # A second, independently vibrating pair of folds breaks up the even harmonics.
    snarl, throat, hiss, edge = (Resonator() for _ in range(4))
    uneven = growl = grit = squeal = wind_lag = song = 0.
    exposed = key == 'exposed'
    singing = distant or exposed or key in ('tempest', 'death', 'unbind')
    j = 0
    signal = []
    for i in range(round(RATE * length)):
        t = i / RATE
        while j + 2 < len(notes) and t > notes[j + 1][0]:
            j += 1
        t0, lo = notes[j]
        t1, hi = notes[j + 1]
        freq = lo + (hi - lo) * smooth((t - t0) / (t1 - t0))
        opening = smooth((freq - 42) / 65)
        if i % 64 == 0:
            snarl.tune(695 + 310*opening + 112*sin(t*16), 340)
            throat.tune(246 + 81*opening + 41*sin(t*29), 155)
            hiss.tune(2690 - 1380*opening + 400*sin(8*t), 1120)
            edge.tune(1480 + 710*opening, 615)
            for tube, hz, width in zip(voiced,
                    (151 + 91*opening, 346 + 214*opening, 720 + 408*opening,
                     1480 + 540*opening, 3180 - 620*opening), (92, 144, 215, 392, 620)):
                tube.tune(hz, width)
        noise = rng.uniform(-1, 1)
        slow += .0021 * (noise - slow)
        fast += .082 * (noise - fast)
        breath += .021 * (noise - breath)
        flutter += (21 + 12*opening + 6*sin(17*t) + 32*slow) * tau/RATE
        wind_lag += .007*(noise-wind_lag)
        growl += tau/RATE * (30 + 11*sin(t*19 + sin(t*36)) + 74*wind_lag + 7*sin(p2*.20))
        uneven += .0013 * (rng.uniform(-1,1) - uneven)
        grit += tau/RATE * (107 + 73*opening + 11*sin(t*31) + 230*wind_lag + 440*uneven)
        squeal += tau/RATE * (192 + 240*opening + 34*sin(t*6.1) + 46*sin(t*13) + 940*uneven)
        wobble = .024*sin(31*t + 1.8*sin(7*t)) + .014*sin(47*t + .4)
        p += tau/RATE * freq * (1 + wobble + force*(1.4*slow + .21*fast))
        p2 += tau/RATE * freq * (.486 + .04*sin(12*t) + .82*slow)
        upper += tau/RATE * (freq*(3.48 + .66*opening + .18*sin(t*5)) + 47) * (1 + wobble + .57*slow)
        rumble += tau/RATE * (41 + .17*freq + 8*slow)
        # Uneven closure of the main and lower folds, coupled to turbulent air.
        rasp = sin(p + .64*sin(p2) + .24*sin(flutter)) + .52*sin(2*p + .65*sin(p)) + .28*sin(3*p)
        pulses = tanh(2.1*rasp + 1.15*sin(p2))
        rasp = .58*pulses + .42*rasp
        rough = .64 + .23*sin(flutter + .6*sin(p2)) + .13*sin(p2)
        wind = air * (.42 + .58*rough) * (noise + 2*fast + 4*breath)
        strain = (1 - force*.3) * (.31 + .69*opening) * (1 + .35*sin(flutter*.52))
        top = upper + .44*sin(p) + .38*sin(2*p2) + .1*sin(flutter)
        whistle = cry * strain * (sin(top) + .31*sin(2*top) + .13*sin(3*top))
        source = force*rough*rasp + .22*whistle + wind*(.49 + .35*force)
        chest = voiced[0].ring(source) + .73*voiced[1].ring(source)
        mouth = voiced[2].ring(source) + .56*voiced[3].ring(source) + .23*voiced[4].ring(source)
        body = (.29*rasp*force + .28*sin(p2)*force + .15*sin(rumble)) * (.74 + .26*rough)
        beat = .5 + .5*sin(growl + .91*sin(grit*.28))
        snort = .18 + .82*beat*beat
        shred = tanh(2.35*sin(grit + 2.85*sin(growl*.58) + 2.3*fast) + sin(p2))
        horn = tanh(1.85*sin(squeal + .83*sin(grit) + .8*fast + .64*sin(p2)))
        bark = snort * (shred + (1.15 + air)*noise)
        rasping = throat.ring(bark) + .93*snarl.ring(bark + .5*horn)
        upper_air = hiss.ring(noise*(.8 + .42*snort))
        hiss_power = (1.10 - .49*opening) * (1 if not distant else .53)
        whistle_edge = edge.ring(horn*(.72 + .65*beat) + .8*noise)
        wave = (.21*body + .69*chest + .76*mouth + .19*whistle + .042*wind)
        wave += (.38 + .55*force) * rasping + air*hiss_power*.57*upper_air
        wave += cry * (.15 + .67*opening) * (.26*horn + .49*whistle_edge)
        wave += .16*sin(rumble + .63*sin(growl)) * (.35 + snort)
        wave *= .8 + .17*sin(growl*.47 + .9*sin(15*t)) + 1.33*uneven
        if singing:
            # A clearer upper register rides over the gravel, with an independent falling tail.
            high = 1.82 if exposed else 1.11 if key == 'aloft_far' else 1.
            pitch = (103 + freq*2.96 + 56*sin(pi*t/length)) * high
            song += tau/RATE * pitch * (1 + .016*sin(29*t + sin(5*t)) + .18*slow)
            tone = song + .19*sin(p2) + .13*sin(2*p) + .18*fast
            hymn = sin(tone) + .38*sin(2*tone+.12*sin(grit)) + .16*sin(3*tone)
            sustain = .56 + .34*opening + .10*sin(t*9 + .25*sin(t*13))
            blend = .71 if exposed else .57 if distant else .35 if key == 'tempest' else .32
            wave = (1-blend)*wave + blend*(.61*hymn*sustain + .16*upper_air)
        env = smooth(t/attack)*smooth((length-t)/fall)
        if gathering:
            env *= .15 + .85*smooth(t/length)
        if key == 'shatter':
            env *= 1 - .64*smooth((t-.32)/.088)
        if key == 'death':
            env *= 1 - .70*smooth((t-1.38)/.91)
        if key in ('slam','fang','return'):
            wave += .95*exp(-t*8)*sin(tau*(43*t + 1.3*(1-exp(-t*45))))
        signal.append(env * tanh(wave*1.24))
    # Small irregular ice splinters, each one with a different inharmonic decay.
    for start in ice:
        base = rng.uniform(1390, 3390)
        weight = rng.uniform(.025, .064) * (3.1 if key in ('shatter', 'exposed') else 1)
        for ratio, gain, decay in ((1.,1.,28.), (1.536,.46,38.), (2.64,.28,54.)):
            hz = base*ratio
            begin = int(start*RATE)
            for n in range(min(len(signal)-begin, int(RATE*5/decay))):
                t = n/RATE
                signal[begin+n] += weight*gain*min(1,t*1250)*exp(-t*decay)*sin(tau*hz*t)
    # Short, diffuse reflections leave room for the game's positional attenuation.
    out = signal[:]
    for delay, gain in ((.029,.15),(.061,.12),(.107,.109),(.183,.083),(.279,.063)):
        pos = int(delay*RATE)
        if not sustained and delay > .108:
            continue
        for i in range(pos, len(out)):
            out[i] += signal[i-pos]*gain
    if key == 'unbind':
        crack = foley(key)
        out = [v * .49 * smooth((i/RATE - .025)/.19) + (crack[i] if i < len(crack) else 0.)
               for i, v in enumerate(out)]
    return master(key, out)


def master(key, out):
    distant = key.startswith('aloft')
    peak = max(map(abs, out))
    rms = sqrt(sum(v*v for v in out)/len(out))
    target = .128 if distant else .157 if key.startswith('hurt') else .185 if key in ('challenge','slam') else .168
    scale = min(.86/peak, target/rms)
    return array('h', (int(32767*scale*v*smooth((len(out)-i)/(RATE*.043))) for i,v in enumerate(out)))


def export(ending_only=False):
    DEST.mkdir(parents=True, exist_ok=True)
    for key in ENDING if ending_only else (*SCORES, 'body_fall', 'strain'):
        pcm = call(key)
        subprocess.run(['ffmpeg','-loglevel','error','-y','-f','s16le','-ar',str(RATE),'-ac','1',
                        '-i','pipe:0','-c:a','libvorbis','-q:a','3',str(DEST/(key+'.ogg'))],
                       input=pcm.tobytes(), check=True)
    bank = {'entity.white_dragon.'+event: {
            'subtitle':'subtitles.jixue.dragon.'+event,
            'sounds':[{'name':'jixue:dragon/'+key,'attenuation_distance':48 if event in ('aloft','challenge','death','tempest') else 16 if event == 'strain' else 32}
                      for key in variants]} for event,variants in EVENTS.items()}
    # Only refresh the legacy voice entries. Music, combat effects and distant calls are independent.
    manifest = ASSETS/'sounds.json'
    events = json.loads(manifest.read_text(encoding='utf8')) if manifest.exists() else {}
    events.update(bank)
    manifest.write_text(json.dumps(events,indent=2)+'\n', encoding='utf8')


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument('--ending-only', action='store_true')
    export(parser.parse_args().ending_only)
