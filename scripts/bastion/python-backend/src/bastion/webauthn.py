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
"""The passkey ceremonies: what ``HttpSecurity.webAuthn`` mounts on the
Java server's sign-in chain, configured as ``SecurityConfig.signIn`` does.

The relying party itself -- challenges, client data, attestation, the COSE
key, the signature and the counter -- is the backend's
``WebAuthnRelyingPartyOperations``, called as the Java filters call it.
This module is the glue: the routes, the session slot a ceremony waits in,
and the two repositories, kept in this server's tables.

- ``POST /webauthn/authenticate/options`` and ``POST /login/webauthn``: a
  passkey sign-in. No name is asked for (``usernameFirst`` is off), so the
  options answer says nothing about who exists. A verified sign-in is
  ``amr`` ``hwk user mfa``, as the authorization server writes it.
- ``POST /webauthn/register/options``, ``POST /webauthn/register`` and
  ``DELETE /webauthn/register/<id>``: managing the passkeys of the account
  signed in in this session (``WebAuthnRegistrationFilter``).

A ceremony's options wait in the slot of the session cookie that asked for
them, and are taken once: the answer to a challenge cannot be sent twice.
"""
import base64
import json

from flask import Blueprint, request
from sqlalchemy import delete, select, update

from java.com.codename1.backend import Json
from java.com.codename1.backend.security.webauthn import (
    CredentialRecord, PublicKeyCredentialCreationOptions, PublicKeyCredentialRequestOptions,
    PublicKeyCredentialRpEntity, PublicKeyCredentialUserEntity, PublicKeyCredentialUserEntityRepository,
    UserCredentialRepository, WebAuthnException, WebAuthnRelyingPartyOperations)
from java.java.util import ArrayList

from bastion import clock, config, ids, security
from bastion.web import Status, json_response, text_response
from bastion.audit import audit
from bastion.domain import Passkey, PasskeyUser, WebAuthnCeremony

bp = Blueprint("webauthn", __name__)

VALIDITY_MILLIS = 300 * 1000
MAX_BODY = 262144
RESTORE_LABEL = "cn1:restore-key"


def _b64(b):
    return base64.urlsafe_b64encode(bytes(b)).decode("ascii").rstrip("=")


def _unb64(text):
    try:
        return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))
    except ValueError:
        return None


# -- The repositories, over this server's tables

class _Users(PublicKeyCredentialUserEntityRepository):
    """``JdbcPublicKeyCredentialUserEntityRepository``."""

    def __init__(self, s):
        self.s = s

    @staticmethod
    def _entity(row):
        return None if row is None else PublicKeyCredentialUserEntity(row.username, _unb64(row.id),
                                                                       row.display_name)

    def findById(self, handle):
        return self._entity(None if handle is None else self.s.get(PasskeyUser, _b64(handle)))

    def findByUsername(self, username):
        return self._entity(self.s.scalars(select(PasskeyUser).where(PasskeyUser.username == username)).first())

    def save(self, user):
        key = _b64(user.getId())
        row = self.s.get(PasskeyUser, key)
        if row is None:
            self.s.add(PasskeyUser(id=key, username=user.getName(), display_name=user.getDisplayName()))
        else:
            row.username = user.getName()
            row.display_name = user.getDisplayName()
        self.s.flush()
        return user

    def delete(self, handle):
        self.s.execute(delete(PasskeyUser).where(PasskeyUser.id == _b64(handle)))


