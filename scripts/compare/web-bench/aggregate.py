#!/usr/bin/env python3
"""aggregate.py runs.jsonl results.json RESULTS.md  -- medians and min-max spread per app."""
import json, sys, statistics as st, collections, datetime
runs=[json.loads(l) for l in open(sys.argv[1])]
names={'cn1':'Codename One (JS target)','react':'React 19 (Vite)','angular':'Angular 20','blazor':'Blazor WASM (.NET 9)'}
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
     'files_br':max((r['files'] for r in br),key=lambda f:sum(f.values())) if br else {}}
json.dump({'generated':datetime.date.today().isoformat(),'apps':R},open(sys.argv[2],'w'),indent=1)
def c(m,f='%.0f'): return '-' if not m else (f%m[0])+' ('+f%m[1]+'-'+f%m[2]+')'
def kb(m): return '-' if not m else '%.0f (%.0f-%.0f)'%(m[0]/1024,m[1]/1024,m[2]/1024)
cols=[('Transferred KB gzip','bytes_gzip',kb),('Transferred KB brotli','bytes_br',kb),('Requests','requests',c),
 ('FCP ms (unthrottled)','fcp_fast_ms',c),('TTI ms (unthrottled)','tti_fast_ms',c),('FCP ms (Slow 4G, 4x CPU)','fcp_slow_ms',c),('TTI ms (Slow 4G, 4x CPU)','tti_slow_ms',c),
 ('JS heap MB after load','heap_load_mb',lambda m:c(m,'%.1f')),('JS heap MB after 50 filters','heap_after_mb',lambda m:c(m,'%.1f')),
 ('Filter p50 ms','filter_p50_ms',lambda m:c(m,'%.1f')),('Filter p99 ms','filter_p99_ms',lambda m:c(m,'%.1f'))]
L=['| Metric | '+' | '.join(R[a]['name'] for a in R)+' |','|---|'+'---|'*len(R)]
for t,k,f in cols: L.append('| %s | '%t+' | '.join(f(R[a][k]) for a in R)+' |')
ratio=['| Metric (CN1 / other, medians) | '+' | '.join(R[a]['name'] for a in R if a!='cn1')+' |','|---|'+'---|'*(len(R)-1)]
if 'cn1' in R:
  for t,k,f in cols:
    cells=[]
    for a in R:
        if a=='cn1': continue
        x,y=R['cn1'][k],R[a][k]; cells.append('-' if not x or not y or not y[0] else '%.2fx'%(x[0]/y[0]))
    ratio.append('| %s | '%t+' | '.join(cells)+' |')
open(sys.argv[3],'w').write(open(sys.argv[3].replace('RESULTS.md','RESULTS.head.md')).read().replace('@TABLE@','\n'.join(L)).replace('@RATIO@','\n'.join(ratio)).replace('@ROUNDS@',str(max(R[a]['rounds'] for a in R))))
