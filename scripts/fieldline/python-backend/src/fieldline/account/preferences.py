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
from fieldline.account import accounts
from fieldline.domain import Preference, Profile
from fieldline.text import one_of
from fieldline.web import Status

LANGUAGES = ["en", "es", "fr", "de", "he"]
THEMES = ["system", "light", "dark"]


def get(s, username):
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    row = s.get(Preference, username)
    # PreferencesDto(language, theme, notifyAssignments, notifyScheduleChanges, calendarSync, aiAssist)
    if row is None:
        return {"language": profile.language, "theme": THEMES[0], "notifyAssignments": True, "notifyScheduleChanges": True,
                "calendarSync": False, "aiAssist": True}
    return {"language": profile.language, "theme": row.theme, "notifyAssignments": bool(row.notify_assignments),
            "notifyScheduleChanges": bool(row.notify_schedule_changes), "calendarSync": bool(row.calendar_sync),
            "aiAssist": bool(row.ai_assist)}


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
    row = s.get(Preference, username, with_for_update=True, populate_existing=True)
    if row is None:
        row = Preference(username=username)
        s.add(row)
    row.theme = theme
    row.notify_assignments = 1 if wanted.get("notifyAssignments") is True else 0
    row.notify_schedule_changes = 1 if wanted.get("notifyScheduleChanges") is True else 0
    row.calendar_sync = 1 if wanted.get("calendarSync") is True else 0
    row.ai_assist = 1 if wanted.get("aiAssist") is True else 0
    s.flush()
    return get(s, username)
