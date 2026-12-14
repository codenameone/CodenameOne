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

"""``Reports``: what moderators see of the reports people file."""
from sqlalchemy import select

from parley import text
from parley.account import moderation
from parley.contact import contacts
from parley.domain import Report
from parley.web import Status

RESOLVED = "RESOLVED"


def list_(s, status):
    q = select(Report)
    if status is not None and len(status) > 0:
        q = q.where(Report.status == status)
    return [contacts.to_dto(r) for r in s.scalars(q.order_by(Report.created_at.desc(), Report.id.asc())).all()]


def resolve(s, by, id_, outcome):
    row = None if id_ is None else s.get(Report, id_)
    if row is None:
        raise Status(404, "There is no such report")
    said = text.required(outcome, 255, "what was done about the report")
    row.status = RESOLVED
    row.resolved_by = by
    row.outcome = said
    moderation.record(s, row.subject, by, moderation.REPORT, said)
    s.flush()
    return contacts.to_dto(row)
