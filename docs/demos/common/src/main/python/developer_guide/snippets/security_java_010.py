# Python twin of security-java-010 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    # tag::security-java-010[]
    Display.getInstance().setProperty("blockCopyPaste", "true")
    # end::security-java-010[]
