"""Who is signed in, and the tokens that say so.

Signing in is OAuth's authorization-code flow with PKCE against the bank's
own server, made without a browser: the password (and the authenticator
code, when the account has one) goes to the server for a short-lived
session, the session is exchanged for an authorization code and the code
for tokens. The password is sent once and never kept; the tokens are kept
in secure storage, sealed under the app key (SealedStorage), so they read
as nothing while the app is locked.

From then on OidcRequestAuthorizer puts the access token on every request
under ``/api``, renews it, and says when it cannot: the app then goes back
to the sign-in screen.
"""
from java.com.codename1.io import (ConnectionRequest, JSONParser, NetworkManager, Preferences,
                                   RequestAuthorizer, Util)
from java.com.codename1.io.oidc import (OidcClient, OidcConfiguration, OidcRequestAuthorizer, OidcTokens,
                                        PkceChallenge, SecureStorageTokenStore, TokenStore)
from java.com.codename1.io.webauthn import (PublicKeyCredentialCreationOptions,
                                            PublicKeyCredentialRequestOptions, WebAuthnClient)
from java.com.codename1.security import SecureStorage
from java.com.codename1.ui import CN
from java.com.codename1.util import Base64
from java.java.io import ByteArrayInputStream, InputStreamReader

from bastion import appconfig
from bastion.net import api, net
from bastion.security.sealedstorage import SealedStorage

_STORE_PREFIX = "bastion"
_SESSION_COOKIE = "CN1SESSION"
# A preference set while tokens are stored for a server. The tokens
# themselves cannot be read while the app is locked, so this is how start-up
# knows there is a session to unlock into.
_HELD = "bastion.session."
PASSKEY_REQUIRED = ("This account signs in with its passkey. "
                    "Use the passkey, or ask the bank to help you recover the account.")


class _State:
    base = None
    client = None
    authorizer = None
    store = None
    user = None
    onSignedOut = None
    session = 0
    keepForPasskey = False
    ceremonyServer = None
    ceremonyCookie = None


_s = _State()


class Pending:
    """A password accepted, the authenticator code still wanted."""

    def __init__(self, server, cookie):
        self.server = server
        self.cookie = cookie


class Marked(TokenStore):
    """Keeps the tokens in ``inner`` and notes in the preferences that it
    does, so start-up can tell a stored session from none without opening
    one."""

    def __init__(self, inner):
        super().__init__()
        self.inner = inner

    def load(self, key):
        loaded = self.inner.load(key)

        def seen(tokens):
            if tokens is None or tokens.getAccessToken() is None:
                Preferences.delete(_HELD + key)

        loaded.ready(seen)
        return loaded

    def save(self, key, tokens):
        saved = self.inner.save(key, tokens)

        def done(ok):
            if ok:
                Preferences.set(_HELD + key, True)

        saved.ready(done)
        return saved

    def clear(self, key):
        Preferences.delete(_HELD + key)
        return self.inner.clear(key)


def _signInRequired(source, reason):
    _s.user = None
    _s.session += 1
    if _s.onSignedOut is not None:
        _s.onSignedOut()


def start(baseUrl):
    """Points the app at a server."""
    if _s.store is None:
        _s.store = Marked(SecureStorageTokenStore(SealedStorage(SecureStorage.getInstance()))
                          .allowPlainStorageFallback(CN.isSimulator()))
    if _s.base is not None:
        NetworkManager.getInstance().setAuthorizer(_s.base + "/api", None)
        if _s.base != baseUrl:
            _s.store.clear(storeKey(_s.base))
    _s.base = baseUrl
    _s.user = None
    _s.session += 1
    config = (OidcConfiguration.newBuilder()
              .issuer(_s.base)
              .authorizationEndpoint(_s.base + "/oauth2/authorize")
              .tokenEndpoint(_s.base + "/oauth2/token")
              .revocationEndpoint(_s.base + "/oauth2/revoke")
              .jwksUri(_s.base + "/oauth2/jwks")
              .build())
    _s.client = (OidcClient.create(config)
                 .setClientId(appconfig.CLIENT_ID)
                 .setRedirectUri(appconfig.redirectUri())
                 .setScopes("openid", "profile")
                 .setTokenStore(_s.store)
                 .setStoreKey(storeKey(_s.base)))
    _s.authorizer = OidcRequestAuthorizer(_s.client)
    _s.authorizer.install(_s.base + "/api")
    _s.authorizer.addSignInRequiredListener(_signInRequired)
    api.connect(_s.base)


def storeKey(server):
    """Where one server's tokens are kept: a name made from its address, so
    one server's tokens are never sent to another."""
    key = [_STORE_PREFIX, "-"]
    for c in server:
        if ("a" <= c <= "z") or ("A" <= c <= "Z") or ("0" <= c <= "9"):
            key.append(c)
        else:
            key.append("_" + format(ord(c), "x") + "_")
    return "".join(key)


