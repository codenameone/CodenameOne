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

"""``Ics``: iCalendar written for the feeds and read for the busy time of a
calendar address. Times are epoch milliseconds."""
from slate import clock, zones

DAY = 86400000


class Event:
    def __init__(self):
        self.uid = ""
        self.start = 0
        self.end = 0
        self.summary = ""
        self.description = ""
        self.location = ""
        self.url = ""
        self.alarm_minutes = 0
        self.cancelled = False


def utc(millis):
    """``yyyyMMdd'T'HHmmss'Z'`` of an instant."""
    day = clock.day_of(millis)
    rest = (millis - day) // 1000
    return "%sT%02d%02d%02dZ" % (clock.date(day).replace("-", ""), rest // 3600, rest // 60 % 60, rest % 60)


def write(name, events):
    out = []
    _line(out, "BEGIN:VCALENDAR")
    _line(out, "VERSION:2.0")
    _line(out, "PRODID:-//Codename One//Slate//EN")
    _line(out, "CALSCALE:GREGORIAN")
    _line(out, "METHOD:PUBLISH")
    _line(out, "X-WR-CALNAME:" + text(name))
    stamp = utc(clock.wall())
    for e in events:
        _line(out, "BEGIN:VEVENT")
        _line(out, "UID:" + e.uid + "@slate")
        _line(out, "DTSTAMP:" + stamp)
        _line(out, "DTSTART:" + utc(e.start))
        _line(out, "DTEND:" + utc(e.end))
        _line(out, "SUMMARY:" + text(e.summary))
        if len(e.description) > 0:
            _line(out, "DESCRIPTION:" + text(e.description))
        if len(e.location) > 0:
            _line(out, "LOCATION:" + text(e.location))
        if len(e.url) > 0:
            _line(out, "URL:" + e.url)
        _line(out, "STATUS:" + ("CANCELLED" if e.cancelled else "CONFIRMED"))
        if e.alarm_minutes > 0 and not e.cancelled:
            _line(out, "BEGIN:VALARM")
            _line(out, "ACTION:DISPLAY")
            _line(out, "DESCRIPTION:" + text(e.summary))
            _line(out, "TRIGGER:-PT%dM" % e.alarm_minutes)
            _line(out, "END:VALARM")
        _line(out, "END:VEVENT")
    _line(out, "END:VCALENDAR")
    return "".join(out)


def busy(calendar, zone, from_, to):
    """The ``[start, end]`` spans of a calendar's events that overlap
    ``[from_, to)``, skipping transparent and cancelled ones."""
    out = []
    in_event = False
    start = -1
    end = -1
    duration_ = -1
    free = False
    for line in _unfold(calendar):
        if line == "BEGIN:VEVENT":
            in_event = True
            start = end = duration_ = -1
            free = False
            continue
        if not in_event:
            continue
        if line == "END:VEVENT":
            in_event = False
            if end < 0 and start >= 0 and duration_ >= 0:
                end = start + duration_
            if not free and start >= 0 and end > start and start < to and end > from_:
                out.append([start, end])
            continue
        colon = line.find(":")
        if colon < 0:
            continue
        head = line[:colon]
        value = line[colon + 1:].strip()
        name = head
        tz = ""
        semi = head.find(";")
        if semi >= 0:
            name = head[:semi]
            at = head.find("TZID=")
            if at >= 0:
                stop = head.find(";", at)
                tz = head[at + 5:len(head) if stop < 0 else stop]
        if name == "DTSTART":
            start = time(value, tz, zone)
        elif name == "DTEND":
            end = time(value, tz, zone)
        elif name == "DURATION":
            duration_ = duration(value)
        elif name == "TRANSP":
            free = free or value == "TRANSPARENT"
        elif name == "STATUS":
            free = free or value == "CANCELLED"
    return out


def _digits(text_, n):
    return len(text_) == n and all("0" <= c <= "9" for c in text_)


def _midnight(day, zone):
    return zones.at(day, 0, zone)


def time(value, tz, fallback):
    """One DTSTART or DTEND value as an instant, or -1 for one that does
    not parse."""
    try:
        if len(value) == 8:
            if not _digits(value, 8):
                return -1
            return _midnight(zones.epoch_day(int(value[0:4]), int(value[4:6]), int(value[6:8])), fallback)
        zulu = value.endswith("Z")
        body = value[:-1] if zulu else value
        if len(body) != 15 or body[8] != "T" or not _digits(body[0:8], 8) or not _digits(body[9:], 6):
            return -1
        y, mo, d = int(body[0:4]), int(body[4:6]), int(body[6:8])
        h, mi, s = int(body[9:11]), int(body[11:13]), int(body[13:15])
        if mo < 1 or mo > 12 or d < 1 or d > 31 or h > 23 or mi > 59 or s > 59:
            return -1
        day = zones.epoch_day(y, mo, d)
        if zones.civil(day) != (y, mo, d):
            return -1
        if zulu:
            return day * DAY + (h * 3600 + mi * 60 + s) * 1000
        zone = fallback
        if len(tz) > 0:
            try:
                zone = zones.zone_of(tz)
            except Exception:
                zone = fallback
        return day * DAY + (h * 3600 + mi * 60 + s) * 1000 - zone.offset_of_wall(y, mo, d, h, mi)
    except Exception:
        return -1


def duration(value):
    total = 0
    number = 0
    seen = False
    for c in value:
        if "0" <= c <= "9":
            number = number * 10 + (ord(c) - 48)
            seen = True
        elif c == "W":
            total += number * 7 * DAY
            number = 0
        elif c == "D":
            total += number * DAY
            number = 0
        elif c == "H":
            total += number * 3600000
            number = 0
        elif c == "M":
            total += number * 60000
            number = 0
        elif c == "S":
            total += number * 1000
            number = 0
    return total if seen else -1


def _unfold(text_):
    out = []
    for raw in (text_ or "").split("\n"):
        line = raw[:-1] if raw.endswith("\r") else raw
        if (line.startswith(" ") or line.startswith("\t")) and out:
            out[-1] = out[-1] + line[1:]
        elif len(line) > 0:
            out.append(line)
    return out


def text(value):
    out = []
    for c in value or "":
        if c == "\\" or c == "," or c == ";":
            out.append("\\" + c)
        elif c == "\n":
            out.append("\\n")
        elif c != "\r":
            out.append(c)
    return "".join(out)


def _line(out, line):
    at = 0
    while len(line) - at > 74:
        out.append(line[at:at + 74] + "\r\n ")
        at += 74
    out.append(line[at:] + "\r\n")
