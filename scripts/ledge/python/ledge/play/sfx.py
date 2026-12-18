"""The game's sounds, by the names ``com.codename1.gaming.platformer.view.Feedback``
asks for. Every one is synthesised by ``tools/make-art.py``."""
from java.com.codename1.gaming import SoundPool
from java.com.codename1.ui import CN
from java.java.lang import System

_NAMES = ["jump", "land", "coin", "gem", "hurt", "death", "stomp", "fire",
          "impact", "checkpoint", "bounce", "open", "crumble", "dash", "complete", "gameover", "switch",
          "pickup", "ui"]
# The shortest gap between two plays of one sound, in milliseconds, so a
# row of coins sounds like a run of notes and not a buzz.
MIN_GAP = 45
_EFFECTS = {}
_LAST = {}
_pool = None
_muted = False


def load():
    """Loads every sound once. Harmless to call again, and silent where the port
    has no low-latency audio."""
    global _pool
    if _pool is not None:
        return
    try:
        created = SoundPool.create(12)
        if not created.isNativeAccelerated():
            return
        for n in _NAMES:
            # CN, not Class: on ParparVM (iOS) Class.getResourceAsStream does not
            # read the application's bundled files and answers null.
            stream = CN.getResourceAsStream("/sfx_" + n + ".wav")
            if stream is not None:
                _EFFECTS[n] = created.load(stream, "audio/wav")
        _pool = created
    except Exception:
        _pool = None


def isMuted():
    return _muted


def setMuted(m):
    global _muted
    _muted = m


def play(name, volume=1.0, rate=1.0):
    """Plays a sound. Unknown names are ignored."""
    global _pool
    if _muted or _pool is None:
        return
    fx = _EFFECTS.get(name)
    if fx is None:
        return
    now = System.currentTimeMillis()
    last = _LAST.get(name)
    if last is not None and now - last < MIN_GAP:
        return
    _LAST[name] = now
    try:
        _pool.play(fx, float(volume), 0.0, float(rate), 0)
    except Exception:
        # Sound is decoration; a failure must never stop a run.
        pass
