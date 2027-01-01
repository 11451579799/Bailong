import csv
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from tools.balance import prior_results
from tools.balance_report import collect, compare, motion, summarize


def fight(length, outcome='timeout'):
    rows = []
    for tick in range(1, length + 1):
        rows.append(dict(tick=str(tick), server=str(100 + tick), client=str(200 + tick), outcome='',
                         max='820', boss='820', hp='20', arrows='192', move='DASH', phase='1',
                         action='seek', cue='0', received='-', shots='0', apples='0', steak='0', shieldWear='0',
                         chestWear='0', headHeight='2', neckHeight='2', source='-', presses='0', abs='0',
                         taken='0', absorbed='0', blocked='0', posture='0', stagger='0', linked='0', clock='0',
                         riding='false', canMount='false', ward='false', duel='false', called='false',
                         wall='false', ground='true', neck='10', head='10', x='0', y='95', z='3'))
    rows[-1]['outcome'] = outcome
    return rows


class BalanceReportTest(unittest.TestCase):
    def test_resume_only_complete_cases_from_the_same_build(self):
        with TemporaryDirectory() as tmp, patch('tools.balance.OUT', Path(tmp)):
            old = Path(tmp, '20260101-120000-1')
            old.mkdir()
            names = ['mixed-regular-1', 'bow-regular-1']
            meta = dict(cases=names, jars={'studio.jar': 'verified'}, seconds=2)
            (old / 'manifest.json').write_text(json.dumps(meta), encoding='utf8')
            rows = fight(40)

            def write(folder, name, count):
                with (folder / (name + '.csv')).open('w', encoding='utf8', newline='') as out:
                    sink = csv.DictWriter(out, fieldnames=rows[0].keys())
                    sink.writeheader()
                    sink.writerows(rows[:count])

            write(old, names[0], 40)
            write(old, names[1], 20)
            with self.assertRaisesRegex(ValueError, 'different'):
                prior_results(old, {'studio.jar': 'changed'})
            with patch('builtins.print'):
                _, _, reused = prior_results(old, meta['jars'])
            self.assertEqual(reused, {names[0]: old.name})
            new = Path(tmp, '20260101-121010-2')
            new.mkdir()
            (new / 'manifest.json').write_text(json.dumps(dict(meta, reused=reused)), encoding='utf8')
            write(new, names[1], 40)
            self.assertEqual([r['batch'] for r in collect([new])], [old.name, new.name])
            with self.assertRaisesRegex(ValueError, 'Duplicate'):
                collect([new, new])
            (new / 'manifest.json').write_text(json.dumps(dict(meta, reused=reused, fast=True)), encoding='utf8')
            with self.assertRaisesRegex(ValueError, 'incompatible source'):
                collect([new])
            (new / 'manifest.json').write_text(json.dumps(dict(meta, cases=[names[1]], fast=True)), encoding='utf8')
            self.assertTrue(collect([new])[0]['fast'])
            with self.assertRaisesRegex(ValueError, 'clocks'):
                collect([new, old])

    def test_orbit_excludes_rides_and_leaving_the_court(self):
        rows = fight(7)
        for r, (x, z) in zip(rows, [(0, 3), (3, 0), (0, -3), (-3, 0), (0, 3), (3, 0), (0, -3)]):
            r.update(x=x, z=z)
        rows[-2]['riding'] = 'true'
        rows[-1]['y'] = '90'
        self.assertEqual(motion(rows), {'net_turns': -1, 'path_turns': 1, 'below_seconds': .05, 'return_seconds': 0})
        rows[3].update(x='3', z='0')
        self.assertEqual(motion(rows)['net_turns'], 0)
        self.assertEqual(motion(rows)['path_turns'], 1)

    def test_no_survivor_bias(self):
        rows = fight(2, 'death')
        rows[-1].update(hp='0', boss='410', arrows='0')
        result = summarize('guard-regular-1', rows, 1200)
        self.assertEqual(result['progress60'], 50)
        self.assertAlmostEqual(result['mean_progress'], 49.96, places=2)
        self.assertEqual(result['outcome'], 'death')
        self.assertEqual(result['arrows_net'], 0)

    def test_match_input_seed_and_do_not_pool_profiles(self):
        base = dict(style='mixed', profile='regular', seed=4, progress180=60, taken180=50,
                    apples180=2, steak180=5, arrows_net180=42, outcome='kill', seconds=320)
        orbit = dict(base, style='orbitcall', progress180=54, taken180=45, arrows_net180=0)
        dead = dict(orbit, style='orbit', outcome='death', seconds=170)
        missing = dict(orbit, profile='slow')
        slow = dict(base, style='ridefirst', progress180=45)
        compare([base, orbit, dead, missing, slow])
        self.assertTrue(orbit['orbit_flag'])
        self.assertFalse(dead['orbit_flag'])
        self.assertIsNone(missing['orbit_flag'])
        self.assertTrue(slow['slow_flag'])

    def test_ward_assistance_is_separate(self):
        rows = fight(304, 'kill')
        rows[1].update(ward='true', boss='114.8')
        for r in rows[2:-1]:
            r.update(ward='true', boss='114.8')
        rows[-2].update(shots='1', action='assistShot')
        rows[-1].update(duel='true', boss='0', shots='1')
        result = summarize('melee-slow-1', rows, 4800)
        self.assertTrue(result['assisted'])
        self.assertTrue(result['duel_skipped'])
        rows[-1]['clock'] = '-30'
        self.assertFalse(summarize('melee-slow-1', rows, 4800)['duel_skipped'])
        self.assertEqual(result['ward_seconds'], 15.1)
        self.assertEqual(result['progress180'], 100)
        rows[2]['shots'] = '1'
        with self.assertRaisesRegex(ValueError, 'unplanned'):
            summarize('melee-slow-1', rows, 4800)
        rows[1]['shots'] = '1'
        rows[1]['ward'] = 'false'
        with self.assertRaisesRegex(ValueError, 'unplanned'):
            summarize('melee-slow-1', rows, 4800)

    def test_breach_is_independent_of_strategy_and_masked_cue(self):
        rows = fight(10)
        rows[-2].update(ward='true', riding='true', boss='114.8')
        rows[-1].update(duel='true', cue='22', boss='114.8')
        result = summarize('mixed-regular-1', rows, 10)
        self.assertEqual((result['ward_route'], result['executions'], result['ride_damage']), ('ride', 1, 0))
        rows[-2].update(linked='2')
        self.assertEqual(summarize('mixed-regular-1', rows, 10)['ward_route'], 'unknown')
        rows[-2].update(riding='false')
        result = summarize('mixed-regular-1', rows, 10)
        self.assertEqual((result['ward_route'], result['snares']), ('wire', 1))
        rows[-2].update(linked='0', move='REBOUND', cue='16')
        self.assertEqual(summarize('mixed-regular-1', rows, 10)['ward_route'], 'reversal')
        rows[-2].update(move='ECLIPSE', cue='0')
        rows[-1].update(cut='4', shots='1')
        self.assertEqual(summarize('mixed-regular-1', rows, 10)['ward_route'], 'shot')

    def test_ward_strike_keeps_the_reserve_and_disallows_assists(self):
        rows = fight(8)
        for r in rows:
            r.update(wardBreak='-', blocking='false', awaitingPass='false')
        rows[-2].update(ward='true', boss='114.8', linked='2')
        rows[-1].update(duel='true', boss='114.8', wardBreak='STRIKE', awaitingPass='true')
        # A link expiring in the same tick must not override the server's cause.
        self.assertEqual(summarize('melee-regular-1', rows, 8)['ward_route'], 'strike')
        for field, value, reason in [('boss', '110', 'protected health'), ('awaitingPass', 'false', 'transition'),
                                     ('blocking', 'true', 'assistance'), ('shots', '1', 'bow forbidden'),
                                     ('wardBreak', 'RIDE', 'assistance'), ('wardBreak', '-', 'Unrecognized')]:
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, reason):
                summarize('melee-regular-1', rows[:-1] + [rows[-1] | {field: value}], 8)

    def test_director_is_observed_only_in_instrumented_cases(self):
        rows = fight(20)
        self.assertIsNone(summarize('mixed-regular-1', rows, 20)['intercepts'])
        with self.assertRaisesRegex(ValueError, 'missing probe'):
            summarize('orbitbait-regular-1', rows, 20)
        for i, row in enumerate(rows):
            row.update(phase='1' if i < 5 else '2', step='OPEN' if i < 8 else 'INTERCEPT',
                       passive='true' if i < 12 else 'false', lesson='false', opening='NONE')
        rows[14]['move'] = '-'
        result = summarize('phaseorbit-regular-1', rows, 20)
        self.assertEqual((result['passive_seconds'], result['passive_after_p1'], result['intercepts']), (.6, .35, 2))

    def test_strict_ward_controls_never_use_a_bow(self):
        rows = fight(330)
        for row in rows:
            row.update(step='OPEN', passive='false', lesson='false', opening='NONE')
        for row in rows[2:]:
            row.update(ward='true', boss='114.8')
        for style in ('guardbolt', 'guardwire', 'guardclimb'):
            rows[-1].update(shots='0')
            self.assertFalse(summarize(style + '-regular-1', rows, 330)['assisted'])
            rows[-1].update(shots='1')
            with self.assertRaisesRegex(ValueError, 'bow forbidden'):
                summarize(style + '-regular-1', rows, 330)

    def test_far_break_uses_the_original_position_and_excludes_air_and_riders(self):
        rows = fight(36)
        self.assertIsNone(summarize('mixed-regular-1', rows, 36)['far_breaks'])
        for r in rows:
            r.update(dx='12', dz='3', posture='2', stagger='68')
        rows[0]['head'] = '1'  # Head passes during the glide.
        for r in rows[3:16]:
            r.update(x='11', dx='3', dz='7', stagger='67', head='2', ground='false')
        rows[15]['ground'] = 'true'
        rows[16]['posture'] = '0'
        rows[19].update(riding='true', stagger='67', head='2')
        rows[20].update(stagger='66', head='1')  # Already mounted during this break.
        rows[21]['posture'] = '0'
        rows[22]['dx'] = '11.99'
        result = summarize('mixed-regular-1', rows, 36)
        self.assertEqual((result['far_breaks'], result['far_ground']), (2, 1))
        self.assertEqual((result['far_samples'], result['far_distance']), (1, 5))
        self.assertIsNone(result['head180_ticks'])
        rows[15]['ground'] = 'false'
        self.assertEqual(summarize('mixed-regular-1', rows, 36)['far_ground'], 0)

    def test_a_window_is_not_a_mount(self):
        rows = fight(10)
        rows[1].update(canMount='true', neck='8', posture='1')
        rows[3].update(canMount='true', neck='2', posture='1', action='mount')
        rows[4].update(riding='true', ground='false', action='climb', posture='1')
        rows[5].update(ground='false', cue='19', boss='795')
        for row in rows[6:]:
            row.update(boss='795', ground='true')
        result = summarize('ride-regular-4', rows, 10)
        self.assertEqual([result[k] for k in ['board', 'within', 'mounts', 'executions']], [2, 1, 1, 1])
        self.assertEqual((result['used'], result['openings'], result['ride_damage']), (1, 2, 25))

    def test_reject_broken_traces(self):
        for key, value in [('client', '203'), ('server', '105'), ('outcome', 'death')]:
            rows = fight(30)
            rows[1][key] = value
            with self.assertRaises(ValueError):
                summarize('orbit-regular-1', rows, 30)
        with self.assertRaisesRegex(ValueError, 'length'):
            summarize('orbit-regular-1', fight(3), 100)
        with self.assertRaisesRegex(ValueError, 'outcome'):
            summarize('orbit-regular-1', fight(4, ''), 4)

    def test_distinguish_reach_from_height_and_terminal_pose(self):
        rows = fight(6, 'kill')
        rows[1].update(posture='1', headHeight='6', neckHeight='7', canMount='true')
        rows[3].update(posture='1', head='1.3')
        rows[-1].update(boss='0', posture='2')
        result = summarize('guard-regular-1', rows, 60)
        self.assertEqual((result['major'], result['major_high'], result['major_near']), (1, 1, 0))
        self.assertEqual((result['minor'], result['minor_high'], result['minor_near']), (1, 0, 1))
        self.assertEqual(result['openings'], 2)
        self.assertEqual(result['p1_damage'], 820)
