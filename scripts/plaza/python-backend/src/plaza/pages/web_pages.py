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
"""``WebPages``, ``WebSecurity``, ``WebCaching`` and ``WebTheme``: the server
rendered web pages under ``/web``, their sign-in and the assets they load.

The pages are the same for every visitor and cacheable (see
``feed_caching``); a signed-in member has a session cookie (``CN1SESSION``,
the one ``/login`` makes) and forms that carry a ``_csrf`` token derived from
it, so a visitor's page has no token and no session."""
import hashlib
import hmac

from flask import Blueprint, Response, g, request

from plaza import clock, config, security, web
from plaza.domain import Account
from plaza.feed import access, feeds, posts
from plaza.network import network
from plaza.pages import assets, feed_caching, render
from plaza.pages.render import Page
from plaza.social import social
from plaza.web import Status, endpoint, text_response

SIGN_IN = "/web/signin"
SIGN_OUT = "/web/signout"

bp = Blueprint("pages", __name__)


class PostCard:
    def __init__(self):
        self.id = ""
        self.url = ""
        self.author = ""
        self.author_name = ""
        self.author_url = ""
        self.avatar = ""
        self.initial = ""
        self.when = ""
        self.title = ""
        self.text = ""
        self.link = ""
        self.reposted_by = ""
        self.group_name = ""
        self.group_url = ""
        self.tags = []
        self.media = []
        self.reactions = []
        self.score = 0
        self.comments = 0
        self.reposts = 0
        self.saved = False
        self.save_next = "1"
        self.act_url = ""


class _Plain:
    def __init__(self, **fields):
        self.__dict__.update(fields)


# ------------------------------------------------------------------ viewer

def _identify(s):
    """Names the signed-in member from the session cookie, if any, and
    makes the page's token."""
    g.username = ""
    g.roles = []
    g.web_session = None
    row = security._session(s)
    if row is not None:
        account = s.get(Account, row.username)
        g.username = row.username
        g.roles = account.roles.split(",") if account is not None else []
        g.web_session = request.cookies.get(security.SESSION_COOKIE)
    return g.username


def _token():
    cookie = getattr(g, "web_session", None)
    if not cookie:
        return ""
    return hashlib.sha256(("plaza-csrf:" + cookie).encode("utf-8")).hexdigest()[:40]


def _csrf_ok():
    """The token a signed-in form carries; a request with none is refused
    as Spring's CSRF filter refuses it."""
    given = request.form.get("_csrf") or request.headers.get("X-CSRF-TOKEN") or ""
    want = _token()
    return len(want) > 0 and hmac.compare_digest(given.encode("utf-8"), want.encode("utf-8"))


def _htmx():
    return (request.headers.get("HX-Request", "").lower() == "true"
            and request.headers.get("HX-History-Restore-Request", "").lower() != "true")


def _html(text, code=200):
    return Response(text, status=code, content_type="text/html;charset=UTF-8")


def _redirect(location, headers=None):
    r = Response("", status=303)
    r.headers["Location"] = location
    if headers:
        for k, v in headers.items():
            r.headers[k] = v
    return r


def _target():
    t = request.path
    if request.query_string:
        t += "?" + request.query_string.decode("latin-1")
    return t


# -------------------------------------------------------------- pages

def _page(s, title):
    cfg = network.current(s)
    page = Page()
    page.brand = cfg["name"]
    page.tagline = cfg["tagline"] or ""
    page.title = cfg["name"] if len(title) == 0 else title + " · " + cfg["name"]
    page.description = page.tagline
    page.user = g.username
    page.signed_in = len(page.user) > 0
    page.profile_url = "/web/u/" + encode(page.user) if page.signed_in else ""
    page.layout = layout(cfg["layout"])
    page.reactions = style(cfg["reactionStyle"])
    page.saves = cfg["saves"]
    page.reposts = cfg["reposts"]
    page.comments = cfg["comments"] != "OFF"
    page.csrf = _token()
    return page


def layout(name):
    return {"CARDS": "cards", "GRID": "grid", "MASONRY": "masonry"}.get(name, "list")


def style(name):
    return {"SET": "set", "VOTE": "vote"}.get(name, "single")


def _staff():
    return web.staff()


