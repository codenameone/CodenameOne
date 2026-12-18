# Python twin of basics-java-006.
from java.com.codename1.ui import Display


def runThisOnTheEDT():
    pass


def snippet():
    # tag::basics-java-006[]
    Display.getInstance().callSerially(lambda: runThisOnTheEDT())
    # end::basics-java-006[]
