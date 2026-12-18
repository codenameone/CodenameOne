# Python twin of the-components-of-codename-one-java-032.
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::the-components-of-codename-one-java-032[]
    if UIManager.getInstance().isThemeConstant("hasRaisedButtonBool", False):
        pass  # that means we can use a raised button
    # end::the-components-of-codename-one-java-032[]
