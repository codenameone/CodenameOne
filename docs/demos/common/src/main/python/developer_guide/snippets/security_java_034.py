# Python twin of security-java-034 (scripts/developer-guide/guide_languages.rb).
from java.java.lang import Boolean
from java.com.codename1.ui import TextField


def snippet():
    # tag::security-java-034[]
    textCmp = TextField()
    textCmp.putClientProperty("blockCopyPaste", Boolean.TRUE)
    # end::security-java-034[]
