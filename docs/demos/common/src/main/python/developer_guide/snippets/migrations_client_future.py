# Python twin of migrations-client-future.
from java.com.codename1.db import Migrations
from java.com.codename1.migration import MigrationException
from java.com.codename1.ui import Display


def snippet():
    # tag::migrations-client-future[]
    db = Display.getInstance().openOrCreate("notes.db")
    try:
        Migrations.migrate(db)
    except MigrationException as refused:
        if refused.getCode() == MigrationException.FUTURE_SCHEMA:
            db.close()
            # the data was written by a newer version of the app: ask the user to update
            return None
        raise refused
    # end::migrations-client-future[]
