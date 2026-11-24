"""Passive Nexo device sampling. Python 3.10+, standard library only."""
import argparse
import csv
import io
import json
import math
import re
import statistics
import subprocess
import sys
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
PKG = 'io.github.zhh_lgtm.nexo'
SCENARIOS = ('cold-typing', 'long-chat', 'paging-generating', 'meeting-return')
CONFIG = '''buffers { size_kb: 32768 fill_policy: RING_BUFFER }
duration_ms: 20000
write_into_file: true
flush_period_ms: 1000
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
data_sources { config { name: "linux.process_stats" process_stats_config { scan_all_processes_on_start: true } } }
data_sources { config { name: "linux.ftrace" ftrace_config {
 atrace_categories: "am" atrace_categories: "wm" atrace_categories: "view"
 atrace_categories: "gfx" atrace_categories: "input" atrace_apps: "io.github.zhh_lgtm.nexo"
} } }
'''


def run(cmd, stdin=None, timeout=60):
    return subprocess.run(cmd, input=stdin, capture_output=True, check=True,
                          encoding='utf-8', errors='replace', timeout=timeout).stdout.strip()


def save(path, obj):
    path.write_text(json.dumps(obj, ensure_ascii=False, indent=2), encoding='utf-8')


def load(path):
    return json.loads(path.read_text(encoding='utf-8'))


def field(text, key, pattern):
    m = re.search(r'^\s*' + re.escape(key) + r':\s*(' + pattern + r')\s*$', text, re.M | re.I)
    if not m:
        raise ValueError(f'missing/invalid battery field: {key}')
    return m[1].lower()


def battery(text):
    if 'updates stopped' in text.lower():
        raise ValueError('battery service is simulated/frozen')
    temp = int(field(text, 'temperature', r'-?\d+')) / 10
    level = int(field(text, 'level', r'\d+'))
    if not (0 < temp < 65 and 0 <= level <= 100) or field(text, 'scale', r'\d+') != '100':
        raise ValueError('unsupported battery reading')
    powered = [field(text, k + ' powered', 'true|false') == 'true' for k in ('AC', 'USB', 'Wireless')]
    powered += [x.lower() == 'true' for x in re.findall(r'^\s*Dock powered:\s*(true|false)\s*$', text, re.M | re.I)]
    return {'battery_c': temp, 'level_pct': level, 'unplugged': not any(powered) and field(text, 'status', r'\d+') == '3'}


def conditions(adb):
    keys = ['screen_brightness_mode', 'screen_brightness', 'peak_refresh_rate', 'min_refresh_rate']
    return {k: adb('shell', 'settings', 'get', 'system', k) for k in keys}


def device(args):
    def adb(*cmd, stdin=None):
        return run([args.adb, '-s', args.serial, *cmd], stdin)
    if adb('get-state') != 'device':
        raise ValueError('selected device is not authorized/online')
    package = adb('shell', 'dumpsys', 'package', PKG)
    if not re.search(rf'\bversionCode={args.version}\b', package) or re.search(r'\bDEBUGGABLE\b', package):
        raise ValueError('expected installed non-debuggable Nexo versionCode not found')
    meta = dict(schema=1, kind=args.command, serial=args.serial, package=PKG, version=args.version,
                scenario=args.scenario, protocol=args.protocol, conditions=conditions(adb),
                os=adb('shell', 'getprop', 'ro.build.fingerprint'), utc=datetime.now(timezone.utc).isoformat())
    if not meta['os']:
        raise ValueError('missing device fingerprint')
    return adb, meta


def assert_foreground(adb):
    activities = adb('shell', 'dumpsys', 'activity', 'activities')
    if not re.search(r'^\s*(?:topResumedActivity|mResumedActivity)\s*[:=][^\n]*\s' + re.escape(PKG) + '/', activities, re.M):
        raise ValueError('Nexo must be resumed on unlocked single-window test device')


