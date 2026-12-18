"""The people on the server: who they are, their roles, and what has been done to them."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel, Switch
from java.com.codename1.ui import Button, Container, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codenameone.examples.parley.api import FlagDto, RoleChangeDto, SuspendDto

from parley import telemetry
from parley.admin import panes as panesmod
from parley.net import api
from parley.ui import lang, ui

ALL = "all"
FLAGGED = "flagged"
_FILTERS = [ALL, "admins", FLAGGED, "blocked"]
_FILTER_NAMES = ["Everyone", "Admins", "Flagged", "Blocked"]


class UsersForm:
    def __init__(self, panes, filter_):
        self.panes = panes
        self.items = ui.itemList("users")
        self.users = None
        self.filter = ALL if filter_ is None or len(filter_) == 0 else filter_
        top = Container(BoxLayout.y())
        top.setUIID("PlPage")
        self.search = TextField("", lang.tr("Search by name or e-mail"), 24, TextField.ANY)
        self.search.setUIID("PlField")
        self.search.getHintLabel().setUIID("PlFieldHint")
        self.search.setName("search")
        self.search.addDataChangedListener(lambda type_, index: self.fill())
        top.add(self.search)

        def chosen(value):
            self.filter = value
            self.fill()

        top.add(ui.choice("filter", _FILTER_NAMES, _FILTERS, self.filter, chosen, 3))
        panes.list("People", "Users", panesmod.listed(top, self.items), self.load)

    def load(self):
        def found(users):
            self.users = users
            self.fill()

        api.admin().users(Net.to(found, ui.failed(self.items, self.load)))

    def fill(self):
        self.items.removeAll()
        wanted = self.search.getText().strip()
        shown = 0
        if self.users is not None:
            for user in self.users:
                if not self._passes(user) or not _matches(user, wanted):
                    continue
                shown += 1
                marks = Container(FlowLayout(Label.RIGHT, Label.CENTER))
                if user.flagged():
                    marks.add(ui.badge("Flagged", "PlBadgeWarn"))
                marks.add(ui.badge(roles(user), "PlBadgeBad" if user.suspended() else "PlBadge"))
                row = ui.row(None, user.displayName(), user.username(), marks)
                row.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(ui.avatar(user.displayName())))

                def picked(e, row=row, user=user):
                    self.panes.picked(row)
                    self.open(user.username())

                self.items.add(ui.tap(row, "user-" + user.username(), picked))
        if shown == 0 and self.users is not None:
            self.items.add(ui.empty(FontImage.MATERIAL_PERSON_SEARCH, "Nobody matches", None))
        self.panes.refresh()

    def _passes(self, user):
        if self.filter == FLAGGED:
            return user.flagged()
        if self.filter == "blocked":
            return user.suspended()
        if self.filter == "admins":
            return user.admin()
        return True

    def open(self, username):
        api.admin().user(username, Net.to(self.detail, ui.fail))

    def detail(self, detail):
        user = detail.user()
        page = ui.page()
        if user.suspended():
            word, uiid = "Blocked", "PlBadgeBad"
        elif user.flagged():
            word, uiid = "Flagged", "PlBadgeWarn"
        else:
            word, uiid = "In good standing", "PlBadgeGood"
        standing = ui.badge(word, uiid)
        standing.setName("standing")
        page.add(ui.person(user.displayName(), user.username(), standing))
        if user.flagged() and user.flagReason() is not None and len(user.flagReason()) > 0:
            why = ui.text(user.flagReason(), "PlNotice")
            why.setName("flagReason")
            page.add(why)
        numbers = ui.stats(2)
        numbers.stat(str(detail.devices()), "Devices", "userDevices")
        numbers.stat(str(detail.conversations()), "Chats", "userConversations")
        page.add(numbers)
        activity = ui.stats(2)
        activity.stat(str(detail.messagesSent()), "Messages sent", "userMessages")
        activity.stat(str(detail.reportsAgainst()), "Reported", "userReports")
        page.add(activity)
        page.add(ui.text("Message counts are all the server knows: what they said is "
                         "encrypted on the devices and was never readable here.", "PlMuted"))
        ui.section(page, "Contact")
        page.add(ui.row(FontImage.MATERIAL_PHONE, user.phone(),
                        "Verified" if user.phoneVerified() else "Not verified", None))
        ui.section(page, "Access")
        admin = Switch()
        admin.setName("admin")
        admin.setValue(user.admin())
        page.add(ui.row(FontImage.MATERIAL_INSIGHTS, "Admin", "May see the dashboard, reports and accounts", admin))
        # A change the server refuses -- an admin removing their own role, say
        # -- is put back, so the switch always shows what is true. Putting it
        # back is itself a change, which `settling` keeps from being sent.
        state = {"settling": False, "held": user.admin()}

        def changed(e):
            if state["settling"]:
                return

            def saved(fresh):
                state["held"] = fresh.admin()

            def refused(status, message):
                ui.fail(status, message)
                state["settling"] = True
                admin.setValue(state["held"])
                state["settling"] = False

            api.admin().setRoles(user.username(), RoleChangeDto(admin.isValue()), Net.to(saved, refused))

        admin.addChangeListener(changed)
        ui.section(page, "Moderation")
        page.add(ui.text("A flag marks the account for the admins and changes nothing for "
                         "its owner. A block signs it out and refuses it until lifted.", "PlMuted"))
        actions = Container(GridLayout(1, 2))
        if user.flagged():
            flagButton = ui.secondary("Remove flag", "unflag", lambda e: self._flag(user, False, ""))
        else:
            flagButton = ui.secondary(
                "Flag", "flag",
                lambda e: self.panes.reason("Flag account",
                                            lang.tr("Why does {0} need the admins' attention?", user.displayName()),
                                            "Flag", lambda why: self._flag(user, True, why)))
        if user.suspended():
            blockButton = ui.secondary("Unblock", "unblock", lambda e: self._block(user, False, ""))
        else:
            blockButton = ui.danger(
                "Block", "block",
                lambda e: self.panes.reason("Block account",
                                            lang.tr("{0} is signed out everywhere and cannot sign in again "
                                                    "until the block is lifted.", user.displayName()),
                                            "Block", lambda why: self._block(user, True, why)))
        actions.add(_pair("PlPairLeft", flagButton))
        actions.add(_pair("PlPairRight", blockButton))
        page.add(actions)
        ui.section(page, "History")
        events = detail.events()
        if events is None or events.isEmpty():
            page.add(ui.label("Nothing has been done to this account.", "PlMuted"))
        if events is not None:
            for i in range(events.size()):
                event = events.get(i)
                reason = event.reason()
                row = ui.row(_icon(event.action()), _action(event.action()),
                             None if reason is None or len(reason) == 0 else reason, None)
                row.setName("event-" + str(i))
                when = Container(BoxLayout.y())
                when.add(ui.plain(ui.when(event.at()), "PlRowDetail"))
                when.add(ui.plain(event.by(), "PlRowDetail"))
                row.add(BorderLayout.EAST, when)
                page.add(row)
        self.panes.detail(user.displayName(), "User", page)

    def _flag(self, user, flagged, why):
        def saved(fresh):
            telemetry.userFlagged(flagged)
            self.open(user.username())

        api.admin().flag(user.username(), FlagDto(flagged, why), Net.to(saved, ui.fail))

    def _block(self, user, blocked, why):
        def saved(fresh):
            telemetry.userBlocked(blocked)
            self.open(user.username())

        api.admin().suspend(user.username(), SuspendDto(blocked, why), Net.to(saved, ui.fail))


def show(previous, filter_):
    UsersForm(panesmod.phone(previous), filter_)


def showIn(panes, filter_):
    UsersForm(panes, filter_)


def roles(user):
    if user.suspended():
        return "Blocked"
    return "Admin" if user.admin() else "Member"


def _matches(user, wanted):
    return len(wanted) == 0 or _contains(user.displayName(), wanted) or _contains(user.username(), wanted)


def _contains(text, wanted):
    if text is None:
        return False
    return wanted.casefold() in text.casefold()


def _pair(uiid, button):
    side = Container(BorderLayout())
    side.setUIID(uiid)
    side.add(BorderLayout.CENTER, button)
    return side


def _icon(action):
    return {"block": FontImage.MATERIAL_BLOCK, "unblock": FontImage.MATERIAL_LOCK_OPEN,
            "flag": FontImage.MATERIAL_FLAG, "unflag": FontImage.MATERIAL_OUTLINED_FLAG,
            "report_resolved": FontImage.MATERIAL_GAVEL}.get(action, FontImage.MATERIAL_MANAGE_ACCOUNTS)


def _action(action):
    return {"block": "Blocked", "unblock": "Unblocked", "flag": "Flagged", "unflag": "Flag removed",
            "report_resolved": "Report resolved"}.get(action, "Roles changed")
