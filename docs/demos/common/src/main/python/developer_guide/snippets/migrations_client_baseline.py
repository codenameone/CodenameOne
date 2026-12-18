# Python twin of migrations-client-baseline.
from java.com.codename1.db import Migrations


def snippet(db):
    # tag::migrations-client-baseline[]
    Migrations.of(db).baselineOnMigrate(True).baselineVersion("3").migrate()
    # end::migrations-client-baseline[]