@bp.route("/web", methods=["GET"])
@endpoint(auth=None)
def latest(s):
    _identify(s)
    before = request.args.get("before")
    page = _page(s, "Latest")
    page.tab = "latest"
    page.heading = page.brand
    page.subheading = network.current(s)["tagline"] or ""
    ids = feeds.latest(s, g.username, _staff(), before)
    page.more_url = "" if ids["next"] is None else "/web?before=" + encode(ids["next"])
    return _feed(s, page, ids["ids"])


@bp.route("/web/hot", methods=["GET"])
@endpoint(auth=None)
def hot(s):
    _identify(s)
    page = _page(s, "Hot")
    page.tab = "hot"
    page.heading = page.brand
    page.subheading = network.current(s)["tagline"] or ""
    at = _number(request.args.get("page"))
    ids = feeds.ranked(s, at)
    page.more_url = "" if not ids["ids"] else "/web/hot?page=" + str(at + 1)
    return _feed(s, page, ids["ids"])


@bp.route("/web/t/<tag>", methods=["GET"])
@endpoint(auth=None)
def tag(s, tag):
    _identify(s)
    before = request.args.get("before")
    page = _page(s, "#" + tag)
    page.heading = "#" + tag
    page.subheading = "Public posts tagged " + tag
    ids = feeds.tag(s, tag, before)
    page.more_url = ("" if ids["next"] is None
                     else "/web/t/" + encode(tag) + "?before=" + encode(ids["next"]))
    return _feed(s, page, ids["ids"])


@bp.route("/web/g/<id>", methods=["GET"])
@endpoint(auth=None)
def group(s, id):
    _identify(s)
    before = request.args.get("before")
    grp = _group_of(s, id)
    if grp is None:
        return _not_found()
    page = _page(s, grp["name"])
    page.heading = grp["name"]
    page.subheading = grp["description"] + " · " + str(grp["members"]) + " members"
    ids = feeds.group(s, g.username, _staff(), id, before)
    page.more_url = ("" if ids["next"] is None
                     else "/web/g/" + encode(id) + "?before=" + encode(ids["next"]))
    return _feed(s, page, ids["ids"])


@bp.route("/web/u/<username>", methods=["GET"])
@endpoint(auth=None)
def profile(s, username):
    _identify(s)
    before = request.args.get("before")
    try:
        card = social.person(s, g.username, _staff(), username)
    except Status as missing:
        if missing.code != 404:
            raise
        return _not_found()
    page = _page(s, card["displayName"])
    view = _profile_view(card, page)
    ids = feeds.user(s, g.username, _staff(), username, before)
    page.more_url = ("" if ids["next"] is None
                     else "/web/u/" + encode(username) + "?before=" + encode(ids["next"]))
    cards = _cards(s, ids["ids"])
    if before is not None and _htmx():
        return _html(render.chunk(page, cards))
    return _html(render.profile_page(page, view, cards))


def _feed(s, page, ids):
    cards = _cards(s, ids)
    target = _target()
    more = target.find("before=") > 0 or target.find("page=") > 0
    if more and _htmx():
        return _html(render.chunk(page, cards))
    return _html(render.feed(page, cards))


@bp.route("/web/p/<id>", methods=["GET"])
@endpoint(auth=None)
def post(s, id):
    _identify(s)
    found = _cards(s, [id])
    if not found:
        return _not_found()
    card = found[0]
    page = _page(s, card.title if len(card.title) > 0 else card.author_name)
    page.description = _clip(card.text, 160)
    page.back = card.url
    thread = _comments(s, id)
    page.heading = _heading(thread)
    return _html(render.post_page(page, card, thread))


@bp.route("/web/p/<id>/react", methods=["POST"])
@endpoint(auth=None)
def react(s, id):
    refused = _post_guard(s, "/web/p/" + id)
    if refused is not None:
        return refused
    on = request.form.get("on")
    posts.react(s, g.username, id, {"kind": request.form.get("kind") or "", "on": on != "0"})
    return _acted(s, id)


@bp.route("/web/p/<id>/repost", methods=["POST"])
@endpoint(auth=None)
def repost(s, id):
    refused = _post_guard(s, "/web/p/" + id)
    if refused is not None:
        return refused
    original = feeds.posts(s, g.username, _staff(), id)
    cfg = network.current(s)
    if not original or not cfg["reposts"]:
        return _not_found()
    posts.publish(s, g.username, {"type": original[0]["type"], "title": "", "text": "", "link": "",
                                  "tags": [], "media": [], "group": "",
                                  "visibility": cfg["defaultVisibility"], "repostOf": id})
    return _acted(s, id)


