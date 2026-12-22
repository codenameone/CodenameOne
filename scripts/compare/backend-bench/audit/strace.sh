arm=$1; port=$2
pid=$(for d in /proc/[0-9]*; do [ "$(tr '\0' ' ' < $d/cmdline 2>/dev/null | cut -d' ' -f1)" = "/arms/$arm/app" ] && echo ${d#/proc/}; done | head -1); echo pid=$pid
strace -f -c -S calls -p $pid -o /tmp/st.out & sp=$!
sleep 0.5
taskset -c 2 oha --no-tui --output-format json -z 3s -c 8 -m POST -H "content-type: application/json" -D /ax/body.json http://127.0.0.1:$port/orders > /tmp/o.json
kill -INT $sp; wait $sp 2>/dev/null
python3 -c "
import json; j=json.load(open('/tmp/o.json')); n=sum(j['statusCodeDistribution'].values()); print(j.get('errorDistribution'));print('$arm under strace: n',n,'rps',round(j['summary']['requestsPerSec']),j['statusCodeDistribution'])
for l in open('/tmp/st.out').read().splitlines()[2:8]:
    f=l.split()
    if len(f)>=5 and f[3].isdigit(): print('  ',f[-1],'calls',f[3],'per_req',round(int(f[3])/n,2))"
