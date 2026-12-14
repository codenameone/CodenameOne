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
"""``SignIn``, ``TestKeys`` and ``Race``: what the tests share.

The Java tests sign in through ``/login`` (and ``/login/mfa`` for the demo
staff, who have an authenticator), ``/oauth2/authorize`` and
``/oauth2/token``; these do the same with Flask's test client.
"""
import base64
import json
import threading
import time
from urllib.parse import parse_qs, urlparse

from java.com.codename1.backend import Crypto
from java.com.codename1.backend.security.crypto import Der
from java.com.codename1.security import Base32, Otp

from bastion import db, ids, security
from bastion.account import demo

CUSTOMER = demo.CUSTOMER
SECOND_CUSTOMER = demo.SECOND_CUSTOMER
ADMIN = demo.ADMIN
SECOND_ADMIN = demo.SECOND_ADMIN
AUDITOR = demo.AUDITOR
PASSWORD = demo.PASSWORD
VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
LOOPBACK = security.LOOPBACK_REDIRECT
CLIENT_ID = security.CLIENT_ID


def b64(data):
    return base64.urlsafe_b64encode(bytes(data)).decode("ascii").rstrip("=")


def unb64(text):
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def password(client, username, pw):
    return client.post("/login", data={"username": username, "password": pw})


def cookie(response, name="CN1SESSION"):
    for value in response.headers.getlist("Set-Cookie"):
        if value.startswith(name + "="):
            return value.split(";")[0][len(name) + 1:]
    return None


def with_cookie(value):
    return {"Cookie": "CN1SESSION=" + value}


_used_step = {}


def staff_code(username):
    """The demo staff's authenticator code, never one step twice."""
    step = int(time.time() * 1000) // 30000
    last = _used_step.get(username)
    if last is not None and last >= step:
        step = last + 1
    while step > int(time.time() * 1000) // 30000 + 1:
        time.sleep(1)
    _used_step[username] = step
    return str(Otp.totp(Base32.decode(demo.STAFF_TOTP_SECRET), step * 30000, 30, 6, "SHA1"))


def session(client, username, pw):
    answer = password(client, username, pw)
    redirect = answer.headers.get("Location")
    if answer.status_code == 302 and redirect and "/login/mfa" in redirect \
            and username in (ADMIN, SECOND_ADMIN, AUDITOR):
        pending = cookie(answer)
        coded = client.post("/login/mfa", data={"code": staff_code(username)}, headers=with_cookie(pending))
        if coded.status_code != 200:
            return None
        return cookie(coded) or pending
    return cookie(answer) if answer.status_code == 200 else None


def code(client, sess):
    r = client.get("/oauth2/authorize", query_string={
        "response_type": "code", "client_id": CLIENT_ID, "redirect_uri": LOOPBACK, "scope": "openid profile",
        "state": "s-1", "nonce": "n-1", "code_challenge": CHALLENGE, "code_challenge_method": "S256"},
        headers=with_cookie(sess))
    location = r.headers.get("Location")
    if not location or not location.startswith(LOOPBACK) or "code=" not in location:
        return None
    return parse_qs(urlparse(location).query)["code"][0]


def exchange(client, sess):
    c = code(client, sess)
    assert c is not None, "no authorization code"
    answer = client.post("/oauth2/token", data={"grant_type": "authorization_code", "code": c,
                                                "redirect_uri": LOOPBACK, "code_verifier": VERIFIER,
                                                "client_id": CLIENT_ID})
    return json.loads(answer.get_data(as_text=True))


def tokens(client, username, pw=PASSWORD):
    sess = session(client, username, pw)
    assert sess is not None, "could not sign in as " + username
    return exchange(client, sess)


def token(client, username, pw=PASSWORD):
    t = tokens(client, username, pw).get("access_token")
    assert isinstance(t, str), "no access token for " + username
    return t


def register(client, username, pw):
    r = client.post("/api/account/register", data=json.dumps({"email": username, "password": pw,
                                                               "displayName": "Test Person"}),
                    content_type="application/json")
    assert r.status_code == 200, "register answered %d" % r.status_code
    return username


def auth(t, extra=None):
    h = {} if t is None else {"Authorization": "Bearer " + t}
    if extra:
        h.update(extra)
    return h


def get(client, path, t=None, headers=None):
    return client.get(path, headers=auth(t, headers))


def send(client, method, path, t=None, body=None, headers=None):
    data = body if isinstance(body, (str, bytes)) else ("" if body is None else json.dumps(body))
    return client.open(path, method=method, data=data, content_type="application/json", headers=auth(t, headers))


