"""Booking: pick a service, a person and a day, and see the times that are
really free.

The times come from the server, which has already taken out everything that
makes one unavailable -- shifts, time off, bookings, the provider's own
calendar. The phone's own calendar is the one thing it cannot see, so the app
can mark the times that clash with it when the client asks."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.io import Preferences
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import Button, CN, Container, Display, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.ui.spinner import Picker
from java.com.codenameone.examples.slate.api import (FindTimeRequestDto, HoldRequestDto, RescheduleDto)
from java.java.lang import System
from java.java.util import Date

from slate import telemetry
from slate.calendar import devicecalendar
from slate.client import appointments, reasons, reminders, times
from slate.live import livechannel
from slate.net import api
from slate.ui import lang, layouts, ui

_CHECK_CALENDAR = "slate.checkCalendar"
_DAYS_SHOWN = 21
_DAY = "day"
_WEEK = "week"
_SUMMARY_MM = 100.0


class _Summary(Container):
    def __init__(self):
        super().__init__(BorderLayout())

    def calcPreferredSize(self):
        size = super().calcPreferredSize()
        size.setWidth(CN.convertToPixels(_SUMMARY_MM))
        return size


class BookForm(livechannel.Adapter):
    def __init__(self, previous, service, moving):
        super().__init__()
        self.service = service
        self.moving = moving
        self.services = []
        self.providers = []
        self.location = ""
        self.provider = ""
        self.view = _DAY
        self.day = times.dayStart(System.currentTimeMillis())
        self.mine = []
        self.mineFrom = 0
        self.mineRead = 0
        self.open = None
        self.dayField = None
        self.form = ui.form("Book" if moving is None else "Move appointment", "Book")

        def leave():
            if self.open is not None:
                self.open.letGo()
            previous.showBack()

        ui.back(self.form, leave)
        self.choices = Container(BoxLayout.y())
        self.days = Container(BorderLayout())
        self.slots = Container(BoxLayout.y())
        # Below the times, not above them: the times are what the screen is for,
        # and the switch is set once and left alone.
        self.myCalendar = Container(BoxLayout.y())
        page = ui.page()
        self.choices.setName("choices")
        self.slots.setName("slots")
        page.add(self.choices).add(self.slots).add(self.myCalendar)
        layouts.broaden(page)
        if layouts.wide() and moving is None:
            self.summary = _Summary()
            self.summary.setUIID("SvMaster")
            self.summary.setName("summary")
            self.summary.add(BorderLayout.CENTER, ui.empty(FontImage.MATERIAL_EVENT, "Pick a time",
                                                           "What it costs and how it is paid show here."))
            both = Container(BorderLayout())
            both.add(BorderLayout.CENTER, page)
            both.add(BorderLayout.EAST, self.summary)
            self.form.add(BorderLayout.CENTER, both)
        else:
            self.summary = None
            self.form.add(BorderLayout.CENTER, page)
        self.form.addShowListener(lambda e: livechannel.listen(self))

    def load(self):
        self.form.show()

        def serviceList(lst):
            self.services = list(lst)
            if self.moving is not None:
                wanted = self.moving.serviceId()
            else:
                wanted = "" if self.service is None else self.service.id()
            self.service = None
            for s in lst:
                if s.id() == wanted:
                    self.service = s
            if self.service is None and len(lst) > 0:
                self.service = lst[0]

            def people(who):
                self.providers = list(who)
                api.business().locations(Net.to(self._located, ui.fail))

            api.business().providers(Net.to(people, ui.fail))

        api.business().services(Net.to(serviceList, ui.fail))

    def _located(self, places):
        if self.moving is not None:
            self.location = self.moving.locationId()
        else:
            self.location = "" if len(places) == 0 else places[0].id()
        self._buildChoices(places)
        self._readMine()

    def _buildChoices(self, places):
        from slate.client import clientform
        choices = self.choices
        choices.removeAll()
        if self.service is None:
            choices.add(ui.empty(FontImage.MATERIAL_EVENT_BUSY, "Nothing to book",
                                 "This business has no services on offer yet."))
            ui.relayout(choices)
            return
        if self.moving is None and len(self.services) > 1:
            labels = [s.name() for s in self.services]
            values = [s.id() for s in self.services]
            choices.add(ui.label(clientform.business().serviceNoun(), "SvLabel"))

            def serviceChosen(id):
                for s in self.services:
                    if s.id() == id:
                        self.service = s
                self.provider = ""
                self._buildChoices(places)
                self._loadSlots()

            choices.add(ui.pills("service", labels, values, self.service.id(), serviceChosen))
        choices.add(ui.text("" if self.service.description() is None else self.service.description(), "SvText"))
        # What it takes and costs, before a time is picked: every booking app
        # answers this first.
        terms = times.length(self.service.minutes()) + ui.DOT + ui.money(self.service.priceCents(),
                                                                          self.service.currency())
        if self.service.depositPercent() > 0:
            terms += ui.DOT + lang.tr("Deposit {0}", ui.money(self.service.priceCents()
                                                              * self.service.depositPercent() // 100,
                                                              self.service.currency()))
        choices.add(ui.text(terms, "SvCaption"))
        if len(places) > 1 and self.moving is None and not self.service.online():
            labels = [p.name() for p in places]
            values = [p.id() for p in places]
            choices.add(ui.label("Where", "SvLabel"))

            def placeChosen(id):
                self.location = id
                self._loadSlots()

            choices.add(ui.pills("location", labels, values, self.location, placeChosen))
        offering = self._offering()
        labels = [lang.tr("Anyone")] + [p.displayName() for p in offering]
        values = [""] + [p.username() for p in offering]
        choices.add(ui.label(clientform.business().providerNoun(), "SvLabel"))

        def whoChosen(who):
            self.provider = who
            self._loadSlots()

        choices.add(ui.pills("provider", labels, values, self.provider, whoChosen))
        when = Container(BorderLayout())

        def viewChosen(chosen):
            self.view = chosen
            self._loadSlots()

        when.add(BorderLayout.CENTER, ui.choice("view", [lang.tr("Day"), lang.tr("Week")], [_DAY, _WEEK], self.view,
                                                viewChosen))
        choices.add(when)
        self.myCalendar.removeAll()
        if devicecalendar.canReadBusy():
            def checked(on):
                Preferences.set(_CHECK_CALENDAR, on)
                self._readMine()

            self.myCalendar.add(ui.row(FontImage.MATERIAL_EVENT_NOTE, "Check my calendar",
                                       "Marks times that clash with this phone's calendar",
                                       ui.toggle("checkCalendar", Preferences.get(_CHECK_CALENDAR, False), checked)))
        self.days.setName("days")
        self._fillDays()
        choices.add(self.days)
        ui.relayout(choices)

    def _stripStart(self):
        today = times.dayStart(System.currentTimeMillis())
        # Noon, so a day an hour short or long still counts as one.
        ahead = int((times.dayStart(self.day) - today + 12 * times.HOUR) // times.DAY)
        return times.addDays(today, max(0, ahead) // _DAYS_SHOWN * _DAYS_SHOWN)

    def _fillDays(self):
        self.days.removeAll()
        self.dayField = self._dayPicker()
        self.days.add(BorderLayout.WEST, self.dayField)
        strip = self._dayStrip()
        self.days.add(BorderLayout.CENTER, strip)
        # The chosen day may be the last pill of a strip that scrolls.
        chosen = "day-" + times.iso(self.day)

        def reveal():
            for i in range(strip.getComponentCount()):
                pill = strip.getComponentAt(i)
                if chosen == pill.getName():
                    strip.scrollComponentToVisible(pill)

        CN.callSerially(reveal)

    def _dayPicker(self):
        picker = Picker()
        picker.setType(Display.PICKER_TYPE_DATE)
        # Yesterday cannot be booked whatever the business allows. The other end
        # is the server's to decide, and it says why when it refuses.
        picker.setStartDate(Date(times.dayStart(System.currentTimeMillis())))
        picker.setFormatter(SimpleDateFormat("MMM d"))
        picker.setDate(Date(self.day))
        picker.setName("day-picker")
        picker.setUIID("SvDayPicker")
        picker.setMaterialIcon(FontImage.MATERIAL_EVENT, 2.8)
        # Told when the field is tapped as well as when a date is confirmed: a
        # tap, like a Cancel, leaves the date what it was.
        picker.addActionListener(lambda e: self._pick(picker.getDate().getTime(), False))
        return picker

    def _pick(self, millis, onStrip):
        chosen = max(times.dayStart(millis), times.dayStart(System.currentTimeMillis()))
        if chosen == self.day:
            return
        shown = self._stripStart()
        self.day = chosen
        if onStrip and self._stripStart() == shown:
            # The pill is already down and the strip is where the finger left
            # it: only the field has to say the new day.
            self.dayField.setDate(Date(self.day))
        else:
            self._fillDays()
        ui.relayout(self.choices)
        if self._stripStart() != self.mineFrom:
            self._readMine()
        else:
            self._loadSlots()

    def _dayStrip(self):
        first = self._stripStart()
        today = times.dayStart(System.currentTimeMillis())
        labels = []
        values = []
        for i in range(_DAYS_SHOWN):
            d = times.addDays(first, i)
            if d == today:
                labels.append(lang.tr("Today"))
            elif d == times.addDays(today, 1):
                labels.append(lang.tr("Tomorrow"))
            else:
                labels.append(times.shortDay(d))
            values.append(times.iso(d))

        def chosen(iso):
            for i in range(_DAYS_SHOWN):
                d = times.addDays(first, i)
                if times.iso(d) == iso:
                    self._pick(d, True)

        return ui.pills("day", labels, values, times.iso(self.day), chosen)

    def _offering(self):
        out = []
        for p in self.providers:
            if p.services() is not None and self.service.id() in p.services():
                out.append(p)
        return out

    def _readMine(self):
        start = self._stripStart()
        self.mineRead += 1
        read = self.mineRead
        self.mineFrom = start
        if not devicecalendar.canReadBusy() or not Preferences.get(_CHECK_CALENDAR, False):
            self.mine = []
            self._loadSlots()
            return

        def busy(found):
            # An answer that a later read has replaced -- the strip was left, or
            # the check was turned off -- is not the busy time to mark: the
            # later read brings its own.
            if read != self.mineRead:
                return
            self.mine = found
            self._loadSlots()

        devicecalendar.busy(None, start, times.addDays(start, _DAYS_SHOWN + 7), busy)

    def slotsChanged(self, changedService, changedDay):
        if self.service is None or (len(changedService) > 0 and changedService != self.service.id()):
            return
        if len(changedDay) > 0 and self.view == _DAY and changedDay != times.iso(self.day):
            return
        self._loadSlots()

    def _loadSlots(self):
        if self.service is None:
            return
        self.slots.removeAll()
        self.slots.add(Skeleton(3, "SvSkeleton"))
        ui.relayout(self.slots)
        if self.view == _WEEK:
            who = [] if len(self.provider) == 0 else [self.provider]
            api.business().findTime(FindTimeRequestDto(self.service.id(), self.location, times.iso(self.day), 7, who),
                                    Net.to(self._showWeek, ui.failed(self.slots, self._loadSlots)))
        else:
            api.business().slots(self.service.id(), self.location, times.iso(self.day), self.provider,
                                 Net.to(self._showDay, ui.failed(self.slots, self._loadSlots)))

    def _showDay(self, answer):
        from slate.client import waitlistform
        self.slots.removeAll()
        if len(answer.slots()) == 0:
            self.slots.add(ui.empty(FontImage.MATERIAL_EVENT_BUSY, "Nothing free that day",
                                    reasons.say(answer.emptyReason())))
            if self.moving is None:
                self.slots.add(ui.secondary("Tell me if a time frees up", "waitlist-join",
                                            lambda e: waitlistform.join(self.form, self.service, self.provider,
                                                                        self.day)))

            def toWeek(e):
                self.view = _WEEK
                self._loadSlots()

            self.slots.add(ui.link("Look at the whole week", "to-week", toWeek))
        else:
            self.slots.add(self._grid(answer.slots()))
        ui.relayout(self.slots)

    def _showWeek(self, answer):
        self.slots.removeAll()
        if len(answer.slots()) == 0:
            self.slots.add(ui.empty(FontImage.MATERIAL_EVENT_BUSY, "Nothing free that week",
                                    "Try another week, or anyone instead of one person."))
        sameDay = []
        current = ""
        found = list(answer.slots())
        for i in range(len(found) + 1):
            s = found[i] if i < len(found) else None
            d = "" if s is None else times.iso(s.start())
            if s is None or d != current:
                if sameDay:
                    self.slots.add(ui.label(ui.weekday(sameDay[0].start()), "SvSection"))
                    self.slots.add(self._grid(sameDay))
                    sameDay = []
                current = d
            if s is not None:
                sameDay.append(s)
        ui.relayout(self.slots)

    def _grid(self, lst):
        # As many as fit the room the times really have: beside the summary on a
        # wide window that is less than a column.
        room = min(self.slots.getWidth(), layouts.column()) if self.slots.getWidth() > 0 else layouts.column()
        columns = layouts.columns(room, 18.0, 6)
        grid = Container(GridLayout(max(1, (len(lst) + columns - 1) // columns), columns))
        grid.setUIID("SvSlotGrid")
        for s in lst:
            grid.add(self._slot(s))
        return grid

    def _slot(self, s):
        clash = devicecalendar.clashes(self.mine, s.start(), s.end())
        b = Button(times.clock(s.start()), "SvSlotClash" if clash else "SvSlot")
        b.setName("slot-" + times.clock(s.start()).replace(":", "-"))
        spoken = times.clock(s.start())
        if s.providerNames() is not None and len(s.providerNames()) > 0 and len(self.provider) == 0:
            spoken += ", " + s.providerNames()[0]
        if clash:
            spoken += ", " + lang.tr("clashes with your calendar")
            b.setMaterialIcon(FontImage.MATERIAL_WARNING, 2.6)
        if s.seatsLeft() > 1:
            spoken += ", " + lang.tr("{0} places left", str(s.seatsLeft()))
        b.setAccessibilityText(spoken)
        b.addActionListener(lambda e: self._take(s))
        return b

    def _take(self, s):
        from slate.client import appointmentform, confirmform
        who = [self.provider] if len(self.provider) > 0 else list(s.providers())
        if self.moving is not None:
            def moved(m):
                telemetry.rescheduled()
                reminders.changed(m)
                appointmentform.show(self.form, m)

            api.appointments().reschedule(self.moving.id(), RescheduleDto(s.start(), who),
                                          Net.to(moved, self._refused))
            return

        def held(h):
            if self.summary is None:
                confirmform.show(self.form, h, self.service)
                return
            if self.open is not None:
                self.open.letGo()
            self.open = confirmform.beside(self.form, self.summary, h, self.service)

        api.appointments().hold(HoldRequestDto(self.service.id(), self.location, s.start(), who),
                                Net.to(held, self._refused))

    def _refused(self, status, message):
        ui.fail(status, message)
        self._loadSlots()


def show(previous, service):
    BookForm(previous, service, None).load()


def reschedule(previous, a):
    book = BookForm(previous, None, a)
    book.provider = appointments.providerRef(a)
    book.day = times.dayStart(a.start())
    book.load()
