# Python twin of syncedStore (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.continuity.sync import SyncedStore
from java.com.codename1.io import Preferences


def snippet():
    # tag::syncedStore[]
    def readSortOrder():
        return SyncedStore.get("sortOrder", "byName")

    def writeSortOrder(order):
        if not SyncedStore.put("sortOrder", order):
            # No synced store here, or it is full. The value still has to live somewhere, so
            # fall back to this device's own preferences rather than losing the choice.
            Preferences.set("sortOrder", order)
    # end::syncedStore[]
