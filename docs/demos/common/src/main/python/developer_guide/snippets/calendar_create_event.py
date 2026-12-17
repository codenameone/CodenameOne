# Python twin of calendar-create-event (Calendar-Integration.asciidoc).
from java.com.codename1.calendar import CalendarAlarm, CalendarAttendee, CalendarDateTime, CalendarEvent, CalendarMutationScope, CalendarRecurrenceRule
from java.com.codename1.io import Log
from java.java.time import Duration, ZoneId


def snippet(local, calendarId, start, end):
    # tag::calendar-create-event[]
    event = (CalendarEvent()
            .setCalendarId(calendarId)
            .setTitle("Architecture review")
            .setStart(CalendarDateTime.instant(start, ZoneId.of("Europe/Paris")))
            .setEnd(CalendarDateTime.instant(end, ZoneId.of("Europe/Paris")))
            .setRecurrence(CalendarRecurrenceRule()
                    .setFrequency(CalendarRecurrenceRule.Frequency.WEEKLY)
                    .addDayOfWeek(2))
            .addAttendee(CalendarAttendee()
                    .setName("Ari")
                    .setEmail("ari@example.com"))
            .addAlarm(CalendarAlarm().setTimeBefore(Duration.ofMinutes(15))))

    def on_saved(saved):
        Log.p("Created " + str(saved.getId()))

    local.saveEvent(event, CalendarMutationScope.ALL).ready(on_saved)
    # end::calendar-create-event[]