@bp.route("/web/p/<id>/comment", methods=["POST"])
@endpoint(auth=None)
def comment(s, id):
    refused = _post_guard(s, "/web/p/" + id)
    if refused is not None:
        return refused
    text = request.form.get("text")
    if text is None:
        raise Status(400, "Required parameter 'text' is not present")
    parent = request.form.get("parent")
    if len(text.strip()) > 0:
        posts.comment(s, g.username, id, {"parentId": "" if parent is None else parent, "text": text.strip()})
    if not _htmx():
        return _redirect("/web/p/" + encode(id) + "#comments")
    page = _page(s, "")
    page.back = "/web/p/" + encode(id)
    thread = _comments(s, id)
    page.heading = _heading(thread)
    return _html(render.thread(page, thread))


@bp.route("/web/u/<username>/follow", methods=["POST"])
@endpoint(auth=None)
def follow(s, username):
    refused = _post_guard(s, "/web/u/" + username)
    if refused is not None:
        return refused
    on = request.form.get("on")
    card = social.unfollow(s, g.username, username) if on == "0" else social.follow(s, g.username, username)
    if not _htmx():
        return _redirect("/web/u/" + encode(username))
    page = _page(s, "")
    return _html(render.follow(page, _profile_view(card, page)))


def _post_guard(s, back):
    """A form post: the member's session and token, else the sign-in page
    (a visitor) or a refusal (a token that does not match)."""
    _identify(s)
    if not _csrf_ok():
        return text_response(403, "")
    return None if len(g.username) > 0 else _redirect(SIGN_IN + "?back=" + encode(back))


def _acted(s, id):
    if not _htmx():
        back = _local_path(request.headers.get("Referer"))
        return _redirect(back if back.startswith("/web") else "/web/p/" + encode(id))
    found = _cards(s, [id])
    if not found:
        return _not_found()
    page = _page(s, "")
    return _html(render.acts(page, found[0]))


@bp.route(SIGN_IN, methods=["GET"])
@endpoint(auth=None)
def sign_in(s):
    _identify(s)
    page = _page(s, "Sign in")
    if request.args.get("error") is not None:
        page.problem = "That email and password do not match an account."
    return _html(render.signin_page(page))


@bp.route(SIGN_IN, methods=["POST"])
@endpoint(auth=None)
def sign_in_form(s):
    over = web.limited("web-signin", config.get_int("plaza.signin.per-minute", 10), 60, "ip")
    if over is not None:
        return over
    username = security.ascii_lower((request.form.get("username") or "").strip())
    password = request.form.get("password") or ""
    if not security.is_enabled(s, username) or not security.password_of_matches(s, username, password):
        return _redirect(SIGN_IN + "?error=1", {"Cache-Control": "no-store"})
    token = security.open_session(s, username)
    r = _redirect("/web", {"Cache-Control": "no-store"})
    r.set_cookie(security.SESSION_COOKIE, token, path="/", httponly=True, samesite="Lax")
    return r


@bp.route(SIGN_OUT, methods=["POST"])
@endpoint(auth=None)
def sign_out(s):
    security.end_session(s, request.cookies.get(security.SESSION_COOKIE))
    r = _redirect("/web")
    r.set_cookie(security.SESSION_COOKIE, "", max_age=0, path="/", httponly=True, samesite="Lax")
    return r


@bp.route("/web/theme.css", methods=["GET"])
@endpoint(auth=None)
def theme(s):
    r = Response(css(network.current(s)), status=200, content_type="text/css; charset=utf-8")
    r.headers["Cache-Control"] = feed_caching.SETTINGS
    return r


@bp.route("/static/htmx-2.0.11.min.js", methods=["GET"])
def htmx():
    r = Response(assets.HTMX, status=200, content_type="text/javascript")
    r.headers["Cache-Control"] = "public, max-age=31536000, immutable"
    return r


def css(cfg):
    primary = colour(cfg["primaryColor"], "#4f46e5")
    accent = colour(cfg["accentColor"], "#ec4899")
    radius = max(0, min(28, cfg["cornerRadius"]))
    return ":root{--brand:" + primary + ";--accent:" + accent + ";--radius:" + str(radius) + "px}\n"


