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

"""Where ``cn1`` keeps what it downloads: ``CN1_HOME``, else
``~/.codenameone/python``. Shared by every project on the machine, so the
JDK and Gradle are downloaded once."""
import os


def root():
    configured = os.environ.get("CN1_HOME")
    if configured:
        return os.path.abspath(os.path.expanduser(configured))
    return os.path.join(os.path.expanduser("~"), ".codenameone", "python")


def path(*parts):
    return os.path.join(root(), *parts)



class lock(object):
    """Holds ``<CN1_HOME>/<name>.lock`` for one install, so two cn1 processes
    sharing the cache never unpack over each other.

    The lock is the operating system's (fcntl, or msvcrt on Windows), on an
    open file: it is released when the holder exits however it exits, so it
    never goes stale and nobody has to guess, from its age, that the holder
    died. The file itself stays; only the lock on it matters."""

    def __init__(self, name):
        self.file = path(name + ".lock")
        self.handle = None

    def __enter__(self):
        os.makedirs(os.path.dirname(self.file), exist_ok=True)
        self.handle = open(self.file, "a+b")
        if not _try_lock(self.handle):
            print("cn1: waiting for another cn1 to finish installing (%s)" % self.file)
            _lock(self.handle)
        return self

    def __exit__(self, *exc):
        try:
            _unlock(self.handle)
        finally:
            self.handle.close()
        return False


if os.name == "nt":
    import msvcrt
    import time

    def _try_lock(f):
        f.seek(0)
        try:
            msvcrt.locking(f.fileno(), msvcrt.LK_NBLCK, 1)
            return True
        except OSError:
            return False

    def _lock(f):
        # LK_LOCK gives up after ten seconds; an install takes longer.
        while not _try_lock(f):
            time.sleep(1)

    def _unlock(f):
        f.seek(0)
        msvcrt.locking(f.fileno(), msvcrt.LK_UNLCK, 1)
else:
    import fcntl

    def _try_lock(f):
        try:
            fcntl.flock(f.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            return True
        except OSError:
            return False

    def _lock(f):
        fcntl.flock(f.fileno(), fcntl.LOCK_EX)

    def _unlock(f):
        fcntl.flock(f.fileno(), fcntl.LOCK_UN)
