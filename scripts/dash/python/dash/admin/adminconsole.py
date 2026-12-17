"""The admin console: reports, flags to review, players, live races, the
audit log, the Forge queue, queries, pipelines and promotion, as tabs down
the side on a wide screen and along the top on a phone."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CN, Command, Component, Container, Dialog, EncodedImage, FontImage, Form, Label, \
    Tabs, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.util import UITimer
from java.com.codename1.util import Base64
from java.com.codenameone.examples.dash.api import AdminActionDto, ForgeActionDto
from java.com.codenameone.examples.dash.rules.forge import AssetRef

from dash.admin import desk
from dash.admin.pipelinestab import PipelinesTab, blank
from dash.admin.promotetab import PromoteTab
from dash.admin.querytab import QueryTab
from dash.admin.reportstab import ReportsTab
from dash.engage import telemetry
from dash.net import api
from dash.ui import historyform, nav, ui

_POLL_MILLIS = 15000
_SIDE_MM = 42.0
_TABS = ["Overview", "Flags", "Players", "Live", "Audit", "Forge", "Query", "Pipelines", "Promote"]
_ICONS = [FontImage.MATERIAL_ANALYTICS, FontImage.MATERIAL_FLAG, FontImage.MATERIAL_PEOPLE,
          FontImage.MATERIAL_SPORTS_ESPORTS, FontImage.MATERIAL_HISTORY, FontImage.MATERIAL_BUILD,
          FontImage.MATERIAL_SEARCH, FontImage.MATERIAL_ALT_ROUTE, FontImage.MATERIAL_CAMPAIGN]

# Moderation actions, as the server names them.
WARN = "WARN"
MUTE = "MUTE"
UNMUTE = "UNMUTE"
SUSPEND = "SUSPEND"
BAN = "BAN"
UNBAN = "UNBAN"
RESET_TROPHIES = "RESET_TROPHIES"
REVOKE_ITEMS = "REVOKE_ITEMS"
_AUTO_FLAG = "AUTO"

_knownFlags = -1


def show():
    AdminConsole()._build()


def _status(p):
    words = [w for w, on in (("suspended", p.suspended()), ("muted", p.muted()), ("flagged", p.flagged()),
                             ("admin", p.admin())) if on]
    return " ".join(words) if words else "in good standing"


def _section(page, title, count):
    page.add(desk.section(title + " (" + str(count) + ")"))


class AdminConsole:
    def __init__(self):
        self._form = Form("Dash console", BorderLayout())
        self._overview = ReportsTab()
        self._flags = desk.page()
        self._players = desk.page()
        self._live = desk.page()
        self._audit = desk.page()
        self._forge = desk.page()
        self._query = QueryTab(self)
        self._pipelines = PipelinesTab()
        self._promote = PromoteTab()
        self._tabs = None

    def _build(self):
        form = self._form
        form.setName("admin")
        form.setUIID("DeskForm")
        form.getToolbar().setUIID("DeskToolbar")
        form.getToolbar().getTitleComponent().setUIID("DeskTitle")
        form.setScrollableY(False)
        telemetry.screen("admin")
        form.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_SPORTS_ESPORTS, lambda e: nav.home())
        tabs = Tabs()
        self._tabs = tabs
        tabs.setUIID("DeskTabs")
        tabs.setTabUIID("DeskTab")
        tabs.getTabsContainer().setUIID("DeskSide")
        tabs.setName("adminTabs")
        pages = [self._overview.page(), self._flags, self._playersTab(), self._live, self._audit, self._forge,
                 self._query.page(), self._pipelines.page(), self._promote.column()]
        selected = UIManager.getInstance().getComponentSelectedStyle("DeskTab")
        for i, title in enumerate(_TABS):
            tabs.addTab(title, FontImage.createMaterial(_ICONS[i], "DeskTab", 3.2), pages[i])
            tabs.setTabSelectedIcon(i, FontImage.createMaterial(_ICONS[i], selected, 3.2))
        if desk.wide():
            tabs.setTabPlacement(Component.LEFT)
            tabs.setTabTextPosition(Component.RIGHT)
            side = tabs.getTabsContainer()
            side.setLayout(BoxLayout.y())
            side.setPreferredW(max(side.getPreferredW(), CN.convertToPixels(_SIDE_MM)))
        else:
            tabs.getTabsContainer().setScrollableX(True)
            tabs.setTabTextPosition(Component.BOTTOM)
        tabs.addSelectionListener(lambda was, now: self._refresh(now))
        form.add(BorderLayout.CENTER, tabs)
        self._refresh(0)
        UITimer.timer(_POLL_MILLIS, True, form, self._pollFlags)
        form.show()

    def _refresh(self, tab):
        admin = api.admin()
        if tab == 0:
            self._overview.refresh()
        elif tab == 1:
            admin.flags(True, Net.to(lambda lst: ui.later(lambda: self._showFlags(lst)), ui.failed))
        elif tab == 2:
            self._search("")
        elif tab == 3:
            admin.liveRaces(Net.to(lambda lst: ui.later(lambda: self._showLive(lst)), ui.failed))
        elif tab == 4:
            admin.audit(Net.to(lambda lst: ui.later(lambda: self._showAudit(lst)), ui.failed))
        elif tab == 5:
            def packs(ps):
                admin.forgeAssets(Net.to(lambda files: ui.later(lambda: self._showForge(ps, files)), ui.failed))

            admin.forgeQueue(Net.to(packs, ui.failed))
        elif tab == 6:
            self._query.refresh()
        elif tab == 7:
            self._pipelines.refresh()
        else:
            self._promote.refresh()

    def newPipeline(self, conditions):
        self._pipelines.editNext(blank(conditions))
        if self._tabs.getSelectedIndex() == 7:
            self._refresh(7)
        else:
            self._tabs.setSelectedIndex(7)

    def openPlayer(self, username):
        self._player(username, None)

    def _showForge(self, packs, files):
        from dash.forge import packscreen
        forge = self._forge
        forge.removeAll()
        forge.add(desk.section("Packs (" + str(packs.size()) + ")"))
        if packs.isEmpty():
            forge.add(desk.empty("No packs waiting."))
        for p in packs:
            row = desk.panel()
            row.add(Label(p.name() + " by " + p.author(), "DeskPanelTitle"))
            row.add(Label(p.status() + (", official" if p.official() else "") + ", " + str(p.plays()) + " plays",
                          "DeskHelp"))
            hidden = p.status() == "hidden"
            row.add(desk.actions(
                desk.button("Open", "forge-open-" + p.id(), self._call(packscreen.show, p.id())),
                desk.button("Restore" if hidden else "Hide", "forge-hide-" + p.id(),
                            self._call(self._packAction, p, "restore" if hidden else "hide")),
                desk.button("Unofficial" if p.official() else "Official", "forge-official-" + p.id(),
                            self._call(self._packAction, p, "unofficial" if p.official() else "official"))))
            forge.add(row)
        forge.add(desk.section("Uploaded files (" + str(files.size()) + ")"))
        if files.isEmpty():
            forge.add(desk.empty("No files waiting."))
        for a in files:
            row = desk.panel()
            row.add(Label(a.name() + " (" + a.kind() + ", " + str(a.bytes() // 1024) + " KB)", "DeskPanelTitle"))
            if a.animations() is not None and not a.animations().isEmpty():
                row.add(Label("Animations: " + " ".join(a.animations()), "DeskHelp"))
            row.add(desk.actions(
                desk.button("Look", "asset-look-" + a.sha256(), self._call(self._look, a)),
                desk.danger("Reject", "asset-reject-" + a.sha256(), self._call(self._assetAction, a, "reject")),
                desk.primary("Approve", "asset-approve-" + a.sha256(), self._call(self._assetAction, a, "approve"))))
            forge.add(row)
        forge.revalidate()

    @staticmethod
    def _call(fn, *args):
        """An action listener that calls ``fn(*args)``, so a loop binds each
        row's own values."""
        return lambda e: fn(*args)

    def _packAction(self, p, action):
        api.admin().forgePackAction(ForgeActionDto(p.id(), action, ""),
                                    Net.to(lambda x: ui.later(lambda: self._refresh(5)), ui.failed))

    def _assetAction(self, a, action):
        api.admin().forgeAssetAction(ForgeActionDto(a.sha256(), action, ""),
                                     Net.to(lambda x: ui.later(lambda: self._refresh(5)), ui.failed))

    def _look(self, a):
        def got(full):
            def show():
                f = ui.form(a.name(), "assetLook")
                f.setLayout(BorderLayout())
                ui.back(f, self._form.showBack)
                if a.kind() == AssetRef.MODEL:
                    f.add(BorderLayout.CENTER, ui.text("A model of " + str(a.bytes() // 1024) + " KB with "
                                                       + str(a.animations().size()) + " animations: "
                                                       + ", ".join(a.animations()), "DeskValue"))
                else:
                    try:
                        img = EncodedImage.create(Base64.decode(full.data().encode("utf-8")))
                        f.add(BorderLayout.CENTER, Label(img, "Container"))
                    except Exception:
                        f.add(BorderLayout.CENTER, ui.label("This file is not an image", "ForgeProblem"))
                f.show()
            ui.later(show)

        api.forge().asset(a.sha256(), Net.to(got, ui.failed))

    def _pollFlags(self):
        def got(s):
            def show():
                global _knownFlags
                if 0 <= _knownFlags < s.openFlags():
                    ui.toast(str(s.openFlags() - _knownFlags) + " new flag(s) to review")
                _knownFlags = s.openFlags()
            ui.later(show)

        api.admin().stats(Net.to(got, lambda st, m: None))

    def _showFlags(self, lst):
        flags = self._flags
        flags.removeAll()
        if lst.isEmpty():
            flags.add(desk.empty("Nothing to review."))
        for fl in lst:
            by = "raised by the server" if not fl.reporter() else "reported by " + fl.reporter()
            b = desk.row(fl.displayName() + " (" + fl.kind() + ")", fl.reason(), by)
            b.setUIID("DeskRowAlert" if fl.kind() == _AUTO_FLAG else "DeskRowWarn")
            b.setName("flag-" + fl.id())
            b.addActionListener(self._call(self._player, fl.username(), fl.id()))
            flags.add(b)
        self._form.revalidate()

    def _playersTab(self):
        q = TextField("", "Search name or email", 20, TextField.ANY)
        q.setUIID("DeskInput")
        q.setName("playerSearch")
        q.addActionListener(lambda e: self._search(q.getText().strip()))
        c = Container(BorderLayout())
        c.setUIID("DeskPage")
        c.add(BorderLayout.NORTH, desk.field("Search", q)).add(BorderLayout.CENTER, self._players)
        return c

    def _search(self, query):
        def got(lst):
            def show():
                players = self._players
                players.removeAll()
                for p in lst:
                    b = desk.row(p.displayName(), p.username() + "   " + str(p.trophies()) + " trophies", _status(p))
                    if p.flagged():
                        b.setUIID("DeskRowWarn")
                    b.setName("player-" + p.username())
                    b.addActionListener(self._call(self._player, p.username(), None))
                    players.add(b)
                self._form.revalidate()
            ui.later(show)

        api.admin().players(query, Net.to(got, ui.failed))

    def _showLive(self, lst):
        from dash.ui import racelobby
        live = self._live
        live.removeAll()
        if lst.isEmpty():
            live.add(desk.empty("No races being run."))
        for m in lst:
            detail = "leading: " + m.leader() + "   " + str(m.tick() // 60) + "s" + \
                ("   (" + str(m.bots()) + " bots)" if m.bots() > 0 else "")
            b = desk.row(m.level() + ": " + ", ".join(m.names()), detail, None)
            b.setName("live-" + m.id())
            b.addActionListener(self._call(racelobby.spectate, m.id()))
            live.add(b)
        self._form.revalidate()

    def _showAudit(self, lst):
        audit = self._audit
        audit.removeAll()
        for a in lst:
            audit.add(desk.row(a.action() + "  " + a.username(), a.reason(), "by " + a.admin()))
        self._form.revalidate()

    def _player(self, username, flagId):
        api.admin().player(username, Net.to(lambda d: ui.later(lambda: self._showPlayer(d, flagId)), ui.failed))

    def _showPlayer(self, d, flagId):
        from dash.ui import replayform
        p = d.player()
        f = Form(p.displayName(), BorderLayout())
        f.setName("adminPlayer")
        f.setUIID("DeskForm")
        f.getToolbar().setUIID("DeskToolbar")
        f.getToolbar().getTitleComponent().setUIID("DeskTitle")
        ui.back(f, show)
        page = desk.page()
        f.add(BorderLayout.CENTER, page)
        facts = desk.panel()
        facts.add(desk.field("Account", Label(p.username(), "DeskValue")))
        facts.add(desk.field("Record", Label(str(p.trophies()) + " trophies, " + str(p.wins()) + " won, "
                                             + str(p.losses()) + " lost", "DeskValue")))
        facts.add(desk.field("Wallet", Label(str(p.coins()) + " coins, " + str(p.gems()) + " gems", "DeskValue")))
        facts.add(desk.field("Standing", Label(_status(p), "DeskValueAlert" if p.suspended() else "DeskValue")))
        page.add(facts)
        if flagId is not None:
            def resolved(x):
                def done():
                    ui.toast("Resolved")
                    show()
                ui.later(done)

            page.add(desk.actions(desk.primary("Resolve this flag", "resolveFlag",
                                               lambda e: api.admin().resolve(flagId, Net.to(resolved, ui.failed)))))
        page.add(desk.section("Actions"))
        page.add(desk.actions(
            self._act(p, WARN, "Warn", 0),
            self._act(p, UNMUTE if p.muted() else MUTE, "Unmute" if p.muted() else "Mute", 0),
            self._act(p, SUSPEND, "Suspend 3 days", 3),
            self._act(p, RESET_TROPHIES, "Reset trophies", 0),
            self._act(p, REVOKE_ITEMS, "Revoke items", 0),
            self._act(p, UNBAN if p.suspended() else BAN, "Lift ban" if p.suspended() else "Ban", 0)))
        _section(page, "Flags", d.flags().size())
        for fl in d.flags():
            page.add(Label(fl.kind() + ": " + fl.reason(), "DeskValueAlert" if fl.open() else "DeskValue"))
        _section(page, "Races", d.races().size())
        for m in d.races():
            change = ("+" if m.trophyChange() >= 0 else "") + str(m.trophyChange())
            b = desk.row(historyform.place(m.place()) + " of " + str(m.runners()) + " on " + m.level(),
                         str(m.score()) + " points, " + change + " trophies", None)
            b.addActionListener(self._call(replayform.load, m.id()))
            page.add(b)
        _section(page, "Purchases", d.purchases().size())
        for purchase in d.purchases():
            page.add(Label(purchase, "DeskValue"))
        _section(page, "Moderation history", d.actions().size())
        for a in d.actions():
            page.add(Label(a.action() + ": " + a.reason(), "DeskValue"))
        f.show()

    def _act(self, p, action, text, days):
        def go(e):
            reason = TextField("", "Reason (kept in the audit log)", 30, TextField.ANY)
            reason.setName("reason")
            picked = Dialog.show(text + " " + p.displayName() + "?", reason, [Command("Cancel"), Command("Confirm")])
            if picked.getCommandName() == "Confirm":
                def updated(x):
                    def done():
                        ui.toast(text + ": done")
                        self._player(p.username(), None)
                    ui.later(done)

                api.admin().act(p.username(), AdminActionDto(action, reason.getText().strip(), days),
                                Net.to(updated, ui.failed))

        if action == BAN:
            return desk.danger(text, "act-" + action, go)
        return desk.button(text, "act-" + action, go)
