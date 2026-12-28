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
"""``Accounts``: opening, describing, changing and closing an account.

The name of an account is its e-mail address in lower case. The sign-in
itself (password, roles, whether it may sign in) is ``security``'s table;
the rest is ``Profile``.
"""
from sqlalchemy import delete, select, update

from fieldline import clock, ids, security
from fieldline.domain import (Account, ClosedAccount, LiveTicket, Preference, Profile, PushDevice, ScheduleRun,
                              SignIn, Technician)
from fieldline.web import Status

ADMIN_LIST = 500


def register(s, request):
    if request is None:
        raise Status(400, "Nothing to register")
    username = email(request.get("email"))
    password(request.get("password"))
    display_name = _required(request.get("displayName"), 120, "your name")
    raw = _text(request.get("phone")).strip()
    phone_number = "" if raw == "" else phone(raw)
    if security.user_exists(s, username):
        raise Status(409, "That e-mail already has an account")
    if s.get(ClosedAccount, ids.sha256(username)) is not None:
        raise Status(409, "That e-mail belonged to an account that was closed. Use another")
    create(s, username, request.get("password"), display_name, phone_number, True, False, False, clock.wall())
    s.flush()
    from fieldline.field import crew
    crew.enroll(s, username, display_name)
    s.flush()
    return describe(s, username)


def create(s, username, pw, display_name, phone_number, technician, dispatcher, admin, opened_at):
    security.create_user(s, username, pw, _roles(technician, dispatcher, admin))
    s.add(Profile(username=username, display_name=display_name, phone=phone_number, language="en",
                  created_at=opened_at))


def exists(s, username):
    return security.user_exists(s, username)


def describe(s, username):
    profile = s.get(Profile, username)
    if profile is None or not security.user_exists(s, username):
        raise Status(404, "No such account")
    return _to_dto(profile, security.roles_of(s, username), security.is_enabled(s, username),
                   _tech_id(s, username))


def _tech_id(s, username):
    tech = technician_of(s, username)
    return "" if tech is None else tech.id


def technician_of(s, username):
    """``TechnicianRepository.findByUsername``."""
    return s.scalars(select(Technician).where(Technician.username == username).limit(1)).first()


def profile_of(s, username):
    row = s.get(Profile, username)
    if row is None:
        raise Status(404, "No such account")
    # ProfileDto(name, phone)
    return {"name": row.display_name, "phone": row.phone}


def save_profile(s, username, wanted):
    if wanted is None:
        raise Status(400, "Nothing to save")
    name = _required(wanted.get("name"), 120, "your name")
    raw = _text(wanted.get("phone")).strip()
    phone_number = "" if raw == "" else phone(raw)
    row = s.get(Profile, username)
    if row is None:
        raise Status(404, "No such account")
    row.display_name = name
    row.phone = phone_number
    tech = technician_of(s, username)
    if tech is not None:
        from fieldline.field import crew
        tech.name = name
        tech.initials = crew.initials(name)
    s.flush()
    return describe(s, username)


def change_password(s, username, current, replacement):
    hold(s, username)
    _load(s, username)
    if not _text(current) or not security.password_of_matches(s, username, current):
        raise Status(403, "That is not your current password")
    password(replacement)
    security.change_password(s, username, replacement)
    security.end_others(s, username)
    return describe(s, username)


def close(s, username, pw):
    was = _erase(s, username, pw)
    s.commit()
    from fieldline.live import live_hub
    live_hub.drop(username)
    out = dict(was)
    out["suspended"] = True
    return out


def _erase(s, username, pw):
    hold(s, username)
    _load(s, username)
    if not _text(pw) or not security.password_of_matches(s, username, pw):
        raise Status(403, "That is not your current password")
    was = describe(s, username)
    if was["admin"]:
        raise Status(409, "Hand the admin role on before closing")
    remove_everything_of(s, username)
    s.execute(delete(Profile).where(Profile.username == username))
    h = ids.sha256(username)
    if s.get(ClosedAccount, h) is None:
        s.add(ClosedAccount(username_hash=h, closed_at=clock.wall()))
    security.delete_user(s, username)
    security.end_all(s, username)
    return was


def remove_everything_of(s, username):
    """``AccountCleanup``: the account's settings, tickets and devices go;
    its technician row stays, for the jobs and timesheets that name it, but
    no longer signs in and is no longer planned."""
    for table in (Preference, LiveTicket, PushDevice, SignIn):
        s.execute(delete(table).where(table.username == username))
    # The runs it asked for stay, without saying who did.
    s.execute(update(ScheduleRun).where(ScheduleRun.actor == username).values(actor=""))
    # The runs of an earlier version named it. An address may hold the wildcards
    # of a pattern, so what is found is looked at again.
    named = "Crew changed: " + username + ": "
    for run in s.scalars(select(ScheduleRun).where(ScheduleRun.summary.startswith(named))).all():
        if run.summary.startswith(named):
            run.summary = "Crew changed: " + run.summary[len(named):]
    tech = technician_of(s, username)
    if tech is not None:
        tech.username = ""
        tech.active = 0


