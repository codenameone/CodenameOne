# Python twin of syncedStoreListener (scripts/developer-guide/python_twins.rb).
from java.com.codename1.continuity.sync import SyncedStore


def snippet(applySortOrder):
    # tag::syncedStoreListener[]
    def followTheStore():
        def storeChanged():
            # No values are carried, on any platform. Re-read what this screen shows.
            applySortOrder(SyncedStore.get("sortOrder", "byName"))
        SyncedStore.addChangeListener(storeChanged)
    # end::syncedStoreListener[]
