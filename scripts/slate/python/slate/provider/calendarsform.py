"""Calendars the provider connects so that their busy times keep clients away."""
from java.com.codename1.appkit import Net
from java.com.codename1.calendar import CalendarAccess
from java.com.codename1.io import Util
from java.com.codename1.ui import BrowserComponent, CheckBox, CN, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.slate.api import ConnectCalendarDto

from slate import telemetry
from slate.calendar import devicecalendar
from slate.net import api, session
from slate.provider import devicesync
from slate.ui import lang, layouts, ui

_GOOGLE = "GOOGLE"
_MICROSOFT = "MICROSOFT"


def parameter(url, name):
    query = url.find("?")
    rest = "" if query < 0 else url[query + 1:]
    for pair in rest.split("&"):
        if pair.startswith(name + "="):
            return Util.decode(pair[len(name) + 1:], "UTF-8", True)
    return ""


class CalendarsForm:
    def __init__(self, previous):
        self.form = ui.form("Calendars", "Calendars")
        self.page = ui.page()
        self.links = Container(BoxLayout.y())
        self.config = None
        ui.back(self.form, previous)
        self.links.setName("links")
        self.page.add(ui.text(lang.tr("Time that is busy in a connected calendar cannot be booked. "
                                      "Only when you are busy is shared, never what the time is for."), "SvText"))
        self.page.add(self.links)
        ui.section(self.page, "Connect")
        if devicecalendar.canReadBusy():
            self.page.add(ui.secondary("This phone's calendars", "connect-device", lambda e: self._device()))
        self.page.add(ui.secondary("Google Calendar", "connect-google", lambda e: self._oauth(_GOOGLE)))
        self.page.add(ui.secondary("Microsoft Outlook", "connect-microsoft", lambda e: self._oauth(_MICROSOFT)))
        self.page.add(ui.secondary("A calendar address (ICS)", "connect-ics", lambda e: self._ics()))
        layouts.broaden(self.page)
        self.form.add(BorderLayout.CENTER, self.page)
        api.provider().calendarConfig(Net.to(self._setConfig, ui.fail))
        self.load()

    def _setConfig(self, c):
        self.config = c

    def load(self):
        api.provider().calendars(Net.to(self._show, ui.fail))

    def _show(self, connected):
        self.links.removeAll()
        if len(connected) == 0:
            self.links.add(ui.empty(FontImage.MATERIAL_SYNC_DISABLED, "Nothing connected",
                                    "Connect a calendar below and its busy times keep clients away."))
        for l in connected:
            if l.lastError() is not None and len(l.lastError()) > 0:
                detail = l.lastError()
            elif l.lastSyncedAt() > 0:
                detail = lang.tr("Read {0}", ui.when(l.lastSyncedAt()))
            else:
                detail = lang.tr("Not read yet")
            actions = Container(BoxLayout.x())
            actions.add(ui.link("Read now", "sync-" + str(l.id()), lambda e, l=l: self._sync(l)))
            actions.add(ui.link("Remove", "disconnect-" + str(l.id()), lambda e, l=l: self._disconnect(l)))
            self.links.add(ui.row(FontImage.MATERIAL_EVENT_NOTE, l.label(), detail, actions))
        ui.relayout(self.page)

    def _sync(self, l):
        if l.serverSync():
            api.provider().sync(l.id(), Net.to(lambda done: self.load(), ui.fail))
        else:
            devicesync.upload()
            ui.say("Busy times sent")

    def _disconnect(self, l):
        def gone(x):
            if not l.serverSync():
                devicesync.forget()
            self.load()

        api.provider().disconnect(l.id(), Net.to(gone, ui.fail))

    def _device(self):
        def authorized(ok):
            if not ok:
                ui.say("Calendar access is off. It can be turned on in Settings.")
                return
            devicecalendar.calendars(self._pick)

        devicecalendar.authorize(CalendarAccess.EVENTS_READ_ONLY, authorized)

    def _pick(self, calendars):
        choose = ui.form("This phone", "DeviceCalendars")
        ui.back(choose, self.form)
        lst = ui.page()
        boxes = []
        for i, c in enumerate(calendars):
            box = CheckBox.createToggle(c.getName())
            box.setUIID("SvCheck")
            box.setName("calendar-" + str(i))
            box.setSelected(True)
            boxes.append(box)
            lst.add(box)

        def use(e):
            chosen = ",".join(calendars[i].getId() for i, b in enumerate(boxes) if b.isSelected())

            def linked(link):
                telemetry.calendarConnected("DEVICE")
                devicesync.start(link.id(), chosen)
                self.form.showBack()
                self.load()

            api.provider().connect(ConnectCalendarDto("DEVICE", lang.tr("This phone"), "", "", chosen, ""),
                                   Net.to(linked, ui.fail))

        lst.add(ui.primary("Use these calendars", "use", use))
        layouts.broaden(lst)
        choose.add(BorderLayout.CENTER, lst)
        choose.show()

    def _oauth(self, kind):
        if self.config is None:
            clientId = ""
        elif kind == _GOOGLE:
            clientId = self.config.googleClientId()
        else:
            clientId = self.config.microsoftClientId()
        if clientId is None or len(clientId) == 0:
            # No client set up: a development server simulates the account.
            self._connect(kind, "demo", "")
            return
        redirect = session.serverUrl() + "/oauth/calendar"
        if kind == _GOOGLE:
            url = ("https://accounts.google.com/o/oauth2/v2/auth?access_type=offline&prompt=consent"
                   + "&scope=" + Util.encodeUrl("https://www.googleapis.com/auth/calendar.freebusy"))
        else:
            url = ("https://login.microsoftonline.com/common/oauth2/v2.0/authorize?scope="
                   + Util.encodeUrl("offline_access Calendars.ReadBasic"))
        url = (url + "&response_type=code&client_id=" + Util.encodeUrl(clientId)
               + "&redirect_uri=" + Util.encodeUrl(redirect))
        sign = ui.form("Google" if kind == _GOOGLE else "Microsoft", "OAuth")
        ui.back(sign, self.form)
        browser = BrowserComponent()

        def navigated(nxt):
            if not nxt.startswith(redirect):
                return True
            code = parameter(nxt, "code")

            def back():
                self.form.showBack()
                if len(code) == 0:
                    ui.say("The sign-in was cancelled")
                else:
                    self._connect(kind, code, redirect)

            CN.callSerially(back)
            return False

        browser.setBrowserNavigationCallback(navigated)
        browser.setURL(url)
        sign.add(BorderLayout.CENTER, browser)
        sign.show()

    def _ics(self):
        ask = ui.form("Calendar address", "Ics")
        ui.back(ask, self.form)
        p = ui.page()
        p.add(ui.text(lang.tr("Most calendars can publish a private address ending in .ics. "
                              "The server reads it every few minutes."), "SvText"))
        url = ui.field(p, "Address", "ics-url", "https://...")

        def connect(e):
            self.form.showBack()
            self._connect("ICS", url.getText().strip(), "")

        p.add(ui.primary("Connect", "ics-connect", connect))
        layouts.broaden(p)
        ask.add(BorderLayout.CENTER, p)
        ask.show()

    def _connect(self, kind, credential, redirect):
        def linked(link):
            telemetry.calendarConnected(kind)
            self.load()

        api.provider().connect(ConnectCalendarDto(kind, "", credential, redirect, "", ""), Net.to(linked, ui.fail))


def show(previous):
    CalendarsForm(previous).form.show()