def colour(value, fallback):
    if value is None or (len(value) != 7 and len(value) != 4) or value[0] != "#":
        return fallback
    for c in value[1:]:
        if c not in "0123456789abcdefABCDEF":
            return fallback
    return value


def after_request(response):
    """``WebCaching``: the headers of the pages under ``/web``."""
    target = _target()
    if not request.path.startswith("/web") or request.path.startswith("/web/theme.css"):
        return response
    if response.status_code != 200 or request.method != "GET":
        response.headers["Cache-Control"] = feed_caching.MINE
        return response
    response.headers["Vary"] = "Cookie, HX-Request"
    response.headers["Cache-Control"] = web_policy(target, len(getattr(g, "username", "") or "") > 0)
    post_id = post_id_of(target)
    if post_id is not None:
        response.headers["Surrogate-Key"] = feed_caching.key(post_id)
        response.headers["Cache-Tag"] = feed_caching.key(post_id)
    return response


def web_policy(target, signed_in):
    q = target.find("?")
    path = target if q < 0 else target[:q]
    if path.startswith(SIGN_IN):
        return feed_caching.MINE
    if signed_in:
        return feed_caching.PERSONAL
    return feed_caching.HEAD


def post_id_of(target):
    if not target.startswith("/web/p/"):
        return None
    end = len(target)
    for i in range(7, len(target)):
        if target[i] in "?/#":
            end = i
            break
    return target[7:end] if end > 7 else None


# ------------------------------------------------------------ the models

def _cards(s, ids):
    out = []
    if not ids:
        return out
    joined = ",".join(ids)
    viewer = g.username
    bodies = feeds.posts(s, viewer, _staff(), joined)
    counts = {}
    for n in feeds.counts(s, viewer, _staff(), joined):
        counts[n["id"]] = n
    mine = feeds.mine(s, viewer, joined) if len(viewer) > 0 else None
    originals = {}
    wanted = [b["repostOf"] for b in bodies if b["repostOf"]]
    if wanted:
        for p in feeds.posts(s, viewer, _staff(), ",".join(wanted)):
            originals[p["id"]] = p
    cfg = network.current(s)
    now = clock.wall()
    for p in bodies:
        if p["state"] != access.LIVE:
            continue
        shown = p
        by = ""
        if p["repostOf"]:
            shown = originals.get(p["repostOf"])
            if shown is None:
                continue
            by = p["authorName"]
        out.append(_card(s, shown, by, counts.get(shown["id"]), mine, cfg, now))
    return out


def _card(s, p, reposted_by, n, mine, cfg, now):
    c = PostCard()
    c.id = p["id"]
    c.url = "/web/p/" + encode(p["id"])
    c.act_url = c.url
    c.author = p["author"]
    c.author_name = p["author"] if _blank(p["authorName"]) else p["authorName"]
    c.author_url = "/web/u/" + encode(p["author"])
    c.avatar = _media(p["authorAvatar"])
    c.initial = _initial(c.author_name)
    c.when = ago(now - p["createdAt"])
    c.title = _nz(p["title"])
    c.text = _nz(p["text"])
    c.link = _safe_link(p["link"])
    c.reposted_by = reposted_by
    if not _blank(p["group"]):
        grp = _group_of(s, p["group"])
        if grp is not None:
            c.group_name = grp["name"]
            c.group_url = "/web/g/" + encode(grp["id"])
    for t in p["tags"] or []:
        c.tags.append(_Plain(label="#" + t, url="/web/t/" + encode(t)))
    for m in p["media"] or []:
        v = _Plain(url=("/api/media/" + encode(m["id"])) if _blank(m.get("url")) else m["url"],
                   video=(m.get("kind") or "").startswith("video"), ratio="")
        if m["width"] > 0 and m["height"] > 0:
            v.ratio = str(m["width"]) + " / " + str(m["height"])
        c.media.append(v)
    if n is not None:
        c.score = n["score"]
        c.comments = n["comments"]
        c.reposts = n["reposts"]
    for kind in cfg["reactions"] or []:
        on = mine is not None and (p["id"] + ":" + kind) in (mine["reactions"] or [])
        c.reactions.append(_Plain(kind=kind, glyph=glyph(kind), label=kind, count=_count(n, kind), on=on,
                                  next="0" if on else "1"))
    c.saved = mine is not None and p["id"] in (mine["saved"] or [])
    c.save_next = "0" if c.saved else "1"
    return c


