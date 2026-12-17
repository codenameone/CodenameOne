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

"""``SettingsTest``: preferences, profile, password, closing an account."""
import api
from api import ADMIN, DEMO_PASSWORD, PASSWORD, get, ok, post, put


def test_preferences_are_saved_and_read_back(client):
    who = api.user("prefers")
    first = ok(get(client, "/api/account/preferences", who))
    assert first["theme"] == "system"
    assert first["readReceipts"] is True
    assert first["lastSeen"] == "everyone"
    assert first["disappearingSeconds"] == 0
    wanted = {"language": "he", "theme": "dark", "notifyMessages": True, "notifyGroups": False,
              "notifyCalls": True, "readReceipts": False, "typingIndicators": False, "lastSeen": "contacts",
              "profilePhoto": "nobody", "disappearingSeconds": 86400, "screenSecurity": True, "appLock": True}
    assert ok(put(client, "/api/account/preferences", who, wanted))["language"] == "he"
    saved = ok(get(client, "/api/account/preferences", who))
    assert saved["theme"] == "dark"
    assert saved["notifyGroups"] is False
    assert saved["readReceipts"] is False
    assert saved["lastSeen"] == "contacts"
    assert saved["profilePhoto"] == "nobody"
    assert api.number(saved, "disappearingSeconds") == 86400
    assert saved["appLock"] is True
    assert ok(get(client, "/api/me", who))["language"] == "he"
    for each in ('{"language":"xx"}', '{"theme":"neon"}', '{"lastSeen":"friends"}', '{"disappearingSeconds":12}'):
        assert put(client, "/api/account/preferences", who, each).status_code == 400, each
    assert ok(get(client, "/api/account/preferences", who))["theme"] == "dark"


def test_a_profile_is_saved_and_read_back(client):
    who = api.user("profiled")
    assert ok(get(client, "/api/account/profile", who))["name"] == "profiled"
    assert ok(put(client, "/api/account/profile", who, '{"name":"Pat Profiled"}'))["displayName"] == "Pat Profiled"
    assert ok(get(client, "/api/account/profile", who))["name"] == "Pat Profiled"
    assert put(client, "/api/account/profile", who, '{"name":""}').status_code == 400


def test_a_password_is_changed_by_whoever_knows_the_old_one(client):
    who = api.user("rekeyed")
    assert post(client, "/api/account/password", who,
                {"current": "not-the-password", "replacement": "another-long-one"}).status_code == 403
    assert post(client, "/api/account/password", who,
                {"current": PASSWORD, "replacement": "short"}).status_code == 400
    assert ok(post(client, "/api/account/password", who,
                   {"current": PASSWORD, "replacement": "another-long-one"}))["username"] == who
    assert api.session(client, who, PASSWORD) is None
    assert api.session(client, who, "another-long-one") is not None


def test_a_changed_password_signs_the_other_devices_out(client):
    who = api.user("two-devices")
    phone = api.tokens(client, who, PASSWORD)
    tablet = api.tokens(client, who, PASSWORD)
    ok(post(client, "/api/account/password", token=phone["access_token"],
            body={"current": PASSWORD, "replacement": "another-long-one"}))
    refresh = {"grant_type": "refresh_token", "client_id": api.CLIENT_ID}
    assert client.post("/oauth2/token", data=dict(refresh, refresh_token=tablet["refresh_token"]),
                       headers={"Host": api.HOST}).status_code == 400
    assert client.post("/oauth2/token", data=dict(refresh, refresh_token=phone["refresh_token"]),
                       headers={"Host": api.HOST}).status_code == 200


def test_an_account_is_closed_for_good(client):
    who = api.user("leaving")
    friend = api.user("left-behind")
    token = api.token(client, who, PASSWORD)
    api.device(client, who)
    group = api.conversation(client, who, "GROUP", "Farewell", friend)
    direct = api.conversation(client, who, "DIRECT", "", friend)
    assert api.send(client, "POST", "/api/account/delete", who).status_code == 400
    assert post(client, "/api/account/delete", who, "{}").status_code == 403
    assert post(client, "/api/account/delete", who, {"password": "not-the-password"}).status_code == 403
    assert get(client, "/api/me", who).status_code == 200
    assert ok(post(client, "/api/account/delete", who, {"password": PASSWORD}))["username"] == who
    assert get(client, "/api/me", token=token).status_code == 401
    assert api.session(client, who, PASSWORD) is None
    assert get(client, "/api/admin/users/" + who, ADMIN).status_code == 404
    assert ok(get(client, "/api/conversations/" + group, friend))["myRole"] == "OWNER"
    assert get(client, "/api/conversations/" + direct, friend).status_code == 404
    assert post(client, "/api/account/register", body={
        "email": who, "password": PASSWORD, "displayName": "Somebody else", "phone": "+15550112"}).status_code == 409
    assert post(client, "/api/account/delete", ADMIN, {"password": DEMO_PASSWORD}).status_code == 409
