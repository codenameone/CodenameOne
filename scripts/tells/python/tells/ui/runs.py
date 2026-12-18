"""A session from the server's side: a ticket before it, the result after.

The ticket is what makes a submitted score mean anything. It is issued for
one mode, carries the daily seed when there is one, and can be spent once;
the server then holds the chips to ``ScoreBounds``. A guest, or a player
whose server does not answer, still plays -- the session is simply not
submitted. The royale is not here: the server deals it."""
from java.com.codename1.appkit import Net
from java.com.codenameone.examples.tells.api import RunDto, StartRunDto
from java.java.lang import System

from tells.engage import ads
from tells.net import api, session
from tells.play import hud
from tells.play import table as tb
from tells.ui import ui

_MODES = ["SOLO", "TRAINER", "DAILY", "ROYALE"]


def modeName(mode):
    return _MODES[mode]


def _seed(mode):
    from tells.ui import homeform
    return homeform.dailySeed() if mode == tb.DAILY else System.currentTimeMillis()


# tag::tells-run-flow[]
def play(mode):
    if session.user() is None:
        _start(mode, _seed(mode), None, 0)
        return

    def failed(status, message):
        def offline():
            ui.toast("Playing offline: this session will not reach the boards.")
            _start(mode, _seed(mode), None, 0)
        ui.later(offline)

    api.runs().start(StartRunDto(_MODES[mode]),
                     Net.to(lambda ticket: ui.later(lambda: _withRebuys(mode, ticket)), failed))


def _withRebuys(mode, ticket):
    """Spends the spare rebuys bought in the shop on this run."""
    seed = ticket.seed() if mode == tb.DAILY else System.currentTimeMillis()

    def plain(status, message):
        ui.later(lambda: _start(mode, seed, ticket, 0))

    def got(wallet):
        spare = wallet.rebuys()
        if spare <= 0 or mode == tb.TRAINER:
            ui.later(lambda: _start(mode, seed, ticket, 0))
            return
        api.shop().useRebuys(Net.to(lambda after: ui.later(lambda: _start(mode, seed, ticket, spare)), plain))

    api.shop().wallet(Net.to(got, plain))


def _start(mode, seed, ticket, rebuys):
    from tells.ui import playform, trainerform
    user = session.user()
    back = None if user is None else user.cardBack()

    def done(table, form):
        _finished(table, form, ticket)
    if mode == tb.TRAINER:
        f = trainerform.create(seed, back, done)
    else:
        f = playform.PlayForm(mode, seed, back, done)
    f.getTable().addRebuys(rebuys)
    f.show()


def _finished(t, form, ticket):
    ads.betweenRuns(ui.adFree())
    if ticket is None:
        form.showOver(t, "Sign in to put your chips on the boards" if session.user() is None else None)
        return
    # A session whose submission fails is not kept for later: its ticket is
    # single use and short lived, so a retry after the app restarts would be
    # refused anyway.
    run = RunDto(ticket.token(), ticket.mode(), t.score(), t.hands, t.wins, t.seconds(), t.faceScore)
    api.runs().submit(run, Net.to(lambda result: ui.later(lambda: form.showOver(t, note(result))),
                                  lambda status, message: ui.later(
                                      lambda: form.showOver(t, "Not submitted: " + str(message)))))


def note(r):
    if not r.accepted():
        return "The server did not take this run" if r.message() is None else r.message()
    b = ""
    if r.newBest():
        b += "New best!  "
    if r.rank() > 0:
        b += "#" + str(r.rank()) + " of all time  "
    if r.coinsEarned() > 0:
        b += "+" + str(r.coinsEarned()) + " coins"
    if len(b) == 0:
        b += "Best " + hud.format(r.best())
    return b.strip()
# end::tells-run-flow[]
