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

"""``IcsPage`` and ``PayReturnPage``: the pages served without a token.
``/ics/p/<feed token>.ics`` is a provider's calendar feed,
``/ics/a/<share token>.ics`` is one appointment, and ``/pay/return`` is where
the processor's hosted page sends the browser back to."""
from flask import Blueprint, Response
from flask import request
from sqlalchemy import select

from slate import clock, db
from slate.booking import queries, states
from slate.domain import Appointment, Location, Provider, Service
from slate.sync import ics

bp = Blueprint("pages", __name__)

DAY = 86400000


def _token(file):
    t = file or ""
    return t[:-4] if t.endswith(".ics") else t


def _calendar(body):
    return Response(body.encode("utf-8"), status=200, content_type="text/calendar; charset=utf-8")


def _missing():
    return Response(b"No such calendar", status=404, content_type="text/plain; charset=utf-8")


def _event(s, a):
    service = s.get(Service, a.service_id)
    location = s.get(Location, a.location_id)
    e = ics.Event()
    e.uid = a.id
    e.start = a.starts_at
    e.end = a.ends_at
    e.summary = "Appointment" if service is None else service.name
    e.location = (a.meeting_url if a.online else "" if location is None
                  else location.name + ", " + location.address)
    e.url = a.meeting_url
    e.cancelled = a.state == states.CANCELLED
    return e


@bp.route("/ics/p/<file>", methods=["GET"])
def feed(file):
    s = db.session()
    try:
        taken = db.begin_exclusive()
        try:
            p = s.scalar(select(Provider).where(Provider.feed_token == _token(file)))
            if p is None or not p.active:
                return _missing()
            now = clock.wall()
            events = []
            for a in queries.for_provider(s, p.username, now - 14 * DAY, now + 120 * DAY):
                if a.state == states.HELD:
                    continue
                e = _event(s, a)
                e.summary = e.summary + " - " + a.client_name
                events.append(e)
            return _calendar(ics.write("Slate - " + p.display_name, events))
        finally:
            db.end_exclusive(taken)
    finally:
        s.close()


@bp.route("/ics/a/<file>", methods=["GET"])
def appointment(file):
    s = db.session()
    try:
        taken = db.begin_exclusive()
        try:
            a = s.scalar(select(Appointment).where(Appointment.share_token == _token(file)))
            if a is None or a.state == states.HELD:
                return _missing()
            e = _event(s, a)
            e.alarm_minutes = 60
            return _calendar(ics.write("Slate", [e]))
        finally:
            db.end_exclusive(taken)
    finally:
        s.close()


@bp.route("/pay/return", methods=["GET"])
def pay_return():
    done = request.args.get("result") == "done"
    html = ("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
            "<title>Slate</title><style>body{font-family:-apple-system,system-ui,"
            "sans-serif;margin:0;min-height:100vh;display:flex;align-items:center;"
            "justify-content:center;background:#f6f7f9;color:#14161a}"
            "main{max-width:22rem;padding:2rem;text-align:center}"
            "h1{font-size:1.4rem}p{color:#5b6270;line-height:1.5}</style></head>"
            "<body><main><h1>" + ("Card added" if done else "No card was added") + "</h1><p>"
            + ("You can close this page and go back to Slate to finish." if done
               else "You can close this page and go back to Slate to try again.")
            + "</p></main></body></html>")
    return Response(html.encode("utf-8"), status=200, content_type="text/html; charset=utf-8")
