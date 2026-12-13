# Python twin of security-java-012 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    # tag::security-java-012[]
    if Display.getInstance().isJailbrokenDevice():
        # probably jailbroken or rooted
        pass
    else:
        # probably not
        pass
    # end::security-java-012[]
