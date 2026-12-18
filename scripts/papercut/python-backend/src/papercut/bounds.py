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
"""What a submitted run can honestly claim: ``ScoreBounds``, from the Java
the app and this server share.

The server does not play a run again; it holds a run to arithmetic the game
cannot exceed. That arithmetic lives in the template's ``shared`` module
(``com.codenameone.examples.papercut.api.ScoreBounds``), imported the Codename
One way under ``java.``, so the app and both servers judge a run by the very
same code. This module is the only one that imports it, and it hands the
rest of the server plain Python values.

Under CPython the same import works through scripts/python-backend/
javabridge.py, which the tests install.
"""
from java.com.codenameone.examples.papercut.api import ScoreBounds

MAX_POINTS = int(ScoreBounds.MAX_POINTS)
MAX_MULTIPLIER = int(ScoreBounds.MAX_MULTIPLIER)
MAX_KILLS_PER_SECOND = int(ScoreBounds.MAX_KILLS_PER_SECOND)
MAX_SECONDS = int(ScoreBounds.MAX_SECONDS)
SUSPICIOUS_PER_SECOND = int(ScoreBounds.SUSPICIOUS_PER_SECOND)


def possible(score, kills, seconds):
    """True when ``score`` could have come from ``kills`` cuts in ``seconds``."""
    return bool(ScoreBounds.possible(score, kills, seconds))


def suspicious(score, seconds):
    """True when a possible run is still worth a second look."""
    return bool(ScoreBounds.suspicious(score, seconds))