def capture(args):
    adb, meta = device(args)
    if args.command == 'thermal' and not math.isfinite(args.ambient_c):
        raise ValueError('need a measured ambient temperature')
    if args.command == 'thermal' and meta['conditions']['screen_brightness_mode'] != '0':
        raise ValueError('thermal trials require fixed manual brightness')
    if args.scenario == 'cold-typing':
        processes = adb('shell', 'ps', '-A', '-o', 'NAME').split()
        if 'NAME' not in processes or PKG in processes:
            raise ValueError('cold trial requires a stopped Nexo main process; no automatic force-stop')
    else:
        assert_foreground(adb)
    out = args.out
    out.mkdir(parents=True, exist_ok=False)
    meta['operator_confirmed'] = False
    save(out / 'run.json', meta)  # partial or interrupted runs never count
    if args.command == 'record':
        remote = '/data/misc/perfetto-traces/nexo-interaction-' + uuid.uuid4().hex + '.pftrace'
        try:
            reply = adb('shell', '-T', 'perfetto', '-D', '--txt', '-c', '-', '-o', remote, stdin=CONFIG)
            if not re.fullmatch(r'[1-9]\d*', reply):
                raise ValueError('Perfetto did not report a ready background PID: ' + reply)
            print('READY: perform the single fixture scenario now (20 seconds).', flush=True)
            time.sleep(20)
            for _ in range(15):
                if adb('shell', f'if [ -d /proc/{reply} ]; then echo live; else echo done; fi') == 'done':
                    break
                time.sleep(1)
            else:
                raise ValueError('Perfetto did not finalize in time')
            adb('pull', remote, str(out / 'interaction.pftrace'))
            if not (out / 'interaction.pftrace').stat().st_size:
                raise ValueError('empty trace')
        finally:
            adb('shell', 'rm', '-f', remote)  # only our generated private diagnostic filename
        assert_foreground(adb)
    else:
        meta['ambient_start_c'] = args.ambient_c
        meta['samples'] = []
        start = time.monotonic()
        for minute in range(11):
            time.sleep(max(0, start + minute * 60 - time.monotonic()))
            t = time.monotonic()
            row = battery(adb('shell', 'dumpsys', 'battery'))
            end = time.monotonic()
            if minute == 0 and not row['unplugged']:
                raise ValueError('thermal baseline must be discharging/unplugged')
            if minute == 0:
                print('READY: start the fixed 10-minute workload now.', flush=True)
            if minute == 10:
                print('STOP: fixed workload complete.', flush=True)
            row.update(elapsed_s=(t + end) / 2 - start, poll_s=end - t)
            row['conditions'] = conditions(adb)
            if minute or args.scenario != 'cold-typing':
                assert_foreground(adb)
            meta['samples'].append(row)
            save(out / 'run.json', meta)
            if not row['unplugged'] or row['conditions'] != meta['conditions']:
                raise ValueError('power/display conditions invalid; incomplete run saved')
        meta['ambient_end_c'] = float(input('Measured ambient temperature at end (deg C): '))
    meta['operator_confirmed'] = input('Fixture, action, timing and conditions matched protocol throughout? Type YES: ').strip() == 'YES'
    if args.command == 'thermal' and meta['operator_confirmed']:
        meta['battery_rise_c'] = thermal_delta(meta)
        print('Single trial battery rise (deg C), not a conclusion:', meta['battery_rise_c'])
    save(out / 'run.json', meta)
    if not meta['operator_confirmed']:
        raise ValueError('unconfirmed run; no conclusion')


def query(tp, trace, sql):
    text = run([tp, 'query', '--format', 'csv', '-f', '-', str(trace)], stdin=sql, timeout=180)
    return list(csv.DictReader(io.StringIO(text)))


def summarize_inputs(rows):
    values = sorted(int(r['input_to_present_ns']) / 1e6 for r in rows
                    if r['input_to_present_ns'] not in ('', '[NULL]', None) and r['input_event_id'] not in ('', '[NULL]', None))
    n = len(values)
    return dict(recipient_rows=len(rows), matched_inputs=n,
                median_ms=statistics.median(values) if n >= 5 else None,
                p95_ms=values[math.ceil(.95*n)-1] if n >= 20 else None,
                status='descriptive_only' if n >= 5 else 'insufficient_inputs')


