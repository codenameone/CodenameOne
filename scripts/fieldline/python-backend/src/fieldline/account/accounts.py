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
from fieldline.domain import ClosedAccount, LiveTicket, Preference, Profile, PushDevice, ScheduleRun, Technician
from fieldline.web import Status

ADMIN_LIST = 500


def register(s, request):
    if request is None:
        raise Status(400, "Nothing to register")
    username = email(request.get("email"))
    password(request.get("password"))
    display_name = _required(request.get("displayName"), 120, "your name")
    raw = (request.get("phone") or "").strip()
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
    raw = (wanted.get("phone") or "").strip()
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
    if current is None or not security.password_of_matches(s, username, current):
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
    if pw is None or not security.password_of_matches(s, username, pw):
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
    for table in (Preference, LiveTicket, PushDevice):
        s.execute(delete(table).where(table.username == username))
    # The runs it asked for stay, without saying who did.
    s.execute(update(ScheduleRun).where(ScheduleRun.actor == username).values(actor=""))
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
    """Sets an account's roles and suspension; True when the plan has to
    change: a technician enrolled, taken off or put back on the crew."""
    if wanted is None or wanted.get("username") is None:
        raise Status(400, "Name the account to change")
    username = email(wanted.get("username"))
    _load(s, username)
    admin = bool(wanted.get("admin"))
    suspended = bool(wanted.get("suspended"))
    if username == by and not admin:
        raise Status(400, "You cannot withdraw your own admin role")
    if username == by and suspended:
        raise Status(400, "You cannot suspend your own account")
    held = security.roles_of(s, username)
    if (not admin or suspended) and ids.ADMIN in held and security.is_enabled(s, username):
        others = 0
        for u in all_accounts(s):
            if u["admin"] and not u["suspended"] and u["username"] != username:
                others += 1
        if others == 0:
            raise Status(400, "Keep at least one active admin")
    was_tech = ids.TECHNICIAN in held
    technician = bool(wanted.get("technician"))
    security.set_roles(s, username, _roles(technician, bool(wanted.get("dispatcher")), admin))
    security.set_enabled(s, username, not suspended)
    tech = technician_of(s, username)
    planned = technician and not suspended
    if planned and tech is None:
        from fieldline.field import crew
        profile = s.get(Profile, username)
        crew.enroll(s, username, username if profile is None else profile.display_name)
        return True
    if tech is not None and bool(tech.active) != planned:
        tech.active = 1 if planned else 0
        return True
    return was_tech != technician


def hold(s, username):
    if s.get(Profile, username) is None:
        raise Status(404, "No such account")


def _load(s, username):
    if username is None or not security.user_exists(s, username):
        raise Status(404, "No such account")


def password(value):
    if value is None or len(value) < 8:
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
    text = "" if value is None else value.strip()
    at = text.find("@")
    if at < 1 or at != text.rfind("@") or at > len(text) - 4 or text.find(".", at) < 0 or len(text) > 190:
        raise Status(400, "That is not an e-mail address")
    for c in text:
        if c <= " " or c > "~":
            raise Status(400, "That is not an e-mail address")
    return security.ascii_lower(text)


def phone(value):
    text = "" if value is None else value.strip()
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


def _required(value, limit, what):
    text = "" if value is None else value.strip()
    if len(text) == 0:
        raise Status(400, "Tell us " + what)
    if len(text) > limit:
        raise Status(400, "That is too long for " + what)
    return text
