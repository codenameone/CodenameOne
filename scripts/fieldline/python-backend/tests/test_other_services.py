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
"""Other requests go on while one waits for a model or the geocoder. On
SQLite they take turns, and an answer may take a minute."""
import threading

import pytest
from api import DISPATCHER, get, ok, post

from fieldline.ai import claude_client
from fieldline.geo import geo

PHOTO = "iVBORw0KGgo="


@pytest.fixture
def service(app, monkeypatch):
    """A model and a geocoder that answer only once another request got its
    own answer; the statuses of those requests."""
    others = []

    def meanwhile():
        other = threading.Thread(
            target=lambda: others.append(get(app.test_client(), "/api/dispatch/technicians", DISPATCHER).status_code))
        other.start()
        other.join(10)
        if other.is_alive():
            others.append("waiting")

    class Service:
        def is_live(self):
            return True

        def model_name(self):
            return "test"

        def message(self, body):
            meanwhile()
            return {"stop_reason": "refusal", "content": []}

        def search(self, text, lat, lng):
            meanwhile()
            return []

        def reverse(self, lat, lng):
            meanwhile()
            return None

    there = Service()
    monkeypatch.setattr(claude_client, "client", lambda: there)
    monkeypatch.setattr(geo, "geocoder", lambda: there)
    return others


def _job(client):
    return ok(get(client, "/api/dispatch/board", DISPATCHER))["jobs"][0]["id"]


def test_while_the_assistant_waits_for_the_model(client, service):
    ok(post(client, "/api/assistant", DISPATCHER, {"message": "What is on today?"}))
    assert service == [200]


def test_while_a_photo_is_diagnosed(client, service):
    ok(post(client, "/api/jobs/" + _job(client) + "/photos", DISPATCHER,
            {"data": PHOTO, "mime": "image/png", "note": "Leaking"}))
    assert service == [200]


def test_while_a_report_is_drafted(client, service):
    ok(post(client, "/api/jobs/" + _job(client) + "/report", DISPATCHER))
    assert service == [200]


def test_while_an_address_is_looked_up(client, service):
    ok(get(client, "/api/geo/search?q=main+street", DISPATCHER))
    ok(get(client, "/api/geo/reverse?lat=40.7&lng=-74.0", DISPATCHER))
    assert service == [200, 200]
