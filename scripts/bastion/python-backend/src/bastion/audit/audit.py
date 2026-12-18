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
"""``Audit``: the append-only, hash-chained event log.

Every row carries the hash of the one before it, and the hash covers every
field length-prefixed, so a changed, removed or reordered row is found by
``report``. ``append`` holds ``audit_head`` with a no-op update first, so
two appends queue on that row instead of taking the same sequence number.
"""
from sqlalchemy import select, text, update

from bastion import clock, ids
from bastion.domain import GENESIS, AuditEvent, AuditHead


def address():
    """``Caller.address``: the client's address, "" outside a request."""
    try:
        from flask import has_request_context, request
        if has_request_context():
            return request.remote_addr or ""
    except ImportError:
        pass
    return ""


def clip(value, size):
    if value is None:
        return ""
    return value if len(value) <= size else value[:size]


def append(s, actor, action, subject, detail):
    if s.execute(text("UPDATE audit_head SET seq = seq WHERE id = 1")).rowcount != 1:
        raise RuntimeError("audit_head is missing; V3__audit.sql creates it")
    tail = s.execute(select(AuditHead.seq, AuditHead.hash).where(AuditHead.id == 1)).one()
    e = AuditEvent(seq=tail[0] + 1, at=clock.wall(), actor=clip(actor, 190), action=clip(action, 40),
                   subject=clip(subject, 190), detail=clip(detail, 500), address=clip(address(), 64),
                   prev_hash=tail[1])
    e.hash = hash_of(e)
    s.add(e)
    s.flush()
    s.execute(update(AuditHead).where(AuditHead.id == 1).values(seq=e.seq, hash=e.hash))
    return e


def append_now(s, actor, action, subject, detail):
    """An event that a refusal raised after it keeps: the Java endpoints
    that audit a refusal are not transactional, so what they wrote is
    committed before the refusal is thrown. Commits ``s``."""
    append(s, actor, action, subject, detail)
    s.commit()


def _field(b, value):
    v = "" if value is None else value
    b.append(str(len(v)))
    b.append(":")
    b.append(v)
    b.append(";")


def hash_of(e):
    b = []
    _field(b, e.prev_hash)
    _field(b, str(e.seq))
    _field(b, str(e.at))
    _field(b, e.actor)
    _field(b, e.action)
    _field(b, e.subject)
    _field(b, e.detail)
    _field(b, e.address)
    return ids.sha256("".join(b))


def after(s, seq, limit):
    page = list(s.scalars(select(AuditEvent).where(AuditEvent.seq > seq).order_by(AuditEvent.seq).limit(500)))
    return page[:limit]


def verify(s):
    return report(s)["problems"]


def report(s):
    """``ChainReportDto``: whether the chain is intact, how many rows were
    checked, the head, the first broken row and every problem."""
    problems = []
    first_broken = 0
    checked = 0
    tail = s.get(AuditHead, 1)
    end = (1 << 63) - 1 if tail is None else tail.seq
    prev = GENESIS
    expected = 1
    last = 0
    more = True
    while more:
        page = after(s, last, 500)
        more = len(page) > 0
        for e in page:
            if e.seq > end:
                more = False
                break
            checked += 1
            before = len(problems)
            if e.seq != expected:
                problems.append("missing #%d before #%d" % (expected, e.seq))
            if prev != e.prev_hash:
                problems.append("#%d does not link to the row before it" % e.seq)
            if hash_of(e) != e.hash:
                problems.append("#%d was changed after it was written" % e.seq)
            if first_broken == 0 and len(problems) > before:
                first_broken = expected if e.seq != expected else e.seq
            prev = e.hash
            expected = e.seq + 1
            last = e.seq
    if tail is not None and (tail.seq != expected - 1 or tail.hash != prev):
        problems.append("the head says #%d but the chain ends at #%d" % (tail.seq, expected - 1))
        if first_broken == 0:
            first_broken = expected
    return {"intact": len(problems) == 0, "checked": checked, "headSeq": 0 if tail is None else tail.seq,
            "headHash": GENESIS if tail is None else tail.hash, "firstBrokenSeq": first_broken,
            "problems": problems}


def dto(e):
    """``AuditEventDto``."""
    return {"seq": e.seq, "at": e.at, "actor": e.actor, "action": e.action, "subject": e.subject,
            "detail": e.detail, "address": e.address, "prevHash": e.prev_hash, "hash": e.hash}
