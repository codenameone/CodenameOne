#!/usr/bin/env python3
"""The sqlite3 conformance programs on the real server path, stdlib only.

    sqlite_fixtures.py app <dir>      writes a Flask app that runs every program
    sqlite_fixtures.py check <port>   compares each program's output with CPython's

The programs are maven/python-transpiler's conformance/sqlite3_*.py, and each
.out beside one is what CPython printed. ConformanceTest runs them over a JDBC
engine of its own; a server opens its databases through the backend's Db
(vm/backend), which words its errors differently and is a different engine on a
native build. Here each program is a module of one app, its print captured, and
GET /fx/<program> answers what it printed.
"""
import difflib
import os
import sys
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
CONFORMANCE = os.path.join(HERE, "..", "..", "maven", "python-transpiler", "src", "test", "resources",
                           "conformance")

# The capture each program's module imports in place of the builtin print.
FXOUT = '''import builtins

OUT = {}


def printer(name):
    out = OUT.setdefault(name, [])

    def captured(*args, sep=" ", end="\\n", file=None, flush=False):
        if file is not None:
            builtins.print(*args, sep=sep, end=end, file=file, flush=flush)
            return
        out.append((" " if sep is None else sep).join(str(a) for a in args) + ("\\n" if end is None else end))
    return captured


def raised(name, e):
    # What CPython would have printed before the program stopped, then why it did.
    OUT.setdefault(name, []).append("RAISED %s: %s\\n" % (type(e).__name__, e))


def text(name):
    return "".join(OUT.get(name, ()))
'''


def programs():
    names = sorted(f[:-3] for f in os.listdir(CONFORMANCE) if f.startswith("sqlite3_") and f.endswith(".py"))
    if not names:
        sys.exit("no sqlite3_*.py under " + CONFORMANCE)
    return names


def app(target):
    src = os.path.join(target, "src")
    os.makedirs(src, exist_ok=True)
    with open(os.path.join(src, "fxout.py"), "w", encoding="utf-8") as f:
        f.write(FXOUT)
    names = programs()
    for name in names:
        with open(os.path.join(CONFORMANCE, name + ".py"), encoding="utf-8") as f:
            program = f.read()
        if "from __future__" in program:
            # It has to be the first statement, and the capture line goes first.
            sys.exit(name + ".py has a __future__ import, which this harness cannot put second")
        with open(os.path.join(src, "fx_" + name + ".py"), "w", encoding="utf-8") as f:
            f.write("import fxout as _fxout; print = _fxout.printer(%r)\n" % name)
            f.write(program)
    lines = ["import sys", "", "from flask import Flask, abort", "", "import fxout", "", "app = Flask(__name__)", ""]
    # Imported in the request, which is where an application uses sqlite3: on a
    # native build that is a virtual thread under the GIL.
    for name in names:
        lines += ["", "def _run_%s():" % name, "    import fx_%s" % name, ""]
    lines += ["", "RUN = {" + ", ".join("%r: _run_%s" % (n, n) for n in names) + "}", "", "",
              '@app.get("/fx/<name>")', "def fixture(name):", "    run = RUN.get(name)", "    if run is None:",
              "        abort(404)", "    try:", "        run()", "    except Exception as e:",
              "        fxout.raised(name, e)", "    return fxout.text(name)", "", "",
              'if __name__ == "__main__":', '    app.run(host="127.0.0.1", port=int(sys.argv[1]))', ""]
    with open(os.path.join(src, "main.py"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines))


def check(port):
    failed = []
    for name in programs():
        with open(os.path.join(CONFORMANCE, name + ".out"), encoding="utf-8", newline="") as f:
            want = f.read()
        try:
            with urllib.request.urlopen("http://127.0.0.1:%d/fx/%s" % (port, name), timeout=120) as r:
                got = r.read().decode("utf-8")
        except urllib.error.HTTPError as e:
            # The program is caught in the app, so this is the server itself failing; the
            # other programs are still compared.
            got = "HTTP %d\n%s" % (e.code, e.read().decode("utf-8", "replace")[:2000])
        if got == want:
            print("ok", name)
            continue
        failed.append(name)
        print("FAIL", name, "differs from CPython's output:")
        diff = difflib.unified_diff(want.splitlines(), got.splitlines(), name + ".out", "server", lineterm="")
        for i, line in enumerate(diff):
            if i == 60:
                print("...")
                break
            print(line)
    if failed:
        sys.exit("sqlite3 on the server: %d of the programs differ" % len(failed))


def main():
    if len(sys.argv) == 3 and sys.argv[1] == "app":
        app(sys.argv[2])
    elif len(sys.argv) == 3 and sys.argv[1] == "check":
        check(int(sys.argv[2]))
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
