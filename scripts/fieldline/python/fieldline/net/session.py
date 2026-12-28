"""Who is signed in, and the tokens that say so.

Signing in is OAuth's authorization-code flow with PKCE against the app's
own server, made without a browser: the app shows its own sign-in screen,
posts the password to the server for a short-lived session, exchanges the
session for an authorization code and the code for tokens. The password is
sent once, to the server that owns it, and is never stored; what is stored
is the token pair, in the device's secure storage.

From then on OidcRequestAuthorizer does the work: it puts the access token
on every request under ``/api``, renews it shortly before it expires, and
renews and retries when the server refuses one. When renewing fails -- the
refresh token ran out, or the account was suspended -- it says so, and the
app goes back to the welcome screen.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.io import ConnectionRequest, JSONParser, NetworkManager, RequestAuthorizer, Util
from java.com.codename1.io.oidc import (OidcClient, OidcConfiguration, OidcRequestAuthorizer, OidcTokens,
                                        PkceChallenge, SecureStorageTokenStore)
from java.com.codename1.ui import CN
from java.java.io import ByteArrayInputStream, InputStreamReader

from fieldline import appconfig, prefs
from fieldline.net import api

_STORE_PREFIX = "fieldline"
_SESSION_COOKIE = "CN1SESSION"

_base = None
_client = None
_authorizer = None
_store = None
_user = None
_onSignedOut = None
# Counts the sessions: moved on whenever the server changes, an account
# signs in, or the session ends. An answer to a request made in an
# earlier session describes somebody who is no longer signed in here --
# another server's account, or the account before a sign-out on this
# one -- and is dropped rather than installed for whoever is now.
_session = 0


def _ended():
    global _session
    setUser(None)
    _session += 1
    if _onSignedOut is not None:
        _onSignedOut()


def start(baseUrl):
    """Points the app at a server. Called at start-up, and again when the
    server address is changed."""
    global _store, _base, _session, _client, _authorizer
    if _store is None:
        # Falls back to ordinary storage where the platform has no keystore
        # to offer, which is the simulator.
        _store = SecureStorageTokenStore().allowPlainStorageFallback(True)
    if _base is not None:
        NetworkManager.getInstance().setAuthorizer(_base + "/api", None)
        if _base != baseUrl:
            # Changing the server ends the session with the old one, and
            # its tokens go with it.
            _store.clear(storeKey(_base))
    _base = baseUrl
    setUser(None)
    _session += 1
    config = (OidcConfiguration.newBuilder()
              .issuer(_base)
              .authorizationEndpoint(_base + "/oauth2/authorize")
              .tokenEndpoint(_base + "/oauth2/token")
              .revocationEndpoint(_base + "/oauth2/revoke")
              .jwksUri(_base + "/oauth2/jwks")
              .build())
    _client = (OidcClient.create(config)
               .setClientId(appconfig.CLIENT_ID)
               .setRedirectUri(appconfig.redirectUri())
               .setScopes("openid", "profile")
               .setTokenStore(_store)
               .setStoreKey(storeKey(_base)))
    _authorizer = OidcRequestAuthorizer(_client)
    _authorizer.install(_base + "/api")
    mine = _authorizer

    # Not when a request to an earlier server, still on its way when the app
    # switched, is refused: that session is over, and this one is not.
    def refused(source, reason):
        if mine is _authorizer:
            _ended()

    mine.addSignInRequiredListener(refused)
    api.connect(_base)


def storeKey(server):
    """Where the tokens issued by one server are kept: under a name made from
    that server's address.

    One name for every server would hand the tokens of the last one to
    whichever address is typed next -- the app would restore them and send
    them, refresh token included, to a server that never issued them.
    Every character that is not a letter or a digit is written as its code,
    so two addresses never share a name and the name is one any platform's
    storage accepts."""
    key = [_STORE_PREFIX, "-"]
    for c in server:
        if ("a" <= c <= "z") or ("A" <= c <= "Z") or ("0" <= c <= "9"):
            key.append(c)
        else:
            code = ord(c)
            if code > 0xFFFF:
                # Java walks UTF-16 units, so a character outside the basic
                # plane is two of them; the name has to stay the same.
                code -= 0x10000
                units = [0xD800 + (code >> 10), 0xDC00 + (code & 0x3FF)]
            else:
                units = [code]
            for unit in units:
                key.append("_" + format(unit, "x") + "_")
    return "".join(key)


def useStore(tokens):
    """Keeps the tokens somewhere else. The tests keep them in memory, so one
    run leaves nothing behind for the next."""
    global _store
    _store = tokens


def onSignedOut(handler):
    """What to do when the session ends without the user asking: go back to
    the welcome screen."""
    global _onSignedOut
    _onSignedOut = handler


def serverUrl():
    return _base


def user():
    """The signed-in user as the server last described them, or None."""
    return _user


def isSomebody(described):
    """Whether an answer about who is signed in names somebody. The page of a
    network that wants a password first does not."""
    return described is not None and bool(described.username())


def number():
    """Which session this is. An answer that was waited for in one is not the
    next one's, not even when the same account signed in again."""
    return _session


