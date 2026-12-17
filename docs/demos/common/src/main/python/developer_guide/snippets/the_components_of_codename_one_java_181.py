# Python twin of the-components-of-codename-one-java-181.
from java.com.codename1.ui import Slider, Form
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout


def createStarRankSlider():
    return Slider()


def snippet():
    # tag::the-components-of-codename-one-java-181[]
    hi = Form("Star Slider", BoxLayout(BoxLayout.Y_AXIS))
    hi.add(FlowLayout.encloseCenter(createStarRankSlider()))
    hi.show()
    # end::the-components-of-codename-one-java-181[]
