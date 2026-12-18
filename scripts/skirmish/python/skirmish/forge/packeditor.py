"""Editing a pack: its name and description, its own cards, arenas, missions
and campaigns, what stands between it and publishing, and publishing it."""
import time

from java.com.codename1.appkit import Net
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import Command, Dialog, TextField
from java.com.codenameone.examples.skirmish.api import PackSaveDto
from java.com.codenameone.examples.skirmish.rules import Arena, CardDef
from java.com.codenameone.examples.skirmish.rules.forge import PackCodec, Samples, Validator

from skirmish.forge import fields
from skirmish.net import api, session
from skirmish.ui import ui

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
            from skirmish.battle import forgefiles
            try:
                pack = PackCodec.read(dto.content())
            except ValueError as e:
                ui.failed(0, "That draft could not be read: " + str(e))
                return
            files = [a.sha256 for a in pack.assets]
            forgefiles.fetch(files, lambda: ui.later(show), ui.failed)
        ui.later(read)

    api.forge().draft(id, Net.to(got, ui.failed))


def kind(k):
    return "Building" if k == CardDef.BUILDING else "Spell" if k == CardDef.SPELL \
        else "Tower" if k == CardDef.TOWER else "Troop"


def show():
    from skirmish.forge import (arenaeditor, campaigneditor, cardeditor, forgehome, missioneditor)
    p = pack
    f = ui.form("Edit pack", "packEditor")
    ui.back(f, lambda: save(lambda: forgehome.show("mine")))

    def setName(v):
        p.name = v

    def setDescription(v):
        p.description = v

    f.add(fields.text("Name", "packName", p.name, 60, setName))
    f.add(fields.area("Description", "packDescription", p.description, Validator.MAX_LONG_TEXT, setDescription))

    f.add(ui.label("Characters and cards", "SectionTitle"))
    f.add(fields.help("Your own troops, buildings, spells and towers. A pack's missions can use these "
                      "and every card of the game."))
    for i in range(p.cards.size()):
        c = p.cards.get(i)
        f.add(_item(c.name, kind(c.kind) + ", " + str(c.cost) + " elixir", "card-" + c.id,
                    (lambda at: lambda: cardeditor.edit(at))(i)))
    f.add(ui.stone("Add a card", "addCard", lambda e: cardeditor.create()))

    f.add(ui.label("Arenas", "SectionTitle"))
    for i in range(p.arenas.size()):
        a = p.arenas.get(i)
        lanes = a.laneCount()
        f.add(_item(a.name(), "%d x %d tiles, %d %s" % (a.width() // Arena.TILE, a.height() // Arena.TILE, lanes,
                                                      "lane" if lanes == 1 else "lanes"),
                    "arena-" + a.id(), (lambda at: lambda: arenaeditor.edit(at))(i)))
    f.add(ui.stone("Add an arena", "addArena", lambda e: arenaeditor.create()))

    f.add(ui.label("Missions", "SectionTitle"))
    for i in range(p.missions.size()):
        m = p.missions.get(i)
        f.add(_item(m.name, m.briefing, "mission-" + m.id, (lambda at: lambda: missioneditor.edit(at))(i)))
    f.add(ui.stone("Add a mission", "addMission", lambda e: missioneditor.create()))

    f.add(ui.label("Campaigns", "SectionTitle"))
    f.add(fields.help("A campaign puts missions in order, with a story before and after. Each mission "
                      "opens once the one before it is won."))
    for i in range(p.campaigns.size()):
        c = p.campaigns.get(i)
        f.add(_item(c.name, str(c.missions.size()) + " missions", "campaign-" + c.id,
                    (lambda at: lambda: campaigneditor.edit(at))(i)))
    f.add(ui.stone("Add a campaign", "addCampaign", lambda e: campaigneditor.create()))

    problems = Validator.check(p)
    if not problems.isEmpty():
        f.add(ui.label("Before it can be published", "SectionTitle"))
        for i in range(min(6, problems.size())):
            f.add(ui.text(problems.get(i), "ForgeProblem"))
    f.add(ui.row(ui.stone("Save", "savePack", lambda e: save(lambda: ui.toast("Saved"))),
                 ui.wood("Publish", "publishPack", lambda e: _publish())))

    def delete(e):
        if Dialog.show("Delete?", "Players who have the link can no longer open it.", "Delete", "Keep"):
            api.forge().delete(p.id, Net.to(lambda s: ui.later(lambda: forgehome.show("mine")), ui.failed))

    f.add(ui.stone("Delete pack", "deletePack", delete))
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
    from skirmish.forge import packscreen
    problems = Validator.check(pack)
    if not problems.isEmpty():
        Dialog.show("Not yet", problems.get(0), "OK", None)
        return
    id = pack.id

    def published(s):
        def done():
            ui.toast("Published version " + str(s.version()))
            packscreen.show(id)
        ui.later(done)

    save(lambda: api.forge().publish(id, Net.to(published, ui.failed)))
