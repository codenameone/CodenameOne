"""Getting into a live race: quick match, hosting or joining a party, or
watching one. The lobby holds the game link until the race starts, then
hands it to the race driver."""
from java.com.codename1.components import InfiniteProgress, ShareButton, SpanLabel
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, Display, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.dash.api import GameProtocol
from java.com.codenameone.examples.dash.rules import Content, Json

from dash.engage import telemetry
from dash.net import api, gamelink, session
from dash.ui import nav, ui


def quick(level=None):
    l = Content.CAUSEWAY if level is None else level
    r = _Lobby('{"type":"' + GameProtocol.QUICK + '","level":' + Json.write(l) + '}', False)
    r.level = l
    r.waiting("Finding runners")


def host(level=None, crew=None):
    l = Content.CAUSEWAY if level is None else level
    r = _Lobby('{"type":"' + GameProtocol.HOST + '","level":' + Json.write(l)
               + ("" if crew is None else ',"crew":' + Json.write(crew)) + '}', False)
    r.level = l
    r.host = True
    r.party("Your party")


def join(code):
    _Lobby('{"type":"' + GameProtocol.JOIN + '","code":' + Json.write(code) + '}', False).party("Joining the party")


def spectate(raceId):
    _Lobby('{"type":"' + GameProtocol.SPECTATE + '","race":' + Json.write(raceId) + '}', True).waiting("Connecting")


def enterCode():
    f = ui.form("Join a party", "joinParty")
    ui.back(f, nav.home)
    field = TextField("", "Party code", 12, TextField.ANY)
    field.setName("partyCode")
    f.add(field)

    def go(e):
        if field.getText().strip():
            join(field.getText().strip().upper())

    f.add(ui.primary("Join", "joinButton", go))
    f.show()


