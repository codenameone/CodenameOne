"""Is the crew the right size for the work? The server re-plans the next one
or two weeks with the same optimizer as the board and reports, per day, what
the crew can give against what is booked; per technician, how full their days
are; per skill, whether enough people hold it; and why the work that found
nobody was left.

A day is *understaffed* when the booked work and the driving to it take more
than the policy's high mark of the hours on hand, and *overstaffed* when they
take less than its low mark: people paid to wait.
"""
from java.com.codename1.appkit import Net
from java.java.text import SimpleDateFormat
from java.com.codename1.ui import CN, Component, Container, FontImage
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import UIManager
from java.java.util import Date

from fieldline.net import api
from fieldline.ui import lang, layouts, ui


def page():
    p = ui.page()
    p.setName("reports")
    body = Container(BoxLayout.y())
    p.add(ui.choice("span", [lang.tr("This week"), lang.tr("Two weeks")], ["7", "14"], "14",
                    lambda v: _load(body, 7 if v == "7" else 14)))
    p.add(body)
    _load(body, 14)
    return p


def _load(body, days):
    body.removeAll()
    body.add(ui.text("Planning the coming days...", "WlMuted"))
    ui.relayout(body)

    def got(report):
        body.removeAll()
        fill(body, report)
        layouts.dress(body)
        if body.getComponentForm() is not None:
            ui.relayout(body)

    api.dispatch().staffing(days, Net.to(got, ui.fail))


