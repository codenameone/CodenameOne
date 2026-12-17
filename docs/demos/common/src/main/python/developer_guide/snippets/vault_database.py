# Python twin of vault-database (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.db import Database, DatabaseConfig


def snippet(vault):
    # tag::vault-database[]
    # The vault must be unlocked here: the key does not exist until it is. Locking the
    # vault afterwards does not close the connection -- the engine already has the key.
    return Database.openOrCreate("notes", DatabaseConfig.vault(vault, "notes"))
    # end::vault-database[]
