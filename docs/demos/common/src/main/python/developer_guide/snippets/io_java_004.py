# Python twin of io-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display, Form


def snippet():
    # tag::io-java-004[]
    # A resource path is resolved against the package of a class. Python code has
    # no calling class, so the Java class whose package holds the file is named.
    i = Display.getInstance().getResourceAsStream(Form, "myFile")
    # end::io-java-004[]
    return i
