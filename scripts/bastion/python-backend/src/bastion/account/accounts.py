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
"""``Accounts``, ``Passwords``, ``SecondFactor`` and ``PasskeyList``:
registering, the profile, the password, the authenticator app and the
passkeys of an account."""
from sqlalchemy import select

from bastion import clock, config, ids, security
from bastion.audit import audit
from bastion.domain import Passkey, Profile
from bastion.ledger import ledger
from bastion.mfa import RecoveryCodes, Totp

FIRST_ASSET = "USD"
MINIMUM = 12
MAXIMUM = 200


def check_password(username, password):
    """``Passwords.check``."""
    if password is None or len(password) < MINIMUM:
        raise ids.refused(400, "choose-password-least-characters", "Choose a password of at least {0} characters",
                          MINIMUM)
    if len(password) > MAXIMUM:
        raise ids.refused(400, "password-too-long", "That password is too long")
    if username is not None:
        at = username.find("@")
        local = username[:at] if at > 0 else username
        p = password.strip().lower()
        if p == username.lower() or p == local.lower():
            raise ids.refused(400, "password-cannot-e-mail-address", "Your password cannot be your e-mail address")


def email(value):
    t = "" if value is None else value.strip()
    at = t.find("@")
    if at < 1 or at != t.rfind("@") or at > len(t) - 4 or t.find(".", at) < 0 or len(t) > 190:
        raise ids.refused(400, "not-e-mail-address", "That is not an e-mail address")
    folded = security.ascii_lower(t)
    for c in folded:
        if c <= " " or c > "~":
            raise ids.refused(400, "not-e-mail-address", "That is not an e-mail address")
    return folded


def display_name(value):
    t = "" if value is None else value.strip()
    if len(t) == 0:
        raise ids.refused(400, "tell-us-name", "Tell us your name")
    if len(t) > 120:
        raise ids.refused(400, "name-too-long", "That name is too long")
    return t


def register(s, request):
    if request is None:
        raise ids.refused(400, "nothing-register", "Nothing to register")
    username = email(request.get("email"))
    check_password(username, request.get("password"))
    name = display_name(request.get("displayName"))
    if security.user_exists(s, username):
        raise ids.refused(409, "e-mail-already-has-account", "That e-mail already has an account")
    create(s, username, request.get("password"), name, ids.CUSTOMER, clock.wall())
    checking = ledger.open_account(s, username, FIRST_ASSET, ledger.CHECKING, "Checking")
    audit.append(s, username, "REGISTERED", username, "opened " + checking.id)
    return describe(s, username)


def create(s, username, password, name, role, opened_at):
    security.create_user(s, username, password, [role])
    s.add(Profile(username=username, display_name=name, created_at=opened_at))
    s.flush()


def describe(s, username):
    """``UserDto``."""
    profile = s.get(Profile, username)
    if profile is None or not security.user_exists(s, username):
        raise ids.refused(404, "no-such-account", "No such account")
    roles = security.roles_of(s, username)
    second = Totp.enabled(s, username)
    return {"username": username, "displayName": profile.display_name, "customer": ids.CUSTOMER in roles,
            "admin": ids.ADMIN in roles, "totpEnabled": second,
            "recoveryCodesLeft": RecoveryCodes.remaining(s, username) if second else 0,
            "createdAt": profile.created_at, "auditor": ids.AUDITOR in roles}


def hold_profile(s, username):
    """``ProfileRepository.hold``: a no-op update that queues writers of one
    customer behind each other."""
    from sqlalchemy import text
    return s.execute(text("UPDATE profile SET created_at = created_at WHERE username = :u"), {"u": username}).rowcount


def change_password(s, username, current, replacement):
    security.recheck(s, username, current, "PASSWORD_CHANGE_REFUSED", "not-current-password",
                     "That is not your current password")
    hold_profile(s, username)
    if current is None or not security.password_of_matches(s, username, current):
        security.failed(s, username)
        audit.append_now(s, username, "PASSWORD_CHANGE_REFUSED", username, "wrong current password")
        raise ids.refused(403, "not-current-password", "That is not your current password")
    check_password(username, replacement)
    security.change_password(s, username, replacement)
    security.end_others(s, username)
    audit.append(s, username, "PASSWORD_CHANGED", username, "")
    return describe(s, username)


# -- SecondFactor

def _require_step_up(s, username, password):
    fresh = int(str(config.get("bastion.device.fresh-minutes")).strip()) * 60
    at = security.auth_time()
    age = clock.wall() // 1000 - at
    if at < 0 or age > fresh or age < -60:
        audit.append_now(s, username, "TOTP_REFUSED", username, "sign-in not fresh")
        raise ids.refused(403, "sign-in-first", "Sign in first")
    how = security.auth_methods()
    if "mfa" in how or "otp" in how or ("hwk" in how and "user" in how):
        return
    security.recheck(s, username, password, "TOTP_REFUSED", "enter-password-add-app",
                     "Enter your password to add an authenticator app")


def start_totp(s, username, password):
    if Totp.enabled(s, username):
        raise ids.refused(409, "account-already-has-authenticator-app", "This account already has an authenticator app")
    _require_step_up(s, username, password)
    secret, uri = Totp.begin(s, username)
    audit.append(s, username, "TOTP_STARTED", username, "")
    return {"secret": secret, "otpauthUri": uri}


def confirm_totp(s, username, code, password):
    _require_step_up(s, username, password)
    if code is None or not Totp.confirm(s, username, code):
        audit.append_now(s, username, "TOTP_CONFIRM_FAILED", username, "")
        raise ids.refused(400, "code-not-app-shows", "That code is not the one your app shows")
    audit.append(s, username, "TOTP_ENROLLED", username, "")
    return {"codes": RecoveryCodes.generate(s, username)}


def renew_codes(s, username, code):
    if not Totp.enabled(s, username):
        raise ids.refused(409, "add-authenticator-app", "Add an authenticator app first")
    if code is None or not Totp.verify(s, username, code):
        audit.append_now(s, username, "RECOVERY_CODES_REFUSED", username, "")
        raise ids.refused(403, "code-not-app-shows", "That code is not the one your app shows")
    audit.append(s, username, "RECOVERY_CODES_RENEWED", username, "")
    return {"codes": RecoveryCodes.generate(s, username)}


# -- PasskeyList

def passkeys(s, username):
    return [{"id": p.id, "label": p.label, "created": p.created, "lastUsed": p.last_used}
            for p in s.scalars(select(Passkey).where(Passkey.username == username)
                               .order_by(Passkey.created, Passkey.id))]


def remove_passkey(s, username, credential_id):
    row = None if credential_id is None else s.get(Passkey, credential_id)
    if row is None or row.username != username:
        raise ids.refused(404, "no-such-passkey", "No such passkey")
    label = row.label
    s.delete(row)
    s.flush()
    audit.append(s, username, "PASSKEY_REMOVED", username, label)
    return passkeys(s, username)
