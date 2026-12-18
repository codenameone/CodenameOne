# Python twin of calendar-caldav (Calendar-Integration.asciidoc).
from java.com.codename1.calendar import CalDavAuthentication, CalDavCalendarSource


def snippet(calendarHomeUrl, username, password):
    # tag::calendar-caldav[]
    caldav = CalDavCalendarSource("work", "Work CalDAV", calendarHomeUrl,
            CalDavAuthentication.digest(username, password))
    # end::calendar-caldav[]
