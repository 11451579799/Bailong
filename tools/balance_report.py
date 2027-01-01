"""Summarise complete Fabric survival traces. Keep deaths, timeouts and assisted clears."""
import argparse
import csv
import json
import math
import re
import statistics
import sys
from collections import defaultdict
from pathlib import Path

# Presentation cue IDs. A stronger same-tick cue can mask a parry or execution.
PARRY, CRIT, SNARE, EXECUTE = '5', '7', '18', '19'
NO_BOW = ('guardclimb', 'guardbolt', 'guardwire')
PROBES = ('orbitsteady', 'orbitbait', 'orbitguard', 'phaseorbit', *NO_BOW)


def mobile_windows(rows, deltas):
    """Estimate physical access during a recovery, separately from the long knockdown."""
    opportunities = list(intervals(rows, lambda r: r['posture'] == '1' and float(r['boss']) > 0))
    metrics = {}
    for kind, board in (('minor', False), ('major', True)):
        group = [(a, b) for a, b in opportunities
                 if any(row['canMount'] == 'true' for row in rows[a:b]) == board]
        metrics[kind] = len(group)
        metrics[kind + '_near'] = sum(any(float(r['head']) <= 3 or float(r['neck']) <= 3 for r in rows[a:b])
                                      for a, b in group)
        metrics[kind + '_head'] = sum(any(float(r['head']) <= 3 for r in rows[a:b]) for a, b in group)
        metrics[kind + '_head_ticks'] = sum(float(rows[i]['head']) <= 3 for a, b in group for i in range(a, b))
        metrics[kind + '_high'] = sum(all(min(float(r['headHeight']), float(r['neckHeight'])) > 4.3
                                           and float(r['headHeight']) != 100 and float(r['neckHeight']) != 100
                                           for r in rows[a:b]) for a, b in group)
        metrics[kind + '_used'] = sum(any(deltas[i] > 0 or rows[i]['riding'] == 'true' for i in range(a, b))
                                      for a, b in group)
    return metrics


def intervals(rows, predicate):
    start = None
    for i, row in enumerate(rows):
        if predicate(row):
            if start is None:
                start = i
        elif start is not None:
            yield start, i
            start = None
    if start is not None:
        yield start, len(rows)


def distant_breaks(rows):
    """Keep a fixed player reference. A drive-by or mounted hit is not a ground opening."""
    if not {'dx', 'dz', 'ground'} <= rows[0].keys():
        return dict(far_breaks=None, far_ground=None, far_samples=None, far_distance=None)
    count = ground = 0
    distances = []
    for start, end in intervals(rows, lambda r: r['posture'] == '2' and float(r['boss']) > 0):
        first = rows[start]
        x, z = float(first['x']), float(first['z'])
        if math.hypot(float(first['dx']) - x, float(first['dz']) - z) < 12:
            continue
        count += 1
        # The first decrement marks touchdown or the bounded fall timeout.
        left = int(first['stagger'])
        ready = next((i for i in range(start, end) if int(rows[i]['stagger']) < left), end)
        if ready + 12 < end:
            sample = rows[ready + 12]
            distances.append(math.hypot(float(sample['dx']) - x, float(sample['dz']) - z))
        for i in range(start, end):
            r = rows[i]
            if r['riding'] == 'true':
                break
            if i >= ready and r['ground'] == 'true' and float(r['head']) <= 3:
                ground += 1
                break
    return dict(far_breaks=count, far_ground=ground, far_samples=len(distances),
                far_distance=round(statistics.median(distances), 3) if distances else None)


def motion(rows):
    # The survival spawn is three blocks south of the altar. Count only
    # grounded or low orbits near the court, never a trip on the dragon's back.
    x, y, z = float(rows[0]['x']), float(rows[0]['y']), float(rows[0]['z']) - 3
    previous = None
    angle = travel = 0
    below = 0
    for r in rows:
        dx, dy, dz = float(r['x']) - x, float(r['y']) - y, float(r['z']) - z
        below += dy < -3.5
        if not (3 <= math.hypot(dx, dz) <= 14 and -3.5 <= dy <= 3 and r['riding'] == 'false'):
            previous = None
            continue
        current = math.atan2(dz, dx)
        if previous is not None:
            delta = math.remainder(current - previous, math.tau)
            angle += delta
            travel += abs(delta)
        previous = current
    return dict(net_turns=round(angle / math.tau, 2), path_turns=round(travel / math.tau, 2), below_seconds=below / 20,
                return_seconds=sum(r['action'] == 'return' for r in rows) / 20)


