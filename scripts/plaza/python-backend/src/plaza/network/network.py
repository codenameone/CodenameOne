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
"""``Network``: how this network behaves -- its post types, reactions,
comments, layout and moderation -- kept as numbered versions the admin
publishes, and read by every screen. The current version is cached in this
process, as the Java server's is."""
import json

from sqlalchemy import select

from plaza import clock, ids, web
from plaza.domain import NetworkSetting
from plaza.live import live_hub
from plaza.network import presets
from plaza.web import Status

RELATIONSHIPS = ("OPEN", "FOLLOW", "FRIEND")
STYLES = ("SINGLE", "SET", "VOTE")
COMMENTS = ("OFF", "FLAT", "THREADED")
LAYOUTS = ("LIST", "CARDS", "MASONRY")
ORDERINGS = ("LATEST", "TOP", "HOT")
VISIBILITIES = ("PUBLIC", "FOLLOWERS", "FRIENDS")

_cached = [None]


def reset_for_tests():
    _cached[0] = None


def _latest(s):
    return s.scalars(select(NetworkSetting).where(NetworkSetting.version > -1)
                     .order_by(NetworkSetting.version.desc()).limit(1)).first()


def seed(s):
    if _latest(s) is None:
        _cached[0] = _store(s, "", presets.initial(), 1)


def current(s):
    if _cached[0] is not None:
        return _cached[0]
    row = _latest(s)
    if row is None:
        return _with_version(presets.initial(), 1)
    _cached[0] = _with_version(json.loads(row.body), row.version)
    return _cached[0]


def publish(s, by, wanted):
    clean = _normalize(wanted)
    now = current(s)
    _cached[0] = _store(s, by, clean, now["version"] + 1)
    live_hub.to_everyone({"type": "network", "version": _cached[0]["version"]})
    return _cached[0]


def _store(s, by, dto, version):
    numbered = _with_version(dto, version)
    s.add(NetworkSetting(id=ids.next_id(), version=version, body=json.dumps(numbered, separators=(",", ":")),
                         published_at=clock.wall(), published_by=by))
    s.flush()
    return numbered


def type_of(config, id_):
    for t in config["postTypes"]:
        if t["id"] == id_:
            return t
    return None


def _with_version(n, version):
    """The network written in the record's field order, numbered."""
    out = {"version": version}
    for key in ("name", "tagline", "preset", "relationship", "groups", "groupNoun", "postTypes",
                "reactionStyle", "reactions", "comments", "commentDepth", "reposts", "saves", "layout",
                "ordering", "topWindowHours", "hotHalfLifeHours", "defaultVisibility", "visibilityChoice",
                "celebrityThreshold", "reportReasons", "autoHideReports", "bannedWords", "approveNewAccounts",
                "postsPerHour", "primaryColor", "accentColor", "cornerRadius"):
        out[key] = n.get(key)
    return out


def dto_of(b):
    """A ``NetworkDto`` read from a request body: a missing field is what a
    Java record holds for it (null, 0, false)."""
    if b is None:
        return None
    types = b.get("postTypes")
    if types is not None:
        if not isinstance(types, list):
            raise Status(400, "postTypes is not a list")
        read = []
        for t in types:
            if t is None:
                read.append(None)
            elif not isinstance(t, dict):
                raise Status(400, "postTypes is not a list of objects")
            else:
                read.append({"id": web.string(t, "id"), "name": web.string(t, "name"),
                             "icon": web.string(t, "icon"), "title": web.boolean(t, "title"),
                             "text": web.boolean(t, "text"), "textMax": web.number(t, "textMax"),
                             "images": web.number(t, "images"), "video": web.boolean(t, "video"),
                             "link": web.boolean(t, "link"), "tags": web.boolean(t, "tags"),
                             "requireMedia": web.boolean(t, "requireMedia"),
                             "staffOnly": web.boolean(t, "staffOnly")})
        types = read
    return {"version": web.number(b, "version"), "name": web.string(b, "name"),
            "tagline": web.string(b, "tagline"), "preset": web.string(b, "preset"),
            "relationship": web.string(b, "relationship"), "groups": web.boolean(b, "groups"),
            "groupNoun": web.string(b, "groupNoun"), "postTypes": types,
            "reactionStyle": web.string(b, "reactionStyle"), "reactions": web.strings(b, "reactions"),
            "comments": web.string(b, "comments"), "commentDepth": web.number(b, "commentDepth"),
            "reposts": web.boolean(b, "reposts"), "saves": web.boolean(b, "saves"),
            "layout": web.string(b, "layout"), "ordering": web.string(b, "ordering"),
            "topWindowHours": web.number(b, "topWindowHours"),
            "hotHalfLifeHours": web.number(b, "hotHalfLifeHours"),
            "defaultVisibility": web.string(b, "defaultVisibility"),
            "visibilityChoice": web.boolean(b, "visibilityChoice"),
            "celebrityThreshold": web.number(b, "celebrityThreshold"),
            "reportReasons": web.strings(b, "reportReasons"), "autoHideReports": web.number(b, "autoHideReports"),
            "bannedWords": web.strings(b, "bannedWords"), "approveNewAccounts": web.boolean(b, "approveNewAccounts"),
            "postsPerHour": web.number(b, "postsPerHour"), "primaryColor": web.string(b, "primaryColor"),
            "accentColor": web.string(b, "accentColor"), "cornerRadius": web.number(b, "cornerRadius")}