def analyze(args):
    meta = load(args.dir / 'run.json')
    if meta['kind'] != 'record' or not meta['operator_confirmed']:
        raise ValueError('not a confirmed interaction recording')
    trace = args.dir / 'interaction.pftrace'
    def sql(name):
        return query(args.tp, trace, (HERE / ('nexo-interaction-' + name + '.sql')).read_text(encoding='ascii'))
    frames, = sql('frames')
    frames = {k: None if v in ('[NULL]', '', None) else int(v) for k, v in frames.items()}
    result = dict(scenario=meta['scenario'], frames=frames, content_feedback_ms=None,
                  content_status='not_measured', conclusion='none: single trial; target pixels not verified')
    if frames['loss_counters']:
        frames['p95_surface_ns'] = None
        result['status'] = 'trace_data_loss'
        save(args.dir / 'interaction-report.json', result)
        return result
    if meta['scenario'] == 'cold-typing':
        starts = query(args.tp, trace, "INCLUDE PERFETTO MODULE android.startup.startups; "
                       "SELECT startup_type, dur FROM android_startups WHERE package = 'io.github.zhh_lgtm.nexo';")
        if len(starts) != 1 or starts[0]['startup_type'] != 'cold' or not re.fullmatch(r'[1-9]\d*', starts[0]['dur']):
            frames['p95_surface_ns'] = None
            result['status'] = 'cold_start_not_verified'
            save(args.dir / 'interaction-report.json', result)
            return result
        result['cold_start_first_display_ms'] = int(starts[0]['dur']) / 1e6
    result['status'] = 'descriptive_frames_only' if frames['complete_tokens'] >= 30 else 'insufficient_frames'
    try:
        rows = sql('input')
    except subprocess.CalledProcessError as exc:
        result['input_proxy'] = {'status': 'input_query_unavailable', 'reason': exc.stderr.strip()}
    else:
        result['input_proxy'] = summarize_inputs(rows)
        save(args.dir / 'input-events.json', rows)
    save(args.dir / 'interaction-report.json', result)
    return result


def thermal_delta(meta):
    rows = meta['samples']
    if meta['kind'] != 'thermal' or not meta['operator_confirmed'] or len(rows) != 11:
        raise ValueError('incomplete or unconfirmed thermal trial')
    if not all(math.isfinite(meta[k]) for k in ('ambient_start_c', 'ambient_end_c')) or abs(meta['ambient_start_c'] - meta['ambient_end_c']) > 1:
        raise ValueError('ambient temperature missing/unstable')
    for i, r in enumerate(rows):
        if (not r['unplugged'] or r['conditions'] != meta['conditions'] or
                not (0 <= r['poll_s'] <= 2 and abs(r['elapsed_s'] - 60*i) <= 2 and 0 < r['battery_c'] < 65)):
            raise ValueError('invalid 10-minute sampling cadence, battery or conditions')
    return round(rows[-1]['battery_c'] - rows[0]['battery_c'], 2)


def compare(before, after):
    if not before or len(before) != len(after):
        raise ValueError('need paired before/after trials')
    ref = before[0]
    seen = set()
    deltas = []
    for left, right in zip(before, after):
        pair = []
        for m, group in ((left, before), (right, after)):
            if m['utc'] in seen or m['version'] != group[0]['version']:
                raise ValueError('duplicate trial or mixed build within a group')
            seen.add(m['utc'])
            if any(m[k] != ref[k] for k in ('schema','serial','os','package','scenario','protocol','conditions')):
                raise ValueError('device/scenario/protocol/conditions differ')
            pair.append(thermal_delta(m))
        if any(abs(left[k] - right[k]) > 1 for k in ('ambient_start_c', 'ambient_end_c')):
            raise ValueError('paired ambient temperature differs')
        a, b = left['samples'][0], right['samples'][0]
        if abs(a['battery_c'] - b['battery_c']) > 1 or abs(a['level_pct'] - b['level_pct']) > 5:
            raise ValueError('paired initial battery temperatures or charge levels differ')
        deltas.append(pair)
    return dict(paired_rise_c_before_after=deltas, pairs=len(deltas),
                median_change_in_rise_c=round(statistics.median(b-a for a,b in deltas), 2) if len(deltas) >= 3 else None,
                status='descriptive_only' if len(deltas) >= 3 else 'insufficient_pairs_no_conclusion')


