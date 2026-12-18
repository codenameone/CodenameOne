# Python twin of io-java-090.
from java.com.codename1.db import Database, DatabaseConfig


def snippet():
    # tag::io-java-090[]
    if Database.isEncryptionSupported():
        config = DatabaseConfig.managed()
        db = Database.openOrCreate("secure.db", config)
        config.wipe()
    # end::io-java-090[]
