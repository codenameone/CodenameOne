"""The top fifty by trophies."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, Label
from java.com.codename1.ui.layouts import BorderLayout

from skirmish.net import api
from skirmish.ui import nav, ui


def show():
    f = ui.form("Leaders", "leaders")
    ui.back(f, nav.home)

    def got(lst):
        def fill():
            for l in lst:
                row = Container(BorderLayout())
                row.setUIID("LeaderTop" if l.rank() <= 3 else "LeaderRow")
                row.add(BorderLayout.WEST, Label("#" + str(l.rank()), "LeaderRank"))
                row.add(BorderLayout.CENTER, Label(l.displayName(), "LeaderName"))
                row.add(BorderLayout.EAST, Label(str(l.trophies()), "Trophies"))
                f.add(row)
            f.revalidate()
        ui.later(fill)

    api.game().leaderboard(50, Net.to(got, ui.failed))
    f.show()
