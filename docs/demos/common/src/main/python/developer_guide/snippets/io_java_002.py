# Python twin of io-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN


def snippet():
    # tag::io-java-002[]
    i = CN.getResourceAsStream("/myFile")
    # end::io-java-002[]
    return i
