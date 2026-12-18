"""The WebSocket the server pushes changes down: a post got a reaction,
someone followed you, a report came in.

It only ever says *that* something changed. What it now is, the app
asks for over the REST API, which stays the one source of truth -- so a frame
that is lost, or a socket that is down, costs a few seconds and nothing else.
Every screen that listens here also polls, slowly while the socket is up and
faster while it is not (``connected`` says which).

A WebSocket handshake cannot carry the bearer token on every platform, so the
connection is let in by a ticket: the app asks for one over the authenticated
API, and the server accepts it once, within half a minute."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import JSONParser, WebSocket, WebSocketState
from java.com.codename1.ui import CN

from plaza.net import api, session

_PING_MILLIS = 25000
# The server closes with this code when the account's roles or standing
# changed: an admin withdrew a mode, or blocked the account.
_CHANGED = 4403

_socket = None
_listener = None
_wanted = False
_connected = False
_attempts = 0
# Counts the connections made, so that what a closed or replaced one still has
# to say -- its onClose, a frame already on its way -- is recognised as stale
# and dropped.
_generation = 0
_pinger = None


class Adapter:
    """What a screen wants to hear about, all of it on the EDT. Everything is
    ignored, so a screen overrides what it needs."""

    def changed(self, type, frame):
        """A frame arrived: ``type`` is the frame's ``type``, such as ``post``
        or ``notification``, and ``frame`` everything it said."""


def start():
    """Connects, and keeps reconnecting until ``stop``."""
    global _wanted, _attempts
    if _wanted:
        return
    _wanted = True
    _attempts = 0
    _connect()


def stop():
    global _wanted, _connected, _listener, _generation, _pinger, _socket
    _wanted = False
    _connected = False
    _listener = None
    _generation += 1
    if _pinger is not None:
        _pinger.cancel()
        _pinger = None
    if _socket is not None:
        _socket.close()
        _socket = None


def listen(current):
    """The one screen that is listening: the one on display."""
    global _listener
    _listener = current


def current():
    return _listener


def connected():
    return _connected


def _connect():
    global _generation
    if not _wanted or not WebSocket.isSupported():
        return
    _generation += 1
    mine = _generation

    def got(ticket):
        if mine == _generation and _wanted:
            _open(ticket.ticket(), mine)

    api.account().liveTicket(Net.to(got, lambda status, message: _lost(mine)))


def _open(ticket, mine):
    global _socket
    base = session.serverUrl()
    # http -> ws and https -> wss: the scheme keeps its "s".
    url = "ws" + base[4:] + "/ws/live?ticket=" + ticket
    # The handlers run on the socket's thread, so each hands its news to the
    # EDT, where the rest of the app lives.
    _socket = (WebSocket.build(url)
               .onConnect(lambda ws: CN.callSerially(lambda: _opened(mine)))
               .onTextMessage(lambda ws, text: CN.callSerially(lambda: _frame(text, mine)))
               .onClose(lambda ws, code, reason: CN.callSerially(lambda: _closed(mine, code)))
               .onError(lambda ws, err: CN.callSerially(lambda: _lost(mine)))
               .connect(10000))


def _ping(mine):
    if mine == _generation and _socket is not None and _socket.getReadyState() == WebSocketState.OPEN:
        _socket.send('{"type":"ping"}')


def _opened(mine):
    global _connected, _attempts, _pinger
    if mine != _generation:
        return
    _connected = True
    _attempts = 0
    if _pinger is not None:
        _pinger.cancel()
    # Something has to cross an idle connection now and then, or a proxy on the
    # way decides it is dead.
    _pinger = CN.setInterval(_PING_MILLIS, lambda: _ping(mine))


def _closed(mine, code):
    if code == _CHANGED and mine == _generation and _wanted:
        # The account the app has cached is no longer the account the server
        # knows: ask again, and go back home if the answer opens another mode,
        # so a withdrawn mode is not left open and refused at every request.
        # Reconnecting below happens as for any loss.
        from plaza.ui import nav
        session.refreshUser(nav.refreshed, lambda status, message: None)
    _lost(mine)


def _lost(mine):
    global _connected, _generation, _socket, _attempts
    if mine != _generation or not _wanted:
        return
    _connected = False
    _generation += 1
    waiting = _generation
    if _socket is not None:
        _socket.close()
        _socket = None
    # 1, 2, 4 ... 32 seconds, and then every 32.
    delay = 1000 << min(_attempts, 5)
    _attempts += 1

    # Only if nothing has happened to the channel in the meantime. Stopped and
    # started again during the wait, it has a connection of its own by now.
    def again():
        if waiting == _generation:
            _connect()

    CN.setTimeout(delay, lambda: CN.callSerially(again))


def _frame(text, mine):
    if mine != _generation or _listener is None:
        return
    try:
        message = JSONParser.parseJSON(text)
    except Exception:
        return
    if message is None:
        return
    _listener.changed(_text(message, "type"), message)


def _text(m, key):
    value = m.get(key)
    return value if isinstance(value, str) else ""
