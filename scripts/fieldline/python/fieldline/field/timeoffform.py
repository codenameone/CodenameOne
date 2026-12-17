"""Asking for time away, and what came of earlier asks.

A request goes to dispatch. When it is approved the planner takes the
technician off those days and gives their jobs to whoever can cover them with
the least disruption -- nobody here has to find a substitute.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, Display, FontImage
from java.com.codename1.ui.layouts import BorderLayout, GridLayout
from java.com.codename1.ui.spinner import Picker
from java.com.codenameone.examples.fieldline.api import TimeOffDto
from java.java.lang import System
from java.java.util import Calendar, Date

from fieldline import telemetry
from fieldline.net import api
from fieldline.ui import lang, ui

_REASONS = ["VACATION", "SICK", "TRAINING", "PERSONAL"]
_REASON_NAMES = ["Vacation", "Sick", "Training", "Personal"]
_DAY = 24 * 3600000


def show(previous):
    f = ui.form("Time off", "TimeOff")
    ui.back(f, previous)
    p = ui.page()
    f.add(BorderLayout.CENTER, p)
    ui.section(p, "New request")
    card = ui.card()
    start = _date("from", 1)
    end = _date("to", 1)
    dates = Container(GridLayout(1, 2))
    dates.add(start).add(end)
    card.add(ui.label("From - to", "WlLabel"))
    card.add(dates)
    reason = [_REASONS[0]]
    card.add(ui.label("Reason", "WlLabel"))

    def chosen(v):
        reason[0] = v

    card.add(ui.choice("reason", _REASON_NAMES, _REASONS, reason[0], chosen, 2))
    ask = ui.primary("Send to dispatch", "requestTimeOff", None)

    def sent(answer):
        telemetry.timeOffRequested()
        ui.say("Sent. Your jobs are covered once it is approved.")
        show(previous)

    def failed(status, message):
        ask.setEnabled(True)
        ui.fail(status, message)

    def submit(e):
        first = _dayStart(start.getDate())
        last = _dayStart(end.getDate()) + _DAY
        if last <= first:
            ui.say("The last day is before the first")
            return
        ask.setEnabled(False)
        api.field().requestTimeOff(TimeOffDto("", "", "", first, last, reason[0], "PENDING"),
                                   Net.to(sent, failed))

    ask.addActionListener(submit)
    card.add(ask)
    p.add(card)
    ui.section(p, "Your requests")
    lst = ui.list_("timeOffList")
    p.add(lst)
    f.show()
    api.field().myTimeOff(Net.to(lambda every: _fill(lst, every), ui.fail))


def _fill(lst, every):
    lst.removeAll()
    if every.isEmpty():
        lst.add(ui.empty(FontImage.MATERIAL_BEACH_ACCESS, "No requests yet",
                         "Days you ask for show here with what dispatch decided."))
    for t in every:
        status = t.status()
        style = "FlBadgeDone" if status == "APPROVED" else "FlBadgeHigh" if status == "DECLINED" else "FlBadgeWarn"
        lst.add(ui.row(FontImage.MATERIAL_EVENT, range_(t.start(), t.end()), reasonName(t.reason()),
                       ui.badge(_statusName(status), style)))
    lst.getComponentForm().revalidate()


def range_(start, end):
    last = end - 1
    if ui.day(start) == ui.day(last):
        return ui.day(start)
    return ui.day(start) + " - " + ui.day(last)


def reasonName(reason):
    for code, name in zip(_REASONS, _REASON_NAMES):
        if code == reason:
            return name
    return "" if reason is None else reason


def _statusName(status):
    if status == "APPROVED":
        return lang.tr("Approved")
    return lang.tr("Declined") if status == "DECLINED" else lang.tr("Waiting")


def _date(name, daysAhead):
    p = Picker()
    p.setType(Display.PICKER_TYPE_DATE)
    p.setDate(Date(System.currentTimeMillis() + daysAhead * _DAY))
    p.setName(name)
    p.setUIID("FlTimePicker")
    return p


def _dayStart(date):
    c = Calendar.getInstance()
    c.setTime(date)
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.getTime().getTime()
