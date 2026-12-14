"""The provider's weekly working hours."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CheckBox, Container, Display
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.spinner import Picker
from java.com.codenameone.examples.slate.api import WeekDto, WorkingHoursDto

from slate.net import api
from slate.ui import lang, layouts, ui

DAYS = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"]
QUARTER = 15


def time(name, minute):
    """A time picker that stops on the quarter hour."""
    p = Picker()
    p.setType(Display.PICKER_TYPE_TIME)
    p.setMinuteStep(QUARTER)
    p.setTime(minute)
    p.setName(name)
    p.setUIID("SvPicker")

    # The step is where the hand stops. The clock also takes a time that
    # is typed, and a typed 09:10 is brought back to the quarter here.
    def changed(e):
        chosen = p.getTime()
        if chosen % QUARTER != 0:
            p.setTime(chosen // QUARTER * QUARTER)

    p.addActionListener(changed)
    return p


def _first(week, weekday):
    for h in week.hours():
        if h.weekday() == weekday:
            return h
    return None


class HoursForm:
    def __init__(self, previous):
        self.form = ui.form("Working hours", "Hours")
        self.page = ui.page()
        self.open = [None] * 7
        self.starts = [None] * 7
        self.ends = [None] * 7
        self.location = ""
        ui.back(self.form, previous)
        self.form.add(BorderLayout.CENTER, self.page)
        api.provider().hours(Net.to(self._fill, ui.fail))

    def _fill(self, week):
        self.page.removeAll()
        for d in range(7):
            h = _first(week, d + 1)
            if h is not None and len(self.location) == 0:
                self.location = h.locationId()
            box = CheckBox.createToggle(lang.tr(DAYS[d]))
            box.setUIID("SvCheck")
            box.setName("open-" + str(d + 1))
            box.setSelected(h is not None)
            self.open[d] = box
            self.starts[d] = time("start-" + str(d + 1), 540 if h is None else h.startMinute())
            self.ends[d] = time("end-" + str(d + 1), 1020 if h is None else h.endMinute())
            row = Container(BorderLayout())
            row.setUIID("SvRow")
            row.add(BorderLayout.CENTER, box)
            row.add(BorderLayout.EAST, BoxLayout.encloseX(self.starts[d], ui.label("-", "SvText"), self.ends[d]))
            self.page.add(row)
        self.page.add(ui.primary("Save hours", "save", lambda e: self._save()))
        layouts.broaden(self.page)
        ui.relayout(self.page)

    def _save(self):
        hours = []
        for d in range(7):
            if not self.open[d].isSelected():
                continue
            start = self.starts[d].getTime()
            end = self.ends[d].getTime()
            if end <= start:
                ui.say(lang.tr("{0} ends before it starts", lang.tr(DAYS[d])))
                return
            hours.append(WorkingHoursDto(None, self.location, d + 1, start, end))

        def saved(x):
            ui.say("Hours saved")
            self.form.getBackCommand().actionPerformed(None)

        api.provider().saveHours(WeekDto(hours), Net.to(saved, ui.fail))


def show(previous):
    HoursForm(previous).form.show()
