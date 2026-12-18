# Python twin of migrations-client-programmatic.
from java.com.codename1.db import Migrations
from java.com.codename1.migration import MigrationSet


def snippet(db):
    # tag::migrations-client-programmatic[]
    set = (MigrationSet.builder("default")
            .sql("1", "create note", "CREATE TABLE note (id INTEGER PRIMARY KEY, body TEXT)")
            .sql("2", "add note created", "ALTER TABLE note ADD COLUMN created INTEGER")
            .build())
    Migrations.of(db, set).migrate()
    # end::migrations-client-programmatic[]
