"""Tells dispatch where a technician is while they work their day.

The crew map and the planner's travel estimates both read the last position
reported, so it is sent at most once a minute and only when it moved by more
than a city block: a technician sitting at a site for two hours costs the
server nothing. Precise tracking -- and with it reporting from the background
-- is on only while a job is under way, from leaving for it to finishing it.
"""
from java.com.codename1.appkit import Net
from java.com.codenameone.examples.fieldline.api import LocationDto
from java.java.lang import System

from fieldline.map import locator, maps
from fieldline.net import api

_EVERY = 60000
_MOVED_METERS = 120


class _State:
    on = False
    precise = False
    sentAt = 0
    sent = None


_s = _State()


def _watcher(state, where):
    if state == locator.FOUND or state == locator.SIMULATED:
        _report(where)


def start(underWay):
    """Starts reporting. ``underWay`` asks for the precise, background
    search."""
    if not _s.on:
        _s.on = True
        locator.watch(_watcher)
    if _s.precise != underWay:
        _s.precise = underWay
        locator.track(underWay)


def stop():
    """Stops reporting: signed out, or in the dispatcher's seat."""
    if _s.on:
        _s.on = False
        locator.unwatch(_watcher)
    if _s.precise:
        _s.precise = False
        locator.track(False)


def running():
    return _s.on


def paused():
    """The app went to the background: the plain search is put down by the
    locator; a job under way keeps the precise one."""
    # Nothing of its own: locator decides what survives the background.


def resumed():
    if _s.on:
        _s.sentAt = 0


def _report(where):
    if not _s.on or where is None:
        return
    now = System.currentTimeMillis()
    far = _s.sent is None or maps.meters(_s.sent, where) > _MOVED_METERS
    if (not far and now - _s.sentAt < _EVERY * 5) or (far and now - _s.sentAt < _EVERY):
        return
    _s.sentAt = now
    _s.sent = where
    # Best effort: the next fix tries again.
    api.field().reportLocation(LocationDto(where.getLatitude(), where.getLongitude()),
                               Net.to(lambda answer: None, lambda status, message: None))
