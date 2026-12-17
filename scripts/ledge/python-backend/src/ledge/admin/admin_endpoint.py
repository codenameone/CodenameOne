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

from ledge import clock, levels
from ledge.account import accounts
from ledge.admin import flags, moderation
from ledge.domain import Attempt, Profile, ScoreRun, StorePurchase
from ledge.push import broadcasts
from ledge.run import boards, daily_seeds, runs
from ledge.web import Status, body, caller, endpoint, string

bp = Blueprint("admin", __name__)

HEATMAP_RUNS = 200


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
    top = s.scalars(select(ScoreRun).where(ScoreRun.struck == 0)
                    .order_by(ScoreRun.score.desc(), ScoreRun.id.asc()).limit(1)).first()
    # AdminStatsDto(players, activeToday, runsToday, flagsOpen, topScore, dailySeed, purchases)
    return {"players": _count(s, Profile), "activeToday": _count(s, Profile, Profile.last_seen >= today),
            "runsToday": _count(s, ScoreRun, ScoreRun.created_at >= today), "flagsOpen": flags.open_count(s),
            "topScore": 0 if top is None else top.score, "dailySeed": daily_seeds.seed_of(s, now),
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
    if isinstance(value, bool) or not isinstance(value, int) or value < 0 or value > daily_seeds.SEED_MASK:
        raise Status(400, "A seed is a whole number from 0 to %d" % daily_seeds.SEED_MASK)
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


@bp.route("/api/admin/heatmap/<level>", methods=["GET"])
@endpoint(auth="admin")
def heatmap(s, level):
    """Where players die on a level: every recent run and attempt replayed,
    hero deaths counted per tile."""
    index = levels.index_of(level)
    if index < 0:
        raise Status(404, "No such level")
    cols, rows = levels.grid(index)
    counts = [0] * (cols * rows)
    replayed = 0
    deaths = 0
    recent = s.scalars(select(ScoreRun).where(ScoreRun.level == level, ScoreRun.struck == 0)
                       .order_by(ScoreRun.created_at.desc(), ScoreRun.id.desc()).limit(HEATMAP_RUNS)).all()
    tries = s.scalars(select(Attempt).where(Attempt.level == level)
                      .order_by(Attempt.created_at.desc(), Attempt.id.desc()).limit(HEATMAP_RUNS)).all()
    for r in list(recent) + list(tries):
        d = levels.add_deaths(index, r.seed, r.log, counts)
        if d >= 0:
            replayed += 1
            deaths += d
    # HeatmapDto(level, cols, rows, cells, runs, deaths)
    return {"level": level, "cols": cols, "rows": rows, "cells": ",".join(str(c) for c in counts),
            "runs": replayed, "deaths": deaths}


@bp.route("/api/admin/audit", methods=["GET"])
@endpoint(auth="admin")
def audit(s):
    return moderation.audit(s)