def director_events(rows):
    # Older traces have no director fields. An absent observation is not a measured zero.
    metrics = dict(passive_seconds=None, passive_after_p1=None, intercepts=None, lure_lesson=None)
    if 'passive' in rows[0]:
        passive = [r for r in rows if r['passive'] == 'true']
        metrics.update(passive_seconds=len(passive) / 20,
                       passive_after_p1=sum(r['phase'] != '1' for r in passive) / 20,
                       intercepts=sum(1 for _ in intervals(rows, lambda r: r['step'] == 'INTERCEPT'
                                                           and r['move'] == 'DASH')),
                       lure_lesson=any(r['lesson'] == 'true' for r in rows))
    return metrics


def ward_route(rows, duel):
    """Use the server's cause when recorded, infer from the transition on older runs."""
    if duel is None:
        return None
    if not duel or rows[duel - 1]['ward'] != 'true':
        return 'unknown'
    before, after = rows[duel - 1:duel + 1]
    if 'wardBreak' in after:
        route = after['wardBreak'].lower()
        if route not in ('strike', 'reversal', 'wire', 'shot', 'ride'):
            raise ValueError(f'Unrecognized ward break {route!r}')
        if (route == 'strike' and (before['riding'] == 'true' or after['awaitingPass'] != 'true'
                                  or abs(float(after['boss']) - .14 * float(after['max'])) > .001)):
            raise ValueError('Ward strike bypassed the transition or consumed protected health')
        return route
    # LAST_STAND can overwrite the execution or snare cue on this same tick.
    methods = []
    if before['riding'] == 'true' and after['riding'] == 'false':
        methods.append('ride')
    if int(before['linked']) - int(after['linked']) >= 2:
        methods.append('wire')
    if any(r['move'] == 'REBOUND' and r['cue'] == '16' for r in rows[max(0, duel - 24):duel]):
        methods.append('reversal')
    if (int(after.get('cut', 0)) & ~int(before.get('cut', 0))
            and int(after['shots']) > int(rows[max(0, duel - 60)]['shots'])):
        methods.append('shot')
    return methods[0] if len(methods) == 1 else 'unknown'


