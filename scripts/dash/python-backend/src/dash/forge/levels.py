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
"""``Levels``: which level a request names, and the level ready to run."""
from dash import rules
from dash.forge import forge


class Resolved:
    """A level ready to run, with the id its replays carry."""

    def __init__(self, ref, replay_level, level, catalog):
        self.ref = ref
        self.replay_level = replay_level
        self.level = level
        self.catalog = catalog


def normalize(ref):
    """The level's canonical name, or None when it is not one the API
    takes. Cheap: it only checks the shape, ``resolve`` does the rest."""
    if ref is None or len(ref) == 0 or len(ref) > 160:
        return None
    slash = ref.find("/")
    if slash < 0:
        return ref if rules.has_level(ref) or is_city(ref) else None
    if slash == 0 or slash == len(ref) - 1 or ref.find("/", slash + 1) >= 0:
        return None
    return ref


def is_city(ref):
    """Whether ``ref`` is the id of a city route's level (``CityRoute.id``'s
    shape). The route itself is only ever in a result, so the server has
    boards for a route but cannot build its level from the id alone."""
    prefix = rules.CITY_PREFIX
    if not ref.startswith(prefix) or len(ref) == len(prefix) or len(ref) > len(prefix) + 16:
        return False
    for c in ref[len(prefix):]:
        if not ("0" <= c <= "9" or "a" <= c <= "f"):
            return False
    return True


def resolve(s, ref):
    """The level ``ref`` names, or None -- for a city route too, whose level
    is built from a route the server does not keep."""
    r = normalize(ref)
    if r is None or is_city(r):
        return None
    slash = r.find("/")
    if slash < 0:
        return Resolved(r, r, rules.game_level(r), rules.game_catalog())
    pack_id = r[:slash]
    level_id = r[slash + 1:]
    pack = forge.published(s, pack_id)
    level = None if pack is None else pack.level(level_id)
    if level is None:
        return None
    catalog = rules.game_catalog() if pack.id == rules.OFFICIAL_ID else pack.catalog()
    return Resolved(r, rules.replay_level_id(pack, level_id), level, catalog)
