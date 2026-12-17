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

"""``Accounts``: registering, describing, closing and moderating accounts."""
from sqlalchemy import select

from slate import clock, db, ids, security, text, web
from slate.account import account_cleanup, moderation
from slate.booking import queries, states
from slate.catalog import catalog
from slate.domain import ClosedAccount, Profile
from slate.live import live_hub
from slate.pay import payments
from slate.web import Status

CLIENT = "CLIENT"
PROVIDER = "PROVIDER"
OWNER = "OWNER"
DAY = 86400000


def register(s, request):
    if request is None:
        raise Status(400, "Nothing to register")
    email_ = web.string(request, "email")
    try:
        user = _open(s, request)
        s.commit()
        return user
    except Status:
        s.rollback()
        raise
    except Exception:
        s.rollback()
        if email_ is not None and security.user_exists(s, email(email_)):
            raise Status(409, "That e-mail already has an account")
        raise


def _open(s, request):
    username = email(web.string(request, "email"))
    pw = web.string(request, "password")
    _password(pw)
    display_name = _required(web.string(request, "displayName"), 120, "your name")
    phone_ = phone(web.string(request, "phone"))
    if security.user_exists(s, username):
        raise Status(409, "That e-mail already has an account")
    # An address whose account was closed is not given to anyone again: the
    # appointments that account had are still filed under it.
    if s.get(ClosedAccount, ids.sha256(username)) is not None:
        raise Status(409, "That e-mail belonged to an account that was closed. Use another")
    create(s, username, pw, display_name, phone_, False, False, False, clock.wall())
    return describe(s, username)


def create(s, username, password, display_name, phone_, phone_verified, provider, owner, opened_at):
    security.create_user(s, username, password, _roles(provider, owner))
    s.add(Profile(username=username, display_name=display_name, phone=phone_,
                  phone_verified=1 if phone_verified else 0, created_at=opened_at, language="", flagged=0,
                  flag_reason=""))
    s.flush()
    if provider:
        catalog.provider_row(s, username, display_name, True)


def exists(s, username):
    return security.user_exists(s, username)


def enabled(s, username):
    return security.is_enabled(s, username)


def describe(s, username):
    profile = s.get(Profile, username)
    if profile is None:
        raise Status(404, "No such account")
    # A profile whose sign-in is gone is described as all() lists it, with
    # no roles, rather than as an account that does not exist.
    if not security.user_exists(s, username):
        return _dto(profile, [], True)
    return _dto(profile, security.roles_of(s, username), security.is_enabled(s, username))


def all_(s):
    out = []
    for profile in s.scalars(select(Profile).order_by(Profile.created_at.desc(), Profile.username.asc())):
        # A profile whose sign-in was deleted under it is listed with no
        # roles rather than failing the whole list.
        held = security.roles_of(s, profile.username)
        out.append(_dto(profile, held, security.is_enabled(s, profile.username) if security.user_exists(s, profile.username) else True))
    return out


def set_roles(s, by, username, provider, owner):
    _acting_owner(s, by, username)
    _load(s, username)
    if not owner and username == by:
        raise Status(400, "You cannot withdraw your own owner role")
    held = security.roles_of(s, username)
    was_provider = PROVIDER in held
    # Not from under a diary. A booking with nobody to take it would be paid
    # for and turned up to; the owner moves or cancels it first.
    if was_provider and not provider and _has_upcoming(s, username):
        raise Status(409, "They have bookings coming up. Move or cancel them first")
    security.set_roles(s, username, _roles(provider, owner))
    if provider != was_provider:
        profile = s.get(Profile, username)
        catalog.provider_row(s, username, username if profile is None else profile.display_name, provider)
    moderation.record(s, username, by, moderation.ROLES, _describe_roles(provider, owner))
    now = describe(s, username)
    was_staff = was_provider or OWNER in held
    if was_staff and not (provider or owner):
        # A live connection opened as staff goes on hearing about other
        # people's schedules; it is closed, and the app opens a client's.
        live_hub.drop(username)
    return now


def _has_upcoming(s, username):
    now = clock.wall()
    for a in queries.for_provider(s, username, now, now + 3650 * DAY):
        if a.state in (states.HELD, states.CONFIRMED):
            return True
    return False


def _describe_roles(provider, owner):
    out = "client"
    if provider:
        out += ", provider"
    if owner:
        out += ", owner"
    return out


def suspend(s, by, username, suspended, reason):
    _acting_owner(s, by, username)
    _load(s, username)
    if suspended and username == by:
        raise Status(400, "You cannot suspend your own account")
    why = text.optional(reason, 255, "the reason")
    was_enabled = security.is_enabled(s, username)
    security.set_enabled(s, username, not suspended)
    if suspended == was_enabled:
        # Only a change is an event; saying the same thing twice is not.
        moderation.record(s, username, by, moderation.BLOCK if suspended else moderation.UNBLOCK, why)
    return describe(s, username)


def flag(s, by, username, flagged, reason):
    # The profile row first, as the other owner changes hold it: a flag racing
    # the account's closure either lands before erase() (which then forgets it
    # with the rest) or finds no account.
    if db.hold(s, Profile, username) == 0:
        raise Status(404, "No such account")
    _load(s, username)
    why = text.optional(reason, 255, "the reason")
    if flagged and len(why) == 0:
        raise Status(400, "Say why the account is flagged")
    profile = s.get(Profile, username)
    if profile is not None:
        profile.flagged = 1 if flagged else 0
        profile.flag_reason = why if flagged else ""
    moderation.record(s, username, by, moderation.FLAG if flagged else moderation.UNFLAG, why)
    return describe(s, username)


# ------------------------------------------------------------- one's own

