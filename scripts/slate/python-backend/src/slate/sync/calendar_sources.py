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

"""``CalendarSources`` and the calendars it hands out: Google and Microsoft
(OAuth, read for busy time), a published iCalendar address, and the
simulated ones a development profile uses. A calendar is ``kind()``,
``connect(given, redirect_uri)`` answering the credential to keep, and
``busy(credential, calendars, from, to)`` answering ``[start, end]`` spans;
both raise ``IOError`` when the calendar cannot be read."""
import json

from slate import clock, http_client, zones
from slate.sync import ics
from slate.pay.stripe_payments import encode

GOOGLE = "GOOGLE"
MICROSOFT = "MICROSOFT"
ICS = "ICS"
DEVICE = "DEVICE"

DAY = 86400000


def java_hash(text):
    """``String.hashCode``, as a signed 32-bit integer."""
    h = 0
    for c in text:
        h = (31 * h + ord(c)) & 0xFFFFFFFF
    return h - 0x100000000 if h >= 0x80000000 else h


def parse_instant(text):
    """``Instant.parse`` of ``2026-01-31T10:00:00[.fff]Z`` in epoch
    milliseconds, or None."""
    try:
        if not text.endswith("Z") or len(text) < 20 or text[4] != "-" or text[7] != "-" or text[10] != "T":
            return None
        y, mo, d = int(text[0:4]), int(text[5:7]), int(text[8:10])
        h, mi, s = int(text[11:13]), int(text[14:16]), int(text[17:19])
        millis = 0
        rest = text[19:-1]
        if rest:
            if rest[0] != "." or not rest[1:].isdigit():
                return None
            millis = int((rest[1:] + "000")[:3])
        day = zones.epoch_day(y, mo, d)
        if zones.civil(day) != (y, mo, d) or h > 23 or mi > 59 or s > 59:
            return None
        return day * DAY + (h * 3600 + mi * 60 + s) * 1000 + millis
    except (ValueError, IndexError):
        return None


class OAuthCalendar:
    def __init__(self, token_url, client_id, client_secret):
        self.token_url = token_url
        self.client_id = client_id
        self.client_secret = client_secret

    def connect(self, code, redirect_uri):
        answer = self._token("grant_type=authorization_code&code=" + encode(code or "") + "&redirect_uri="
                             + encode(redirect_uri or ""))
        refresh = answer.get("refresh_token")
        if not isinstance(refresh, str) or len(refresh) == 0:
            raise IOError("The calendar did not grant offline access. Connect it again and allow Slate to see "
                          "when you are busy")
        return refresh

    def access(self, refresh_token):
        answer = self._token("grant_type=refresh_token&refresh_token=" + encode(refresh_token or ""))
        token = answer.get("access_token")
        if not isinstance(token, str):
            raise IOError("The calendar no longer accepts Slate. Connect it again")
        return token

    def _token(self, form):
        body = form + "&client_id=" + encode(self.client_id) + "&client_secret=" + encode(self.client_secret)
        answer = http_client.request("POST", self.token_url, ["Content-Type: application/x-www-form-urlencoded"],
                                     body.encode("utf-8"))
        if answer.status // 100 != 2:
            raise IOError("The calendar refused the sign-in (%d)" % answer.status)
        return _object(answer.body)


def _object(text):
    try:
        value = json.loads(text)
    except ValueError:
        raise IOError("The calendar's answer is not JSON")
    if not isinstance(value, dict):
        raise IOError("The calendar's answer is not an object")
    return value


def call(method, url, bearer, body):
    headers = ["Authorization: Bearer " + bearer, "Content-Type: application/json",
               'Prefer: outlook.timezone="UTC"']
    answer = http_client.request(method, url, headers, None if body is None else body.encode("utf-8"))
    if answer.status // 100 != 2:
        raise IOError("The calendar answered %d" % answer.status)
    return _object(answer.body)


def calendars_of(csv):
    out = []
    for part in (csv or "").split(","):
        part = part.strip()
        if len(part) > 0:
            out.append(part)
    if not out:
        out.append("primary")
    return out


def _span(start, end):
    if not isinstance(start, str) or not isinstance(end, str):
        return None
    s = parse_instant(start)
    e = parse_instant(end)
    return None if s is None or e is None else [s, e]


class GoogleCalendar(OAuthCalendar):
    FREE_BUSY = "https://www.googleapis.com/calendar/v3/freeBusy"

    def __init__(self, client_id, client_secret):
        OAuthCalendar.__init__(self, "https://oauth2.googleapis.com/token", client_id, client_secret)

    def kind(self):
        return GOOGLE

    def busy(self, credential, calendars, from_, to):
        ask = {"timeMin": clock.instant(from_), "timeMax": clock.instant(to),
               "items": [{"id": i} for i in calendars_of(calendars)]}
        answer = call("POST", self.FREE_BUSY, self.access(credential), json.dumps(ask))
        out = []
        everything = answer.get("calendars")
        if not isinstance(everything, dict):
            return out
        for one in everything.values():
            if not isinstance(one, dict) or not isinstance(one.get("busy"), list):
                continue
            for b in one["busy"]:
                if isinstance(b, dict):
                    span = _span(b.get("start"), b.get("end"))
                    if span is not None:
                        out.append(span)
        return out


