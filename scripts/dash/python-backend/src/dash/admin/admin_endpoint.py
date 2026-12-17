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
"""``AdminEndpoint``: ``AdminApi``'s routes, god mode. ``@endpoint(auth=
"admin")`` is the security chain's rule for ``/api/admin/**``."""
from flask import Blueprint, request
from sqlalchemy import func, select

from dash import clock
from dash.account import accounts
from dash.admin import flags, moderation
from dash.domain import Profile, RaceEntry, RaceRecord, StorePurchase
from dash.forge import forge
from dash.game import game_endpoint, rooms
from dash.shop import shop
from dash.social import insights, pipelines, promotion
from dash.web import Status, body, caller, endpoint, string

bp = Blueprint("admin", __name__)


@bp.route("/api/admin/stats", methods=["GET"])
@endpoint(auth="admin")
def stats(s):
    today = clock.day_of(clock.now())
    sold = s.scalars(select(StorePurchase).where(StorePurchase.created_at >= today)).all()
    gems = 0
    for p in sold:
        gems += p.gems
    suspended = s.scalar(select(func.count()).select_from(Profile)
                         .where((Profile.banned != 0) | (Profile.suspended_until > clock.wall())))
    return {"players": s.scalar(select(func.count()).select_from(Profile)), "online": rooms.online(),
            "liveRaces": len(rooms.live()),
            "racesToday": s.scalar(select(func.count()).select_from(RaceRecord).where(RaceRecord.ended_at > today)),
            "openFlags": flags.pending_count(s), "suspended": suspended or 0, "purchasesToday": len(sold),
            "gemsSoldToday": gems}


@bp.route("/api/admin/players", methods=["GET"])
@endpoint(auth="admin")
def players(s):
    q = request.args.get("q")
    q = "" if q is None else q.strip()
    like = "%" + q + "%"
    rows = s.scalars(select(Profile).where((Profile.username.like(like)) | (Profile.display_name.like(like)))
                     .order_by(Profile.last_seen.desc(), Profile.username.asc()).limit(100)).all()
    return [accounts.to_dto(s, p) for p in rows]


@bp.route("/api/admin/players/<username>", methods=["GET"])
@endpoint(auth="admin")
def player(s, username):
    p = s.get(Profile, username)
    if p is None:
        raise Status(404, "No such account")
    history = s.scalars(select(RaceEntry).where(RaceEntry.username == username)
                        .order_by(RaceEntry.ended_at.desc(), RaceEntry.id.asc()).limit(30)).all()
    return {"player": accounts.to_dto(s, p), "races": game_endpoint.summaries(history),
            "flags": flags.of(s, username), "actions": moderation.of(s, username),
            "purchases": shop.purchases_of(s, username)}


@bp.route("/api/admin/players/<username>/action", methods=["POST"])
@endpoint(auth="admin")
def act(s, username):
    return moderation.act(s, caller(), username, body())


@bp.route("/api/admin/flags", methods=["GET"])
@endpoint(auth="admin")
def flag_list(s):
    return flags.listing(s, request.args.get("open", "").lower() == "true")


@bp.route("/api/admin/flags/<id>/resolve", methods=["POST"])
@endpoint(auth="admin")
def resolve(s, id):
    return flags.resolve(s, caller(), id)


@bp.route("/api/admin/races", methods=["GET"])
@endpoint(auth="admin")
def live_races(s):
    return rooms.live()


@bp.route("/api/admin/audit", methods=["GET"])
@endpoint(auth="admin")
def audit(s):
    return moderation.newest(s)


@bp.route("/api/admin/forge/packs", methods=["GET"])
@endpoint(auth="admin")
def forge_queue(s):
    return forge.queue(s)


@bp.route("/api/admin/forge/assets", methods=["GET"])
@endpoint(auth="admin")
def forge_assets(s):
    return forge.pending_assets(s)


@bp.route("/api/admin/forge/packs/action", methods=["POST"])
@endpoint(auth="admin")
def forge_pack_action(s):
    b = body()
    if b is None:
        raise Status(400, "Nothing to do")
    return forge.pack_action(s, caller(), string(b, "target"), string(b, "action"), string(b, "reason"))


@bp.route("/api/admin/forge/assets/action", methods=["POST"])
@endpoint(auth="admin")
def forge_asset_action(s):
    b = body()
    if b is None:
        raise Status(400, "Nothing to do")
    return forge.asset_action(s, caller(), string(b, "target"), string(b, "action"), string(b, "reason"))


@bp.route("/api/admin/promote", methods=["GET"])
@endpoint(auth="admin")
def promote(s):
    return promotion.overview(s)


@bp.route("/api/admin/promote/audience", methods=["POST"])
@endpoint(auth="admin")
def audience(s):
    return promotion.audience(s, body())


@bp.route("/api/admin/promote/broadcast", methods=["POST"])
@endpoint(auth="admin")
def broadcast(s):
    return promotion.broadcast(s, caller(), body())


@bp.route("/api/admin/promote/spotlight", methods=["POST"])
@endpoint(auth="admin")
def spotlight(s):
    return promotion.set_spotlight(s, caller(), body())


@bp.route("/api/admin/reports", methods=["GET"])
@endpoint(auth="admin")
def reports(s):
    return insights.report(s, _int(request.args.get("days")))


@bp.route("/api/admin/query", methods=["POST"])
@endpoint(auth="admin")
def query(s):
    b = body()
    return insights.query(s, None if b is None else b.get("conditions"))


@bp.route("/api/admin/pipelines", methods=["GET"])
@endpoint(auth="admin")
def pipeline_list(s):
    return pipelines.listing(s)


@bp.route("/api/admin/pipelines", methods=["POST"])
@endpoint(auth="admin")
def save_pipeline(s):
    return pipelines.save(s, caller(), body())


@bp.route("/api/admin/pipelines/<id>/delete", methods=["POST"])
@endpoint(auth="admin")
def delete_pipeline(s, id):
    return pipelines.delete(s, caller(), id)


@bp.route("/api/admin/pipelines/<id>/run", methods=["POST"])
@endpoint(auth="admin")
def run_pipeline(s, id):
    return pipelines.run(s, id)


def _int(raw):
    """``@Query int days``: 0 when absent, 400 when not a number."""
    if raw is None or raw == "":
        return 0
    try:
        return int(raw)
    except ValueError:
        raise Status(400, "days is not a number")
