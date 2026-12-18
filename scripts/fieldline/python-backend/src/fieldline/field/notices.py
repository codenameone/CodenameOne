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
"""``Notices``: tells each technician whose day a schedule run changed,
unless they turned schedule notices off. Sent after the run committed."""
import sys

from java.com.codename1.backend.push import PushNotification, PushTarget
from java.java.util import ArrayList
from sqlalchemy import select

from fieldline.domain import Preference, Technician
from fieldline.push import push_devices
from fieldline.push.sender import sender


def _count(touched, tech_id):
    if not tech_id:
        return
    touched[tech_id] = touched.get(tech_id, 0) + 1


def targets(s, touched):
    out = {}
    for tech_id in touched:
        tech = s.get(Technician, tech_id)
        if tech is None or len(tech.username) == 0:
            continue
        pref = s.get(Preference, tech.username)
        if pref is not None and not pref.notify_schedule_changes:
            continue
        to = push_devices.targets_of(s, tech.username)
        if to:
            out[tech_id] = to
    return out


def schedule_changed(s, run):
    changes = run.get("changes")
    if not changes:
        return
    touched = {}
    for c in changes:
        # ChangeDto names technicians by name; the run's rows by id.
        _count(touched, c.get("fromTechId", c.get("fromTech")))
        _count(touched, c.get("toTechId", c.get("toTech")))
    try:
        by_name = {}
        for t in s.scalars(select(Technician)).all():
            by_name[t.name] = t.id
        ids_touched = {}
        for key, n in touched.items():
            tid = key if s.get(Technician, key) is not None else by_name.get(key)
            if tid:
                ids_touched[tid] = ids_touched.get(tid, 0) + n
        for tech_id, to in targets(s, ids_touched).items():
            n = ids_touched[tech_id]
            devices = ArrayList()
            for provider, token in to:
                devices.add(PushTarget.of(provider, token))
            message = PushNotification.builder().title("Your schedule changed") \
                .body("One of your jobs moved. Tap to see your day." if n == 1
                      else "%d of your jobs moved. Tap to see your day." % n) \
                .collapseKey("schedule").deepLink("fieldline://today").data("run", run["id"]).build()
            sender().send(devices, message, None)
    except RuntimeError as failed:
        print("Could not send schedule notices: %s" % failed, file=sys.stderr)