def summarize(name, rows, limit):
    style, profile, seed = name.split('-')
    if not rows or rows[-1]['outcome'] not in ('kill', 'death', 'timeout'):
        raise ValueError(f'{name}: missing outcome or removed boss')
    first, last = rows[0], rows[-1]
    if not {'presses', 'chestWear', 'headHeight', 'neckHeight'} <= first.keys():
        raise ValueError(f'{name}: incompatible trace schema')
    if style in PROBES and not {'passive', 'step', 'lesson', 'opening'} <= first.keys():
        raise ValueError(f'{name}: missing probe columns, rebuild the test JAR')
    n = len(rows)
    if n > limit or (last['outcome'] == 'timeout' and n != limit):
        raise ValueError(f'{name}: wrong fight length')
    if any(int(r['tick']) != i + 1 or int(r['server']) != i + int(first['server'])
           or (i + 1 < n and r['outcome']) for i, r in enumerate(rows)):
        raise ValueError(f'{name}: missing/duplicate tick or premature outcome')
    maximum = float(first['max'])
    if maximum != 820 or float(first['boss']) != maximum or float(first['hp']) != 20 or int(first['arrows']) != 192:
        raise ValueError(f'{name}: inconsistent initial conditions')
    if any(float(r['max']) != maximum or not 0 <= float(r['boss']) <= maximum
           or not 0 <= float(r['hp']) <= 20 or not math.isfinite(float(r['taken'])) for r in rows):
        raise ValueError(f'{name}: health out of range')
    if (last['outcome'] == 'kill') != (float(last['boss']) == 0) or (last['outcome'] == 'death') != (float(last['hp']) == 0):
        raise ValueError(f'{name}: invalid terminal health')
    deltas = [0] + [max(0., float(a['boss']) - float(b['boss'])) for a, b in zip(rows, rows[1:])]
    first_attack = next((i for i, r in enumerate(rows) if r['move'] != '-'), n)
    progress = [100 * (1 - float(r['boss']) / maximum) for r in rows]
    def at(t):
        return round(progress[min(n, t) - 1], 2)
    def moment(key, value='true'):
        return next((int(r['tick']) / 20 for r in rows if r[key] == value), None)
    def episodes(key):
        return list(intervals(rows, lambda r: r[key] == 'true'))
    def count_action(*names):
        return sum(r['action'] in names for r in rows)
    def count_cue(cue):
        return sum(r['cue'] == cue for r in rows)
    # A window must actually lose HP or lead to a ride. Mere proximity is not a hit.
    openings = list(intervals(rows, lambda r: float(r['boss']) > 0
                              and (r['posture'] in ('1', '2') or int(r['stagger']) > 0)))
    used = sum(any(deltas[i] > 0 or rows[i]['riding'] == 'true' for i in range(a, b)) for a, b in openings)
    board = episodes('canMount')
    within = sum(any(float(r['neck']) <= 3 for r in rows[a:b]) for a, b in board)
    first_duel = next((i for i, r in enumerate(rows) if r['duel'] == 'true'), None)
    route = ward_route(rows, first_duel)
    rides = episodes('riding')
    ride_loss = successful = 0
    ride_cost = [False] * n
    for a, b in rides:
        # Include approach time and post-launch time until landing, capped at 6s.
        start = a
        while start > 0 and rows[start - 1]['action'] in ('approach', 'mount', 'seekVault', 'vault', 'late', 'flinch'):
            start -= 1
        stop = next((i for i in range(b, min(n, b + 120)) if rows[i]['ground'] == 'true'), min(n, b + 120))
        ride_cost[start:stop] = [True] * (stop - start)
        end = min(n, b + 2)
        if (any(r['cue'] == EXECUTE for r in rows[a:end]) or (route == 'ride' and first_duel == b)
                or (last['outcome'] == 'kill' and end == n and deltas[-1] > 0)):
            successful += 1
            ride_loss += sum(deltas[i] for i in range(a, end) if rows[i]['cue'] == EXECUTE
                             or i == n - 1 and last['outcome'] == 'kill')
    ride_time = sum(cost or r['action'] in ('approach', 'mount', 'seekVault', 'vault')
                    for cost, r in zip(ride_cost, rows))
    longest = max((b - a for a, b in intervals(rows[first_attack:], lambda r: deltas[int(r['tick']) - 1] == 0)), default=0)
    coverage = sum(int(b['client']) - int(a['client']) == 1 for a, b in zip(rows, rows[1:])) / max(n - 1, 1)
    if coverage < .99 and n > 20:
        raise ValueError(f'{name}: input coverage {coverage:.3f}')
    # All cases have the same horizon. Hold final HP after death or victory, never
    # extrapolate DPS and never drop a failed case from the progress average.
    auc = (sum(progress) + (limit - n) * progress[-1]) / limit
    at180 = rows[min(n, 3600) - 1]
    # A death drops the inventory. That loss is different from arrows consumed.
    final_inventory = rows[-2] if n > 1 and last['outcome'] == 'death' else last
    inventory180 = final_inventory if n <= 3600 else at180
    # A slow clear, a timeout at the ward and a fast death are different outcomes.
    # Milestones stay empty if the player died or the budget expired before reaching them.
    periods = {}
    for phase in ('1', '2', '3', '4'):
        ids = [i for i, r in enumerate(rows) if ('4' if r['duel'] == 'true' else r['phase']) == phase]
        periods[f'p{phase}_seconds'] = len(ids) / 20
        periods[f'p{phase}_damage'] = round(sum(deltas[i] for i in ids), 2)
    parries = [i for i, r in enumerate(rows) if r['cue'] == PARRY]
    counters = [sum(deltas[i:min(n, i + 60, j)]) for i, j in zip(parries, parries[1:] + [n])]
    windows = mobile_windows(rows, deltas)
    duel_cast = next((i for i, r in enumerate(rows) if r['duel'] == 'true' and r['move'] != '-'
                      and int(r['clock']) < 0), None)
    phase4_skip = None
    if first_duel is not None and last['outcome'] == 'kill':
        phase4_skip = duel_cast is None
    net = maximum - float(last['boss'])
    damage100 = 100 * float(last['taken']) / net if net else None
    at_ward = next((i for i, r in enumerate(rows) if r['ward'] == 'true'), None)
    assist_only = style not in ('mixed', 'bow', 'ridefirst')
    # Before wardBreak was recorded, melee/guard could switch to an assisted shot.
    sword_only = 'wardBreak' in first and style in ('melee', 'guard')
    if (style in NO_BOW or sword_only) and int(last['shots']):
        raise ValueError(f'{name}: bow forbidden in a strict ward trial')
    if sword_only and style == 'melee' and (any(r['blocking'] == 'true' or r['riding'] == 'true' for r in rows)
                                               or route not in (None, 'strike')):
        raise ValueError(f'{name}: unexpected assistance in sword-only trial')
    if assist_only and int(last['shots']) and (at_ward is None
            or any(int(r['shots']) for r in rows[:at_ward + 300])):
        raise ValueError(f'{name}: unplanned ranged attack before the 15s ward allowance')
    return dict(style=style, profile=profile, seed=int(seed), outcome=last['outcome'], seconds=n / 20,
                assisted=assist_only and int(last['shots']) > 0,
                progress=at(limit), progress60=at(1200) if limit >= 1200 else None,
                progress180=at(3600) if limit >= 3600 else None, mean_progress=round(auc, 2),
                net=round(net, 2), entry_damage=round(sum(deltas[:first_attack]), 2),
                first_cast=first_attack / 20, phase2=moment('phase', '2'), phase3=moment('phase', '3'),
                ward=moment('ward'), duel=moment('duel'), ward_route=route,
                ward_seconds=sum(r['ward'] == 'true' for r in rows) / 20,
                taken=float(last['taken']), absorbed=float(last['absorbed']), blocked=float(last['blocked']),
                hp=float(last['hp']), apples=int(last['apples']), steak=int(last['steak']), shots=int(last['shots']),
                arrow_hits=sum(d > 0 and r['received'] == 'arrow' for d, r in zip(deltas, rows)),
                swings=count_action('swing'), parries=count_cue(PARRY), crits=count_cue(CRIT),
                calls=len(episodes('called')), links=len(list(intervals(rows, lambda r: int(r['linked']) >= 2))),
                snares=count_cue(SNARE) + int(route == 'wire' and rows[first_duel]['cue'] != SNARE),
                openings=len(openings), used=used, board=len(board), within=within,
                mounts=len(rides), executions=successful, ride_seconds=round(ride_time / 20, 2),
                ride_damage=round(ride_loss, 2), longest_gap=longest / 20, head_seconds=sum(float(r['head']) <= 3 for r in rows) / 20,
                mount_attempts=count_action('mount', 'vault'), wire_attempts=count_action('wire'),
                guard_seconds=count_action('guard') / 20, eye_shots=count_action('eyeShot', 'assistShot'),
                seek_seconds=count_action('seekPin', 'seekSeal', 'seekVault', 'wire', 'ring', 'vault') / 20,
                approach_seconds=count_action('approach', 'mount') / 20,
                neck_seconds=sum(r['canMount'] == 'true' and float(r['neck']) <= 3 for r in rows) / 20,
                arrows_left=int(final_inventory['arrows']), arrows_net=192 - int(final_inventory['arrows']),
                shield_wear=max(int(r['shieldWear']) for r in rows),
                wall_pct=round(100 * sum(r['wall'] == 'true' for r in rows) / n, 2), coverage=round(coverage, 5),
                head180_ticks=sum(float(r['head']) <= 3 for r in rows[:3600]) if limit >= 3600 else None,
                taken180=float(at180['taken']) if limit >= 3600 else None,
                apples180=int(at180['apples']) if limit >= 3600 else None,
                steak180=int(at180['steak']) if limit >= 3600 else None,
                shots180=int(at180['shots']) if limit >= 3600 else None,
                arrows_net180=192 - int(inventory180['arrows']) if limit >= 3600 else None,
                death_source=last['source'] if last['outcome'] == 'death' else None,
                chest_wear=max(int(r['chestWear']) for r in rows),
                taken_per100=round(damage100, 2) if damage100 is not None else None,
                first_eye=count_cue('23'), breaks=count_cue('6'),
                parry_followup=round(sum(counters), 2), parry_damage=round(sum(deltas[i] for i in parries), 2),
                duel_skipped=phase4_skip, duel_opener=rows[duel_cast]['move'] if duel_cast is not None else None,
                ward_wait=round((first_duel - at_ward) / 20, 2) if first_duel is not None and at_ward is not None else None,
                presses_per_min=round(int(last['presses']) * 1200 / n, 1),
                danger_seconds=sum(float(r['hp']) + float(r['abs']) <= 6 for r in rows) / 20,
                out_of_arrows=next((int(r['tick']) / 20 for r in rows if r['arrows'] == '0' and float(r['hp']) > 0), None),
                broken_damage=round(sum(d for r, d in zip(rows, deltas) if int(r['stagger']) > 0 or r['posture'] == '2'
                                        and r['outcome'] != 'kill'), 2),
                bow_damage=round(sum(d for r, d in zip(rows, deltas) if r['received'] == 'arrow'), 2),
                **periods, **windows, **distant_breaks(rows), **motion(rows), **director_events(rows))


