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
"""``Assistant``: the chat on the technician's and the dispatcher's
screens. With a model it converses and calls tools -- the manuals, a job,
a day, and for dispatchers re-planning; without one, rules over the
message answer the common requests."""
import sys

from fieldline import clock, db
from fieldline.ai import claude_client, manuals
from fieldline.ai import words as w
from fieldline.domain import Job, Site, Technician
from fieldline.field import catalog, crew, jobs, planner
from fieldline.field.horizon import Horizon
from fieldline.web import Status

MAX_ROUNDS = 8
# The longest message, and the most of an earlier turn that goes to the model.
MAX_TEXT = 4000


class Turn:
    def __init__(self):
        self.actions = []
        self.run = None


def _reply(reply, actions, run, source):
    # AssistantReplyDto
    return {"reply": reply, "actions": actions, "run": run, "source": source}


def ask(s, user, request):
    message = None if request is None else request.get("message")
    if not isinstance(message, str) or len(message.strip()) == 0:
        raise Status(400, "Ask something")
    if len(message) > MAX_TEXT:
        raise Status(400, "That message is too long")
    turn = Turn()
    claude = claude_client.client()
    if claude.is_live():
        try:
            reply = _converse(s, claude, user, request, turn)
            return _reply(reply, turn.actions, turn.run, claude.model_name())
        except IOError as failed:
            print("Assistant fell back to the rules: %s" % failed, file=sys.stderr)
            if turn.actions:
                return _reply("Done, but I lost the connection before I could summarize. Check the board.",
                              turn.actions, turn.run, claude.model_name())
        except Exception as failed:
            if not turn.actions:
                raise
            # The steps before it stand. Not heard of, they would be done twice.
            s.rollback()
            print("Assistant stopped halfway: %r" % failed, file=sys.stderr)
            return _reply("Something went wrong after the first changes. They are listed here, and nothing else was"
                          " changed. Check the board.", turn.actions, turn.run, claude.model_name())
    reply = rules(s, user, request, turn)
    if turn.run is not None:
        reply = "Done. Here is what changed:"
    return _reply(reply, turn.actions, turn.run, "demo")


def _zone_id(z):
    return getattr(z, "key", None) or "UTC"


def _system(user):
    h = planner.horizon()
    out = ("You are Fieldline's assistant for a field-service company: HVAC, boilers, fire "
           "protection, elevators, electrical, solar, controls and backflow work in "
           "commercial buildings. Now is " + h.label(clock.wall()) + " (" + _zone_id(h.zone())
           + "). Day offsets count from today (0) in that zone.\n")
    out += "You are talking to " + user["displayName"] + ", "
    if user["dispatcher"]:
        out += ("a dispatcher. You can read and change the schedule with the tools. Before "
                "changing anything, be sure who and when is meant; if a name matches more "
                "than one technician, ask. After a change, report what moved, from the "
                "tool's result, in a few lines.\n")
    else:
        out += ("a technician on site. Help them diagnose and fix equipment. Answer from "
                "the manual excerpts the search_manuals tool returns and cite their "
                "titles; say plainly when the manuals do not cover something. Safety "
                "first: lockout, gas, refrigerant, arc flash and life-safety systems.\n")
    out += "Be brief: this is read on a phone, often with gloves on. Plain text, short lines, no tables."
    return out


def _tool(name, description, props, *required):
    return {"name": name, "description": description,
            "input_schema": {"type": "object", "properties": props, "required": list(required),
                             "additionalProperties": False}}


def _str_prop(description):
    return {"type": "string", "description": description}


def _int_prop(description):
    return {"type": "integer", "description": description}


