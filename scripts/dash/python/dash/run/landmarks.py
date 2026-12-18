"""Named places along a city route: museums, parks, stations, places of
worship and historic sites, found with OpenStreetMap's Overpass service and
placed on the track at the distance the runner passes them."""
import math

from java.com.codename1.io import ConnectionRequest, JSONParser, NetworkManager, Util
from java.com.codename1.maps import LatLng
from java.com.codename1.ui import CN
from java.com.codenameone.examples.dash.rules import CityRoute
from java.java.lang import Number
from java.java.util import List as JavaList, Map as JavaMap

MAX = 12
_SPACING = 60
_RADIUS = 70
_MAX_QUERY_POINTS = 40


class Place:
    def __init__(self, at, kind, name):
        self.at = at
        self.kind = kind
        self.name = name


def _overpass(path, done):
    _Overpass("https://overpass-api.de/api/interpreter").find(path, done)


_source = _overpass


def setSource(s):
    """``s(path, done)`` finds the places near ``path`` and calls
    ``done(places)``."""
    global _source
    _source = s


def addTo(route, path, done):
    def found(places):
        place(route, path, places)
        done()

    _source(path, found)


def place(route, path, places):
    if len(path) < 2 or not places:
        return
    along = [0.0] * len(path)
    for i in range(1, len(path)):
        along[i] = along[i - 1] + metres(path[i - 1], path[i])
    scale = 0.0 if along[-1] <= 0 else route.metres() / along[-1]
    spots = []
    for p, pl in enumerate(places):
        at = pl.at
        best = float("inf")
        where = 0.0
        for i in range(1, len(path)):
            a = path[i - 1]
            b = path[i]
            seg = along[i] - along[i - 1]
            t = 0.0 if seg <= 0 else _project(a, b, at)
            ex = a.getLatitude() + (b.getLatitude() - a.getLatitude()) * t
            ey = a.getLongitude() + (b.getLongitude() - a.getLongitude()) * t
            d = metres(at, LatLng(ex, ey))
            if d < best:
                best = d
                where = along[i - 1] + seg * t
        if best <= _RADIUS * 1.5:
            spots.append((int(where * scale), p))
    # Stable, by distance: two places at one spot keep the order found.
    spots.sort(key=lambda s: s[0])
    last = -_SPACING
    added = 0
    for at, p in spots:
        if added >= MAX:
            break
        if at - last < _SPACING:
            continue
        pl = places[p]
        try:
            route.landmark(at, pl.kind, pl.name)
            last = at
            added += 1
        except ValueError:
            pass


def _project(a, b, p):
    k = math.cos(math.radians(a.getLatitude()))
    bx = (b.getLongitude() - a.getLongitude()) * k
    by = b.getLatitude() - a.getLatitude()
    px = (p.getLongitude() - a.getLongitude()) * k
    py = p.getLatitude() - a.getLatitude()
    length = bx * bx + by * by
    if length <= 0:
        return 0.0
    t = (px * bx + py * by) / length
    return 0.0 if t < 0 else 1.0 if t > 1 else t


def metres(a, b):
    k = math.cos(math.radians((a.getLatitude() + b.getLatitude()) / 2))
    dx = (b.getLongitude() - a.getLongitude()) * k * 111320.0
    dy = (b.getLatitude() - a.getLatitude()) * 110540.0
    return math.sqrt(dx * dx + dy * dy)


class _Request(ConnectionRequest):
    def __init__(self, done):
        super().__init__()
        self._done = done
        self._out = []

    def readResponse(self, input):
        read(JSONParser.parseJSON(Util.readInputStream(input)), self._out)

    def postResponse(self):
        self._done(self._out)

    def handleErrorResponseCode(self, code, message):
        CN.callSerially(lambda: self._done([]))

    def handleException(self, err):
        CN.callSerially(lambda: self._done([]))


class _Overpass:
    def __init__(self, url):
        self._url = url

    def find(self, path, done):
        step = max(1, (len(path) + _MAX_QUERY_POINTS - 1) // _MAX_QUERY_POINTS)
        pts = [path[i] for i in range(0, len(path), step)] + [path[-1]]
        line = ",".join(_round(p.getLatitude()) + "," + _round(p.getLongitude()) for p in pts)
        around = "(around:" + str(_RADIUS) + "," + line + ")"
        q = ("[out:json][timeout:15];("
             + "nwr" + around + '[name][tourism~"attraction|museum|gallery|viewpoint"];'
             + "nwr" + around + "[name][historic];"
             + "nwr" + around + "[name][amenity=place_of_worship];"
             + "nwr" + around + "[name][railway=station];"
             + "nwr" + around + "[name][leisure=park];"
             + ");out center 80;")
        r = _Request(done)
        r.setUrl(self._url)
        r.setPost(True)
        r.addArgument("data", q)
        r.setFailSilently(True)
        NetworkManager.getInstance().addToQueue(r)


def _round(v):
    return str(math.floor(v * 100000 + 0.5) / 100000.0)


def read(json, out):
    els = json.get("elements")
    if not isinstance(els, (list, JavaList)):
        return
    for e in els:
        if not isinstance(e, (dict, JavaMap)):
            continue
        c = e.get("center")
        pos = c if isinstance(c, (dict, JavaMap)) else e
        tags = e.get("tags")
        lat = pos.get("lat")
        lon = pos.get("lon")
        if not isinstance(tags, (dict, JavaMap)) or not isinstance(lat, (int, float, Number)) or not isinstance(lon, (int, float, Number)):
            continue
        name = tags.get("name")
        if not isinstance(name, str):
            continue
        out.append(Place(LatLng(float(lat), float(lon)), _kind(tags), name))


def _kind(t):
    if t.get("amenity") == "place_of_worship":
        return CityRoute.WORSHIP
    tourism = t.get("tourism")
    if tourism == "museum" or tourism == "gallery":
        return CityRoute.MUSEUM
    if t.get("leisure") == "park":
        return CityRoute.PARK
    if t.get("railway") == "station":
        return CityRoute.STATION
    if t.get("historic") is not None:
        return CityRoute.MONUMENT
    return CityRoute.LANDMARK
