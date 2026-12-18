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
"""The rules this server shares with the app, from the Java both run.

``ScoreBounds`` (what a submitted session may claim) and the poker engine
the online tables deal with (``com.codenameone.examples.tells.poker``) are
the template's ``shared`` module. They are Java, imported the Codename One
way under ``java.``; this module and ``table/royale_game.py`` are the only
ones that do, and the rest of the server sees plain Python values.

Under CPython the same imports work through scripts/python-backend/
javabridge.py, which the tests install.
"""
from java.com.codenameone.examples.tells.api import ScoreBounds

STARTING_STACK = int(ScoreBounds.STARTING_STACK)
MAX_CHIPS = int(ScoreBounds.MAX_CHIPS)
MAX_SECONDS = int(ScoreBounds.MAX_SECONDS)
MAX_FACE_SCORE = int(ScoreBounds.MAX_FACE_SCORE)
SUSPICIOUS_SECONDS = int(ScoreBounds.SUSPICIOUS_SECONDS)


def possible(chips, hands, wins, seconds):
    return bool(ScoreBounds.possible(chips, hands, wins, seconds))


def suspicious(chips, seconds):
    return bool(ScoreBounds.suspicious(chips, seconds))
