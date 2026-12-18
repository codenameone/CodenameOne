"""The client's home: what is coming up, and what can be booked."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.slate.api import BusinessDto

from slate.client import appointments, times
from slate.live import livechannel
from slate.net import api, session
from slate.ui import layouts, lang, nav, ui
from slate.ui.menu import Menu

_business = None


def business():
    if _business is None:
        return BusinessDto("Slate", "", "", "UTC", "", "Provider", "Providers", "Client", "Service", "Resource",
                           "#db3416")
    return _business


def setBusiness(read):
    global _business
    _business = read


def _first(name):
    if name is None:
        return ""
    space = name.find(" ")
    return name[:space] if space > 0 else name


class ClientForm(livechannel.Adapter):
    def __init__(self):
        super().__init__()
        self._form = ui.home("Client")
        self.menu = Menu(self._form, nav.CLIENT)
        self.next = ui.card()
        self.services = Container(BoxLayout.y())

    def form(self):
        return self._form

    def start(self):
        from slate.client import appointmentsform, bookform, waitlistform
        from slate.ui import settingsform
        f = self._form
        self.menu.item(FontImage.MATERIAL_HOME, "Home", "home", lambda: f.showBack())
        self.menu.item(FontImage.MATERIAL_EVENT_AVAILABLE, "Book", "book", lambda: bookform.show(f, None))
        self.menu.item(FontImage.MATERIAL_VIEW_AGENDA, "My appointments", "appointments",
                       lambda: appointmentsform.show(f))
        self.menu.item(FontImage.MATERIAL_HOURGLASS_EMPTY, "Waitlist", "waitlist", lambda: waitlistform.show(f))
        user = session.user()
        bar = Container(BorderLayout())
        bar.setUIID("SvHomeBar")
        bar.add(BorderLayout.WEST, self.menu.flatButton())
        bar.add(BorderLayout.CENTER, ui.label(lang.tr("Hello, {0}", "" if user is None else _first(user.displayName())),
                                              "SvTitle"))
        bar.add(BorderLayout.EAST, ui.flat(FontImage.MATERIAL_VIEW_AGENDA, "My appointments", "home-appointments",
                                           lambda e: appointmentsform.show(f)))
        page = ui.page()
        page.setName("home")
        self.next.setName("next")
        self.services.setName("services")
        # Side by side on a wide window: what is coming up on the left, what can
        # be booked on the right, both in view at once.
        left, right = layouts.halves(page)
        if layouts.wide():
            layouts.broaden(page)
        left.add(self.next)
        left.add(ui.primary("Book an appointment", "home-book", lambda e: bookform.show(f, None)))
        ui.section(right, "What you can book")
        right.add(self.services)
        left.add(ui.link("Settings", "home-settings", lambda e: settingsform.show(f)))
        ui.pull(page, self._load)
        shell = Container(BorderLayout())
        shell.add(BorderLayout.NORTH, bar)
        shell.add(BorderLayout.CENTER, page)
        f.add(shell)
        self.menu.install()

        def shown(e):
            livechannel.listen(self)
            self._load()

        f.addShowListener(shown)

    def appointmentChanged(self, id, state):
        self._load()

    def _load(self):
        from slate.client import reminders
        api.business().business(Net.to(lambda b: setBusiness(b), ui.fail))
        api.appointments().upcoming(Net.to(self._showNext, ui.fail))
        api.business().services(Net.to(self._showServices, ui.fail))
        reminders.resumed()

    def _showNext(self, upcoming):
        from slate.client import appointmentform
        if not nav.isHome(self._form):
            return
        self.next.removeAll()
        first = None
        for a in upcoming:
            if a.state() != "HELD":
                first = a
                break
        if first is None:
            self.next.add(ui.empty(FontImage.MATERIAL_EVENT, "Nothing booked",
                                   "Pick a service below and see when it is free."))
        else:
            shown = first
            self.next.add(ui.label("Next appointment", "SvCaption"))
            self.next.add(ui.label(shown.serviceName(), "SvHeading"))
            self.next.add(ui.text(ui.weekday(shown.start()) + ui.DOT + times.clock(shown.start())
                                  + ui.DOT + appointments.with_(shown), "SvText"))
            self.next.add(ui.link("Details", "next-details", lambda e: appointmentform.show(self._form, shown)))
        ui.relayout(self.next)

    def _showServices(self, lst):
        from slate.client import bookform
        if not nav.isHome(self._form):
            return
        self.services.removeAll()
        for s in lst:
            detail = times.length(s.minutes()) + ui.DOT + ui.money(s.priceCents(), s.currency())
            if s.capacity() > 1:
                detail += ui.DOT + lang.tr("Group of {0}", str(s.capacity()))
            if s.online():
                detail += ui.DOT + lang.tr("Online")
            self.services.add(ui.tap(ui.row(FontImage.MATERIAL_SPA, s.name(), detail, None), "service-" + str(s.id()),
                                     lambda e, s=s: bookform.show(self._form, s)))
        ui.relayout(self.services)
