#!/usr/bin/env python3
"""aggregate.py runs.jsonl results.json RESULTS.md : medians over rounds, ratios to Codename One."""
import json, statistics, sys
from decimal import Decimal, ROUND_HALF_UP
def fmt(v, d):
    # Halves round up, as the hand-written lead and notes do: a median of two runs is often exactly .5, and '%.0f' would
    # round 9434.5 down and 2087.5 up (it rounds half to even), so the tables and the prose would disagree.
    return str(Decimal(repr(v)).quantize(Decimal(1).scaleb(-d), rounding=ROUND_HALF_UP))
rows, meta = [], {}
for l in open(sys.argv[1]):
    d = json.loads(l)
    if 'sizes' in d: meta = d
    elif 'round_load' in d: meta.setdefault('loads', []).append(d)
    else: rows.append(d)
ALL_FWS = ('codenameone', 'libgdx', 'godot-csharp', 'bevy')
fws = [f for f in ALL_FWS if any(r['framework'] == f and 'error' not in r for r in rows)]
# The entity counts this series ran (bench.py records BENCH_NS); a series from before it recorded them ran these three.
NS = tuple(meta.get('ns', (1000, 5000, 20000)))
# bench.py makes the first size of each arm in a round its cold run, so every run at NS[0] is a cold one and the warm
# start comes from the next size: N=5000 in the full series.
COLD_N = NS[0]
WARM_N = NS[1] if len(NS) > 1 else NS[0]
# A cold start counts only after a drop known to have completed. Rows from before bench.py recorded it carry no
# cache_drop and are taken as they were reported -- but then nothing confirmed them, and the tables say so: that
# harness acknowledged a drop whether or not it succeeded and waited at most 4 s for it.
drops_recorded = all('cache_drop' in r for r in rows if r['cold'])
# Likewise the exit status: a series whose rows carry none says nothing about how its runs ended.
exits_recorded = all('exit' in r for r in rows if 'error' not in r)
def confirmed_cold(r):
    return r['cold'] and r.get('cache_drop', 'done') == 'done'
def med(f, n, k, only_cold=None):
    v = [r[k] for r in rows if r['framework'] == f and r['n'] == n and k in r
         and (only_cold is None or (confirmed_cold(r) if only_cold else not r['cold']))]
    return (statistics.median(v), min(v), max(v), len(v)) if v else None
unconfirmed = [r for r in rows if r['cold'] and r.get('cache_drop', 'done') != 'done']
# A series that does not say how Codename One was paced is not the full series: before bench.py recorded it, the
# default lock and the uncapped mode left identical rows. The two older series carry it, added by hand.
pacing = meta.get('pacing', 'not recorded')
# The full series: every arm, every size, the Codename One arm uncapped. Anything else is a diagnostic run, and the
# hand-written lead and notes, which describe the full series, are not put in front of it.
# It also needs every arm it set out to run, at every size, to have produced its rows: an arm that failed at one size
# leaves a hole in the tables that the lead and notes would describe as if it were there.
covered = all(any(r['framework'] == f and r['n'] == n and 'error' not in r for r in rows)
              for f in meta.get('arms', ALL_FWS) for n in NS)
# Runs that did not end with status 0 (or were killed at the deadline): a crash at exit leaves the RESULT line
# intact, so nothing else shows it. The numbers were measured before it, but an arm that crashes is a defect to
# explain before any lead is written over the series, so such a series is not the full one either; the run is
# named under the tables. A series from before bench.py recorded exits has none, and is judged without them.
bad_exit = [r for r in rows if r.get('exit', 0) != 0]
full = (pacing == 'uncapped' and not meta.get('skipped') and NS == (1000, 5000, 20000)
        and meta.get('dur', 60) == 60 and covered and not any('error' in r for r in rows) and not bad_exit)
out = {'frameworks': fws, 'sizes': meta.get('sizes', {}), 'skipped': meta.get('skipped', []), 'median': {},
       'errors': [r for r in rows if 'error' in r], 'loads': meta.get('loads', []), 'pacing': pacing,
       'full_series': full, 'unconfirmed_cache_drops': len(unconfirmed) if drops_recorded else 'not recorded',
       'bad_exits': [{k: r.get(k) for k in ('framework', 'n', 'round', 'exit')} for r in bad_exit] if exits_recorded
       else 'not recorded'}
KEYS = ['f_p50', 'f_p99', 'f_max', 'f_over', 's_p50', 's_p99', 's_max', 's_over', 'frames', 'pss_kb', 'rss_kb', 'gc_count', 'gc_ms', 'gc_over', 'start_ms']
for f in fws:
    for n in NS:
        for k in KEYS:
            m = med(f, n, k)
            if m: out['median'].setdefault(f, {}).setdefault(str(n), {})[k] = {'median': m[0], 'min': m[1], 'max': m[2], 'runs': m[3]}
    c = med(f, COLD_N, 'start_ms', True); w = med(f, WARM_N, 'start_ms', False)
    out['median'].setdefault(f, {})['cold_start_ms'] = c[0] if c else None
    out['median'].setdefault(f, {})['warm_start_ms'] = w[0] if w else None
json.dump(out, open(sys.argv[2], 'w'), indent=1)
def g(f, n, k):
    return out['median'].get(f, {}).get(str(n), {}).get(k, {}).get('median')
