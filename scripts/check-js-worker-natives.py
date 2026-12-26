#!/usr/bin/env python3
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
#
"""A JavaScript port @JSBody script must be able to run where it runs: a worker.

The translated application runs in a Web Worker. An inline @JSBody script is
emitted into the worker as written, so it has no document, no jQuery, no
AudioContext and none of the page's own functions, and a DOM object passed to it
is a plain {__cn1HostRef: n} token with no DOM members. Nothing says so at build
time: `el.play()` in a try/catch logged a TypeError and media never made a sound
(issue 6509), and "document is not defined" and "Option is not defined" shipped
the same way before it.

For every @JSBody that port.js does not replace with bindNative, this reports

  global   a global that is neither standard in a worker nor defined by the
           port's own worker code;
  member   a member of a parameter whose Java type is not known to be a value
           that lives in the worker.

It fails closed on names: an unknown global or type is a finding, and so is giving
such a parameter another name. It does not follow one into a function or through a
computed property; the browser tests are for that. The fix is a member of
the Java JSO interface, which the bridge forwards, or a bindNative in port.js
that calls a hostBridge handler in browser_bridge.js. A script that is right as
it stands says why on the line above the annotation: `// worker-safe: <reason>`.

js-worker-natives-baseline.txt is a ratchet of the scripts that were there before
this check, not an allow-list. Most of them are dead or broken in a browser; some
work, on values this check cannot place. New code adds none. A row names what its
script reaches for, so one more page global in a listed script fails as well, and
a row that no longer matches has to be deleted.

Usage: check-js-worker-natives.py [--self-test | --write-baseline]
"""

import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAVA_ROOT = os.path.join(ROOT, 'Ports/JavaScriptPort/src/main/java')
PORT_JS = os.path.join(ROOT, 'Ports/JavaScriptPort/src/main/webapp/port.js')
VM_JS = os.path.join(ROOT, 'vm/ByteCodeTranslator/src/javascript')

KEYWORDS = set('''break case catch const continue debugger default delete do else false
finally for function if in instanceof let new null return switch this throw true try typeof
undefined var void while yield of arguments NaN Infinity async await class'''.split())

# The global object under each of its names.
GLOBAL_NAMES = {'window', 'self', 'globalThis', 'global'}

# ECMAScript and what every dedicated worker has. A name goes in here only when
# the HTML/Web API specifications expose it to DedicatedWorker.
# Event and CustomEvent are left out: they exist, but one made here never reaches a
# listener on the page, which is the only reason the port makes them.
WORKER_GLOBALS = set('''Object Array String Number Boolean Date Math JSON RegExp Error TypeError
RangeError Promise Map Set WeakMap WeakSet WeakRef Symbol Proxy Reflect Intl BigInt parseInt
parseFloat isNaN isFinite encodeURIComponent decodeURIComponent encodeURI decodeURI eval
ArrayBuffer DataView Uint8Array Int8Array Uint8ClampedArray Uint16Array Int16Array Uint32Array
Int32Array Float32Array Float64Array console setTimeout clearTimeout setInterval clearInterval
queueMicrotask postMessage fetch atob btoa performance crypto indexedDB caches Blob File
FileReader FormData URL URLSearchParams Headers Request Response XMLHttpRequest WebSocket
TextEncoder TextDecoder OffscreenCanvas ImageData ImageBitmap createImageBitmap FontFace fonts
EventTarget MessageChannel AbortController navigator location'''.split())

# navigator and location exist in a worker, but not with everything a page has.
WORKER_NAVIGATOR = set('userAgent language languages onLine hardwareConcurrency platform'.split())

# Java types whose values are made in the worker, or arrive there by copy.
WORKER_TYPES = set('''String int long short byte char float double boolean byte[] int[] float[]
double[] String[] JSArray ArrayBuffer Uint8Array Uint8ClampedArray Int8Array Int16Array Uint16Array
Int32Array Float32Array Float64Array Blob JSOAffineTransform XMLHttpRequest BrowserWebSocket'''.split())

