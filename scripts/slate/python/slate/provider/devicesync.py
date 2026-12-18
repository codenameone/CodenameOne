"""Sends the provider's busy times from the phone's calendar to the server.

Only the spans go: never a title, a place or a guest. The server takes them
into account when it works out what is free. Sent when the app starts, and
again whenever the phone says its calendar changed."""
from java.com.codename1.appkit import Net
from java.com.codename1.calendar import LocalCalendarSource
from java.com.codename1.io import Preferences
from java.com.codenameone.examples.slate.api import BusyUploadDto, IntervalDto
from java.java.lang import System

from slate import telemetry
from slate.calendar import devicecalendar
from slate.client import times
from slate.net import api

LINK = "slate.device.link"
CALENDARS = "slate.device.calendars"
_DAYS = 30

_listening = None


def start(linkId, calendars):
    """Remembers the link and the calendars it covers, and starts sending."""
    Preferences.set(LINK, linkId)
    Preferences.set(CALENDARS, calendars)
    resume()


def resume():
    global _listening
    if len(Preferences.get(LINK, "")) == 0 or not devicecalendar.canReadBusy():
        return
    upload()
    if _listening is None and devicecalendar.canListen():
        _listening = lambda change: upload()
        LocalCalendarSource.getInstance().addChangeListener(_listening)


def stop():
    global _listening
    if _listening is not None:
        LocalCalendarSource.getInstance().removeChangeListener(_listening)
        _listening = None


def forget():
    stop()
    Preferences.delete(LINK)
    Preferences.delete(CALENDARS)


def upload():
    link = Preferences.get(LINK, "")
    start = times.dayStart(System.currentTimeMillis())
    end = times.addDays(start, _DAYS)

    def found(busy):
        intervals = [IntervalDto(span[0], span[1]) for span in busy]
        count = len(intervals)
        api.provider().uploadBusy(BusyUploadDto(link, start, end, intervals),
                                  Net.to(lambda done: telemetry.busyUploaded(count), lambda status, message: None))

    devicecalendar.busy(split(Preferences.get(CALENDARS, "")), start, end, found)


def split(ids):
    return [i for i in ids.split(",") if len(i) > 0]
