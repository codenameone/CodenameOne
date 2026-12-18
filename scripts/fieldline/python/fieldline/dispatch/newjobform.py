"""A call comes in: what, where, how urgent. The planner places it the moment
it is saved -- with the technician who has the skill and the least disruption
to the rest of the day -- and the screen says who got it."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.spinner import Picker
from java.com.codenameone.examples.fieldline.api import NewJobDto
from java.java.lang import System
from java.java.util import ArrayList, Calendar, Date

from fieldline.net import api
from fieldline.ui import lang, ui

_KINDS = ["REPAIR", "INSPECTION", "MAINTENANCE", "INSTALL"]
_KIND_NAMES = ["Repair", "Inspection", "Maintenance", "Install"]
_SKILLS = ["HVAC", "ELECTRICAL", "PLUMBING", "FIRE", "ELEVATOR", "GAS", "SOLAR", "CONTROLS"]
_DAY = 24 * 3600000


def show(previous, created):
    api.dispatch().sites(Net.to(lambda sites: _build(previous, created, sites), ui.fail))


def _build(previous, created, sites):
    f = ui.form("New job", "NewJob")
    ui.back(f, previous)
    p = ui.page()
    title = ui.field(p, "What is wrong", "jobTitle", "Rooftop unit not cooling")
    p.add(ui.label("Site", "WlLabel"))
    site = Picker()
    site.setName("jobSite")
    site.setUIID("FlTimePicker")
    names = [s.name() for s in sites]
    site.setStrings(names)
    if names:
        site.setSelectedString(names[0])
    p.add(site)
    chosen = {"kind": _KINDS[0], "skill": _SKILLS[0], "priority": "3", "minutes": "90", "due": "0"}

    def keep(key):
        def picked(v):
            chosen[key] = v
        return picked

    p.add(ui.label("Kind", "WlLabel"))
    p.add(ui.choice("jobKind", _KIND_NAMES, _KINDS, chosen["kind"], keep("kind"), 2))
    p.add(ui.label("Skill needed", "WlLabel"))
    p.add(ui.choice("jobSkill", ["HVAC", "Electrical", "Plumbing", "Fire", "Elevator", "Gas", "Solar", "Controls"],
                    _SKILLS, chosen["skill"], keep("skill"), 4))
    p.add(ui.label("Priority", "WlLabel"))
    p.add(ui.choice("jobPriority", ["Low", "Normal", "High", "Emergency"], ["2", "3", "4", "5"],
                    chosen["priority"], keep("priority")))
    p.add(ui.label("Expected time on site", "WlLabel"))
    p.add(ui.choice("jobDuration", ["45 min", "1 h 30", "3 h", "4 h"], ["45", "90", "180", "240"],
                    chosen["minutes"], keep("minutes")))
    p.add(ui.label("Due", "WlLabel"))
    p.add(ui.choice("jobDue", ["By the SLA", "Today", "Within 3 days"], ["0", "today", "3d"], chosen["due"],
                    keep("due")))
    p.add(ui.text("Gas, high-voltage, roof and fire work goes only to someone holding a "
                  "valid certificate; the site's equipment decides which.", "WlMuted"))
    p.add(ui.label("Details", "WlLabel"))
    details = TextArea("", 3, 30)
    details.setUIID("WlField")
    details.setName("jobDetails")
    details.setHint(lang.tr("What the customer reported"))
    p.add(details)
    result = ui.text("", "WlError")
    result.setName("error")
    save = ui.primary("Create and place", "createJob", None)

    def placed(answer):
        if answer.techName():
            ui.say(lang.tr("Assigned to {0} at {1}", answer.techName(), ui.when(answer.plannedStart())))
        else:
            ui.say("Created. Nobody can take it yet; it waits on the board.")
        previous.showBack()
        created()

    def failed(status, message):
        save.setEnabled(True)
        result.setText(message)
        ui.refresh(f)

    def submit(e):
        if sites.isEmpty():
            return
        index = 0
        picked = site.getSelectedString()
        for i in range(sites.size()):
            if sites.get(i).name() == picked:
                index = i
        skills = ArrayList()
        skills.add(chosen["skill"])
        now = System.currentTimeMillis()
        minutes = int(chosen["minutes"])
        job = NewJobDto(title.getText().strip(), chosen["kind"], int(chosen["priority"]), sites.get(index).id(),
                        details.getText(), minutes, skills, now, now + 3 * _DAY,
                        _dueAt(chosen["due"], now, minutes), None, None, None)
        save.setEnabled(False)
        api.dispatch().createJob(job, Net.to(placed, failed))

    save.addActionListener(submit)
    p.add(result).add(save)
    f.add(BorderLayout.CENTER, p)
    f.show()


def _dueAt(choice, now, minutes):
    # When the dispatcher wants the job done: 0 leaves it to the SLA the
    # server applies.
    if choice == "today":
        c = Calendar.getInstance()
        c.setTime(Date(now))
        c.set(Calendar.HOUR_OF_DAY, 18)
        c.set(Calendar.MINUTE, 0)
        return max(now + minutes * 60000, c.getTime().getTime())
    if choice == "3d":
        return now + 3 * _DAY
    return 0
