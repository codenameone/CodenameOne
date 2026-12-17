# Python twin of basics-java-005.
from java.com.codename1.ui import CN


def runThisOnTheEDT():
    pass


def snippet():
    # tag::basics-java-005[]
    CN.callSerially(lambda: runThisOnTheEDT())
    # end::basics-java-005[]
