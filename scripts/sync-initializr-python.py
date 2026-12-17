#!/usr/bin/env python3
# Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
"""Keep the Initializr's Python project aligned with `cn1 new` (--write to update).

    python3 scripts/sync-initializr-python.py [--write]

The Initializr's Python choice generates the project `cn1 new` creates, from
python-project.zip in its resources. That zip is derived from the CLI's own
template, tools/python-cli/codenameone/templates/new, and never edited by
hand: entries keep their template names (a `.txt` suffix marks a file whose
__NAME__, __PACKAGE__ and __DISPLAY_NAME__ are replaced) so GeneratorModel
applies exactly the rules cli.py's _copy_template does.

Without --write the script compares the zip's entries with the template and
fails on any difference, which is how source-gates.yml runs it.
"""
import io
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TEMPLATE = ROOT / "tools" / "python-cli" / "codenameone" / "templates" / "new"
ZIP = ROOT / "scripts" / "initializr" / "common" / "src" / "main" / "resources" / "python-project.zip"


def entries():
    out = {}
    for f in sorted(TEMPLATE.rglob("*")):
        if f.is_file() and "__pycache__" not in f.parts:
            out[f.relative_to(TEMPLATE).as_posix()] = f.read_bytes()
    # cn1 new copies the default icon in after the template (cli.py).
    out["icon.png"] = (TEMPLATE.parent / "icon.png").read_bytes()
    return out


def build(files):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in files.items():
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, data)
    return buf.getvalue()


def main(argv):
    want = entries()
    if argv == ["--write"]:
        ZIP.write_bytes(build(want))
        print("Wrote %s (%d entries)" % (ZIP.relative_to(ROOT), len(want)))
        return 0
    if argv:
        raise SystemExit("usage: sync-initializr-python.py [--write]")
    if not ZIP.is_file():
        print("%s is missing; run scripts/sync-initializr-python.py --write" % ZIP.relative_to(ROOT))
        return 1
    with zipfile.ZipFile(ZIP) as z:
        have = {n: z.read(n) for n in z.namelist() if not n.endswith("/")}
    if have != want:
        for n in sorted(set(have) | set(want)):
            if have.get(n) != want.get(n):
                print("differs from cn1 new: " + n)
        print("Run scripts/sync-initializr-python.py --write")
        return 1
    print("python-project.zip matches cn1 new (%d entries)" % len(want))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
