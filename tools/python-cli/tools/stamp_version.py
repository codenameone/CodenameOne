# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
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
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.

"""Stamps tools/python-cli with a Codename One release version: the default
framework version in codenameone/_version.py and the package version in
pyproject.toml. Used by release.yml before it builds the wheel."""
import os
import re
import sys

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def stamp(version):
    if not re.match(r"^\d+(\.\d+)*$", version):
        raise SystemExit("not a release version: %r" % version)
    for rel, pattern, replacement in (
            ("codenameone/_version.py", r'^CODENAMEONE_VERSION = ".*"$', 'CODENAMEONE_VERSION = "%s"' % version),
            ("pyproject.toml", r'^version = ".*"$', 'version = "%s"' % version)):
        path = os.path.join(HERE, rel)
        with open(path, encoding="utf-8") as f:
            text = f.read()
        new, count = re.subn(pattern, replacement, text, count=1, flags=re.M)
        if count != 1:
            raise SystemExit("no version line in " + path)
        with open(path, "w", encoding="utf-8") as f:
            f.write(new)


if __name__ == "__main__":
    stamp(sys.argv[1])
