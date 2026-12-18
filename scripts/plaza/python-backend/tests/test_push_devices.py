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
"""``PushDevicesTest``: the devices push notifications go to: how one is
registered, how many an account keeps, and what signing out and closing the
account forget."""
import pytest
from sqlalchemy import text as sql

import api
from plaza.account import accounts
from plaza.push import push_devices
from plaza.web import Status


def device(provider, token):
    return {"provider": provider, "token": token, "platform": "and"}


def register(client, username, provider, token):
    api.ok(api.post(client, "/api/account/push", username, device(provider, token)))


def count(query, value):
    def run(s):
        return s.execute(sql(query), {"v": value}).scalar()
    return api.within(run)


def tokens(token):
    return count("SELECT COUNT(*) FROM push_device WHERE token = :v", token)


def devices(username):
    return count("SELECT COUNT(*) FROM push_device WHERE username = :v", username)


def set_updated(token, at):
    def run(s):
        s.execute(sql("UPDATE push_device SET updated_at = :at WHERE token = :t"), {"at": at, "t": token})
    api.within(run)


def test_a_device_is_registered_in_the_providers_own_spelling(client):
    member = api.member("push-reg-member")
    made = api.ok(api.post(client, "/api/account/push", member, device("gcm", "reg-token-1")))
    assert made["provider"] == "fcm"
    assert made["token"] == "reg-token-1"
    # An alias is the same device, not a second one.
    api.ok(api.post(client, "/api/account/push", member, device("fcm", "reg-token-1")))
    assert api.post(client, "/api/account/push", member, device("pigeon", "reg-token-2")).status_code == 400
    assert api.post(client, "/api/account/push", member, device("apns", " ")).status_code == 400


def test_a_token_taken_from_another_account_still_respects_the_cap(client):
    full = api.member("push-cap-full")
    other = api.member("push-cap-other")
    for i in range(8):
        register(client, full, "fcm", "cap-full-" + str(i))
    assert devices(full) == 8
    # Make one device clearly the one heard from longest ago.
    set_updated("cap-full-3", 1)
    register(client, other, "fcm", "cap-moving-phone")
    register(client, full, "fcm", "cap-moving-phone")
    assert devices(full) == 8
    assert devices(other) == 0
    assert tokens("cap-full-3") == 0
    assert tokens("cap-moving-phone") == 1


def test_a_closed_account_registers_no_device(client):
    """A registration that reaches the database after the account was closed is
    refused, and leaves no device behind: the profile it holds first is gone.
    This is the order a registration authorized just before the closure and run
    just after it would see."""
    member = api.member("push-gone-member")
    api.within(lambda s: accounts.close(s, member, api.PASSWORD))
    with pytest.raises(Status) as refused:
        api.within(lambda s: push_devices.register(s, member, {"provider": "fcm", "token": "gone-member-phone",
                                                               "platform": "and"}))
    assert refused.value.code == 404
    assert tokens("gone-member-phone") == 0
    assert devices(member) == 0


def test_each_new_device_of_a_full_account_replaces_the_oldest(client):
    """Registrations one after another for a full account each make their own
    room, oldest first. Taken together, the registrations wait for one another
    behind the account's profile row, so this is also what two of them sent at
    once come to."""
    full = api.member("push-cap2-full")
    for i in range(8):
        api.within(lambda s, i=i: push_devices.register(s, full, {"provider": "fcm",
                                                                  "token": "cap2-full-" + str(i),
                                                                  "platform": "and"}))
    set_updated("cap2-full-5", 1)
    set_updated("cap2-full-2", 2)
    api.within(lambda s: push_devices.register(s, full, {"provider": "fcm", "token": "cap2-new-a",
                                                         "platform": "and"}))
    api.within(lambda s: push_devices.register(s, full, {"provider": "apns", "token": "cap2-new-b",
                                                         "platform": "ios"}))
    assert devices(full) == 8
    assert tokens("cap2-full-5") == 0
    assert tokens("cap2-full-2") == 0
    assert tokens("cap2-new-a") == 1
    assert tokens("cap2-new-b") == 1


def test_signing_out_forgets_only_ones_own_device(client):
    first = api.member("push-ams-first")
    second = api.member("push-ams-second")
    register(client, first, "fcm", "ams-shared-phone")
    register(client, second, "fcm", "ams-shared-phone")
    register(client, first, "fcm", "ams-first-tablet")
    # The phone belongs to whoever signed in on it last.
    assert devices(first) == 1
    assert devices(second) == 1
    api.ok(api.post(client, "/api/account/push/remove", first, device("fcm", "ams-shared-phone")))
    assert devices(second) == 1
    # Closing the account forgets every device it had.
    member = api.member("push-ams-closing")
    register(client, member, "apns", "ams-closing-phone")
    api.within(lambda s: accounts.close(s, member, api.PASSWORD))
    assert devices(member) == 0
    assert devices(second) == 1
