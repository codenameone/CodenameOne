"""The player's recent battles, each one a replay away."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import MultiButton

from skirmish.net import api
from skirmish.ui import nav, ui


def show():
    f = ui.form("Replays", "history")
    ui.back(f, nav.home)

    def got(lst):
        def fill():
            if lst.isEmpty():
                f.add(ui.text("No battles yet. Your online battles appear here, ready to replay.", "Empty"))
            for m in lst:
                b = MultiButton(_outcome(m.result()) + "  " + str(m.myCrowns()) + " - " + str(m.theirCrowns()))
                b.setUIID("HistoryRow")
                b.setUIIDLine1("HistoryWin" if m.result() > 0 else "HistoryLoss" if m.result() < 0
                               else "HistoryDraw")
                b.setTextLine2("vs " + m.opponentName() + "   " + ("+" if m.trophyChange() > 0 else "")
                               + str(m.trophyChange()) + " trophies")
                b.setName("match-" + m.id())
                b.addActionListener(_opener(m.id()))
                f.add(b)
            f.revalidate()
        ui.later(fill)

    api.game().history(Net.to(got, ui.failed))
    f.show()


def _opener(id):
    from skirmish.ui import replayform
    return lambda e: replayform.load(id)


def _outcome(result):
    return "Victory" if result > 0 else "Defeat" if result < 0 else "Draw"
