# Python twin of io-java-092.
from java.com.codename1.db import Database, ThreadSafeDatabase


def snippet():
    # tag::io-java-092[]
    threadSafeDb = ThreadSafeDatabase(Database.openOrCreate("shared.db"))
    # end::io-java-092[]
