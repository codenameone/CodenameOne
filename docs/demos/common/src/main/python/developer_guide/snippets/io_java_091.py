# Python twin of io-java-091.
from java.com.codename1.db import Database, DatabaseConfig


def snippet():
    # tag::io-java-091[]
    if not Database.isEncrypted("myapp.db"):
        Database.encrypt("myapp.db", DatabaseConfig.managed())
    # end::io-java-091[]
