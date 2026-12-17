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
"""``CityTest``: city runs. The server builds the level from the route the
result carries and verifies the run on it, with no map of its own."""
import api
import runs
from api import get, ok, post

from java.com.codenameone.examples.dash.rules import CityRoute, Content


def _route():
    return (CityRoute("Old Harbour").leg(420, CityRoute.STRAIGHT, "Quay Street")
            .leg(380, CityRoute.LEFT, "Rope Walk").leg(500, CityRoute.RIGHT, "Lantern Avenue"))


def test_a_city_run_is_verified_on_the_route_it_carries_and_has_its_own_board(client):
    who = api.player("city-runner")
    r = _route()
    level = r.level()
    # The app's seed for a route: its content hash, the same every time.
    run = runs.bot(level, Content.catalog(), int(level.contentHash()), 99)
    out = ok(post(client, "/api/forge/results", who, {"replay": run, "city": str(r.encode())}))
    assert out["levelId"] == str(level.id)
    assert out["score"] > 0
    board = ok(get(client, "/api/scores?level=%s&board=all&limit=10" % level.id, who))
    assert len(board) == 1
    # An easier route under the same run is another level: refused.
    easier = CityRoute("Old Harbour").leg(1300, CityRoute.STRAIGHT, "Quay Street")
    assert post(client, "/api/forge/results", who, {"replay": run, "city": str(easier.encode())}).status_code == 400
    # A city run without its route cannot be checked.
    assert post(client, "/api/forge/results", who, {"replay": run}).status_code == 400