class _Credentials(UserCredentialRepository):
    """``JdbcUserCredentialRepository``: ``advance`` decides and stores in
    one statement, so of two copies of one assertion one is refused."""

    def __init__(self, s):
        self.s = s

    @staticmethod
    def _record(row):
        if row is None:
            return None
        transports = ArrayList()
        for t in row.transports.split(","):
            if t:
                transports.add(t)
        b = CredentialRecord.builder().credentialId(_unb64(row.id)).userEntityUserId(_unb64(row.user_id)) \
            .algorithm(row.algorithm).publicKey(_unb64(row.public_key)).signatureCount(row.sign_count) \
            .uvInitialized(row.uv_initialized == 1).backupEligible(row.backup_eligible == 1) \
            .backupState(row.backup_state == 1).transports(transports).label(row.label) \
            .created(row.created).lastUsed(row.last_used)
        if row.attestation_object:
            b = b.attestationObject(_unb64(row.attestation_object))
        if row.attestation_client_data:
            b = b.attestationClientDataJSON(_unb64(row.attestation_client_data))
        return b.build()

    def save(self, record):
        key = _b64(record.getCredentialId())
        if self.s.get(Passkey, key) is not None:
            return False
        holder = self.s.get(PasskeyUser, _b64(record.getUserEntityUserId()))
        if holder is None:
            return False
        attestation = record.getAttestationObject()
        client_data = record.getAttestationClientDataJSON()
        transports = record.getTransports()
        self.s.add(Passkey(
            id=key, username=holder.username, user_id=holder.id, label=record.getLabel() or "",
            algorithm=record.getAlgorithm(), public_key=_b64(record.getPublicKey()),
            sign_count=record.getSignatureCount(), uv_initialized=1 if record.isUvInitialized() else 0,
            backup_eligible=1 if record.isBackupEligible() else 0, backup_state=1 if record.isBackupState() else 0,
            transports=",".join([str(t) for t in transports]) if transports is not None else "",
            attestation_object="" if attestation is None else _b64(attestation),
            attestation_client_data="" if client_data is None else _b64(client_data),
            created=record.getCreated(), last_used=record.getLastUsed()))
        self.s.flush()
        return True

    def findByCredentialId(self, credential_id):
        return self._record(None if credential_id is None else self.s.get(Passkey, _b64(credential_id)))

    def findByUserId(self, handle):
        out = ArrayList()
        for row in self.s.scalars(select(Passkey).where(Passkey.user_id == _b64(handle))
                                  .order_by(Passkey.created, Passkey.id)):
            out.add(self._record(row))
        return out

    def advance(self, credential_id, count, uv_initialized, backup_state, last_used):
        # Taken when it is greater than the one stored, or when both are zero
        # (an authenticator that keeps no counter).
        advanced = Passkey.sign_count == 0 if count == 0 else Passkey.sign_count < count
        moved = self.s.execute(
            update(Passkey).where(Passkey.id == _b64(credential_id)).where(advanced)
            .values(sign_count=count, uv_initialized=1 if uv_initialized else 0,
                    backup_state=1 if backup_state else 0, last_used=last_used)).rowcount == 1
        if moved:
            # The ORM's copy of the row is now behind the table.
            self.s.expire_all()
        return moved

    def delete(self, credential_id):
        return self.s.execute(delete(Passkey).where(Passkey.id == _b64(credential_id))).rowcount == 1


def _operations(s):
    """``WebAuthnConfigurer.build`` for ``SecurityConfig.signIn``'s
    settings: rpId, "Bastion", user verification required, the listed
    origins, ceremonies that wait 300 seconds."""
    origins = ArrayList()
    for o in config.get("bastion.webauthn.origins", "http://localhost:8080").split(","):
        if o.strip():
            origins.add(o.strip())
    made = WebAuthnRelyingPartyOperations(
        PublicKeyCredentialRpEntity(config.get("bastion.webauthn.rp-id", "localhost"), "Bastion"),
        origins, _Users(s), _Credentials(s))
    made.setUserVerification("required")
    made.setTimeoutMillis(VALIDITY_MILLIS)
    return made


# -- The session slot a ceremony waits in

def _slot(token, kind):
    return ids.sha256(token) + ":" + kind


def _keep(s, token, kind, options):
    s.execute(delete(WebAuthnCeremony).where(WebAuthnCeremony.expires_at < clock.wall()))
    s.execute(delete(WebAuthnCeremony).where(WebAuthnCeremony.id == _slot(token, kind)))
    s.add(WebAuthnCeremony(id=_slot(token, kind), options=str(Json.write(options)),
                           expires_at=clock.wall() + VALIDITY_MILLIS))


def _take(s, token, kind):
    """The options waiting in this session, taken: consumed by the one
    statement that finds them, as ``HttpSession.consumeAttribute``."""
    row = None if not token else s.get(WebAuthnCeremony, _slot(token, kind))
    if row is None or s.execute(delete(WebAuthnCeremony).where(WebAuthnCeremony.id == row.id)).rowcount != 1:
        raise WebAuthnException("no_challenge", "No ceremony was waiting in this session: it was not "
                                                "started here, or its challenge has been answered already")
    if row.expires_at < clock.wall():
        raise WebAuthnException("challenge_expired", "The ceremony was started too long ago; start it again")
    return Json.parseObject(row.options)


def _body():
    """The request's JSON object, or None (``WebAuthnAuthenticationFilter.body``)."""
    text = request.get_data(as_text=True)
    if not text or len(text) > MAX_BODY:
        return None
    try:
        parsed = json.loads(text)
    except ValueError:
        return None
    return parsed if isinstance(parsed, dict) else None


def _java(value):
    """A JSON object as the Java map the relying party reads."""
    return Json.parseObject(json.dumps(value))


def _answer(code, body):
    return json_response(body, code, no_store=True)


# -- Signing in

