"""A campaign: missions in order, with a story before and after."""
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.skirmish.rules.forge import CampaignDef, Validator

from skirmish.forge import fields, packeditor
from skirmish.ui import ui


def create():
    c = CampaignDef()
    cid = "campaign"
    n = 2
    while packeditor.pack.campaign(cid) is not None:
        cid = "campaign-%d" % n
        n += 1
    c.id = cid
    c.name = packeditor.pack.name
    for m in packeditor.pack.missions:
        c.missions.add(m.id)
    packeditor.pack.campaigns.add(c)
    _Editor(packeditor.pack.campaigns.size() - 1).show()


def edit(index):
    _Editor(index).show()


class _Editor:
    def __init__(self, index):
        self._index = index
        self._c = packeditor.pack.campaigns.get(index)

    def show(self):
        c = self._c
        p = packeditor.pack
        f = ui.form("Campaign", "campaignEditor")
        ui.back(f, packeditor.show)

        def setName(v):
            c.name = v

        def setIntro(v):
            c.intro = v

        def setOutro(v):
            c.outro = v

        def setFinale(v):
            c.finaleStars = v

        f.add(fields.text("Name", "campaignName", c.name, 40, setName))
        f.add(fields.area("Before the first mission", "campaignIntro", c.intro, Validator.MAX_LONG_TEXT, setIntro))
        f.add(fields.area("After the last", "campaignOutro", c.outro, Validator.MAX_LONG_TEXT, setOutro))
        f.add(ui.label("Missions, in order", "SectionTitle"))
        for i in range(c.missions.size()):
            m = p.mission(c.missions.get(i))
            row = Container(BorderLayout())
            row.setUIID("ForgeRow")
            row.add(BorderLayout.CENTER, ui.label("%d. %s" % (i + 1, c.missions.get(i) if m is None else m.name),
                                                  "ForgeLabel"))
            row.add(BorderLayout.EAST, BoxLayout.encloseX(
                ui.button("Up", "ForgeStep", "campaign-up-%d" % i, lambda e, at=i: self._move(at, -1)),
                ui.button("Down", "ForgeStep", "campaign-down-%d" % i, lambda e, at=i: self._move(at, 1)),
                ui.button("x", "ForgeStep", "campaign-remove-%d" % i, lambda e, at=i: self._remove(at))))
            f.add(row)
        for m in p.missions:
            if not c.missions.contains(m.id):
                f.add(ui.stone("Add " + m.name, "campaign-add-" + m.id, lambda e, mid=m.id: self._add(mid)))
        f.add(fields.stepper("Stars to open the finale", "campaignFinale", c.finaleStars, 0,
                             3 * max(1, c.missions.size() - 1), 1, "", setFinale))
        f.add(ui.row(ui.stone("Done", "campaignDone", lambda e: packeditor.show()),
                     ui.stone("Delete campaign", "campaignDelete", lambda e: self._delete())))
        f.show()

    def _add(self, mid):
        self._c.missions.add(mid)
        self.show()

    def _remove(self, at):
        self._c.missions.remove(at)
        self.show()

    def _delete(self):
        packeditor.pack.campaigns.remove(self._index)
        packeditor.show()

    def _move(self, at, by):
        to = at + by
        if to < 0 or to >= self._c.missions.size():
            return
        s = self._c.missions.remove(at)
        self._c.missions.add(to, s)
        self.show()
