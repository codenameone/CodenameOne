# Python twin of checkpoint (scripts/developer-guide/python_twins.rb).
from java.com.codename1.continuity import Continuity


def snippet():
    # tag::checkpoint[]
    def onDraftSaved():
        Continuity.setTitle("Draft to Dana")
        Continuity.checkpoint()
    # end::checkpoint[]
