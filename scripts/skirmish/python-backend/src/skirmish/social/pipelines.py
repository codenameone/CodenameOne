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
"""``Pipelines``: engagement pipelines. "A player who has not played for 7
days gets a push that opens the shop", "a player who reached 300 trophies
and never bought anything gets 20 gems".

A pipeline is a query (``audience``) and an action. Once an hour the server
runs every enabled one: each matching player it has not acted on within the
pipeline's cool-down gets the action, and the time is kept in
``pipeline_hit``, so nobody is pushed twice for the same reason. Pushes go
through Codename One push with the campaign ``pipeline-<name>``, so an open
is attributed to the pipeline in Codename One analytics.

A pipeline as the console sends it is a dict as ``PipelineDto``.
"""
from sqlalchemy import func, select

from skirmish import clock, ids
from skirmish.domain import AdminAction, Pipeline, PipelineHit, Profile
from skirmish.push import game_pushes
from skirmish.social import audience as audiences
from skirmish.social import insights, promotion
from skirmish.web import Status

PUSH = "push"
GEMS = "gems"
MAX_PIPELINES = 20
MAX_GEMS = 500
EVERY = 60 * 60 * 1000


def run_all(s):
    """Every enabled pipeline, once an hour (``web.every``)."""
    for p in _by_name(s):
        if p.enabled != 0:
            run(s, p.id)


def _by_name(s):
    return list(s.scalars(select(Pipeline).order_by(Pipeline.name.asc(), Pipeline.id.asc())).all())


def run(s, id):
    """Runs one pipeline now: answers it with how many players it reached
    in total."""
    p = _find(s, id)
    now = clock.now()
    audience = insights.audience_of(s, audiences.decode(p.conditions))
    # One read of this pipeline's hits, by its index, not one per player.
    last = {}
    for h in s.scalars(select(PipelineHit).where(PipelineHit.pipeline == p.id)).all():
        last[h.username] = h
    due = []
    # The audience is a runtime condition engine, so it is applied in
    # Python, but over one keyset page of players at a time.
    cursor = ""
    page = insights.after(s, cursor, insights.PAGE)
    while page:
        cursor = page[-1].username
        for player in audience.filter(page):
            hit = last.get(player.username)
            if hit is not None and hit.hit_at > now - p.cooldown_days * clock.DAY:
                continue
            if p.action == GEMS:
                player.gems = player.gems + p.amount
            if hit is None:
                hit = PipelineHit(id=p.id + ":" + player.username, pipeline=p.id, username=player.username,
                                  hit_at=now)
                s.add(hit)
            else:
                hit.hit_at = now
            due.append(player.username)
        s.flush()
        page = insights.after(s, cursor, insights.PAGE)
    # "Reached" counts the players the pipeline acted on. A push goes to the
    # devices a player registered; one without any still had their turn, and
    # gets the gems, so they are not chosen again every hour.
    if due:
        game_pushes.broadcast(s, due, ids.next_id(), p.title, p.body, p.screen, "pipeline-" + p.name)
    p.reached = p.reached + len(due)
    p.last_run = now
    s.flush()
    return _dto(p)


def listing(s):
    return [_dto(p) for p in _by_name(s)]


def save(s, admin, d):
    _check(d)
    id = d.get("id")
    fresh = id is None or len(id) == 0
    if fresh:
        if s.scalar(select(func.count()).select_from(Pipeline)) >= MAX_PIPELINES:
            raise Status(400, "At most %d pipelines" % MAX_PIPELINES)
        p = Pipeline(id=ids.next_id(), created_by=admin, reached=0, last_run=0)
        s.add(p)
    else:
        p = _find(s, id)
    p.name = d["name"].strip()
    p.enabled = 1 if d.get("enabled") is True else 0
    p.conditions = audiences.encode(d["conditions"])
    p.action = d["action"]
    p.title = d["title"].strip()
    p.body = d["body"].strip()
    p.screen = "" if d.get("screen") is None else d["screen"]
    p.amount = _int(d, "amount") if d["action"] == GEMS else 0
    p.cooldown_days = _int(d, "cooldownDays")
    s.flush()
    _record(s, admin, "PIPELINE_NEW" if fresh else "PIPELINE_EDIT", p.name + ": " + p.conditions)
    return _dto(p)


def delete(s, admin, id):
    p = _find(s, id)
    dto = _dto(p)
    for h in s.scalars(select(PipelineHit).where(PipelineHit.pipeline == id)).all():
        s.delete(h)
    s.delete(p)
    s.flush()
    _record(s, admin, "PIPELINE_DELETE", dto["name"])
    return dto


def _find(s, id):
    p = s.get(Pipeline, id) if id else None
    if p is None:
        raise Status(404, "No such pipeline")
    return p


def _int(d, name):
    v = d.get(name)
    if v is None:
        return 0
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        raise Status(400, "%s is not a number" % name)
    return int(v)


def _check(d):
    if d is None or d.get("name") is None or len(d["name"].strip()) == 0 or len(d["name"].strip()) > 40:
        raise Status(400, "A name of up to 40 characters")
    conditions = d.get("conditions")
    audiences.check(conditions)
    if not conditions:
        raise Status(400, "At least one condition: a pipeline for everyone is a broadcast")
    if len(audiences.encode(conditions)) > 500:
        raise Status(400, "The conditions are too long")
    action = d.get("action")
    if action != PUSH and action != GEMS:
        raise Status(400, "The action is push or gems")
    if action == GEMS and (_int(d, "amount") < 1 or _int(d, "amount") > MAX_GEMS):
        raise Status(400, "Between 1 and %d gems" % MAX_GEMS)
    title = 0 if d.get("title") is None else len(d["title"].strip())
    body = 0 if d.get("body") is None else len(d["body"].strip())
    if title == 0 or title > 60 or body == 0 or body > 200:
        raise Status(400, "A title of up to 60 characters and a message of up to 200")
    if _int(d, "cooldownDays") < 1 or _int(d, "cooldownDays") > 365:
        raise Status(400, "The cool-down is between 1 and 365 days")
    screen = "" if d.get("screen") is None else d["screen"]
    if screen not in promotion.SCREENS:
        raise Status(400, "Unknown screen " + str(d.get("screen")))


def _dto(p):
    # PipelineDto(id, name, enabled, conditions, action, title, body, screen, amount, cooldownDays, reached, lastRun)
    return {"id": p.id, "name": p.name, "enabled": p.enabled != 0, "conditions": audiences.decode(p.conditions),
            "action": p.action, "title": p.title, "body": p.body, "screen": p.screen, "amount": p.amount,
            "cooldownDays": p.cooldown_days, "reached": p.reached, "lastRun": p.last_run}


def _record(s, admin, action, reason):
    s.add(AdminAction(id=ids.next_id(), admin=admin, username="promote", action=action, reason=reason[:255],
                      created_at=clock.wall()))
    s.flush()