def _tools(user):
    out = [_tool("search_manuals", "Searches the equipment manuals. Returns the best passages with their titles.",
                 {"query": _str_prop("What to look for: symptoms, fault codes, part names"),
                  "asset_type": _str_prop("Optional: equipment kind, e.g. 'Commercial boiler'")}, "query"),
           _tool("job_details", "Everything recorded about one job: site, equipment, checklist, notes.",
                 {"job_id": _str_prop("The job's id")}, "job_id")]
    if not user["dispatcher"]:
        out.append(_tool("my_day", "The signed-in technician's jobs for a day, in driving order.",
                         {"day_offset": _int_prop("0 for today")}, "day_offset"))
        return out
    out.append(_tool("list_jobs", "Jobs on one day, optionally only one status. Returns id, "
                     "title, technician, planned time, priority.",
                     {"day_offset": _int_prop("0 for today"),
                      "status": _str_prop("Optional: UNASSIGNED, AWAITING_PARTS, BLOCKED, "
                                          "SCHEDULED, EN_ROUTE, ON_SITE, COMPLETED")}, "day_offset"))
    out.append(_tool("technician_schedule", "One technician's route for a day, with drive times.",
                     {"technician": _str_prop("Name or id"), "day_offset": _int_prop("0 for today")},
                     "technician", "day_offset"))
    out.append(_tool("find_substitutes", "Technicians qualified for a job and how busy each is "
                     "that day, nearest first.", {"job_id": _str_prop("The job's id")}, "job_id"))
    out.append(_tool("mark_absent", "Records that a technician is out and re-plans around it. "
                     "Changes the schedule.",
                     {"technician": _str_prop("Name or id"), "day_offset": _int_prop("First day out, 0 for today"),
                      "days": _int_prop("How many days, 1 or more"), "reason": _str_prop("Short reason")},
                     "technician", "day_offset", "days", "reason"))
    out.append(_tool("move_job", "Gives a job to a technician at a time, checking every rule "
                     "first. Changes the schedule when it holds.",
                     {"job_id": _str_prop("The job's id"), "technician": _str_prop("Name or id"),
                      "day_offset": _int_prop("0 for today"), "time": _str_prop("Local start time HH:MM")},
                     "job_id", "technician", "day_offset", "time"))
    out.append(_tool("optimize", "Re-optimizes the whole plan. Changes the schedule.", {}))
    return out


def _converse(s, claude, user, request, turn):
    messages = []
    history = request.get("history")
    if isinstance(history, list):
        for t in history[max(0, len(history) - 12):]:
            if not isinstance(t, dict) or not isinstance(t.get("text"), str) or len(t["text"]) == 0:
                continue
            role = "assistant" if t.get("role") == "assistant" else "user"
            if messages and messages[-1]["role"] == role:
                messages[-1]["content"] = messages[-1]["content"] + "\n" + t["text"][:MAX_TEXT]
            else:
                messages.append({"role": role, "content": t["text"][:MAX_TEXT]})
    text = request["message"].strip()
    job_id = request.get("jobId")
    if isinstance(job_id, str) and len(job_id) > 0:
        text = "(About job " + job_id + ")\n" + text
    if messages and messages[-1]["role"] == "user":
        messages.pop()
    if messages and messages[0]["role"] != "user":
        messages.pop(0)
    messages.append({"role": "user", "content": text})
    body = {"max_tokens": 16000, "system": _system(user), "thinking": {"type": "adaptive"},
            "output_config": {"effort": "medium"}, "tools": _tools(user), "messages": messages}
    for _ in range(MAX_ROUNDS):
        response = db.while_away(s, lambda: claude.message(body))
        stop = claude_client.stop_reason(response)
        if stop == "refusal":
            return "I can't help with that one."
        if stop != "tool_use":
            reply = claude_client.text(response).strip()
            if len(reply) > 0:
                return reply
            # Thinking counts as well, and can leave no room for an answer.
            return "Done." if turn.actions else "I could not finish that answer. Ask again, perhaps for less at once."
        content = response.get("content")
        messages.append({"role": "assistant", "content": content})
        results = []
        for block in content if isinstance(content, list) else []:
            if not isinstance(block, dict) or block.get("type") != "tool_use":
                continue
            given = block.get("input")
            error = False
            try:
                output = call(s, user, str(block.get("name")), given if isinstance(given, dict) else {}, turn)
            except Status as refused:
                s.rollback()
                output = refused.reason
                error = True
            result = {"type": "tool_result", "tool_use_id": block.get("id"), "content": output}
            if error:
                result["is_error"] = True
            results.append(result)
        messages.append({"role": "user", "content": results})
    return "That took more steps than I allow myself. Here is what I did so far."