def onSignedOut(handler):
    _s.onSignedOut = handler


def serverUrl():
    return _s.base


def user():
    return _s.user


def epoch():
    """Changes whenever the session does; an answer asked for under another
    epoch is dropped (net.to)."""
    return _s.session


def suspend():
    """The app locked: the tokens leave memory and every call in flight is
    dropped when it answers."""
    endPasskeySession()
    _s.user = None
    _s.session += 1
    if _s.authorizer is not None:
        _s.authorizer.setTokens(None)


def resealTokens():
    """Stores the tokens again, sealed under the app key as it is now."""
    tokens = None if _s.authorizer is None else _s.authorizer.getTokens()
    if tokens is not None and _s.base is not None:
        _s.store.save(storeKey(_s.base), tokens)


def username():
    return None if _s.user is None else _s.user.username()


def hasStoredSession():
    return _s.base is not None and Preferences.get(_HELD + storeKey(_s.base), False)


def hasTokens():
    tokens = None if _s.authorizer is None else _s.authorizer.getTokens()
    return tokens is not None and tokens.getAccessToken() is not None


def restore(signedIn, signedOut, unreachable):
    """Picks up the stored session, if it is still good."""
    asked = _s.session

    def loaded(tokens):
        if asked != _s.session:
            return
        if tokens is None or tokens.getAccessToken() is None:
            signedOut()
            return

        def refreshFailed(status, message):
            if status == 0:
                unreachable()
            else:
                signedOut()

        refreshUser(signedIn, refreshFailed)

    def failed(err):
        if asked == _s.session:
            signedOut()

    _s.authorizer.load().ready(loaded).except_(failed)


def refreshUser(done, failed):
    asked = _s.session

    def ok(described):
        if asked != _s.session:
            return
        _s.user = described
        done()

    def err(status, message):
        if asked == _s.session:
            failed(status, message)

    api.account().me(net.to(ok, err))


def accountName(email):
    """An e-mail address the way the server names its account: trimmed, ASCII
    letters in lower case."""
    if email is None:
        return None
    return appconfig.asciiLower(email.strip())


def _web():
    return appconfig.pageOrigin() is not None


def signIn(email, password, needsCode, done, failed):
    """Signs in with a password. ``needsCode`` gets a Pending when the account
    also wants its authenticator code."""
    server = _s.base
    login = _Step("POST", server + "/login")
    login.addArgument("username", accountName(email))
    login.addArgument("password", password)

    def after():
        web = _web()
        if server != _s.base:
            failed(0, "The server changed. Sign in again.")
        elif login.status == 0:
            failed(0, "Could not reach the server. Check your connection.")
        elif login.status == 429:
            failed(429, "Too many attempts. Wait a minute and try again.")
        elif login.status == 423:
            failed(423, "This account is locked for a while after too many attempts.")
        elif login.status == 403:
            failed(403, PASSKEY_REQUIRED)
        elif ((login.status == 200 and not login.signedIn()) if web
              else (login.session is not None and login.status == 302 and login.location is not None
                    and "/login/mfa" in login.location)):
            needsCode(Pending(server, login.session))
        elif login.status == 200 and (login.signedIn() if web else login.session is not None):
            _authorize(server, login.session, done, failed)
        else:
            failed(401, "That e-mail and password do not match an account.")

    login.send(after)


def submitCode(pending, code, done, failed):
    """The second step: the six digits from the authenticator app, or a
    recovery code."""
    mfa = _Step("POST", pending.server + "/login/mfa")
    mfa.cookie(pending.cookie)
    mfa.addArgument("code", "" if code is None else code.strip())

    def after():
        if pending.server != _s.base:
            failed(0, "The server changed. Sign in again.")
        elif mfa.status == 0:
            failed(0, "Could not reach the server. Check your connection.")
        elif mfa.status == 429:
            failed(429, "Too many attempts. Wait a minute and try again.")
        elif mfa.status == 403:
            failed(403, "This account signs in with its passkey. Without it, enter "
                        "one of your recovery codes.")
        elif mfa.status == 200 and (not _web() or mfa.signedIn()):
            _authorize(pending.server, mfa.session if mfa.session is not None else pending.cookie,
                       done, failed)
        else:
            failed(401, "That code is not right. Codes change every 30 seconds.")

    mfa.send(after)


def passkeysSupported():
    return WebAuthnClient.isSupported()