class MicrosoftCalendar(OAuthCalendar):
    SCHEDULE = "https://graph.microsoft.com/v1.0/me/calendar/getSchedule"
    ME = "https://graph.microsoft.com/v1.0/me"

    def __init__(self, client_id, client_secret):
        OAuthCalendar.__init__(self, "https://login.microsoftonline.com/common/oauth2/v2.0/token", client_id,
                               client_secret)

    def kind(self):
        return MICROSOFT

    def busy(self, credential, calendars, from_, to):
        token = self.access(credential)
        me = call("GET", self.ME, token, None)
        address = me.get("mail")
        if not isinstance(address, str):
            address = me.get("userPrincipalName")
        if not isinstance(address, str):
            raise IOError("The account has no mailbox to read a schedule from")
        ask = {"schedules": [address], "startTime": _time(from_), "endTime": _time(to),
               "availabilityViewInterval": 15}
        answer = call("POST", self.SCHEDULE, token, json.dumps(ask))
        out = []
        value = answer.get("value")
        if not isinstance(value, list):
            return out
        for entry in value:
            if not isinstance(entry, dict) or not isinstance(entry.get("scheduleItems"), list):
                continue
            for item in entry["scheduleItems"]:
                if not isinstance(item, dict):
                    continue
                # Free and working-elsewhere entries are not busy.
                if item.get("status") in ("free", "workingElsewhere"):
                    continue
                span = _ms_span(item.get("start"), item.get("end"))
                if span is not None:
                    out.append(span)
        return out


def _time(millis):
    text = clock.instant(millis)
    return {"dateTime": text[:-1] if text.endswith("Z") else text, "timeZone": "UTC"}


def _utc(local):
    text = local
    dot = text.find(".")
    if dot > 0:
        text = text[:dot]
    return text if text.endswith("Z") else text + "Z"


def _ms_span(start, end):
    if not isinstance(start, dict) or not isinstance(end, dict):
        return None
    s = start.get("dateTime")
    e = end.get("dateTime")
    if not isinstance(s, str) or not isinstance(e, str):
        return None
    return _span(_utc(s), _utc(e))


class SimulatedCalendar:
    """Lunch every weekday, and an hour on a third of them that the
    credential picks."""

    def __init__(self, kind, zone):
        self._kind = kind
        self.zone = zone

    def kind(self):
        return self._kind

    def connect(self, given, redirect_uri):
        if given is None or len(given.strip()) == 0:
            raise IOError("The sign-in was cancelled")
        return "simulated:" + given.strip()

    def busy(self, credential, calendars, from_, to):
        out = []
        h = java_hash(credential)
        pick = abs(int(h - 3 * int(h / 3)))
        day = zones.local(self.zone, from_)[0]
        last = zones.local(self.zone, to)[0]
        while day <= last:
            if zones.weekday(day) <= 5:
                self._add(out, day, 12 * 60 + 30, 13 * 60 + 30, from_, to)
                if zones.civil(day)[2] % 3 == pick:
                    self._add(out, day, 16 * 60, 17 * 60, from_, to)
            day += 1
        return out

    def _add(self, out, day, start_minute, end_minute, from_, to):
        start = zones.at(day, start_minute, self.zone)
        end = zones.at(day, end_minute, self.zone)
        if start < to and end > from_:
            out.append([start, end])


class IcsFeed:
    def __init__(self, zone):
        self.zone = zone

    def kind(self):
        return ICS

    def connect(self, given, redirect_uri):
        url = (given or "").strip()
        if url[:9].lower() == "webcal://":
            url = "https://" + url[9:]
        if url[:8].lower() != "https://" or len(url) > 1900:
            raise IOError("Paste the calendar's https or webcal address")
        _fetch(url)
        return url

    def busy(self, credential, calendars, from_, to):
        return ics.busy(_fetch(credential), self.zone, from_, to)


def _fetch(url):
    answer = http_client.request("GET", url, [])
    if answer.status // 100 != 2:
        raise IOError("The calendar address answered %d" % answer.status)
    body = answer.body
    if body is None or body.find("BEGIN:VCALENDAR") < 0:
        raise IOError("That address is not a calendar")
    return body


class CalendarSources:
    def __init__(self, google_client_id, google_secret, microsoft_client_id, microsoft_secret, simulate, zone):
        self._google_client_id = google_client_id if len(google_secret) > 0 else ""
        self._microsoft_client_id = microsoft_client_id if len(microsoft_secret) > 0 else ""
        if len(self._google_client_id) > 0:
            self.google = GoogleCalendar(google_client_id, google_secret)
        else:
            self.google = SimulatedCalendar(GOOGLE, zone) if simulate else None
        if len(self._microsoft_client_id) > 0:
            self.microsoft = MicrosoftCalendar(microsoft_client_id, microsoft_secret)
        else:
            self.microsoft = SimulatedCalendar(MICROSOFT, zone) if simulate else None
        self.ics = IcsFeed(zone)

    def of(self, kind):
        if kind == GOOGLE:
            return self.google
        if kind == MICROSOFT:
            return self.microsoft
        if kind == ICS:
            return self.ics
        return None

    def google_client_id(self):
        return self._google_client_id

    def microsoft_client_id(self):
        return self._microsoft_client_id
