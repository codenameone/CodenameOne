# Python twin of vault-second-device (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.security.vault import Vault


def snippet(syncState, password, sealedNote, showNote):
    # tag::vault-second-device[]
    vault = Vault.named("notes")
    (vault.importSyncState(syncState, password)
            .ready(lambda ok: vault.open("note-7", sealedNote).ready(showNote)).except_(
            lambda failure: Log.p("could not enroll this device: " + failure.getMessage())))
    # end::vault-second-device[]
