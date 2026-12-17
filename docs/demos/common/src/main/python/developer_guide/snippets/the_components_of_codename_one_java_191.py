# Python twin of the-components-of-codename-one-java-191.
from java.com.codename1.io import Log
from java.com.codename1.ui import Display, FontImage, Form, Toolbar
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::the-components-of-codename-one-java-191[]
    s = UIManager.getInstance().getComponentStyle("TitleCommand")
    icon = FontImage.createMaterial(FontImage.MATERIAL_INFO, s)
    Toolbar.setGlobalToolbar(True)

    hi = Form("Toolbar", BoxLayout(BoxLayout.Y_AXIS))
    hi.getToolbar().addCommandToLeftBar("Left", icon, lambda e: Log.p("Clicked"))
    hi.getToolbar().addCommandToRightBar("Right", icon, lambda e: Log.p("Clicked"))
    hi.getToolbar().addCommandToOverflowMenu("Overflow", icon, lambda e: Log.p("Clicked"))
    hi.getToolbar().addCommandToSideMenu("Sidemenu", icon, lambda e: Log.p("Clicked"))
    hi.show()
    # end::the-components-of-codename-one-java-191[]
