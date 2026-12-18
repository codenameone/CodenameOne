"""Run your city: tap a start and a finish on a street map, and the walking
route between them becomes a track, each street a leg and each corner a
turn."""
import math

from java.com.codename1.components import SpanLabel
from java.com.codename1.maps import LatLng, MapView, MarkerOptions
from java.com.codename1.maps.routing import Route, RouteCallback, RouteLeg, RouteRequest, RouteStep, Routing, TravelMode
from java.com.codename1.ui import CN, Container, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, LayeredLayout
from java.com.codenameone.examples.dash.rules import CityRoute

from dash.ui import ui

START = LatLng(51.5136, -0.0890)
_MIN_LEG = 40


def show():
    _CityScreen().open()


class _Found(RouteCallback):
    def __init__(self, screen, a, b):
        self._screen = screen
        self._a = a
        self._b = b

    def _current(self):
        return self._a is self._screen.start and self._b is self._screen.finish

    def routesFound(self, routes):
        if not self._current():
            return
        if routes is None or routes.isEmpty():
            self._screen.say("No way through from there. Try two points on streets.")
            return
        self._screen.found(routes.get(0))

    def routeFailed(self, message, error):
        if self._current():
            self._screen.say("The route service did not answer. Try again in a moment.")


class _CityScreen:
    def __init__(self):
        self.start = None
        self.finish = None
        self._fromMarker = None
        self._toMarker = None
        self._line = None
        self._landmarkMarkers = []
        self._route = None
        self._path = None
        self._map = MapView()
        self._status = SpanLabel()
        self._run = ui.primary("Run it", "runCity", lambda e: self._go())
        self._run.setMaterialIcon(FontImage.MATERIAL_DIRECTIONS_RUN, 4.0)

    def open(self):
        from dash.ui import levelsform
        f = Form("City run", BorderLayout())
        f.setName("city")
        f.setUIID("GameForm")
        f.getToolbar().setUIID("GameToolbar")
        f.getToolbar().getTitleComponent().setUIID("GameTitle")
        ui.back(f, levelsform.show)
        m = self._map
        m.setName("cityMap")
        m.moveCamera(START, 15.0)
        m.addTapListener(lambda surface, at, x, y: self._tapped(at))
        self._status.setUIID("Container")
        self._status.setTextUIID("CityStatus")
        self._status.setName("cityStatus")
        card = Container(BoxLayout.y())
        card.setUIID("CityCard")
        card.setSafeArea(True)
        card.add(self._status)
        card.add(self._run)
        layers = Container(LayeredLayout())
        layers.add(m)
        over = Container(BorderLayout())
        over.add(BorderLayout.NORTH, FlowLayout.encloseRight(Label("(c) OpenStreetMap contributors", "MapCredit")))
        over.add(BorderLayout.SOUTH, card)
        layers.add(over)
        f.add(BorderLayout.CENTER, layers)
        self.say("Tap the map where the run starts.")
        self._run.setEnabled(False)
        f.show()

    def _tapped(self, at):
        if self.start is None or self.finish is not None:
            self._clear()
            self.start = at
            self._fromMarker = self._map.addMarker(MarkerOptions(at).label("Start"))
            self.say("Now tap where it ends.")
        else:
            self.finish = at
            self._toMarker = self._map.addMarker(MarkerOptions(at).label("Finish"))
            self._find()

    def pick(self, a, b):
        self._clear()
        self._tapped(a)
        self._tapped(b)

    def _clear(self):
        m = self._map
        if self._fromMarker is not None:
            m.removeMarker(self._fromMarker)
        if self._toMarker is not None:
            m.removeMarker(self._toMarker)
        if self._line is not None:
            m.removePolyline(self._line)
        for mk in self._landmarkMarkers:
            m.removeMarker(mk)
        self._landmarkMarkers = []
        self.start = None
        self.finish = None
        self._fromMarker = None
        self._toMarker = None
        self._line = None
        self._route = None
        self._run.setEnabled(False)

    def _find(self):
        self.say("Finding the way...")
        Routing.findRoute(RouteRequest(self.start, self.finish).setTravelMode(TravelMode.WALKING).setSteps(True),
                          _Found(self, self.start, self.finish))

    def found(self, r):
        from dash.run import landmarks
        from dash.run.citypath import CityPath
        c = toRoute(r)
        if c is None:
            self.say("That is too short a run. Pick a finish further away.")
            return
        self._route = c
        pts = list(r.getPoints())
        self._path = CityPath.of(pts)
        self._line = self._map.addPolyline(r.toPolyline().setStrokeColor(0xd4ff3a)
                                           .setStrokeWidth(CN.convertToPixels(1.2)))
        self._map.fitBounds(r.getBounds(), CN.convertToPixels(14))
        turns = sum(1 for l in c.legs() if l.turn != CityRoute.STRAIGHT)
        legs = c.legs().size()
        length = str(c.metres() // 100 / 10.0) + " km" if c.metres() >= 1000 else str(c.metres()) + " m"
        self.say(c.place + "\n" + length + ", " + str(legs) + (" street, " if legs == 1 else " streets, ")
                 + str(turns) + (" turn" if turns == 1 else " turns"))
        self._run.setEnabled(True)
        self._run.getComponentForm().revalidate()
        summary = self._status.getText()
        asked = c

        def named():
            if self._route is not asked:
                return
            for mk in asked.landmarks():
                self._landmarkMarkers.append(self._map.addMarker(
                    MarkerOptions(_near(pts, mk.metres, asked.metres())).title(mk.name).label(mk.name)))
            n = asked.landmarks().size()
            if n > 0:
                self.say(summary + "\n" + str(n) + (" landmark" if n == 1 else " landmarks") + " on the way")

        landmarks.addTo(c, pts, named)

    def _go(self):
        from dash.run import levels
        from dash.ui import runform
        if self._route is None:
            return
        p = levels.city(self._route, self._path)
        runform.solo(p, p.level.contentHash(), "city", None, show)

    def say(self, text):
        self._status.setText(text)
        c = self._status.getParent()
        if c is not None and c.getComponentForm() is not None:
            c.getComponentForm().revalidate()


def _near(pts, metres, total):
    from dash.run import landmarks
    length = 0.0
    for i in range(1, len(pts)):
        length += landmarks.metres(pts[i - 1], pts[i])
    want = 0.0 if total <= 0 else length * metres / total
    at = 0.0
    for i in range(1, len(pts)):
        seg = landmarks.metres(pts[i - 1], pts[i])
        if at + seg >= want and seg > 0:
            t = (want - at) / seg
            a = pts[i - 1]
            b = pts[i]
            return LatLng(a.getLatitude() + (b.getLatitude() - a.getLatitude()) * t,
                          a.getLongitude() + (b.getLongitude() - a.getLongitude()) * t)
        at += seg
    return pts[-1]


def toRoute(r: Route):
    # The routing API's lists are raw: what Java reads with a cast, these
    # annotations name, so the bridge answers the members of each.
    steps = []
    leg: RouteLeg
    for leg in r.getLegs():
        s: RouteStep
        for s in leg.getSteps():
            if s.getDistanceMeters() >= 1:
                steps.append(s)
    if not steps:
        return None
    lengths = []
    names = []
    prev = None
    for s in steps:
        name = "" if s.getRoadName() is None else s.getRoadName()
        metres = int(math.floor(s.getDistanceMeters() + 0.5))
        t = CityRoute.STRAIGHT if prev is None else turn(prev, s)
        if lengths and (metres < _MIN_LEG or (name == names[-1] and t == CityRoute.STRAIGHT)):
            lengths[-1][0] += metres
        else:
            lengths.append([metres, t])
            names.append(name)
        prev = s
    first = _firstNamed(names, False)
    lastName = _firstNamed(names, True)
    if not first:
        place = "City run"
    elif not lastName or lastName == first:
        place = first
    else:
        place = first + " to " + lastName
    if len(place) > CityRoute.MAX_NAME:
        place = first if first else "City run"
    c = CityRoute(place)
    count = min(len(lengths), CityRoute.MAX_LEGS)
    for i in range(count):
        metres = lengths[i][0]
        if i == count - 1:
            for j in range(count, len(lengths)):
                metres += lengths[j][0]
        c.leg(min(metres, 100000), lengths[i][1], names[i])
    return None if c.metres() < 100 else c


def _firstNamed(names, fromEnd):
    for n in (reversed(names) if fromEnd else names):
        if n:
            return n
    return ""


def turn(a, b):
    pa = a.getPoints()
    pb = b.getPoints()
    if pa is None or pb is None or pa.size() < 2 or pb.size() < 2:
        return CityRoute.STRAIGHT
    a0 = pa.get(pa.size() - 2)
    a1 = pa.get(pa.size() - 1)
    b0 = pb.get(0)
    b1 = pb.get(1)
    k = math.cos(math.radians(a1.getLatitude()))
    ax = (a1.getLongitude() - a0.getLongitude()) * k
    ay = a1.getLatitude() - a0.getLatitude()
    bx = (b1.getLongitude() - b0.getLongitude()) * k
    by = b1.getLatitude() - b0.getLatitude()
    la = math.sqrt(ax * ax + ay * ay)
    lb = math.sqrt(bx * bx + by * by)
    if la == 0 or lb == 0 or (ax * bx + ay * by) / (la * lb) > 0.866:
        return CityRoute.STRAIGHT
    return CityRoute.LEFT if ax * by - ay * bx > 0 else CityRoute.RIGHT
