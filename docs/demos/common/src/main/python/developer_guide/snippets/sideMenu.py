# Python twin of sideMenu (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet(theme):
    # tag::sideMenu[]
    hi = Form("Hi World")

    tb = hi.getToolbar()
    icon = theme.getImage("icon.png")  # <1>
    topBar = BorderLayout.east(Label(icon))
    topBar.add(BorderLayout.SOUTH, Label("Cool App Tagline...", "SidemenuTagline"))  # <2>
    topBar.setUIID("SideCommand")
    tb.addComponentToSideMenu(topBar)

    tb.addMaterialCommandToSideMenu("Home", FontImage.MATERIAL_HOME, lambda e: None)  # <3>
    tb.addMaterialCommandToSideMenu("Website", FontImage.MATERIAL_WEB, lambda e: None)
    tb.addMaterialCommandToSideMenu("Settings", FontImage.MATERIAL_SETTINGS, lambda e: None)
    tb.addMaterialCommandToSideMenu("About", FontImage.MATERIAL_INFO, lambda e: None)

    hi.addComponent(Label("Hi World"))
    hi.show()
    # end::sideMenu[]
