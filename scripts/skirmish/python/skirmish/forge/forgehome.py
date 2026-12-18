"""The Forge's front door: the game's own campaigns, what other players
made, and the way into making a pack."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import GridLayout

from skirmish.net import api
from skirmish.ui import nav, ui

_SCOPES = ["official", "popular", "new", "mine"]
_TITLES = ["Official", "Popular", "New", "Yours"]


def show(scope="official"):
    from skirmish.forge import packeditor
    f = ui.form("Forge", "forge")
    ui.back(f, nav.home)
    tabs = Container(GridLayout(1, len(_SCOPES)))
    for i, s in enumerate(_SCOPES):
        tabs.add(ui.button(_TITLES[i], "ForgeTabOn" if s == scope else "ForgeTab", "forge-" + s,
                           (lambda s: lambda e: show(s))(s)))
    f.add(tabs)
    f.add(ui.wood("Create a pack", "forgeCreate", lambda e: packeditor.create()))
    mine = scope == "mine"

    def got(lst):
        def fill():
            if lst.isEmpty():
                f.add(ui.text("Nothing yet. A pack holds your own cards, arenas and missions; create one and "
                              "share it with friends." if mine else "No packs here yet.", "Empty"))
            for p in lst:
                f.add(_row(p, mine))
            f.revalidate()
        ui.later(fill)

    api.forge().packs(scope, Net.to(got, ui.failed))
    f.show()


def _row(p, mine):
    from skirmish.forge import packeditor, packscreen
    b = MultiButton(p.name() or p.id())
    b.setUIID("HistoryRow")
    b.setUIIDLine1("ForgeOfficial" if p.official() else "HistoryDraw")
    line = "by " + p.author() + "  " + str(p.missions()) + (" mission" if p.missions() == 1 else " missions")
    if p.ratings() > 0:
        line += "  " + str(p.rating() // 10) + "." + str(p.rating() % 10) + " stars"
    b.setTextLine2(line)
    if mine:
        b.setTextLine3("Draft, not published" if p.version() == 0 else "Version " + str(p.version()) + ", "
                       + p.status() + (", files waiting for review" if p.pendingAssets() else ""))
    b.setName("pack-" + p.id())

    def open(e):
        if mine and p.version() == 0:
            packeditor.open(p.id())
        else:
            packscreen.show(p.id())

    b.addActionListener(open)
    return b