def _in_str(given, key):
    v = given.get(key)
    if v is None:
        return ""
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, float) and v == int(v):
        return repr(v)
    return str(v)


def _in_num(given, key):
    v = given.get(key)
    return int(v) if isinstance(v, (int, float)) and not isinstance(v, bool) else 0


def call(s, user, name, given, turn):
    if name == "search_manuals":
        return search_manuals(s, _in_str(given, "query"), _in_str(given, "asset_type"))
    if name == "job_details":
        return job_details(s, user, _in_str(given, "job_id"))
    if name == "my_day":
        return my_schedule(s, user["username"], _in_num(given, "day_offset"))
    if not user["dispatcher"]:
        raise Status(403, "Only a dispatcher can do that")
    if name == "list_jobs":
        return list_jobs(s, _in_num(given, "day_offset"), _in_str(given, "status"))
    if name == "technician_schedule":
        return schedule(s, technician(s, _in_str(given, "technician")), _in_num(given, "day_offset"))
    if name == "find_substitutes":
        return substitutes(s, _in_str(given, "job_id"))
    if name == "mark_absent":
        tech = technician(s, _in_str(given, "technician"))
        h = planner.horizon()
        frm = max(0, _in_num(given, "day_offset"))
        days = max(1, min(14, _in_num(given, "days")))
        start = max(clock.wall(), h.day_start(frm))
        run = planner.absence(s, {"techId": tech.id, "start": start, "end": h.day_start(frm + days),
                                  "reason": _in_str(given, "reason")}, user["username"])
        turn.run = run
        turn.actions.append(run["summary"])
        return describe(run)
    if name == "move_job":
        tech = technician(s, _in_str(given, "technician"))
        start = at(_in_num(given, "day_offset"), _in_str(given, "time"))
        v = planner.move(s, {"jobId": _in_str(given, "job_id"), "techId": tech.id, "start": start, "apply": True},
                         user["username"])
        if not v["ok"]:
            return "Refused: " + v["message"]
        turn.run = v["run"]
        turn.actions.append(v["message"] if v["run"] is None else v["run"]["summary"])
        return v["message"] + ("" if not v["warnings"] else "\n" + "\n".join(v["warnings"]))
    if name == "optimize":
        run = planner.optimize(s, user["username"])
        turn.run = run
        turn.actions.append(run["summary"])
        return describe(run)
    raise Status(400, "No tool called " + name)


def describe(run):
    out = run["summary"]
    before = run.get("before")
    after = run.get("after")
    if before is not None and after is not None:
        out += "\nUnassigned %d -> %d; driving %d -> %d min; overtime %d -> %d min" % (
            before["unassigned"], after["unassigned"], before["driveMinutes"], after["driveMinutes"],
            before["overtimeMinutes"], after["overtimeMinutes"])
    for c in (run.get("changes") or [])[:12]:
        out += "\n- " + str(c["jobTitle"]) + ": " + str(c["reason"])
    return out


def search_manuals(s, query, asset_type):
    hits = manuals.search(s, query, None if len(asset_type) == 0 else asset_type, 4)
    if not hits:
        return "No manual passage matches."
    return "".join("[" + h.chunk.title + "]\n" + h.chunk.body + "\n\n" for h in hits).strip()


def _may_see(s, user, job):
    """As for the job itself: a job nobody holds has no technician, as an account
    without a technician's row has none, and one who was demoted keeps the row."""
    if user["dispatcher"]:
        return True
    mine = user.get("techId")
    me = s.get(Technician, mine) if mine else None
    return me is not None and bool(me.active) and mine == job.tech_id