def signInWithPasskey(done, failed):
    server = _s.base
    options = _Step("POST", server + "/webauthn/authenticate/options")
    options.json("{}")

    def afterOptions():
        if server != _s.base or options.status != 200 or (not _web() and options.session is None):
            failed(options.status, "Passkey sign-in is not available right now.")
            return
        try:
            request = PublicKeyCredentialRequestOptions.fromJson(options.text())
        except Exception:
            failed(options.status, "Passkey sign-in is not available right now.")
            return

        def signed(credential):
            login = _Step("POST", server + "/login/webauthn")
            login.cookie(options.session)
            login.json(credential.toJson())

            def afterLogin():
                if server != _s.base:
                    failed(0, "The server changed. Sign in again.")
                elif login.status == 200 and login.answer("authenticated") == "true":
                    _authorize(server, login.session if login.session is not None else options.session,
                               done, failed)
                else:
                    failed(401, "That passkey was not accepted.")

            login.send(afterLogin)

        WebAuthnClient.getInstance().get(request).ready(signed).except_(
            lambda err: failed(-1, "Passkey sign-in was cancelled."))

    options.send(afterOptions)


def _authorize(server, cookie, done, failed):
    """Exchanges the server session for tokens: an authorization code with
    PKCE, then the code for the token pair."""
    asked = _s.session
    pkce = PkceChallenge.generate()
    state = PkceChallenge.generate().getVerifier()
    authorize = _Step("GET", server + "/oauth2/authorize")
    authorize.cookie(cookie)
    if _web():
        authorize.addRequestHeader("Accept", "application/json")
    authorize.addArgument("response_type", "code")
    authorize.addArgument("client_id", appconfig.CLIENT_ID)
    authorize.addArgument("redirect_uri", appconfig.redirectUri())
    authorize.addArgument("scope", "openid profile")
    authorize.addArgument("state", state)
    authorize.addArgument("code_challenge", pkce.getChallenge())
    authorize.addArgument("code_challenge_method", pkce.getMethod())

    def afterAuthorize():
        web = _web()
        code = authorize.answer("code") if web else parameter(authorize.location, "code")
        returned = authorize.answer("state") if web else parameter(authorize.location, "state")
        if server != _s.base or code is None or state != returned:
            failed(authorize.status, "Signing in failed. Try again.")
            return
        token = _Step("POST", server + "/oauth2/token")
        token.addArgument("grant_type", "authorization_code")
        token.addArgument("code", code)
        token.addArgument("redirect_uri", appconfig.redirectUri())
        token.addArgument("code_verifier", pkce.getVerifier())
        token.addArgument("client_id", appconfig.CLIENT_ID)

        def afterToken():
            tokens = token.tokens() if token.status == 200 else None
            if server != _s.base or asked != _s.session or tokens is None \
                    or tokens.getAccessToken() is None:
                failed(token.status, "Signing in failed. Try again.")
                return
            if _s.keepForPasskey:
                # Adding a passkey needs the server session the password just
                # opened; it is ended when the ceremony is.
                _s.keepForPasskey = False
                _s.ceremonyServer = server
                _s.ceremonyCookie = "" if cookie is None else cookie
            else:
                _endServerSession(server, cookie)
            _s.session += 1
            _s.authorizer.setTokens(tokens)
            _s.store.save(storeKey(_s.base), tokens)
            refreshUser(done, failed)

        token.send(afterToken)

    authorize.send(afterAuthorize)


def keepSessionForPasskey():
    _s.keepForPasskey = True


def canAddPasskey():
    return (_s.ceremonyCookie is not None and _s.base is not None and _s.base == _s.ceremonyServer
            and passkeysSupported())


def addPasskey(label, done, failed):
    server = _s.ceremonyServer
    cookie = _s.ceremonyCookie
    if not canAddPasskey():
        failed(0, "Sign in again to add a passkey.")
        return
    options = _Step("POST", server + "/webauthn/register/options")
    options.cookie(cookie)
    options.json("{}")

    def afterOptions():
        create = None
        if options.status == 200:
            try:
                create = PublicKeyCredentialCreationOptions.fromJson(options.text())
            except Exception:
                create = None
        if create is None or server != _s.base:
            endPasskeySession()
            failed(options.status, "Passkeys are not available right now.")
            return

        def created(credential):
            register = _Step("POST", server + "/webauthn/register")
            register.cookie(cookie)
            register.json("{\"publicKey\":{\"credential\":" + credential.toJson()
                          + ",\"label\":\"" + jsonText(label) + "\"}}")

            def afterRegister():
                endPasskeySession()
                if register.status == 200 and register.answer("success") == "true":
                    done()
                else:
                    failed(register.status, "That passkey was not saved.")

            register.send(afterRegister)

        def cancelled(err):
            endPasskeySession()
            failed(-1, "Creating the passkey was cancelled.")

        WebAuthnClient.getInstance().create(create).ready(created).except_(cancelled)

    options.send(afterOptions)


def endPasskeySession():
    _s.keepForPasskey = False
    if _s.ceremonyCookie is not None:
        _endServerSession(_s.ceremonyServer, _s.ceremonyCookie)
    _s.ceremonyCookie = None
    _s.ceremonyServer = None


