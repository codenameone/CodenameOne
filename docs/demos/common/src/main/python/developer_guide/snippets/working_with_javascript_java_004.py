# Python twin of working-with-javascript-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    # tag::working-with-javascript-java-004[]
    Display.getInstance().setProperty("javascript.useProxyForSameDomain", "true")
    # end::working-with-javascript-java-004[]
