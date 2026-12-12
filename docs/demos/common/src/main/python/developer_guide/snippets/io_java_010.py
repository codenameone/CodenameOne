# Python twin of io-java-010.
from java.com.codename1.ui import Display


def snippet():
    # tag::io-java-010[]
    path = Display.getInstance().getDatabasePath("databaseName")
    # end::io-java-010[]