# Events are copied field by field; which fields is read from the bridge.
# KeyEvent is the port's own name for a keyboard event (JSOImplementations.KeyEvent).
EVENT_TYPES = {'Event', 'WheelEvent', 'MouseEvent', 'KeyboardEvent', 'KeyEvent', 'TouchEvent', 'MessageEvent'}

BASELINE = os.path.join(ROOT, 'scripts/js-worker-natives-baseline.txt')

SAFE = re.compile(r'//\s*worker-safe:\s*(\S.{9,})')


def read(path):
    with open(path, encoding='utf-8') as f:
        return f.read()


def tokens(js):
    """(kind, text) pairs; strings, numbers, regular expressions and comments carry no names."""
    out = []
    i, n = 0, len(js)
    while i < n:
        c = js[i]
        if c.isspace():
            i += 1
        elif js.startswith('//', i):
            end = js.find('\n', i)
            i = n if end < 0 else end
        elif js.startswith('/*', i):
            i = js.index('*/', i) + 2
        elif c in '"\'`':
            j = i + 1
            while js[j] != c:
                j += 2 if js[j] == '\\' else 1
            out.append(('lit', js[i:j + 1]))
            if c == '`':
                for inner in re.findall(r'\$\{([^}]*)\}', js[i:j]):
                    out += [('op', '(')] + tokens(inner) + [('op', ')')]
            i = j + 1
        elif c == '/' and (not out or (out[-1][0] == 'op' and out[-1][1] not in (')', ']', '}')
                                          and not (len(out) > 1 and out[-1] == out[-2]
                                                   and out[-1][1] in '+-'))
                           or out[-1][1] in ('return', 'typeof')):
            j, group = i + 1, False
            while js[j] != '/' or group:
                if js[j] == '\\':
                    j += 1
                elif js[j] == '[':
                    group = True
                elif js[j] == ']':
                    group = False
                j += 1
            j += 1
            while j < n and js[j].isalpha():
                j += 1
            out.append(('lit', js[i:j]))
            i = j
        elif c.isalpha() or c in '_$':
            m = re.compile(r'[\w$]+').match(js, i)
            out.append(('id', m.group()))
            i = m.end()
        elif c.isdigit():
            m = re.compile(r'[\w.]+').match(js, i)
            out.append(('lit', m.group()))
            i = m.end()
        else:
            out.append(('op', c))
            i += 1
    return out


def declared(toks):
    """Names a script declares: var/let/const lists, functions, their parameters, catch."""
    names = set()
    for i, (kind, text) in enumerate(toks):
        if kind != 'id':
            continue
        if text in ('var', 'let', 'const'):
            depth, j, expect = 0, i + 1, True
            while j < len(toks):
                k, t = toks[j]
                if expect and k == 'id':
                    names.add(t)
                    expect = False
                elif t in ('(', '[', '{'):
                    depth += 1
                elif t in (')', ']', '}'):
                    depth -= 1
                    if depth < 0:
                        break
                elif depth == 0 and t == ',':
                    expect = True
                elif depth == 0 and (t == ';' or t in ('in', 'of')):
                    break
                j += 1
        elif text in ('function', 'catch'):
            j = i + 1
            while j < len(toks) and toks[j][1] != '(':
                if toks[j][0] == 'id':
                    names.add(toks[j][1])
                j += 1
            while j < len(toks) and toks[j][1] != ')':
                if toks[j][0] == 'id':
                    names.add(toks[j][1])
                j += 1
        elif [t for _, t in toks[i + 1:i + 3]] == ['=', '>']:
            names.add(text)
    for i in range(len(toks) - 2):
        if [t for _, t in toks[i:i + 3]] == [')', '=', '>']:
            j = i - 1
            while j >= 0 and toks[j][1] != '(':
                if toks[j][0] == 'id':
                    names.add(toks[j][1])
                j -= 1
    return names


