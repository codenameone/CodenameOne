"""The people on the network, for an admin: filter and search, open one to see
their standing, change their roles, flag or block them, and read what has been
done to them."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, Container, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codenameone.examples.plaza.api import FlagDto, RoleChangeDto, SuspendDto

from plaza import telemetry
from plaza.admin import panes as panesModule
from plaza.net import api
from plaza.ui import lang, ui

ALL = "all"
FLAGGED = "flagged"
_FILTERS = (ALL, "members", "moderators", "admins", FLAGGED, "blocked")
_FILTER_NAMES = ("Everyone", "Members", "Moderators", "Admins", "Flagged", "Blocked")


class UsersForm:
    def __init__(self, panes, filter):
        self._panes = panes
        self._list = ui.list("users")
        self._users = None
        self._filter = ALL if not filter else filter
        top = Container(BoxLayout.y())
        top.setUIID("PzPage")
        self._search = TextField("", lang.tr("Search by name or e-mail"), 24, TextField.ANY)
        self._search.setUIID("PzField")
        self._search.getHintLabel().setUIID("PzFieldHint")
        self._search.setName("search")
        self._search.addDataChangedListener(lambda type, index: self._fill())
        top.add(self._search)
        top.add(ui.choice("filter", list(_FILTER_NAMES), list(_FILTERS), self._filter, self._filtered, 3))
        panes.list("People", "Users", panesModule.listed(top, self._list), self._load)

    def _filtered(self, value):
        self._filter = value
        self._fill()

    def _load(self):
        def found(users):
            self._users = users
            self._fill()

        api.admin().users(Net.to(found, ui.failed(self._list, self._load)))

    def _fill(self):
        lst = self._list
        lst.removeAll()
        wanted = self._search.getText().strip()
        shown = 0
        if self._users is not None:
            for user in self._users:
                if not self._passes(user) or not _matches(user, wanted):
                    continue
                shown += 1
                marks = Container(FlowLayout(Label.RIGHT, Label.CENTER))
                if user.flagged():
                    marks.add(ui.badge("Flagged", "PzBadgeWarn"))
                marks.add(ui.badge(roles(user), "PzBadgeBad" if user.suspended() else "PzBadge"))
                row = ui.row(0, user.displayName(), user.username(), marks)
                row.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(ui.avatar(user.displayName())))
                lst.add(ui.tap(row, "user-" + user.username(),
                               lambda e, user=user, row=row: self._chosen(row, user)))
        if shown == 0 and self._users is not None:
            lst.add(ui.empty(FontImage.MATERIAL_PERSON_SEARCH, "Nobody matches", None))
        self._panes.refresh()

    def _chosen(self, row, user):
        self._panes.picked(row)
        self._open(user.username())

    def _passes(self, user):
        f = self._filter
        if FLAGGED == f:
            return user.flagged()
        if "blocked" == f:
            return user.suspended()
        if "admins" == f:
            return user.admin()
        if "moderators" == f:
            return user.moderator()
        if "members" == f:
            return not user.moderator() and not user.admin()
        return True

    def _open(self, username):
        api.admin().user(username, Net.to(self._detail, ui.fail))

    def _detail(self, detail):
        panes = self._panes
        user = detail.user()
        page = ui.page()
        if user.suspended():
            standingText, standingUiid = "Blocked", "PzBadgeBad"
        elif user.flagged():
            standingText, standingUiid = "Flagged", "PzBadgeWarn"
        else:
            standingText, standingUiid = "In good standing", "PzBadgeGood"
        standing = ui.badge(standingText, standingUiid)
        standing.setName("standing")
        page.add(ui.person(user.displayName(), user.username(), standing))
        if user.flagged() and user.flagReason():
            why = ui.text(user.flagReason(), "PzNotice")
            why.setName("flagReason")
            page.add(why)
        numbers = ui.stats(4)
        numbers.stat(str(detail.posts()), "Posts", "userPosts")
        numbers.stat(str(detail.reports()), "Reports", "userReports")
        numbers.stat(str(detail.followers()), "Followers", "userFollowers")
        numbers.stat(str(detail.following()), "Following", "userFollowing")
        page.add(numbers)
        ui.section(page, "Contact")
        page.add(ui.row(FontImage.MATERIAL_PHONE, user.phone(), "Verified" if user.phoneVerified() else "Not verified",
                        None))
        ui.section(page, "Access")
        moderator = _toggle("moderator", user.moderator())
        admin = _toggle("admin", user.admin())
        page.add(ui.row(FontImage.MATERIAL_SHIELD, "Moderator", "May review reports and hide posts", moderator))
        page.add(ui.row(FontImage.MATERIAL_INSIGHTS, "Admin", "May see and change everything here", admin))
        settling = [False]
        held = [user.moderator(), user.admin()]

        def changeRoles():
            if settling[0]:
                return
            change = RoleChangeDto(moderator.isValue(), admin.isValue())

            def saved(u):
                held[0] = u.moderator()
                held[1] = u.admin()

            def failed(status, message):
                ui.fail(status, message)
                settling[0] = True
                moderator.setValue(held[0])
                admin.setValue(held[1])
                settling[0] = False

            api.admin().setRoles(user.username(), change, Net.to(saved, failed))

        moderator.addChangeListener(lambda e: changeRoles())
        admin.addChangeListener(lambda e: changeRoles())
        ui.section(page, "Moderation")
        page.add(ui.text("A flag marks the account for the admins and changes nothing for "
                         "its owner. A block signs it out and refuses it until lifted.", "PzMuted"))
        actions = Container(GridLayout(1, 2))
        if user.flagged():
            left = ui.secondary("Remove flag", "unflag", lambda e: self._flag(user, False, ""))
        else:
            left = ui.secondary("Flag", "flag", lambda e: panes.reason(
                "Flag account", lang.tr("Why does {0} need the admins' attention?", user.displayName()),
                "Flag", lambda why: self._flag(user, True, why)))
        actions.add(_pair("PzPairLeft", left))
        if user.suspended():
            right = ui.secondary("Unblock", "unblock", lambda e: self._block(user, False, ""))
        else:
            right = ui.danger("Block", "block", lambda e: panes.reason(
                "Block account", lang.tr("{0} is signed out everywhere and cannot sign in again "
                                         "until the block is lifted.", user.displayName()),
                "Block", lambda why: self._block(user, True, why)))
        actions.add(_pair("PzPairRight", right))
        page.add(actions)
        ui.section(page, "History")
        events = detail.events()
        if events is None or events.isEmpty():
            page.add(ui.label("Nothing has been done to this account.", "PzMuted"))
        if events is not None:
            for i in range(events.size()):
                event = events.get(i)
                row = ui.row(_icon(event.action()), _action(event.action()),
                             event.reason() if event.reason() else None, None)
                row.setName("event-" + str(i))
                when = Container(BoxLayout.y())
                when.add(ui.plain(ui.when(event.at()), "PzRowDetail"))
                when.add(ui.plain(event.by(), "PzRowDetail"))
                row.add(BorderLayout.EAST, when)
                page.add(row)
        panes.detail(user.displayName(), "User", page)

    def _flag(self, user, flagged, why):
        def saved(u):
            telemetry.userFlagged(flagged)
            self._open(user.username())

        api.admin().flag(user.username(), FlagDto(flagged, why), Net.to(saved, ui.fail))

    def _block(self, user, blocked, why):
        def saved(u):
            telemetry.userBlocked(blocked)
            self._open(user.username())

        api.admin().suspend(user.username(), SuspendDto(blocked, why), Net.to(saved, ui.fail))


def _matches(user, wanted):
    return len(wanted) == 0 or _contains(user.displayName(), wanted) or _contains(user.username(), wanted)


def _contains(text, wanted):
    return text is not None and wanted.lower() in text.lower()


def roles(user):
    if user.suspended():
        return "Blocked"
    if user.admin():
        return "Admin"
    return "Moderator" if user.moderator() else "Member"


def _pair(uiid, button):
    side = Container(BorderLayout())
    side.setUIID(uiid)
    side.add(BorderLayout.CENTER, button)
    return side


def _icon(action):
    if "block" == action:
        return FontImage.MATERIAL_BLOCK
    if "unblock" == action:
        return FontImage.MATERIAL_LOCK_OPEN
    if "flag" == action:
        return FontImage.MATERIAL_FLAG
    if "unflag" == action:
        return FontImage.MATERIAL_OUTLINED_FLAG
    return FontImage.MATERIAL_MANAGE_ACCOUNTS


def _action(action):
    if "block" == action:
        return "Blocked"
    if "unblock" == action:
        return "Unblocked"
    if "flag" == action:
        return "Flagged"
    if "unflag" == action:
        return "Flag removed"
    return "Roles changed"


def _toggle(name, value):
    from java.com.codename1.components import Switch
    t = Switch()
    t.setName(name)
    t.setValue(value)
    return t


def show(previous, filter=""):
    """On a phone, as a screen of its own (an optional starting filter)."""
    UsersForm(panesModule.phone(previous), filter)


def showIn(panes, filter=""):
    UsersForm(panes, filter)
