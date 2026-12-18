# Python twin of io-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN


def snippet():
    # tag::io-java-003[]
    i = CN.getResourceAsStream("/res/myFile")
    # end::io-java-003[]
    return i
