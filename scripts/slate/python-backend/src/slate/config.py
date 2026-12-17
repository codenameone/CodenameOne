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
"""Settings: ``application.properties`` and its profiles, as Python.

A key is read from the environment first, spelled the way the Java server's
relaxed binding spells it (``slate.iap.provider`` is ``SLATE_IAP_PROVIDER``),
then from the active profile's defaults, then from the base defaults. The
profile is ``CN1_PROFILE``, as for the Java server: ``test`` and ``dev`` run
on an in-memory database with the demo accounts, the simulated store and no
real push.
"""
import os

BASE = {
    "cn1.datasource.url": "",
    "cn1.server.port": "8080",
}

PROFILES = {
    "dev": {
        "cn1.datasource.url": ":memory:",
        "slate.sms.provider": "console",
        "slate.payments.provider": "simulated",
        "slate.push.provider": "console",
    },
    "test": {
        "cn1.datasource.url": ":memory:",
        "slate.signin.per-minute": "1000",
        "slate.sms.provider": "console",
        "slate.payments.provider": "simulated",
        "slate.push.provider": "recording",
    },
}

_overrides = {}


def profile():
    return os.environ.get("CN1_PROFILE", "").strip()


def is_development():
    """``Config.isDevelopmentProfile``: dev, development, test and local
    (any case), where the demo data and the stand-in providers are allowed."""
    return profile().lower() in ("dev", "development", "test", "local")


def _env_name(key):
    out = []
    for c in key:
        out.append("_" if c in ".-" else c.upper())
    return "".join(out)


def get(key, default=""):
    if key in _overrides:
        return _overrides[key]
    v = os.environ.get(_env_name(key))
    if v is not None:
        return v
    p = PROFILES.get(profile(), {})
    if key in p:
        return p[key]
    if key == "cn1.datasource.url":
        return os.environ.get("DATABASE_URL", "")
    return BASE.get(key, default)


def set_for_tests(key, value):
    """Overrides a setting in this process; None removes the override."""
    if value is None:
        _overrides.pop(key, None)
    else:
        _overrides[key] = value


def get_int(key, default=0):
    """A whole-number setting; the default when it is empty."""
    v = get(key, "").strip()
    return int(v) if v else default
