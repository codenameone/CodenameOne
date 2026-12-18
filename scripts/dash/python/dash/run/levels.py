"""A level ready to run: its definition, the catalog of things on its track,
and the reference a replay or a score is filed under. Official levels come
from ``Content``; community packs and city routes are remembered here once
seen, so a replay of one can find its track again."""
from java.com.codenameone.examples.dash.rules import CityRoute, Content
from java.com.codenameone.examples.dash.rules.forge import ContentRef, LevelRun, PackCodec, Samples


class Playable:
    def __init__(self, ref, level, catalog):
        self.ref = ref
        self.level = level
        self.catalog = catalog


_packs = {}
_cities = {}
_paths = {}


def remember(pack):
    """Keeps a pack, by id and by id and hash, and returns it. A string is a
    pack's encoded content."""
    if isinstance(pack, str):
        pack = PackCodec.read(pack)
    _packs[pack.id + "@" + pack.hash()] = pack
    _packs[pack.id] = pack
    return pack


def official(levelId):
    l = Content.level(levelId)
    return None if l is None else Playable(levelId, l, Content.catalog())


def of(pack, levelId):
    if pack.id == Samples.OFFICIAL_ID:
        return official(levelId)
    l = pack.level(levelId)
    return None if l is None else Playable(LevelRun.replayLevelId(pack, levelId), l, pack.catalog())


def draft(pack, level):
    """A level being edited: filed under its pack's current hash."""
    return Playable(pack.id + "@" + pack.hash() + "#" + level.id, level, pack.catalog())


def city(route, path):
    l = route.level()
    # A handful at most: each is a map's worth of street geometry.
    if len(_cities) >= 16 and l.id not in _cities:
        _cities.clear()
        _paths.clear()
    _cities[l.id] = route
    if path is not None:
        _paths[l.id] = path
    return Playable(l.id, l, Content.catalog())


def citySpec(levelId):
    r = None if levelId is None else _cities.get(levelId)
    return None if r is None else r.encode()


def cityRoute(levelId):
    return None if levelId is None else _cities.get(levelId)


def cityPath(levelId):
    return None if levelId is None else _paths.get(levelId)


def resolve(ref):
    """The level a replay or a score names, or None when it is not known here."""
    if ref is None:
        return None
    if ref.startswith(CityRoute.ID_PREFIX):
        r = _cities.get(ref)
        return None if r is None else city(r, None)
    if "@" not in ref:
        return official(ref)
    r = ContentRef.parse(ref)
    p = _packs.get(r.pack + "@" + r.hash)
    return None if p is None else of(p, r.level)


def packOf(ref):
    at = -1 if ref is None else ref.find("@")
    return None if at <= 0 else ref[:at]
