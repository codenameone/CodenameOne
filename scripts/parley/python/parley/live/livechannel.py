"""The WebSocket a device is reached on: a sealed envelope waiting for it, a
conversation whose members changed, a call ringing, an admin's numbers moving.

The channel only carries news; what an envelope says, only this device can read,
and what a conversation now is, the app asks the REST API for. A frame that is
lost, or a socket that is down, costs a few seconds and nothing else, because
the app also syncs when it reconnects.

A WebSocket handshake cannot carry the bearer token on every platform, so the
connection is let in by a ticket: the app asks for one over the authenticated
API, and the server accepts it once, within half a minute."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import WebSocket, WebSocketState
from java.com.codename1.ui import CN

from parley.crypto import codec
from parley.net import api, session

_PING_MILLIS = 25000
# The server closes with this code when the account's roles or standing
# changed: an admin withdrew a mode, or blocked the account.
_CHANGED = 4403


class _State:
    handler = None
    admin = None
    device = None
    socket = None
    wanted = False
    connected = False
    attempts = 0
    # Counts the connections made, so that what a closed or replaced one still
    # has to say -- its onClose, a frame already on its way -- is recognised as
    # stale and dropped.
    generation = 0
    pinger = None


_s = _State()


def start(deviceId, handler):
    """Connects for ``deviceId``, and keeps reconnecting until ``stop``.
    ``handler`` has envelope(frame), conversationChanged(id), call(frame) and
    connected(), all on the EDT."""
    _s.handler = handler
    _s.device = deviceId
    if _s.wanted:
        return
    _s.wanted = True
    _s.attempts = 0
    _connect()


def stop():
    _s.wanted = False
    _s.connected = False
    _s.handler = None
    _s.admin = None
    _s.generation += 1
    if _s.pinger is not None:
        _s.pinger.cancel()
        _s.pinger = None
    if _s.socket is not None:
        _s.socket.close()
        _s.socket = None


def listenAdmin(current):
    """Tells ``current()`` when an admin's numbers changed."""
    _s.admin = current


def reconnect():
    """Connects now, without waiting out the back-off: a call is ringing."""
    if not _s.wanted:
        return
    _s.connected = False
    _s.generation += 1
    if _s.socket is not None:
        _s.socket.close()
        _s.socket = None
    _s.attempts = 0
    _connect()


def connected():
    return _s.connected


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
    url = "ws" + base[4:] + "/ws/live?ticket=" + ticket + "&device=" + _s.device
    # The handlers run on the socket's thread, so each hands its news to the
    # EDT, where the rest of the app lives.
    _s.socket = (WebSocket.build(url)
                 .onConnect(lambda ws: CN.callSerially(lambda: _opened(mine)))
                 .onTextMessage(lambda ws, text: CN.callSerially(lambda: _frame(text, mine)))
                 .onClose(lambda ws, code, reason: CN.callSerially(lambda: _closed(mine, code)))
                 .onError(lambda ws, err: CN.callSerially(lambda: _lost(mine)))
                 .connect(10000))


def _ping(mine):
    if mine == _s.generation and _s.socket is not None and _s.socket.getReadyState() == WebSocketState.OPEN:
        _s.socket.send('{"type":"ping"}')


def _opened(mine):
    if mine != _s.generation:
        return
    _s.connected = True
    _s.attempts = 0
    if _s.pinger is not None:
        _s.pinger.cancel()
    # Something has to cross an idle connection now and then, or a proxy on the
    # way decides it is dead.
    _s.pinger = CN.setInterval(_PING_MILLIS, lambda: _ping(mine))


def _closed(mine, code):
    if code == _CHANGED and mine == _s.generation and _s.wanted:
        # The account the app has cached is no longer the account the server
        # knows: ask again, and go back home if the answer opens another mode,
        # so a withdrawn mode is not left open and refused at every request.
        # Reconnecting below happens as for any loss.
        from parley.ui import nav
        session.refreshUser(nav.refreshed, lambda status, message: None)
    _lost(mine)


def _lost(mine):
    if mine != _s.generation or not _s.wanted:
        return
    _s.connected = False
    _s.generation += 1
    waiting = _s.generation
    if _s.socket is not None:
        _s.socket.close()
        _s.socket = None
    # 1, 2, 4 ... 32 seconds, and then every 32.
    delay = 1000 << min(_s.attempts, 5)
    _s.attempts += 1

    # Only if nothing has happened to the channel in the meantime. Stopped and
    # started again during the wait, it has a connection of its own by now,
    # and connecting here as well would take that one's place.
    def again():
        if waiting == _s.generation:
            _connect()

    CN.setTimeout(delay, lambda: CN.callSerially(again))


def _frame(text, mine):
    if mine != _s.generation or _s.handler is None:
        return
    frame = codec.parse(text)
    if frame is None:
        return
    kind = frame.get("type")
    if kind == "envelope":
        _s.handler.envelope(frame)
    elif kind == "conversation":
        _s.handler.conversationChanged(codec.string(frame.get("id")))
    elif kind == "call":
        _s.handler.call(frame)
    elif kind == "ready":
        _s.handler.connected()
    elif kind == "admin" and _s.admin is not None:
        _s.admin()