def findings(script, params, worker_defined, event_fields):
    """The (kind, name) pairs `script` cannot have in a worker. params: {name: java type}."""
    toks = tokens(script)
    local = declared(toks)
    out = []

    def text(i):
        return toks[i][1] if 0 <= i < len(toks) else ''

    def member(i):
        return text(i + 2) if text(i + 1) == '.' else None

    def unknown(name):
        return name not in WORKER_GLOBALS and name not in worker_defined

    for i, (kind, name) in enumerate(toks):
        if kind != 'id' or name in KEYWORDS or text(i - 1) == '.':
            continue
        if text(i + 1) == ':' and text(i - 1) in ('{', ','):
            continue
        if name in params:
            java = params[name]
            m = member(i)
            if java in WORKER_TYPES or java.startswith('JSArray<'):
                continue
            if text(i + 1) == '[':
                m = '[]'
            elif text(i + 1) == '?' and text(i + 2) == '.':
                m = '?.' + text(i + 3)
            elif m is None and text(i + 1) not in ('?', '=', '!', '<', '>') and (
                    text(i - 1) in ('[', '?', ':') or (text(i - 1) == '{' and text(i + 1) in ('}', ','))
                    or (text(i - 1) == ',' and text(i + 1) == '}') or (text(i - 1) == '=' and text(i - 2) not in ('=', '!', '<', '>'))
                    or (text(i - 1) == '(' and text(i + 1) == ')' and
                        (i == 1 or (toks[i - 2][0] == 'op' and text(i - 2) not in (')', ']'))))):
                # Under another name its members would go unseen.
                m = 'alias'
            if m is None or (java in EVENT_TYPES and m in event_fields):
                continue
            out.append(('member', '%s.%s (%s)' % (name, m, java)))
        elif name in local:
            continue
        elif name in GLOBAL_NAMES:
            m = member(i)
            if text(i + 1) == '[' and toks[i + 2][0] == 'lit':
                m = text(i + 2)[1:-1]
            if m is None and text(i - 1) == '=' and text(i - 2) not in ('=', '!', '<', '>') and text(i + 1) in (';', ',', ''):
                out.append(('global', name + ' under another name'))
            if m is None or m in GLOBAL_NAMES:
                continue
            if m == 'navigator':
                sub = member(i + 2)
                if sub and sub not in WORKER_NAVIGATOR:
                    out.append(('global', 'navigator.' + sub))
            elif unknown(m):
                out.append(('global', m))
        elif name == 'navigator':
            m = member(i)
            if m and m not in WORKER_NAVIGATOR:
                out.append(('global', 'navigator.' + m))
        elif unknown(name):
            out.append(('global', name))
    return sorted(set(out))


def java_string(src, constants):
    """The value of a concatenation of Java string literals and String constants."""
    out = ''
    src = re.sub(r'("(?:[^"\\]|\\.)*")|//[^\n]*|/\*.*?\*/', lambda m: m.group(1) or ' ', src, flags=re.S)
    for literal, name in re.findall(r'"((?:[^"\\]|\\.)*)"|([A-Za-z_]\w*)', src):
        if name:
            if name not in constants:
                raise ValueError('unknown constant ' + name)
            out += constants[name]
        else:
            out += literal.encode('latin-1', 'backslashreplace').decode('unicode_escape')
    return out


def string_constants(src):
    out = {}
    piece = re.compile(r'"(?:[^"\\]|\\.)*"|//[^\n]*|[^";]')
    for m in re.finditer(r'\bfinal\s+String\s+(\w+)\s*=', src):
        end = m.end()
        while src[end] != ';':
            end = piece.match(src, end).end()
        try:
            out[m.group(1)] = java_string(src[m.end():end], out)
        except ValueError:
            pass  # not a constant; a script that uses it stops the run in natives()
    return out


def split_params(text):
    out, depth, cur = [], 0, ''
    for c in text:
        depth += (c == '<') - (c == '>')
        if c == ',' and depth == 0:
            out.append(cur)
            cur = ''
        else:
            cur += c
    return [p.strip() for p in out + [cur] if p.strip()]


def masked(src):
    """The source with the inside of strings, chars and comments blanked, offsets unchanged."""
    return re.sub(r'"(?:[^"\\\n]|\\.)*"|\'(?:[^\'\\\n]|\\.)*\'|//[^\n]*|/\*.*?\*/',
                  lambda m: re.sub(r'[^\n]', ' ', m.group()), src, flags=re.S)


