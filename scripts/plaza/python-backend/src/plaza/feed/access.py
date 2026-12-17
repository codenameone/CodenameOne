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
"""``Access``: who may see what -- following, friendship, private accounts
and group membership, answered once per author for one request."""
from plaza.domain import Follow, GroupMember, Preference

ACCEPTED = "ACCEPTED"
PUBLIC = "PUBLIC"
FOLLOWERS = "FOLLOWERS"
FRIENDS = "FRIENDS"
LIVE = "live"
DELETED = "deleted"
HIDDEN = "hidden"


def reader(s, name, staff):
    return Reader(s, "" if name is None else name, staff)


class Reader:
    def __init__(self, s, name, staff):
        self.s = s
        self.name = name
        self.staff = staff
        self._following = {}
        self._followed_by = {}
        self._privates = {}
        self._joined = {}

    def signed_in(self):
        return len(self.name) > 0

    def follows(self, author):
        known = self._following.get(author)
        if known is None:
            row = self.s.get(Follow, self.name + ":" + author) if self.signed_in() else None
            known = row is not None and row.state == ACCEPTED
            self._following[author] = known
        return known

    def followed_by(self, author):
        known = self._followed_by.get(author)
        if known is None:
            row = self.s.get(Follow, author + ":" + self.name) if self.signed_in() else None
            known = row is not None and row.state == ACCEPTED
            self._followed_by[author] = known
        return known

    def friend_of(self, author):
        return self.follows(author) and self.followed_by(author)

    def private_account(self, author):
        known = self._privates.get(author)
        if known is None:
            row = self.s.get(Preference, author)
            known = row is not None and bool(row.private_account)
            self._privates[author] = known
        return known

    def in_group(self, group_id):
        known = self._joined.get(group_id)
        if known is None:
            known = self.signed_in() and self.s.get(GroupMember, group_id + ":" + self.name) is not None
            self._joined[group_id] = known
        return known

    def visibilities_of(self, author):
        out = []
        if self.private_account(author) and not self.follows(author):
            return out
        out.append(PUBLIC)
        if self.follows(author):
            out.append(FOLLOWERS)
            if self.followed_by(author):
                out.append(FRIENDS)
        return out

    def can_see(self, post):
        author = post.author
        if self.staff or (self.signed_in() and self.name == author):
            return True
        if self.private_account(author) and not self.follows(author):
            return False
        visibility = post.visibility
        if visibility == FOLLOWERS:
            return self.follows(author)
        if visibility == FRIENDS:
            return self.friend_of(author)
        return len(post.group_id) == 0 or visibility == PUBLIC or self.in_group(post.group_id)
