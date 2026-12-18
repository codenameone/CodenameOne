# Python twin of calendar-sync (Calendar-Integration.asciidoc).
from java.com.codename1.calendar import CalendarMutationScope, CalendarSyncEngine, StorageCalendarCache


def snippet(google, event):
    # tag::calendar-sync[]
    sync = CalendarSyncEngine(google, StorageCalendarCache("google-account-1"))
    sync.queueEventSave(event, CalendarMutationScope.ALL)

    def on_result(result):
        for conflict in result.getConflicts():
            # Present both versions, then call resolveConflict(...).
            pass

    sync.sync().ready(on_result)
    # end::calendar-sync[]