def natives(src, where):
    """Every @JSBody in a Java source: (line, method, [(java type, js name)], script, reason)."""
    constants, code = string_constants(src), masked(src)
    for m in re.finditer(r'@(?:[\w.]+\.)?JSBody\s*\(', code):
        i, depth = m.end(), 1
        while depth:
            depth += (code[i] in '({') - (code[i] in ')}')
            i += 1
        end = i - 1
        line = src.count('\n', 0, m.start()) + 1
        sig = re.match(r'\s*(?:@\w+(?:\([^)]*\))?\s*)*[^;{(]*?(\w+)\s*\(([^)]*)\)', code[i:])
        split = re.search(r'\bscript\s*=', code[m.end():end])
        if not sig or not split:
            sys.exit('%s:%d: cannot parse this @JSBody' % (where, line))
        start = m.end() + split.end()
        stop = code.find(',', start, end)
        stop = end if stop < 0 else stop
        try:
            script = java_string(src[start:stop], constants)
        except ValueError as e:
            sys.exit('%s:%d: cannot read this script: %s' % (where, line, e))
        rest = src[m.end():m.end() + split.start()] + src[stop:end]
        js_names = re.findall(r'"([^"]*)"', rest)
        types = [re.sub(r'^(?:final\s+)?(.*?)\s+\w+$', r'\1', p, flags=re.S)
                 for p in split_params(sig.group(2))]
        types = [t.split('.')[-1] if '<' not in t else t for t in types]
        if len(types) != len(js_names):
            sys.exit('%s:%d: %s declares %d parameters and names %d'
                     % (where, line, sig.group(1), len(types), len(js_names)))
        above = src[:src.rfind('\n', 0, m.start()) + 1].rstrip().rsplit('\n', 1)[-1]
        reason = SAFE.search(above)
        yield line, sig.group(1), list(zip(types, js_names)), script, reason and reason.group(1)


def binding_names(*sources):
    """Symbols named in a bindNative/bindCiFallback name list."""
    out = set()
    for src in sources:
        for m in re.finditer(r'\bbind\w*\(\s*(?:"[^"]*"\s*,\s*)?\[(.*?)\]', src, re.S):
            out.update(re.findall(r'"(cn1_\w+)"', m.group(1)))
    return out


def is_bound(bound, owner, method, params):
    """Whether port.js replaces this method: same class, name and parameter types."""
    sig = ''
    for java, _ in params:
        t = re.sub(r'<.*>', '', java)
        dims = t.count('[]')
        t = t.replace('[]', '')
        # One package only, or a longer overload would pass for this one.
        package = '' if t[0].islower() else r'(?:(?:com|org|java)_(?:(?!com_|org_|java_)[A-Za-z0-9$]+_)*)?'
        sig += '_+' + package + re.escape(t) + ('_%dARRAY' % dims if dims else '')
    pattern = re.compile(r'cn1_%s_(?:\w+_)?%s%s_*(?:R_\w+)?$' % (re.escape(owner), re.escape(method), sig))
    return any(pattern.match(b) for b in bound)


def assigned_globals(js, script=False):
    """What a file puts on the global object: assignments, and top-level functions. A @JSBody
    script runs inside a function of its own, so the functions it declares stay there."""
    return (set(re.findall(r'\b(?:window|self|globalThis|global|root)\.([\w$]+)\s*=(?!=)', js))
            | (set() if script else set(re.findall(r'^function\*?\s+([\w$]+)', js, re.M))))


def event_fields_of(bridge):
    start = bridge.index('function serializeEventForWorker(')
    end = bridge.index('\n  }\n', start)
    body = re.sub(r'//[^\n]*', '', bridge[start:end])
    literal = body[body.index('var out = {'):body.index('};', body.index('var out = {'))]
    return (set(re.findall(r'\bout\.(\w+)\s*=(?!=)', body)) | set(re.findall(r'^\s*(\w+):', literal, re.M))
            # Put back by the runtime when the event arrives.
            | {'preventDefault', 'stopPropagation', 'stopImmediatePropagation'})


