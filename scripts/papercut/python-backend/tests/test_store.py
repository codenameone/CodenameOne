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
"""``StoreReceipts`` against stand-ins for Apple's and Google's servers,
reached over HTTP by the backend's ``Web`` client as in production."""
import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

import pytest

from papercut.shop import receipts

SECRET = "shared-secret"
BUNDLE = "com.example.papercut"


class _Stores(BaseHTTPRequestHandler):
    seen = []

    def log_message(self, *args):
        pass

    def _answer(self, body, status=200):
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        sent = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        _Stores.seen.append((self.path, sent))
        if sent.get("password") != SECRET:
            return self._answer({"status": 21004})
        receipt = sent["receipt-data"]
        if self.path == "/production" and receipt.startswith("sandbox"):
            return self._answer({"status": 21007})
        bundle = "com.other.app" if receipt.endswith("other-app") else BUNDLE
        return self._answer({"status": 0, "receipt": {"bundle_id": bundle, "in_app": [
            {"product_id": "coins-500", "transaction_id": "1000000001"}]}})

    def do_GET(self):
        _Stores.seen.append((self.path, self.headers.get("Authorization")))
        if self.headers.get("Authorization") != "Bearer play-token":
            return self._answer({"error": "unauthorized"}, 401)
        if self.path.endswith("/tokens/cancelled-token"):
            return self._answer({"purchaseState": 1, "orderId": "GPA.1"})
        return self._answer({"purchaseState": 0, "orderId": "GPA.3372-5550"})


@pytest.fixture(scope="module")
def store():
    server = HTTPServer(("127.0.0.1", 0), _Stores)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    base = "http://127.0.0.1:%d" % server.server_address[1]
    s = receipts.Store(SECRET, BUNDLE, "com.example.papercut", "play-token")
    s.apple_production = base + "/production"
    s.apple_sandbox = base + "/sandbox"
    s.google = base + "/play/"
    yield s
    server.shutdown()


def test_apple_confirms_the_purchase_it_issued_and_retries_a_sandbox_receipt(store):
    del _Stores.seen[:]
    assert store.verify("itunes", "coins-500", "1000000001", "real-receipt") == "itunes:1000000001"
    assert _Stores.seen[0] == ("/production", {"receipt-data": "real-receipt", "password": SECRET,
                                               "exclude-old-transactions": True})
    assert store.verify("itunes", "coins-500", "1000000001", "sandbox-receipt") == "itunes:1000000001"
    assert [p for p, _ in _Stores.seen[1:]] == ["/production", "/sandbox"]


def test_apple_refuses_another_product_transaction_or_app(store):
    assert store.verify("itunes", "coins-1200", "1000000001", "real-receipt") is None
    assert store.verify("itunes", "coins-500", "1000000002", "real-receipt") is None
    assert store.verify("itunes", "coins-500", None, "real-receipt") is None
    assert store.verify("itunes", "coins-500", "1000000001", "receipt-of-other-app") is None


def test_play_confirms_a_purchased_token_with_the_service_account(store):
    del _Stores.seen[:]
    assert store.verify("play", "coins-500", None, "purchase-token.1") == "play:GPA.3372-5550"
    assert _Stores.seen == [("/play/com.example.papercut/purchases/products/coins-500/tokens/purchase-token.1",
                             "Bearer play-token")]
    assert store.verify("play", "coins-500", None, "cancelled-token") is None


def test_play_never_puts_a_strange_token_in_the_path(store):
    del _Stores.seen[:]
    for bad in ("../../other", "a/b", "tok?x=1", "", None):
        assert store.verify("play", "coins-500", None, bad) is None
    assert store.verify("play", "../coins", None, "purchase-token") is None
    assert _Stores.seen == []


def test_an_unknown_store_proves_nothing(store):
    assert store.verify("simulator", "coins-500", "1", "r") is None


def test_settings_that_are_wrong_answer_503_and_never_grant(monkeypatch):
    from papercut import config
    from papercut.web import Status

    def chosen(**settings):
        monkeypatch.setattr(config, "get", lambda key, default="": settings.get(key, default))
        return receipts._choose()

    monkeypatch.setattr(config, "profile", lambda: "prod")
    monkeypatch.setattr(config, "is_development", lambda: False)
    for v in (chosen(), chosen(**{"papercut.iap.provider": "simulated"}), chosen(**{"papercut.iap.provider": "free"}),
              chosen(**{"papercut.iap.apple.secret": "s"})):
        assert isinstance(v, receipts.Misconfigured)
        with pytest.raises(Status) as refused:
            v.verify("itunes", "coins-500", "1", "r")
        assert refused.value.code == 503
    assert isinstance(chosen(**{"papercut.iap.apple.secret": "s", "papercut.iap.apple.bundle": "b"}), receipts.Store)
    assert isinstance(chosen(**{"papercut.iap.google.package": "p", "papercut.iap.google.token": "t"}), receipts.Store)