def setUser(described):
    global _user
    _user = described
    if described is not None and described.username() is not None:
        # What the device keeps about one person is not the next one's.
        prefs.ownedBy(owner(described.username()))


def owner(username=None):
    """Who what the device keeps belongs to. With no argument, the signed-in
    account, or None. With a name: the device's name for the account
    ``username`` on the server in use. A name is unique on one server only:
    the same e-mail address signed in to two servers is two accounts, and
    what one left -- recent places, a change it has not sent yet -- is not
    the other's to see or send."""
    if username is None:
        if _user is None or _user.username() is None:
            return None
        return owner(_user.username())
    return storeKey("" if _base is None else _base) + "/" + accountName(username)


def restore(signedIn, signedOut, unreachable):
    """Picks up the session a previous run left, if it is still good.

    signedIn: there is a session, and user() is set.
    signedOut: there is none.
    unreachable(status, message): there may be one, but nothing was heard about
    it: the server or something in front of it did not say, the access token
    could not be renewed just now, or the device does not give the tokens out,
    as before it is unlocked. The status is 0 unless the server answered."""
    # Loading the tokens can outlast the session it was asked in -- the
    # server is changed while it reads -- and then neither answer is this
    # session's to act on: see _session.
    asked = _session

    def loaded(tokens):
        if asked != _session:
            return
        if tokens is None or tokens.getAccessToken() is None:
            signedOut()
            return

        # A refusal that is final has ended the session by the time this fails,
        # and is told to the handler of onSignedOut().
        refreshUser(signedIn, unreachable)

    def failed(err):
        if asked == _session:
            unreachable(0, "")

    _authorizer.load().ready(loaded).except_(failed)


def refreshUser(done, failed):
    """Asks the server who this is. The roles in the answer decide which modes
    the app offers, so it is asked again whenever that could have changed."""
    # An answer from a session that has since ended -- the server was
    # changed while an approval poll waited, or the account signed out
    # and another signed in -- describes that account, not this one;
    # it is dropped. See _session.
    asked = _session

    def ok(described):
        if asked != _session:
            return
        if not isSomebody(described):
            failed(0, "Could not reach the server. Check your connection.")
            return
        setUser(described)
        done()

    def err(status, message):
        if asked == _session:
            failed(status, message)

    api.account().me(Net.to(ok, err))


def accountName(email):
    """An e-mail address the way the server names its account: trimmed, with
    its ASCII letters in lower case (``Accounts.email`` on the server). Signing
    in as ``Tech@Fieldline.example`` must reach, and record its mode under, the
    same account as ``tech@fieldline.example``. Folded by hand, ASCII only, as
    the Java edition does: it must agree with the server whatever the locale."""
    if email is None:
        return None
    # Java's trim() removes every character up to the space, nothing else.
    chars = []
    for c in email.strip("".join(chr(i) for i in range(33))):
        if "A" <= c <= "Z":
            c = chr(ord(c) + (ord("a") - ord("A")))
        chars.append(c)
    return "".join(chars)


def signIn(email, password, done, failed):
    """Signs in with an e-mail address and password."""
    # The server can be changed while the sign-in is under way, and
    # start() then puts a new authorizer in place. Tokens the old server
    # issued are dropped rather than installed in the new one, which would
    # send them -- the refresh token too -- to a server that never issued
    # them. See _session.
    asked = _session

    def got(tokens):
        global _session
        if asked != _session:
            return
        _session += 1
        # Those of a session that could not be used again.
        _revoke()
        _authorizer.setTokens(tokens)
        _store.save(storeKey(_base), tokens)
        refreshUser(done, failed)

    authenticate(email, password, got, failed)


