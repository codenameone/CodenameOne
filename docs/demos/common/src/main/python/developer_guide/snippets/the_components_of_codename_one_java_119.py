# Python twin of the-components-of-codename-one-java-119.
from java.com.codename1.ui import AutoCompleteTextField, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-119[]
    hi = Form("Auto Complete", BoxLayout(BoxLayout.Y_AXIS))
    ac = AutoCompleteTextField("Short", "Shock", "Sholder", "Shrek")
    ac.setMinimumElementsShownInPopup(5)
    hi.add(ac)
    # end::the-components-of-codename-one-java-119[]