def video_window(fps, start, target):
    if not math.isfinite(fps) or not 60 <= fps <= 2000 or not 1 <= start <= target:
        raise ValueError('need verified constant capture rate >=60fps and ordered transitions with preceding frames')
    period = 1000 / fps
    n = target - start
    return dict(manual_target_estimate_ms=round(n * period, 3),
                sampling_bounds_ms=[round(max(0, n-1)*period, 3), round((n+1)*period, 3)],
                status='single_manual_observation_not_a_conclusion')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='command', required=True)
    for name in ('record','thermal'):
        p = sub.add_parser(name)
        p.add_argument('--serial', required=True)
        p.add_argument('--version', type=int, required=True, help='installed non-debuggable versionCode')
        p.add_argument('--protocol', required=True, help='fixed fixture/environment/workload ID')
        p.add_argument('--scenario', choices=SCENARIOS, required=True)
        p.add_argument('--out', type=Path, required=True, help='new sample directory')
        p.add_argument('--adb', default='adb')
        if name == 'thermal':
            p.add_argument('--ambient-c', type=float, required=True, help='measured ambient temperature at start (deg C)')
        p.add_argument('--synthetic-fixture', action='store_true', required=True, help='confirm isolated synthetic data and no live sends')
    p = sub.add_parser('analyze')
    p.add_argument('dir', type=Path)
    p.add_argument('--tp', default='trace_processor_shell')
    p = sub.add_parser('content', help='independent manually annotated high-speed video; not an ADB metric')
    p.add_argument('dir', type=Path, help='confirmed recording directory')
    p.add_argument('--video', type=Path, required=True, help='original offline constant-rate camera video')
    p.add_argument('--fps', type=float, required=True, help='verified capture rate, not playback rate')
    p.add_argument('--input-frame', type=int, required=True, help='first video frame with specified physical input transition')
    p.add_argument('--target-frame', type=int, required=True, help='first video frame showing the defined target')
    p.add_argument('--verified-contiguous', action='store_true', required=True, help='confirm both transitions visible, previous frames negative, no gaps or interpolation')
    p = sub.add_parser('compare-thermal')
    for side in ('before', 'after'):
        p.add_argument('--' + side, nargs='+', required=True, type=Path)
    args = parser.parse_args()
    if args.command in ('record','thermal'):
        capture(args)
    elif args.command == 'analyze':
        print(json.dumps(analyze(args), indent=2))
    elif args.command == 'content':
        import hashlib
        m = load(args.dir / 'run.json')
        if m['kind'] != 'record' or not m['operator_confirmed']:
            raise ValueError('not a confirmed scenario')
        result = video_window(args.fps, args.input_frame, args.target_frame)
        digest = hashlib.sha256()
        with args.video.open('rb') as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b''):
                digest.update(chunk)
        if not args.video.stat().st_size:
            raise ValueError('empty evidence file')
        result.update(scenario=m['scenario'], trial_utc=m['utc'], video_sha256=digest.hexdigest(),
                      capture_fps=args.fps, input_frame=args.input_frame, target_frame=args.target_frame)
        save(args.dir / 'content-observation.json', result)
        print(json.dumps(result, indent=2))
    else:
        print(json.dumps(compare(*[[load(d / 'run.json') for d in group] for group in (args.before,args.after)]), indent=2))


if __name__ == '__main__':
    try:
        main()
    except (OSError, ValueError, KeyError, EOFError, subprocess.SubprocessError) as e:
        sys.exit('No conclusion: ' + str(e) + ('\n' + e.stderr.strip() if isinstance(e, subprocess.CalledProcessError) and e.stderr else ''))
