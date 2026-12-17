"""The Forge: packs of levels players make, by official, popular, new and
your own, and the way into making one."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.layouts import GridLayout

from dash.net import api
from dash.ui import kit, nav, ui
from dash.util import strHash

_SCOPES = ["official", "popular", "new", "mine"]
_TITLES = ["Official", "Popular", "New", "Yours"]
_THEMES = ["neon", "ember", "daybreak"]


def show(scope="official"):
    from dash.forge import packeditor
    f = ui.form("Forge", "forge")
    ui.back(f, nav.home)
    tabs = Container(GridLayout(1, len(_SCOPES)))
    for i, s in enumerate(_SCOPES):
        tabs.add(ui.button(_TITLES[i], "ForgeTabOn" if s == scope else "ForgeTab", "forge-" + s,
                           (lambda s: lambda e: show(s))(s)))
    f.add(tabs)
    f.add(ui.primary("Create a pack", "forgeCreate", lambda e: packeditor.create()))
    mine = scope == "mine"

    def got(lst):
        def fill():
            if lst.isEmpty():
                f.add(ui.text("Nothing yet. A pack holds your own levels and obstacles; create one and "
                              "share it with friends." if mine else "No packs here yet.", "Empty"))
            for p in lst:
                f.add(_row(p, mine))
            if scope == "official":
                f.add(ui.text("Levels players make show up under Popular and New. "
                              "Make your own with Create a pack.", "Empty"))
            f.revalidate()
        ui.later(fill)

    api.forge().packs(scope, Net.to(got, ui.failed))
    f.show()


def _row(p, mine):
    from dash.forge import packeditor, packscreen
    b = MultiButton(p.name() or p.id())
    b.setUIID("HistoryRow")
    b.setUIIDLine1("ForgeOfficial" if p.official() else "HistoryDraw")
    line = "by " + p.author() + "  " + str(p.levels()) + (" level" if p.levels() == 1 else " levels")
    if p.ratings() > 0:
        line += "  " + str(p.rating() // 10) + "." + str(p.rating() % 10) + " stars"
    b.setTextLine2(line)
    if mine:
        b.setTextLine3("Draft, not published" if p.version() == 0 else "Version " + str(p.version()) + ", "
                       + p.status() + (", files waiting for review" if p.pendingAssets() else ""))
    pick = (strHash(p.id()) & 0x7fffffff) % len(_THEMES)
    th = CN.convertToPixels(12)
    b.setIcon(kit.thumb(_THEMES[pick], th * 3 // 5, th))
    b.setName("pack-" + p.id())

    def open(e):
        if mine and p.version() == 0:
            packeditor.open(p.id())
        else:
            packscreen.show(p.id())

    b.addActionListener(open)
    return b
