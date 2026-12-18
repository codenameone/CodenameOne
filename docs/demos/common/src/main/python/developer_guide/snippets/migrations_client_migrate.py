# Python twin of migrations-client-migrate.
from java.com.codename1.db import Migrations
from java.com.codename1.ui import Display


def snippet():
    # tag::migrations-client-migrate[]
    db = Display.getInstance().openOrCreate("notes.db")
    Migrations.migrate(db)
    # end::migrations-client-migrate[]
