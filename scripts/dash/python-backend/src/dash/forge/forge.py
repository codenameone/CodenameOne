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
"""``Forge``: players' content packs from draft to published version, the
files they upload, ratings and reports, and the stars and rewards their
levels pay.

Nothing a client sends is trusted. A draft is only parsed; publishing runs
the same ``Validator`` the editor runs, and a level result is a replay the
server plays again with its own bot (``LevelRun.verify``) before it counts
a single star.
"""
import base64
import binascii
import hashlib

from sqlalchemy import func, select

from dash import clock, ids, rules
from dash.account import lists
from dash.domain import (AdminAction, ForgeAsset, ForgeEarning, ForgePack, ForgePackVersion, ForgeRating,
                         LevelStars, Profile)
from dash.forge import scores
from dash.progress import progression
from dash.web import Status

DRAFT = "draft"
PUBLISHED = "published"
HIDDEN = "hidden"
DELETED = "deleted"

PENDING = "pending"
APPROVED = "approved"
REJECTED = "rejected"

# The owner of the packs the game ships with.
SYSTEM = "system"

MAX_PACKS_PER_PLAYER = 20
MAX_UPLOADS_PER_DAY = 20
# Reports from this many players hide a pack until a moderator looks.
REPORTS_TO_HIDE = 3
# A player's own pack, or a friend's, must not be a coin farm: an unofficial
# level pays at most this much, and all of them together at most
# ``DAILY_COMMUNITY_COINS`` a day. Official levels pay what their designer
# set. What each star of an official level pays the first time:
OFFICIAL_STAR_COINS = 20
OFFICIAL_STAR_XP = 15
COMMUNITY_LEVEL_COINS = 30
COMMUNITY_LEVEL_XP = 20
DAILY_COMMUNITY_COINS = 150

# The pack id the stars of city runs are kept under; no pack has it.
CITY_PACK = "city"

PAGE = 50


def seed_official(s):
    """Publishes the official campaign the first time the server starts,
    and again whenever the game's own copy of it changes."""
    official = rules.official()
    p = s.get(ForgePack, official.id)
    fresh = p is None
    if fresh:
        p = _blank(official.id, SYSTEM)
    elif p.owner != SYSTEM:
        return
    official.with_version(p.version)
    canonical = official.canonical()
    if not fresh and rules.hash_of(canonical) == p.hash:
        return
    p.draft = canonical
    p.official = 1
    _publish_version(s, p, official, fresh)


def _blank(id, owner):
    """A pack row with every column set, as the Java entity's defaults
    are."""
    return ForgePack(id=id, owner=owner, name="", author="", description="", status="", official=0, version=0,
                     hash="", draft="", forked_from="", plays=0, rating_sum=0, rating_count=0, reports=0,
                     levels=0, defs=0, pending_assets=0, created_at=clock.wall(), updated_at=0)


# ---- browsing -------------------------------------------------------------


def list_packs(s, username, scope):
    q = select(ForgePack)
    if scope == "mine":
        rows = s.scalars(q.where(ForgePack.owner == username)
                         .order_by(ForgePack.updated_at.desc(), ForgePack.id.asc()).limit(PAGE)).all()
        rows = [p for p in rows if p.status != DELETED]
    elif scope == "official":
        rows = s.scalars(q.where(ForgePack.status == PUBLISHED, ForgePack.official != 0)
                         .order_by(ForgePack.name.asc(), ForgePack.id.asc()).limit(PAGE)).all()
    elif scope == "new":
        rows = s.scalars(q.where(ForgePack.status == PUBLISHED, ForgePack.pending_assets == 0)
                         .order_by(ForgePack.updated_at.desc(), ForgePack.id.asc()).limit(PAGE)).all()
    else:
        rows = s.scalars(q.where(ForgePack.status == PUBLISHED, ForgePack.pending_assets == 0)
                         .order_by(ForgePack.plays.desc(), ForgePack.id.asc()).limit(PAGE)).all()
    return [summary(p) for p in rows]