@bp.route("/webauthn/authenticate/options", methods=["POST"])
@security.with_session
def authenticate_options(s):
    refusal = security.same_origin_refusal()
    if refusal is not None:
        return refusal
    token = request.cookies.get(security.SESSION_COOKIE) or security.new_cookie_token()
    options = _operations(s).createCredentialRequestOptions(None)
    _keep(s, token, "auth", options.toStoredMap())
    return security.with_cookie(_answer(200, _python(options.toMap())), token)


@bp.route("/login/webauthn", methods=["POST"])
@security.with_session
def login(s):
    refusal = security.same_origin_refusal()
    if refusal is not None:
        return refusal
    limited = security.signin_limit("signin-webauthn")
    if limited is not None:
        return limited
    try:
        waiting = _take(s, request.cookies.get(security.SESSION_COOKIE), "auth")
        answer = _body()
        if answer is None:
            raise WebAuthnException("malformed", "The request body is not the JSON of a credential")
        assertion = _operations(s).authenticate(PublicKeyCredentialRequestOptions.fromMap(waiting),
                                                _java(answer))
        if str(assertion.getCredential().getLabel()) == RESTORE_LABEL:
            raise WebAuthnException("credential_not_allowed", "A restore key signs in only at the restore endpoint")
        username = str(assertion.getUser().getName())
        if not security.is_enabled(s, username):
            raise WebAuthnException("account_unavailable", "The user this passkey belongs to cannot sign in")
        verified = assertion.isUserVerified()
    except WebAuthnException:
        # The ceremony's own work stays: a counter that moved has moved.
        return security.refused(s, "passkey", "", "WebAuthnException")
    amr = "hwk user mfa" if verified else "hwk"
    return security.signed_in(s, username, "passkey", security.new_session(s, username, False, amr))


# -- Managing the passkeys of the session's account

def _registrant(s):
    """``WebAuthnRegistrationFilter.user``: a sign-in made in this session."""
    row = security.session_of(s)
    if row is None:
        raise Status(403, "Managing passkeys takes a sign-in made in this session")
    return row.username


@bp.route("/webauthn/register/options", methods=["POST"])
@security.with_session
def register_options(s):
    refusal = security.same_origin_refusal()
    if refusal is not None:
        return refusal
    username = _registrant(s)
    options = _operations(s).createPublicKeyCredentialCreationOptions(username)
    _keep(s, request.cookies.get(security.SESSION_COOKIE), "register", options.toMap())
    return _answer(200, _python(options.toMap()))


@bp.route("/webauthn/register", methods=["POST"])
@security.with_session
def register(s):
    refusal = security.same_origin_refusal()
    if refusal is not None:
        return refusal
    username = _registrant(s)
    try:
        options = PublicKeyCredentialCreationOptions.fromMap(
            _take(s, request.cookies.get(security.SESSION_COOKIE), "register"))
        ops = _operations(s)
        user = ops.getUserEntities().findByUsername(username)
        if options is None or user is None or _b64(user.getId()) != _b64(options.getUser().getId()):
            raise WebAuthnException("no_challenge", "The registration that waited in this session was "
                                                    "started by another user")
        body = _body()
        if body is None:
            raise WebAuthnException("malformed", "The request body is not the JSON of a credential")
        credential = body
        label = body.get("label")
        envelope = body.get("publicKey")
        if isinstance(envelope, dict):
            inner = envelope.get("credential")
            if not isinstance(inner, dict):
                raise WebAuthnException("malformed", "The publicKey of the request has no credential")
            credential = inner
            label = envelope.get("label")
        if not isinstance(label, str):
            label = request.args.get("label")
        if isinstance(label, str) and label.strip() == RESTORE_LABEL:
            label = None
        record = ops.registerCredential(options, _java(credential), label if isinstance(label, str) else None)
    except WebAuthnException as refused:
        return _answer(400, {"success": False, "error": str(refused.getReason())})
    # SecurityConfig's audited filter: PASSKEY_ADDED on the 200.
    audit.append(s, username, "PASSKEY_ADDED", username, "")
    return _answer(200, {"success": True, "credentialId": _b64(record.getCredentialId())})


@bp.route("/webauthn/register/<credential>", methods=["DELETE"])
@security.with_session
def remove(s, credential):
    refusal = security.same_origin_refusal()
    if refusal is not None:
        return refusal
    username = _registrant(s)
    credential_id = _unb64(credential)
    row = None if not credential_id else s.get(Passkey, _b64(credential_id))
    holder = s.scalars(select(PasskeyUser).where(PasskeyUser.username == username)).first()
    if row is None or holder is None or row.user_id != holder.id or row.label == RESTORE_LABEL:
        return text_response(404, "Not Found")
    s.delete(row)
    s.flush()
    audit.append(s, username, "PASSKEY_REMOVED", username, "")
    return text_response(204, "")


def _python(java_map):
    """A Java map of the options as the JSON the client reads."""
    return json.loads(str(Json.write(java_map)))
