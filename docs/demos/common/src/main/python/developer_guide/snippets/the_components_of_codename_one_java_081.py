# Python twin of the-components-of-codename-one-java-081.
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import ButtonGroup, FontImage, Form, Label, RadioButton, Tabs
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, LayeredLayout
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::the-components-of-codename-one-java-081[]
    hi = Form("Swipe Tabs", LayeredLayout())
    t = Tabs()
    t.hideTabs()

    s = UIManager.getInstance().getComponentStyle("Button")
    radioEmptyImage = FontImage.createMaterial(FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, s)
    radioFullImage = FontImage.createMaterial(FontImage.MATERIAL_RADIO_BUTTON_CHECKED, s)
    UIManager.getInstance().getLookAndFeel().setRadioButtonImages(
        radioFullImage, radioEmptyImage, radioFullImage, radioEmptyImage)

    container1 = BoxLayout.encloseY(Label("Swipe the tab to see more"),
                                    Label("You can put anything here"))
    t.addTab("Tab1", container1)
    t.addTab("Tab2", SpanLabel("Some text directly in the tab"))

    firstTab = RadioButton("")
    secondTab = RadioButton("")
    firstTab.setUIID("Container")
    secondTab.setUIID("Container")
    ButtonGroup(firstTab, secondTab)
    firstTab.setSelected(True)
    tabsFlow = FlowLayout.encloseCenter(firstTab, secondTab)

    hi.add(t)
    hi.add(BorderLayout.south(tabsFlow))

    def onTabSelected(i1, i2):
        if i2 == 0:
            if not firstTab.isSelected():
                firstTab.setSelected(True)
        elif i2 == 1:
            if not secondTab.isSelected():
                secondTab.setSelected(True)

    t.addSelectionListener(onTabSelected)
    # end::the-components-of-codename-one-java-081[]