def pack(s, username, admin, id):
    """The newest published version. Anyone with the link may open a
    published pack, even one whose files are still waiting for a moderator:
    that is how a player shares a pack with friends before it is listed."""
    p = _visible(s, username, admin, id)
    if p.version == 0:
        raise Status(404, "That pack has not been published yet")
    return version(s, username, admin, id, p.version)


def version(s, username, admin, id, number):
    p = _visible(s, username, admin, id)
    v = s.get(ForgePackVersion, _version_id(id, number))
    if v is None:
        raise Status(404, "No such version")
    # PackDto(summary, content)
    return {"summary": summary(p), "content": v.content}


def draft(s, username, id):
    p = _owned(s, username, id)
    return {"summary": summary(p), "content": p.draft}


# ---- editing --------------------------------------------------------------


def save_draft(s, username, content):
    """Saves a draft. It is parsed, so it is known to be a pack, but not
    validated: a half-built level is a normal thing to save."""
    pack_ = _parse(content)
    if not rules.is_slug(pack_.id, 3, 40):
        raise Status(400, "A pack id is 3 to 40 lower-case letters, digits and dashes")
    p = s.get(ForgePack, pack_.id)
    if p is None:
        mine = s.scalar(select(func.count()).select_from(ForgePack).where(ForgePack.owner == username))
        if mine >= MAX_PACKS_PER_PLAYER:
            raise Status(409, "You have %d packs already" % MAX_PACKS_PER_PLAYER)
        p = _blank(pack_.id, username)
        p.status = DRAFT
        _fill_draft(s, p, pack_, username)
        s.add(p)
    else:
        if username != p.owner:
            raise Status(409, "That pack id is taken")
        if p.status == DELETED:
            p.status = DRAFT if p.version == 0 else PUBLISHED
        _fill_draft(s, p, pack_, username)
    s.flush()
    return summary(p)


def publish(s, username, id):
    """Validates the draft and makes it the pack's next version."""
    p = _owned(s, username, id)
    pack_ = _parse(p.draft)
    problems = rules.problems(pack_)
    if problems:
        raise Status(400, problems[0])
    _publish_version(s, p, pack_, False)
    return summary(p)


def delete(s, username, admin, id):
    p = _existing(s, id) if admin else _owned(s, username, id)
    if p.owner == SYSTEM:
        raise Status(403, "The game's own packs cannot be deleted")
    # Versions are kept: a replay names the version it was played on.
    p.status = DELETED
    p.updated_at = clock.wall()
    s.flush()
    return summary(p)


def fork(s, username, admin, id, new_id):
    """Copies a published pack into a new draft of the caller's own, the way
    a player remixes a friend's campaign."""
    source = pack(s, username, admin, id)
    forked = _parse(source["content"]).forked("" if new_id is None else new_id)
    made = save_draft(s, username, forked.canonical())
    p = s.get(ForgePack, made["id"])
    p.forked_from = id
    s.flush()
    return summary(p)


# ---- ratings and reports --------------------------------------------------


def rate(s, username, pack_id, value):
    if value < 1 or value > 5:
        raise Status(400, "A rating is one to five stars")
    p = _listed(s, pack_id)
    if username == p.owner:
        raise Status(409, "You cannot rate your own pack")
    key = ids.sha256("rate|" + username + "|" + pack_id)
    r = s.get(ForgeRating, key)
    if r is None:
        s.add(ForgeRating(id=key, username=username, pack_id=pack_id, stars=value))
        p.rating_count = p.rating_count + 1
        p.rating_sum = p.rating_sum + value
    else:
        p.rating_sum = p.rating_sum - r.stars + value
        r.stars = value
    s.flush()
    return summary(p)


def report(s, username, pack_id, reason):
    """Counts a player's report once, and hides the pack for review once
    enough players agree. The row lives beside the ratings, keyed apart from
    them, so the rating sums never see it."""
    p = _listed(s, pack_id)
    key = ids.sha256("report|" + username + "|" + pack_id)
    if s.get(ForgeRating, key) is None and username != p.owner:
        s.add(ForgeRating(id=key, username=username, pack_id=pack_id, stars=0))
        p.reports = p.reports + 1
        if p.reports >= REPORTS_TO_HIDE and p.official == 0:
            p.status = HIDDEN
        s.flush()
        _record(s, "player:" + username, pack_id, "REPORT", "" if reason is None else reason)
    return summary(p)


