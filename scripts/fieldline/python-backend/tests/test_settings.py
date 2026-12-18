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
"""``SettingsTest``: preferences, the profile, the password and closing
the account."""
from api import ADMIN, CLIENT_ID, DEMO_PASSWORD, PASSWORD, get, technician, ok, post, put, session, tokens


def test_preferences_are_saved_and_read_back(client):
    who = technician("prefers")
    first = ok(get(client, "/api/account/preferences", who))
    assert first["language"] == "en" and first["theme"] == "system"
    assert first["notifyScheduleChanges"] is True and first["aiAssist"] is True
    wanted = {"language": "he", "theme": "dark", "notifyAssignments": True, "notifyScheduleChanges": False,
              "calendarSync": True, "aiAssist": False}
    assert ok(put(client, "/api/account/preferences", who, wanted))["language"] == "he"
    saved = ok(get(client, "/api/account/preferences", who))
    assert saved["theme"] == "dark"
    assert saved["notifyScheduleChanges"] is False
    assert saved["calendarSync"] is True
    assert saved["aiAssist"] is False
    assert ok(get(client, "/api/me", who))["language"] == "he"
    # Each is one of the values it can take, or it is refused whole.
    for wrong in ({"language": "xx"}, {"theme": "neon"}):
        assert put(client, "/api/account/preferences", who, wrong).status_code == 400, wrong
    assert ok(get(client, "/api/account/preferences", who))["theme"] == "dark"


def test_a_profile_is_saved_and_read_back(client):
    who = technician("profiled")
    assert ok(get(client, "/api/account/profile", who))["name"] == "profiled"
    saved = ok(put(client, "/api/account/profile", who, {"name": "Pat Profiled", "phone": "+1 555 010 3333"}))
    assert saved["displayName"] == "Pat Profiled"
    profile = ok(get(client, "/api/account/profile", who))
    assert profile["name"] == "Pat Profiled" and profile["phone"] == "+15550103333"
    # The crew sees the new name too.
    me = ok(get(client, "/api/my/day", who))["me"]
    assert me["name"] == "Pat Profiled" and me["initials"] == "PP"
    assert put(client, "/api/account/profile", who, {"name": ""}).status_code == 400


def test_a_password_is_changed_by_whoever_knows_the_old_one(client):
    who = technician("rekeyed")
    assert post(client, "/api/account/password", who,
                {"current": "not-the-password", "replacement": "another-long-one"}).status_code == 403
    assert post(client, "/api/account/password", who,
                {"current": PASSWORD, "replacement": "short"}).status_code == 400
    changed = ok(post(client, "/api/account/password", who, {"current": PASSWORD, "replacement": "another-long-one"}))
    assert changed["username"] == who
    assert session(client, who, PASSWORD) is None
    assert session(client, who, "another-long-one") is not None


def test_a_changed_password_signs_the_other_devices_out(client):
    who = technician("two-devices")
    phone = tokens(client, who, PASSWORD)
    tablet = tokens(client, who, PASSWORD)
    assert post(client, "/api/account/password", body={"current": PASSWORD, "replacement": "another-long-one"},
                token=phone["access_token"]).status_code == 200
    # The tablet's refresh token asked for no password, and would have gone
    # on working for whoever held the tablet.
    assert client.post("/oauth2/token", data={"grant_type": "refresh_token", "client_id": CLIENT_ID,
                                              "refresh_token": tablet["refresh_token"]}).status_code == 400
    # The device the password was changed on stays signed in.
    assert client.post("/oauth2/token", data={"grant_type": "refresh_token", "client_id": CLIENT_ID,
                                              "refresh_token": phone["refresh_token"]}).status_code == 200


def test_an_account_is_closed_for_good(client):
    who = technician("leaving")
    token = tokens(client, who, PASSWORD)["access_token"]
    # Not on the strength of a token: the password is asked for again.
    assert post(client, "/api/account/delete", who).status_code == 400
    assert post(client, "/api/account/delete", who, {}).status_code == 403
    assert post(client, "/api/account/delete", who, {"password": "not-the-password"}).status_code == 403
    assert get(client, "/api/me", who).status_code == 200
    assert ok(post(client, "/api/account/delete", who, {"password": PASSWORD}))["username"] == who
    assert get(client, "/api/me", token=token).status_code == 401
    assert session(client, who, PASSWORD) is None
    # And the address is retired with it.
    assert post(client, "/api/account/register", body={"email": who, "password": PASSWORD,
                                                       "displayName": "Somebody else",
                                                       "phone": "+15550112"}).status_code == 409
    # An admin's account is not closed this way.
    assert post(client, "/api/account/delete", ADMIN, {"password": DEMO_PASSWORD}).status_code == 409
