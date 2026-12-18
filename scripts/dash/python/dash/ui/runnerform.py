"""Choosing a runner: the one in play on its stage, the three side by side."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codenameone.examples.dash.api import RunnerDto

from dash.engage import telemetry
from dash.net import api, session
from dash.ui import kit, nav, portraits, ui

RUNNERS = ("runner-dash", "runner-nova", "runner-kite")
NAMES = ("Dash", "Nova", "Kite")


def show():
    from dash.ui import shopform
    f = ui.form("Runner", "runner")
    ui.back(f, nav.home)
    grid = Container(GridLayout(1, len(RUNNERS)))
    stage = Container(BoxLayout.y())
    col = ui.column(stage, grid)
    col.add(ui.secondary("More runners and trails in the shop", "runnerShop", lambda e: shopform.show()))
    f.add(ui.centeredColumn(col))
    _fill(f, grid, stage)
    f.show()


def _fill(f, grid, stage):
    from dash.ui import shopform
    grid.removeAll()
    stage.removeAll()
    p = session.user()
    current = RUNNERS[0] if p is None or p.runner() is None else p.runner()
    for i, id in enumerate(RUNNERS):
        if id == current:
            stage.add(kit.burst(portraits.figure(portraits.of(current), CN.convertToPixels(30)), 0x29e0ff))
            stage.add(FlowLayout.encloseCenter(Label(NAMES[i], "RunnerStageName")))
    for i, id in enumerate(RUNNERS):
        owned = i == 0 or (p is not None and p.owned() is not None and id in p.owned())
        card = Container(BorderLayout())
        card.setUIID("CardSlotSelected" if id == current else "CardSlot")
        card.setName(id)
        card.add(BorderLayout.CENTER, Label(portraits.figure(portraits.of(id), CN.convertToPixels(22)), "Container"))
        under = Container(BoxLayout.y())
        under.add(FlowLayout.encloseCenter(Label(NAMES[i], "QuestTitle")))
        if id == current:
            on = Label("In play", "RunnerChip")
            on.setMaterialIcon(FontImage.MATERIAL_CHECK_CIRCLE, 3.0)
            under.add(on)
        elif owned:
            under.add(ui.button("Choose", "CardAction", "choose-" + id, _chooser(f, grid, stage, id)))
        else:
            under.add(ui.button("Shop", "CardAction", "shop-" + id, lambda e: shopform.show()))
        card.add(BorderLayout.SOUTH, under)
        grid.add(card)
    f.revalidate()


def _chooser(f, grid, stage, id):
    return lambda e: _choose(f, grid, stage, id)


def _choose(f, grid, stage, id):
    def chosen():
        telemetry.runnerChosen(id)
        _fill(f, grid, stage)

    def saved(r):
        session.refreshUser(lambda: ui.later(chosen), ui.failed)

    api.game().saveRunner(RunnerDto(id), Net.to(saved, ui.failed))