def post(client, path, t=None, body=None, headers=None):
    return send(client, "POST", path, t, body, headers)


def delete(client, path, t=None, body=None, headers=None):
    return send(client, "DELETE", path, t, body, headers)


def text(response):
    return response.get_data(as_text=True)


def ok(response):
    assert response.status_code == 200, (response.status_code, text(response))
    return json.loads(text(response))


def parse(response):
    return json.loads(text(response))


# -- TestKeys

_PAIRS = (
    ("MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgju8FJ0vDrHAxiMt3KOvLi4KDkfETw83GixJWm0GYXqmhRANCAARdjfihuTDUWlL-iKJnQJyaFA5pHj4u5_MbSjY9AUMMePOgkkWbOyR7fwzXBDZb6R-05yF9LT6_iuJGk9YOrW2P",
     "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEXY34obkw1FpS_oiiZ0CcmhQOaR4-LufzG0o2PQFDDHjzoJJFmzske38M1wQ2W-kftOchfS0-v4riRpPWDq1tjw"),
    ("MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgd3hPSEVByOnMtUgtycFhiUjN5AFfqunFuT0YEW80fFahRANCAASAVNBQBONoXyJIHUZ1x8FyUe5IkEcjDE-Y0RQ93mxFyRbP9dUt9SC3KZf7S8k_NMxc3djq8Am1F-a58i-AUJ31",
     "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEgFTQUATjaF8iSB1GdcfBclHuSJBHIwxPmNEUPd5sRckWz_XVLfUgtymX-0vJPzTMXN3Y6vAJtRfmufIvgFCd9Q"),
    ("MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQg9xBmzTdupOUDuBwEL2KPX18MNAZBTQsrR9g3qaeeKhShRANCAAQ00wLx_sW8pYko5GaHuwE05bLAb-fSr1rH8CuRvU1tZMqZqnJW2IHNNsmuS3twnYiMS_rrXL0_bVXgUlh7h4WC",
     "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAENNMC8f7FvKWJKORmh7sBNOWywG_n0q9ax_Arkb1NbWTKmapyVtiBzTbJrkt7cJ2IjEv661y9P21V4FJYe4eFgg"),
    ("MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgEtrnraBY3Cf7pW8j4NjQJfcVM5dMEgPwuiPAtW2iJAWhRANCAATr5WFd6HhZpCeZpqZIhKqGcONPrRVWpmAx8sSYePYc1IAGbqmsiRf77nmiW0l31dCovDiDEWZtjypF4Q0QFTfo",
     "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE6-VhXeh4WaQnmaamSISqhnDjT60VVqZgMfLEmHj2HNSABm6prIkX--55oltJd9XQqLw4gxFmbY8qReENEBU36A"),
)
_next = [0]


class TestKeys:
    """``TestKeys.next()``: one of four fixed P-256 pairs, in turn."""

    __test__ = False

    def __init__(self):
        pair = _PAIRS[_next[0] % len(_PAIRS)]
        _next[0] += 1
        self.private_key = unb64(pair[0])
        self.public_key = unb64(pair[1])

    def public_text(self):
        return b64(self.public_key)

    def sign(self, data):
        return bytes(Der.ecdsaDerToJose(Crypto.sign("ES256", self.private_key, data), 32))


def random_id():
    return ids.next_id()


# -- Race

def together(calls):
    """Runs every call at once, on threads that start together."""
    go = threading.Event()
    threads = []
    for i, call in enumerate(calls):
        def run(call=call):
            go.wait(30)
            call()
        t = threading.Thread(target=run, name="race-%d" % i)
        t.start()
        threads.append(t)
    go.set()
    for t in threads:
        t.join(60)


# -- calling the services directly, as the Java tests' @Autowired beans

_sqlite = threading.Lock()


def tx(call):
    """Runs ``call(session)`` in a transaction of its own, as a Java
    service method marked @Transactional: committed when it returns,
    rolled back when it raises. SQLite in memory is one connection, so the
    transactions of racing threads take turns, as SQLite's own lock makes
    them on a file."""
    shared = db.engine().url.get_backend_name() == "sqlite"
    if shared:
        _sqlite.acquire()
    s = db.session()
    try:
        out = call(s)
        s.commit()
        return out
    except BaseException:
        s.rollback()
        raise
    finally:
        s.close()
        if shared:
            _sqlite.release()
