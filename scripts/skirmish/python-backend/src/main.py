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
"""Skirmish's server, in Python: the entry point.

``python src/main.py [port]`` under CPython (with uvicorn and the Java libraries on the
class path, see tests/conftest.py), or the native binary
``scripts/python-backend/build.sh`` makes of this directory. The port is
the argument, else ``CN1_SERVER_PORT``, else 8080; the profile is
``CN1_PROFILE`` (test and dev seed the demo accounts).
"""
import sys

import uvicorn

from skirmish import config
from skirmish.game import rooms
from skirmish.server import create_server

app = create_server()

if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else int(config.get("cn1.server.port", "8080"))
    # The matches advance on a ticker of their own (the Java server's @Scheduled).
    rooms.start_ticker()
    print("Skirmish serving on port %d" % port)
    uvicorn.run(app, host="0.0.0.0", port=port)