# ---- files ----------------------------------------------------------------


def upload(s, username, file):
    """Stores a model or an image. Files are addressed by their SHA-256, so
    the same file uploaded twice is stored once, and a pack names exactly
    the bytes it was published with. Every new file waits for a moderator
    before a pack using it is listed."""
    if file is None or file.get("data") is None:
        raise Status(400, "Nothing uploaded")
    kind = rules.IMAGE if file.get("kind") == rules.IMAGE else rules.MODEL
    data = _decode(file["data"])
    if data is None or len(data) == 0:
        raise Status(400, "The file is not base64")
    animations = []
    if kind == rules.MODEL:
        problem, animations = rules.inspect_model(data)
        if problem is not None:
            raise Status(400, "That model cannot be used: " + problem)
    elif len(data) > rules.MAX_IMAGE_BYTES or not _is_image(data):
        raise Status(400, "An image is a PNG or JPEG of at most 1 MB")
    sha = hashlib.sha256(data).hexdigest()
    a = s.get(ForgeAsset, sha)
    if a is not None:
        return _asset(a, False)
    recent = s.scalar(select(func.count()).select_from(ForgeAsset)
                      .where(ForgeAsset.owner == username, ForgeAsset.created_at > clock.wall() - clock.DAY))
    if recent >= MAX_UPLOADS_PER_DAY:
        raise Status(429, "That is enough uploads for today")
    name = file.get("name")
    a = ForgeAsset(sha256=sha, owner=username, name=_clip(name, 80), kind=kind, bytes=len(data), status=PENDING,
                   animations=_clip(_join(animations), 2000), data=file["data"], created_at=clock.wall())
    s.add(a)
    s.flush()
    return _asset(a, False)


def download(s, username, admin, sha):
    """A file's bytes. A rejected file is gone for everyone but its owner
    and the moderators."""
    a = s.get(ForgeAsset, sha) if sha else None
    if a is None or (a.status == REJECTED and not admin and username != a.owner):
        raise Status(404, "No such file")
    return _asset(a, True)


# ---- levels ---------------------------------------------------------------


