"""The game socket: a live race's messages, both ways.

The socket opens with a one-use ticket from the REST API rather than the
access token, which would otherwise end up in a URL. A ping every twenty
seconds keeps proxies from closing a quiet connection.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.io import JSONParser, WebSocket, WebSocketState
from java.com.codename1.ui import CN

from skirmish.net import api, session

_PING_MILLIS = 20000


class GameLink:
    """``onMessage(dict)`` hears each message, ``onClosed(code)`` the end."""

    def __init__(self, onMessage, onClosed):
        self._onMessage = onMessage
        self._onClosed = onClosed
        self._socket = None
        self._pinger = None
        self._closed = False

    def _connect(self, ticket):
        if self._closed:
            return
        base = session.serverUrl()
        url = "ws" + base[4:] + "/ws/game?ticket=" + ticket
        self._socket = (WebSocket.build(url)
                        .onConnect(lambda ws: CN.callSerially(self._opened))
                        .onTextMessage(lambda ws, text: CN.callSerially(lambda: self._frame(text)))
                        .onClose(lambda ws, code, reason: CN.callSerially(lambda: self.lost(code)))
                        .onError(lambda ws, err: CN.callSerially(lambda: self.lost(0)))
                        .connect(10000))

    def _opened(self):
        self._pinger = CN.setInterval(_PING_MILLIS, lambda: self.send('{"type":"ping"}'))

    def _frame(self, text):
        if self._closed:
            return
        try:
            message = JSONParser.parseJSON(text)
        except Exception:
            return
        if message is not None:
            self._onMessage(message)

    def lost(self, code):
        if self._closed:
            return
        self.close()
        self._onClosed(code)

    def send(self, json):
        if (not self._closed and self._socket is not None
                and self._socket.getReadyState() == WebSocketState.OPEN):
            self._socket.send(json)

    def close(self):
        self._closed = True
        if self._pinger is not None:
            self._pinger.cancel()
            self._pinger = None
        if self._socket is not None:
            self._socket.close()
            self._socket = None

    def isClosed(self):
        return self._closed


def open(onMessage, onClosed):
    link = GameLink(onMessage, onClosed)
    if not WebSocket.isSupported():
        CN.callSerially(lambda: link.lost(0))
        return link
    api.account().gameTicket(Net.to(lambda ticket: link._connect(ticket.ticket()),
                                    lambda status, message: link.lost(0)))
    return link


def text(m, key):
    v = m.get(key)
    return "" if v is None else str(v)


def number(m, key):
    v = m.get(key)
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        return 0
    return int(v)