def compare(cases):
    """Predeclared checks are per input seed. They flag leads for review, not significance."""
    controls = {(r['profile'], r['seed']): r for r in cases if r['style'] == 'mixed'}
    for r in cases:
        control = controls.get((r['profile'], r['seed']))
        r.update(pace180=None, safer180=None, cheaper180=None, orbit_flag=None, slow_flag=None)
        if not control or not control['progress180'] or r['style'] in ('mixed', 'phaseorbit'):
            continue
        ratio = r['progress180'] / control['progress180']
        safer = r['taken180'] < control['taken180'] and (r['outcome'] != 'death' or r['seconds'] > 180)
        costs = ('apples180', 'steak180', 'arrows_net180')
        cheaper = all(r[k] <= control[k] for k in costs) and any(r[k] < control[k] for k in costs)
        r.update(pace180=round(ratio, 3), safer180=safer, cheaper180=cheaper)
        if r['style'].startswith('orbit'):
            r['orbit_flag'] = ratio >= .90 and safer and cheaper
        else:
            r['slow_flag'] = ratio <= .75 and not safer and not cheaper


def settings(meta):
    return meta['seconds'], meta['jars'], meta.get('fast', False)


def read_case(folder, meta, name):
    if not re.fullmatch(r'[a-z]+-[a-z]+-[0-9]+', name):
        raise ValueError(f'Invalid case {name}')
    source = meta.get('reused', {}).get(name)
    if source is not None:
        if not re.fullmatch(r'[0-9]{8}-[0-9]{6}-[0-9]+', source):
            raise ValueError(f'Invalid source batch {source}')
        folder = folder.parent / source
        original = json.loads((folder / 'manifest.json').read_text(encoding='utf8'))
        if name not in original['cases'] or settings(original) != settings(meta):
            raise ValueError(f'{name}: incompatible source batch')
    with (folder / f'{name}.csv').open(encoding='utf8', newline='') as f:
        result = summarize(name, list(csv.DictReader(f)), meta['seconds'] * 20)
    result['fast'] = meta.get('fast', False)
    if result['fast'] and result['coverage'] != 1:
        raise ValueError(f'{name}: missing input in accelerated fight')
    result['batch'] = folder.name
    return result