def result(s, username, encoded, city):
    """Counts a finished level. The replay names the pack version it was
    played on; the server plays the player's own commands again against its
    own bot and scores what happens, whatever the app claimed.

    The seed is the app's choice, so a determined player could search for a
    lucky one offline. Stars are capped by what the level can pay, and
    community levels by a daily total, which is what keeps that harmless;
    the boards take only the seeds the app was handed (``scores``)."""
    try:
        replay = rules.decode_replay(encoded)
    except Exception:
        raise Status(400, "That is not a run replay")
    if replay.level_id.startswith(rules.CITY_PREFIX):
        return _city_result(s, username, replay, city)
    pack_id = rules.OFFICIAL_ID
    level_id = replay.level_id
    ref_hash = None
    if "@" in replay.level_id:
        try:
            pack_id, ref_hash, level_id = rules.parse_ref(replay.level_id)
        except ValueError as err:
            raise Status(400, str(err))
    p = _existing(s, pack_id)
    pack_ = rules.official() if ref_hash is None else _parse(_content_with_hash(s, p, ref_hash))
    level = pack_.level(level_id)
    if level is None:
        raise Status(404, "No such level")
    try:
        played = rules.verify(pack_, level_id, replay)
    except ValueError as err:
        raise Status(400, str(err))
    won = played.stars
    score = played.score
    paid_before = _paid_stars(s, username, p.id, level_id)
    row = _record_play(s, username, p.id, level_id, won, score)
    new_stars = row.paid_stars - paid_before
    p.plays = p.plays + 1
    s.flush()

    coins = OFFICIAL_STAR_COINS * new_stars
    xp = OFFICIAL_STAR_XP * new_stars
    if username == p.owner:
        # Testing your own level is free, and pays nothing.
        coins = 0
        xp = 0
    elif p.official == 0:
        coins = min(coins, COMMUNITY_LEVEL_COINS * new_stars // 3)
        xp = min(xp, COMMUNITY_LEVEL_XP * new_stars // 3)
        coins = _spend_daily_allowance(s, username, coins)
    rank = scores.submit(s, username, level_id if ref_hash is None else pack_id + "/" + level_id, replay, played)
    reward = progression.level_reward(s, username, level.name, coins, xp)
    # LevelOutcomeDto(packId, levelId, stars, score, best, rank, reward)
    return {"packId": p.id, "levelId": level_id, "stars": won, "score": score, "best": row.best, "rank": rank,
            "reward": reward}


def _city_result(s, username, replay, spec):
    """A city run. The result carries the route, and the server builds the
    level from it rather than trusting anything about it: the level's id is
    a hash of the route, so a route edited to an easier one names another
    level, with a board of its own. Coins and XP both come out of the
    community levels' daily allowance, since a new route is always a new
    level."""
    try:
        city = rules.decode_city(spec)
    except ValueError:
        raise Status(400, "That is not a city route")
    if city.level_id != replay.level_id:
        raise Status(400, "That run is of another route")
    try:
        played = rules.verify_city(city, replay)
    except ValueError as err:
        raise Status(400, str(err))
    won = played.stars
    score = played.score
    paid_before = _paid_stars(s, username, CITY_PACK, city.level_id)
    row = _record_play(s, username, CITY_PACK, city.level_id, won, score)
    new_stars = row.paid_stars - paid_before
    coins = _spend_daily_allowance(s, username, COMMUNITY_LEVEL_COINS * new_stars // 3)
    # XP follows the coins the allowance granted: any edit of a route is a
    # new level with unpaid stars, so an uncapped XP would farm forever.
    xp = COMMUNITY_LEVEL_XP * coins // COMMUNITY_LEVEL_COINS
    rank = scores.submit(s, username, city.level_id, replay, played)
    reward = progression.level_reward(s, username, city.name, coins, xp)
    return {"packId": CITY_PACK, "levelId": city.level_id, "stars": won, "score": score, "best": row.best,
            "rank": rank, "reward": reward}


def _paid_stars(s, username, pack_id, level_id):
    row = s.get(LevelStars, ids.sha256(username + "|" + pack_id + "|" + level_id))
    return 0 if row is None else row.paid_stars


def _record_play(s, username, pack_id, level_id, won, score):
    """Counts a play of a level and keeps the best stars and score; the
    stars not paid for before are marked paid."""
    key = ids.sha256(username + "|" + pack_id + "|" + level_id)
    row = s.get(LevelStars, key)
    if row is None:
        row = LevelStars(id=key, username=username, pack_id=pack_id, level_id=level_id, stars=0, paid_stars=0,
                         best=0, plays=0, updated_at=0)
        s.add(row)
    row.plays = row.plays + 1
    row.stars = max(row.stars, won)
    row.best = max(row.best, score)
    row.paid_stars = max(row.paid_stars, won)
    row.updated_at = clock.wall()
    s.flush()
    return row


def stars(s, username, pack_id):
    rows = s.scalars(select(LevelStars).where(LevelStars.username == username, LevelStars.pack_id == pack_id)
                     .order_by(LevelStars.level_id.asc()).limit(rules.MAX_LEVELS)).all()
    # LevelStarsDto(packId, levelId, stars, best)
    return [{"packId": m.pack_id, "levelId": m.level_id, "stars": m.stars, "best": m.best} for m in rows]


def published(s, pack_id):
    """The published content of a pack, for a race or a leaderboard; None
    when it is not public."""
    if pack_id == rules.OFFICIAL_ID:
        return rules.official()
    p = s.get(ForgePack, pack_id) if pack_id else None
    if p is None or p.status != PUBLISHED:
        return None
    return _parse(_content_with_hash(s, p, p.hash))


def at_hash(s, pack_id, hash):
    """One exact version of a pack, as a replay names it."""
    if pack_id == rules.OFFICIAL_ID:
        return rules.official()
    return _parse(_content_with_hash(s, _existing(s, pack_id), hash))


# ---- moderation -----------------------------------------------------------


def queue(s):
    rows = s.scalars(select(ForgePack).where((ForgePack.reports > 0) | (ForgePack.status == HIDDEN))
                     .order_by(ForgePack.reports.desc(), ForgePack.id.asc()).limit(PAGE)).all()
    return [summary(p) for p in rows]


def pending_assets(s):
    """Files waiting for a moderator, without their bytes; ``download``
    fetches one to look at."""
    rows = s.scalars(select(ForgeAsset).where(ForgeAsset.status == PENDING)
                     .order_by(ForgeAsset.created_at.asc(), ForgeAsset.sha256.asc()).limit(PAGE)).all()
    return [_asset(a, False) for a in rows]


def pack_action(s, admin, id, action, reason):
    """``hide``, ``restore``, ``official``, ``unofficial`` or ``delete``."""
    p = _existing(s, id)
    if action == "hide":
        p.status = HIDDEN
    elif action == "restore":
        p.status = DRAFT if p.version == 0 else PUBLISHED
        p.reports = 0
    elif action == "official" or action == "unofficial":
        # The game's designer builds a campaign in the same editor any
        # player has, and promotes it here.
        p.official = 1 if action == "official" else 0
    elif action == "delete":
        p.status = DELETED
    else:
        raise Status(400, "Unknown action")
    p.updated_at = clock.wall()
    s.flush()
    _record(s, admin, id, "PACK_" + action, reason)
    return summary(p)


def asset_action(s, admin, sha, action, reason):
    """``approve`` or ``reject``. Either can list a pack that was waiting."""
    a = s.get(ForgeAsset, sha) if sha else None
    if a is None:
        raise Status(404, "No such file")
    if action == "approve":
        a.status = APPROVED
    elif action == "reject":
        a.status = REJECTED
    else:
        raise Status(400, "Unknown action")
    s.flush()
    for p in s.scalars(select(ForgePack).where(ForgePack.pending_assets != 0).order_by(ForgePack.id.asc())
                       .limit(500)).all():
        v = s.get(ForgePackVersion, _version_id(p.id, p.version))
        if v is not None:
            p.pending_assets = 1 if _waiting_on(s, _parse(v.content)) is not None else 0
    s.flush()
    _record(s, admin, a.owner, "ASSET_" + action, _clip(a.name + ": " + ("" if reason is None else reason), 255))
    return _asset(a, False)


# ---- helpers --------------------------------------------------------------


def _publish_version(s, p, pack_, insert):
    missing = _missing_asset(s, pack_)
    if missing is not None:
        raise Status(400, "The file " + missing + " was never uploaded, or was rejected")
    number = p.version + 1
    pack_.with_version(number)
    canonical = pack_.canonical()
    hash = rules.hash_of(canonical)
    s.add(ForgePackVersion(id=_version_id(p.id, number), pack_id=p.id, version=number, hash=hash,
                           content=canonical, published_at=clock.wall()))
    p.version = number
    p.hash = hash
    p.name = _clip(pack_.name, 60)
    p.author = _clip(pack_.author, 60)
    p.description = _clip(pack_.description, 1200)
    p.levels = pack_.levels
    p.defs = pack_.defs
    p.pending_assets = 1 if _waiting_on(s, pack_) is not None else 0
    if p.status != HIDDEN:
        p.status = PUBLISHED
    p.updated_at = clock.wall()
    if insert:
        s.add(p)
    s.flush()


def _missing_asset(s, pack_):
    """The first file the pack names that the server does not have, or a
    moderator rejected."""
    for sha, name in pack_.assets:
        a = s.get(ForgeAsset, sha)
        if a is None or a.status == REJECTED:
            return sha if len(name) == 0 else name
    return None


def _waiting_on(s, pack_):
    for sha, name in pack_.assets:
        a = s.get(ForgeAsset, sha)
        if a is None or a.status != APPROVED:
            return sha
    return None


def _content_with_hash(s, p, hash):
    """The content of the version with this hash: a level is scored against
    exactly what was played, even after the author has published another."""
    if hash is not None and hash == p.hash:
        v = s.get(ForgePackVersion, _version_id(p.id, p.version))
        if v is not None:
            return v.content
    for v in s.scalars(select(ForgePackVersion).where(ForgePackVersion.pack_id == p.id)
                       .order_by(ForgePackVersion.version.desc()).limit(200)).all():
        if v.hash == hash:
            return v.content
    raise Status(404, "That version of the pack is gone")


def _spend_daily_allowance(s, username, coins):
    """Takes up to ``coins`` from what the player may still earn from
    community levels today."""
    if coins <= 0:
        return 0
    day = clock.day_of(clock.now())
    key = ids.sha256("%s|%d" % (username, day))
    e = s.get(ForgeEarning, key)
    if e is None:
        e = ForgeEarning(id=key, username=username, day=day, coins=0)
        s.add(e)
    paid = min(coins, max(0, DAILY_COMMUNITY_COINS - e.coins))
    e.coins = e.coins + paid
    s.flush()
    return paid


def _fill_draft(s, p, pack_, username):
    # The byline is the player's race name, never what the file says.
    who = s.get(Profile, username)
    pack_ = pack_.with_author(username if who is None else who.display_name)
    p.draft = pack_.canonical()
    p.name = _clip(pack_.name, 60)
    if p.version == 0:
        p.author = _clip(pack_.author, 60)
        p.description = _clip(pack_.description, 1200)
        p.levels = pack_.levels
        p.defs = pack_.defs
    p.updated_at = clock.wall()


def _parse(content):
    if content is None or len(content) > rules.MAX_CHARS:
        raise Status(400, "A pack is at most %d KB" % (rules.MAX_CHARS // 1024))
    try:
        return rules.parse(content)
    except ValueError as err:
        raise Status(400, "That is not a content pack: " + str(err))


def _existing(s, id):
    p = s.get(ForgePack, id) if id else None
    if p is None:
        raise Status(404, "No such pack")
    return p


def _owned(s, username, id):
    p = _existing(s, id)
    if username != p.owner or p.status == DELETED:
        raise Status(404, "No such pack")
    return p


def _visible(s, username, admin, id):
    """A pack the caller may open: deleted ones are gone, hidden ones are
    for the owner and the moderators."""
    p = _existing(s, id)
    if admin:
        return p
    if p.status == DELETED or (p.status == HIDDEN and username != p.owner):
        raise Status(404, "No such pack")
    return p


def _listed(s, id):
    p = _existing(s, id)
    if p.status != PUBLISHED and p.status != HIDDEN:
        raise Status(404, "No such pack")
    return p


def _record(s, admin, target, action, reason):
    s.add(AdminAction(id=ids.next_id(), admin=_clip(admin, 190), username=_clip("pack:" + target, 190),
                      action=_clip(action, 24), reason=_clip("" if reason is None else reason, 255),
                      created_at=clock.wall()))
    s.flush()


def _version_id(id, number):
    return "%s:%d" % (id, number)


def summary(p):
    """``PackSummaryDto``, its keys in the record's order."""
    rating = 0 if p.rating_count == 0 else (p.rating_sum * 10 + p.rating_count // 2) // p.rating_count
    return {"id": p.id, "name": p.name, "author": p.author, "owner": p.owner, "description": p.description,
            "version": p.version, "hash": p.hash, "official": p.official != 0, "status": p.status,
            "plays": p.plays, "rating": rating, "ratings": p.rating_count, "levels": p.levels, "defs": p.defs,
            "pendingAssets": p.pending_assets != 0, "updatedAt": p.updated_at}


def _asset(a, with_data):
    """``AssetDto``."""
    return {"sha256": a.sha256, "name": a.name, "kind": a.kind, "bytes": a.bytes, "status": a.status,
            "animations": lists.split(a.animations), "data": a.data if with_data else None}


def _decode(text):
    try:
        return base64.b64decode(text, validate=True)
    except (binascii.Error, ValueError):
        return None


def _is_image(b):
    png = len(b) > 8 and b[0] == 0x89 and b[1:4] == b"PNG"
    jpeg = len(b) > 3 and b[0] == 0xFF and b[1] == 0xD8
    return png or jpeg


def _join(parts):
    return ",".join(p.replace(",", "_") for p in parts)


def _clip(text, limit):
    if text is None:
        return ""
    return text if len(text) <= limit else text[:limit]
