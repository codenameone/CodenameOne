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
"""``AccountCleanup``: everything an account owns, removed when it closes."""
from sqlalchemy import delete, select, update

from plaza.domain import (ContentReport, Follow, GroupMember, InboxEntry, LiveTicket, Media, Notification,
                          PhoneCode, Post, PostComment, Preference, PushDevice, Reaction, ReactionCount,
                          SavedPost, SocialGroup)
from plaza.feed import cdn_purger


def remove_everything_of(s, username):
    for model in (Preference, PhoneCode, LiveTicket, PushDevice):
        s.execute(delete(model).where(model.username == username))
    purge = []
    for post in list(s.scalars(select(Post).where(Post.author == username))):
        if post.state != "deleted":
            post.state = "deleted"
            purge.append("post-" + post.id)
    s.flush()
    for answer in list(s.scalars(select(PostComment).where(PostComment.author == username))):
        if answer.state == "live":
            answer.state = "deleted"
            s.execute(update(Post).where(Post.id == answer.post_id).values(comments=Post.comments - 1))
            key = "post-" + answer.post_id
            if key not in purge:
                purge.append(key)
    s.flush()
    for r in list(s.scalars(select(Reaction).where(Reaction.username == username))):
        key = r.post_id + ":" + r.kind
        if s.get(ReactionCount, key) is not None:
            s.execute(update(ReactionCount).where(ReactionCount.id == key).values(total=ReactionCount.total - 1))
        s.execute(update(Post).where(Post.id == r.post_id).values(reactions=Post.reactions - 1))
        s.execute(update(Post).where(Post.id == r.post_id)
                  .values(score=Post.score + (1 if r.kind == "down" else -1)))
    s.execute(delete(Reaction).where(Reaction.username == username))
    s.execute(delete(Follow).where(Follow.follower == username))
    s.execute(delete(Follow).where(Follow.followee == username))
    s.execute(delete(InboxEntry).where(InboxEntry.username == username))
    s.execute(delete(SavedPost).where(SavedPost.username == username))
    for m in list(s.scalars(select(GroupMember).where(GroupMember.username == username))):
        s.execute(update(SocialGroup).where(SocialGroup.id == m.group_id).values(members=SocialGroup.members - 1))
    s.execute(delete(GroupMember).where(GroupMember.username == username))
    s.execute(delete(Notification).where(Notification.username == username))
    s.execute(delete(Notification).where(Notification.actor == username))
    s.execute(delete(ContentReport).where(ContentReport.reporter == username))
    s.execute(delete(Media).where(Media.owner == username))
    s.expire_all()
    if purge:
        cdn_purger.purge(purge)
