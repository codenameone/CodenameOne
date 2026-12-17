"""A run from the server's side: a ticket before it, the result after it.

The ticket fixes the seed the level is played with and can be spent once.
After the run the app sends its input log -- not its score. The server
replays the log through the same simulation and scores what it saw, so a
patched client gains nothing. A guest, or a player whose server does not
answer, still plays; the run is simply not submitted, and the stars are
kept on the device."""
from java.com.codename1.appkit import Net
from java.com.codename1.gaming.platformer import Replay
from java.com.codename1.io import Preferences
from java.com.codenameone.examples.ledge.api import RunDto, StartRunDto
from java.com.codenameone.examples.ledge.levels import LevelPack, Scoring
from java.java.lang import System

from ledge.engage import ads
from ledge.net import api, session
from ledge.play.hud import Hud
from ledge.ui import ui
from ledge.ui.playform import PlayForm

# The level argument that means today's challenge.
DAILY = "daily"

_LOCAL = "ledge.progress"

_pilot = None
_ghostSeed = 0
_ghostLog = None


def pilotNext(log):
    """Drives the next run from a recorded input log instead of the player,
    from its very first tick. The end-to-end tests play real levels this
    way; the run is submitted like any other, and the server replays it
    like any other."""
    global _pilot
    _pilot = log


def race(level, seed, log):
    """Starts a level with a recorded run raced beside the player."""
    global _ghostSeed, _ghostLog
    _ghostSeed = seed
    _ghostLog = log
    play(level)


def watch(index, seed, log, who):
    """Plays a recorded run back, start to finish, with nothing submitted:
    the best run on a board, a friend's, or the shipped solution."""
    f = PlayForm(index, seed, False, lambda view, form: form.showResult(view, -1, who + "'s run"))
    f.getView().setAutopilot(log)
    f.show()


def _form(index, seed, daily, outcome):
    global _pilot, _ghostLog
    f = PlayForm(index, seed, daily, outcome)
    if _pilot is not None:
        f.getView().setAutopilot(_pilot)
        _pilot = None
    if _ghostLog is not None:
        f.getView().race(_ghostSeed, _ghostLog)
        _ghostLog = None
    return f


# tag::ledge-run-flow[]
def play(level):
    """Starts a level by id, or the daily challenge."""
    if session.user() is None:
        _offline(level)
        return

    def failed(status, message):
        def toast():
            ui.toast("Playing offline: this run will not reach the boards.")
            _offline(level)
        ui.later(toast)

    api.runs().start(StartRunDto(level), Net.to(lambda ticket: ui.later(lambda: _start(ticket)), failed))


def _offline(level):
    daily = DAILY == level
    day = System.currentTimeMillis() // 86400000
    index = Scoring.dailyLevel(day) if daily else max(0, LevelPack.indexOf(level))
    _form(index, day if daily else System.currentTimeMillis(), daily,
          lambda view, form: _finished(view, form, None)).show()


def _start(ticket):
    index = max(0, LevelPack.indexOf(ticket.level()))
    _form(index, ticket.seed(), ticket.daily(), lambda view, form: _finished(view, form, ticket)).show()


def _finished(view, form, ticket):
    ads.betweenRuns(ui.adFree())
    w = view.getWorld()
    local = Replay.Result(w)
    if local.isComplete():
        _remember(view.getLevelIndex(), Scoring.stars(view.getLevelIndex(), local))
    if ticket is None or not local.isComplete():
        note = None
        if session.user() is None and local.isComplete():
            note = "Sign in to put your runs on the boards"
        form.showResult(view, -1, note)
        return
    # A run whose submission fails is not kept for later: its ticket is
    # single use and short lived, so a retry after the app restarts would
    # be refused anyway. A live game that wants one would queue it here.
    run = RunDto(ticket.token(), view.getLog().encode(), local.getTicks(), local.getHash())

    def accepted(result):
        def done():
            session.refreshUser(lambda: None, lambda s, m: None)
            form.showResult(view, result.stars() if result.accepted() else -1, note(result))
        ui.later(done)

    def rejected(status, message):
        ui.later(lambda: form.showResult(view, -1, "Not submitted: " + message))

    api.runs().submit(run, Net.to(accepted, rejected))


def note(r):
    if not r.accepted():
        return "The server did not take this run" if r.message() is None else r.message()
    b = ""
    if r.newBest():
        b += "New best!  "
    if r.rank() > 0:
        b += "#" + str(r.rank()) + " on the board  "
    if r.coinsEarned() > 0:
        b += "+" + str(r.coinsEarned()) + " coins"
    if len(b) == 0:
        b += "Best " + Hud.format(r.best())
    return b.strip()
# end::ledge-run-flow[]


def stars(index):
    """Stars earned on a level, the better of the server's record and this
    device's."""
    best = _digit(Preferences.get(_LOCAL, ""), index)
    if session.user() is not None:
        best = max(best, _digit(session.user().progress(), index))
    return best


def unlocked(index):
    """Whether a level can be played: the first always, the rest once the
    level before has been cleared."""
    return index == 0 or stars(index - 1) > 0


def totalStars():
    """Stars over every level."""
    n = 0
    for i in range(len(LevelPack.IDS)):
        n += stars(i)
    return n


def _digit(progress, index):
    if progress is None or index >= len(progress):
        return 0
    d = ord(progress[index]) - ord("0")
    return 0 if d < 0 or d > 3 else d


def _remember(index, stars):
    p = Preferences.get(_LOCAL, "")
    b = p
    while len(b) < len(LevelPack.IDS):
        b += "0"
    if stars > _digit(p, index):
        b = b[:index] + chr(ord("0") + stars) + b[index + 1:]
        Preferences.set(_LOCAL, b)
