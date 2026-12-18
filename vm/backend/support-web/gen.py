#!/usr/bin/env python3
# Generates vm/backend/src/com/codename1/backend/messaging/support/SupportWebPages.java
# from the widget's JavaScript and CSS in this directory, as Java string
# constants (the backend serves no files from disk, and ParparVM builds have no
# class path resources). Edit the .js/.css/.template files, then run:
#   python3 vm/backend/support-web/gen.py vm/backend/src/com/codename1/backend/messaging/support/SupportWebPages.java
# Add --check after the path to fail when the Java file is stale.
import sys,os
d=os.path.dirname(os.path.abspath(__file__))
def lit(line):
    out=[]
    for ch in line:
        o=ord(ch)
        if o>126 or (o<32 and ch!='\t'): raise SystemExit('non-ascii in asset: %r'%line[:80])
        if ch=='\\': out.append('\\\\')
        elif ch=='"': out.append('\\"')
        elif ch=='\t': out.append('  ')
        else: out.append(ch)
    return ''.join(out)
def const(name,fn,chunk=24000):
    raw=[l.rstrip('\n') for l in open(os.path.join(d,fn))]
    if raw and raw[0].startswith('/*'):
        end=next(i for i,l in enumerate(raw) if l.strip().endswith('*/'))
        raw=raw[end+1:]
    lines=[l for l in raw if l.strip()]
    parts=[];cur=[];n=0
    for l in lines:
        if n+len(l)>chunk and cur: parts.append(cur);cur=[];n=0
        cur.append(l);n+=len(l)+1
    if cur: parts.append(cur)
    s=[]
    names=[]
    for i,p in enumerate(parts):
        nm='%s_%d'%(name,i);names.append(nm)
        body='\n            + '.join('"%s\\n"'%lit(l) for l in p)
        s.append('    private static final String %s = %s;\n'%(nm,body))
    if len(names)==1:
        s.append('    static final String %s = %s;\n'%(name,names[0]))
    else:
        s.append('    static final String %s = join(%s);\n'%(name,', '.join(names)))
    return ''.join(s)
out=[const('COMMON_CSS','common.css'),const('WIDGET_CSS','widget.css'),
     const('SHARED_JS','shared.js'),const('WIDGET_JS','widget.js'),const('LOADER_JS','loader.js'),const('SIGNED_IN_JS','signedin.js')]
if any('join(' in o for o in out):
  out.append('''
    /// Joins at run time, so the parts stay separate constants.
    private static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String s : parts) {
            b.append(s);
        }
        return b.toString();
    }
''')
t=open(os.path.join(d,'SupportWebPages.java.template')).read().replace('@@ASSETS@@','\n'+''.join(out))
if len(sys.argv)>2 and sys.argv[2]=='--check':
    if open(sys.argv[1]).read()!=t:
        raise SystemExit('%s is stale: run %s %s'%(sys.argv[1],sys.argv[0],sys.argv[1]))
else:
    open(sys.argv[1],'w').write(t)
