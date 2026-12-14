#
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
"""``SettingsTest``: what someone changes about their own account: how the app
behaves for them, who they are, their password, and whether they have an
account at all."""
import api
from plaza.account import demo_accounts


def test_preferences_are_saved_and_read_back(client):
    who = api.member("prefers")
    first = api.ok(api.get(client, "/api/account/preferences", who))
    assert first["language"] == "en"
    assert first["theme"] == "system"
    assert first["notifyReplies"] is True
    assert first["privateAccount"] is False
    assert first["showSensitive"] is False
    wanted = {"language": "he", "theme": "dark", "notifyReplies": False, "notifyReactions": True,
              "notifyFollows": False, "notifyMentions": True, "privateAccount": True, "showSensitive": True}
    api.ok(api.put(client, "/api/account/preferences", who, wanted))
    saved = api.ok(api.get(client, "/api/account/preferences", who))
    assert saved["language"] == "he"
    assert saved["theme"] == "dark"
    assert saved["notifyReplies"] is False
    assert saved["notifyReactions"] is True
    assert saved["notifyFollows"] is False
    assert saved["notifyMentions"] is True
    assert saved["privateAccount"] is True
    assert saved["showSensitive"] is True
    assert api.ok(api.get(client, "/api/me", who))["language"] == "he"
    # Each is one of the values it can take, or it is refused whole.
    for wrong in ({"language": "xx"}, {"theme": "neon"}):
        assert api.put(client, "/api/account/preferences", who, wrong).status_code == 400, wrong
    again = api.ok(api.get(client, "/api/account/preferences", who))
    assert again["language"] == "he" and again["theme"] == "dark"


def test_a_profile_is_saved_and_read_back(client):
    who = api.member("profiled")
    first = api.ok(api.get(client, "/api/account/profile", who))
    assert first["name"] == "profiled" and first["bio"] == ""
    made = api.ok(api.put(client, "/api/account/profile", who, {
        "name": "Pat Profiled", "bio": "Hello there", "avatar": "", "website": "https://pat.example"}))
    assert made["displayName"] == "Pat Profiled" and made["bio"] == "Hello there"
    saved = api.ok(api.get(client, "/api/account/profile", who))
    assert saved["name"] == "Pat Profiled"
    assert saved["bio"] == "Hello there"
    assert saved["website"] == "https://pat.example"
    assert api.put(client, "/api/account/profile", who, {"name": "", "bio": "x"}).status_code == 400
    # A bio has a length.
    assert api.put(client, "/api/account/profile", who, {"name": "Pat", "bio": "x" * 281}).status_code == 400


def test_a_password_is_changed_by_whoever_knows_the_old_one(client):
    who = api.member("rekeyed")
    assert api.post(client, "/api/account/password", who, {
        "current": "not-the-password", "replacement": "another-long-one"}).status_code == 403
    assert api.post(client, "/api/account/password", who, {
        "current": api.PASSWORD, "replacement": "short"}).status_code == 400
    made = api.ok(api.post(client, "/api/account/password", who, {
        "current": api.PASSWORD, "replacement": "another-long-one"}))
    assert made["username"] == who
    assert api.session(client, who, api.PASSWORD) is None
    assert api.session(client, who, "another-long-one") is not None


def refresh(client, token):
    return client.post("/oauth2/token", data={"grant_type": "refresh_token", "refresh_token": token,
                                              "client_id": api.CLIENT_ID}, headers={"Host": api.HOST})


def test_a_changed_password_signs_the_other_devices_out(client):
    who = api.member("two-devices")
    phone = api.tokens(client, who, api.PASSWORD)
    tablet = api.tokens(client, who, api.PASSWORD)
    api.ok(api.post(client, "/api/account/password", token=phone["access_token"], extra={"Host": api.HOST},
                    body={"current": api.PASSWORD, "replacement": "another-long-one"}))
    # The tablet's refresh token asked for no password, and would have gone on
    # working for whoever held the tablet.
    assert refresh(client, tablet["refresh_token"]).status_code == 400
    # The device the password was changed on stays signed in.
    assert refresh(client, phone["refresh_token"]).status_code == 200


def test_an_account_is_closed_for_good(client):
    who = api.member("leaving")
    token = api.token(client, who, api.PASSWORD)
    # Not on the strength of a token: the password is asked for again.
    assert api.post(client, "/api/account/delete", who).status_code == 400
    assert api.post(client, "/api/account/delete", who, {}).status_code == 403
    assert api.post(client, "/api/account/delete", who, {"password": "not-the-password"}).status_code == 403
    assert api.get(client, "/api/me", who).status_code == 200
    made = api.ok(api.post(client, "/api/account/delete", who, {"password": api.PASSWORD}))
    assert made["username"] == who
    # Gone: the token, the password, and the account an admin would look up.
    assert api.get(client, "/api/me", token=token, extra={"Host": api.HOST}).status_code == 401
    assert api.session(client, who, api.PASSWORD) is None
    assert api.get(client, "/api/admin/users/" + who, demo_accounts.ADMIN).status_code == 404
    # And the address is retired with it. What the account posted is kept under
    # it, so whoever registered it next would be handed that.
    assert api.post(client, "/api/account/register", body={
        "email": who, "password": api.PASSWORD, "displayName": "Somebody else",
        "phone": "+15550112"}).status_code == 409
    # An admin's account is not closed this way.
    assert api.post(client, "/api/account/delete", demo_accounts.ADMIN,
                    {"password": demo_accounts.PASSWORD}).status_code == 409
