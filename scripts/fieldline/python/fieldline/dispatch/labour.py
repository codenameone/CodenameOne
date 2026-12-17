"""What the company pays and what the crew clocked: the labour rate table and
the weekly timesheets costed at it. Admin only, like the rules.

``host`` is where a page of the back office shows what was picked from its
list (see backoffice): ``detail(title, name, content)``, ``picked(row)``,
``reload()`` and ``form()``.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, TextArea
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.fieldline.api import RateDto
from java.java.lang import System

from fieldline.net import api
from fieldline.ui import lang, layouts, ui

_WEEK = 7 * 24 * 3600000


# ---- Rates ------------------------------------------------------------------

def rates(host):
    """The labour rates, cheapest first, and a way to add one."""
    from fieldline.dispatch import backoffice
    lst = ui.list_("rates")
    api.admin().rates(Net.to(lambda all_: _fillRates(host, lst, all_), ui.fail))
    p = Container(BoxLayout.y())
    p.add(ui.secondary("Add a rate", "addRate", lambda e: host.detail(
        lang.tr("New rate"), "Rate", _rate(host, RateDto("", "", 4000, 150, 200, 6000, 0)))))
    return backoffice.listed(p, lst)


def _fillRates(host, lst, all_):
    lst.removeAll()
    for r in all_:
        row = ui.row(FontImage.MATERIAL_PAYMENTS, r.name(),
                     lang.tr("{0} an hour", money(r.hourlyCents())) + ui.DOT
                     + lang.tr("overtime {0}%", str(r.overtimePct())) + ui.DOT
                     + lang.tr("weekend {0}%", str(r.weekendPct())),
                     ui.badge(lang.count(r.members(), "1 person", "{0} people"), "FlBadge"))

        def opened(e, r=r, row=row):
            host.picked(row)
            host.detail(r.name(), "Rate", _rate(host, r))

        lst.add(ui.tap(row, "rate-" + r.id(), opened))
    layouts.dress(lst)
    lst.revalidate()


def _rate(host, r):
    p = ui.page()
    p.add(ui.text("What an hour costs, and the uplift on it. Overtime is any hour past a "
                  "technician's regular week; weekend hours are paid at the weekend rate instead. "
                  "The call-out fee is added for every urgent job finished.", "WlMuted"))
    name = ui.field(p, "Name", "rateName", "")
    name.setText(r.name())
    hourly = ui.field(p, "An hour, 42.00", "rateHourly", "", TextArea.ANY)
    hourly.setText(_plain(r.hourlyCents()))
    overtime = ui.field(p, "Overtime, percent of the hourly rate", "rateOvertime", "", TextArea.NUMERIC)
    overtime.setText(str(r.overtimePct()))
    weekend = ui.field(p, "Weekend, percent of the hourly rate", "rateWeekend", "", TextArea.NUMERIC)
    weekend.setText(str(r.weekendPct()))
    callout = ui.field(p, "Urgent call-out fee, 65.00", "rateCallout", "", TextArea.ANY)
    callout.setText(_plain(r.calloutCents()))
    p.add(ui.primary("Save", "saveRate", lambda e: _save(host, RateDto(
        r.id(), name.getText(), _cents(hourly), _number(overtime), _number(weekend), _cents(callout),
        r.members()))))
    if r.id():
        p.add(ui.danger("Remove", "removeRate", lambda e: _save(host, RateDto(r.id(), "", 0, 0, 0, 0, 0))))
    return p


def _save(host, rate):
    def saved(all_):
        ui.say(lang.tr("Rates saved"))
        host.reload()

    api.admin().saveRate(rate, Net.to(saved, ui.fail))


# ---- Timesheets -------------------------------------------------------------

def timesheets(host):
    """Everyone's clocked week against their rostered one, costed."""
    from fieldline.dispatch import backoffice, boardform
    lst = ui.list_("timesheets")
    top = Container(BoxLayout.y())

    def chosen(v):
        _load(host, top, lst, System.currentTimeMillis() - _WEEK if v == "last" else 0)

    weeks = ui.choice("week", [lang.tr("Last week"), lang.tr("This week")], ["last", "this"], "last", chosen)
    boardform.segments(weeks)
    head = Container(BoxLayout.y())
    head.add(weeks)
    head.add(top)
    _load(host, top, lst, System.currentTimeMillis() - _WEEK)
    return backoffice.listed(head, lst)


def _load(host, top, lst, week):
    def loaded(sheet):
        fill(host, top, lst, sheet)
        if lst.getComponentForm() is not None:
            lst.getComponentForm().revalidate()

    api.admin().timesheets(week, Net.to(loaded, ui.fail))


