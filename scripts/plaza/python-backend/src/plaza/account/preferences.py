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

"""``Preferences``: language, theme, notifications and privacy."""
from plaza import db, text
from plaza import web
from plaza.domain import Preference, Profile
from plaza.web import Status

LANGUAGES = ["en", "es", "fr", "de", "he"]
THEMES = ["system", "light", "dark"]


def get(s, username):
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    row = s.get(Preference, username)
    language = profile.language
    if row is None:
        # What someone who never opened the settings gets.
        return _dto(language, THEMES[0], True, True, True, True, False, False)
    return _dto(language, row.theme, bool(row.notify_replies), bool(row.notify_reactions),
                bool(row.notify_follows), bool(row.notify_mentions), bool(row.private_account),
                bool(row.show_sensitive))


def _dto(language, theme, replies, reactions, follows, mentions, private, sensitive):
    return {"language": language, "theme": theme, "notifyReplies": replies, "notifyReactions": reactions,
            "notifyFollows": follows, "notifyMentions": mentions, "privateAccount": private,
            "showSensitive": sensitive}


def save(s, username, wanted):
    if wanted is None:
        raise Status(400, "Nothing to save")
    # First, before anything is read: two saves sent together for an account
    # with no row of settings yet would each find none and each insert one.
    db.hold(s, Profile, username)
    theme = text.one_of(web.string(wanted, "theme"), THEMES, THEMES[0], "the theme")
    language = text.one_of(web.string(wanted, "language"), LANGUAGES, LANGUAGES[0], "the language")
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    profile.language = language
    row = s.get(Preference, username)
    if row is None:
        row = Preference(username=username)
        s.add(row)
    row.theme = theme
    row.notify_replies = 1 if web.boolean(wanted, "notifyReplies") else 0
    row.notify_reactions = 1 if web.boolean(wanted, "notifyReactions") else 0
    row.notify_follows = 1 if web.boolean(wanted, "notifyFollows") else 0
    row.notify_mentions = 1 if web.boolean(wanted, "notifyMentions") else 0
    row.private_account = 1 if web.boolean(wanted, "privateAccount") else 0
    row.show_sensitive = 1 if web.boolean(wanted, "showSensitive") else 0
    s.flush()
    return get(s, username)
