"""The files Forge packs use -- uploaded models and images -- kept on the
device by their SHA-256, so each is downloaded once however many packs share
it."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Log, Storage, Util
from java.com.codename1.util import Base64
from java.java.io import ByteArrayInputStream, IOException

from skirmish.net import api


def _key(sha):
    return "forge-file-" + sha


def has(sha):
    return Storage.getInstance().exists(_key(sha))


def open_(sha):
    """The file's bytes as a stream, or None when it is not on the device."""
    b = bytes_(sha)
    return None if b is None else ByteArrayInputStream(b)


def bytes_(sha):
    if not has(sha):
        return None
    try:
        stream = Storage.getInstance().createInputStream(_key(sha))
        try:
            return Util.readInputStream(stream)
        finally:
            stream.close()
    except IOException as e:
        Log.e(e)
        return None


def put(sha, data):
    try:
        out = Storage.getInstance().createOutputStream(_key(sha))
        try:
            out.write(data)
        finally:
            out.close()
    except IOException as e:
        Log.e(e)


def fetch(shas, done, failed):
    """Downloads every file of ``shas`` the device does not have yet, one
    after another, then runs ``done``."""
    missing = []
    for s in shas:
        if not has(s) and s not in missing:
            missing.append(s)
    _next(missing, done, failed)


def _next(missing, done, failed):
    if not missing:
        done()
        return
    sha = missing.pop(0)

    def got(a):
        if a.data() is not None:
            put(sha, Base64.decode(a.data().getBytes()))
        _next(missing, done, failed)

    api.forge().asset(sha, Net.to(got, failed))
