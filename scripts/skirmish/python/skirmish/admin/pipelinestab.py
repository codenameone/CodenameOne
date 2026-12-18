"""Pipelines: a condition on players and a push (or a gift of gems) the
server sends every hour to whoever matches, at most once per cool-down."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import Switch
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import Container, Dialog, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.skirmish.api import PipelineDto, QueryDto
from java.java.util import Date

from skirmish.admin import conditions as conds
from skirmish.admin import desk, promotetab
from skirmish.admin.conditions import Conditions
from skirmish.net import api
from skirmish.ui import ui

ACTIONS = ["push", "gems"]
ACTION_NAMES = ["Send a push", "Give gems, with a push"]


def blank(conditions):
    return PipelineDto(None, "", True, [] if conditions is None else list(conditions), "push", "", "", "", 20, 14,
                       0, 0)


def _with(p, name=None, action=None, title=None, body=None, screen=None, amount=-1, cooldown=-1):
    return PipelineDto(p.id(), p.name() if name is None else name, p.enabled(), p.conditions(),
                       p.action() if action is None else action, p.title() if title is None else title,
                       p.body() if body is None else body, p.screen() if screen is None else screen,
                       p.amount() if amount < 0 else amount, p.cooldownDays() if cooldown < 0 else cooldown,
                       p.reached(), p.lastRun())


class PipelinesTab:
    def __init__(self):
        self._page = desk.page()
        self._page.setName("pipelines")
        self._pending = None

    def page(self):
        return self._page

    def refresh(self):
        if self._pending is not None:
            start = self._pending
            self._pending = None
            self.edit(start)
            return
        api.admin().pipelines(Net.to(lambda lst: ui.later(lambda: self._show(lst)), ui.failed))

    def _show(self, lst):
        page = self._page
        page.removeAll()
        head = Container(BorderLayout())
        head.add(BorderLayout.CENTER, desk.section("Pipelines"))
        add = desk.primary("New pipeline", "pipelineNew", lambda e: self.edit(blank(None)))
        FontImage.setMaterialIcon(add, FontImage.MATERIAL_ADD)
        head.add(BorderLayout.EAST, add)
        page.add(head)
        page.add(desk.help("Each pipeline runs every hour. A player it acts on is left alone for its cool-down, "
                           "so nobody hears the same thing twice in a row."))
        if lst.isEmpty():
            page.add(desk.empty("No pipelines yet."))
        for p in lst:
            page.add(self._card(p))
        page.revalidate()

    def _card(self, p):
        c = desk.panel()
        c.setName("pipeline-" + p.name())
        title = Container(BorderLayout())
        title.add(BorderLayout.CENTER, Label(p.name(), "DeskPanelTitle"))
        title.add(BorderLayout.EAST, Label("On" if p.enabled() else "Off", "DeskBadgeOn" if p.enabled() else "DeskBadge"))
        c.add(title)
        c.add(desk.field("When", Label(conds.describe(p.conditions()), "DeskValue")))
        then = ("give " + str(p.amount()) + ' gems: "' + p.title() + '"') if p.action() == "gems" \
            else 'push "' + p.title() + '"'
        c.add(desk.field("Then", Label(then, "DeskValue")))
        c.add(desk.field("At most", Label("once every " + str(p.cooldownDays()) + " days a player", "DeskValue")))
        last = ", not run yet" if p.lastRun() == 0 else \
            ", last run " + SimpleDateFormat("MMM d, HH:mm").format(Date(p.lastRun()))
        c.add(desk.field("Reached", Label(str(p.reached()) + " players" + last, "DeskValue")))

        def delete(e):
            if Dialog.show("Delete pipeline", 'Delete "' + p.name() + '"?', "Delete", "Cancel"):
                api.admin().deletePipeline(p.id(), Net.to(lambda x: ui.later(self.refresh), ui.failed))

        def run(e):
            def done(d):
                def show():
                    ui.toast("Reached " + str(d.reached() - p.reached()) + " players")
                    self.refresh()
                ui.later(show)

            api.admin().runPipeline(p.id(), Net.to(done, ui.failed))

        c.add(desk.actions(desk.danger("Delete", "pipelineDelete-" + p.name(), delete),
                           desk.button("Edit", "pipelineEdit-" + p.name(), lambda e: self.edit(p)),
                           desk.button("Run now", "pipelineRun-" + p.name(), run)))
        return c

    def editNext(self, start):
        self._pending = start

    def edit(self, start):
        d = [start]
        when = Conditions("pipelineWhen", start.conditions())
        page = self._page
        page.removeAll()
        page.add(desk.section("New pipeline" if start.id() is None else "Edit " + start.name()))
        form = desk.panel()

        def put(**kw):
            d[0] = _with(d[0], **kw)

        form.add(desk.field("Name", desk.text("pipelineName", start.name(), "Win back", 40, lambda v: put(name=v))))
        on = Switch()
        on.setValue(start.enabled())
        on.setName("pipelineEnabled")
        form.add(desk.field("Enabled", on))
        form.add(desk.field("When", when.component()))
        form.add(desk.field("Then", desk.choice("pipelineAction", ACTION_NAMES, conds.index(ACTIONS, start.action()),
                                                lambda i: put(action=ACTIONS[i]))))
        form.add(desk.field("Gems", desk.number("pipelineGems", start.amount(), lambda v: put(amount=v))))
        form.add(desk.field("Title", desk.text("pipelineTitle", start.title(), "Your troops miss you", 60,
                                               lambda v: put(title=v))))
        form.add(desk.field("Message", desk.area("pipelineBody", start.body(), 200, lambda v: put(body=v))))
        form.add(desk.field("Opens", desk.choice("pipelineScreen", promotetab.SCREEN_NAMES,
                                                 conds.index(promotetab.SCREENS, start.screen()),
                                                 lambda i: put(screen=promotetab.SCREENS[i]))))
        form.add(desk.field("Cool-down", desk.number("pipelineCooldown", start.cooldownDays(),
                                                     lambda v: put(cooldown=v))))
        form.add(desk.help("Gems is used only when the pipeline gives gems. The cool-down is in days."))
        count = Label("", "DeskHelp")
        count.setName("pipelineCount")
        form.add(count)

        def counted(r):
            def show():
                count.setText(str(r.count()) + " players match today")
                page.revalidate()
            ui.later(show)

        def save(e):
            p = d[0]
            if not p.name().strip() or (p.action() == "push" and not p.title().strip()):
                ui.toast("Give the pipeline a name, and its push a title")
                return
            if p.cooldownDays() < 1 or (p.action() == "gems" and p.amount() < 1):
                ui.toast("Set a cool-down of at least a day, and the gems to give")
                return
            out = PipelineDto(p.id(), p.name(), on.isValue(), when.value(), p.action(), p.title(), p.body(),
                              p.screen(), p.amount(), p.cooldownDays(), p.reached(), p.lastRun())

            def saved(x):
                def show():
                    ui.toast("Saved")
                    self.refresh()
                ui.later(show)

            api.admin().savePipeline(out, Net.to(saved, ui.failed))

        form.add(desk.actions(
            desk.button("Cancel", "pipelineCancel", lambda e: self.refresh()),
            desk.button("Count players", "pipelineCountButton",
                        lambda e: api.admin().query(QueryDto(when.value()), Net.to(counted, ui.failed))),
            desk.primary("Save", "pipelineSave", save)))
        page.add(form)
        page.revalidate()
