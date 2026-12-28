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
"""``Crew``: technicians, their weekly windows, time off and reported
positions."""
from sqlalchemy import delete, func, select, update

from fieldline import clock, ids
from fieldline.domain import LabourRate, Technician, TimeOff, WorkWindow
from fieldline.field import catalog
from fieldline.field.horizon import parse_date
from fieldline.web import Status, number

DEPOT_LAT = catalog.DEPOT_LAT
DEPOT_LNG = catalog.DEPOT_LNG
DEPOT_LABEL = "Fieldline depot, 1200 NW Front Ave"
PALETTE = [0x6366F1, 0x14B8A6, 0xF59E0B, 0xF43F5E, 0x0EA5E9, 0x8B5CF6, 0x10B981, 0xF97316, 0xEC4899, 0x84CC16,
           0x06B6D4, 0xD946EF]


def by_username(s, username):
    return s.scalars(select(Technician).where(Technician.username == username).limit(1)).first()


def enroll(s, username, name):
    existing = by_username(s, username)
    if existing is not None:
        return existing
    count = s.scalar(select(func.count()).select_from(Technician))
    tech = Technician(id="t" + ids.next_id()[:12], username=username, name=name, initials=initials(name),
                      color=PALETTE[count % len(PALETTE)], skills="ELECTRICAL", home_lat=DEPOT_LAT,
                      home_lng=DEPOT_LNG, home_label=DEPOT_LABEL, lat=DEPOT_LAT, lng=DEPOT_LNG, seen_at=0,
                      max_drive_minutes=180, regular_minutes_per_week=40 * 60, max_minutes_per_week=50 * 60,
                      active=1, certifications="", territories="", max_jobs_per_day=8, max_minutes_per_day=600,
                      rate_id="")
    s.add(tech)
    s.flush()
    for day in range(1, 6):
        add_window(s, tech.id, day, 8 * 60, 17 * 60)
    return tech


def add_window(s, tech_id, weekday, start, end):
    s.add(WorkWindow(id="%s:%d:%d" % (tech_id, weekday, start), tech_id=tech_id, weekday=weekday,
                     start_minute=start, end_minute=end))


def initials(name):
    text = "" if name is None else name.strip()
    if len(text) == 0:
        return "?"
    space = text.rfind(" ")
    out = text[0] + text[space + 1] if space > 0 else text[:2]
    return "".join(chr(ord(c) - 32) if "a" <= c <= "z" else c for c in out)


def of(s, username):
    tech = by_username(s, username) if username else None
    if tech is None:
        raise Status(403, "This account is not a technician")
    return tech


def hex_color(color):
    return "#%06x" % (color & 0xFFFFFF)


def to_dto(t, status, jobs_today, utilization):
    # TechnicianDto
    return {"id": t.id, "name": t.name, "initials": t.initials, "color": hex_color(t.color),
            "skills": catalog.split(t.skills), "homeLat": float(t.home_lat), "homeLng": float(t.home_lng),
            "homeLabel": t.home_label, "lat": float(t.lat), "lng": float(t.lng), "status": status,
            "jobsToday": jobs_today, "utilizationPct": utilization, "username": t.username}


def members(s):
    everyone = list(s.scalars(select(Technician)).all())
    everyone.sort(key=lambda t: t.name)
    return [member(t) for t in everyone]


def _strings(value, what):
    if value is None:
        return None
    if not isinstance(value, list) or any(not isinstance(v, str) for v in value):
        raise Status(400, "%s is not a list of text" % what)
    return value


