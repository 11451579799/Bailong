"""Run paired survival fights with the NeoForge studio client, outside the launcher instance."""
import argparse
import hashlib
import itertools
import json
from pathlib import Path
import shutil
import sys
import time
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from tools.dev import ROOT, gradle
from tools.preview_runtime import mod_jar, run_client
from tools.balance_report import PROBES, read_case, report

STYLES = ('orbit', 'orbitcall', 'melee', 'guard', 'bow', 'ride', 'pylon', 'mixed', 'ridefirst')
PROFILES = ('regular', 'practiced', 'slow')
OUT = ROOT / 'build/balance'


def prior_results(folder, jars):
    """Resume only a matching local build. Never modify or load saves from a previous run."""
    if folder.resolve().parent != OUT.resolve():
        raise ValueError('Expected a batch directory under build/balance')
    meta = json.loads((folder / 'manifest.json').read_text(encoding='utf8'))
    if jars != meta['jars']:
        raise ValueError('Cannot resume with different test or gameplay JARs')
    reused = {}
    for name in meta['cases']:
        try:
            reused[name] = read_case(folder, meta, name)['batch']
        except (FileNotFoundError, ValueError, TypeError, KeyError) as error:
            print(f'Retry {name} ({error})')
    return meta['cases'], meta['seconds'], reused


def run(args):
    if not args.built and gradle('balanceRuntime', '--offline'):
        return 1
    sources = (mod_jar(), ROOT / 'build/studio/studio.jar')
    jars = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in sources}
    reused = {}
    if args.resume:
        cases, args.seconds, reused = prior_results(args.resume, jars)
        args.fast = json.loads((args.resume / 'manifest.json').read_bytes()).get('fast', False)
        print(f'Reusing {len(reused)} verified fights.')
        if len(reused) == len(cases):
            report([args.resume])
            return 0
    else:
        cases = [f'{style}-{profile}-{seed}' for profile, seed, style in
                 itertools.product(args.profiles, args.seeds, args.styles)]
    remaining = [name for name in cases if name not in reused]
    if args.fast or any(name.split('-')[0] in PROBES for name in remaining):
        with ZipFile(sources[1]) as jar:
            if 'jixue-studio.mixins.json' not in jar.namelist():
                raise ValueError('Rebuild balanceRuntime before using --fast or the additional strategies')
    game = OUT / (time.strftime('%Y%m%d-%H%M%S') + '-' + str(time.time_ns() % 1000000))
    fixture = game / 'fixture'
    fixture.mkdir(parents=True)
    for src, name in zip(sources, ('jixue.jar', 'studio.jar')):
        shutil.copyfile(src, fixture / name)
        if hashlib.sha256((fixture / name).read_bytes()).hexdigest() != jars[src.name]:
            raise ValueError(f'Build changed during staging: {src.name}')
    manifest = dict(cases=cases, seconds=args.seconds, jars=jars, reused=reused, fast=args.fast)
    (game / 'manifest.json').write_text(json.dumps(manifest, indent=2), encoding='utf8')
    (game / 'cases.txt').write_text('\n'.join(remaining), encoding='utf8')
    (game / 'options.txt').write_text(f'''version:5136
maxFps:{260 if args.fast else 120}
graphicsPreset:"custom"
guiScale:2
pauseOnLostFocus:false
renderDistance:5
simulationDistance:5
tutorialStep:none
onboardAccessibility:false
startedCleanly:true
enableVsync:false
inactivityFpsLimit:"minimized"
soundCategory_master:0.0
''', encoding='utf8')
    jvm = ['-XX:ActiveProcessorCount=6', f'-Djixue.balance.fast={str(args.fast).lower()}',
           f'-Djixue.balance.seconds={args.seconds}']
    print(f'{len(remaining)} fights in {game}', flush=True)
    log = game / 'balance.log'
    result = run_client(game, jvm, log, 300 + len(remaining) * (120 + args.seconds * 3))
    messages = log.read_text(encoding='utf8', errors='replace')
    for line in messages.splitlines():
        if 'JIXUE_BALANCE' in line:
            print(line)
    if result.returncode or 'JIXUE_BALANCE_PASS' not in messages:
        print(f'Client exit {result.returncode}, see {log}', file=sys.stderr)
        print('\n'.join(messages.splitlines()[-18:]), file=sys.stderr)
        return 1
    report([game])
    return 0


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--styles', nargs='+', choices=STYLES + PROBES, default=STYLES)
    parser.add_argument('--profiles', nargs='+', choices=PROFILES, default=['regular'])
    parser.add_argument('--seeds', nargs='+', type=int, default=[41])
    parser.add_argument('--seconds', type=int, default=600, help='Combat budget in game seconds')
    parser.add_argument('--resume', type=Path, help='Continue an interrupted batch under build/balance')
    parser.add_argument('--built', action='store_true', help='Reuse the last balanceRuntime build')
    parser.add_argument('--fast', action='store_true', help='Run synchronized ticks using the server sprint clock')
    args = parser.parse_args()
    if args.resume and any(a.split('=')[0] in ('--styles', '--profiles', '--seeds', '--seconds', '--fast') for a in sys.argv):
        parser.error('Resume uses the previous cases, time limit and clock')
    if not 1 <= args.seconds <= 1800 or min(args.seeds) < 0 or max(args.seeds) >= 2**63:
        parser.error('Use 1..1800 seconds and nonnegative seeds')
    if any(len(set(xs)) != len(xs) for xs in (args.styles, args.profiles, args.seeds)):
        parser.error('Duplicate case')
    try:
        sys.exit(run(args))
    except (OSError, ValueError) as error:
        sys.exit(str(error))
