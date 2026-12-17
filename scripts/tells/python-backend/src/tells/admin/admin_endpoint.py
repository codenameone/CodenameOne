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
"""``AdminEndpoint``: ``AdminApi``'s routes, for accounts with the ADMIN role."""
from flask import Blueprint, request
from sqlalchemy import func, or_, select

from tells import clock
from tells.account import accounts
from tells.admin import flags, moderation
from tells.domain import Profile, ScoreRun, StorePurchase
from tells.push import broadcasts
from tells.run import boards, daily_seeds, runs
from tells.web import Status, body, caller, endpoint, string

bp = Blueprint("admin", __name__)


def _count(s, model, *where):
    q = select(func.count()).select_from(model)
    if where:
        q = q.where(*where)
    return s.scalar(q) or 0


@bp.route("/api/admin/stats", methods=["GET"])
@endpoint(auth="admin")
def stats(s):
    now = clock.now()
    today = clock.day_of(now)
    top = s.scalars(select(Profile).order_by(Profile.best_solo.desc(), Profile.username.asc()).limit(1)).first()
    # AdminStatsDto(players, activeToday, runsToday, flagsOpen, topScore, dailySeed, purchases)
    return {"players": _count(s, Profile), "activeToday": _count(s, Profile, Profile.last_seen >= today),
            "runsToday": _count(s, ScoreRun, ScoreRun.created_at >= today), "flagsOpen": flags.open_count(s),
            "topScore": 0 if top is None else top.best_solo, "dailySeed": daily_seeds.seed_of(s, now),
            "purchases": _count(s, StorePurchase)}


@bp.route("/api/admin/players", methods=["GET"])
@endpoint(auth="admin")
def players(s):
    q = (request.args.get("q") or "").strip()
    like = "%" + q + "%"
    found = s.scalars(select(Profile).where(or_(Profile.username.like(like), Profile.display_name.like(like)))
                      .order_by(Profile.last_seen.desc(), Profile.username.asc()).limit(50)).all()
    return [accounts.to_dto(s, p) for p in found]


@bp.route("/api/admin/players/<username>/action", methods=["POST"])
@endpoint(auth="admin")
def act(s, username):
    return moderation.act(s, caller(), username, body())


@bp.route("/api/admin/flags", methods=["GET"])
@endpoint(auth="admin")
def flag_list(s):
    return flags.list_flags(s, (request.args.get("open") or "").lower() == "true")


@bp.route("/api/admin/flags/<flag_id>/resolve", methods=["POST"])
@endpoint(auth="admin")
def resolve(s, flag_id):
    v = string(body(), "verdict")
    f = flags.resolve(s, caller(), flag_id, v)
    if v is not None and v.upper() == flags.REMOVE:
        runs.recompute_bests(s, f.username)
    moderation.record(s, caller(), f.username, "FLAG %s" % ("null" if v is None else v), f.reason)
    s.flush()
    return flags.to_dto(s, f)


@bp.route("/api/admin/daily", methods=["POST"])
@endpoint(auth="admin")
def set_daily(s):
    b = body()
    value = 0 if b is None else b.get("seed") or 0
    if isinstance(value, bool) or not isinstance(value, int) or value < -(1 << 63) or value >= 1 << 63:
        raise Status(400, "seed is not a number")
    daily_seeds.pick(s, caller(), value)
    moderation.record(s, caller(), "", "SET_DAILY", str(value))
    s.flush()
    return boards.daily(s, caller())


@bp.route("/api/admin/broadcast", methods=["POST"])
@endpoint(auth="admin")
def broadcast(s):
    b = body()
    moderation.record(s, caller(), "", "BROADCAST", "" if b is None else (string(b, "title") or ""))
    return broadcasts.send(s, b)


@bp.route("/api/admin/audit", methods=["GET"])
@endpoint(auth="admin")
def audit(s):
    return moderation.audit(s)
