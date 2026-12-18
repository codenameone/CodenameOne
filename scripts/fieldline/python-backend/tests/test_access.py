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
"""``AccessTest``: who reaches which part of the API."""
from api import DEMO_PASSWORD, DISPATCHER, PASSWORD, TECHNICIAN, get, ok, post, technician, token

from fieldline.live import live_tickets


def test_each_role_reaches_its_own_part_of_the_api(client):
    tech = token(client, TECHNICIAN, DEMO_PASSWORD)
    dispatcher = token(client, DISPATCHER, DEMO_PASSWORD)
    me = ok(get(client, "/api/me", token=tech))
    assert me["technician"] is True and me["dispatcher"] is False
    assert ok(get(client, "/api/my/day", token=tech))["me"]["name"] == "Dana Okafor"
    assert get(client, "/api/dispatch/board?day=0&days=5", token=tech).status_code == 403
    assert len(ok(get(client, "/api/dispatch/board?day=0&days=5", token=dispatcher))["technicians"]) == 12
    # A dispatcher is not on the crew, so has no day of their own.
    assert get(client, "/api/my/day", token=dispatcher).status_code == 403


def test_a_new_account_is_a_technician_on_the_crew(client):
    username = technician("newcomer")
    mine = token(client, username, PASSWORD)
    assert len(ok(get(client, "/api/my/availability", token=mine))["week"]) == 5
    assert get(client, "/api/dispatch/runs", token=mine).status_code == 403


def test_a_live_ticket_is_good_once(client):
    tech = token(client, TECHNICIAN, DEMO_PASSWORD)
    assert post(client, "/api/live/ticket").status_code == 401
    issued = ok(post(client, "/api/live/ticket", token=tech))
    assert issued["expiresInSeconds"] == 30
    assert live_tickets.redeem(issued["ticket"]) == TECHNICIAN
    assert live_tickets.redeem(issued["ticket"]) is None
    assert live_tickets.redeem("not-a-ticket") is None


def test_places_are_found_through_the_server(client):
    tech = token(client, TECHNICIAN, DEMO_PASSWORD)
    assert get(client, "/api/geo/search?q=pioneer&lat=45.52&lng=-122.68").status_code == 401
    found = ok(get(client, "/api/geo/search?q=PIONEER&lat=45.52&lng=-122.68", token=tech))
    assert found[0]["name"] == "Pioneer Courthouse Square"
    # Too little to search for.
    assert ok(get(client, "/api/geo/search?q=pi&lat=45.52&lng=-122.68", token=tech)) == []
    here = ok(get(client, "/api/geo/reverse?lat=45.5290&lng=-122.6766", token=tech))
    assert here["name"] == "Union Station"
    assert here["lat"] == 45.5290
