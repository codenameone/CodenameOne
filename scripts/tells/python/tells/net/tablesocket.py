"""The table socket, ``/ws/table``. It is opened with a single-use ticket
from the REST API -- a browser cannot put a bearer token on a WebSocket --
and carries small JSON frames both ways. Every frame and the close are
delivered on the EDT.

The listener is any object with ``frame(f)`` and ``closed(why)``."""
from java.com.codename1.io import JSONParser, Log, Util, WebSocket
from java.com.codename1.ui import CN
from java.java.util import LinkedHashMap
from java.java.util import List as JList
from java.java.util import Map as JMap

from tells import appconfig


class TableSocket:
    def __init__(self, listener):
        self._listener = listener
        self._socket = None
        self._closing = False

    def open(self, ticket):
        """Opens the socket with ``ticket``."""
        base = appconfig.serverUrl()
        ws = "wss" + base[5:] if base.startswith("https") else "ws" + base[4:]
        listener = self._listener

        def text(s, t):
            try:
                f = JSONParser.parseJSON(t)
            except Exception as malformed:
                Log.p("Unreadable table frame: " + str(malformed))
                return
            CN.callSerially(lambda: listener.frame(f))

        def closed(s, code, reason):
            def tell():
                if not self._closing:
                    listener.closed("The table did not accept the ticket" if code == 4401 else "Lost the table")
            CN.callSerially(tell)

        def error(s, ex):
            Log.p("Table socket: " + str(ex))

        self._socket = (WebSocket.build(ws + "/ws/table?ticket=" + Util.encodeUrl(ticket))
                        .onTextMessage(text).onClose(closed).onError(error))
        self._socket.connect(15000)

    def send(self, type_, *pairs):
        """Sends ``{"type": type_, key: value, ...}``."""
        if self._socket is None:
            return
        m = LinkedHashMap()
        m.put("type", type_)
        i = 0
        while i + 1 < len(pairs):
            m.put(pairs[i], pairs[i + 1])
            i += 2
        try:
            self._socket.send(JSONParser.mapToJson(m))
        except Exception as notOpen:
            Log.p("Table socket send: " + str(notOpen))

    def close(self):
        self._closing = True
        if self._socket is not None:
            self._socket.close()


# ---- reading frames: the parser answers doubles and, on some ports,
# strings for booleans ------------------------------------------------------

def num(o):
    if o is None or isinstance(o, bool):
        return 0
    if isinstance(o, (int, float)):
        return int(o)
    if isinstance(o, str):
        try:
            return int(float(o))
        except ValueError:
            return 0
    try:
        return int(o.doubleValue())
    except Exception:
        return 0


def bool_(o):
    if isinstance(o, bool):
        return o
    return o is not None and str(o) == "true"


def str_(o):
    if o is None:
        return None
    return o if isinstance(o, str) else str(o)


def list_(o):
    """A Python list of the items of a JSON array, empty for anything else."""
    if isinstance(o, list):
        return o
    if o is not None and isinstance(o, JList):
        return [o.get(i) for i in range(o.size())]
    return []


def map_(o):
    """The JSON object, or None; either way it answers ``get``."""
    if isinstance(o, dict):
        return o
    if o is not None and isinstance(o, JMap):
        return o
    return None