def authenticate(email, password, got, failed):
    """Exchanges an e-mail address and password for tokens, and does nothing
    with them: signIn is this, and then keeping what comes back."""
    pkce = PkceChallenge.generate()
    # Any unguessable value does for the state; this is one.
    state = PkceChallenge.generate().getVerifier()
    # In a browser the app sees neither the session cookie nor a redirect:
    # the browser keeps the first and follows the second. So there the
    # password's answer is its status, and the code is read from the page
    # the redirect ends on -- see appconfig.redirectUri().
    web = appconfig.pageOrigin() is not None
    redirect = appconfig.redirectUri()

    # Every step goes to the server the sign-in started with, and none goes
    # anywhere once the user has changed server: the session cookie of
    # step 1 and the verifier of step 3 are only for the first server, and
    # a new one that received them could replay them there for tokens.
    server = _base
    # 1. The password, for a session.
    login = _Step("POST", server + "/login")
    login.addArgument("username", accountName(email))
    login.addArgument("password", password)

    def afterLogin():
        if server != _base:
            failed(0, "The server changed. Sign in again.")
            return
        if login.status == 0:
            failed(0, "Could not reach the server. Check your connection.")
            return
        if login.status == 429:
            failed(429, "Too many attempts. Wait a minute and try again.")
            return
        if login.status == 401:
            failed(401, "That e-mail and password do not match an account.")
            return
        if login.status != 200 if web else login.session is None:
            # A server that fails, or the page of a network that wants a
            # password first: it says nothing about this one.
            failed(login.status, "Signing in failed. Try again.")
            return
        # 2. The session, for an authorization code.
        authorize = _Step("GET", server + "/oauth2/authorize")
        if web:
            # Or a session that did not take is answered with a page.
            authorize.addRequestHeader("Accept", "application/json")
        else:
            authorize.addRequestHeader("Cookie", login.session)
        authorize.addArgument("response_type", "code")
        authorize.addArgument("client_id", appconfig.CLIENT_ID)
        authorize.addArgument("redirect_uri", redirect)
        authorize.addArgument("scope", "openid profile")
        authorize.addArgument("state", state)
        authorize.addArgument("code_challenge", pkce.getChallenge())
        authorize.addArgument("code_challenge_method", pkce.getMethod())

        def afterAuthorize():
            if server != _base:
                failed(0, "The server changed. Sign in again.")
                return
            code = authorize.answer("code") if web else parameter(authorize.location, "code")
            returned = authorize.answer("state") if web else parameter(authorize.location, "state")
            # The state has to come back as it went: a code that arrives
            # with another was not issued for this sign-in.
            if code is None or state != returned:
                failed(authorize.status, "Signing in failed. Try again.")
                return
            # 3. The code, for tokens.
            token = _Step("POST", server + "/oauth2/token")
            token.addArgument("grant_type", "authorization_code")
            token.addArgument("code", code)
            token.addArgument("redirect_uri", redirect)
            token.addArgument("code_verifier", pkce.getVerifier())
            token.addArgument("client_id", appconfig.CLIENT_ID)

            def afterToken():
                if server != _base:
                    failed(0, "The server changed. Sign in again.")
                    return
                tokens = token.tokens() if token.status == 200 else None
                if tokens is None or tokens.getAccessToken() is None:
                    failed(token.status, "Signing in failed. Try again.")
                    return
                # 4. The session has done its work, and is ended rather
                # than left to run out: in a browser it is a cookie that
                # would go on signing this user in to whoever sat down
                # next. Nothing waits on the answer; the tokens stand
                # without it.
                end = _Step("POST", server + "/logout")
                if not web:
                    end.addRequestHeader("Cookie", login.session)
                end.send(lambda: None)
                got(tokens)

            token.send(afterToken)

        authorize.send(afterAuthorize)

    login.send(afterLogin)


def _revoke():
    tokens = _authorizer.getTokens()
    if tokens is not None and tokens.getRefreshToken() is not None:
        # Sent and not waited for. Signing out is something the user does
        # to this phone, as is signing in as somebody else, and it is done
        # here whether or not the server answers: the tokens are gone from
        # the device either way. A revocation that is lost leaves a refresh
        # token only someone who already copied it off the phone could use,
        # and it expires on its own; holding the sign-out until the network
        # allows would trap the user signed in on a phone with no connection.
        _client.revoke(tokens.getRefreshToken())


def signOut(done):
    """Signs out: the refresh token is revoked at the server, so the session
    is over there too and not only forgotten here."""
    global _session
    _revoke()
    setUser(None)
    _session += 1
    _authorizer.signOut().ready(lambda cleared: done()).except_(lambda err: done())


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
    """One request of the sign-in. It follows no redirect and keeps no cookie
    jar, because the redirect and the cookie are the answers it is after;
    and it carries no bearer token, because there is not one yet."""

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
        # A silent request tells of a lost connection here and nowhere else.
        self.addExceptionListener(self._lost)

    def send(self, nxt):
        self.then = nxt
        NetworkManager.getInstance().addToQueue(self)

    def answer(self, name):
        """A text member of the JSON this request was answered with, or None."""
        if self.status != 200 or self.body is None:
            return None
        try:
            json = JSONParser().parseJSON(InputStreamReader(ByteArrayInputStream(self.body), "UTF-8"))
            value = None if json is None else json.get(name)
            return value if isinstance(value, str) else None
        except Exception:
            return None

    def tokens(self):
        try:
            data = self.body if self.body is not None else []
            json = JSONParser().parseJSON(InputStreamReader(ByteArrayInputStream(data), "UTF-8"))
            return OidcTokens.fromTokenResponse(json, None)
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

    def _lost(self, failed):
        self.status = 0
        self._report()

    def _report(self):
        if not self.reported:
            self.reported = True
            CN.callSerially(self.then)
