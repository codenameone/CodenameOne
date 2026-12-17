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
"""``Preferences``: the app's language, theme and switches, per account."""
from lingo.account import accounts
from lingo.domain import Preference, Profile
from lingo.text import one_of
from lingo.web import Status

LANGUAGES = ["en", "es", "fr", "de", "he"]
THEMES = ["system", "light", "dark"]


def get(s, username):
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    row = s.get(Preference, username)
    # PreferencesDto(language, theme, notifyReminders, notifyLive, wifiOnlyModel, cloudTutor)
    if row is None:
        return {"language": profile.language, "theme": THEMES[0], "notifyReminders": True, "notifyLive": True,
                "wifiOnlyModel": False, "cloudTutor": True}
    return {"language": profile.language, "theme": row.theme, "notifyReminders": bool(row.notify_reminders),
            "notifyLive": bool(row.notify_live), "wifiOnlyModel": bool(row.wifi_only_model),
            "cloudTutor": bool(row.cloud_tutor)}


def save(s, username, wanted):
    if wanted is None:
        raise Status(400, "Nothing to save")
    accounts.hold(s, username)
    theme = one_of(wanted.get("theme"), THEMES, THEMES[0], "the theme")
    language = one_of(wanted.get("language"), LANGUAGES, LANGUAGES[0], "the language")
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    profile.language = language
    row = s.get(Preference, username)
    if row is None:
        row = Preference(username=username)
        s.add(row)
    row.theme = theme
    row.notify_reminders = 1 if wanted.get("notifyReminders") is True else 0
    row.notify_live = 1 if wanted.get("notifyLive") is True else 0
    row.wifi_only_model = 1 if wanted.get("wifiOnlyModel") is True else 0
    row.cloud_tutor = 1 if wanted.get("cloudTutor") is True else 0
    s.flush()
    return get(s, username)