def baseline_key(owner, method, params, hits):
    return '%s.%s(%s) | %s' % (owner.replace('_', '.'), method, ','.join(java for java, _ in params),
                               '; '.join('%s %s' % h for h in hits))


def scan(write=False):
    port, runtime = read(PORT_JS), read(os.path.join(VM_JS, 'parparvm_runtime.js'))
    worker, bridge = read(os.path.join(VM_JS, 'worker.js')), read(os.path.join(VM_JS, 'browser_bridge.js'))
    bound = binding_names(port, runtime)
    fields = event_fields_of(bridge)
    found, total = [], 0
    for folder, _, files in sorted(os.walk(JAVA_ROOT)):
        for name in sorted(files):
            if not name.endswith('.java'):
                continue
            path = os.path.join(folder, name)
            owner = os.path.relpath(path, JAVA_ROOT)[:-5].replace(os.sep, '_')
            for item in natives(read(path), path):
                total += 1
                found.append((os.path.relpath(path, ROOT), owner) + item)
    unbound = [f for f in found if not is_bound(bound, f[1], f[3], f[4])]
    # What the worker's own code puts on its global object. port.js is written for
    # both threads, so only the scripts and files that run in the worker count.
    defined = assigned_globals(worker) | assigned_globals(runtime) | assigned_globals(port) | {'jvm'}
    for f in unbound:
        defined |= assigned_globals(f[5], script=True)
    # A parser that quietly stops matching must not read as a clean port.
    if total < 300 or len(bound) < 200 or len(fields) < 20:
        sys.exit('check-js-worker-natives: parsed %d natives, %d bindings, %d event fields; '
                 'the parser no longer matches the sources' % (total, len(bound), len(fields)))
    rows, bad = {}, 0
    for path, owner, line, method, params, script, reason in unbound:
        hits = findings(script, {js: java for java, js in params}, defined, fields)
        if hits and not reason:
            rows[baseline_key(owner, method, params, hits)] = (path, line)
        elif reason and not hits:
            bad += 1
            print('%s:%d: %s: stale worker-safe reason, the script needs none' % (path, line, method))
    if write:
        header = [r for r in read(BASELINE).splitlines() if r.startswith('#')] if os.path.exists(BASELINE) else []
        with open(BASELINE, 'w', encoding='utf-8') as f:
            f.write('\n'.join(header + sorted(rows)) + '\n')
        print('wrote %d rows' % len(rows))
        return bad
    known = {r for r in read(BASELINE).splitlines() if r and not r.startswith('#')}
    for key in sorted(set(rows) - known):
        bad += 1
        print('%s:%d: cannot work in the worker: %s' % (rows[key] + (key,)))
    for key in sorted(known - set(rows)):
        bad += 1
        print('%s: stale row, delete it: %s' % (os.path.relpath(BASELINE, ROOT), key))
    print('%d @JSBody scripts, %d replaced in port.js, %d in the baseline, %d finding(s)'
          % (total, total - len(unbound), len(known), bad))
    return bad


