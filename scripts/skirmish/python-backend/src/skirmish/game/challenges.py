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
"""``Challenges``: private match links: "open this link and play me".

The link opens the installed app straight into the match. Codes live in
memory: a challenge is meant to be used in minutes, and losing the open ones
on a restart costs a new link, not data.
"""
import secrets
import threading

from skirmish import clock, config, db
from skirmish.push import game_pushes

TTL_SECONDS = 600

_lock = threading.RLock()
_hosts = {}
_expiry = {}


def create(host):
    with _lock:
        _sweep()
        code = secrets.token_hex(5)
        _hosts[code] = host
        _expiry[code] = clock.now() + TTL_SECONDS * 1000
        # With a hosted browser build (skirmish.public-url) the link opens the
        # game in a browser; otherwise it opens the installed app through
        # its skirmish: URL scheme. Either way the app reads the code after
        # "challenge=".
        public_url = config.get("skirmish.public-url", "")
        link = public_url + "/?challenge=" + code if len(public_url) > 0 else "skirmish://join?challenge=" + code
        # ChallengeDto(code, url, expiresInSeconds)
        return {"code": code, "url": link, "expiresInSeconds": TTL_SECONDS}


def host_of(code):
    with _lock:
        _sweep()
        return None if code is None else _hosts.get(code)


def used(code):
    with _lock:
        _hosts.pop(code, None)
        _expiry.pop(code, None)


def joined_while_away(code, host, challenger):
    """The challenged player arrived before the host: tell the host by
    push."""
    s = db.session()
    try:
        game_pushes.challenge_accepted(s, host, challenger, code)
        s.commit()
    finally:
        s.close()


def _sweep():
    now = clock.now()
    for code in [c for c, e in _expiry.items() if e < now]:
        _hosts.pop(code, None)
        del _expiry[code]


def reset_for_tests():
    with _lock:
        _hosts.clear()
        _expiry.clear()
