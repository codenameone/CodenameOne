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
"""``Jobs``: a job's record (status, checklist, photos and their diagnosis,
the customer's signature), the technician's day and the dispatch board."""
import base64
import binascii
import json
import math

from sqlalchemy import func, select

from fieldline import clock, ids
from fieldline.domain import Job, JobCheck, JobPhoto, Preference, Signature, Site, Technician, TimeOff
from fieldline.field import catalog, crew, planner, timekeeping
from fieldline.web import Status, number

MAX_PHOTO = 2000000
MAX_SIGNATURE = 400000


def _check_dto(c):
    # CheckDto
    return {"index": c.ordinal, "label": c.label, "result": c.result, "note": c.note}


def checks_of(s, job_id):
    return list(s.scalars(select(JobCheck).where(JobCheck.job_id == job_id).order_by(JobCheck.ordinal)).all())


def photos_of(s, job_id):
    return list(s.scalars(select(JobPhoto).where(JobPhoto.job_id == job_id)
                          .order_by(JobPhoto.taken_at, JobPhoto.id)).all())


def _photo_count(s, job_id):
    return s.scalar(select(func.count()).select_from(JobPhoto).where(JobPhoto.job_id == job_id))


def _signed(s, job_id, lock=False):
    return s.get(Signature, job_id, with_for_update=lock or None, populate_existing=lock) is not None


def to_dto(s, job, site, tech_name, detail):
    checklist = []
    photo_count = 0
    signed = False
    if detail:
        checklist = [_check_dto(c) for c in checks_of(s, job.id)]
        photo_count = _photo_count(s, job.id)
        signed = _signed(s, job.id)
    # JobDto
    return {"id": job.id, "title": job.title, "kind": job.kind, "status": job.status, "priority": job.priority,
            "siteId": job.site_id, "siteName": "" if site is None else site.name,
            "address": "" if site is None else site.address, "lat": 0.0 if site is None else float(site.lat),
            "lng": 0.0 if site is None else float(site.lng), "customer": "" if site is None else site.customer,
            "contactPhone": "" if site is None else site.contact_phone,
            "assetType": "" if site is None else site.asset_type,
            "assetModel": "" if site is None else site.asset_model, "description": job.description,
            "durationMinutes": job.duration_minutes, "skills": catalog.split(job.skills),
            "windowStart": job.window_start, "windowEnd": job.window_end, "techId": job.tech_id,
            "techName": "" if tech_name is None else tech_name, "plannedStart": job.planned_start,
            "plannedEnd": job.planned_end, "travelBefore": job.travel_before, "sequence": job.sequence,
            "actualStart": job.actual_start, "actualEnd": job.actual_end, "checklist": checklist,
            "photos": photo_count, "signed": signed, "notes": job.notes, "dueAt": job.due_at,
            "certifications": catalog.split(job.certifications), "afterJobId": job.after_job_id,
            "excludedTechs": catalog.split(job.excluded_techs),
            "territory": "" if site is None else catalog.territory_of(site.lat, site.lng),
            "unassignedReason": job.unassigned_reason}


def reachable(s, user, job_id, lock=False):
    """The job, when ``user`` may see it. With ``lock`` it is read as it is stored
    now and nobody else changes it, or signs it, before this is over."""
    job = s.get(Job, job_id, with_for_update=lock or None, populate_existing=lock)
    if job is None:
        raise Status(404, "No such job")
    if not user["dispatcher"]:
        mine = user.get("techId")
        me = s.get(Technician, mine) if mine else None
        if me is None or not me.active or mine != job.tech_id:
            raise Status(403, "That job is not assigned to you")
    return job


def name_of(s, tech_id):
    if not tech_id:
        return ""
    t = s.get(Technician, tech_id)
    return "" if t is None else t.name


def job(s, user, job_id):
    j = reachable(s, user, job_id)
    return to_dto(s, j, s.get(Site, j.site_id), name_of(s, j.tech_id), True)


