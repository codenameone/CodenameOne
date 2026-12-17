"""What the app does as it comes to the front and goes to the back: the
Python half of the entry class's start() and stop(), which call these after
Codename One's own.

Coming back is when the app asks for its push token, which the platform
answers at once when nothing has changed, and when the position is looked
for again if going to the background put the search down. Going away is the
last sure moment to send the usage reports gathered since the last batch; a
technician on the road goes on reporting where they are from the
background, and anyone else's search for the position is put down until
the app is back.
"""
from fieldline import telemetry
from fieldline.field import tracker
from fieldline.map import locator
from fieldline.notify import notifications


def start():
    tracker.resumed()
    locator.resumed()
    notifications.start()


def stop():
    telemetry.flush()
    tracker.paused()
    locator.paused()
