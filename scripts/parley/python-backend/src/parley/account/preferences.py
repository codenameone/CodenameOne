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

"""``Preferences``: language, theme, notifications, privacy and the timer."""
from parley import db, text, web
from parley.contact import contacts
from parley.domain import Preference, Profile
from parley.web import Status

LANGUAGES = ["", "en", "es", "fr", "de", "he"]
THEMES = ["system", "light", "dark"]
AUDIENCES = [contacts.EVERYONE, contacts.CONTACTS, contacts.NOBODY]
TIMERS = [0, 30, 300, 3600, 86400, 604800]


def get(s, username):
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    row = s.get(Preference, username)
    language = profile.language
    if row is None:
        # What someone who never opened the settings gets.
        return _dto(language, THEMES[0], True, True, True, True, True, contacts.EVERYONE, contacts.EVERYONE, 0,
                    False, False)
    return _dto(language, row.theme, bool(row.notify_messages), bool(row.notify_groups), bool(row.notify_calls),
                bool(row.read_receipts), bool(row.typing_indicators), row.last_seen, row.profile_photo,
                row.disappearing_seconds, bool(row.screen_security), bool(row.app_lock))


def _dto(language, theme, messages, groups, calls, receipts, typing, last_seen, photo, seconds, screen, lock):
    return {"language": language, "theme": theme, "notifyMessages": messages, "notifyGroups": groups,
            "notifyCalls": calls, "readReceipts": receipts, "typingIndicators": typing, "lastSeen": last_seen,
            "profilePhoto": photo, "disappearingSeconds": seconds, "screenSecurity": screen, "appLock": lock}


def save(s, username, wanted):
    if wanted is None:
        raise Status(400, "Nothing to save")
    # First, before anything is read: two saves sent together for an account
    # with no row yet would each find none and each insert one.
    db.hold(s, Profile, username)
    theme = text.one_of(web.string(wanted, "theme"), THEMES, THEMES[0], "the theme")
    given = web.string(wanted, "language")
    language = "" if given is None or len(given) == 0 else text.one_of(given, LANGUAGES, "", "the language")
    last_seen = text.one_of(web.string(wanted, "lastSeen"), AUDIENCES, contacts.EVERYONE, "who sees your last seen")
    photo = text.one_of(web.string(wanted, "profilePhoto"), AUDIENCES, contacts.EVERYONE, "who sees your photo")
    seconds = web.number(wanted, "disappearingSeconds")
    if seconds not in TIMERS:
        raise Status(400, "That is not a disappearing-message timer")
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    profile.language = language
    row = s.get(Preference, username)
    if row is None:
        row = Preference(username=username)
        s.add(row)
    row.theme = theme
    row.notify_messages = 1 if web.boolean(wanted, "notifyMessages") else 0
    row.notify_groups = 1 if web.boolean(wanted, "notifyGroups") else 0
    row.notify_calls = 1 if web.boolean(wanted, "notifyCalls") else 0
    row.read_receipts = 1 if web.boolean(wanted, "readReceipts") else 0
    row.typing_indicators = 1 if web.boolean(wanted, "typingIndicators") else 0
    row.last_seen = last_seen
    row.profile_photo = photo
    row.disappearing_seconds = seconds
    row.screen_security = 1 if web.boolean(wanted, "screenSecurity") else 0
    row.app_lock = 1 if web.boolean(wanted, "appLock") else 0
    s.flush()
    return get(s, username)
