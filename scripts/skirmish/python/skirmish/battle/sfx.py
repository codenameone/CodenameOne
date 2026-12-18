"""The battle's sound effects, synthesized at start-up into short WAV clips
and played through a ``SoundPool``, which mixes overlapping voices with low
latency where the platform has a native mixer.

Swap ``tone`` for ``pool.load("/hit.wav")`` to use recorded sounds."""
import math

from java.com.codename1.gaming import SoundPool
from java.java.io import ByteArrayInputStream
from java.java.lang import System

_state = {"pool": None, "deploy": None, "hit": None, "boom": None, "muted": False, "lastHit": 0}


def setMuted(m):
    _state["muted"] = m


def isMuted():
    return _state["muted"]


def load():
    """Loads the clips; quietly does nothing where audio is unavailable.

    Only a native mixer is used. Without one, a pool falls back to a media
    player per voice -- in the simulator a browser engine per sound -- which
    a battle firing a hit every 60 ms would drown in, so the game stays
    silent instead (a simulator or CI runner with no audio device)."""
    if _state["pool"] is not None:
        return
    try:
        created = SoundPool.create(6)
        if not created.isNativeAccelerated():
            return
        _state["pool"] = created
        _state["deploy"] = created.load(ByteArrayInputStream(tone(660, 990, 90, 0.35)), "audio/wav")
        _state["hit"] = created.load(ByteArrayInputStream(tone(220, 140, 45, 0.25)), "audio/wav")
        _state["boom"] = created.load(ByteArrayInputStream(tone(110, 40, 380, 0.6)), "audio/wav")
    except Exception:
        _state["pool"] = None


def deploy():
    _play("deploy")


def hit():
    """Hits are many; one every 60 ms is enough to hear the fight."""
    now = System.currentTimeMillis()
    if now - _state["lastHit"] > 60:
        _state["lastHit"] = now
        _play("hit")


def boom():
    _play("boom")


def _play(name):
    e = _state[name]
    pool = _state["pool"]
    if not _state["muted"] and pool is not None and e is not None:
        try:
            pool.play(e)
        except Exception:
            # Sound is decoration; a failure must never stop a battle.
            pass


def tone(fromHz, toHz, millis, volume):
    """A mono 16-bit 22 kHz WAV of a square-ish tone sliding from ``fromHz``
    to ``toHz`` over ``millis``, fading out."""
    rate = 22050
    n = rate * millis // 1000
    out = bytearray(44 + n * 2)
    _header(out, n * 2, rate)
    phase = 0.0
    for i in range(n):
        t = i / n
        phase += (fromHz + (toHz - fromHz) * t) / rate
        wave = 1 if phase - math.floor(phase) < 0.5 else -1
        s = int(wave * volume * (1 - t) * 32767 * 0.5)
        out[44 + i * 2] = s & 0xff
        out[45 + i * 2] = (s >> 8) & 0xff
    return bytes(out)


def _header(b, dataLen, rate):
    b[0:4] = b"RIFF"
    _le32(b, 4, 36 + dataLen)
    b[8:16] = b"WAVEfmt "
    _le32(b, 16, 16)
    _le16(b, 20, 1)
    _le16(b, 22, 1)
    _le32(b, 24, rate)
    _le32(b, 28, rate * 2)
    _le16(b, 32, 2)
    _le16(b, 34, 16)
    b[36:40] = b"data"
    _le32(b, 40, dataLen)


def _le32(b, at, v):
    _le16(b, at, v & 0xffff)
    _le16(b, at + 2, (v >> 16) & 0xffff)


def _le16(b, at, v):
    b[at] = v & 0xff
    b[at + 1] = (v >> 8) & 0xff