def cell(f, n, k, d=2, scale=1.0):
    v = g(f, n, k)
    return '-' if v is None else fmt(v * scale, d)
def ratio(r):
    return ('%.2fx' if r < 0.1 else '%.1fx') % r
def table(title, k, d=2, scale=1.0):
    s = ['### ' + title, '', '| N | ' + ' | '.join(fws) + ' | ' + ' | '.join(f + ' / CN1' for f in fws[1:]) + ' |',
         '|---|' + '---|' * (len(fws) * 2 - 1)]
    for n in NS:
        base = g('codenameone', n, k)
        ratios = ['-' if g(f, n, k) is None or not base else ratio(g(f, n, k) / base) for f in fws[1:]]
        s.append('| %d | %s | %s |' % (n, ' | '.join(cell(f, n, k, d, scale) for f in fws), ' | '.join(ratios)))
    return '\n'.join(s) + '\n'
md = ['# Game benchmark: Codename One vs libGDX vs Godot (C#) vs Bevy', '',
      'Codename One pacing: %s (%s).' % (pacing, 'Display.setNoSleep(true)' if pacing == 'uncapped' else
                                          "Display's default frame-rate lock, BENCH_CAPPED=1" if pacing == 'capped' else 'unknown'), '',
      'Median over interleaved rounds. Ratio columns are arm / Codename One: above 1x the arm has the larger value, which is the',
      'worse one in every table except frames rendered.', '']
for t, k, d, sc in [('Frame interval p99 (ms)', 'f_p99', 2, 1), ('Frame interval max (ms)', 'f_max', 2, 1), ('Frame interval p50 (ms)', 'f_p50', 2, 1),
                    ('Frames over 16.7 ms (count in the run)', 'f_over', 0, 1), ('Frames rendered in the run', 'frames', 0, 1),
                    ('Simulation step p50 (ms, in-app)', 's_p50', 3, 1), ('Simulation step p99 (ms)', 's_p99', 3, 1),
                    ('Simulation step max (ms)', 's_max', 2, 1), ('Steps over 16.7 ms (count)', 's_over', 0, 1),
                    ('PSS mid-run (MB)', 'pss_kb', 1, 1 / 1024.0), ('RSS mid-run (MB)', 'rss_kb', 1, 1 / 1024.0)]:
    md.append(table(t, k, d, sc))
md.append('### Start, size, code\n\n| | ' + ' | '.join(fws) + ' |\n|---|' + '---|' * len(fws))
def ms(v):
    return '-' if v is None else fmt(v, 0)
md.append('| First run of round, N=%d, after a %s page cache drop (ms) | ' % (COLD_N, 'confirmed' if drops_recorded else 'requested (not confirmed)') + ' | '.join(ms(out['median'][f].get('cold_start_ms')) for f in fws) + ' |')
md.append('| Warm start to first frame (ms, N=%d runs) | ' % WARM_N + ' | '.join(ms(out['median'][f].get('warm_start_ms')) for f in fws) + ' |')
md.append('| Distributable (MB, unpacked) | ' + ' | '.join(fmt(out['sizes'][f]['unpacked_bytes'] / 1048576.0, 1) for f in fws) + ' |')
md.append('| App code (non-blank lines) | ' + ' | '.join(str(out['sizes'][f]['loc']) for f in fws) + ' |')
if 'libgdx' in fws:
    md.append('\n### libGDX JVM GC (median per run)\n\n| N | collections | GC ms | frames over 16.7 ms with a collection since the previous frame |\n|---|---|---|---|')
    for n in NS:
        md.append('| %d | %s | %s | %s |' % (n, cell('libgdx', n, 'gc_count', 0), cell('libgdx', n, 'gc_ms', 0), cell('libgdx', n, 'gc_over', 0)))
md.append('\nErrors: %d runs.' % len(out['errors']))
if bad_exit:
    md.append('Runs that did not exit with status 0 (a negative status is the signal): %s.' % ', '.join(
        '%s N=%d round %s: %s' % (r['framework'], r['n'], r.get('round'), r['exit']) for r in bad_exit))
if not drops_recorded:
    md.append('This series did not record whether each cold run\'s page cache drop completed, so its cold starts are unconfirmed.')
if not exits_recorded:
    md.append('This series did not record exit statuses, so a run that crashed at exit is not shown.')
if unconfirmed:
    md.append('Cold runs whose page cache drop was not confirmed, left out of the cold start: %d.' % len(unconfirmed))
import os
d = os.path.dirname(os.path.abspath(sys.argv[3]))
def part(n): return open(os.path.join(d, n)).read() if os.path.exists(os.path.join(d, n)) else ''
if full:
    open(sys.argv[3], 'w').write(part('lead.md') + '\n'.join(md) + '\n' + part('notes.md'))
else:
    open(sys.argv[3], 'w').write('**Diagnostic run** (pacing %s, arms %s, sizes %s, %s s a run): not the published series.\n\n'
                                 % (pacing, ', '.join(meta.get('arms', fws)), ', '.join(str(n) for n in meta.get('ns', ())),
                                    meta.get('dur', '?'))
                                 + '\n'.join(md) + '\n')