def fill(body, r):
    from fieldline.dispatch import labour
    days = []
    short1 = idle = fullest = 0
    for d in r.days():
        fullest = max(fullest, d.capacityMinutes())
    for d in r.days():
        if d.capacityMinutes() * 5 < fullest:
            # A weekend, or the one Saturday morning someone works: not a day
            # the crew is sized for.
            continue
        days.append(d)
        pct = load(d)
        if pct > r.highPct():
            short1 += 1
        elif pct < r.lowPct():
            idle += 1
    stats = ui.stats(4)
    stats.stat(str(short1), lang.tr("Understaffed days"), "stat-short")
    stats.stat(str(idle), lang.tr("Overstaffed days"), "stat-idle")
    stats.stat("-" if r.jobsDue() == 0 else str(r.onTime() * 100 // r.jobsDue()) + "%", lang.tr("On time"),
               "stat-ontime")
    stats.stat(str(r.unassigned()), lang.tr("Unassigned"), "stat-open")
    body.add(stats)
    if r.plannedCostCents() > 0:
        body.add(ui.fact("Planned labour cost", labour.money(r.plannedCostCents())))
    ui.section(body, "Crew load per day")
    body.add(ui.text(lang.tr("Booked work and driving against the hours on hand. Above "
                             "{0}% the day is understaffed, below {1}% people wait for work.",
                             str(r.highPct()), str(r.lowPct())), "WlMuted"))
    body.add(DayChart(days, r.lowPct(), r.highPct()))
    body.add(_legend())
    if r.days().size() > 7:
        body.add(ui.text("Next week is still being booked: its low days fill as calls come "
                         "in, so read them as room to take work, not people to send home.", "WlMuted"))
    ui.section(body, "Utilization per technician")
    techs = sorted(list(r.technicians()), key=_share, reverse=True)
    for t in techs:
        used = t.workMinutes() + t.driveMinutes()
        pct = 0 if t.availableMinutes() <= 0 else used * 100 // t.availableMinutes()
        body.add(Bar(t.name(), pct, r.lowPct(), r.highPct(),
                     lang.count(t.jobs(), "1 job", "{0} jobs") + ui.DOT
                     + lang.tr("{0} driving", ui.duration(t.driveMinutes()))
                     + (ui.DOT + lang.tr("{0} overtime", ui.duration(t.overtimeMinutes()))
                        if t.overtimeMinutes() > 0 else ""), "tech-" + t.id()))
    ui.section(body, "Skill coverage")
    body.add(ui.text("The work each trade has booked against the hours of everyone who "
                     "holds it. A trade near the top needs another person or overtime.", "WlMuted"))
    for s in r.skills():
        pct = 100 if s.capacityMinutes() <= 0 else s.demandMinutes() * 100 // s.capacityMinutes()
        body.add(Bar(s.skill(), pct, -1, r.highPct(),
                     lang.count(s.technicians(), "1 person", "{0} people") + ui.DOT
                     + lang.tr("{0} booked", ui.duration(s.demandMinutes())), "skill-" + s.skill()))
    ui.section(body, "Why work is unassigned")
    if r.reasons().isEmpty():
        body.add(ui.row(FontImage.MATERIAL_TASK_ALT, lang.tr("Everything has a technician"),
                        lang.tr("{0} of {1} jobs on time", str(r.onTime()), str(r.jobsDue())), None))
    for reason in r.reasons():
        body.add(ui.row(_icon(reason.code()), lang.tr(reason.text()), reason.code(),
                        ui.badge(str(reason.jobs()), "FlBadgeWarn")))
    if r.late() > 0:
        body.add(ui.row(FontImage.MATERIAL_SCHEDULE, lang.tr("Planned past their SLA"),
                        lang.tr("Placed, but later than the policy promises"),
                        ui.badge(str(r.late()), "FlBadgeUrgent")))


def load(d):
    """The share of a day's hours the booked work and its driving take."""
    if d.capacityMinutes() <= 0:
        return 0
    return (d.demandMinutes() + d.driveMinutes()) * 100 // d.capacityMinutes()


def _share(t):
    # Busiest first. sorted() is stable, so ties keep the server's order as
    # the Java insertion sort does.
    if t.availableMinutes() <= 0:
        return 0
    return (t.workMinutes() + t.driveMinutes()) * 1000 // t.availableMinutes()


def _icon(code):
    if code == "CAPACITY":
        return FontImage.MATERIAL_GROUP_ADD
    if code in ("SKILL", "CERTIFICATION"):
        return FontImage.MATERIAL_WORKSPACE_PREMIUM
    if code == "WINDOW":
        return FontImage.MATERIAL_SCHEDULE
    if code == "TERRITORY":
        return FontImage.MATERIAL_MAP
    return FontImage.MATERIAL_HELP_OUTLINE


class _Swatch(Component):
    def __init__(self, uiid):
        super().__init__()
        self._uiid = uiid

    def calcPreferredSize(self):
        side = CN.convertToPixels(2.4)
        return Dimension(side, side)

    def paint(self, g):
        g.setColor(color(self._uiid))
        side = min(self.getWidth(), self.getHeight())
        g.fillRoundRect(self.getX(), self.getY() + (self.getHeight() - side) // 2, side, side, side // 3, side // 3)


def _legend():
    row = Container(BoxLayout.x())
    row.setUIID("FlChartLegend")
    row.add(_key("FlChartShort", "Understaffed"))
    row.add(_key("FlChartFine", "Right size"))
    row.add(_key("FlChartIdle", "Overstaffed"))
    return row


def _key(uiid, words):
    key = Container(BorderLayout())
    key.add(BorderLayout.WEST, _Swatch(uiid))
    key.add(BorderLayout.CENTER, ui.label(words, "FlChartKey"))
    return key


def color(uiid):
    return UIManager.getInstance().getComponentStyle(uiid).getFgColor()


def band(pct, low, high):
    return "FlChartShort" if pct > high else "FlChartIdle" if pct < low else "FlChartFine"


def _mark(g, x, w, y, rgb):
    g.setColor(rgb)
    dash = CN.convertToPixels(1.2)
    at = x
    while at < x + w:
        g.drawLine(at, y, min(x + w, at + dash), y)
        at += dash * 2


class DayChart(Component):
    """A column a working day: the load as a bar against the full day, with
    the low and high marks drawn across."""

    def __init__(self, days, low, high):
        super().__init__()
        self._days = days
        self._low = low
        self._high = high
        self.setUIID("FlChart")
        self.setName("dayChart")

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(80), CN.convertToPixels(44))

    def paint(self, g):
        s = self.getStyle()
        small = UIManager.getInstance().getComponentStyle("FlChartAxis").getFont()
        x0 = self.getX() + s.getPaddingLeftNoRTL()
        w = self.getWidth() - s.getHorizontalPadding()
        top = self.getY() + s.getPaddingTop() + small.getHeight() + 2
        bottom = self.getY() + self.getHeight() - s.getPaddingBottom() - small.getHeight() - 4
        n = max(1, len(self._days))
        # The scale reaches 120%: a day past full still has room to show by
        # how much.
        span = bottom - top
        slot = w // n
        bar = max(4, slot * 3 // 5)
        g.setFont(small)
        axis = color("FlChartAxis")
        track = color("FlChartTrack")
        dayName = SimpleDateFormat("EEE d")
        for i, d in enumerate(self._days):
            pct = load(d)
            bx = x0 + i * slot + (slot - bar) // 2
            g.setColor(track)
            fullY = bottom - span * 100 // 120
            g.fillRoundRect(bx, fullY, bar, bottom - fullY, 6, 6)
            h = span * min(pct, 120) // 120
            g.setColor(color(band(pct, self._low, self._high)))
            g.fillRoundRect(bx, bottom - h, bar, h, 6, 6)
            g.setColor(axis)
            value = str(pct) + "%"
            g.drawString(value, bx + (bar - small.stringWidth(value)) // 2, bottom - h - small.getHeight() - 1)
            label = dayName.format(Date(d.day()))
            g.drawString(label, x0 + i * slot + (slot - small.stringWidth(label)) // 2, bottom + 3)
        _mark(g, x0, w, bottom - span * self._high // 120, color("FlChartShort"))
        _mark(g, x0, w, bottom - span * self._low // 120, color("FlChartIdle"))


class _Fill(Component):
    def __init__(self, pct, low, high):
        super().__init__()
        self._pct = pct
        self._low = low
        self._high = high
        self.setUIID("FlChartBar")

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(40), CN.convertToPixels(2.2))

    def paint(self, g):
        r = self.getHeight()
        g.setColor(color("FlChartTrack"))
        g.fillRoundRect(self.getX(), self.getY(), self.getWidth(), self.getHeight(), r, r)
        w = self.getWidth() * min(100, max(0, self._pct)) // 100
        g.setColor(color(band(self._pct, -1 if self._low < 0 else self._low, self._high)))
        if w > 0:
            g.fillRoundRect(self.getX(), self.getY(), max(r, w), self.getHeight(), r, r)


class Bar(Container):
    """One row of a horizontal bar chart: a name, the share as a bar and its
    figure, and what it is made of under it."""

    def __init__(self, name, pct, low, high, detail, cid):
        super().__init__(BorderLayout())
        self.setUIID("FlChartRow")
        self.setName(cid)
        head = Container(BorderLayout())
        head.add(BorderLayout.CENTER, ui.label(name, "FlChartName"))
        head.add(BorderLayout.EAST, ui.label(str(pct) + "%", "FlChartFigure"))
        column = Container(BoxLayout.y())
        column.add(head).add(_Fill(pct, low, high)).add(ui.label(detail, "FlChartDetail"))
        self.add(BorderLayout.CENTER, column)
