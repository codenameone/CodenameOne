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
    sharing the cache never unpack over each other. A lock older than
    ``stale`` seconds is taken to be left by a process that died."""

    def __init__(self, name, stale=1800, poll=1.0):
        self.file = path(name + ".lock")
        self.stale = stale
        self.poll = poll

    def __enter__(self):
        import time
        os.makedirs(os.path.dirname(self.file), exist_ok=True)
        announced = False
        while True:
            try:
                os.close(os.open(self.file, os.O_CREAT | os.O_EXCL | os.O_WRONLY))
                return self
            except FileExistsError:
                try:
                    if time.time() - os.path.getmtime(self.file) > self.stale:
                        os.remove(self.file)
                        continue
                except OSError:
                    continue
                if not announced:
                    print("cn1: waiting for another cn1 to finish installing (%s)" % self.file)
                    announced = True
                time.sleep(self.poll)

    def __exit__(self, *exc):
        try:
            os.remove(self.file)
        except OSError:
            pass
        return False
