# Python twin of graphics-java-059.
from java.com.codename1.ui import Transform
from java.com.codename1.ui.geom import GeneralPath


def snippet(secondHand: GeneralPath):
    # tag::graphics-java-059[]
    translatedSecondHand = secondHand.createTransformedShape(
        Transform.makeTranslation(0.0, 5.0)
    )
    # end::graphics-java-059[]
