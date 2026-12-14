"""The safety number two people compare to know nobody sits between them:
sixty digits made from both identity keys, the same on both phones."""
from java.com.codename1.security import Hash

from parley.crypto import codec

_ITERATIONS = 1024


def of(me, myKey, them, theirKey):
    """The number ``me`` and ``them`` both see for these two keys."""
    mine = _half(me, myKey)
    theirs = _half(them, theirKey)
    joined = mine + theirs if me <= them else theirs + mine
    return " ".join(joined[i:i + 5] for i in range(0, len(joined), 5))


def _half(username, key):
    digest = codec.concat(bytes([0, 1]), key, codec.utf8(username))
    for _ in range(_ITERATIONS):
        digest = bytes(Hash.sha256(codec.concat(digest, key)))
    out = ""
    for chunk in range(6):
        value = 0
        for b in range(5):
            value = (value << 8) | (digest[chunk * 5 + b] & 0xff)
        out += str(value % 100000).rjust(5, "0")
    return out
