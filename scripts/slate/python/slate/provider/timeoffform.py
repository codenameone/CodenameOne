"""Time off: blocks the provider takes out of their week."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Display, FontImage
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.spinner import Picker
from java.com.codenameone.examples.slate.api import TimeOffDto
from java.java.lang import System
from java.java.util import Calendar, Date

from slate.client import times
from slate.net import api
from slate.provider.hoursform import QUARTER
from slate.ui import layouts, ui


def _quarter(p):
    c = Calendar.getInstance()
    c.setTime(p.getDate())
    minute = c.get(Calendar.MINUTE)
    if minute % QUARTER != 0 or c.get(Calendar.SECOND) != 0 or c.get(Calendar.MILLISECOND) != 0:
        c.set(Calendar.MINUTE, minute // QUARTER * QUARTER)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        p.setDate(c.getTime())


def _when(name, millis):
    p = Picker()
    p.setType(Display.PICKER_TYPE_DATE_AND_TIME)
    p.setMinuteStep(QUARTER)
    # Time off that is already over blocks nothing.
    p.setStartDate(Date(times.dayStart(System.currentTimeMillis())))
    p.setDate(Date(millis))
    p.setName(name)
    p.setUIID("SvPicker")
    return p


class TimeOffForm:
    def __init__(self, previous):
        self.form = ui.form("Time off", "TimeOff")
        self.list = ui.itemList("time-off")
        ui.back(self.form, previous)
        add = ui.page()
        tomorrow = times.addDays(System.currentTimeMillis(), 1)
        start = _when("off-from", tomorrow + 9 * times.HOUR)
        end = _when("off-to", tomorrow + 17 * times.HOUR)
        # An end left behind by a new start follows it, the same length away.
        length = [end.getDate().getTime() - start.getDate().getTime()]

        def startChanged(e):
            _quarter(start)
            if end.getDate().getTime() <= start.getDate().getTime():
                end.setDate(Date(start.getDate().getTime() + length[0]))

        def endChanged(e):
            _quarter(end)
            if end.getDate().getTime() > start.getDate().getTime():
                length[0] = end.getDate().getTime() - start.getDate().getTime()

        start.addActionListener(startChanged)
        end.addActionListener(endChanged)
        add.add(ui.label("From", "SvLabel")).add(start)
        add.add(ui.label("Until", "SvLabel")).add(end)
        reason = ui.field(add, "Reason", "off-reason", "Only you and the owner see it")

        def block(e):
            s = start.getDate().getTime()
            t = end.getDate().getTime()
            if t <= s:
                ui.say("The end is before the start")
                return

            def added(x):
                reason.setText("")
                self.load()

            api.provider().addTimeOff(TimeOffDto(None, s, t, reason.getText()), Net.to(added, ui.fail))

        add.add(ui.primary("Block this time", "off-add", block))
        layouts.broaden(add)
        self.form.add(BorderLayout.NORTH, add)
        self.form.add(BorderLayout.CENTER, self.list)
        self.load()

    def load(self):
        api.provider().timeOff(Net.to(self._show, ui.failed(self.list, self.load)))

    def _show(self, blocks):
        self.list.removeAll()
        if len(blocks) == 0:
            self.list.add(ui.empty(FontImage.MATERIAL_BEACH_ACCESS, "No time off", "Blocks added above show here."))
        for b in blocks:
            title = ui.when(b.start()) if b.reason() is None or len(b.reason()) == 0 else b.reason()
            gone = lambda e, b=b: api.provider().removeTimeOff(b.id(), Net.to(lambda x: self.load(), ui.fail))
            self.list.add(ui.row(FontImage.MATERIAL_BEACH_ACCESS, title,
                                 ui.when(b.start()) + " - " + ui.when(b.end()),
                                 ui.link("Remove", "off-remove-" + str(b.id()), gone)))
        ui.relayout(self.list)


def show(previous):
    TimeOffForm(previous).form.show()