def change(s, wanted):
    tech = None if wanted is None or not isinstance(wanted.get("id"), str) else s.get(Technician, wanted["id"])
    if tech is None:
        raise Status(404, "No such technician")
    skills = catalog.join(_strings(wanted.get("skills"), "skills"))
    if len(skills) == 0:
        raise Status(400, "A technician needs at least one skill")
    drive = number(wanted, "maxDriveMinutes")
    most = number(wanted, "maxMinutesPerWeek")
    regular = number(wanted, "regularMinutesPerWeek")
    _check_limits(drive, regular, most)
    jobs_cap = tech.max_jobs_per_day if number(wanted, "maxJobsPerDay") == 0 else number(wanted, "maxJobsPerDay")
    day_cap = tech.max_minutes_per_day if number(wanted, "maxMinutesPerDay") == 0 \
        else number(wanted, "maxMinutesPerDay")
    if jobs_cap < 1 or jobs_cap > 20:
        raise Status(400, "Keep the jobs a day between 1 and 20")
    if day_cap < 4 * 60 or day_cap > 14 * 60:
        raise Status(400, "Keep the longest day between 4 and 14 hours")
    certs = {}
    wanted_certs = _strings(wanted.get("certifications"), "certifications")
    for item in catalog.split(tech.certifications) if wanted_certs is None else wanted_certs:
        at = item.find("=")
        code = item if at < 0 else item[:at]
        date = "" if at < 0 else item[at + 1:].strip()
        if code not in catalog.CERTIFICATIONS:
            raise Status(400, "Unknown certification " + code)
        if len(date) > 0:
            try:
                parse_date(date)
            except ValueError:
                raise Status(400, "Write the expiry of " + catalog.label(code)
                             + " as year-month-day, like 2027-03-31")
        cert = code if len(date) == 0 else code + "=" + date
        if certs.setdefault(code, cert) != cert:
            raise Status(400, catalog.label(code) + " is there twice")
    wanted_zones = _strings(wanted.get("territories"), "territories")
    zones = catalog.known(catalog.TERRITORIES,
                          catalog.split(tech.territories) if wanted_zones is None else wanted_zones)
    tech.skills = skills
    tech.certifications = ",".join(certs.values())
    tech.territories = ",".join(zones)
    tech.max_jobs_per_day = jobs_cap
    tech.max_minutes_per_day = day_cap
    tech.max_drive_minutes = drive
    tech.regular_minutes_per_week = regular
    tech.max_minutes_per_week = most
    tech.active = 1 if wanted.get("active") is True else 0
    rate_id = wanted.get("rateId")
    if isinstance(rate_id, str) and rate_id != tech.rate_id:
        if len(rate_id) > 0 and s.get(LabourRate, rate_id) is None:
            raise Status(400, "No such labour rate")
        tech.rate_id = rate_id
    s.flush()
    return member(tech)


def member(t):
    # CrewMemberDto
    return {"id": t.id, "name": t.name, "initials": t.initials, "color": hex_color(t.color), "username": t.username,
            "skills": catalog.split(t.skills), "homeLabel": t.home_label, "maxDriveMinutes": t.max_drive_minutes,
            "regularMinutesPerWeek": t.regular_minutes_per_week, "maxMinutesPerWeek": t.max_minutes_per_week,
            "active": bool(t.active), "certifications": catalog.split(t.certifications),
            "territories": catalog.split(t.territories), "maxJobsPerDay": t.max_jobs_per_day,
            "maxMinutesPerDay": t.max_minutes_per_day, "rateId": t.rate_id}


def windows_of(s, tech_id):
    return list(s.scalars(select(WorkWindow).where(WorkWindow.tech_id == tech_id)
                          .order_by(WorkWindow.weekday, WorkWindow.start_minute)).all())


def availability(s, username):
    return availability_of(s, of(s, username))


