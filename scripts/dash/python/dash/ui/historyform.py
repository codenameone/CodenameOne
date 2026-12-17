"""The player's live races, newest first, each one a replay away."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import MultiButton

from dash.net import api
from dash.ui import nav, ui


def show():
    from dash.ui import replayform
    f = ui.form("Replays", "history")
    ui.back(f, nav.home)

    def got(lst):
        def fill():
            if lst.isEmpty():
                f.add(ui.text("No races yet. Your live races appear here, ready to replay.", "Empty"))
            for r in lst:
                b = MultiButton(place(r.place()) + " of " + str(r.runners()) + "   " + str(r.score()) + " pts")
                b.setUIID("HistoryRow")
                b.setUIIDLine1("HistoryWin" if r.place() == 0 else
                               "HistoryDraw" if r.place() * 2 < r.runners() else "HistoryLoss")
                b.setTextLine2(r.level() + "   " + ("+" if r.trophyChange() > 0 else "")
                               + str(r.trophyChange()) + " trophies")
                b.setName("race-" + r.id())
                b.addActionListener(_opener(r.id()))
                f.add(b)
            f.revalidate()
        ui.later(fill)

    api.game().history(Net.to(got, ui.failed))
    f.show()


def _opener(id):
    from dash.ui import replayform
    return lambda e: replayform.load(id)


def place(place):
    """0 is 1st, 1 is 2nd, and so on."""
    n = place + 1
    if 11 <= n % 100 <= 13:
        return str(n) + "th"
    return str(n) + {1: "st", 2: "nd", 3: "rd"}.get(n % 10, "th")