def self_test():
    fields = {'detail', 'code'}
    cases = [
        ('try{ el.load();} catch (e) {console.log(e);}', {'el': 'HTMLMediaElement'}, ['member el.load (HTMLMediaElement)']),
        ("var p = document.createElement('video').play(); return p !== undefined;", {}, ['global document']),
        ("return typeof document !== 'undefined'", {}, ['global document']),
        ('var C = window.AudioContext; return new C();', {}, ['global AudioContext']),
        ("jQuery(el).trigger('x')", {'el': 'JSObject'}, ['global jQuery']),
        ('return navigator.mediaDevices', {}, ['global navigator.mediaDevices']),
        ('return navigator.userAgent', {}, []),
        ('return evt.detail', {'evt': 'Event'}, []),
        ('return evt.target', {'evt': 'Event'}, ['member evt.target (Event)']),
        ('return o[k]', {'o': 'JSObject', 'k': 'String'}, ['member o.[] (JSObject)']),
        ('var e = el; e.play();', {'el': 'Media'}, ['member el.alias (Media)']),
        ('(el).play()', {'el': 'Media'}, ['member el.alias (Media)']),
        ('var x = 1; (el).play()', {'el': 'Media'}, ['member el.alias (Media)']),
        ('el?.play()', {'el': 'Media'}, ['member el.?.play (Media)']),
        ('var x = a ? el : null', {'el': 'Media', 'a': 'boolean'}, ['member el.alias (Media)']),
        ('return {el}', {'el': 'Media'}, ['member el.alias (Media)']),
        ('var d = window; d.document.title', {}, ['global window under another name']),
        ('a.forEach(x => console.log(x)); a.map((y, z) => y + z)', {'a': 'int[]'}, []),
        ('var v = [el];', {'el': 'Media'}, ['member el.alias (Media)']),
        ('var on = el === null; f(el); return el ? 1 : 0', {'el': 'Media', 'f': 'String'}, []),
        ("return window['document'].title", {}, ['global document']),
        ('return `a${document.title}`', {}, ['global document']),
        ('var a = {b: 1}; return a.b++ / 2', {}, []),
        ('return a.length', {'a': 'Uint8Array'}, []),
        ("return {video: true, el: 1, 'document': 2}", {}, []),
        ('var a = 1, b = a; for (var i = 0; i < b; i++) {} return /document/.test("window.jQuery")', {}, []),
        ('// document\nreturn window.cn1Known', {}, []),
    ]
    failed = 0
    for script, params, want in cases:
        got = ['%s %s' % h for h in findings(script, params, {'cn1Known'}, fields)]
        if got != want:
            failed += 1
            print('FAIL %r\n  want %s\n  got  %s' % (script, want, got))
    src = ('class A {\n    @JSBody(params = {"el"}, script = "el"\n        + ".play(\\"a)\\")")\n'
           '    static native void p(Outer.Media el);\n'
           '    static final String X = "x" // not "y"\n + "=1;";\n'
           '    // worker-safe: a reason long enough\n    @a.b.JSBody(script=X /* " */ + "x", params={})\n    static native int q();\n}\n')
    got = list(natives(src, 'A.java'))
    want = [(2, 'p', [('Media', 'el')], 'el.play("a)")', None), (8, 'q', [], 'x=1;x', 'a reason long enough')]
    if got != want:
        failed += 1
        print('FAIL natives\n  want %s\n  got  %s' % (want, got))
    bound = binding_names('bindNative([\n "cn1_a_A_p_com_b_Media",\n "cn1_a_A_q_R_int",\n'
                          '"cn1_a_A_o_java_lang_String_int", "cn1_a_A_o_com_x_Foo_com_x_Bar"], f);')
    for method, params, expect in [('p', [('Media', 'el')], True), ('p', [('String', 'el')], False),
                                   ('p', [], False), ('q', [], True), ('r', [], False),
                                   ('o', [('int', 'x')], False), ('o', [('Bar', 'x')], False),
                                   ('o', [('Foo', 'x'), ('Bar', 'y')], True)]:
        if is_bound(bound, 'a_A', method, params) != expect:
            failed += 1
            print('FAIL is_bound %s %s' % (method, params))
    bridge = """function serializeEventForWorker(evt) {
    var out = {
      type: evt.type || ''
    };
    // the origin of a paste
    if (evt.clipboardData) out.clipboardFiles = evt.clipboardData.files;
  }
"""
    if event_fields_of(bridge) != {'type', 'clipboardFiles', 'preventDefault', 'stopPropagation',
                                   'stopImmediatePropagation'}:
        failed += 1
        print('FAIL event_fields_of %s' % sorted(event_fields_of(bridge)))
    if assigned_globals('function a(){}\nself.b = 1;', script=True) != {'b'}:
        failed += 1
        print('FAIL assigned_globals')
    print('self-test: %s' % ('%d failure(s)' % failed if failed else 'ok'))
    return failed


if __name__ == '__main__':
    if '--self-test' in sys.argv[1:]:
        sys.exit(1 if self_test() else 0)
    sys.exit(1 if scan('--write-baseline' in sys.argv[1:]) else 0)
