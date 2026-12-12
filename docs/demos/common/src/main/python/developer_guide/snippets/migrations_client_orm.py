# Python twin of migrations-client-orm.
from java.com.codename1.orm import EntityManager


def snippet():
    # tag::migrations-client-orm[]
    manager = EntityManager.open("notes.db")
    # end::migrations-client-orm[]
