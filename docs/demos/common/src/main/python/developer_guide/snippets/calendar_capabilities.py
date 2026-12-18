# Python twin of calendar-capabilities (Calendar-Integration.asciidoc).
from java.com.codename1.calendar import CalendarAccess, CalendarAuthorizationStatus, CalendarCapability, CalendarQuery, LocalCalendarSource
from java.java.lang import System
from java.java.time import Instant


def snippet():
    # tag::calendar-capabilities[]
    local = LocalCalendarSource.getInstance()
    capabilities = local.getCapabilities()

    if capabilities.supports(CalendarCapability.READ_EVENTS):
        def on_status(status):
            if status == CalendarAuthorizationStatus.FULL:
                def on_page(page):
                    for item in page.getItems():
                        System.out.println(item)

                local.queryEvents(CalendarQuery()
                        .setCalendarId("primary")
                        .setStartTime(Instant.now())).ready(on_page)

        local.requestAuthorization(CalendarAccess.EVENTS_READ_ONLY).ready(on_status)
    # end::calendar-capabilities[]