def job_details(s, user, job_id):
    job = s.get(Job, job_id)
    if job is None:
        raise Status(404, "No job " + job_id)
    if not _may_see(s, user, job):
        raise Status(403, "That job is not yours")
    site = s.get(Site, job.site_id)
    h = planner.horizon()
    lines = "".join("\n- " + c.label + ": " + (c.result if len(c.result) > 0 else "open")
                    + (" (" + c.note + ")" if len(c.note) > 0 else "") for c in jobs.checks_of(s, job_id))
    return job.id + ": " + job.title + " [" + job.kind + ", " + job.status + ", priority %d]\n" % job.priority \
        + ("" if site is None else site.name + ", " + site.address + "; " + site.asset_type + " "
           + site.asset_model + "\n") \
        + "Reported: " + job.description + "\n" \
        + ("Planned " + h.label(job.planned_start) + "\n" if job.planned_start > 0 else "") \
        + ("Notes: " + job.notes + "\n" if len(job.notes) > 0 else "") \
        + ("Checklist:" + lines if lines else "")


def list_jobs(s, day_offset, status):
    h = planner.horizon()
    out = ""
    n = 0
    start, end = h.day_start(day_offset), h.day_start(day_offset + 1)
    for job in planner.jobs_in_span(s, start, end):
        if len(status) > 0 and status != job.status:
            continue
        # Due that day, and planned for another one.
        if job.planned_start > 0 and not start <= job.planned_start < end:
            continue
        t = None if len(job.tech_id) == 0 else s.get(Technician, job.tech_id)
        out += job.id + " | " + job.title + " | " + ("unassigned" if t is None else t.name) + " | " \
            + (h.label(job.planned_start) if job.planned_start > 0 else "-") + " | P%d | " % job.priority \
            + job.status + "\n"
        n += 1
    return "No jobs." if n == 0 else out


def my_schedule(s, username, day_offset):
    me = crew.by_username(s, username)
    if me is None:
        raise Status(403, "You are not a technician")
    return schedule(s, me, day_offset)


def schedule(s, tech, day_offset):
    h = planner.horizon()
    day = planner.planned_for(s, tech.id, h.day_start(day_offset), h.day_start(day_offset + 1))
    if not day:
        return tech.name + " has nothing planned that day."
    out = tech.name + ":\n"
    for job in day:
        out += h.time(job.planned_start) + "-" + h.time(job.planned_end) + " " + job.id + " " + job.title \
            + " (%d min drive)\n" % job.travel_before
    return out


def substitutes(s, job_id):
    job = s.get(Job, job_id)
    if job is None:
        raise Status(404, "No job " + job_id)
    site = s.get(Site, job.site_id)
    h = planner.horizon()
    day_start = job.planned_start if job.planned_start > 0 else job.window_start
    day = Horizon.of(day_start, 1, h.zone())
    rows = []
    for t in planner.active_technicians(s):
        if t.id == job.tech_id or planner.unfit(job, t, day_start) is not None:
            continue
        booked = 0
        for j in planner.planned_for(s, t.id, day.origin(), day.end()):
            booked += j.duration_minutes + j.travel_before
        km = 0.0 if site is None else distance_km(t.lat, t.lng, site.lat, site.lng)
        rows.append((t, km, booked))
    rows.sort(key=lambda r: r[1])
    if not rows:
        return "Nobody else is qualified for it."
    out = ""
    for t, km, booked in rows:
        out += t.name + " (" + t.id + "): " + repr(planner.jround(km * 10) / 10.0) + " km away, %d min booked that day\n" \
            % booked
    return out


def distance_km(lat1, lng1, lat2, lng2):
    return jobs.distance_km(lat1, lng1, lat2, lng2)


def technician(s, who):
    by_id = s.get(Technician, who)
    if by_id is not None:
        return by_id
    q = w.fold(who).strip()
    exact = []
    found = []
    for t in planner.active_technicians(s):
        name = w.fold(t.name).strip()
        if len(q) > 0 and name == q:
            exact.append(t)
        elif len(q) > 0 and (w.has(name, q) or name.startswith(q)):
            found.append(t)
    if not exact and not found:
        raise Status(404, "No technician called " + who)
    return _only(exact or found, who)


def _only(found, who):
    if len(found) == 1:
        return found[0]
    # With what else they can be told by: two may have the same name.
    raise Status(409, who + " could be " + ", ".join(t.name + " (" + t.id + ")" for t in found))


