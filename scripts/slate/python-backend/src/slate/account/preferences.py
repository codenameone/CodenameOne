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

"""``Preferences``: language, theme, units, notifications, quiet hours."""
from slate import db, text, web
from slate.domain import Preference, Profile
from slate.pay import payments
from slate.web import Status

LANGUAGES = ["en", "es", "fr", "de", "he"]
THEMES = ["system", "light", "dark"]
UNITS = ["km", "mi"]
QUIET_FROM = 22
QUIET_TO = 7


def get(s, username):
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    row = s.get(Preference, username)
    language = profile.language
    method = payments.default_method(s, username)
    if row is None:
        # What someone who never opened the settings gets.
        return _dto(language, THEMES[0], UNITS[0], True, True, True, method, QUIET_FROM, QUIET_TO)
    return _dto(language, row.theme, row.units, bool(row.notify_bookings), bool(row.notify_receipts),
                bool(row.notify_promotions), method, row.quiet_from, row.quiet_to)


def _dto(language, theme, units, bookings, receipts, promotions, method, quiet_from, quiet_to):
    return {"language": language, "theme": theme, "units": units, "notifyBookings": bookings,
            "notifyReceipts": receipts, "notifyPromotions": promotions, "defaultPaymentMethodId": method,
            "quietFrom": quiet_from, "quietTo": quiet_to}


def save(s, username, wanted):
    if wanted is None:
        raise Status(400, "Nothing to save")
    # First, before anything is read: two saves sent together for an account
    # with no row of settings yet would each find none and each insert one.
    db.hold(s, Profile, username)
    quiet_from = web.number(wanted, "quietFrom")
    quiet_to = web.number(wanted, "quietTo")
    # Hours of the day, from and to; the same hour twice means no quiet hours.
    if quiet_from < 0 or quiet_from > 23 or quiet_to < 0 or quiet_to > 23:
        raise Status(400, "Quiet hours are hours of the day, 0 to 23")
    theme = text.one_of(web.string(wanted, "theme"), THEMES, THEMES[0], "the theme")
    units = text.one_of(web.string(wanted, "units"), UNITS, UNITS[0], "the units")
    language = text.one_of(web.string(wanted, "language"), LANGUAGES, LANGUAGES[0], "the language")
    given = web.string(wanted, "defaultPaymentMethodId")
    method = "" if given is None else given.strip()
    if len(method) > 0 and method != payments.default_method(s, username):
        # Answers 404 for a card that is not this user's, before anything
        # else is saved.
        payments.make_default(s, username, method)
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    profile.language = language
    row = s.get(Preference, username)
    if row is None:
        row = Preference(username=username)
        s.add(row)
    row.theme = theme
    row.units = units
    row.notify_bookings = 1 if web.boolean(wanted, "notifyBookings") else 0
    row.notify_receipts = 1 if web.boolean(wanted, "notifyReceipts") else 0
    row.notify_promotions = 1 if web.boolean(wanted, "notifyPromotions") else 0
    row.quiet_from = quiet_from
    row.quiet_to = quiet_to
    s.flush()
    return get(s, username)


def quiet(from_, to, hour):
    if from_ == to:
        return False
    return (from_ <= hour < to) if from_ < to else (hour >= from_ or hour < to)
