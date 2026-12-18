"""The map, as the screens use it.

``MapView`` draws OpenStreetMap vector tiles with no key and no account, in a
light or a dark style to match the app. Everything put on it is drawn here, in
code: the numbered stops of a route, the people on a crew map, and the route
itself in the colours of ``WlRoute`` from ``theme.css``, whose text colour is
the line and background colour its edge.
"""
import math

from java.com.codename1.maps import LatLng, MapBounds, MapView, MarkerOptions, Polyline
from java.com.codename1.maps.vector import MapStyle, MvtTileSource
from java.com.codename1.ui import CN, EncodedImage, Font, Image
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.util import MathUtil
from java.java.util import ArrayList

from fieldline.ui import look

CITY_ZOOM = 13
STREET_ZOOM = 15

_tiles = None


def useTiles(source):
    """Draws every map from these tiles from now on. The tests use the
    handful bundled with them, so a screenshot does not depend on a tile
    server."""
    global _tiles
    _tiles = source


def create(center, zoom):
    m = MapView(MvtTileSource.openFreeMap() if _tiles is None else _tiles,
                MapStyle.dark() if look.dark() else MapStyle.light())
    m.setName("map")
    # The map is the screen here, not an item on a page that scrolls, so the
    # wheel is for zooming it.
    m.setWheelZoom(True)
    m.moveCamera(center, zoom)
    return m


def stop(m, at, label, color, done, current, title, onClick):
    """A stop on a technician's route: a round pin in ``color`` with the
    stop's number in it, a tick when the stop is done, a halo when it is the
    one under way."""
    options = MarkerOptions(at).icon(_numbered(label, color, done, current)).anchor(0.5, 0.5).title(title)
    if onClick is not None:
        options.onClick(onClick)
    return m.addMarker(options)


def person(m, at, initials, color, title, onClick):
    """A technician on the crew map: their initials in their colour."""
    return stop(m, at, initials, color, False, True, title, onClick)


def _numbered(label, color, done, current):
    side = CN.convertToPixels(8.5 if current else 7.0)
    halo = side // 6 if current else 0
    edge = max(2, side // 12)
    image = Image.createImage(side, side, 0)
    g = image.getGraphics()
    g.setAntiAliased(True)
    g.setAntiAliasedText(True)
    if current:
        g.setColor(color)
        g.setAlpha(70)
        g.fillArc(0, 0, side, side, 0, 360)
        g.setAlpha(255)
    inner = side - 2 * halo
    g.setColor(0xffffff)
    g.fillArc(halo, halo, inner, inner, 0, 360)
    g.setColor(0x9aa3ae if done else color)
    g.fillArc(halo + edge, halo + edge, inner - 2 * edge, inner - 2 * edge, 0, 360)
    font = Font.createTrueTypeFont(Font.NATIVE_MAIN_BOLD, Font.NATIVE_MAIN_BOLD).derive(inner * 0.42,
                                                                                        Font.STYLE_BOLD)
    g.setFont(font)
    g.setColor(0xffffff)
    words = "✓" if done else label
    g.drawString(words, (side - font.stringWidth(words)) // 2, (side - font.getHeight()) // 2)
    return EncodedImage.createFromImage(image, False)


class Line:
    """A route on the map: the line and the edge drawn under it."""

    def __init__(self, edge, line):
        self._edge = edge
        self._line = line

    def remove(self, m):
        m.removePolyline(self._edge)
        m.removePolyline(self._line)


def route(m, points):
    """Draws ``points`` as the route and returns it, to remove it by."""
    style = UIManager.getInstance().getComponentStyle("WlRoute")
    width = max(4, CN.convertToPixels(1.1))
    # The edge first, so that the line is drawn over it.
    edge = _stroke(points, style.getBgColor(), width + max(2, width // 2))
    line = _stroke(points, style.getFgColor(), width)
    m.addPolyline(edge)
    m.addPolyline(line)
    return Line(edge, line)


def _stroke(points, color, width):
    return Polyline(list(points)).setStrokeColor(color).setStrokeWidth(width)


def show(m, *points):
    """Moves the camera so that all of ``points`` are in view."""
    frame(m, 0, 0, *points)


def frame(m, top, bottom, *points):
    """Moves the camera so that all of ``points`` are in the part of the map
    that is not covered: ``top`` pixels of it are under something at the top,
    and ``bottom`` pixels under the sheet."""
    every = [p for p in points if p is not None]
    if not every:
        return
    height = m.getHeight()
    if height > 0 and top + bottom > 0:
        # The camera fits what it is given to the whole map. So it is given
        # more: the points, and a point far enough above and below them that
        # the points themselves land in the clear part.
        north = max(p.getLatitude() for p in every)
        south = min(p.getLatitude() for p in every)
        clear = max(0.3, 1.0 - (top + bottom) / float(height))
        span = max(north - south, 0.002) / clear
        middle = every[0].getLongitude()
        every.append(LatLng(north + span * top / height, middle))
        every.append(LatLng(south - span * bottom / height, middle))
    if len(every) == 1:
        m.moveCamera(every[0], STREET_ZOOM)
    else:
        bounds = ArrayList()
        for p in every:
            bounds.add(p)
        # Room for a marker's own size at the edge, on a screen of any density.
        m.fitBounds(MapBounds.fromCoordinates(bounds), CN.convertToPixels(10, True))


def meters(a, b):
    """The distance between two points in meters, along the surface."""
    lat1 = math.radians(a.getLatitude())
    lat2 = math.radians(b.getLatitude())
    dLat = lat2 - lat1
    dLng = math.radians(b.getLongitude() - a.getLongitude())
    h = math.sin(dLat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dLng / 2) ** 2
    return 2 * 6371000.0 * MathUtil.asin(min(1.0, math.sqrt(h)))