def all_accounts(s):
    everyone = s.scalars(select(Profile).order_by(Profile.created_at.desc(), Profile.username.asc())
                         .limit(ADMIN_LIST)).all()
    out = []
    for profile in everyone:
        if not security.user_exists(s, profile.username):
            continue
        out.append(_to_dto(profile, security.roles_of(s, profile.username),
                           security.is_enabled(s, profile.username), _tech_id(s, profile.username)))
    return out


def change(s, by, wanted):
    """Sets an account's roles and suspension. Answers the name of a technician
    who was enrolled, taken off or put back on the crew, for whom the plan has
    to change, or None."""
    if wanted is None or wanted.get("username") is None:
        raise Status(400, "Name the account to change")
    username = email(wanted.get("username"))
    # Both, always in one order: two admins who withdraw each other's role at
    # the same moment take turns, and the second is no admin any more.
    for name in sorted({username, by}):
        hold(s, name)
    if ids.ADMIN not in security.roles_of(s, by) or not security.is_enabled(s, by):
        raise Status(403, "Your account is not allowed to do that.")
    _load(s, username)
    admin = wanted.get("admin") is True
    suspended = wanted.get("suspended") is True
    if username == by and not admin:
        raise Status(400, "You cannot withdraw your own admin role")
    if username == by and suspended:
        raise Status(400, "You cannot suspend your own account")
    held = security.roles_of(s, username)
    # Anybody else's admin role may go: the caller is left to run the console.
    was_tech = ids.TECHNICIAN in held
    technician = wanted.get("technician") is True
    security.set_roles(s, username, _roles(technician, wanted.get("dispatcher") is True, admin))
    security.set_enabled(s, username, not suspended)
    tech = technician_of(s, username)
    planned = technician and not suspended
    profile = s.get(Profile, username)
    name = username if profile is None else profile.display_name
    if planned and tech is None:
        from fieldline.field import crew
        crew.enroll(s, username, name)
        return name
    if tech is not None and bool(tech.active) != planned:
        tech.active = 1 if planned else 0
        return name
    return None if was_tech == technician else name


def hold(s, username):
    """Makes the rest of the transaction wait its turn behind any other that
    holds the same account, and reads the account as that one left it."""
    for table in (Profile, Account):
        if s.get(table, username, with_for_update=True, populate_existing=True) is None:
            raise Status(404, "No such account")


def _load(s, username):
    if username is None or not security.user_exists(s, username):
        raise Status(404, "No such account")


def password(value):
    if len(_text(value)) < 8:
        raise Status(400, "Choose a password of at least 8 characters")
    if len(value) > 200:
        raise Status(400, "That password is too long")


def _roles(technician, dispatcher, admin):
    out = []
    if technician:
        out.append(ids.TECHNICIAN)
    if dispatcher:
        out.append(ids.DISPATCHER)
    if admin:
        out.append(ids.ADMIN)
    return out


def _to_dto(profile, roles, enabled, tech_id):
    # UserDto(username, displayName, phone, technician, dispatcher, admin, suspended, techId, language)
    return {"username": profile.username, "displayName": profile.display_name, "phone": profile.phone,
            "technician": ids.TECHNICIAN in roles, "dispatcher": ids.DISPATCHER in roles,
            "admin": ids.ADMIN in roles, "suspended": not enabled, "techId": tech_id, "language": profile.language}


def email(value):
    text = _text(value).strip()
    at = text.find("@")
    if at < 1 or at != text.rfind("@") or at > len(text) - 4 or text.find(".", at) < 0 or len(text) > 190:
        raise Status(400, "That is not an e-mail address")
    for c in text:
        if c <= " " or c > "~":
            raise Status(400, "That is not an e-mail address")
    return security.ascii_lower(text)


def phone(value):
    text = _text(value).strip()
    digits = []
    for i in range(len(text)):
        c = text[i]
        if "0" <= c <= "9":
            digits.append(c)
        elif c not in " -()." and not (c == "+" and i == 0):
            raise Status(400, "That is not a phone number")
    if len(digits) < 7 or len(digits) > 15:
        raise Status(400, "That is not a phone number")
    return "+" + "".join(digits)


def _text(value):
    if value is None:
        return ""
    if not isinstance(value, str):
        raise Status(400, "That is not text")
    return value


def _required(value, limit, what):
    text = _text(value).strip()
    if len(text) == 0:
        raise Status(400, "Tell us " + what)
    if len(text) > limit:
        raise Status(400, "That is too long for " + what)
    return text
