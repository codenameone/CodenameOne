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

"""``Api``: the steps most tests take -- ``People``, ``SignIn`` and ``Chat``
of the Java tests: making accounts, calling the API as someone, and reading
what came back.

The Java tests put a test JWT on a request (``People.asUser``); ``headers``
mints the real access token the sign-in hands out instead, and the account's
own roles decide what it may do. ``tokens`` is the whole sign-in, as the app
does it.
"""
import base64
import hashlib
import json
import time
from urllib.parse import parse_qs, urlparse

from sqlalchemy import text

from parley import db, security
from parley.account import accounts, demo_accounts

PASSWORD = "a-long-password"
DEMO_PASSWORD = demo_accounts.PASSWORD
ALICE = demo_accounts.ALICE
BOB = demo_accounts.BOB
CAROL = demo_accounts.CAROL
DAN = demo_accounts.DAN
ADMIN = demo_accounts.ADMIN
BOT = demo_accounts.BOT
FLAGGED = demo_accounts.FLAGGED
CLIENT_ID = security.CLIENT_ID
LOOPBACK = security.LOOPBACK_REDIRECT
VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
CHALLENGE = base64.urlsafe_b64encode(hashlib.sha256(VERIFIER.encode()).digest()).decode().rstrip("=")
HOST = "localhost"

ID_PRIVATE = ("MEECAQAwEwYHKoZIzj0CAQYIKoZIzj0DAQcEJzAlAgEBBCA+cgwhxC0w35Hc"
              "yMmVWGYL/gzzYdopjf076fYLCMevew==")
ID_PUBLIC = ("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE6mmSTMk3o4Wyv4aajmhn"
             "irxsRZ44N+A+Ggqoqt4RU474gaGUh3LjD5d9kAkGBh2fWfVQ3wUzaFDB/1NTe6qsvQ==")
PRE = [
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEaikjMmq5FjqzWcn/BaUxt/a8h6dyUy/wdyZoLCUysfrE"
    "QEMeQBGq/pnoyhTPu4wutcB/WedqUFPQ5YToe0QZHg==",
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE0ibZeHK/8+xCnv06AbiJAQRRIQqMmrdticrBxnjZsB/N"
    "8eWgZYb5S8oIzRIULsjDX7pE64ibITzKtTA/YYjGkg==",
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEJKs30j5f8PRr0dzUrr+znuT4POCRe7UQs11OWYY2qVCR"
    "LbdAfz32+e3shvzcmbj+/OPRUy+tx+ZHrO7Um4zY0g==",
]


# ---- the database, as a test reaches into it -----------------------------

def within(fn):
    """Calls ``fn(session)`` as a route's body would, and commits: a test
    that needs a step the API does not offer takes it through the service."""
    s = db.session()
    try:
        out = fn(s)
        s.commit()
        return out
    finally:
        s.close()


def sql(statement, **params):
    """A statement of the test's own, committed."""
    return within(lambda s: s.execute(text(statement), params))


def rows(statement, **params):
    s = db.session()
    try:
        return [tuple(r) for r in s.execute(text(statement), params).all()]
    finally:
        s.close()


# ---- People ---------------------------------------------------------------

def user(name):
    """``People.user``: an account of the test's own, its phone verified."""
    def make(s):
        username = accounts.register(s, {"email": name + "@test.example", "password": PASSWORD,
                                         "displayName": name, "phone": "+15550111"})["username"]
        accounts.mark_phone_verified(s, username)
        return username
    return within(make)


def admin(name):
    username = user(name)
    within(lambda s: accounts.set_roles(s, ADMIN, username, True))
    return username


# ---- requests -------------------------------------------------------------

def headers(username):
    return {"Authorization": "Bearer " + security.access_token(username, "openid profile")}


def bearer(token):
    return {"Authorization": "Bearer " + token}


def _auth(who, token):
    return bearer(token) if token else headers(who) if who else {}


def get(client, path, who=None, token=None):
    return client.get(path, headers=_auth(who, token))


def send(client, method, path, who=None, body=None, token=None):
    """A request with a JSON body (a string is sent as it is)."""
    data = "" if body is None else body if isinstance(body, str) else json.dumps(body)
    return client.open(path, method=method, data=data, content_type="application/json",
                       headers=_auth(who, token))


def post(client, path, who=None, body=None, token=None):
    return send(client, "POST", path, who, body, token)


def put(client, path, who=None, body=None, token=None):
    return send(client, "PUT", path, who, body, token)


def delete(client, path, who=None, token=None):
    return client.delete(path, headers=_auth(who, token))


def ok(response):
    assert response.status_code == 200, (response.status_code, response.get_data(as_text=True))
    return json.loads(response.get_data(as_text=True))


def status_of(response):
    return response.status_code


def number(obj, field):
    value = obj.get(field)
    return int(value) if isinstance(value, (int, float)) and not isinstance(value, bool) else -1


# ---- SignIn ---------------------------------------------------------------

