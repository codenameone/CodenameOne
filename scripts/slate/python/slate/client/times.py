"""Clock times, days and lengths as the screens write them."""
from java.com.codename1.l10n import SimpleDateFormat
from java.java.util import Calendar, Date

from slate.ui import lang

MINUTE = 60000
HOUR = 60 * MINUTE
DAY = 24 * HOUR


def clock(millis):
    return SimpleDateFormat("HH:mm").format(Date(millis))


def iso(millis):
    return SimpleDateFormat("yyyy-MM-dd").format(Date(millis))


def shortDay(millis):
    return SimpleDateFormat("EEE d").format(Date(millis))


def monthDay(millis):
    return SimpleDateFormat("MMM d").format(Date(millis))


def dayStart(millis):
    c = Calendar.getInstance()
    c.setTime(Date(millis))
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.getTime().getTime()


def weekStart(millis):
    c = Calendar.getInstance()
    c.setTime(Date(dayStart(millis)))
    back = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
    return addDays(millis, -back)


def addDays(millis, days):
    return dayStart(dayStart(millis) + days * DAY + 12 * HOUR)


def length(minutes):
    if minutes < 60:
        return lang.tr("{0} min", str(minutes))
    rest = minutes % 60
    if rest == 0:
        return lang.tr("{0} h", str(minutes // 60))
    return lang.tr("{0} h {1}", str(minutes // 60), _two(rest))


def minuteOfDay(minute):
    return _two(minute // 60) + ":" + _two(minute % 60)


def _two(value):
    return "0" + str(value) if value < 10 else str(value)
