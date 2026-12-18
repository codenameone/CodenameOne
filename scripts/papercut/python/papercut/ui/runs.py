"""A run from the server's side: a ticket before it, the result after it.

The ticket is what makes a submitted score mean anything. It is issued
for one mode, carries the daily seed when there is one, and can be spent
once; the server then holds the score to ``ScoreBounds``. A guest, or a
player whose server does not answer, still plays -- the run is simply not
submitted."""
import math

from java.com.codename1.appkit import Net
from java.com.codenameone.examples.papercut.api import RunDto, StartRunDto
from java.java.lang import System

from papercut.engage import ads
from papercut.net import api, session
from papercut.play import arena as ar
from papercut.play import hud
from papercut.ui import ui
from papercut.ui.playform import PlayForm

_MODES = ["CLASSIC", "FOLD", "DAILY"]


def modeName(mode):
    return _MODES[mode]


def _seed(mode):
    from papercut.ui import homeform
    return homeform.dailySeed() if mode == ar.DAILY else System.currentTimeMillis()


# tag::papercut-run-flow[]
def play(mode):
    if session.user() is None:
        _start(mode, _seed(mode), None, 0)
        return

    def failed(status, message):
        def offline():
            ui.toast("Playing offline: this run will not reach the boards.")
            _start(mode, _seed(mode), None, 0)
        ui.later(offline)

    api.runs().start(StartRunDto(_MODES[mode]),
                     Net.to(lambda ticket: ui.later(lambda: _withErasers(mode, ticket)), failed))


def _withErasers(mode, ticket):
    """Spends the spare erasers bought in the shop on this run."""
    seed = ticket.seed() if mode == ar.DAILY else System.currentTimeMillis()

    def plain(status, message):
        ui.later(lambda: _start(mode, seed, ticket, 0))

    def got(wallet):
        spare = wallet.erasers()
        if spare <= 0 or mode == ar.FOLD:
            ui.later(lambda: _start(mode, seed, ticket, 0))
            return
        api.shop().useErasers(Net.to(lambda after: ui.later(lambda: _start(mode, seed, ticket, spare)), plain))

    api.shop().wallet(Net.to(got, plain))


def _start(mode, seed, ticket, erasers):
    f = PlayForm(mode, seed, lambda arena, form: _finished(arena, form, ticket))
    f.getView().getArena().addErasers(erasers)
    f.show()


def _finished(a, form, ticket):
    ads.betweenRuns(ui.adFree())
    if ticket is None:
        form.showOver(a, "Sign in to put runs on the boards" if session.user() is None else None)
        return
    # A run whose submission fails is not kept for later: its ticket is
    # single use and short lived, so a retry after the app restarts would
    # be refused anyway. A live game that wants one would queue it here.
    seconds = max(1, int(math.ceil(a.time)))
    run = RunDto(ticket.token(), ticket.mode(), a.score, a.kills, a.gates, seconds, a.peakMultiplier)
    api.runs().submit(run, Net.to(lambda result: ui.later(lambda: form.showOver(a, note(result))),
                                  lambda status, message: ui.later(
                                      lambda: form.showOver(a, "Not submitted: " + str(message)))))


def note(r):
    if not r.accepted():
        return "The server did not take this run" if r.message() is None else r.message()
    b = ""
    if r.newBest():
        b += "New best!  "
    if r.rank() > 0:
        b += "#" + str(r.rank()) + " of all time  "
    if r.coinsEarned() > 0:
        b += "+" + str(r.coinsEarned()) + " ink"
    if len(b) == 0:
        b += "Best " + hud.format(r.best())
    return b.strip()
# end::papercut-run-flow[]