def _endServerSession(server, cookie):
    end = _Step("POST", server + "/logout")
    end.cookie(cookie)
    end.send(lambda: None)


def signedInWith(method):
    """True when the access token says this session was opened with
    ``method`` (its ``amr`` claim): "pwd", "otp", "hwk"."""
    tokens = None if _s.authorizer is None else _s.authorizer.getTokens()
    token = None if tokens is None else tokens.getAccessToken()
    first = -1 if token is None else token.find(".")
    second = -1 if first < 0 else token.find(".", first + 1)
    if second < 0:
        return False
    try:
        payload = Base64.decodeUrlSafe(token[first + 1:second])
        if payload is None:
            return False
        claims = JSONParser().parseJSON(InputStreamReader(ByteArrayInputStream(payload), "UTF-8"))
        amr = None if claims is None else claims.get("amr")
        return amr is not None and not isinstance(amr, str) and method in amr
    except Exception:
        return False


def jsonText(text):
    out = []
    for c in text:
        if c == "\"" or c == "\\":
            out.append("\\" + c)
        elif ord(c) < 0x20:
            out.append(" ")
        else:
            out.append(c)
    return "".join(out)


def signOut(done):
    """Signs out: the refresh token is revoked at the server too."""
    endPasskeySession()
    tokens = _s.authorizer.getTokens()
    if tokens is not None and tokens.getRefreshToken() is not None:
        _s.client.revoke(tokens.getRefreshToken())
    _s.user = None
    _s.session += 1
    _s.authorizer.signOut().ready(lambda cleared: done()).except_(lambda err: done())


def parameter(url, name):
    """A parameter of the query string of ``url``, or None."""
    query = -1 if url is None else url.find("?")
    if query < 0:
        return None
    at = query + 1
    while at < len(url):
        end = url.find("&", at)
        if end < 0:
            end = len(url)
        if url.startswith(name + "=", at):
            return Util.decode(url[at + len(name) + 1:end], "UTF-8", False)
        at = end + 1
    return None


class _Step(ConnectionRequest):
    """One request of the sign-in. It follows no redirect and keeps no
    cookie jar -- the redirect and the cookie are the answers it is after --
    and carries no bearer token, since there is none yet."""

    def __init__(self, method, url):
        super().__init__()
        self.status = 0
        self.location = None
        self.session = None
        self.body = None
        self.then = None
        self.reported = False
        self.setUrl(url)
        self.setHttpMethod(method)
        self.setPost("GET" != method)
        self.setFollowRedirects(False)
        self.setCookiesEnabled(False)
        self.setReadResponseForErrors(True)
        self.setDuplicateSupported(True)
        self.setFailSilently(True)
        self.setAuthorizer(RequestAuthorizer.NONE)

    def cookie(self, value):
        # In a browser the page's own cookie jar carries the session.
        if not _web() and value is not None and len(value) > 0:
            self.addRequestHeader("Cookie", value)

    def signedIn(self):
        return self.status == 200 and self.answer("signedIn") == "true"

    def json(self, text):
        self.setContentType("application/json")
        self.addRequestHeader("Accept", "application/json")
        self.setRequestBody(text)

    def send(self, nxt):
        self.then = nxt
        NetworkManager.getInstance().addToQueue(self)

    def text(self):
        return "" if self.body is None else bytes(self.body).decode("utf-8")

    def answer(self, name):
        parsed = self._parse()
        value = None if parsed is None else parsed.get(name)
        if value is None:
            return None
        if value is True:
            return "true"
        if value is False:
            return "false"
        return str(value)

    def tokens(self):
        parsed = self._parse()
        return None if parsed is None else OidcTokens.fromTokenResponse(parsed, None)

    def _parse(self):
        if self.body is None:
            return None
        try:
            return JSONParser().parseJSON(InputStreamReader(ByteArrayInputStream(self.body), "UTF-8"))
        except Exception:
            return None

    def readHeaders(self, connection):
        self.location = self.getHeader(connection, "Location")
        cookies = self.getHeaders(connection, "Set-Cookie")
        if cookies is not None:
            for cookie in cookies:
                if cookie is not None and cookie.startswith(_SESSION_COOKIE + "="):
                    end = cookie.find(";")
                    self.session = cookie if end < 0 else cookie[:end]

    def handleErrorResponseCode(self, code, message):
        self.status = code

    def readResponse(self, input):
        if self.status == 0:
            self.status = self.getResponseCode()
        self.body = Util.readInputStream(input)

    def postResponse(self):
        if self.status == 0:
            self.status = self.getResponseCode()
        self._report()

    def handleException(self, err):
        self.status = 0
        self._report()

    def _report(self):
        if not self.reported:
            self.reported = True
            CN.callSerially(self.then)