def _parse_int(text):
    body = text[1:] if text[:1] in ("-", "+") else text
    if not body or any(c < "0" or c > "9" for c in body):
        raise ValueError(text)
    return int(text)


def at(day_offset, hhmm):
    h = planner.horizon()
    colon = -1 if hhmm is None else hhmm.find(":")
    if colon < 1:
        raise Status(400, "A time is HH:MM")
    try:
        hours = _parse_int(hhmm[:colon].strip())
        minutes = _parse_int(hhmm[colon + 1:].strip())
    except ValueError:
        raise Status(400, "A time is HH:MM")
    if hours < 0 or hours > 23 or minutes < 0 or minutes > 59:
        raise Status(400, "A time is HH:MM")
    return h.millis(h.at(max(0, day_offset), hours * 60 + minutes))


def rules(s, user, request, turn):
    message = request["message"]
    job_id = request.get("jobId") if isinstance(request.get("jobId"), str) else None
    q = w.fold(message)
    if user["dispatcher"]:
        if w.any_of(q, "optimize", "optimise", "reoptimize", "replan", "rebalance"):
            return call(s, user, "optimize", {}, turn)
        if w.any_of(q, *_OUT):
            # Asking whether somebody is out is not saying so.
            who = None if "?" in message else absent(s, q)
            if who is not None:
                day = 1 if w.has(q, "tomorrow") else _weekday(q)
                return call(s, user, "mark_absent", {"technician": who.id, "day_offset": day, "days": 1,
                                                     "reason": "Sick" if w.has(q, "sick") else "Out"}, turn)
            return "Who is out? Name the technician, for example \"Dana is out tomorrow\"."
        if w.any_of(q, "unassigned", "uncovered", "open"):
            listed = list_jobs(s, 0, catalog.UNASSIGNED)
            return "Every job today is covered." if listed == "No jobs." else "Unassigned today:\n" + listed
        if w.any_of(q, "cover", "substitute", "replace", "instead"):
            job = mentioned_job(s, message)
            if job is not None:
                return "Qualified for " + job.title + ":\n" + substitutes(s, job.id)
        who = mentioned(s, q)
        if who is not None:
            return schedule(s, who, 1 if w.has(q, "tomorrow") else 0)
    if (job_id is not None and len(job_id) > 0) or w.any_of(q, "how", "why", "fault", "error", "code", "noise",
                                                            "leak", "reset", "replace", "pressure", "test"):
        hits = manuals.search(s, message + " " + about_job(s, user, job_id), asset_of(s, user, job_id), 2)
        if hits:
            best = hits[0]
            return "From \"" + best.chunk.title + "\":\n" + best.chunk.body \
                + ("\n\nSee also \"" + hits[1].chunk.title + "\"." if len(hits) > 1 else "")
    if user["dispatcher"]:
        return ("I can re-plan for you. Try:\n- \"Dana is out tomorrow\"\n- \"Optimize the "
                "schedule\"\n- \"What is unassigned?\"\n- \"Who can cover <job>?\"\n"
                "With a Claude key configured I understand anything you'd say to a colleague.")
    return ("Ask me about the equipment in front of you: a fault code, a symptom, a test "
            "procedure. I'll answer from the manuals.")


def about_job(s, user, job_id):
    job = None if not job_id else s.get(Job, job_id)
    if job is None or not _may_see(s, user, job):
        return ""
    return job.title + " " + ("" if job.description is None else job.description)


def asset_of(s, user, job_id):
    job = None if not job_id else s.get(Job, job_id)
    site = None if job is None or not _may_see(s, user, job) else s.get(Site, job.site_id)
    return None if site is None else site.asset_type


_OUT = ("out", "off", "sick", "absent", "away")
# What else a sentence about an absence may say. One with any other word in it can
# mean something else -- "Dana can't be out", "cancel Dana's day off", "Dana was
# out", "off until friday" -- and changes no plan.
_BEFORE_OUT = ("who", "s", "is", "are", "has", "will", "be", "called", "calls", "in")
_PLAIN = ("today", "tomorrow", "on", "and", "for", "cover", "covers", "have", "mark", "please")
_ASKING = ("is", "are", "will", "has", "who")
# What follows the name of one person, and not a list of them.
_ONE = ("s", "is", "has", "calls")
_DAY_NAMES = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]


