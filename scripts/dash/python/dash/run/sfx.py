"""The run's sound effects: short square-wave sweeps synthesized into WAV
bytes at start, played from a native sound pool. Where the platform has no
native pool the game is simply silent."""
import math

from java.com.codename1.gaming import SoundPool
from java.java.io import ByteArrayInputStream
from java.java.lang import System

_pool = None
_sounds = {}
_muted = False
_lastCoin = 0


def setMuted(m):
    global _muted
    _muted = m


def isMuted():
    return _muted


def load():
    global _pool
    if _pool is not None:
        return
    try:
        created = SoundPool.create(6)
        if not created.isNativeAccelerated():
            return
        _pool = created
        for name, args in (("coin", (990, 1480, 60, 0.25)), ("jump", (330, 660, 110, 0.3)),
                           ("stumble", (220, 120, 140, 0.35)), ("crash", (110, 40, 420, 0.6)),
                           ("power", (440, 1320, 260, 0.35))):
            _sounds[name] = _pool.load(ByteArrayInputStream(tone(*args)), "audio/wav")
    except Exception:
        _pool = None


def coin():
    global _lastCoin
    now = System.currentTimeMillis()
    if now - _lastCoin > 50:
        _lastCoin = now
        _play("coin")


def jump():
    _play("jump")


def stumble():
    _play("stumble")


def crash():
    _play("crash")


def power():
    _play("power")


def _play(name):
    e = _sounds.get(name)
    if not _muted and _pool is not None and e is not None:
        try:
            _pool.play(e)
        except Exception:
            pass


def tone(fromHz, toHz, millis, volume):
    """A 16-bit mono WAV sweeping from one pitch to another and fading out."""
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
