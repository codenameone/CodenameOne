#!/usr/bin/env python3
"""aggregate.py runs.jsonl results.json RESULTS.md  -- medians and min-max spread per app."""
import json, sys, statistics as st, collections, datetime
runs=[json.loads(l) for l in open(sys.argv[1])]
names={'cn1':'Codename One (JS target)','react':'React 19 (Vite)','angular':'Angular 20','blazor':'Blazor WASM (.NET 9)','htmx':'CN1 HTML views + htmx'}
def med(v): v=[x for x in v if x is not None]; return (st.median(v),min(v),max(v)) if v else None
def pct(v,p): v=sorted(v); return v[min(len(v)-1,int(round(p*(len(v)-1))))]
R={}
for app in names:
    A=[r for r in runs if r['app']==app]
    if not A: continue
    g=lambda mode,k:[r[k] for r in A if r['mode']==mode and r.get(k) is not None]
    br=[r for r in A if r['mode']=='br']
    R[app]={'name':names[app],'rounds':len(br),
     'bytes_gzip':med(g('gzip','bytes')),'bytes_br':med(g('br','bytes')),'requests':med(g('br','requests')),
     'fcp_fast_ms':med(g('br','fcp')),'tti_fast_ms':med(g('br','tti')),
     'fcp_slow_ms':med(g('slow','fcp')),'tti_slow_ms':med(g('slow','tti')),
     'heap_load_mb':med([x/1e6 for x in g('br','heap_load')]),'heap_after_mb':med([x/1e6 for x in g('br','heap_after')]),
     'filter_p50_ms':med([pct(r['filter_ms'],.5) for r in br if r.get('filter_ms')]),
     'filter_p99_ms':med([pct(r['filter_ms'],.99) for r in br if r.get('filter_ms')]),
     'filter_kb':med([r['filter_bytes']/1024 for r in br if r.get('filter_bytes') is not None]),
     'files_br':max((r['files'] for r in br),key=lambda f:sum(f.values())) if br else {}}
json.dump({'generated':datetime.date.today().isoformat(),'apps':R},open(sys.argv[2],'w'),indent=1)
def c(m,f='%.0f'): return '-' if not m else (f%m[0])+' ('+f%m[1]+'-'+f%m[2]+')'
def kb(m): return '-' if not m else '%.0f (%.0f-%.0f)'%(m[0]/1024,m[1]/1024,m[2]/1024)
cols=[('Transferred KB gzip','bytes_gzip',kb),('Transferred KB brotli','bytes_br',kb),('Requests','requests',c),
 ('FCP ms (unthrottled)','fcp_fast_ms',c),('TTI ms (unthrottled)','tti_fast_ms',c),('FCP ms (Slow 4G, 4x CPU)','fcp_slow_ms',c),('TTI ms (Slow 4G, 4x CPU)','tti_slow_ms',c),
 ('JS heap MB after load','heap_load_mb',lambda m:c(m,'%.1f')),('JS heap MB after 50 filters','heap_after_mb',lambda m:c(m,'%.1f')),
 ('Filter p50 ms','filter_p50_ms',lambda m:c(m,'%.1f')),('Filter p99 ms','filter_p99_ms',lambda m:c(m,'%.1f')),('Filter KB on the wire per operation','filter_kb',lambda m:c(m,'%.1f'))]
def table(apps):
    L=['| Metric | '+' | '.join(R[x]['name'] for x in apps)+' |','|---|'+'---|'*len(apps)]
    for t,k,f in cols: L.append('| %s | '%t+' | '.join(f(R[x][k]) for x in apps)+' |')
    return '\n'.join(L)
def ratios(base,apps):
    L=['| Metric (%s / other, medians) | '%R[base]['name']+' | '.join(R[x]['name'] for x in apps)+' |','|---|'+'---|'*len(apps)]
    for t,k,f in cols:
        cells=[]
        for x in apps:
            a_,b_=R[base][k],R[x][k]; cells.append('-' if not a_ or not b_ or not b_[0] else '%.2fx'%(a_[0]/b_[0]))
        L.append('| %s | '%t+' | '.join(cells)+' |')
    return '\n'.join(L)
def server():
    try: S=json.load(open(sys.argv[1].replace('runs.jsonl','htmx-server.json')))
    except Exception: return '(server stats not measured)'
    L=['| Server (native ParparVM backend, 2 CPUs, 128 MB) | Value |','|---|---|',
       '| Executable size on disk | %.1f MB |'%S.get('binary_mb',0),
       '| RSS idle (after one page load) / after the whole benchmark / peak | %.1f / %.1f / %.1f MB |'%(S['rss_idle_kb']/1024,S['rss_after_bench_kb']/1024,S['rss_peak_kb']/1024)]
    names={'page_1000_rows':'GET / (full page, 1000 rows)','filter_fragment_an':'GET /list?q=an (filter fragment)','filter_fragment_empty_1000_rows':'GET /list (all 1000 rows)','detail_fragment':'GET /detail/5 (detail fragment)'}
    for k,v in S['per_request_ms'].items(): L.append('| Server time per request, %s, p50 / p99 | %.2f / %.2f ms |'%(names[k],v['p50'],v['p99']))
    return '\n'.join(L)
rep={'@TABLE1@':table(['htmx','react','angular']),'@RATIO1@':ratios('htmx',['react','angular']),
     '@TABLE2@':table(['cn1','blazor']),'@RATIO2@':ratios('cn1',['blazor']),
     '@TABLE3@':table(['cn1','react','angular']),'@RATIO3@':ratios('cn1',['react','angular']),'@SERVER@':server(),
     '@ROUNDS@':str(max(R[x]['rounds'] for x in R))}
t=open(sys.argv[3].replace('RESULTS.md','RESULTS.head.md')).read()
for k,v in rep.items(): t=t.replace(k,v)
open(sys.argv[3],'w').write(t)
