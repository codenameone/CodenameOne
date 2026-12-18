"""Editing one of a pack's own pieces: an obstacle (how it is cleared, its
size, whether it ends the run) or a pickup (its kind, points and duration)."""
from java.com.codename1.ui import Command, Dialog, TextField
from java.com.codenameone.examples.dash.rules import Clearance, ObstacleDef, PickupDef, PickupKind, Track

from dash.forge import fields, packeditor
from dash.ui import ui

_CLEARANCES = ["Jump it", "Slide under it", "Change lanes"]
_KINDS = ["Coin", "Gem", "Magnet", "Shield", "Boost"]


def clearanceName(c):
    return _CLEARANCES[c.ordinal()]


def kindName(k):
    return _KINDS[k.ordinal()]


def create(obstacle):
    name = TextField("", "Name, e.g. log" if obstacle else "Name, e.g. star")
    name.setName("defName")
    go = Command("Create")
    if Dialog.show("New obstacle" if obstacle else "New pickup", name, [go, Command("Cancel")]) != go \
            or not name.getText().strip():
        return
    id = _unique("u-" + fields.slug(name.getText().strip(), "piece"))
    defs = packeditor.pack.defs
    if obstacle:
        defs.add(ObstacleDef(id, Clearance.JUMP, Track.UNIT, 500, False))
    else:
        defs.add(PickupDef(id, PickupKind.COIN, 5, 0))
    edit(defs.size() - 1)


def _unique(id):
    out = id
    n = 2
    while packeditor.pack.catalog().has(out):
        out = id + "-" + str(n)
        n += 1
    return out


def edit(index):
    defs = packeditor.pack.defs
    d = defs.get(index)
    f = ui.form("Edit piece", "defEditor")
    ui.back(f, packeditor.show)
    if isinstance(d, ObstacleDef):
        o = [d]

        def put(clearance=None, depth=None, height=None, lethal=None):
            c = o[0]
            o[0] = ObstacleDef(c.id, c.clearance if clearance is None else clearance,
                               c.depth if depth is None else depth, c.height if height is None else height,
                               c.lethal if lethal is None else lethal)
            defs.set(index, o[0])

        f.add(ui.label(d.id, "SectionTitle"))
        f.add(fields.choice("Way past", "defClearance", _CLEARANCES, d.clearance.ordinal(),
                            lambda i: put(clearance=Clearance.values()[i])))
        f.add(fields.tenths("Depth", "defDepth", d.depth // 100, 5, 80, 5, "m", lambda v: put(depth=v * 100)))
        f.add(fields.tenths("Height", "defHeight", d.height // 100, 0, 30, 1, "m", lambda v: put(height=v * 100)))
        f.add(fields.help("A height of 0 is a gap in the floor. A lethal piece ends the run; the others "
                          "only stumble the runner."))
        f.add(fields.check("Lethal", "defLethal", d.lethal, lambda v: put(lethal=v)))
    elif isinstance(d, PickupDef):
        k = [d]

        def put(kind=None, points=None, ticks=None):
            c = k[0]
            k[0] = PickupDef(c.id, c.kind if kind is None else kind, c.points if points is None else points,
                             c.ticks if ticks is None else ticks)
            defs.set(index, k[0])

        f.add(ui.label(d.id, "SectionTitle"))
        f.add(fields.choice("Kind", "defKind", _KINDS, d.kind.ordinal(), lambda i: put(kind=PickupKind.values()[i])))
        f.add(fields.stepper("Points", "defPoints", d.points, 0, 500, 5, "", lambda v: put(points=v)))
        f.add(fields.stepper("Lasts", "defTicks", d.ticks // 60, 0, 30, 1, "s", lambda v: put(ticks=v * 60)))

    def delete(e):
        if Dialog.show("Delete?", "Levels that place it will stop validating.", "Delete", "Keep"):
            defs.remove(index)
            packeditor.show()

    f.add(ui.secondary("Delete piece", "deleteDef", delete))
    f.show()