def today(s, username):
    tech = crew.by_username(s, username)
    if tech is None:
        raise Status(403, "This account is not a technician")
    h = planner.horizon()
    shown = 0
    for d in range(h.days()):
        if _has_work(planner.planned_for(s, tech.id, h.day_start(d), h.day_start(d + 1)), d == 0):
            shown = d
            break
    out = []
    drive = 0
    done = 0
    busy = 0
    status = "AVAILABLE"
    for j in planner.planned_for(s, tech.id, h.day_start(shown), h.day_start(shown + 1)):
        if j.status == catalog.CANCELLED:
            continue
        out.append(to_dto(s, j, s.get(Site, j.site_id), tech.name, True))
        drive += j.travel_before
        busy += j.duration_minutes
        if j.status == catalog.COMPLETED:
            done += 1
        if catalog.is_under_way(j.status):
            status = j.status
    me = crew.to_dto(tech, status, len(out), min(100, busy * 100 // 540))
    # TodayDto
    return {"me": me, "jobs": out, "driveMinutes": drive, "done": done, "day": h.day_start(shown),
            "clockedInAt": timekeeping.clocked_in_at(s, tech.id)}


def _has_work(day, is_today):
    for j in day:
        if j.status == catalog.CANCELLED:
            continue
        if is_today or j.status != catalog.COMPLETED:
            return True
    return False


def board(s):
    h = planner.horizon()
    in_span = planner.jobs_in_span(s, h.origin(), h.end())
    site_ids = set(j.site_id for j in in_span)
    site_map = {}
    if site_ids:
        for site in s.scalars(select(Site).where(Site.id.in_(sorted(site_ids)))).all():
            site_map[site.id] = site
    team = planner.active_technicians(s)
    tech_map = {t.id: t for t in team}
    on_today = {}
    state = {}
    jobs_out = []
    day_end = h.day_start(1)
    for j in in_span:
        if j.status == catalog.CANCELLED:
            continue
        t = tech_map.get(j.tech_id)
        jobs_out.append(to_dto(s, j, site_map.get(j.site_id), "" if t is None else t.name, False))
        if t is not None and h.origin() <= j.planned_start < day_end:
            c = on_today.setdefault(t.id, [0, 0])
            c[0] += 1
            c[1] += j.duration_minutes
            if catalog.is_under_way(j.status):
                state[t.id] = j.status
    offs = []
    now = clock.wall()
    for off in planner.time_off_overlapping(s, h.origin(), h.end()):
        if off.status == catalog.DECLINED:
            continue
        t = tech_map.get(off.tech_id)
        offs.append(crew.time_off_dto(off, off.tech_id if t is None else t.name))
        if t is not None and off.status == catalog.APPROVED and off.start_at <= now < off.end_at:
            state[t.id] = "OFF"
    people = []
    for t in team:
        c = on_today.get(t.id)
        people.append(crew.to_dto(t, state.get(t.id, "AVAILABLE"), 0 if c is None else c[0],
                                  0 if c is None else min(100, c[1] * 100 // 540)))
    # BreakDto
    pauses = [{"techId": b.tech_id, "start": b.start_at, "end": b.end_at}
              for b in planner.breaks_overlapping(s, h.origin(), h.end())]
    last = planner.history(s, 1)
    # BoardDto
    return {"dayStart": h.origin(), "dayEnd": h.day_start(1), "days": h.days(), "technicians": people, "jobs": jobs_out,
            "kpis": planner.current_kpis(s), "lastRun": last[0] if last else None, "timeOff": offs,
            "breaks": pauses}


def pending_time_off(s):
    rows = s.scalars(select(TimeOff).where(TimeOff.status == catalog.PENDING).order_by(TimeOff.start_at)).all()
    return [crew.time_off_dto(off, name_of(s, off.tech_id)) for off in rows]


def sites(s):
    # SiteDto
    return [{"id": x.id, "name": x.name, "address": x.address, "lat": float(x.lat), "lng": float(x.lng),
             "customer": x.customer, "assetType": x.asset_type, "assetModel": x.asset_model}
            for x in s.scalars(select(Site).order_by(Site.name)).all()]


def _str(wanted, name):
    v = wanted.get(name)
    return v if isinstance(v, str) else None


def _strs(wanted, name):
    v = wanted.get(name)
    if not isinstance(v, list):
        return None
    return [x for x in v if isinstance(x, str)]


def create(s, wanted):
    if wanted is None:
        raise Status(400, "Nothing to create")
    site_id = _str(wanted, "siteId")
    site = None if site_id is None else s.get(Site, site_id)
    if site is None:
        raise Status(400, "Pick a site")
    title = (_str(wanted, "title") or "").strip()
    if len(title) == 0 or len(title) > 160:
        raise Status(400, "A title is 1 to 160 characters")
    kind = _str(wanted, "kind") if catalog.is_kind(_str(wanted, "kind")) else catalog.REPAIR
    duration = number(wanted, "durationMinutes")
    if duration < 15 or duration > 600:
        raise Status(400, "A job takes 15 minutes to 10 hours")
    window_start = number(wanted, "windowStart")
    window_end = number(wanted, "windowEnd")
    if window_end - window_start < duration * 60000:
        raise Status(400, "The window is shorter than the job")
    skills = _strs(wanted, "skills")
    skills = catalog.skill_for(site.asset_type) if not skills else catalog.join(skills)
    due = number(wanted, "dueAt")
    if due != 0 and due < window_start + duration * 60000:
        raise Status(400, "The SLA deadline is before the job could be done")
    after = (_str(wanted, "afterJobId") or "").strip()
    if len(after) > 0 and s.get(Job, after) is None:
        raise Status(400, "The job this waits on does not exist")
    excluded = []
    for tid in _strs(wanted, "excludedTechs") or []:
        if s.get(Technician, tid) is None:
            raise Status(400, "Unknown technician " + tid)
        if tid not in excluded:
            excluded.append(tid)
    if len(",".join(excluded)) > 255:
        # What the column holds.
        raise Status(400, "Too many technicians to leave out")
    j = new_job(s, "j" + ids.next_id()[:12], title, kind, number(wanted, "priority"), site,
                _str(wanted, "description"), duration, skills, window_start, window_end)
    if due > 0:
        j.due_at = due
    certs = _strs(wanted, "certifications")
    if certs is not None:
        j.certifications = ",".join(catalog.known(catalog.CERTIFICATIONS, certs))
    j.after_job_id = after
    j.excluded_techs = ",".join(excluded)
    s.flush()
    return to_dto(s, j, site, "", True)


def new_job(s, job_id, title, kind, priority, site, description, duration, skills, window_start, window_end):
    now = clock.wall()
    j = Job(id=job_id, title=title, kind=kind, status=catalog.UNASSIGNED, priority=max(1, min(5, priority)),
            site_id=site.id, duration_minutes=duration, skills=skills, window_start=window_start,
            window_end=window_end, certifications=catalog.certification_for(site.asset_type), created_at=now,
            updated_at=now)
    d = "" if description is None else description.strip()
    j.description = d[:1000]
    policy = planner.policy(s)
    hours = policy.urgent_sla_hours if j.priority >= 4 else policy.routine_sla_hours
    sla = max(now, window_start) + hours * 3600000
    j.due_at = max(window_start + duration * 60000, min(window_end, sla))
    s.add(j)
    for i, line in enumerate(catalog.checklist(kind, site.asset_type)):
        s.add(JobCheck(id="%s:%d" % (job_id, i), job_id=job_id, ordinal=i, label=line))
    s.flush()
    return j


def username_of(s, tech_id):
    t = s.get(Technician, tech_id) if tech_id else None
    return None if t is None else t.username


def set_status(s, user, job_id, status, lat, lng):
    """Commits, then tells the board: the frame says what is now true."""
    out = advance(s, user, job_id, status, lat, lng)
    timekeeping.job_status(s, out["techId"], out["id"], out["status"])
    technician = username_of(s, out["techId"])
    s.commit()
    from fieldline.live import live_hub
    live_hub.job_changed(out["id"], out["status"], technician)
    return out


def intake(s, job_id, status):
    before = []
    held = []

    def body():
        held.append(hold(s, job_id, status, before))
        return None

    planner.publish(s, body)
    out = held[0]
    if before:
        from fieldline.live import live_hub
        live_hub.job_changed(out["id"], out["status"], username_of(s, before[0]))
    return out


def hold(s, job_id, status, previous_tech):
    if status != catalog.UNASSIGNED and not catalog.is_held(status):
        raise Status(409, "Jobs are scheduled on the board, not here")
    # A technician may set out while this is decided.
    j = None if job_id is None else s.get(Job, job_id, with_for_update=True, populate_existing=True)
    if j is None:
        raise Status(404, "No such job")
    frm = j.status
    if not catalog.is_open(frm):
        raise Status(409, "That job is closed")
    if catalog.is_under_way(frm):
        raise Status(409, "That job has started; it stays with its technician")
    if frm == catalog.SCHEDULED and status == catalog.UNASSIGNED:
        raise Status(409, "Take a scheduled job off the plan on the board")
    if len(j.tech_id) > 0:
        previous_tech.append(j.tech_id)
        j.previous_tech_id = j.tech_id
        j.tech_id = ""
        j.planned_start = 0
        j.planned_end = 0
        j.travel_before = 0
        j.sequence = 0
    j.status = status
    j.updated_at = clock.wall()
    s.flush()
    return to_dto(s, j, s.get(Site, j.site_id), "", False)


_FLOW = [catalog.UNASSIGNED, catalog.SCHEDULED, catalog.EN_ROUTE, catalog.ON_SITE, catalog.COMPLETED]


def _order(status):
    return _FLOW.index(status) if status in _FLOW else -1


def _check_position(lat, lng):
    if not (-90 <= lat <= 90 and -180 <= lng <= 180):
        raise Status(400, "That is not a position")


def advance(s, user, job_id, status, lat, lng):
    _check_position(lat, lng)
    j = reachable(s, user, job_id, True)
    frm = j.status
    a = _order(frm)
    b = _order(status)
    if catalog.is_held(frm):
        raise Status(409, "That job is on hold")
    if b < 0 or b <= a or frm == catalog.CANCELLED:
        raise Status(409, "This job cannot go to that step any more")
    if len(j.tech_id) == 0:
        raise Status(409, "Assign the job first")
    site = s.get(Site, j.site_id)
    now = clock.wall()
    if status == catalog.ON_SITE or (status == catalog.COMPLETED and j.actual_start == 0):
        j.actual_start = now
        if site is not None and (lat != 0 or lng != 0):
            km = distance_km(lat, lng, site.lat, site.lng)
            if km > 0.5:
                _note(j, "Checked in " + repr(planner.jround(km * 10) / 10.0) + " km from the site.")
    if status == catalog.COMPLETED:
        _require_answers(s, job_id)
        if j.kind == catalog.INSPECTION and not _signed(s, job_id):
            raise Status(409, "An inspection needs the customer's signature")
        j.actual_end = now
    j.status = status
    j.updated_at = now
    s.flush()
    return to_dto(s, j, site, name_of(s, j.tech_id), True)


def _note(j, line):
    """Adds a line to the notes. With no room for it they stay as they are: what
    somebody wrote is not cut for it."""
    notes = line if len(j.notes) == 0 else j.notes + "\n" + line
    if len(notes) <= 2000:
        j.notes = notes


def distance_km(lat1, lng1, lat2, lng2):
    d_lat = math.radians(lat2 - lat1)
    turn = lng2 - lng1
    if turn > 180:
        turn -= 360
    elif turn < -180:
        # The short way round, over the date line.
        turn += 360
    d_lng = math.radians(turn) * math.cos(math.radians((lat1 + lat2) / 2))
    return 6371.0 * math.sqrt(d_lat * d_lat + d_lng * d_lng)


def save_checklist(s, user, job_id, wanted):
    j = reachable(s, user, job_id, True)
    if wanted is None:
        raise Status(400, "Nothing to save")
    if _signed(s, job_id, True) or j.status == catalog.COMPLETED:
        raise Status(409, "This job is signed off; its record is closed")
    by_index = {c.ordinal: c for c in checks_of(s, job_id)}
    lines = wanted.get("checklist")
    if isinstance(lines, list):
        for c in lines:
            if not isinstance(c, dict):
                continue
            row = by_index.get(number(c, "index"))
            if row is None:
                continue
            r = c.get("result") if isinstance(c.get("result"), str) else ""
            if len(r) > 0 and r not in (catalog.PASS, catalog.FAIL, catalog.NA):
                raise Status(400, "A result is PASS, FAIL or NA")
            n = c.get("note").strip() if isinstance(c.get("note"), str) else ""
            row.result = r
            row.note = n[:500]
    if isinstance(wanted.get("notes"), str):
        j.notes = wanted["notes"].strip()[:2000]
    j.updated_at = clock.wall()
    s.flush()
    return to_dto(s, j, s.get(Site, j.site_id), name_of(s, j.tech_id), True)


def _check_picture(data):
    try:
        base64.b64decode(data, validate=True)
    except (binascii.Error, ValueError):
        raise Status(400, "That is not a picture")


def add_photo(s, user, job_id, upload):
    data = None if upload is None else upload.get("data")
    if not isinstance(data, str) or len(data) == 0:
        raise Status(400, "No photo")
    if len(data) > MAX_PHOTO:
        raise Status(413, "That photo is too large; send it at most 1.5 MB")
    mime = "image/png" if upload.get("mime") == "image/png" else "image/jpeg"
    _check_picture(data)
    note = upload.get("note").strip() if isinstance(upload.get("note"), str) else ""
    note = note[:500]
    photo = _store_photo(s, user, job_id, data, mime, note)
    diagnosis = None
    if wants_assist(s, user["username"]):
        # The photo is kept whatever the diagnosis does: commit it first,
        # as the Java server's own transaction around storePhoto does. It is
        # stored, whoever the planner gave the job to since.
        s.commit()
        from fieldline.ai import diagnostician
        diagnosis = diagnostician.diagnose(s, _context(s, s.get(Job, job_id)), data, mime, note)
        _keep_diagnosis(s, photo.id, diagnosis)
    s.commit()
    from fieldline.live import live_hub
    live_hub.job_changed(job_id, "PHOTO", None)
    # PhotoDto
    return {"id": photo.id, "jobId": job_id, "takenAt": photo.taken_at, "note": note, "data": None,
            "diagnosis": diagnosis}


def wants_assist(s, username):
    p = s.get(Preference, username)
    return p is None or bool(p.ai_assist)


def _store_photo(s, user, job_id, data, mime, note):
    j = reachable(s, user, job_id, True)
    if _signed(s, job_id, True) or j.status == catalog.COMPLETED:
        raise Status(409, "This job is signed off; its record is closed")
    if _photo_count(s, job_id) >= 24:
        raise Status(409, "A job keeps at most 24 photos")
    photo = JobPhoto(id="p" + ids.next_id()[:12], job_id=job_id, taken_at=clock.wall(), note=note, mime=mime,
                     data=data, diagnosis="")
    s.add(photo)
    s.flush()
    return photo


def _keep_diagnosis(s, photo_id, d):
    photo = s.get(JobPhoto, photo_id)
    if photo is not None and d is not None:
        photo.diagnosis = json.dumps({"issue": d["issue"], "severity": d["severity"],
                                      "likelyCause": d["likelyCause"], "recommendedAction": d["recommendedAction"],
                                      "parts": d["parts"], "confidence": d["confidence"],
                                      "safetyNote": d["safetyNote"], "source": d["source"]},
                                     separators=(",", ":"))
        s.flush()


def _text(m, key):
    v = m.get(key)
    if v is None:
        return ""
    if isinstance(v, bool):
        return "true" if v else "false"
    return v if isinstance(v, str) else json.dumps(v)


def read_diagnosis(text):
    if not text:
        return None
    try:
        m = json.loads(text)
    except ValueError:
        return None
    if not isinstance(m, dict):
        return None
    parts = [str(p) for p in m.get("parts")] if isinstance(m.get("parts"), list) else []
    c = m.get("confidence")
    # DiagnosisDto
    return {"issue": _text(m, "issue"), "severity": _text(m, "severity"), "likelyCause": _text(m, "likelyCause"),
            "recommendedAction": _text(m, "recommendedAction"), "parts": parts,
            "confidence": int(c) if isinstance(c, (int, float)) and not isinstance(c, bool) else 0,
            "safetyNote": _text(m, "safetyNote"), "source": _text(m, "source")}


def photos(s, user, job_id):
    reachable(s, user, job_id)
    return [{"id": p.id, "jobId": job_id, "takenAt": p.taken_at, "note": p.note, "data": p.data,
             "diagnosis": read_diagnosis(p.diagnosis)} for p in photos_of(s, job_id)]


def context(s, user, job_id):
    return _context(s, reachable(s, user, job_id))


def _context(s, j):
    from fieldline.ai.job_context import JobContext
    site = s.get(Site, j.site_id)
    c = JobContext()
    c.job_id = j.id
    c.title = j.title
    c.kind = j.kind
    c.description = j.description
    c.notes = j.notes
    c.technician = name_of(s, j.tech_id)
    if site is not None:
        c.site = site.name
        c.customer = site.customer
        c.asset_type = site.asset_type
        c.asset_model = site.asset_model
    for k in checks_of(s, j.id):
        c.checklist.append(_check_dto(k))
    for p in photos_of(s, j.id):
        d = read_diagnosis(p.diagnosis)
        if d is not None:
            c.diagnoses.append(d)
        if len(p.note) > 0:
            c.photo_notes.append(p.note)
    return c


def draft_report(s, user, job_id):
    from fieldline.ai import diagnostician
    return diagnostician.report(s, context(s, user, job_id))


def _require_answers(s, job_id):
    for c in checks_of(s, job_id):
        if len(c.result) == 0:
            raise Status(409, "Answer every checklist line first: " + c.label)


def sign(s, user, job_id, wanted):
    j = reachable(s, user, job_id, True)
    png = None if wanted is None else wanted.get("png")
    if not isinstance(png, str) or len(png) < 100:
        raise Status(400, "No signature")
    if len(png) > MAX_SIGNATURE:
        raise Status(413, "That signature is too large")
    _check_picture(png)
    signer = wanted.get("signerName").strip() if isinstance(wanted.get("signerName"), str) else ""
    if len(signer) == 0:
        raise Status(400, "Who is signing?")
    if len(signer) > 120:
        raise Status(400, "That name is too long; keep it to 120 characters")
    lat = _double(wanted, "lat")
    lng = _double(wanted, "lng")
    _check_position(lat, lng)
    if _signed(s, job_id, True):
        raise Status(409, "This job is already signed")
    if j.status != catalog.ON_SITE:
        raise Status(409, "The customer signs while you are on site")
    # Signing closes the record, so a line still open then could never be
    # answered, nor the job finished.
    _require_answers(s, job_id)
    sig = Signature(job_id=job_id, signer_name=signer, png=png, signed_at=clock.wall(),
                    lat=lat, lng=lng)
    sig.report_hash = seal(s, j, sig)
    s.add(sig)
    s.flush()
    return _signature_dto(job_id, sig, True)


def _double(wanted, name):
    v = wanted.get(name)
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        return 0.0
    return float(v)


def _signature_dto(job_id, sig, verified):
    # SignatureDto
    return {"jobId": job_id, "signerName": sig.signer_name, "png": sig.png, "signedAt": sig.signed_at,
            "lat": float(sig.lat), "lng": float(sig.lng), "reportHash": sig.report_hash, "verified": verified}


def signature(s, user, job_id):
    j = reachable(s, user, job_id)
    sig = s.get(Signature, job_id)
    if sig is None:
        raise Status(404, "Not signed yet")
    return _signature_dto(job_id, sig, sig.report_hash in (seal(s, j, sig), ids.sha256(canonical(s, j, sig))))


def java_hash(text):
    """``String.hashCode``."""
    h = 0
    for ch in text:
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    return h - 0x100000000 if h >= 0x80000000 else h


def seal(s, j, sig):
    """The hash that seals a record as it reads now, as ``Work.seal`` does. What
    somebody wrote goes with its length, or a note could pass for the lines that
    follow it."""
    out = ["fieldline-report-v2\n"]

    def text(name, value):
        # Java counts UTF-16 units.
        out.append("%s=%d:%s\n" % (name, len(value.encode("utf-16-le", "surrogatepass")) // 2, value))

    text("job", j.id)
    text("title", j.title)
    text("site", j.site_id)
    text("tech", j.tech_id)
    out.append("arrived=%d\n" % j.actual_start)
    for c in checks_of(s, j.id):
        out.append("check=%d\n" % c.ordinal)
        text("label", c.label)
        text("result", c.result)
        text("note", c.note)
    for p in photos_of(s, j.id):
        text("photo", p.id)
        text("note", p.note)
        text("picture", ids.sha256(p.data))
    text("notes", j.notes)
    text("signer", sig.signer_name)
    out.append("at=%d\n" % sig.signed_at)
    out.append("where=%d,%d\n" % (planner.jround(sig.lat * 100000), planner.jround(sig.lng * 100000)))
    text("signature", ids.sha256(sig.png))
    return ids.sha256("".join(out))


def canonical(s, j, sig):
    """What was hashed before ``seal`` covered the pictures, the notes under them
    and the wording of the checklist."""
    out = ["fieldline-report-v1\n", "job=", j.id, "\n", "title=", j.title, "\n", "site=", j.site_id, "\n",
           "tech=", j.tech_id, "\n", "arrived=", str(j.actual_start), "\n"]
    for c in checks_of(s, j.id):
        out.append("check.%d=%s|%s\n" % (c.ordinal, c.result, c.note))
    for p in photos_of(s, j.id):
        out.append("photo=" + p.id + "\n")
    out.append("notes=" + j.notes.replace("\n", " ") + "\n")
    out.append("signer=" + sig.signer_name + "\n")
    out.append("at=%d\n" % sig.signed_at)
    out.append("where=%d,%d\n" % (planner.jround(sig.lat * 100000), planner.jround(sig.lng * 100000)))
    out.append("png=%d:%d" % (len(sig.png), java_hash(sig.png)))
    return "".join(out)