def fill(host, top, lst, sheet):
    top.removeAll()
    lst.removeAll()
    worked = planned = overtime = 0
    for r in sheet.rows():
        worked += r.shiftMinutes() - r.breakMinutes()
        planned += r.plannedMinutes()
        overtime += r.overtimeMinutes()
    stats = ui.stats(4)
    stats.stat(span(worked), lang.tr("Hours worked"), "stat-worked")
    stats.stat(span(planned), lang.tr("Hours rostered"), "stat-rostered")
    stats.stat(span(overtime), lang.tr("Overtime"), "stat-overtime")
    stats.stat(money(sheet.totalCostCents()), lang.tr("Labour cost"), "stat-cost")
    top.add(stats)
    top.add(ui.label(lang.tr("Week of {0}", ui.day(sheet.weekStart())), "WlMuted"))
    for r in sheet.rows():
        paid = r.shiftMinutes() - r.breakMinutes()
        detail = (lang.tr("{0} worked", span(paid)) + ui.DOT + lang.tr("{0} rostered", span(r.plannedMinutes()))
                  + (ui.DOT + lang.tr("{0} overtime", span(r.overtimeMinutes())) if r.overtimeMinutes() > 0 else ""))
        row = ui.row(FontImage.MATERIAL_PUNCH_CLOCK, r.name(), detail,
                     ui.badge(money(r.costCents()), "FlBadgeWarn" if r.overtimeMinutes() > 0 else "FlBadge"))

        def opened(e, r=r, row=row):
            host.picked(row)
            host.detail(r.name(), "Timesheet", _sheet(r))

        lst.add(ui.tap(row, "sheet-" + r.techId(), opened))
    if sheet.rows().isEmpty():
        lst.add(ui.empty(FontImage.MATERIAL_PUNCH_CLOCK, "Nothing clocked", "Nobody has clocked in this week yet."))
    layouts.dress(lst)


def _sheet(r):
    from fieldline.dispatch.reports import Bar
    p = ui.page()
    paid = r.shiftMinutes() - r.breakMinutes()
    pct = 0 if r.plannedMinutes() <= 0 else paid * 100 // r.plannedMinutes()
    p.add(Bar(lang.tr("Worked against rostered"), min(pct, 150), 80, 110,
              span(paid) + " / " + span(r.plannedMinutes()), "sheetLoad"))
    ui.section(p, "Week")
    p.add(ui.fact("Rate", lang.tr("None set") if not r.rateName() else r.rateName()))
    p.add(ui.fact("On shift", span(r.shiftMinutes())))
    p.add(ui.fact("Unpaid breaks", span(r.breakMinutes())))
    p.add(ui.fact("Driving", span(r.travelMinutes())))
    p.add(ui.fact("On site", span(r.jobMinutes())))
    if r.overtimeMinutes() > 0:
        p.add(ui.fact("Overtime", span(r.overtimeMinutes()), "FlFactBad"))
    else:
        p.add(ui.fact("Overtime", span(r.overtimeMinutes())))
    p.add(ui.fact("Weekend", span(r.weekendMinutes())))
    p.add(ui.fact("Urgent call-outs", str(r.callouts())))
    p.add(ui.fact("Cost", money(r.costCents())))
    ui.section(p, "Shifts")
    for e in r.entries():
        if e.kind() != "SHIFT":
            continue
        minutes = -1 if e.end() <= 0 else int((e.end() - e.start()) // 60000)
        p.add(ui.row(FontImage.MATERIAL_SCHEDULE, ui.weekday(e.start()),
                     ui.clock(e.start()) + " - " + (lang.tr("on the clock") if e.end() <= 0 else ui.clock(e.end())),
                     ui.badge(lang.tr("Open"), "FlBadgeWarn") if minutes < 0 else ui.badge(span(minutes), "FlBadge")))
    return p


# ---- Money ------------------------------------------------------------------

def money(cents):
    """Cents as dollars, with thousands grouped: $1,234 or $42.50."""
    whole = abs(cents) // 100
    part = abs(cents) % 100
    digits = "{:,}".format(whole)
    sign = "-" if cents < 0 else ""
    return sign + "$" + digits + ("" if whole >= 1000 or part == 0 else "." + ("0" if part < 10 else "") + str(part))


def _plain(cents):
    part = cents % 100
    return str(cents // 100) + "." + ("0" if part < 10 else "") + str(part)


def _cents(field):
    # 42, 42.5 or 42.50 as cents; anything else is 0, which the server
    # refuses.
    text = "" if field.getText() is None else field.getText().strip()
    dot = text.find(".")
    whole = text if dot < 0 else text[:dot]
    frac = "" if dot < 0 else text[dot + 1:]
    if not whole or len(whole) > 6 or len(frac) > 2:
        return 0
    every = whole + (frac + "0" if len(frac) == 1 else "00" if not frac else frac)
    if not all("0" <= ch <= "9" for ch in every):
        return 0
    return int(every)


def _number(field):
    text = "" if field.getText() is None else field.getText().strip()
    if not text or len(text) > 4 or not all("0" <= ch <= "9" for ch in text):
        return 0
    return int(text)


def span(minutes):
    """A span of time as hours and minutes, always with both: a column of
    "42:30" beside a bare "46" read as a different unit. The editable fields
    keep backoffice.hours(), where "8" is what people type."""
    m = abs(minutes) % 60
    return ("-" if minutes < 0 else "") + str(abs(minutes) // 60) + ":" + ("0" if m < 10 else "") + str(m)
