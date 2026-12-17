"""Online play: the battle royale and private tables with friends.

One ``TableSocket`` carries the whole visit. It opens with a ticket from the
REST API, then the server speaks in frames: ``lobby`` while the royale fills,
``room`` while a private table gathers, ``start`` when the cards come out,
``state`` for every change at the table, ``chat`` and ``emote`` from the
people there, and ``finished`` with your place. Every frame arrives on the
EDT, and this module sends each to whichever screen is showing."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Form, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, LayeredLayout
from java.com.codenameone.examples.tells.api import InviteDto

from tells.net import api, session
from tells.net import tablesocket as ts
from tells.net.tablesocket import TableSocket
from tells.net.voice import Voice
from tells.net import voice as voicemod
from tells.play import sfx, venue
from tells.play import tableview as tv
from tells.play.hud import Hud
from tells.play.onlinedriver import OnlineDriver
from tells.play.tableview import TableView
from tells.ui import ui
from tells.ui.playform import ActionBar

# The throwables, by the id the server relays, and the splat colors.
EMOTES = ["tomato", "chicken", "rose"]
_EMOTE_COLORS = [0xe5484d, 0xf2c94c, 0xd96aa7]


def royale():
    """Queues for the next battle royale."""
    _Online(True, None).connect()


def friends(code):
    """A private table: joins ``code``, or with none offers to open one."""
    _Online(False, code).connect()


def ordinal(n):
    mod = n % 100
    if 11 <= mod <= 13:
        suffix = "th"
    elif n % 10 == 1:
        suffix = "st"
    elif n % 10 == 2:
        suffix = "nd"
    elif n % 10 == 3:
        suffix = "rd"
    else:
        suffix = "th"
    return str(n) + suffix


class _Online:
    """The socket's listener for one visit."""

    def __init__(self, royale, joinCode):
        self.royale = royale
        self._joinCode = joinCode
        self.socket = TableSocket(self)
        # Voice with the people at the table, handshaken over the same socket.
        self.voice = Voice(lambda seat, kind, data: self.socket.send("signal", "seat", seat, "kind", kind,
                                                                     "data", data))
        self._waiting = None
        self._people = None
        self._status = None
        self._hostTools = None
        self._table = None
        self.leaving = False

    def connect(self):
        self._showWaiting()

        def failed(status, message):
            from tells.ui import nav
            ui.failed(status, message)
            nav.home()
        api.play().ticket(Net.to(lambda t: ui.later(lambda: self.socket.open(t.ticket())), failed))

    # ---- the waiting room ---------------------------------------------------

    def _showWaiting(self):
        royale = self.royale
        self._waiting = ui.form("Battle royale" if royale else "Private table", "online")
        ui.back(self._waiting, self.leave)
        sheet = Container(BoxLayout.y(), "Sheet")
        sheet.add(Label("BATTLE ROYALE" if royale else "PRIVATE TABLE", "Eyebrow"))
        sheet.add(Label("Finding a table" if royale else "Your table", "SheetTitle"))
        self._status = SpanLabel("Connecting...", "SheetNote")
        self._status.setName("onlineStatus")
        self._status.setTextBlockAlign(Component.CENTER)
        sheet.add(self._status)
        self._people = Container(BoxLayout.y())
        self._people.setName("people")
        sheet.add(self._people)
        self._hostTools = Container(BoxLayout.y())
        sheet.add(self._hostTools)
        if not royale and self._joinCode is None:
            opn = Button("Open a table", "SheetPrimary")
            opn.setName("openTable")
            opn.addActionListener(lambda e: self.socket.send("open"))
            code = TextField("", "Table code", 8, TextField.ANY)
            code.setName("tableCode")
            code.setUIID("TextField")
            join = Button("Join", "SheetSecondary")
            join.setName("joinTable")

            def doJoin(e):
                c = code.getText().strip()
                if len(c) > 0:
                    self.socket.send("join", "code", c)
            join.addActionListener(doJoin)
            self._hostTools.add(opn).add(Label("or join a friend's", "StatLabel")).add(code).add(join)
            # Nothing can be sent until the server says ready: a tap before
            # then went nowhere, and the sheet waited for a code forever.
            opn.setEnabled(False)
            join.setEnabled(False)
        self._waiting.add(sheet)
        self._waiting.show()

    def _lobby(self, f):
        names = ts.list_(f.get("players"))
        left = ts.num(f.get("startsIn"))
        self._status.setText(str(len(names)) + " of " + str(ts.num(f.get("field")))
                             + ("  -  bots fill in " + str(max(1, (left + 999) // 1000)) + "s" if left > 0 else ""))
        self._listPeople(names)

    def _room(self, f):
        code = ts.str_(f.get("code"))
        host = ts.bool_(f.get("host"))
        self._listPeople(ts.list_(f.get("players")))
        self._status.setText("Share the code. Bots take the empty seats." if host else "Waiting for the host to deal")
        tools = self._hostTools
        tools.removeAll()
        big = Label(code, "RoomCode")
        big.setName("roomCode")
        tools.add(FlowLayout.encloseCenter(big))
        tools.add(FlowLayout.encloseCenter(Label("TABLE CODE", "StatLabel")))
        if host:
            start = Button("Deal the cards", "SheetPrimary")
            start.setName("startTable")
            start.addActionListener(lambda e: self.socket.send("start"))
            invite = Button("Invite friends", "SheetSecondary")
            invite.setName("inviteFriends")
            invite.addActionListener(lambda e: self._invite(code))
            tools.add(start).add(invite)
        self._waiting.revalidate()

    def _listPeople(self, names):
        self._people.removeAll()
        for n in names:
            self._people.add(Label(ts.str_(n), "StatRow"))
        self._waiting.revalidate()

    def _invite(self, code):
        """Pushes the code to every friend; each gets a notification that
        opens this table."""
        def got(rows):
            def show():
                if rows is None or rows.isEmpty():
                    ui.toast("Add friends first, from the lobby")
                    return
                for i in range(rows.size()):
                    friend = rows.get(i)
                    api.play().invite(InviteDto(friend.username(), code), Net.to(lambda sent: None, ui.failed))
                n = rows.size()
                ui.toast("Invited " + str(n) + (" friend" if n == 1 else " friends"))
            ui.later(show)
        api.friends().friends(Net.to(got, ui.failed))

    def leave(self):
        from tells.ui import nav
        self.leaving = True
        self.voice.close()
        if self._table is not None:
            self._table.view.stop()
        self.socket.close()
        nav.home()

    # ---- frames ---------------------------------------------------------------

    def _ensureTable(self):
        if self._table is None:
            self._table = _Table(self)
            self._table.show()
        return self._table

    def frame(self, f):
        kind = ts.str_(f.get("type"))
        if kind == "ready":
            if self.royale:
                self.socket.send("queue")
            elif self._joinCode is not None:
                self.socket.send("join", "code", self._joinCode)
            else:
                self._status.setText("Open a table, or join one with its code")
                tools = self._hostTools
                for i in range(tools.getComponentCount()):
                    tools.getComponentAt(i).setEnabled(True)
                # The note was laid out for "Connecting..."; without this
                # the longer text is cut to its first line's width.
                self._waiting.revalidate()
        elif kind == "lobby":
            self._lobby(f)
        elif kind == "room":
            self._room(f)
        elif kind == "start":
            self._ensureTable()
        elif kind == "state" or kind == "moved":
            t = self._ensureTable()
            if kind == "state":
                t.driver.state(f)
                t.top()
                # The first frame says which seat is ours; voice can start.
                self.voice.start(t.driver.serverSeat(0))
        elif kind == "signal":
            self.voice.signal(ts.num(f.get("seat")), ts.str_(f.get("kind")), ts.str_(f.get("data")))
        elif kind == "chat":
            if self._table is not None:
                seat = self._table.driver.viewSeat(ts.num(f.get("seat")))
                if seat >= 0:
                    self._table.view.speak(seat, ts.str_(f.get("text")))
        elif kind == "emote":
            if self._table is not None:
                self._table.emote(f)
        elif kind == "finished":
            if self._table is not None:
                self._table.finished(ts.num(f.get("place")), ts.num(f.get("field")), ts.num(f.get("coins")))
        elif kind == "error":
            ui.toast(ts.str_(f.get("message")))

    def closed(self, why):
        from tells.ui import nav
        if self.leaving:
            return
        self.voice.close()
        ui.toast("Lost the table" + ("" if why is None or len(why) == 0 else ": " + why))
        if self._table is not None:
            self._table.view.stop()
        nav.home()


class _Table(Form):
    """The table online: the same view and HUD as a game on the phone, the
    server's frames driving them, a row of quick lines and throwables. The
    form is the online driver's screen."""

    def __init__(self, online):
        super().__init__(BorderLayout())
        self._online = online
        royale = online.royale
        socket = online.socket
        self.setName("onlinePlay")
        self.setUIID("Form")
        self.setScrollable(False)
        self.getToolbar().setVisible(False)
        me = ui.me()
        self.view = TableView(venue.forMode(0, 3) if royale else venue.BACK_ROOM,
                              None if me is None else me.cardBack())
        self.hud = Hud(self.view)
        self.driver = OnlineDriver(self.view, self)
        hud = self.hud
        self.view.setFrameListener(lambda: CN.callSerially(lambda: hud.repaint()))

        def send(type_, raiseTo):
            # The server takes the enum's own name, exactly.
            socket.send("act", "action", type_.name(), "amount", raiseTo)
            return True
        self._bar = ActionBar(send)
        exit_ = Button("", "HudButton")
        exit_.setName("leaveTable")
        FontImage.setMaterialIcon(exit_, FontImage.MATERIAL_CLOSE, 4.0)
        exit_.addActionListener(lambda e: online.leave())
        # Quick lines and throwables, as round icons: words would not fit six
        # across on a phone.
        talk = Container(FlowLayout(Component.CENTER))
        talk.setName("talk")
        lines = ["Nice hand", "Bluff!", "GG"]
        lineIcons = [FontImage.MATERIAL_THUMB_UP, FontImage.MATERIAL_VISIBILITY,
                     FontImage.MATERIAL_SENTIMENT_VERY_SATISFIED]
        for i in range(len(lines)):
            b = Button("", "HudButton")
            b.setName("say-" + str(i))
            FontImage.setMaterialIcon(b, lineIcons[i], 3.4)
            line = lines[i]
            b.addActionListener(lambda e, line=line: socket.send("chat", "text", line))
            talk.add(b)
        icons = [FontImage.MATERIAL_SPORTS_BASEBALL, FontImage.MATERIAL_EGG, FontImage.MATERIAL_LOCAL_FLORIST]
        for i in range(len(EMOTES)):
            eid = EMOTES[i]
            b = Button("", "HudButton")
            b.setName("emote-" + eid)
            FontImage.setMaterialIcon(b, icons[i], 3.4)
            b.addActionListener(lambda e, eid=eid: socket.send("emote", "id", eid, "at", self._target()))
            talk.add(b)
        self._layers = Container(LayeredLayout())
        self._layers.add(self.view).add(self.hud)
        corner = Container(FlowLayout(Component.RIGHT))
        if voicemod.available():
            mic = Button("", "HudButton")
            mic.setName("mic")
            FontImage.setMaterialIcon(mic, FontImage.MATERIAL_MIC, 4.0)

            def toggle(e):
                v = online.voice
                v.setMuted(not v.isMuted())
                FontImage.setMaterialIcon(mic, FontImage.MATERIAL_MIC_OFF if v.isMuted()
                                          else FontImage.MATERIAL_MIC, 4.0)
            mic.addActionListener(toggle)
            corner.add(mic)
        corner.add(exit_)
        self._layers.add(BorderLayout.north(corner))
        # The controls get their own band under the table rather than
        # floating over it: laid over the view they covered your own seat
        # plate, and the camera framed the table as if they were not there.
        self.add(BorderLayout.CENTER, self._layers)
        self._controls = ui.capped(BoxLayout.encloseY(self._bar, talk), 130)
        if CN.isDesktop():
            self._layers.add(BorderLayout.south(self._controls))
        else:
            self.add(BorderLayout.SOUTH, self._controls)
        self.hud.banner("Battle royale" if royale else "Private table")
        self.addShowListener(lambda e: self.view.start())

    def _target(self):
        """The server seat of whoever acted last, or the one across the
        table: someone to throw a tomato at."""
        for v in range(1, tv.SEATS):
            s = self.view.seats[v]
            if s.present and s.turn:
                return self.driver.serverSeat(v)
        return self.driver.serverSeat(3)

    def top(self):
        d = self.driver
        self.hud.setTop("Blinds " + str(d.smallBlind) + "/" + str(d.bigBlind)
                        + ("   " + str(d.left) + " of " + str(d.field) + " left" if self._online.royale else ""))

    def emote(self, f):
        eid = ts.str_(f.get("id"))
        color = _EMOTE_COLORS[0]
        for i in range(len(EMOTES)):
            if EMOTES[i] == eid:
                color = _EMOTE_COLORS[i]
        frm = self.driver.viewSeat(ts.num(f.get("seat")))
        at = self.driver.viewSeat(ts.num(f.get("at")))
        if frm >= 0 and at >= 0:
            self.view.splat(frm, at, color)

    # ---- the driver's screen -----------------------------------------------

    def yourTurn(self, toCall, canRaise, minRaise, maxRaise, pot, stack, already):
        self._bar.show(toCall, canRaise, minRaise, maxRaise, pot, stack, already)
        sfx.play(sfx.CHIP)

    def notYourTurn(self):
        self._bar.hide()

    def finished(self, place, field, coins):
        online = self._online
        isRoyale = online.royale
        self._bar.hide()
        card = Container(BoxLayout.y(), "Sheet")
        card.add(Label("BATTLE ROYALE" if isRoyale else "PRIVATE TABLE", "Eyebrow"))
        card.add(Label("Last one standing" if place == 1 else "Out in " + ordinal(place), "SheetTitle"))
        card.add(Label("#" + str(place), "ResultNumber"))
        card.add(Label("of " + str(field), "ResultUnit"))
        pill = Label("+" + str(coins) + " coins" if coins > 0 else "No coins this time",
                     "DeltaUp" if coins > 0 else "DeltaEven")
        card.add(FlowLayout.encloseCenter(pill))
        note = SpanLabel("Every chip at the table is yours." if place == 1
                         else "The table plays on without you.", "SheetNote")
        note.setTextBlockAlign(Component.CENTER)
        card.add(note)
        again = Button("Queue again" if isRoyale else "Back to the room", "SheetPrimary")
        again.setName("again")

        def doAgain(e):
            online.leaving = True
            online.voice.close()
            self.view.stop()
            online.socket.close()
            if isRoyale:
                royale()
            else:
                friends(None)
        again.addActionListener(doAgain)
        home = Button("Back to lobby", "SheetLink")
        home.setName("menuFromResult")
        home.addActionListener(lambda e: online.leave())
        card.add(again).add(home)
        if not CN.isDesktop() and self._controls is not None:
            # The game is over: the result sheet gets the bar's band too.
            self._controls.setHidden(True)
            self.revalidate()
        scrim = Container(BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER), "Scrim")
        scrim.add(BorderLayout.CENTER, card)
        self._layers.add(scrim)
        self._layers.revalidate()
        card.setY(card.getY() + CN.convertToPixels(24.0))
        scrim.animateLayout(380)
        session.refreshUser(lambda: None, lambda s, m: None)
