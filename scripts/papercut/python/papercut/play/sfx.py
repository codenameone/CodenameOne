"""The game's sounds: paper, plops and splashes, CC0 recordings converted to
short mono WAVs by ``tools/make-art.py``, mixed by a ``SoundPool``."""
from java.com.codename1.gaming import SoundPool
from java.com.codename1.ui import CN
from java.java.lang import System

SHOT = 0
POP = 1
POP2 = 2
SPLASH = 3
TEAR = 4
HIT = 5
BOOM = 6
BELL = 7
SPRING = 8
FLIP = 9
FLIP2 = 10
_FILES = ["sfx_shot", "sfx_pop", "sfx_pop2", "sfx_splash", "sfx_tear",
          "sfx_hit", "sfx_boom", "sfx_bell", "sfx_spring", "sfx_flip", "sfx_flip2"]
# The shortest gap between two plays of one sound, in milliseconds: a
# pencil firing eleven times a second must not drown everything else.
_GAP = [70, 40, 40, 60, 80, 50, 120, 200, 120, 60, 60]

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
    player per voice, which a game firing ten strokes a second would drown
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
