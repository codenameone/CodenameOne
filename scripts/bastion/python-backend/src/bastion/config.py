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
relaxed binding spells it (``bastion.signin.per-minute`` is ``BASTION_SIGNIN_PER_MINUTE``),
then from the active profile's defaults, then from the base defaults. The
profile is ``CN1_PROFILE``, as for the Java server: ``test`` and ``dev`` run
on an in-memory database with the demo accounts.
"""
import os

BASE = {
    "cn1.datasource.url": "",
    "cn1.server.port": "8080",
    "bastion.address.cooloff-hours": "24",
    "bastion.address.per-day": "5",
    "bastion.admin.email": "",
    "bastion.admin.password": "",
    "bastion.api.per-minute": "300",
    "bastion.approval.threshold-usd-cents": "100000",
    "bastion.chain.confirmations": "12",
    "bastion.chain.id": "11155111",
    "bastion.chain.period-ms": "15000",
    "bastion.chain.rebroadcast-seconds": "300",
    "bastion.chain.rpc-url": "",
    "bastion.chain.seed": "",
    "bastion.chain.sweep-minimum-gwei": "1000000",
    "bastion.crypto.limit.daily": "2000000",
    "bastion.crypto.limit.per-withdrawal": "1000000",
    "bastion.demo.history-days": "42",
    "bastion.device.fresh-minutes": "10",
    "bastion.device.policy.enforce": "true",
    "bastion.exchange.collar-bps": "1000",
    "bastion.exchange.taker-fee-bps": "20",
    "bastion.limit.daily": "1000000",
    "bastion.limit.fx": "EUR=11000",
    "bastion.limit.per-transfer": "500000",
    "bastion.lockout.attempts": "5",
    "bastion.lockout.seconds": "900",
    "bastion.lockout.window-seconds": "900",
    "bastion.market-maker.enabled": "true",
    "bastion.market-maker.period-ms": "15000",
    "bastion.markets": "",
    "bastion.nonce.purge-ms": "60000",
    "bastion.payee.cooloff-hours": "24",
    "bastion.payee.cooloff-limit": "10000",
    "bastion.payee.per-day": "5",
    "bastion.register.per-hour": "20",
    "bastion.signin.per-minute": "10",
    "bastion.stepup.threshold": "100000",
    "bastion.transfer.per-minute": "20",
    "bastion.webauthn.origins": "http://localhost:8080",
    "bastion.webauthn.rp-id": "localhost",
}

PROFILES = {
    "dev": {
        "cn1.datasource.url": ":memory:",
    },
    "test": {
        "cn1.datasource.url": ":memory:",
        "bastion.signin.per-minute": "1000",
        "bastion.register.per-hour": "1000",
        "bastion.webauthn.origins": "http://bastion.test:8080",
        "bastion.transfer.per-minute": "1000",
        "bastion.market-maker.enabled": "false",
        "bastion.markets": "BTC-USD:BTC:USD:1000:6000000,ETH-USD:ETH:USD:100000:300000,"
                           "T1-USD:BTC:USD:1000:6000000,T2-USD:BTC:USD:1000:6000000,"
                           "T3-USD:BTC:USD:1000:6000000,T4-USD:BTC:USD:1000:6000000,"
                           "T5-USD:BTC:USD:1000:6000000,T6-USD:BTC:USD:1000:6000000,"
                           "T7-USD:BTC:USD:1000:6000000,T8-USD:BTC:USD:1000:6000000,"
                           "T9-USD:BTC:USD:1000:97500,T10-USD:BTC:USD:1000:6000000,"
                           "T11-USD:BTC:USD:1000:6000000,STORM-USD:BTC:USD:1000:6000000",
        "bastion.demo.history-days": "10",
    },
}


def get_int(key):
    return int(str(get(key)).strip())


def get_bool(key):
    return str(get(key)).strip().lower() == "true"


_overrides = {}


def profile():
    return os.environ.get("CN1_PROFILE", "").strip()


def is_development():
    """``Config.isDevelopmentProfile``: dev and test, where the demo data and
    the fake providers are allowed."""
    return profile() in ("dev", "test")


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


def check_production(development, jwk_keys, mfa_key, rp_id, origins):
    """``ProductionSettings.check``: outside the dev and test profiles the
    server does not start on a value it ships with -- the signing keys, the
    authenticator-secret key and the WebAuthn relying party."""
    if development:
        return

    def blank(v):
        return v is None or not v.strip()

    def refuse(key):
        raise RuntimeError("Set " + key + " for this deployment: outside the dev and test profiles Bastion "
                           "does not start on the value it ships with.")
    if blank(jwk_keys):
        refuse("cn1.security.authorizationserver.jwk.keys")
    if blank(mfa_key):
        refuse("cn1.security.mfa.encryptionKey")
    if blank(rp_id) or rp_id.strip() == "localhost":
        refuse("bastion.webauthn.rp-id")
    if blank(origins) or origins.strip() == "http://localhost:8080":
        refuse("bastion.webauthn.origins")


def check_production_settings():
    check_production(is_development(), get("cn1.security.authorizationserver.jwk.keys"),
                     get("cn1.security.mfa.encryptionKey"), get("bastion.webauthn.rp-id", "localhost"),
                     get("bastion.webauthn.origins", "http://localhost:8080"))
