# Python twin of graphics-java-025.
from java.com.codename1.ui import Graphics


def snippet(g: Graphics):
    # tag::graphics-java-025[]
    # Find out the current translation
    currX: int = g.getTranslateX()
    currY: int = g.getTranslateY()

    # Reset the translation to zeroes
    g.translate(-currX, -currY)

    # Now we are working in absolute screen coordinates
    g.drawRect(10, 10, 100, 100)

    # This rectangle should now be drawn at the exact screen
    # coordinates (10,10).

    #Restore the translation
    g.translate(currX, currY)
    # end::graphics-java-025[]
