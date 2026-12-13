# Python twin of start (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.continuity import Continuity
from java.com.codename1.router import Navigation


def snippet():
    # tag::start[]
    def start():
        if not Continuity.restore():
            Navigation.navigate("/home")
    # end::start[]
