# Python twin of miscellaneous-features-java-016 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.plaf import UIManager
from java.java.util import HashMap


def snippet():
    # tag::miscellaneous-features-java-016[]
    hi = Form("L10N", BoxLayout(BoxLayout.Y_AXIS))
    resourceBudle = HashMap()
    resourceBudle.put("Localize", "This Label is localized")
    UIManager.getInstance().setBundle(resourceBudle)
    hi.add(Label("Localize"))
    hi.show()
    # end::miscellaneous-features-java-016[]