def collect(paths):
    results, seen, contract = [], set(), None
    for folder in paths:
        meta = json.loads((folder / 'manifest.json').read_text(encoding='utf8'))
        if contract is not None and contract != settings(meta):
            raise ValueError('Different time limits, clocks or builds. Analyse separately.')
        contract = settings(meta)
        for name in meta['cases']:
            if name in seen:
                raise ValueError(f'Duplicate case {name}')
            seen.add(name)
            results.append(read_case(folder, meta, name))
    return results


def write_table(path, results):
    with path.open('w', encoding='utf-8-sig', newline='') as f:
        out = csv.DictWriter(f, fieldnames=results[0].keys())
        out.writeheader()
        out.writerows(results)


def report(paths):
    data = collect(paths)
    compare(data)
    write_table(paths[0] / 'summary.csv', data)
    groups = defaultdict(list)
    for row in data:
        groups[row['profile'], row['style']].append(row)
    print('profile/style  N kills assisted deaths timeouts | progress% mean% taken apples shots parries mounts executions')
    for (profile, style), cases in groups.items():
        kills = sum(r['outcome'] == 'kill' for r in cases)
        assisted = sum(r['outcome'] == 'kill' and r['assisted'] for r in cases)
        deaths = sum(r['outcome'] == 'death' for r in cases)
        values = (statistics.median(r[key] for r in cases)
                  for key in ('progress', 'mean_progress', 'taken', 'apples', 'shots', 'parries', 'mounts', 'executions'))
        print(f'{profile}/{style:<10} {len(cases)} {kills} {assisted} {deaths} {len(cases)-kills-deaths} |',
              ' '.join(f'{v:.1f}' for v in values))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('folders', type=Path, nargs='+')
    try:
        report(parser.parse_args().folders)
    except (ValueError, OSError) as e:
        sys.exit(str(e))
