"""Moving a job along: leave for it, arrive at it, finish it. The position goes
with every step, because the server notes a check-in made far from the site
and the signed record carries where it was signed."""
from java.com.codename1.appkit import Net
from java.com.codenameone.examples.fieldline.api import StatusDto

from fieldline import telemetry
from fieldline.field import tracker
from fieldline.map import locator
from fieldline.net import api
from fieldline.ui import lang, ui


def advance(source, job, done):
    """The next step for ``job`` from where it stands. A job already on site
    opens instead, since finishing it needs the checklist and sign-off."""
    status = job.status()
    if status == "ON_SITE":
        from fieldline.field import jobform
        jobform.show(source, job.id())
        return
    set_(job.id(), "ON_SITE" if status == "EN_ROUTE" else "EN_ROUTE", lambda updated: done())


def set_(jobId, status, updated):
    """Moves ``jobId`` to ``status`` and calls ``updated(job)`` with what the
    server answers."""
    from fieldline.field import jobform
    here = locator.here()
    lat = 0.0 if here is None else here.getLatitude()
    lng = 0.0 if here is None else here.getLongitude()
    jobform.touched()

    def answered(job):
        telemetry.jobStatus(status)
        if status == "ON_SITE":
            ui.say(lang.tr("Checked in at {0}", job.siteName()))
        elif status == "COMPLETED":
            ui.say("Job completed")
        tracker.start(status != "COMPLETED")
        updated(job)

    api.field().setStatus(jobId, StatusDto(status, lat, lng), Net.to(answered, ui.fail))
