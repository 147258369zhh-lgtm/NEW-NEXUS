"""Offline tests only. No ADB calls, real user data or benchmark results."""
import copy
import os
import sqlite3
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import nexo_interaction as n


def trial(utc='a', rise=2, version=1):
    m = dict(kind='thermal', schema=1, serial='fixture', os='os', version=version, package=n.PKG,
             scenario='long-chat', protocol='test', conditions={'brightness': 'fixed'}, utc=utc, ambient_start_c=23, ambient_end_c=23,
             operator_confirmed=True)
    m['samples'] = [dict(battery_c=30 + rise*i/10, level_pct=80, elapsed_s=i*60+.1, poll_s=.2,
                         unplugged=True, conditions=m['conditions']) for i in range(11)]
    return m


class ThermalTests(unittest.TestCase):
    def test_battery_source_and_units(self):
        text = 'AC powered: false\nUSB powered: false\nWireless powered: false\nstatus: 3\nscale: 100\nlevel: 68\ntemperature: 326'
        self.assertEqual(n.battery(text), dict(battery_c=32.6, level_pct=68, unplugged=True))
        for powered in (text.replace('USB powered: false', 'USB powered: true'), text.replace('status: 3', 'status: 2'), text+'\nDock powered: true'):
            self.assertFalse(n.battery(powered)['unplugged'])
        for invalid in (text.replace('temperature:', 'voltage:'), text.replace('326','0'), 'UPDATES STOPPED\n'+text):
            with self.assertRaises(ValueError):
                n.battery(invalid)

    def test_compare_paired_delta_not_absolute_temperature(self):
        a = [trial(str(i),3,1) for i in range(3)]
        b = [trial(str(i+3),1,2) for i in range(3)]
        for row in b[0]['samples']:
            row['battery_c'] += 0.5
        self.assertEqual(n.compare(a,b)['median_change_in_rise_c'], -2)
        self.assertIsNone(n.compare(a[:1],b[:1])['median_change_in_rise_c'])

    def test_reject_missing_mismatched_and_duplicate_trials(self):
        a,b = trial(),trial('b')
        for key, value in [('utc','a'),('scenario','meeting-return'),('protocol','other'),('operator_confirmed',False),('serial','other'),('ambient_start_c',26),('samples', b['samples'][:-1])]:
            with self.subTest(key=key), self.assertRaises(ValueError):
                n.compare([a],[dict(b, **{key:value})])
        for index, key, value in [(0,'battery_c',32), (0,'level_pct',60), (4,'unplugged',False), (5,'conditions',{}), (10,'elapsed_s',500), (7,'poll_s',5)]:
            bad = copy.deepcopy(b)
            bad['samples'][index][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                n.compare([a],[bad])


class TraceTests(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(':memory:')
        self.addCleanup(self.db.close)
        self.db.row_factory = sqlite3.Row
        self.db.executescript('''
        CREATE TABLE process(upid, name);
        CREATE TABLE stats(severity, value);
        CREATE TABLE actual_frame_timeline_slice(upid, surface_frame_token, display_frame_token, ts, dur, present_type, jank_type);
        CREATE TABLE android_input_events(upid, process_name, input_event_id, frame_id, read_time, event_action, is_speculative_frame);
        INSERT INTO process VALUES(1,'io.github.zhh_lgtm.nexo'), (2,'/system/bin/surfaceflinger'), (3,'IME');
        INSERT INTO actual_frame_timeline_slice VALUES
          (1,10,90,100,20,'On-time Present','None'), (1,10,90,101,19,'On-time Present','None'),
          (2,NULL,90,120,5,'Late Present','None'), (3,11,91,100,2,'Early Present','None'),
          (1,12,92,120,3,'Dropped Frame','App Deadline Missed'), (1,13,92,120,-1,'Unspecified Present','None');
        INSERT INTO android_input_events VALUES
          (1,'io.github.zhh_lgtm.nexo','ok',10,95,'UP',0), (1,'io.github.zhh_lgtm.nexo','guess',10,95,'UP',1),
          (1,'io.github.zhh_lgtm.nexo','drop',12,95,'UP',0), (1,'io.github.zhh_lgtm.nexo','reverse',10,126,'UP',0),
          (1,'io.github.zhh_lgtm.nexo','no-id-match',14,96,'UP',0), (3,'IME','foreign',10,95,'UP',0);
        ''')

    def rows(self, name):
        q = (n.HERE / ('nexo-interaction-' + name + '.sql')).read_text().replace('INCLUDE PERFETTO MODULE android.input;', '')
        return [dict(row) for row in self.db.execute(q)]

    def test_token_counts_exclude_foreign_and_incomplete(self):
        self.db.execute("INSERT INTO stats VALUES ('data_loss', 30)")
        self.assertEqual(self.rows('frames'), [dict(p95_surface_ns=None,frame_tokens=3,complete_tokens=2,tokens_with_drop=1,tokens_with_app_deadline_miss=1,loss_counters=1)])

    def test_surface_percentile_counts_only_complete_non_dropped_tokens(self):
        self.db.executemany('INSERT INTO actual_frame_timeline_slice VALUES(1,?,90,100,?,\'On-time Present\',\'None\')',
                            [(20+i, i) for i in range(1,30)])
        frames, = self.rows('frames')
        self.assertEqual(frames['frame_tokens'], 32)
        self.assertEqual(frames['p95_surface_ns'], 28)

    def test_input_uses_sf_end_not_surface_end_or_next_frame(self):
        rows = self.rows('input')
        self.assertEqual(len(rows), 5)
        self.assertEqual([(r['input_event_id'],r['input_to_present_ns']) for r in rows if r['input_to_present_ns'] is not None], [('ok',30)])
        self.assertEqual(n.summarize_inputs(rows)['matched_inputs'], 1)

    def test_ambiguous_associations_rejected(self):
        for cmd in ("INSERT INTO android_input_events SELECT * FROM android_input_events WHERE input_event_id='ok'",
                    "INSERT INTO actual_frame_timeline_slice VALUES(1,10,91,101,20,'On-time Present','None')",
                    "INSERT INTO actual_frame_timeline_slice VALUES(2,NULL,90,120,6,'Late Present','None')"):
            with self.subTest(cmd=cmd):
                self.db.execute(cmd)
                self.assertEqual(n.summarize_inputs(self.rows('input'))['matched_inputs'],0)
                self.db.rollback()

    def test_insufficient_inputs_and_percentiles(self):
        rows = [dict(input_to_present_ns='[NULL]', input_event_id='x')] + [dict(input_to_present_ns=i*1000000,input_event_id=str(i)) for i in range(1,21)]
        self.assertIsNone(n.summarize_inputs(rows[:5])['median_ms'])
        self.assertIsNone(n.summarize_inputs(rows[:20])['p95_ms'])
        self.assertEqual(n.summarize_inputs(rows)['p95_ms'],19)
        self.assertEqual(n.summarize_inputs(rows)['median_ms'],10.5)

    def test_loss_cold_and_unconfirmed_gates(self):
        with tempfile.TemporaryDirectory() as tmp:
            args = SimpleNamespace(dir=Path(tmp), tp='unused')
            for scenario, confirmed, loss in [('long-chat',True,1),('cold-typing',True,0),('long-chat',False,0)]:
                n.save(args.dir/'run.json',dict(kind='record',scenario=scenario,operator_confirmed=confirmed))
                with patch.object(n,'query',side_effect=[[dict(loss_counters=loss,complete_tokens=100)],[]]) as q:
                    if not confirmed:
                        with self.assertRaises(ValueError):
                            n.analyze(args)
                        q.assert_not_called()
                    else:
                        r = n.analyze(args)
                        self.assertIn(r['status'],('trace_data_loss','cold_start_not_verified'))
                        self.assertNotIn('input_proxy',r)
                        self.assertIsNone(r['content_feedback_ms'])

    def test_independent_video_sampling_bounds(self):
        self.assertEqual(n.video_window(200,10,15)['sampling_bounds_ms'],[20,30])
        self.assertEqual(n.video_window(200,10,10)['sampling_bounds_ms'],[0,5])
        for args in [(0,1,2),(240,5,4),(240,0,5),(float('nan'),1,2)]:
            with self.assertRaises(ValueError):
                n.video_window(*args)

    @unittest.skipUnless(os.environ.get('NEXO_TEST_TP'), 'set NEXO_TEST_TP for real PerfettoSQL schema test')
    def test_real_processor_missing_frame_timeline(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            n.save(p/'run.json',dict(scenario='long-chat',kind='record',operator_confirmed=True))
            # Synthetic Chrome trace with one unrelated event; not a device sample.
            n.save(p/'interaction.pftrace',dict(traceEvents=[dict(ph='X',pid=1,tid=1,name='fixture',ts=10,dur=1)]))
            r = n.analyze(SimpleNamespace(dir=p,tp=os.environ['NEXO_TEST_TP']))
            self.assertEqual(r['status'],'insufficient_frames')
            self.assertEqual(r['input_proxy']['status'],'insufficient_inputs')
            self.assertIsNone(r['content_feedback_ms'])


if __name__ == '__main__':
    unittest.main()
