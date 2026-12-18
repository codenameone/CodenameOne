# Python twin of io-java-200.
from java.com.codename1.db import Database
from java.com.codename1.io import Util


def snippet():
    # tag::io-java-200[]
    def openDatabase():
        # A plain identifier is the portable form: it creates the file on first
        # use and every platform decides where it lands. Where
        # Database.isCustomPathSupported() answers true a "file://" path works
        # instead; where it does not, a name with a separator in it throws.
        #
        # Its own database, not the propertiesdemo.db the SQLMap walkthrough
        # later in this chapter creates -- SQLMap.createTable will not migrate
        # a Contact table this left behind with fewer columns.
        db = Database.openOrCreate("opendemo.db")
        try:
            # A fresh database is empty, so create before reading or writing.
            db.execute("CREATE TABLE IF NOT EXISTS Person ("
                       + "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT)")
            db.execute("INSERT INTO Person (name) VALUES (?)", ["Ada"])
        finally:
            Util.cleanup(db)
    # end::io-java-200[]
