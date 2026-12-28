"""The constraints a technician sets on their own week: which days, which
hours, how much they will drive in a day, how many hours a week at most.

Saving is not just storing. The planner treats these as hard constraints, so
it re-plans the coming days at once and moves whatever no longer fits to
somebody else -- and the screen says so.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, Display, FontImage, Slider
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.ui.spinner import Picker
from java.com.codenameone.examples.fieldline.api import AvailabilityDto, WindowDto
from java.java.util import ArrayList

from fieldline.net import api
from fieldline.ui import lang, ui

_DAYS = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"]


def show(previous):
    f = ui.form("Working hours", "Availability")
    ui.back(f, previous)
    p = ui.page()
    p.add(ui.label("Loading...", "WlMuted"))
    f.add(BorderLayout.CENTER, p)
    f.show()
    api.field().availability(Net.to(lambda a: _fill(f, previous, p, a), ui.fail))


def _fill(f, previous, p, a):
    p.removeAll()
    p.add(ui.banner(FontImage.MATERIAL_TUNE, "You set the limits",
                    "The planner never books you outside these hours, and re-plans the week "
                    "the moment you change them.", "FlBannerIcon"))
    on = [False] * 7
    # From and to, of each window of each day: there can be several.
    times = [[] for d in range(7)]
    for w in a.week():
        # The server numbers the week 1 (Monday) to 7; the rows here are 0 to
        # 6. Read as row numbers, Monday's hours showed under Tuesday, Sunday's
        # were dropped, and saving Monday sent a 0 the server refuses.
        row = w.day() - 1
        if 0 <= row < 7:
            on[row] = True
            _add(times[row], row, w.start(), w.end())
    ui.section(p, "Week")
    week = ui.card()
    for d in range(7):
        if not on[d]:
            _add(times[d], d, 8 * 60, 17 * 60)
        rows = Container(GridLayout(len(times[d]), 2))
        for start, end in times[d]:
            rows.add(start).add(end)
        rows.setHidden(not on[d])

        def flipped(value, day=d, rows=rows):
            on[day] = value
            rows.setHidden(not value)
            f.animateLayout(150)

        head = ui.row(None, _DAYS[d], None, ui.toggle("day-" + str(d), on[d], flipped))
        line = Container(BoxLayout.y())
        line.setUIID("FlDay")
        line.add(head).add(rows)
        week.add(line)
    p.add(week)
    ui.section(p, "Limits")
    limits = ui.card()
    drive = _slider("maxDrive", 15, 8 * 60, 45 if a.maxDriveMinutes() <= 0 else a.maxDriveMinutes())
    driveValue = ui.label("", "FlSliderValue")
    limits.add(_labelled("Most driving in a day", driveValue, drive, ui.duration))
    hours = _slider("maxHours", 20 if a.maxHoursPerWeek() <= 0 else min(20, a.maxHoursPerWeek()), 70,
                    40 if a.maxHoursPerWeek() <= 0 else a.maxHoursPerWeek())
    hoursValue = ui.label("", "FlSliderValue")
    limits.add(_labelled("Most hours in a week", hoursValue, hours, lambda v: lang.tr("{0} h", str(v))))
    p.add(limits)
    save = ui.primary("Save and re-plan", "saveAvailability", None)

    def saved(answer):
        ui.say("Saved. Your week was re-planned around it.")
        if Display.getInstance().getCurrent() is f:
            previous.showBack()

    def failed(status, message):
        save.setEnabled(True)
        ui.fail(status, message)

    def submit(e):
        windows = ArrayList()
        for d in range(7):
            if on[d]:
                for start, end in times[d]:
                    if end.getTime() <= start.getTime():
                        ui.say(lang.tr("{0} ends before it starts", lang.tr(_DAYS[d])))
                        return
                    windows.add(WindowDto(d + 1, start.getTime(), end.getTime()))
        save.setEnabled(False)
        change = AvailabilityDto(a.techId(), windows, drive.getProgress(), hours.getProgress(),
                                 a.regularHoursPerWeek())
        api.field().saveAvailability(change, Net.to(saved, failed))

    save.addActionListener(submit)
    p.add(save)
    f.revalidate()


def _labelled(caption, value, slider, fmt):
    box = Container(BoxLayout.y())
    head = Container(BorderLayout())
    head.add(BorderLayout.CENTER, ui.label(caption, "FlCardText"))
    head.add(BorderLayout.EAST, value)
    value.setText(fmt(slider.getProgress()))

    def changed(kind, index):
        value.setText(fmt(slider.getProgress()))
        value.getParent().revalidate()

    slider.addDataChangedListener(changed)
    box.add(head).add(slider)
    return box


def _slider(name, lo, hi, value):
    s = Slider()
    s.setName(name)
    s.setMinValue(lo)
    s.setMaxValue(hi)
    s.setProgress(max(lo, min(hi, value)))
    s.setEditable(True)
    s.setUIID("FlSlider")
    return s


def _add(windows, day, start, end):
    name = str(day) + ("" if len(windows) == 0 else "-" + str(len(windows)))
    windows.append((_time("from-" + name, start), _time("to-" + name, end)))


def _time(name, minutes):
    p = Picker()
    p.setType(Display.PICKER_TYPE_TIME)
    p.setTime(minutes)
    p.setName(name)
    p.setUIID("FlTimePicker")
    return p
