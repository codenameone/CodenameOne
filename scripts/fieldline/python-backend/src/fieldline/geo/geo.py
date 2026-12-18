# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""``Geo``, ``Geocoder``, ``StubGeocoder`` and ``PhotonGeocoder``: distances
and place search. Tests and the demo use the stub, a fixed list of Portland
places; production asks Photon (``fieldline.geocoder.url``)."""
import json
import math
import urllib.error
import urllib.parse
import urllib.request

from fieldline import config

EARTH_RADIUS_METERS = 6371000.0
METERS_PER_DEGREE = 111320.0


def meters(lat1, lng1, lat2, lng2):
    d_lat = math.radians(lat2 - lat1)
    d_lng = math.radians(lng2 - lng1)
    sin_lat = math.sin(d_lat / 2)
    sin_lng = math.sin(d_lng / 2)
    a = sin_lat * sin_lat + math.cos(math.radians(lat1)) * math.cos(math.radians(lat2)) * sin_lng * sin_lng
    return 2 * EARTH_RADIUS_METERS * math.atan2(math.sqrt(a), math.sqrt(max(0.0, 1 - a)))


def is_point(lat, lng):
    return -90.0 <= lat <= 90.0 and -180.0 <= lng <= 180.0 and not (lat == 0.0 and lng == 0.0)


def place(name, address, lat, lng):
    # PlaceDto
    return {"name": name, "address": address, "lat": lat, "lng": lng}


def java_double(v):
    """``String.valueOf(double)`` for the coordinates put in a URL."""
    return repr(float(v))


class StubGeocoder:
    PLACES = [
        ("Union Station", "800 NW 6th Ave, Portland", 45.5289, -122.6767),
        ("Pioneer Courthouse Square", "701 SW 6th Ave, Portland", 45.5189, -122.6793),
        ("Powell's City of Books", "1005 W Burnside St, Portland", 45.5231, -122.6814),
        ("Pittock Mansion", "3229 NW Pittock Dr, Portland", 45.5252, -122.7163),
        ("Moda Center", "1 N Center Ct St, Portland", 45.5316, -122.6668),
        ("Oregon Convention Center", "777 NE Martin Luther King Jr Blvd, Portland", 45.5287, -122.6630),
        ("Lloyd Center", "2201 Lloyd Center, Portland", 45.5320, -122.6537),
        ("OMSI", "1945 SE Water Ave, Portland", 45.5084, -122.6655),
        ("Providence Park", "1844 SW Morrison St, Portland", 45.5215, -122.6917),
        ("Portland International Airport", "7000 NE Airport Way, Portland", 45.5887, -122.5975),
    ]

    def search(self, text, lat, lng):
        wanted = "" if text is None else text.strip()
        return [place(*p) for p in self.PLACES if _contains(p[0], wanted)]

    def reverse(self, lat, lng):
        nearest = 0
        best = float("inf")
        for i, p in enumerate(self.PLACES):
            m = meters(lat, lng, p[2], p[3])
            if m < best:
                best = m
                nearest = i
        return place(*self.PLACES[nearest])


def _contains(text, part):
    """``regionMatches(true, ...)`` at every offset: an ASCII-safe,
    locale-independent case-insensitive substring test."""
    t = text.casefold()
    return part.casefold() in t


class PhotonGeocoder:
    def __init__(self, base):
        self.base = base[:-1] if base.endswith("/") else base

    def search(self, text, lat, lng):
        url = self.base + "/api?limit=8&q=" + urllib.parse.quote_plus(text)
        if is_point(lat, lng):
            url += "&lat=" + java_double(lat) + "&lon=" + java_double(lng)
        return _places(url)

    def reverse(self, lat, lng):
        found = _places(self.base + "/reverse?lat=" + java_double(lat) + "&lon=" + java_double(lng))
        return found[0] if found else None


def _places(url):
    try:
        with urllib.request.urlopen(url, timeout=20) as answer:
            text = answer.read().decode("utf-8")
    except urllib.error.HTTPError as e:
        raise IOError("The geocoder answered %d" % e.code)
    except (urllib.error.URLError, OSError) as e:
        raise IOError(str(e))
    try:
        parsed = json.loads(text)
    except ValueError as bad:
        raise IOError(str(bad))
    features = parsed.get("features") if isinstance(parsed, dict) else None
    if not isinstance(features, list):
        return []
    return [p for p in (_feature(f) for f in features) if p is not None]


def _num(v):
    return isinstance(v, (int, float)) and not isinstance(v, bool)


def _feature(feature):
    if not isinstance(feature, dict):
        return None
    geometry = feature.get("geometry")
    props = feature.get("properties")
    if not isinstance(geometry, dict) or not isinstance(props, dict):
        return None
    coordinates = geometry.get("coordinates")
    if not isinstance(coordinates, list) or len(coordinates) < 2:
        return None
    lng, lat = coordinates[0], coordinates[1]
    if not _num(lng) or not _num(lat):
        return None
    street = _text(props, "street")
    if street and _text(props, "housenumber"):
        street = _text(props, "housenumber") + " " + street
    name = _text(props, "name")
    if not name:
        name = street if street else _text(props, "city")
    if not name:
        return None
    parts = [p for p in ("" if name == street else street, _text(props, "city"), _text(props, "country")) if p]
    return place(name, ", ".join(parts), float(lat), float(lng))


def _text(props, key):
    v = props.get(key)
    return v if isinstance(v, str) else ""


_geocoder = []


def geocoder():
    """``Services.geocoder``: ``fieldline.geocoder`` picks; the test profile
    defaults to the stub, everything else to Photon."""
    if not _geocoder:
        chosen = config.get("fieldline.geocoder", "")
        kind = chosen if chosen else ("stub" if config.profile() == "test" else "photon")
        if kind == "stub":
            _geocoder.append(StubGeocoder())
        else:
            _geocoder.append(PhotonGeocoder(config.get("fieldline.geocoder.url", "https://photon.komoot.io")))
    return _geocoder[0]
