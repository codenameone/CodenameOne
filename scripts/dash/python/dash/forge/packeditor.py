"""Editing a pack: its name and description, its levels, its own obstacles
and pickups, what stands between it and publishing, and publishing it."""
import time

from java.com.codename1.appkit import Net
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import Command, Dialog, TextField
from java.com.codenameone.examples.dash.api import PackSaveDto
from java.com.codenameone.examples.dash.rules import ObstacleDef, PickupDef
from java.com.codenameone.examples.dash.rules.forge import PackCodec, Samples, Validator

from dash.forge import fields
from dash.net import api, session
from dash.ui import ui

# The pack being edited, shared with the level and piece editors.
pack = None

_DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz"


def _base36(n):
    out = ""
    while True:
        out = _DIGITS[n % 36] + out
        n //= 36
        if n == 0:
            return out


def create(name=None):
    global pack
    if name is None:
        field = TextField("", "Name your pack")
        field.setName("packName")
        go = Command("Create")
        if Dialog.show("New pack", field, [go, Command("Cancel")]) != go or not field.getText().strip():
            return
        name = field.getText().strip()
    id = fields.slug(name, "pack") + "-" + _base36(int(time.time() * 1000) % 46656)
    user = session.user()
    pack = Samples.blank(id, "" if user is None else user.displayName())
    pack.name = name
    save(show)


def open(id):
    def got(dto):
        def read():
            global pack
            try:
                pack = PackCodec.read(dto.content())
            except ValueError as e:
                ui.failed(0, "That draft could not be read: " + str(e))
                return
            show()
        ui.later(read)

    api.forge().draft(id, Net.to(got, ui.failed))


def show():
    from dash.forge import defeditor, forgehome, leveleditor
    from dash.ui import levelsform
    p = pack
    f = ui.form("Edit pack", "packEditor")
    ui.back(f, lambda: save(lambda: forgehome.show("mine")))

    def setName(v):
        p.name = v

    def setDescription(v):
        p.description = v

    f.add(fields.text("Name", "packName", p.name, 60, setName))
    f.add(fields.area("Description", "packDescription", p.description, Validator.MAX_LONG_TEXT, setDescription))

    f.add(ui.label("Levels", "SectionTitle"))
    f.add(fields.help("Each level is a track: a length, a speed, the obstacles and pickups along it "
                      "and where the camera swings between the side view and the chase view."))
    for i, l in enumerate(p.levels):
        f.add(_item(l.name, levelsform.describe(l), "level-" + l.id, (lambda at: lambda: leveleditor.edit(at))(i)))
    f.add(ui.secondary("Add a level", "addLevel", lambda e: leveleditor.create()))

    f.add(ui.label("Obstacles and pickups", "SectionTitle"))
    f.add(fields.help("Your own pieces, on top of the game's hurdles, barriers, haulers, gaps, coins "
                      "and power-ups. Every level in the pack can place them."))
    for i, d in enumerate(p.defs):
        edit = (lambda at: lambda: defeditor.edit(at))(i)
        if isinstance(d, ObstacleDef):
            f.add(_item(d.id, "Obstacle, " + defeditor.clearanceName(d.clearance), "def-" + d.id, edit))
        elif isinstance(d, PickupDef):
            f.add(_item(d.id, "Pickup, " + defeditor.kindName(d.kind), "def-" + d.id, edit))
    f.add(ui.row(ui.secondary("Add an obstacle", "addObstacle", lambda e: defeditor.create(True)),
                 ui.secondary("Add a pickup", "addPickup", lambda e: defeditor.create(False))))

    problems = Validator.check(p)
    if not problems.isEmpty():
        f.add(ui.label("Before it can be published", "SectionTitle"))
        for i in range(min(6, problems.size())):
            f.add(ui.text(problems.get(i), "ForgeProblem"))
    f.add(ui.row(ui.secondary("Save", "savePack", lambda e: save(lambda: ui.toast("Saved"))),
                 ui.primary("Publish", "publishPack", lambda e: _publish())))

    def delete(e):
        if Dialog.show("Delete?", "Players who have the link can no longer open it.", "Delete", "Keep"):
            api.forge().delete(p.id, Net.to(lambda s: ui.later(lambda: forgehome.show("mine")), ui.failed))

    f.add(ui.secondary("Delete pack", "deletePack", delete))
    f.show()


def _item(title, detail, name, open):
    b = MultiButton(title)
    b.setUIID("HistoryRow")
    b.setUIIDLine1("HistoryDraw")
    b.setTextLine2(detail)
    b.setName(name)
    b.addActionListener(lambda e: open())
    return b


def save(then):
    api.forge().saveDraft(PackSaveDto(PackCodec.write(pack)), Net.to(lambda s: ui.later(then), ui.failed))


def _publish():
    from dash.forge import packscreen
    problems = Validator.check(pack)
    if not Validator.isValid(pack):
        Dialog.show("Not yet", problems.get(0), "OK", None)
        return
    id = pack.id

    def published(s):
        def done():
            ui.toast("Published version " + str(s.version()))
            packscreen.show(id)
        ui.later(done)

    save(lambda: api.forge().publish(id, Net.to(published, ui.failed)))
