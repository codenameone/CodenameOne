"""Promotion: broadcast a push to a segment, set the home spotlight, make
campaign invite links and see how invitations are doing."""
from java.com.codename1.appkit import Net
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import Container, Dialog, Display, Label
from java.com.codenameone.examples.dash.api import BroadcastDto, SpotlightDto
from java.java.util import Date

from dash.admin import desk
from dash.admin.conditions import index
from dash.engage import friends
from dash.net import api
from dash.ui import ui

_SEGMENTS = ["all", "lapsed", "new", "invited"]
_SEGMENT_NAMES = ["Everyone", "Away for a while", "Joined recently", "Came through an invite"]
SCREENS = ["", "shop", "forge", "friends", "runner", "race", "daily", "crews"]
SCREEN_NAMES = ["Home", "Shop", "Forge", "Friends", "Runner", "Quick race", "Daily run", "Crews"]


class PromoteTab:
    def __init__(self):
        self._col = desk.page()
        self._col.setName("promote")
        self._segment = _SEGMENTS[0]
        self._days = 7
        self._title = ""
        self._body = ""
        self._screen = ""
        self._campaign = ""
        self._spotText = ""
        self._spotPack = ""
        self._spotScreen = ""
        self._linkCampaign = "launch"

    def column(self):
        return self._col

    def refresh(self):
        api.admin().promote(Net.to(lambda p: ui.later(lambda: self._show(p)), ui.failed))

    def _show(self, p):
        col = self._col
        col.removeAll()
        self._broadcastComposer()
        if not p.broadcasts().isEmpty():
            col.add(desk.section("Sent"))
            col.add(desk.tableRow(True, "Title", "Campaign", "Players", "Sent"))
            fmt = SimpleDateFormat("MMM d, HH:mm")
            for b in p.broadcasts():
                col.add(desk.tableRow(False, b.title(), b.campaign(), str(b.targets()), fmt.format(Date(b.sentAt()))))
        self._spotlightEditor(p.spotlight())
        self._campaignLink()
        col.add(desk.section("Invitations"))
        col.add(desk.cards(4 if desk.wide() else 2,
                           desk.card("Players", str(p.players()), None),
                           desk.card("New this week", str(p.joinedThisWeek()), None),
                           desk.card("Invited", str(p.invited()), "joined through a link"),
                           desk.card("Played", str(p.invitedPlayed()), "of those, ran a race")))
        if not p.inviters().isEmpty():
            col.add(desk.tableRow(True, "Top inviters", "Joined", "Played"))
            for i in p.inviters():
                col.add(desk.tableRow(False, i.displayName(), str(i.joined()), str(i.played())))
        col.revalidate()

    def _broadcastComposer(self):
        col = self._col
        col.add(desk.section("Broadcast a push"))
        form = desk.panel()
        form.add(desk.field("To", desk.choice("promoteSegment", _SEGMENT_NAMES, index(_SEGMENTS, self._segment),
                                              lambda i: setattr(self, "_segment", _SEGMENTS[i]))))
        form.add(desk.field("Days", desk.number("promoteDays", self._days, lambda v: setattr(self, "_days", v))))
        form.add(desk.field("Title", desk.text("promoteTitle", self._title, "Season two is here", 60,
                                               lambda v: setattr(self, "_title", v))))
        form.add(desk.field("Message", desk.area("promoteBody", self._body, 200, lambda v: setattr(self, "_body", v))))
        form.add(desk.field("Opens", desk.choice("promoteScreen", SCREEN_NAMES, index(SCREENS, self._screen),
                                                 lambda i: setattr(self, "_screen", SCREENS[i]))))
        form.add(desk.field("Campaign", desk.text("promoteCampaign", self._campaign, "season-two", 40,
                                                  lambda v: setattr(self, "_campaign", v))))
        form.add(desk.help("Days counts back from today: how long a lapsed player has been away, or how "
                           "recently a new one joined. The campaign names this push in analytics. For a push that "
                           "goes out by itself whenever a player qualifies, make a pipeline."))

        def count(e):
            api.admin().audience(self._draft(), Net.to(
                lambda b: ui.later(lambda: ui.toast(str(b.targets()) + " players would get this")), ui.failed))

        form.add(desk.actions(desk.button("Count players", "promoteCount", count),
                              desk.primary("Send", "promoteSend", lambda e: self._send())))
        col.add(form)

    def _draft(self):
        return BroadcastDto(None, self._segment, self._days, self._title.strip(), self._body.strip(), self._screen,
                            self._campaign.strip(), 0, None, 0)

    def _send(self):
        b = self._draft()

        def counted(c):
            def ask():
                if not Dialog.show("Send push", 'Send "' + b.title() + '" to ' + str(c.targets()) + " players?",
                                   "Send", "Cancel"):
                    return

                def sent(s):
                    def done():
                        ui.toast("Sent to " + str(s.targets()) + " players")
                        self._title = ""
                        self._body = ""
                        self._campaign = ""
                        self.refresh()
                    ui.later(done)

                api.admin().broadcast(b, Net.to(sent, ui.failed))
            ui.later(ask)

        api.admin().audience(b, Net.to(counted, ui.failed))

    def _spotlightEditor(self, current):
        if current is not None:
            self._spotText = current.text() or ""
            self._spotPack = current.packId() or ""
            self._spotScreen = current.screen() or ""
        col = self._col
        col.add(desk.section("Home spotlight"))
        form = desk.panel()
        form.add(desk.field("Banner", desk.text("spotlightText", self._spotText, "", 140,
                                                lambda v: setattr(self, "_spotText", v))))
        form.add(desk.field("Forge pack", desk.text("spotlightPack", self._spotPack, "pack id", 40,
                                                    lambda v: setattr(self, "_spotPack", v))))
        form.add(desk.field("Opens", desk.choice("spotlightScreen", SCREEN_NAMES, index(SCREENS, self._spotScreen),
                                                 lambda i: setattr(self, "_spotScreen", SCREENS[i]))))
        form.add(desk.help("Shown at the top of every player's home screen. A pack id wins over the "
                           "screen. Save an empty banner to take it down."))

        def save(e):
            api.admin().spotlight(SpotlightDto(self._spotText.strip(), self._spotPack.strip(), self._spotScreen, 0),
                                  Net.to(lambda s: ui.later(lambda: ui.toast("Spotlight saved")), ui.failed))

        form.add(desk.actions(desk.primary("Save spotlight", "spotlightSave", save)))
        col.add(form)

    def _campaignLink(self):
        col = self._col
        col.add(desk.section("Campaign link"))
        form = desk.panel()
        form.add(desk.field("Campaign", desk.text("linkCampaign", self._linkCampaign, "launch", 40,
                                                  lambda v: setattr(self, "_linkCampaign", v))))
        form.add(desk.help("An invite link for an advert, a post or a newsletter. It opens the store for "
                           "anyone without the game, and the players it brings in are reported under its campaign."))
        shown = Container()
        form.add(shown)

        def make(e):
            name = self._linkCampaign.strip()
            if not name:
                ui.toast("Name the campaign first")
                return
            link = friends.campaignLink(name)
            Display.getInstance().copyToClipboard(link.getUrl())
            shown.removeAll()
            shown.add(desk.field("Link", Label(link.getUrl(), "DeskValue")))
            ui.toast("Link copied")
            col.revalidate()

        form.add(desk.actions(desk.primary("Make link", "linkMake", make)))
        col.add(form)
