# Python twin of checkpoint (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.continuity import Continuity


def snippet():
    # tag::checkpoint[]
    def onDraftSaved():
        Continuity.setTitle("Draft to Dana")
        Continuity.checkpoint()
    # end::checkpoint[]
