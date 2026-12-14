"""What people reported: each reported post or comment with its reasons, and
the three things a moderator can do about it."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, FlowLayout, GridLayout
from java.com.codenameone.examples.plaza.api import ModerationActionDto

from plaza.admin import panes as panesModule
from plaza.live import livechannel
from plaza.net import api
from plaza.ui import lang, ui


class ReportsForm(livechannel.Adapter):
    """Listens to the live channel for new reports, and passes everything else
    on to whoever listened before."""

    def __init__(self, panes):
        super().__init__()
        self._panes = panes
        self._list = ui.list("reports")
        self._previous = None
        panes.list("Reports", "Reports", self._list, self._shown)

    def _shown(self):
        now = livechannel.current()
        if now is not self:
            self._previous = now
        livechannel.listen(self)
        self.load()

    def changed(self, type, frame):
        if "report" == type:
            self.load()
        elif self._previous is not None:
            self._previous.changed(type, frame)

    def load(self):
        api.moderation().reports(Net.to(self._fill, ui.failed(self._list, self.load)))

    def _fill(self, found):
        lst = self._list
        lst.removeAll()
        for item in found:
            marks = Container(FlowLayout(Label.RIGHT, Label.CENTER))
            if item.hidden():
                marks.add(ui.badge("Hidden", "PzBadgeWarn"))
            marks.add(ui.badge(str(item.reports()), "PzBadgeBad"))
            row = ui.row(FontImage.MATERIAL_FLAG, _preview(item), lang.tr("by {0}", item.author() or ""), marks)
            lst.add(ui.tap(row, "report-" + item.targetId(), lambda e, item=item, row=row: self._chosen(row, item)))
        if found.isEmpty():
            lst.add(ui.empty(FontImage.MATERIAL_CHECK_CIRCLE, "Nothing to review",
                             "Reports appear here as people send them."))
        self._panes.refresh()

    def _chosen(self, row, item):
        self._panes.picked(row)
        self._open(item)

    def _open(self, item):
        panes = self._panes
        page = ui.page()
        page.add(ui.person(item.author() or "", item.targetKind(),
                           ui.badge("Hidden", "PzBadgeWarn") if item.hidden() else None))
        page.add(ui.text(item.preview() or "", "PzText"))
        ui.section(page, "Reasons")
        chips = Container(FlowLayout())
        reasons = item.reasons()
        if reasons is not None:
            for r in reasons:
                chips.add(ui.chip(r.name() + " x " + str(r.count()), 0))
        page.add(chips)
        ui.section(page, "Decide")
        actions = Container(GridLayout(1, 2))
        if item.hidden():
            actions.add(_pair("PzPairLeft", ui.secondary("Restore", "restore", lambda e: panes.reason(
                "Restore", lang.tr("Put {0}'s post back for everyone to see.", item.author()), "Restore",
                lambda why: self._act(item, "restore", why)))))
        else:
            actions.add(_pair("PzPairLeft", ui.danger("Hide", "hide", lambda e: panes.reason(
                "Hide", lang.tr("{0}'s post is hidden from everyone until it is restored.", item.author()),
                "Hide", lambda why: self._act(item, "hide", why)))))
        actions.add(_pair("PzPairRight", ui.secondary("Dismiss", "dismiss", lambda e: panes.reason(
            "Dismiss", "Keep it up and close the reports.", "Dismiss",
            lambda why: self._act(item, "dismiss", why)))))
        page.add(actions)
        panes.detail("Report", "Report", page)

    def _act(self, item, action, why):
        api.moderation().act(item.targetKind(), item.targetId(), ModerationActionDto(action, why),
                             Net.to(lambda done: self._panes.home(), ui.fail))


def _preview(item):
    text = item.preview() or ""
    return text[:80] + "..." if len(text) > 80 else text


def _pair(uiid, button):
    side = Container(BorderLayout())
    side.setUIID(uiid)
    side.add(BorderLayout.CENTER, button)
    return side


def show(previous):
    """On a phone, as a screen of its own."""
    ReportsForm(panesModule.phone(previous))


def showIn(panes):
    """In the console's panes."""
    ReportsForm(panes)
