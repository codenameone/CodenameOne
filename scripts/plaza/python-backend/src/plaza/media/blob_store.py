# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""``DiskBlobStore``: the bytes of an upload, one file per id (a hex digest)
under ``plaza.media.dir`` (``data/media`` unset)."""
import os

from plaza import config

_dir = []


def directory():
    if not _dir:
        chosen = config.get("plaza.media.dir", "")
        _dir.append(chosen if len(chosen) > 0 else "data/media")
    return _dir[0]


def reset_for_tests():
    del _dir[:]


def _file(id_):
    if len(id_) == 0 or len(id_) > 128:
        raise IOError("Bad media id")
    for c in id_:
        if not (("0" <= c <= "9") or ("a" <= c <= "f")):
            raise IOError("Bad media id")
    return os.path.join(directory(), id_)


def put(id_, data):
    target = _file(id_)
    if os.path.exists(target):
        return
    if not os.path.exists(directory()):
        os.makedirs(directory(), exist_ok=True)
    part = target + ".part"
    out = open(part, "wb")
    try:
        out.write(data)
    finally:
        out.close()
    os.rename(part, target)


def get(id_):
    source = _file(id_)
    if not os.path.exists(source):
        return None
    inp = open(source, "rb")
    try:
        return inp.read()
    finally:
        inp.close()