def _comments(s, id):
    rows = feeds.comments(s, g.username, _staff(), id)
    out = []
    now = clock.wall()
    for c in rows:
        name = c["author"] if _blank(c["authorName"]) else c["authorName"]
        removed = c["state"] != access.LIVE
        out.append(_Plain(id=c["id"], author=c["author"], author_name=name,
                          author_url="/web/u/" + encode(c["author"]), initial=_initial(name), removed=removed,
                          text="This comment was removed." if removed else _nz(c["text"]),
                          when=ago(now - c["createdAt"]), depth="d" + str(max(0, min(4, c["depth"])))))
    return out


def _profile_view(card, page):
    name = card["username"] if _blank(card["displayName"]) else card["displayName"]
    rel = _nz(card["relation"])
    followed = rel == "FOLLOWING" or rel == "FRIENDS"
    requested = rel == "REQUESTED"
    return _Plain(username=card["username"], display_name=name, bio=_nz(card["bio"]),
                  avatar=_media(card["avatar"]), initial=_initial(name), website=_safe_link(card["website"]),
                  posts=card["posts"], followers=card["followers"], following=card["following"],
                  can_follow=page.signed_in and rel != "SELF", followed=followed, requested=requested,
                  next="0" if followed or requested else "1",
                  follow_url="/web/u/" + encode(card["username"]) + "/follow")


def _group_of(s, id):
    if not network.current(s)["groups"]:
        return None
    for grp in social.groups(s, g.username):
        if grp["id"] == id:
            return grp
    return None


def _heading(thread):
    return "1 comment" if len(thread) == 1 else str(len(thread)) + " comments"


def _count(n, kind):
    if n is None or n["reactions"] is None:
        return 0
    for one in n["reactions"]:
        if one["name"] == kind:
            return one["count"]
    return 0


def glyph(kind):
    table = {"like": "♥", "love": "♥", "up": "▲", "down": "▼", "laugh": "☺",
             "haha": "☺", "wow": "!", "sad": "☹", "clap": "✦"}
    if kind in table:
        return table[kind]
    return "?" if len(kind) == 0 else kind[0:1]


def ago(millis):
    s = max(0, millis // 1000)
    if s < 60:
        return "now"
    if s < 3600:
        return str(s // 60) + "m"
    if s < 86400:
        return str(s // 3600) + "h"
    if s < 86400 * 30:
        return str(s // 86400) + "d"
    years = s // (86400 * 365)
    return str(years) + "y" if years > 0 else str(s // (86400 * 30)) + "mo"


def _media(avatar):
    if _blank(avatar):
        return ""
    if avatar.startswith("/") or avatar.startswith("https://") or avatar.startswith("http://"):
        return avatar
    return "/api/media/" + encode(avatar)


def _safe_link(link):
    if link is None:
        return ""
    return link if link.startswith("https://") or link.startswith("http://") else ""


def _initial(name):
    return "?" if _blank(name) else name[0:1].upper()


def _clip(text, max_):
    return text if len(text) <= max_ else text[0:max_ - 1] + "…"


def _number(text):
    if text is None:
        return 0
    out = 0
    for c in text[:6]:
        if c < "0" or c > "9":
            return 0
        out = out * 10 + int(c)
    return out


def _local_path(url):
    if url is None:
        return ""
    scheme = url.find("://")
    rest = url if scheme < 0 else url[scheme + 3:]
    slash = 0 if scheme < 0 else rest.find("/")
    if slash < 0:
        return ""
    path = rest[slash:]
    return path if path.startswith("/") and not path.startswith("//") and path.find("\\") < 0 else ""


def _blank(s):
    return s is None or len(s) == 0


def _nz(s):
    return "" if s is None else s


def _not_found():
    return text_response(404, "")


def encode(value):
    """Percent-encodes everything but ``a-z A-Z 0-9 - _ . ~``, byte by byte."""
    out = []
    for b in value.encode("utf-8"):
        c = chr(b)
        if c.isascii() and (c.isalnum() or c in "-_.~"):
            out.append(c)
        else:
            out.append("%%%02X" % b)
    return "".join(out)
