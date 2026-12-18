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
"""``Notices``: the notifications a member is shown, and the frame sent
down the live connection when one is added."""
from plaza import clock, ids
from plaza.domain import Notification, Preference, Profile
from plaza.live import live_hub


def add(s, username, kind, actor, post_id, text):
    if username is None or len(username) == 0 or username == actor:
        return
    wanted = s.get(Preference, username)
    if wanted is not None and not _wants(wanted, kind):
        return
    body = "" if text is None else text
    body = body[:280] if len(body) > 280 else body
    row = Notification(id=ids.next_id(), username=username, kind=kind, actor="" if actor is None else actor,
                       post_id="" if post_id is None else post_id, body=body, created_at=clock.wall(), seen=0)
    s.add(row)
    s.flush()
    frame = {"type": "notification", "kind": kind, "actor": row.actor, "postId": row.post_id, "body": row.body}
    shown = row.actor
    if len(shown) > 0:
        profile = s.get(Profile, shown)
        if profile is not None and profile.display_name is not None:
            shown = profile.display_name
    frame["actorName"] = shown
    live_hub.to_user(username, frame)


def _wants(p, kind):
    if kind == "reaction":
        return bool(p.notify_reactions)
    if kind == "reply" or kind == "repost":
        return bool(p.notify_replies)
    if kind == "mention":
        return bool(p.notify_mentions)
    if kind == "follow":
        return bool(p.notify_follows)
    return True
