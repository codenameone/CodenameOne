"""The back office's lists and what each row opens: jobs, planner runs, the
crew, the company's rules and the accounts. Each list is given a ``host``
(see console) that shows what was picked: beside the list on a wide window,
as a screen of its own on a phone."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CheckBox, Container, FontImage, TextArea, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codenameone.examples.fieldline.api import AccountChangeDto, CrewMemberDto, PolicyDto
from java.java.lang import System
from java.java.text import SimpleDateFormat
from java.java.util import ArrayList, Date

from fieldline.net import api, session
from fieldline.ui import lang, layouts, ui

# The skills a technician can be given, as the server's catalog has them.
_SKILLS = ["ELECTRICAL", "HVAC", "PLUMBING", "FIRE", "ELEVATOR", "GAS", "SOLAR", "CONTROLS"]
_ALL = "all"
_WAITING = "waiting"
_URGENT = "urgent"
_DONE = "done"

CERTIFICATIONS = ["GAS_SAFE", "HIGH_VOLTAGE", "WORK_AT_HEIGHT", "CONFINED_SPACE", "REFRIGERANT", "FIRE_INSPECTOR"]
TERRITORIES = ["CENTRAL", "NORTH", "EAST", "SOUTH", "WEST"]
_CERT_NAMES = {"GAS_SAFE": "Gas safe", "HIGH_VOLTAGE": "High voltage", "WORK_AT_HEIGHT": "Work at height",
               "CONFINED_SPACE": "Confined space", "REFRIGERANT": "Refrigerant handling",
               "FIRE_INSPECTOR": "Fire inspector"}
_ZONE_NAMES = {"CENTRAL": "Central", "NORTH": "North", "EAST": "East", "SOUTH": "South", "WEST": "West"}


def _javaList(items):
    out = ArrayList()
    for item in items:
        out.add(item)
    return out


# ---- Jobs -------------------------------------------------------------------

def jobs(host):
    """Every job on the board, filtered."""
    from fieldline.dispatch import boardform
    lst = ui.list_("jobs")
    state = {"filter": _ALL, "all": []}

    def chosen(v):
        state["filter"] = v
        _fillJobs(host, lst, state["all"], v)

    filters = ui.choice("jobFilter", ["All", "Unassigned", "Urgent", "Done"], [_ALL, _WAITING, _URGENT, _DONE],
                        _ALL, chosen)
    boardform.segments(filters)

    def got(b):
        state["all"] = list(b.jobs())
        _fillJobs(host, lst, state["all"], state["filter"])

    api.dispatch().board(0, 0, Net.to(got, ui.fail))
    return listed(filters, lst)


def _matches(j, flt):
    waiting = not j.techId()
    done = j.status() == "COMPLETED"
    if flt == _WAITING:
        return waiting and not done
    if flt == _URGENT:
        return j.priority() >= 4 and not done
    if flt == _DONE:
        return done
    return True


def _fillJobs(host, lst, every, flt):
    lst.removeAll()
    shown = 0
    for j in every:
        if not _matches(j, flt):
            continue
        shown += 1
        waiting = not j.techId()
        if waiting:
            who = lang.tr(j.unassignedReason()) if j.unassignedReason() else lang.tr("Unassigned")
        else:
            who = j.techName()
        row = ui.row(FontImage.MATERIAL_ERROR_OUTLINE if waiting else FontImage.MATERIAL_HANDYMAN, j.title(),
                     j.siteName() + ui.DOT + who, ui.badge(ui.status(j.status()), ui.statusBadge(j.status())))

        def opened(e, j=j, row=row):
            host.picked(row)
            host.detail(j.title(), "Job", _job(j))

        lst.add(ui.tap(row, "job-" + j.id(), opened))
    if shown == 0:
        lst.add(ui.empty(FontImage.MATERIAL_INBOX, "Nothing here", "No job on the board matches."))
    layouts.dress(lst)
    ui.relayout(lst)


def _job(j):
    p = ui.page()
    chips = Container(FlowLayout())
    chips.add(ui.badge(ui.status(j.status()), ui.statusBadge(j.status())))
    chips.add(ui.badge(lang.tr("Priority {0}", str(j.priority())), "FlBadgeUrgent" if j.priority() >= 4 else "FlBadge"))
    for skill in j.skills():
        chips.add(ui.badge(skill, "FlBadgeKind"))
    p.add(chips)
    if j.description():
        p.add(ui.text(j.description(), "FlCardText"))
    ui.section(p, "Where")
    p.add(ui.fact("Site", j.siteName()))
    p.add(ui.fact("Address", j.address()))
    p.add(ui.fact("Customer", j.customer()))
    p.add(ui.fact("Contact", j.contactPhone()))
    ui.section(p, "When")
    p.add(ui.fact("Customer window", ui.when(j.windowStart()) + " - " + ui.clock(j.windowEnd())))
    if j.plannedStart() > 0:
        p.add(ui.fact("Planned", ui.when(j.plannedStart()) + " - " + ui.clock(j.plannedEnd())))
        p.add(ui.fact("Technician", j.techName()))
        p.add(ui.fact("Drive before", ui.duration(j.travelBefore())))
    p.add(ui.fact("Duration", ui.duration(j.durationMinutes())))
    if j.dueAt() > 0:
        if j.plannedEnd() > j.dueAt():
            p.add(ui.fact("Due by the SLA", ui.when(j.dueAt()), "FlFactBad"))
        else:
            p.add(ui.fact("Due by the SLA", ui.when(j.dueAt())))
    ui.section(p, "Constraints")
    p.add(ui.fact("Territory", lang.tr(zoneLabel(j.territory()))))
    if j.certifications() is not None and not j.certifications().isEmpty():
        p.add(ui.fact("Certificate needed", ", ".join(lang.tr(certLabel(c)) for c in j.certifications())))
    if j.afterJobId():
        p.add(ui.fact("Only after job", j.afterJobId()))
    if j.excludedTechs() is not None and not j.excludedTechs().isEmpty():
        p.add(ui.fact("Customer declined", str(j.excludedTechs().size()) + " " + lang.tr("technician(s)")))
    if j.unassignedReason():
        p.add(ui.banner(FontImage.MATERIAL_ERROR_OUTLINE, lang.tr("Why it has no technician"),
                        lang.tr(j.unassignedReason()), "WlBannerIconBad"))
    if j.assetType():
        ui.section(p, "Equipment")
        p.add(ui.fact("Asset", j.assetType()))
        p.add(ui.fact("Model", j.assetModel()))
    return p


# ---- Planner runs -----------------------------------------------------------

def runs(host):
    """Every optimization and re-plan, newest first."""
    from fieldline.dispatch import runform, runview
    lst = ui.list_("runs")

    def got(every):
        lst.removeAll()
        if every.isEmpty():
            lst.add(ui.empty(FontImage.MATERIAL_HISTORY, "No runs yet", "Every optimization and re-plan is kept here."))
        for r in every:
            row = ui.row(FontImage.MATERIAL_AUTO_FIX_HIGH, runview.kind(r.kind()), ui.when(r.at()) + ui.DOT + r.summary(),
                         None)

            def opened(e, r=r, row=row):
                host.picked(row)
                host.detail(runview.kind(r.kind()), "Run", runform.page(r))

            lst.add(ui.tap(row, "run-" + r.id(), opened))
        layouts.dress(lst)
        ui.relayout(lst)

    api.dispatch().runs(Net.to(got, ui.fail))
    return lst


# ---- Crew (admin) -----------------------------------------------------------

def crew(host):
    """The crew and what the planner may ask of each of them."""
    lst = ui.list_("crew")

    def got(every):
        lst.removeAll()
        for c in every:
            row = ui.row(FontImage.MATERIAL_ENGINEERING, c.name(), ", ".join(c.skills()) + ui.DOT + c.homeLabel(),
                         None if c.active() else ui.badge(lang.tr("Inactive"), "FlBadgeWarn"))

            def opened(e, c=c, row=row):
                host.picked(row)
                host.detail(c.name(), "CrewMember", _member(host, c))

            lst.add(ui.tap(row, "tech-" + c.id(), opened))
        layouts.dress(lst)
        ui.relayout(lst)

    api.admin().technicians(Net.to(got, ui.fail))
    return lst


def _toggle(words, name, selected):
    box = CheckBox.createToggle(words)
    box.setUIID("FlSkillToggle")
    box.setName(name)
    box.setSelected(selected)
    return box


def _member(host, c):
    p = ui.page()
    p.add(ui.person(c.name(), "" if c.username() is None else c.username(), None))
    p.add(ui.fact("Starts from", c.homeLabel()))
    ui.section(p, "Skills")
    skills = []
    boxes = Container(FlowLayout())
    for s in _SKILLS:
        box = _toggle(s, "skill-" + s, c.skills().contains(s))
        skills.append(box)
        boxes.add(box)
    p.add(boxes)
    ui.section(p, "Certificates")
    p.add(ui.text("A job on gas, high voltage, a roof or a fire system goes only to "
                  "someone whose certificate is valid on the day. Leave the date empty for one "
                  "that does not lapse.", "WlMuted"))
    certs = []
    expiries = []
    for code in CERTIFICATIONS:
        had = held(c.certifications(), code)
        box = _toggle(lang.tr(certLabel(code)), "cert-" + code, had is not None)
        until = TextField("" if had is None else had, "", 10, TextArea.ANY)
        until.setHint(lang.tr("Valid until, 2027-03-31"))
        until.setName("certUntil-" + code)
        until.setUIID("WlField")
        line = Container(BorderLayout())
        line.add(BorderLayout.WEST, box)
        line.add(BorderLayout.CENTER, until)
        if had and _lapsesSoon(had):
            line.add(BorderLayout.SOUTH, ui.label(lang.tr("Lapses on {0}", had), "FlBadgeUrgent"))
        certs.append(box)
        expiries.append(until)
        p.add(line)
    # One column for the names: each date field otherwise starts where its own
    # chip ends, and the six fields form a ragged edge.
    nameW = max(box.getPreferredW() for box in certs)
    for box in certs:
        box.setPreferredW(nameW)
    ui.section(p, "Territories")
    p.add(ui.text("Where they are sent first. Outside them costs the plan extra, or is "
                  "refused when the rules say territories are strict; none means anywhere.", "WlMuted"))
    zones = []
    zoneBoxes = Container(FlowLayout())
    for zone in TERRITORIES:
        box = _toggle(lang.tr(zoneLabel(zone)), "zone-" + zone,
                      c.territories() is not None and c.territories().contains(zone))
        zones.append(box)
        zoneBoxes.add(box)
    p.add(zoneBoxes)
    ui.section(p, "A day")
    jobsADay = ui.field(p, "Most jobs in a day", "maxJobs", "", TextArea.NUMERIC)
    jobsADay.setText(str(c.maxJobsPerDay()))
    longest = ui.field(p, "Longest day, hours (8.5 or 8:30)", "maxDay", "", TextArea.ANY)
    longest.setText(hours(c.maxMinutesPerDay()))
    drive = ui.field(p, "Most driving in a day, minutes", "maxDrive", "", TextArea.NUMERIC)
    drive.setText(str(c.maxDriveMinutes()))
    ui.section(p, "A week")
    regular = ui.field(p, "Regular hours a week", "regularHours", "", TextArea.ANY)
    regular.setText(hours(c.regularMinutesPerWeek()))
    most = ui.field(p, "Most hours a week, overtime included", "maxHours", "", TextArea.ANY)
    most.setText(hours(c.maxMinutesPerWeek()))
    ui.section(p, "Pay")
    state = {"rate": "" if c.rateId() is None else c.rateId(), "active": c.active()}
    rates = Container(BoxLayout.y())
    p.add(rates)

    def gotRates(every):
        labels = [lang.tr("None")] + [r.name() for r in every]
        ids = [""] + [r.id() for r in every]

        def picked(v):
            state["rate"] = v

        rates.add(ui.choice("rate", labels, ids, state["rate"], picked, 2))
        layouts.dress(rates)
        if rates.getComponentForm() is not None:
            ui.relayout(rates)

    api.admin().rates(Net.to(gotRates, ui.fail))

    def flipped(on):
        state["active"] = on

    p.add(ui.row(FontImage.MATERIAL_EVENT_AVAILABLE, lang.tr("Takes work"), lang.tr("Off, the planner gives them nothing"),
                 ui.toggle("active", c.active(), flipped)))
    p.add(ui.text("Saving re-plans the open work around the new limits.", "WlMuted"))

    def save(e):
        chosen = [box.getText() for box in skills if box.isSelected()]
        heldCerts = []
        for code, box, until in zip(CERTIFICATIONS, certs, expiries):
            if box.isSelected():
                date = "" if until.getText() is None else until.getText().strip()
                heldCerts.append(code if not date else code + "=" + date)
        chosenZones = [zone for zone, box in zip(TERRITORIES, zones) if box.isSelected()]
        changed = CrewMemberDto(c.id(), c.name(), c.initials(), c.color(), c.username(), _javaList(chosen),
                                c.homeLabel(), _number(drive), minutes(regular, c.regularMinutesPerWeek()),
                                minutes(most, c.maxMinutesPerWeek()), state["active"], _javaList(heldCerts),
                                _javaList(chosenZones), _number(jobsADay), minutes(longest, c.maxMinutesPerDay()),
                                state["rate"])

        def saved(member):
            ui.say(lang.tr("{0} saved", member.name()))
            host.reload()

        api.admin().changeTechnician(changed, Net.to(saved, ui.fail))

    p.add(ui.primary("Save", "saveTech", save))
    return p


# ---- Rules (admin) ----------------------------------------------------------

def rules():
    """The company's planning rules: the break, the SLA it promises, whether
    territories bind, and how the optimizer trades one cost against
    another."""
    p = ui.page()
    p.setName("rules")

    def got(policy):
        p.removeAll()
        _fillRules(p, policy)
        layouts.dress(p)
        if p.getComponentForm() is not None:
            ui.relayout(p)

    api.admin().policy(Net.to(got, ui.fail))
    return p


def _fillRules(page, p):
    ui.section(page, "Break")
    page.add(ui.text("Everyone gets an unpaid break. The planner fits it between jobs, "
                     "inside the window below, counted from the start of the shift.", "WlMuted"))
    brk = _valued(page, "Break, minutes", "breakMinutes", TextArea.NUMERIC, str(p.breakMinutes()))
    source = _valued(page, "Not before, hours into the shift", "breakAfter", TextArea.ANY, hours(p.breakAfterMinutes()))
    by = _valued(page, "Taken by, hours into the shift", "breakBefore", TextArea.ANY, hours(p.breakBeforeMinutes()))
    ui.section(page, "Rush hours")
    page.add(ui.text("Traffic in these hours makes every drive that sets off inside them take "
                     "longer, so the planner books fewer jobs across town at the start and end of "
                     "the day.", "WlMuted"))
    amFrom = _valued(page, "Morning rush from, 7:00", "rushAmFrom", TextArea.ANY, dayTime(p.rushAmFrom()))
    amTo = _valued(page, "Morning rush until", "rushAmTo", TextArea.ANY, dayTime(p.rushAmTo()))
    pmFrom = _valued(page, "Evening rush from", "rushPmFrom", TextArea.ANY, dayTime(p.rushPmFrom()))
    pmTo = _valued(page, "Evening rush until", "rushPmTo", TextArea.ANY, dayTime(p.rushPmTo()))
    extra = _valued(page, "Extra driving time in rush hour, percent", "rushExtra", TextArea.NUMERIC,
                    str(p.rushExtraPct()))
    ui.section(page, "Time tracking")
    page.add(ui.text("Technicians clock in and out on their Today screen, and setting off "
                     "or arriving records the drive and the time on site. Times round to the "
                     "nearest step, and a shift nobody clocked out of closes itself.", "WlMuted"))
    rounding = _valued(page, "Round clocked time to, minutes", "rounding", TextArea.NUMERIC,
                       str(p.timeRoundingMinutes()))
    autoOut = _valued(page, "Close a forgotten shift after, hours", "autoClockOut", TextArea.NUMERIC,
                      str(p.autoClockOutHours()))
    ui.section(page, "Service levels")
    page.add(ui.text("When a job is due from the moment it is booked. A job planned past "
                     "it still goes ahead, and the board counts it late.", "WlMuted"))
    urgent = _valued(page, "Urgent work, hours", "urgentSla", TextArea.NUMERIC, str(p.urgentSlaHours()))
    routine = _valued(page, "Routine work, hours", "routineSla", TextArea.NUMERIC, str(p.routineSlaHours()))
    ui.section(page, "Territories")
    state = {"strict": p.strictTerritories()}

    def flipped(on):
        state["strict"] = on

    page.add(ui.row(FontImage.MATERIAL_MAP, lang.tr("Strict territories"),
                    lang.tr("On, nobody is sent outside their own; off, it only costs extra"),
                    ui.toggle("strictTerritories", p.strictTerritories(), flipped)))
    ui.section(page, "What the planner weighs")
    page.add(ui.text("Each figure is what one unit costs the plan, against a minute of "
                     "driving. Raise one and the optimizer gives up more of the others to avoid it.", "WlMuted"))
    travel = _weight(page, "A minute of driving", "wTravel", p.travelWeight())
    overtime = _weight(page, "A minute of overtime", "wOvertime", p.overtimeWeight())
    late = _weight(page, "A minute past the SLA, per priority point", "wLate", p.latenessWeight())
    territory = _weight(page, "A job outside someone's territory", "wTerritory", p.territoryWeight())
    continuity = _weight(page, "Moving a job someone already had", "wContinuity", p.continuityWeight())
    balance = _weight(page, "An uneven day across the crew", "wBalance", p.balanceWeight())
    page.add(ui.text("Saving re-plans the open work under the new rules.", "WlMuted"))

    def save(e):
        changed = PolicyDto(_number(brk), minutes(source, p.breakAfterMinutes()), minutes(by, p.breakBeforeMinutes()),
                            state["strict"], _number(travel), _number(overtime), _number(late), _number(continuity),
                            _number(balance), _number(territory), _number(urgent), _number(routine),
                            minutes(amFrom, -1), minutes(amTo, -1), minutes(pmFrom, -1), minutes(pmTo, -1),
                            _number(extra), _number(rounding), _number(autoOut))

        def saved(policy):
            ui.say(lang.tr("Rules saved; the plan was repaired"))
            page.removeAll()
            _fillRules(page, policy)
            layouts.dress(page)
            ui.relayout(page)

        api.admin().changePolicy(changed, Net.to(saved, ui.fail))

    page.add(ui.primary("Save", "saveRules", save))


def _valued(page, caption, name, constraint, value):
    field = ui.field(page, caption, name, "", constraint)
    field.setText(value)
    return field


def _weight(page, caption, name, value):
    return _valued(page, caption, name, TextArea.NUMERIC, str(value))


# ---- Accounts (admin) -------------------------------------------------------

def accounts(host):
    """Everyone who can sign in, and what each may do."""
    lst = ui.list_("accounts")

    def got(users):
        lst.removeAll()
        for u in users:
            row = ui.row(FontImage.MATERIAL_PERSON, u.displayName(), u.username() + ui.DOT + _roles(u),
                         ui.badge(lang.tr("Suspended"), "FlBadgeUrgent") if u.suspended() else None)

            def opened(e, u=u, row=row):
                host.picked(row)
                host.detail(u.displayName(), "Account", _account(host, u))

            lst.add(ui.tap(row, "account-" + u.username(), opened))
        layouts.dress(lst)
        ui.relayout(lst)

    api.admin().accounts(Net.to(got, ui.fail))
    return lst


def _account(host, u):
    p = ui.page()
    p.add(ui.person(u.displayName(), u.username(), None))
    r = [u.technician(), u.dispatcher(), u.admin(), u.suspended()]
    me = session.user()
    own = me is not None and me.username() == u.username()

    def flip(i):
        def flipped(on):
            r[i] = on
        return flipped

    ui.section(p, "Roles")
    p.add(ui.row(FontImage.MATERIAL_ENGINEERING, lang.tr("Technician"), lang.tr("Has a day of jobs and is planned for"),
                 ui.toggle("role-technician", r[0], flip(0))))
    p.add(ui.row(FontImage.MATERIAL_VIEW_TIMELINE, lang.tr("Dispatcher"), lang.tr("Runs the board and the planner"),
                 ui.toggle("role-dispatcher", r[1], flip(1))))
    p.add(ui.row(FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, lang.tr("Admin"), lang.tr("Manages accounts and the crew"),
                 ui.toggle("role-admin", r[2], flip(2))))
    ui.section(p, "Access")
    p.add(ui.row(FontImage.MATERIAL_BLOCK, lang.tr("Suspended"), lang.tr("Signed out everywhere and cannot sign in"),
                 ui.toggle("suspended", r[3], flip(3))))
    if own:
        p.add(ui.text("This is your own account: you cannot take away your own admin "
                      "role or suspend yourself.", "WlMuted"))

    def saved(account):
        ui.say(lang.tr("{0} saved", account.displayName()))
        host.reload()

    p.add(ui.primary("Save", "saveAccount", lambda e: api.admin().changeAccount(
        AccountChangeDto(u.username(), r[0], r[1], r[2], r[3]), Net.to(saved, ui.fail))))
    return p


# ---- Helpers ----------------------------------------------------------------

def listed(filters, lst):
    """A list with what filters it above it."""
    content = Container(BorderLayout())
    if filters is not None:
        top = Container(BoxLayout.y())
        top.setUIID("FlFiltersBar")
        top.add(filters)
        content.add(BorderLayout.NORTH, top)
    content.add(BorderLayout.CENTER, lst)
    return content


def _roles(u):
    out = []
    if u.admin():
        out.append(lang.tr("Admin"))
    if u.dispatcher():
        out.append(lang.tr("Dispatcher"))
    if u.technician():
        out.append(lang.tr("Technician"))
    return ", ".join(out)


def certLabel(code):
    return _CERT_NAMES.get(code, code)


def zoneLabel(code):
    return _ZONE_NAMES.get(code, code)


def held(certs, code):
    """The expiry recorded for ``code`` ("" for one that does not lapse), or
    None when it is not held."""
    if certs is not None:
        for c in certs:
            if c == code:
                return ""
            if c.startswith(code + "="):
                return c[len(code) + 1:]
    return None


def _lapsesSoon(date):
    # Whether a year-month-day date is within the next two weeks. Compared as
    # text, which orders correctly for that format.
    soon = SimpleDateFormat("yyyy-MM-dd").format(Date(System.currentTimeMillis() + 14 * 86400000))
    return len(date) == 10 and date <= soon


def dayTime(minute):
    """A minute of the day as a clock time: 7:00, 16:30."""
    m = minute % 60
    return str(minute // 60) + ":" + ("0" if m < 10 else "") + str(m)


def hours(mins):
    """Minutes as hours, with the minutes only when there are some: 40,
    8:30."""
    m = mins % 60
    return str(mins // 60) + ("" if m == 0 else ":" + ("0" if m < 10 else "") + str(m))


def minutes(field, previous):
    """Hours written as 8, 8.5 or 8:30, in minutes. Text that is none of
    those keeps ``previous`` only when the field was left as it was shown;
    anything else is 0, which the server refuses with its reason."""
    text = "" if field.getText() is None else field.getText().strip()
    if text == hours(previous):
        return previous
    colon = text.find(":")
    dot = text.find(".")
    if colon > 0:
        h = _digits(text[:colon])
        m = _digits(text[colon + 1:])
        return 0 if h < 0 or m < 0 or m > 59 else h * 60 + m
    if dot > 0:
        h = _digits(text[:dot])
        frac = text[dot + 1:]
        f = _digits(frac)
        if h < 0 or f < 0 or len(frac) > 2:
            return 0
        scale = 10 if len(frac) == 1 else 100
        return h * 60 + (f * 60 + scale // 2) // scale
    h = _digits(text)
    return 0 if h < 0 else h * 60


def _digits(text):
    if not text or len(text) > 5 or not all("0" <= ch <= "9" for ch in text):
        return -1
    return int(text)


def _number(field):
    # The whole number in ``field``, or 0 for anything else, which the
    # server then refuses with its reason.
    text = "" if field.getText() is None else field.getText().strip()
    if not text or len(text) > 6 or not all("0" <= ch <= "9" for ch in text):
        return 0
    return int(text)