def mentioned(s, folded):
    """The technician a sentence names, or None: the first of them. When
    several can be meant, the question goes back."""
    ws = w.words(folded)
    found = _mentions(s, ws)
    return _only(found[0][2], ws[found[0][0]]) if found else None


def absent(s, folded):
    """The technician a sentence says is out, or None when it names nobody,
    asks whether somebody is, or says anything but that in plain words. Of
    several people that is the one the absence is said of, as in "Priya covers
    for Dana, who is out". Unless that is clear the question goes back: the
    plan changes by the answer."""
    ws = w.words(folded)
    found = _mentions(s, ws)
    if not found or not _is_plain(ws, found) or found[0][0] > 0 and ws[0] in _ASKING:
        return None
    people = []
    out = []
    for i, (start, end, who) in enumerate(found):
        people.extend(t for t in who if t not in people)
        if _is_out(ws, end):
            out.append((start, who))
            if i > 0 and (found[i - 1][1] == start - 1 and ws[start - 1] == "and"
                          or found[i - 1][1] == start and ws[end] not in _ONE):
                # "Dana and Priya are out" is said of both, and "Dana, Priya
                # are out". "Dana, Priya is out" tells Dana.
                out.append((start, who))
    return _only(out[0][1], ws[out[0][0]]) if len(out) == 1 else _only(people, "Who is out")


def _is_plain(ws, names):
    """Whether a sentence has only names in it and words an absence is said
    with, and one day at most."""
    named = set()
    for start, end, _who in names:
        named.update(range(start, end))
    rest = [word for i, word in enumerate(ws) if i not in named]
    days = [word for word in rest if word in _DAY_NAMES or word in ("today", "tomorrow")]
    return len(days) <= 1 and all(word in days or word in _OUT or word in _BEFORE_OUT or word in _PLAIN
                                  for word in rest)


def _is_out(ws, at):
    while at < len(ws) and ws[at] in _BEFORE_OUT:
        at += 1
    return at < len(ws) and ws[at] in _OUT


def _mentions(s, ws):
    """Whom the words can mean, as (start, end, technicians)."""
    active = planner.active_technicians(s)
    found = []
    at = 0
    while at < len(ws):
        one = _mention(ws, at, active)
        if one is not None:
            found.append(one)
        at = at + 1 if one is None else one[1]
    return found


def _mention(ws, at, active):
    """By an id, else by the longest whole name, else by the first name alone."""
    who = []
    length = 0
    for t in active:
        if _is_id(t, ws[at]):
            return at, at + 1, [t]
        name = w.words(w.fold(t.name))
        if not name or name[0] != ws[at]:
            continue
        whole = len(name) if ws[at:at + len(name)] == name else 0
        if whole > length:
            who = []
            length = whole
        if whole == length:
            who.append(t)
    if not who:
        return None
    # "Wanda Lee (t12)", as the question that went back has it.
    end = at + max(1, length)
    for t in who:
        if end < len(ws) and _is_id(t, ws[end]):
            return at, end + 1, [t]
    return at, end, who


def _is_id(t, word):
    return w.fold(t.id).strip() == word


def mentioned_job(s, message):
    folded = w.fold(message)
    h = planner.horizon()
    in_span = planner.jobs_in_span(s, h.origin(), h.end())
    for job in in_span:
        if w.has(folded, w.fold(job.id).strip()):
            return job
    for job in in_span:
        hit = 0
        for word in w.words(w.fold(job.title)):
            if len(word) > 3 and w.has(folded, word):
                hit += 1
        if hit >= 2:
            return job
    return None


def _weekday(folded):
    h = planner.horizon()
    for d in range(7):
        if w.has(folded, _DAY_NAMES[h.weekday(d) - 1]):
            return d
    return 0

