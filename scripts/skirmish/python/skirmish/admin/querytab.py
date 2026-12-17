"""Find players matching conditions, and turn the query into a pipeline."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, Container, FontImage
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.skirmish.api import ConditionDto, QueryDto

from skirmish.admin import desk
from skirmish.admin.conditions import Conditions
from skirmish.net import api
from skirmish.ui import ui


class QueryTab:
    def __init__(self, console):
        self._console = console
        self._page = desk.page()
        self._conditions = Conditions("query", [ConditionDto("purchases", "=", 0)])
        self._results = Container(BoxLayout.y())
        p = self._page
        p.setName("query")
        p.add(desk.section("Find players"))
        panel = desk.panel()
        panel.add(self._conditions.component())
        panel.add(desk.actions(
            desk.button("Make a pipeline", "queryToPipeline", lambda e: console.newPipeline(self._conditions.value())),
            self._run()))
        p.add(panel)
        p.add(desk.help("Days away counts from the last time the player opened the game. Purchases are store "
                        "purchases; friends invited are players who joined through this player's link."))
        p.add(self._results)

    def _run(self):
        def go(e):
            api.admin().query(QueryDto(self._conditions.value()),
                              Net.to(lambda r: ui.later(lambda: self._show(r)), ui.failed))

        b = desk.primary("Run query", "queryRun", go)
        FontImage.setMaterialIcon(b, FontImage.MATERIAL_SEARCH)
        return b

    def page(self):
        return self._page

    def refresh(self):
        pass

    def _show(self, r):
        results = self._results
        results.removeAll()
        count = desk.section("1 player" if r.count() == 1 else str(r.count()) + " players")
        count.setName("queryCount")
        results.add(count)
        players = r.players()
        if r.count() > players.size():
            results.add(desk.help("The first " + str(players.size()) + ", longest away first."))
        results.add(desk.tableRow(True, "Player", "Trophies", "Races", "Gems"))
        for p in players:
            row = desk.tableRow(False, "", str(p.trophies()), str(p.wins() + p.losses() + p.draws()), str(p.gems()))
            name = Button(p.displayName(), "DeskLink")
            name.setName("queryPlayer-" + p.username())
            name.addActionListener(self._opener(p.username()))
            row.replace(row.getComponentAt(0), name, None)
            results.add(row)
        self._page.revalidate()

    def _opener(self, username):
        return lambda e: self._console.openPlayer(username)
