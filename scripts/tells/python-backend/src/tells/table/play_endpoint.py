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
"""``PlayEndpoint``: ``PlayApi``'s routes -- a ticket for the table socket,
and inviting a friend to a private table."""
from flask import Blueprint

from java.com.codename1.backend.push import PushNotification, PushTarget
from java.java.util import ArrayList

from tells.account import accounts
from tells.friends import friends
from tells.push import broadcasts, push_devices
from tells.table import table_tickets
from tells.web import Status, body, caller, endpoint, string

bp = Blueprint("play", __name__)


@bp.route("/api/play/ticket", methods=["POST"])
@endpoint()
def ticket(s):
    return table_tickets.issue(s, caller())


@bp.route("/api/play/invite", methods=["POST"])
@endpoint()
def invite(s):
    me = caller()
    b = body()
    friend = None if b is None else string(b, "friend")
    code = None if b is None else string(b, "code")
    if friend is None or code is None or len(code) != 6:
        raise Status(400, "Name a friend and a table code")
    if not any(f["username"] == friend for f in friends.list_of(s, me)):
        raise Status(404, "Not one of your friends")
    targets = ArrayList()
    for provider, token in push_devices.targets_of(s, friend):
        targets.add(PushTarget.of(provider, token))
    if not targets.isEmpty():
        name = accounts.describe(s, me)["displayName"]
        broadcasts.sender().send(targets, PushNotification.builder().id("invite-" + code)
                                 .title("Pull up a chair")
                                 .body(name + " saved you a seat. Table " + code + ".")
                                 .collapseKey("invite").ttlSeconds(30 * 60)
                                 .data("screen", "table").data("code", code).build(), None)
    # InviteDto(friend, code)
    return {"friend": friend, "code": code}
