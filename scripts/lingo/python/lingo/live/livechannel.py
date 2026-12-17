"""The WebSocket the server pushes changes down: a live class started or
ended, and the signalling frames of a class in progress.

It mostly says *that* something changed. What a session now is, the app asks
for over the REST API, which stays the one source of truth -- so a frame that
is lost, or a socket that is down, costs a few seconds and nothing else. Every
screen that listens here also polls, slowly while the socket is up and faster
while it is not (``connected()`` says which).

A WebSocket handshake cannot carry the bearer token on every platform, so the
connection is let in by a ticket: the app asks for one over the authenticated
API, and the server accepts it once, within half a minute."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import JSONParser, WebSocket, WebSocketState
from java.com.codename1.ui import CN
from java.java.util import LinkedHashMap

from lingo.net import api, session

_PING_MILLIS = 25000
# The server closes with this code when the account's roles or standing
# changed: an admin withdrew a mode, or blocked the account.
_CHANGED = 4403


class Adapter:
    """What a screen wants to hear about, all of it on the EDT. A listener
    overrides the part it wants."""

    def sessionChanged(self, id, state):
        """A live tutorial the user holds a seat in, or hosts, opened
        (``live``) or closed (``ended``)."""
        pass

    def signal(self, room, sender, senderName, host, kind, data):
        """WebRTC signalling from someone in a live session: ``kind`` is
        ``hello``, ``offer``, ``answer``, ``ice`` or ``bye``."""
        pass


_socket = None
# Every screen that is listening, by its owner: the home screen and, on top
# of it, a live room -- in the order they asked.
_listeners = {}
_HOME = "home"
_wanted = False
_connected = False
_attempts = 0
# Counts the connections made, so that what a closed or replaced one still
# has to say is recognised as stale and dropped.
_generation = 0
_pinger = None


def signal(room, to, kind, data):
    """Sends signalling to the others in live session ``room``, or to ``to``
    alone. False when the channel is down."""
    if _socket is None or not _connected:
        return False
    frame = LinkedHashMap()
    frame.put("type", "signal")
    frame.put("room", room)
    frame.put("to", "" if to is None else to)
    frame.put("kind", kind)
    frame.put("data", "" if data is None else data)
    _socket.send(JSONParser.mapToJson(frame))
    return True


def start():
    """Connects, and keeps reconnecting until stop()."""
    global _wanted, _attempts
    if _wanted:
        return
    _wanted = True
    _attempts = 0
    _connect()


def stop():
    global _wanted, _connected, _generation, _pinger, _socket
    _wanted = False
    _connected = False
    _listeners.clear()
    _generation += 1
    if _pinger is not None:
        _pinger.cancel()
        _pinger = None
    if _socket is not None:
        _socket.close()
        _socket = None


def listen(current, owner=_HOME):
    """The listener of ``owner`` -- the home screen's when no owner is named.
    A second call for the same owner replaces the first."""
    if current is None:
        _listeners.pop(owner, None)
    else:
        _listeners[owner] = current


def unlisten(owner):
    _listeners.pop(owner, None)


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
               .onError(lambda ws, err: CN.callSerially(lambda: _lost(mine))))
    _socket.connect(10000)


def _opened(mine):
    global _connected, _attempts, _pinger
    if mine != _generation:
        return
    _connected = True
    _attempts = 0
    if _pinger is not None:
        _pinger.cancel()

    # Something has to cross an idle connection now and then, or a proxy on
    # the way decides it is dead.
    def ping():
        if mine == _generation and _socket is not None and _socket.getReadyState() == WebSocketState.OPEN:
            _socket.send("{\"type\":\"ping\"}")

    _pinger = CN.setInterval(_PING_MILLIS, ping)


def _closed(mine, code):
    if code == _CHANGED and mine == _generation and _wanted:
        # The account the app has cached is no longer the account the server
        # knows: ask again, and go back home if the answer opens another mode.
        from lingo.ui import nav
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

    # Only if nothing has happened to the channel in the meantime.
    def again():
        if waiting == _generation:
            _connect()

    CN.setTimeout(delay, lambda: CN.callSerially(again))


def _frame(text, mine):
    if mine != _generation or not _listeners:
        return
    try:
        json = JSONParser.parseJSON(text)
    except Exception:
        return
    kind = json.get("type")
    # A copy: a listener may stop listening, or open a screen that starts.
    for listener in list(_listeners.values()):
        if kind == "session":
            listener.sessionChanged(_text(json, "id"), _text(json, "state"))
        elif kind == "signal":
            listener.signal(_text(json, "room"), _text(json, "from"), _text(json, "fromName"),
                            _flag(json, "host"),_text(json, "kind"), _text(json, "data"))


def _flag(json, key):
    value = json.get(key)
    return isinstance(value, bool) and value


def _text(json, key):
    # Tested, never cast and caught: a failed cast does not throw on iOS.
    value = json.get(key)
    return value if isinstance(value, str) else ""