def _normalize(n):
    if n is None:
        raise Status(400, "No settings")
    name = _text(n["name"], 60)
    if len(name) == 0:
        raise Status(422, "The network needs a name")
    if n["postTypes"] is None or len(n["postTypes"]) == 0 or len(n["postTypes"]) > 12:
        raise Status(422, "Between 1 and 12 post types are needed")
    types = []
    seen = set()
    for t in n["postTypes"]:
        id_ = "" if t is None else _text(t["id"], 32)
        if len(id_) == 0 or id_ in seen:
            raise Status(422, "Post type ids must be unique and not empty")
        seen.add(id_)
        if t["textMax"] < 0 or t["textMax"] > 50000 or t["images"] < 0 or t["images"] > 20:
            raise Status(422, "A post type has a limit out of range")
        if not t["title"] and not t["text"] and t["images"] == 0 and not t["video"] and not t["link"]:
            raise Status(422, "A post type needs at least one field")
        types.append({"id": id_, "name": _text(t["name"], 40), "icon": _text(t["icon"], 40), "title": t["title"],
                      "text": t["text"], "textMax": t["textMax"], "images": t["images"], "video": t["video"],
                      "link": t["link"], "tags": t["tags"], "requireMedia": t["requireMedia"],
                      "staffOnly": t["staffOnly"]})
    relationship = _known(n["relationship"], RELATIONSHIPS, "relationship")
    style = _known(n["reactionStyle"], STYLES, "reaction style")
    comments = _known(n["comments"], COMMENTS, "comments")
    reactions = []
    if n["reactions"] is not None:
        for raw in n["reactions"][:12]:
            r = _text(raw, 24)
            if len(r) > 0 and r not in reactions:
                reactions.append(r)
    if style == "VOTE":
        reactions = ["up", "down"]
    elif len(reactions) == 0 and comments == "OFF":
        raise Status(422, "Reactions may be empty only when comments are on")
    if style == "SINGLE" and len(reactions) > 1:
        reactions = reactions[:1]
    visibility = _known(n["defaultVisibility"], VISIBILITIES, "visibility")
    reasons = _words(n["reportReasons"], 20, 40)
    if len(reasons) == 0:
        reasons.append("other")
    group_noun = _text(n["groupNoun"], 24)
    return {"version": 0, "name": name, "tagline": _text(n["tagline"], 120), "preset": _text(n["preset"], 32),
            "relationship": relationship, "groups": n["groups"],
            "groupNoun": "group" if len(group_noun) == 0 else group_noun, "postTypes": types,
            "reactionStyle": style, "reactions": reactions, "comments": comments,
            "commentDepth": _range(n["commentDepth"], 1, 10, "comment depth"), "reposts": n["reposts"],
            "saves": n["saves"], "layout": _known(n["layout"], LAYOUTS, "layout"),
            "ordering": _known(n["ordering"], ORDERINGS, "ordering"),
            "topWindowHours": _range(n["topWindowHours"], 1, 24 * 365, "top window"),
            "hotHalfLifeHours": _range(n["hotHalfLifeHours"], 1, 24 * 365, "hot half life"),
            "defaultVisibility": visibility, "visibilityChoice": n["visibilityChoice"],
            "celebrityThreshold": _range(n["celebrityThreshold"], 0, 100000000, "celebrity threshold"),
            "reportReasons": reasons, "autoHideReports": _range(n["autoHideReports"], 0, 1000, "auto hide"),
            "bannedWords": _words(n["bannedWords"], 500, 40), "approveNewAccounts": n["approveNewAccounts"],
            "postsPerHour": _range(n["postsPerHour"], 0, 10000, "posts per hour"),
            "primaryColor": _color(n["primaryColor"]), "accentColor": _color(n["accentColor"]),
            "cornerRadius": _range(n["cornerRadius"], 0, 48, "corner radius")}


def _text(value, max_):
    t = "" if value is None else value.strip()
    return t[:max_] if len(t) > max_ else t


def _words(values, max_count, max_length):
    out = []
    for raw in values or []:
        if len(out) >= max_count:
            break
        w = _text(raw, max_length)
        if len(w) > 0 and w not in out:
            out.append(w)
    return out


def _known(value, allowed, what):
    if value is not None and value in allowed:
        return value
    raise Status(422, "Unknown " + what + ": " + ("null" if value is None else value))


def _range(value, lo, hi, what):
    if value < lo or value > hi:
        raise Status(422, "The " + what + " must be from " + str(lo) + " to " + str(hi))
    return value


def _color(value):
    c = "" if value is None else value.strip()
    ok = len(c) == 7 and c[0] == "#"
    for ch in c[1:] if ok else "":
        ok = ok and (("0" <= ch <= "9") or ("a" <= ch <= "f") or ("A" <= ch <= "F"))
    if not ok:
        raise Status(422, "Colors are written #rrggbb")
    return c
