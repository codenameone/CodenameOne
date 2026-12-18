"""The table's sounds: a card dealt, a card snapped down, chips, the bell
and a tomato, short mono WAVs mixed by a ``SoundPool``."""
from java.com.codename1.gaming import SoundPool
from java.com.codename1.ui import CN
from java.java.lang import System

DEAL = 0
SNAP = 1
CHIP = 2
BELL = 3
SPLAT = 4
_FILES = ["sfx_deal", "sfx_snap", "sfx_chip", "sfx_bell", "sfx_splat"]
# The shortest gap between two plays of one sound, in milliseconds.
_GAP = [50, 60, 50, 200, 80]
# Sounds waiting for their moment: [which, seconds left].
_pending = []

_pool = None
_EFFECTS = [None] * len(_FILES)
_LAST = [0] * len(_FILES)
_muted = False


def setMuted(m):
    global _muted
    _muted = m


def isMuted():
    return _muted


def load():
    """Loads the clips; quietly does nothing where audio is unavailable.

    Only a native mixer is used. Without one a pool falls back to a media
    player per voice, which a table dealing six hands at once would drown
    in, so the game stays silent instead (a CI runner with no audio device)."""
    global _pool
    if _pool is not None:
        return
    try:
        created = SoundPool.create(10)
        if not created.isNativeAccelerated():
            return
        for i in range(len(_FILES)):
            # CN, not Class: on ParparVM (iOS) Class.getResourceAsStream does not
            # read the application's bundled files and answers null.
            stream = CN.getResourceAsStream("/" + _FILES[i] + ".wav")
            if stream is not None:
                _EFFECTS[i] = created.load(stream, "audio/wav")
        _pool = created
    except Exception:
        _pool = None


def play(which, volume=1.0, rate=1.0):
    """Plays a sound at ``volume``, its pitch scaled by ``rate``."""
    if _muted or _pool is None or _EFFECTS[which] is None:
        return
    now = System.currentTimeMillis()
    if now - _LAST[which] < _GAP[which]:
        return
    _LAST[which] = now
    try:
        _pool.play(_EFFECTS[which], float(volume), 0.0, float(rate), 0)
    except Exception:
        # Sound is decoration; a failure must never stop a run.
        pass


def later(which, delay):
    """Plays a sound ``delay`` seconds of game time from now, so a card
    lands with its own snap."""
    if delay <= 0:
        play(which)
        return
    if len(_pending) < 32:
        _pending.append([which, delay])


def tick(dt):
    """Moves the waiting sounds on by ``dt`` seconds."""
    i = len(_pending) - 1
    while i >= 0:
        p = _pending[i]
        p[1] -= dt
        if p[1] <= 0:
            _pending.pop(i)
            play(p[0])
        i -= 1
