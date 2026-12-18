# Python twin of calendar-import-export (Calendar-Integration.asciidoc).
from java.com.codename1.calendar import ICalendarCodec


def snippet(event):
    # tag::calendar-import-export[]
    ics = ICalendarCodec.writeEvent(event)
    imported = ICalendarCodec.readEvent(ics)
    # end::calendar-import-export[]
