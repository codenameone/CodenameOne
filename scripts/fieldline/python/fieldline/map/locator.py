"""Where the device is.

On a phone, and in a browser, that is the position the platform reports. In
the simulator there is no position worth the name, so the app stands at a
fixed point instead, which simulated() reports, so a screen can tell a
position that will never change from one that has not yet.

Nothing here waits. The platform answers when it answers -- after the user has
dealt with a permission prompt, which may be never -- so here() is always the
best answer there is at that moment, and a screen that wants to follow the
search watch()es it: the position when it comes, or that it was refused, or
that there is none to be had, or that nothing has been heard yet. The screen
stays usable through all of them, on the middle of the demo city until
something better is known.

A watcher is a callable ``watcher(state, where)``, called on the event thread
every time the search gets somewhere: ``where`` is the position for FOUND and
otherwise where the app stands in the meantime.
"""
from java.com.codename1.location import LocationListener, LocationManager, LocationRequest
from java.com.codename1.maps import LatLng
from java.com.codename1.ui import CN

from fieldline import appconfig

# Positions are made up; nothing is being looked for.
SIMULATED = 0
# Asked, and not answered yet.
SEARCHING = 1
# here() is where the device is.
FOUND = 2
# The user, or a setting, refused.
DENIED = 3
# The platform has no position to give.
UNAVAILABLE = 4
# Still not answered after _PATIENCE: a prompt nobody has dealt with, or a
# fix that is slow to come. An answer is still taken when it does.
SLOW = 5

# How long a search may go unanswered before a screen says so.
_PATIENCE = 8000
# How often a tracking search asks for a position.
_TRACK_MILLIS = 5000


class _State:
    pinned = None
    found = None
    state = SIMULATED
    started = False
    # Whether the position is wanted precisely and in the background: a
    # technician whose day is under way. See track().
    tracking = False
    # Whether the search was put down because the app went to the background,
    # to be taken up again when it returns.
    paused = False
    heading = 0.0
    # Counts the searches, so that the patience of one that has been restarted
    # does not run out on the next.
    search = 0


_s = _State()
_watchers = []


def pin(point):
    """Stands the device at ``point``, whatever it reports. For the tests."""
    _s.pinned = point


def simulated():
    """Whether positions are made up, because there is no real one to read."""
    return _s.pinned is not None or CN.isSimulator()


def here():
    """The device's position as far as it is known: the last one reported, and
    until there is one the middle of the demo city. Never waits."""
    if _s.pinned is not None:
        return _s.pinned
    if _s.found is not None and not CN.isSimulator():
        return _s.found
    return LatLng(appconfig.DEFAULT_LAT, appconfig.DEFAULT_LNG)


def heading():
    """The direction the device last moved in, in degrees from north."""
    return _s.heading


# tag::fieldline-locator-track[]
def track(on):
    """Asks for the position precisely, often, and on in the background, or
    goes back to the ordinary search. A technician whose day is under way
    tracks: dispatch sees the crew on a map, and the re-planner counts travel
    from where they really are.

    The platform decides what "in the background" allows. With the
    ``location`` background mode an iPhone goes on reporting after the app is
    put away; Android does while the app runs a foreground service."""
    if _s.tracking == on:
        return
    _s.tracking = on
    if _s.started and not simulated():
        LocationManager.getLocationManager().setLocationListener(None)
        _start(True)


def paused():
    """The app went to the background. Unless a technician is tracking, the
    platform is told to stop looking: an app with a background location mode
    is otherwise kept running, and draining the battery, for a map nobody is
    looking at."""
    if not _s.started or _s.tracking or simulated():
        return
    _s.paused = True
    _s.search += 1
    LocationManager.getLocationManager().setLocationListener(None)


def resumed():
    """The app is back: whatever paused() put down is taken up again."""
    if not _s.paused:
        return
    _s.paused = False
    if _s.started and not simulated():
        _start(True)
# end::fieldline-locator-track[]


def state():
    """How the search stands: one of the constants above."""
    return SIMULATED if simulated() else _s.state


def watch(watcher):
    """Follows the search, starting it if nothing has yet. Asking is what
    makes the platform ask the user for permission. ``watcher`` is told where
    things stand now unless that is nothing worth telling."""
    if watcher not in _watchers:
        _watchers.append(watcher)
    if simulated():
        return
    if not _s.started:
        _start(True)
    elif _s.state != SEARCHING:
        watcher(_s.state, here())


def unwatch(watcher):
    """Stops following. When nobody is left the platform is told to stop too:
    a location listener left in place keeps the receiver running, and the
    battery paying for it, on every screen without a map and after signing
    out. The position it found is kept for here(), and the next watch() starts
    the search again."""
    if watcher in _watchers:
        _watchers.remove(watcher)
    if _s.started and not _watchers:
        _s.started = False
        _s.paused = False
        # Whatever the listener or the patience of this search still has to
        # say is about a search nobody is following.
        _s.search += 1
        LocationManager.getLocationManager().setLocationListener(None)


def retry():
    """Asks again, after a refusal or a failure."""
    if simulated():
        return
    LocationManager.getLocationManager().setLocationListener(None)
    _start(False)


class _Listener(LocationListener):
    def __init__(self, mine):
        self._mine = mine

    def locationUpdated(self, location):
        if self._mine != _s.search or location is None:
            return
        _s.found = LatLng(location.getLatitude(), location.getLongitude())
        if location.getDirection() >= 0:
            _s.heading = location.getDirection()
        _set(FOUND)

    def providerStateChanged(self, newState):
        if self._mine != _s.search or newState == LocationManager.AVAILABLE:
            return
        if newState == LocationManager.OUT_OF_SERVICE:
            _set(DENIED)
        elif _s.found is None:
            # With a position in hand, losing the signal for a while is not
            # worth a word.
            _set(UNAVAILABLE)


def _start(resumedSearch):
    _s.started = True
    _s.search += 1
    mine = _s.search
    # A search taken up again -- one screen with a map left, the next arrived
    # -- already knows where the device is, and says so, where a first search
    # has only that it is looking.
    _set(FOUND if resumedSearch and _s.found is not None else SEARCHING)
    listener = _Listener(mine)
    if _s.tracking:
        # Every few seconds, as precisely as the device can: what a crew map
        # needs. The ordinary search takes the platform's default, which on an
        # iPhone waits for 100 meters of movement.
        LocationManager.getLocationManager().setLocationListener(
            listener, LocationRequest(LocationRequest.PRIORITY_HIGH_ACCUARCY, _TRACK_MILLIS))
    else:
        LocationManager.getLocationManager().setLocationListener(listener)

    def patience():
        if mine == _s.search and _s.state == SEARCHING:
            _set(SLOW)

    CN.setTimeout(_PATIENCE, patience)


def _set(nxt):
    _s.state = nxt
    where = here()
    # A copy: a watcher may stop watching when it hears.
    for watcher in list(_watchers):
        watcher(nxt, where)