def session(client, username, password):
    """The ``CN1SESSION`` cookie of a sign-in, None when it is refused."""
    r = client.post("/login", data={"username": username, "password": password}, headers={"Host": HOST})
    if r.status_code != 200:
        return None
    for value in r.headers.getlist("Set-Cookie"):
        if value.startswith("CN1SESSION="):
            return value.split(";")[0][len("CN1SESSION="):]
    return None


def tokens(client, username, password):
    """The installed app's sign-in: password, code with PKCE, tokens."""
    cookie = session(client, username, password)
    assert cookie is not None, "could not sign in as " + username
    r = client.get("/oauth2/authorize", query_string={
        "response_type": "code", "client_id": CLIENT_ID, "redirect_uri": LOOPBACK, "scope": "openid profile",
        "state": "s-1", "nonce": "n-1", "code_challenge": CHALLENGE, "code_challenge_method": "S256"},
        headers={"Host": HOST, "Cookie": "CN1SESSION=" + cookie})
    assert r.status_code == 302, r.status_code
    code = parse_qs(urlparse(r.headers["Location"]).query)["code"][0]
    answer = client.post("/oauth2/token", data={"grant_type": "authorization_code", "code": code,
                                                "redirect_uri": LOOPBACK, "code_verifier": VERIFIER,
                                                "client_id": CLIENT_ID}, headers={"Host": HOST})
    return json.loads(answer.get_data(as_text=True))


def token(client, username, password):
    return tokens(client, username, password)["access_token"]


# ---- Chat -----------------------------------------------------------------

def b64(data):
    return base64.b64encode(data).decode("ascii")


def sign(private_b64, signed_b64):
    from java.com.codename1.backend import Crypto
    return b64(bytes(Crypto.sign(Crypto.ES256, base64.b64decode(private_b64), base64.b64decode(signed_b64))))


def registration(signed_key, signed_over):
    return {"name": "Test phone", "platform": "simulator", "identityKey": ID_PUBLIC,
            "signedPreKey": {"id": 1, "publicKey": signed_key, "signature": sign(ID_PRIVATE, signed_over)},
            "oneTimePreKeys": [{"id": 1, "publicKey": PRE[1]}, {"id": 2, "publicKey": PRE[2]}]}


def device(client, username):
    return ok(post(client, "/api/devices", username, registration(PRE[0], PRE[0])))["id"]


def conversation(client, owner, kind, title, *members):
    return ok(post(client, "/api/conversations", owner,
                   {"kind": kind, "title": title, "members": list(members)}))["id"]


def sealed(device_id):
    return b64(("sealed for " + device_id).encode("utf-8"))


def copy(username, device_id):
    return {"username": username, "deviceId": device_id, "header": "h:" + device_id,
            "ciphertext": sealed(device_id)}


def send_message(client, username, device_id, conversation_id, client_id, copies):
    return ok(post(client, "/api/messages", username, {
        "conversationId": conversation_id, "senderDevice": device_id, "clientId": client_id,
        "kind": "MESSAGE", "copies": copies, "plaintext": ""}))


def say(client, username, device_id, conversation_id, client_id, text_):
    return ok(post(client, "/api/messages", username, {
        "conversationId": conversation_id, "senderDevice": device_id, "clientId": client_id,
        "kind": "MESSAGE", "copies": [], "plaintext": text_}))


def envelopes(client, username, device_id):
    return ok(get(client, "/api/messages/" + device_id + "?limit=100", username))["envelopes"]


def text_of(envelope):
    data = envelope.get("ciphertext")
    return None if data is None else base64.b64decode(data).decode("utf-8")


def await_message(client, username, device_id, sender):
    until = time.time() + 5
    while time.time() < until:
        for each in envelopes(client, username, device_id):
            if each.get("sender") == sender and each.get("kind") == "MESSAGE":
                return each
        time.sleep(0.1)
    return None


# ---- push -----------------------------------------------------------------

def pythonic(value):
    """A Java value from the recording push sender, as Python data."""
    import jpype
    if value is None:
        return None
    if isinstance(value, jpype.JObject):
        if isinstance(value, jpype.JClass("java.util.Map")):
            return {str(k): pythonic(value.get(k)) for k in value.keySet()}
        if isinstance(value, jpype.JClass("java.util.List")):
            return [pythonic(v) for v in value]
        if isinstance(value, jpype.JClass("java.lang.Boolean")):
            return bool(value.booleanValue())
        if isinstance(value, jpype.JClass("java.lang.Number")):
            return value.doubleValue() if "Double" in str(value.getClass()) else int(value.longValue())
    if isinstance(value, (bool, int, float)):
        return value
    return str(value)


def pushes_to(token):
    """What the recording sender was sent for the device ``token``: the
    notifications' maps, oldest first."""
    from parley.push import sender
    return [pythonic(each.message()) for each in sender.sender().sentTo(token)]


def register_push(client, username, token, platform):
    ok(post(client, "/api/account/push", username, {"provider": "fcm", "token": token, "platform": platform}))