def availability_of(s, tech):
    week = [{"day": w.weekday, "start": w.start_minute, "end": w.end_minute} for w in windows_of(s, tech.id)]
    # AvailabilityDto
    return {"techId": tech.id, "week": week, "maxDriveMinutes": tech.max_drive_minutes,
            "maxHoursPerWeek": tech.max_minutes_per_week // 60,
            "regularHoursPerWeek": tech.regular_minutes_per_week // 60}


def _minutes(hours, stored):
    return stored if hours == stored // 60 else hours * 60


def _check_limits(drive, regular, most):
    """The same for the technician and for the office, or what one of them saves
    would keep the other from saving anything."""
    if drive < 15 or drive > 8 * 60:
        raise Status(400, "Keep the driving a day between 15 minutes and 8 hours")
    # Regular hours above the most only mean that there is no overtime. They are
    # the office's to set, and the technician who lowers the most cannot.
    if regular < 60 or regular > 70 * 60 or most < 60 or most > 70 * 60:
        raise Status(400, "Regular hours and the most a week are between 1 and 70")


def save_availability(s, username, wanted):
    if wanted is None or not isinstance(wanted.get("week"), list):
        raise Status(400, "Nothing to save")
    tech = of(s, username)
    week = []
    for w in wanted["week"]:
        if not isinstance(w, dict):
            raise Status(400, "Each window is a weekday and at least half an hour inside it")
        week.append((number(w, "day"), number(w, "start"), number(w, "end")))
    for a in range(len(week)):
        day, start, end = week[a]
        if day < 1 or day > 7 or start < 0 or end > 24 * 60 or end - start < 30:
            raise Status(400, "Each window is a weekday and at least half an hour inside it")
        if sum(1 for w in week[:a + 1] if w[0] == day) > 3:
            raise Status(400, "At most three windows a day")
        for b in range(a + 1, len(week)):
            o = week[b]
            if o[0] == day and o[1] < end and start < o[2]:
                raise Status(400, "Two windows overlap")
    # Whole hours here, and minutes in the office: what was not changed keeps them.
    most = _minutes(number(wanted, "maxHoursPerWeek"), tech.max_minutes_per_week)
    drive = number(wanted, "maxDriveMinutes")
    # The regular hours are not the technician's to change: overtime is paid by them.
    _check_limits(drive, tech.regular_minutes_per_week, most)
    # First, since this holds the technician until the end: of two saves at once
    # the second then sees, and replaces, the week of the first.
    s.execute(update(Technician).where(Technician.id == tech.id)
              .values(max_drive_minutes=drive, max_minutes_per_week=most))
    s.execute(delete(WorkWindow).where(WorkWindow.tech_id == tech.id))
    s.flush()
    for day, start, end in week:
        add_window(s, tech.id, day, start, end)
    s.flush()
    s.refresh(tech)
    return availability_of(s, tech)


def time_off_dto(off, tech_name):
    # TimeOffDto
    return {"id": off.id, "techId": off.tech_id, "techName": tech_name, "start": off.start_at, "end": off.end_at,
            "reason": off.reason, "status": off.status}


def my_time_off(s, username):
    tech = of(s, username)
    rows = s.scalars(select(TimeOff).where(TimeOff.tech_id == tech.id).order_by(TimeOff.start_at.desc())).all()
    return [time_off_dto(off, tech.name) for off in rows]


def request_time_off(s, username, request):
    tech = of(s, username)
    reason = None
    if request is not None:
        reason = request.get("reason")
        if reason is not None and not isinstance(reason, str):
            raise Status(400, "reason is not text")
    return time_off_dto(add_time_off(s, tech.id, number(request, "start"), number(request, "end"), reason,
                                     catalog.PENDING), tech.name)


def add_time_off(s, tech_id, start, end, reason, status):
    if end <= start or end - start > 30 * 86400000:
        raise Status(400, "Time off ends after it starts, within 30 days")
    if end < clock.wall():
        raise Status(400, "That time is already over")
    why = "" if reason is None else reason.strip()
    if len(why) > 255:
        why = why[:255]
    off = TimeOff(id="o" + ids.next_id()[:12], tech_id=tech_id, start_at=start, end_at=end,
                  reason="Time off" if len(why) == 0 else why, status=status, created_at=clock.wall())
    s.add(off)
    s.flush()
    return off


def report_location(s, username, lat, lng):
    """Records the position; the caller tells the live hub after commit."""
    if lat < -90 or lat > 90 or lng < -180 or lng > 180:
        raise Status(400, "That is not a position")
    tech = of(s, username)
    tech.lat = lat
    tech.lng = lng
    tech.seen_at = clock.wall()
    s.flush()
    return tech.id