def profile(s, username):
    row = s.get(Profile, username)
    if row is None:
        raise Status(404, "No such account")
    return {"name": row.display_name}


def save_profile(s, username, ask):
    if ask is None:
        raise Status(400, "Nothing to save")
    name = _required(web.string(ask, "name"), 120, "your name")
    row = s.get(Profile, username)
    if row is None:
        raise Status(404, "No such account")
    row.display_name = name
    s.flush()
    return describe(s, username)


def change_password(s, username, current, replacement):
    # Before the password is read: two changes at once would otherwise both
    # check the same old password and both succeed.
    db.hold(s, Profile, username)
    _load(s, username)
    if current is None or not security.password_of_matches(s, username, current):
        raise Status(403, "That is not your current password")
    _password(replacement)
    security.change_password(s, username, replacement)
    # A password is changed, as often as not, because someone else may have
    # the old one or a device that was signed in with it. A refresh token
    # asks for no password, so every sign-in but this one ends here.
    security.end_others(s, username)
    s.flush()
    return describe(s, username)


def close(s, username, password):
    freed = []
    was = erase(s, username, password, freed)
    s.commit()
    # After the commit and not inside it: what is said over a live
    # connection is acted on at once, and must not be said about a change
    # that could still be rolled back.
    live_hub.drop(username)
    for service_id in freed:
        live_hub.slots_changed(service_id, "")
    was = dict(was)
    was["suspended"] = True
    return was


def erase(s, username, password, freed):
    # Before anything is read: a booking or a payment for the account holds
    # the same row, so it either lands before the clean-up, which then removes
    # it, or finds no account.
    db.hold(s, Profile, username)
    _load(s, username)
    if password is None or not security.password_of_matches(s, username, password):
        raise Status(403, "That is not your current password")
    was = describe(s, username)
    if was["owner"]:
        raise Status(409, "Hand the owner role on before closing")
    if was["provider"] and _has_upcoming(s, username):
        raise Status(409, "You have bookings coming up. Ask the owner to move them first")
    # A deposit held on a card would be lost track of with the card.
    payments.forget(s, username)
    moderation.forget(s, username)
    freed.extend(account_cleanup.remove_everything_of(s, username))
    if was["provider"]:
        catalog.provider_row(s, username, was["displayName"], False)
    row = s.get(Profile, username)
    if row is not None:
        s.delete(row)
        s.flush()
    # The address is retired with the account, in the same transaction:
    # nobody can register it and inherit the bookings kept under it.
    _retire(s, username)
    # Last: the tokens in hand stop working when the sign-in is gone.
    security.delete_user(s, username)
    security.end_all(s, username)
    s.flush()
    return was


def _retire(s, username):
    digest = ids.sha256(username)
    if s.get(ClosedAccount, digest) is None:
        s.add(ClosedAccount(username_hash=digest, closed_at=clock.wall()))
        s.flush()


def hold(s, username):
    if db.hold(s, Profile, username) == 0:
        raise Status(404, "No such account")


def mark_phone_verified(s, username):
    row = s.get(Profile, username)
    if row is not None:
        row.phone_verified = 1


def _acting_owner(s, by, username):
    if by is None or username is None:
        return
    first = by if by <= username else username
    second = username if first == by else by
    db.hold(s, Profile, first)
    if second != first:
        db.hold(s, Profile, second)
    if not security.user_exists(s, by):
        raise Status(403, "You are no longer an owner")
    if not security.is_enabled(s, by) or OWNER not in security.roles_of(s, by):
        raise Status(403, "You are no longer an owner")


def _load(s, username):
    if username is None or not security.user_exists(s, username):
        # A profile with no sign-in can be looked at, and has nothing to give
        # roles to or block.
        if username is not None and s.get(Profile, username) is not None:
            raise Status(409, "This account has no sign-in")
        raise Status(404, "No such account")


def _roles(provider, owner):
    roles = [CLIENT]
    if provider:
        roles.append(PROVIDER)
    if owner:
        roles.append(OWNER)
    return roles


def _password(value):
    if value is None or len(value) < 8:
        raise Status(400, "Choose a password of at least 8 characters")
    if len(value) > 200:
        raise Status(400, "That password is too long")


def _dto(row, roles, is_enabled):
    return {"username": row.username, "displayName": row.display_name, "phone": row.phone,
            "phoneVerified": bool(row.phone_verified), "client": CLIENT in roles, "provider": PROVIDER in roles,
            "owner": OWNER in roles, "suspended": not is_enabled, "flagged": bool(row.flagged),
            "flagReason": row.flag_reason, "language": row.language}


def email(value):
    value = "" if value is None else value.strip()
    at = value.find("@")
    if at < 1 or at != value.rfind("@") or at > len(value) - 4 or value.find(".", at) < 0 or len(value) > 190:
        raise Status(400, "That is not an e-mail address")
    out = []
    for c in value:
        if c <= " " or c > "~":
            raise Status(400, "That is not an e-mail address")
        out.append(chr(ord(c) + 32) if "A" <= c <= "Z" else c)
    return "".join(out)


def phone(value):
    value = "" if value is None else value.strip()
    digits = []
    for i, c in enumerate(value):
        if "0" <= c <= "9":
            digits.append(c)
        elif c not in " -().+" or (c == "+" and i != 0):
            raise Status(400, "That is not a phone number")
    if len(digits) < 7 or len(digits) > 15:
        raise Status(400, "That is not a phone number")
    return "+" + "".join(digits)


def _required(value, limit, what):
    value = "" if value is None else value.strip()
    if len(value) == 0:
        raise Status(400, "Tell us " + what)
    if len(value) > limit:
        raise Status(400, "That is too long for " + what)
    return value
