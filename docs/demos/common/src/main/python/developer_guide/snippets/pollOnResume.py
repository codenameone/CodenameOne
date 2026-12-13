# Python twin of pollOnResume (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.continuity import Continuity


def snippet():
    # tag::pollOnResume[]
    def onAppResumed():
        Continuity.pollRelay()
    # end::pollOnResume[]
