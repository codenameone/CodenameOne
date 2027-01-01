"""The WebSocket the server pushes changes down: a job moved on, a new plan
was published, a technician moved.

It only ever says *that* something changed. What the job or the plan now is,
the app asks for over the REST API, which stays the one source of truth. What
was not heard while the socket was down is made up for when it is back: every
screen that listens here is told that the work changed.

A WebSocket handshake cannot carry the bearer token on every platform, so
the connection is let in by a ticket: the app asks for one over the
authenticated API, and the server accepts it once, within half a minute.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.io import JSONParser, WebSocket, WebSocketState
from java.com.codename1.ui import CN

from fieldline.net import api, session


class Adapter:
    """What a screen wants to hear about; all of it arrives on the EDT. This
    one ignores everything, to override the part a screen wants."""

    def jobChanged(self, id, status):
        """A job changed: its status, or (``PHOTO``) its evidence."""

    def scheduleChanged(self, runId, summary):
        """The scheduler published a new plan."""

    def workChanged(self):
        """Work done on a phone arrived at the server, or there may have been
        news that was not heard."""

    def technicianMoved(self, techId, lat, lng):
        """A technician reported where they are. Dispatchers only."""


_PING_MILLIS = 25000
# The server closes with this code when the account's roles or standing
# changed: an admin withdrew a mode, or blocked the account.
_CHANGED = 4403
_HOME = object()


class _State:
    socket = None
    wanted = False
    # Whether there may be news that no connection was open for.
    missed = False
    # Whether the screens are about to be told that the work changed.
    telling = False
    attempts = 0
    # Counts the connections made, so that what a closed or replaced one
    # still has to say -- its onClose, a frame already on its way -- is
    # recognised as stale and dropped.
    generation = 0
    pinger = None


_s = _State()
# Every screen that is listening, by its owner: the home screen and, on top
# of it, an open job. A dict keeps them in the order they asked.
_listeners = {}


def start():
    """Connects, and keeps reconnecting until stop()."""
    if _s.wanted:
        return
    _s.wanted = True
    # The screens load before the first connection opens.
    _s.missed = True
    _s.attempts = 0
    _connect()


def stop():
    _s.wanted = False
    _s.missed = False
    _listeners.clear()
    _s.generation += 1
    if _s.pinger is not None:
        _s.pinger.cancel()
        _s.pinger = None
    if _s.socket is not None:
        _s.socket.close()
        _s.socket = None


def listen(owner, current):
    """A listener of ``owner``'s, beside the home screen's. A second call for
    the same owner replaces the first; None stops it."""
    if current is None:
        _listeners.pop(owner, None)
    else:
        _listeners[owner] = current


def listenHome(current):
    """The home screen's listener; a later home screen replaces it."""
    listen(_HOME, current)


def unlisten(owner):
    _listeners.pop(owner, None)


def _connect():
    if not _s.wanted or not WebSocket.isSupported():
        return
    _s.generation += 1
    mine = _s.generation

    def got(ticket):
        if mine == _s.generation and _s.wanted:
            _open(ticket.ticket(), mine)

    api.account().liveTicket(Net.to(got, lambda status, message: _lost(mine)))


def _open(ticket, mine):
    base = session.serverUrl()
    # http -> ws and https -> wss: the scheme keeps its "s".
    url = "ws" + base[4:] + "/ws/live?ticket=" + ticket
    # The handlers run on the socket's thread, so each hands its news to the
    # EDT, where the rest of the app lives.
    _s.socket = (WebSocket.build(url)
                 .onConnect(lambda ws: CN.callSerially(lambda: _opened(mine)))
                 .onTextMessage(lambda ws, text: CN.callSerially(lambda: _frame(text, mine)))
                 .onClose(lambda ws, code, reason: CN.callSerially(lambda: _closed(mine, code)))
                 .onError(lambda ws, err: CN.callSerially(lambda: _lost(mine)))
                 .connect(10000))


def _opened(mine):
    if mine != _s.generation:
        return
    _s.attempts = 0
    if _s.missed:
        _s.missed = False
        _soon()
    if _s.pinger is not None:
        _s.pinger.cancel()

    def ping():
        if (mine == _s.generation and _s.socket is not None
                and _s.socket.getReadyState() == WebSocketState.OPEN):
            _s.socket.send("{\"type\":\"ping\"}")

    # Something has to cross an idle connection now and then, or a proxy on
    # the way decides it is dead.
    _s.pinger = CN.setInterval(_PING_MILLIS, ping)


def _closed(mine, code):
    if code == _CHANGED and mine == _s.generation and _s.wanted:
        # The account the app has cached is no longer the account the server
        # knows: ask again, and go back home if the answer opens another
        # mode, so a withdrawn mode is not left open and refused at every
        # request. Reconnecting below happens as for any loss.
        from fieldline.ui import nav
        session.refreshUser(nav.refreshed, lambda status, message: None)
    _lost(mine)


def _lost(mine):
    if mine != _s.generation or not _s.wanted:
        return
    _s.missed = True
    _s.generation += 1
    waiting = _s.generation
    if _s.socket is not None:
        _s.socket.close()
        _s.socket = None
    # 1, 2, 4 ... 32 seconds, and then every 32.
    delay = 1000 << min(_s.attempts, 5)
    _s.attempts += 1

    def again():
        if waiting == _s.generation:
            _connect()

    # Only if nothing has happened to the channel in the meantime. Stopped and
    # started again during the wait, it has a connection of its own by now,
    # and connecting here as well would take that one's place: its callbacks
    # would go unheard and its socket would be left open.
    CN.setTimeout(delay, lambda: CN.callSerially(again))


def _soon():
    """Tells every screen that the work changed, a second from now and once for
    all that arrives until then: a phone back from a day without a network
    sends many changes."""
    if _s.telling:
        return
    _s.telling = True

    def tell():
        _s.telling = False
        for listener in list(_listeners.values()):
            listener.workChanged()

    CN.setTimeout(1000, lambda: CN.callSerially(tell))


def _frame(text, mine):
    if mine != _s.generation or not _listeners:
        return
    try:
        json = JSONParser.parseJSON(text)
    except Exception:
        return
    if json is None:
        return
    kind = json.get("type")
    if kind == "sync":
        _soon()
        return
    # A copy: a listener may stop listening, or open a screen that starts.
    for listener in list(_listeners.values()):
        if kind == "job":
            listener.jobChanged(_text(json, "id"), _text(json, "status"))
        elif kind == "schedule":
            listener.scheduleChanged(_text(json, "run"), _text(json, "summary"))
        elif kind == "tech":
            listener.technicianMoved(_text(json, "id"), _number(json, "lat"), _number(json, "lng"))


def _text(json, key):
    value = json.get(key)
    return value if isinstance(value, str) else ""


def _number(json, key):
    value = json.get(key)
    return float(value) if isinstance(value, (int, float)) else 0.0
