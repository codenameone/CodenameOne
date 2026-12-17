"""Editing a level of a pack: its settings, the track on a timeline with a
palette of pieces and camera cues, the coach's lines, and a playtest."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import ButtonGroup, Command, Container, Dialog, RadioButton, TextField
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout
from java.com.codenameone.examples.dash.rules import Content, DialogLine, Goal, LevelDef, ObstacleDef, PickupDef, \
    Placement, Track, Validator, ViewCue, ViewMode
from java.com.codenameone.examples.dash.rules.forge import Validator as PackValidator

from dash.forge import fields, packeditor
from dash.forge.tracktimeline import TrackTimeline, modeName
from dash.run import levels
from dash.run import theme as themes
from dash.ui import ui

_GOALS = ["Reach the finish", "Collect coins", "Survive", "Endless"]
_ERASE = ""


def create():
    pack = packeditor.pack
    n = pack.levels.size() + 1
    while pack.level("level-" + str(n)) is not None:
        n += 1
    l = LevelDef("level-" + str(n), "Level " + str(n))
    l.length = 400 * Track.UNIT
    l.stars = [300, 400, 500]
    l.cue(0, ViewMode.SIDE_2D, 0)
    l.cue(200, ViewMode.CHASE_3D, 30)
    pack.levels.add(l)
    edit(pack.levels.size() - 1)


def edit(index):
    from dash.ui import runform
    pack = packeditor.pack
    l = pack.levels.get(index)
    catalog = pack.catalog()
    f = ui.form(l.name, "levelEditor")
    ui.back(f, packeditor.show)

    def setName(v):
        l.name = v

    def setLanes(v):
        l.lanes = v

    def setStart(v):
        l.startSpeed = v * 100

    def setTop(v):
        l.maxSpeed = v * 100

    def setLength(v):
        l.length = v * Track.UNIT

    def setGoalValue(v):
        l.goalValue = v

    def setProcedural(v):
        l.proceduralFrom = v * Track.UNIT

    def setTheme(i):
        l.theme = themes.IDS[i]

    def setGoal(i):
        l.goal = Goal.values()[i]

    f.add(fields.text("Name", "levelName", l.name, 40, setName))
    f.add(fields.choice("Theme", "levelTheme", themes.IDS, max(0, fields.indexOf(themes.IDS, l.theme)), setTheme))
    f.add(fields.stepper("Lanes", "levelLanes", l.lanes, 1, 5, 1, "", setLanes))
    f.add(fields.tenths("Start speed", "levelStart", l.startSpeed // 100, 40, 200, 5, "m/s", setStart))
    f.add(fields.tenths("Top speed", "levelTop", l.maxSpeed // 100, 60, 300, 5, "m/s", setTop))
    f.add(fields.stepper("Length", "levelLength", l.length // Track.UNIT, 0, 5000, 50, "m",
                         setLength))
    f.add(fields.choice("Goal", "levelGoal", _GOALS, l.goal.ordinal(), setGoal))
    f.add(fields.stepper("Goal value", "levelGoalValue", l.goalValue, 0, 10000, 10, "", setGoalValue))
    f.add(fields.stepper("Endless from", "levelProcedural", l.proceduralFrom // Track.UNIT, 0, 5000, 50, "m",
                         setProcedural))
    f.add(fields.help('Past "endless from" the track builds itself out of the game\'s chunks, harder '
                      "every stretch. At 0 m the whole level is hand built."))
    for s in range(3):
        def setStar(v, s=s):
            l.stars[s] = v

        f.add(fields.stepper("Star " + str(s + 1), "levelStar" + str(s), l.stars[s], 0, 100000, 25, "pts", setStar))

    f.add(ui.label("Track", "SectionTitle"))
    timeline = TrackTimeline(l, catalog)
    problems = SpanLabel("", "ForgeProblem")
    timeline.setChanged(lambda: problems.setText(_problemsOf(l, catalog)))
    f.add(_palette(catalog, timeline))
    strip = Container(BoxLayout.x())
    strip.setScrollableX(True)
    strip.add(timeline)
    f.add(strip)
    f.add(fields.help("Tap a lane to place the piece you picked; tap the top row for one across every "
                      'lane. Tap a piece with "Erase" to take it away. A camera cue goes where you tap.'))
    problems.setText(_problemsOf(l, catalog))
    f.add(problems)

    f.add(ui.label("Coach", "SectionTitle"))
    for i, d in enumerate(list(l.dialog)):
        def remove(e, d=d):
            l.dialog.remove(d)
            edit(index)

        f.add(ui.row(ui.text(str(d.at // Track.UNIT) + " m: " + d.text, "QuestReward"),
                     ui.secondary("Remove", "removeLine" + str(i), remove)))
    f.add(ui.secondary("Add a line", "addLine", lambda e: _addLine(l, index)))

    def delete(e):
        if Dialog.show("Delete?", "Delete " + l.name + "?", "Delete", "Keep"):
            pack.levels.remove(index)
            packeditor.show()

    f.add(ui.row(ui.primary("Playtest", "playtest",
                            lambda e: runform.playtest(levels.draft(pack, l), lambda: edit(index))),
                 ui.secondary("Delete level", "deleteLevel", delete)))
    f.show()


def _palette(catalog, timeline):
    c = Container(FlowLayout())
    group = ButtonGroup()
    ids = [Content.HURDLE, Content.BARRIER, Content.HAULER, Content.GAP, Content.COIN, Content.GEM, Content.MAGNET,
           Content.SHIELD, Content.BOOST]
    for d in packeditor.pack.defs:
        if isinstance(d, (ObstacleDef, PickupDef)):
            ids.append(d.id)

    def placer(id):
        return lambda level, metres, lane: _place(level, catalog, id, metres, lane)

    first = True
    for id in ids:
        b = _tool(group, id, "tool-" + id)
        b.addActionListener((lambda t: lambda e: timeline.setTool(t))(placer(id)))
        if first:
            b.setSelected(True)
            timeline.setTool(placer(id))
            first = False
        c.add(b)
    for m in ViewMode.values():
        b = _tool(group, "Cue " + modeName(m), "tool-cue-" + m.name())
        b.addActionListener((lambda m: lambda e: timeline.setTool(
            lambda level, metres, lane: _cue(level, m, metres)))(m))
        c.add(b)
    erase = _tool(group, "Erase", "tool-erase")
    erase.addActionListener(lambda e: timeline.setTool(placer(_ERASE)))
    c.add(erase)
    return c


def _tool(group, text, name):
    b = RadioButton(text)
    b.setToggle(True)
    b.setUIID("BoardTab")
    b.setName(name)
    group.add(b)
    return b


def _place(l, catalog, id, metres, lane):
    z = metres * Track.UNIT
    removed = False
    placements = l.placements
    for i in range(placements.size() - 1, -1, -1):
        p = placements.get(i)
        o = catalog.obstacle(p.defId)
        depth = 2 * Track.UNIT if o is None else max(Track.UNIT, o.depth)
        if p.lane == lane and p.z <= z < p.z + max(5 * Track.UNIT, depth):
            placements.remove(i)
            removed = True
    if id == _ERASE:
        return removed
    if placements.size() >= PackValidator.MAX_PLACEMENTS:
        ui.toast("That is as many pieces as a level can hold")
        return removed
    placements.add(Placement(z, id, lane))
    return True


def _cue(l, mode, metres):
    cues = l.cues
    for i in range(cues.size() - 1, -1, -1):
        if abs(cues.get(i).at - metres * Track.UNIT) < 10 * Track.UNIT:
            cues.remove(i)
    blend = 0 if metres == 0 else 30 * Track.UNIT
    c = ViewCue(metres * Track.UNIT, mode, blend)
    at = 0
    while at < cues.size() and cues.get(at).at < c.at:
        at += 1
    cues.add(at, c)
    return True


def _addLine(l, index):
    text = TextField("", "What the coach says", 40, TextField.ANY)
    at = TextField("0", "At metres", 6, TextField.NUMERIC)
    body = BoxLayout.encloseY(text, at)
    ok = Command("Add")
    if Dialog.show("Coach line", body, [ok, Command("Cancel")]) != ok or not text.getText().strip():
        return
    d = DialogLine(_parse(at.getText()) * Track.UNIT, "Coach", text.getText().strip(), 0)
    i = 0
    while i < l.dialog.size() and l.dialog.get(i).at <= d.at:
        i += 1
    l.dialog.add(i, d)
    edit(index)


def _parse(s):
    v = 0
    for ch in s[:6]:
        if "0" <= ch <= "9":
            v = v * 10 + ord(ch) - ord("0")
    return v


def _problemsOf(l, catalog):
    ps = Validator.check(l, catalog)
    if ps.isEmpty():
        return "Ready to publish."
    return "\n".join(str(ps.get(i)) for i in range(min(5, ps.size())))