class _Lobby:
    def __init__(self, hello, spectator):
        self._hello = hello
        self._spectator = spectator
        self._link = None
        self._driver = None
        self._cancelled = False
        self._form = None
        self._share = None
        self._members = Container(BoxLayout.y())
        self._chat = Container(BoxLayout.y())
        self._page = None
        self._code = Label("", "ChallengeCode")
        self._url = Label("", "ChallengeUrl")
        self.host = False
        self.level = Content.CAUSEWAY
        self._names = []
        self._players = []
        self._talking = []
        self._mutedPeers = set()

    def _open(self):
        self._link = gamelink.open(self.message, self.closed)

    def waiting(self, title):
        form = ui.form(title, "lobby")
        self._form = form
        ui.back(form, self._cancel)
        form.setLayout(BoxLayout.yCenter())
        form.add(ui.centered(InfiniteProgress()))
        form.add(ui.secondary("Cancel", "cancel", lambda e: self._cancel()))
        form.show()
        self._open()

    def party(self, title):
        from dash.run import voice
        form = ui.form(title, "party")
        self._form = form
        form.setLayout(BorderLayout())
        ui.back(form, self._cancel)
        top = ui.column()
        top.add(ui.label("Party code", "SectionTitle"))
        self._code.setName("partyCode")
        top.add(ui.centered(self._code))
        top.add(self._url)
        share = ShareButton()
        self._share = share
        share.setText("Invite friends")
        share.setUIID("PrimaryButton")
        share.setName("shareParty")
        share.addActionListener(lambda e: telemetry.challengeShared())
        share.setMaterialIcon(FontImage.MATERIAL_SHARE)

        def copyLink(e):
            Display.getInstance().copyToClipboard(self._url.getText())
            ui.toast("Copied")

        copy = ui.secondary("Copy the link", "copyParty", copyLink)
        top.add(share)
        top.add(copy)
        below = ui.column()
        below.add(ui.label("Runners", "SectionTitle"))
        self._members.setName("members")
        below.add(self._members)
        self._chat.setName("chat")
        below.add(self._chat)
        page = BoxLayout.encloseY(ui.centeredColumn(below))
        self._page = page
        page.setScrollableY(True)
        form.add(BorderLayout.NORTH, ui.centeredColumn(top))
        form.add(BorderLayout.CENTER, page)

        say = TextField("", "Say something", 40, TextField.ANY)
        say.setName("chatField")

        def said(e):
            t = say.getText().strip()
            if t and self._link is not None:
                self._link.send('{"type":"' + GameProtocol.CHAT + '","text":' + Json.write(t) + '}')
                say.setText("")

        say.setDoneListener(said)
        mic = ui.button("", "HudButton", "mic", None)
        mic.setMaterialIcon(FontImage.MATERIAL_MIC)
        mic.setEnabled(voice.available())

        def toggleMic(e):
            v = voice.current()
            if v is not None:
                v.setMuted(not v.isMuted())
                mic.setMaterialIcon(FontImage.MATERIAL_MIC_OFF if v.isMuted() else FontImage.MATERIAL_MIC)

        mic.addActionListener(toggleMic)
        sayRow = Container(BorderLayout())
        sayRow.setUIID("LobbySay")
        sayRow.add(BorderLayout.CENTER, say)
        sayRow.add(BorderLayout.EAST, mic)
        leave = ui.secondary("Leave", "cancel", lambda e: self._cancel())
        if self.host:
            go = ui.primary("Start", "goButton", lambda e: self._link.send(
                '{"type":"' + GameProtocol.GO + '","level":' + Json.write(self.level) + '}'))
            actions = ui.row(leave, go)
        else:
            actions = ui.row(leave)
        bottom = ui.centeredColumn(ui.column(sayRow, actions))
        bottom.setSafeArea(True)
        form.add(BorderLayout.SOUTH, bottom)
        form.show()
        self._open()

    def _cancel(self):
        from dash.run import voice
        self._cancelled = True
        voice.stop()
        if self._link is not None:
            self._link.send('{"type":"' + GameProtocol.CANCEL + '"}')
            self._link.close()
        nav.home()

    def message(self, m):
        from dash.run import voice
        if self._cancelled:
            return
        kind = gamelink.text(m, "type")
        if kind == GameProtocol.READY:
            self._link.send(self._hello)
        elif kind == GameProtocol.PARTY:
            self._party(m)
        elif kind == GameProtocol.START and self._driver is None:
            self._start(m)
        elif kind == GameProtocol.VOICE:
            v = voice.current()
            if v is not None:
                v.signal(gamelink.text(m, "from"), gamelink.text(m, "data"))
        elif kind == GameProtocol.MUTE:
            v = voice.current()
            if v is not None:
                v.mutedBy(gamelink.text(m, "from"), m.get("on") is True)
        elif kind == GameProtocol.CHAT and self._driver is None:
            bubble = BoxLayout.encloseY(Label(gamelink.text(m, "from"), "ChatFrom"),
                                        SpanLabel(gamelink.text(m, "text"), "ChatLine"))
            bubble.setUIID("ChatBubble")
            self._chat.add(bubble)
            self._form.revalidate()
            self._page.scrollComponentToVisible(bubble)
        elif kind == GameProtocol.ERROR or kind == GameProtocol.KICKED:
            why = ("You were removed from the race." if kind == GameProtocol.KICKED
                   else gamelink.text(m, "message"))
            voice.stop()
            self._link.close()
            if self._driver is not None:
                self._driver.dispose()
            ui.toast(why)
            nav.home()
        elif self._driver is not None:
            self._driver.message(m)

    def _party(self, m):
        from dash.run import voice
        self._code.setText(gamelink.text(m, "code"))
        self._url.setText(gamelink.text(m, "url"))
        self.level = gamelink.text(m, "level")
        if self._share is not None:
            self._share.setTextToShare("Race me in Dash: " + self._url.getText())
        self._names = _strings(m.get("names"))
        self._players = _strings(m.get("players"))
        if voice.available() and voice.current() is None and session.user() is not None:
            voice.start(self._link, session.user().username()).setListener(self)
        if voice.current() is not None:
            voice.current().members(self._players)
        self._drawMembers()

    def _drawMembers(self):
        self._members.removeAll()
        user = session.user()
        for i, n in enumerate(self._names):
            u = self._players[i] if i < len(self._players) else ""
            me = user is not None and user.username() == u
            if me or u not in self._talking:
                state = ""
            else:
                state = "  (muted)" if u in self._mutedPeers else "  (voice)"
            l = Label(n + state, "LobbyMemberName")
            l.setMaterialIcon(FontImage.MATERIAL_DIRECTIONS_RUN)
            row = BorderLayout.center(l)
            row.setUIID("LobbyMember")
            if i == 0:
                row.add(BorderLayout.EAST, Label("HOST", "LobbyHostTag"))
            self._members.add(row)
        self._form.revalidateLater()

    def _start(self, m):
        from dash.run import levels
        ref = gamelink.text(m, "level")
        p = levels.resolve(ref)
        if p is not None:
            self._begin(p, m)
            return
        pack = levels.packOf(ref)
        if pack is None:
            ui.toast("This race's level is not in this version of the game.")
            self._cancel()
            return

        def got(dto):
            def go():
                levels.remember(dto.content())
                found = levels.resolve(ref)
                if found is None:
                    ui.toast("The race's level changed while it started.")
                    self._cancel()
                else:
                    self._begin(found, m)
            ui.later(go)

        api.forge().pack(pack, Net.to(got, lambda s, msg: ui.later(self._cancel)))

    def _begin(self, p, m):
        from dash.run import voice
        from dash.run.driver import RaceDriver
        from dash.ui import runform
        self._driver = RaceDriver(self._link, p, m, self._spectator)
        if voice.current() is not None:
            voice.current().members(_strings(m.get("players")))

        def done():
            voice.stop()
            nav.home()

        runform.race(self._driver, _strings(m.get("runners")), done)

    def closed(self, closeCode):
        from dash.run import voice
        if self._cancelled:
            return
        voice.stop()
        if self._driver is None:
            ui.toast("Could not reach the game server.")
            nav.home()

    def peers(self, connected):
        self._talking = list(connected)
        if self._driver is None and self._form is not None:
            self._drawMembers()

    def muted(self, username, on):
        if on:
            self._mutedPeers.add(username)
        else:
            self._mutedPeers.discard(username)
        if self._driver is None and self._form is not None:
            self._drawMembers()


def _strings(value):
    from dash.run.driver import strings
    return strings(value)
