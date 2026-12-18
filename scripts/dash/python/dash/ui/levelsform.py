"""The official levels, each a card with its theme, its view, its length and
the stars earned on it; then running your own city, and the community's."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codenameone.examples.dash.rules import Content, ViewMode
from java.com.codenameone.examples.dash.rules.forge import Samples
from java.java.lang import System

from dash.net import api
from dash.ui import kit, nav, ui


def show():
    f = ui.form("Levels", "levels")
    ui.back(f, nav.home)
    lst = ui.column()
    f.add(ui.centeredColumn(lst))
    _fill(lst, {})
    f.show()

    def got(stars):
        def redraw():
            _fill(lst, _byLevel(stars))
            f.revalidate()
        ui.later(redraw)

    api.forge().stars(Samples.OFFICIAL_ID, Net.to(got, lambda s, m: None))


def _byLevel(stars):
    return {s.levelId(): s.stars() for s in stars}


def _fill(lst, stars):
    from dash.forge import forgehome
    from dash.run import levels
    from dash.ui import runform, scoresform
    lst.removeAll()
    for l in Content.levels():
        p = levels.official(l.id)
        lst.add(card(l, stars.get(l.id, 0), _play(p), "Race the best", FontImage.MATERIAL_DIRECTIONS_RUN,
                     _ghostOf(p), _scoresOf(l.id)))
    lst.add(_cityCard())
    lst.add(ui.primary("Community levels", "communityButton", lambda e: forgehome.show()))


def _play(p):
    from dash.ui import runform
    return lambda e: runform.solo(p, week(p.level.id), "solo", None, show)


def _ghostOf(p):
    return lambda e: ghost(p)


def _scoresOf(levelId):
    from dash.ui import scoresform
    return lambda e: scoresform.show(levelId, show)


def card(l, stars, play, compete, competeIcon, onCompete, onScores):
    """A level's card. The community screens use it too, with their own
    actions."""
    c = Container(BorderLayout())
    c.setUIID("LevelCard")
    c.setName("level-" + l.id)
    th = CN.convertToPixels(17)
    c.add(BorderLayout.WEST, Label(kit.thumb(l.theme, th * 3 // 5, th), "LevelThumb"))
    text = Container(BoxLayout.y())
    text.add(ui.text(l.name, "LevelName"))
    text.add(FlowLayout.encloseIn(Label(view(l), "TagChip")))
    text.add(Label("Endless" if l.length <= 0 else str(l.length // 1000) + " m", "LevelLength"))
    text.add(kit.stars(stars, 3, 4.5))
    c.add(BorderLayout.CENTER, text)
    go = ui.button("", "PlayRound", "play-" + l.id, play)
    go.setMaterialIcon(FontImage.MATERIAL_PLAY_ARROW, 3.8)
    c.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(go))
    versus = ui.button(compete, "CardAction", "race-" + l.id, onCompete)
    ui.glyph(versus, competeIcon, 3.2)
    scores = ui.button("Scores", "CardAction", "scores-" + l.id, onScores)
    ui.glyph(scores, FontImage.MATERIAL_LEADERBOARD, 3.2)
    c.add(BorderLayout.SOUTH, GridLayout.encloseIn(2, versus, scores))
    return c


def _cityCard():
    from dash.ui import cityform
    c = Container(BorderLayout())
    c.setUIID("LevelCard")
    c.setName("cityCard")
    icon = Label("", "CityIcon")
    icon.setMaterialIcon(FontImage.MATERIAL_MAP, 9.0)
    c.add(BorderLayout.WEST, icon)
    text = Container(BoxLayout.y())
    text.add(ui.text("Run your city", "LevelName"))
    text.add(ui.text("Pick a start and a finish on a street map. The streets become the track, "
                     "every turn a corner.", "LevelLength"))
    c.add(BorderLayout.CENTER, text)
    go = ui.button("", "PlayRound", "cityButton", lambda e: cityform.show())
    go.setMaterialIcon(FontImage.MATERIAL_PLAY_ARROW, 3.8)
    c.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(go))
    return c


def ghost(p):
    """Runs against the week's best on the level, or alone when there is none."""
    from dash.ui import runform

    def found(g):
        ui.later(lambda: runform.solo(p, week(p.level.id), "ghost", g, show))

    def none(s, m):
        ui.later(lambda: runform.solo(p, week(p.level.id), "ghost", None, show))

    api.game().ghost(p.level.id, "week", Net.to(found, none))


def week(levelId):
    """This week's seed: everyone runs the same track until Monday."""
    day = System.currentTimeMillis() // 86400000
    return Content.weeklySeed(day // 7, levelId)


def describe(l):
    return view(l) + (" - endless" if l.length <= 0 else " - " + str(l.length // 1000) + " m")


def view(l):
    side = l.startView() == ViewMode.SIDE_2D
    turns = False
    for cue in l.cues:
        if cue.mode != l.startView():
            turns = True
    return "2D into 3D" if side and turns else "2D" if side else "3D"
