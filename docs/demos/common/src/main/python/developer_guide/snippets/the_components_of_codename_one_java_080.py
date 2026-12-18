# Python twin of the-components-of-codename-one-java-080.
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import FontImage, Form, Label, Tabs
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::the-components-of-codename-one-java-080[]
    hi = Form("Tabs", BorderLayout())

    t = Tabs()
    s = UIManager.getInstance().getComponentStyle("Tab")
    icon1 = FontImage.createMaterial(FontImage.MATERIAL_QUESTION_ANSWER, s)

    container1 = BoxLayout.encloseY(Label("Label1"), Label("Label2"))
    t.addTab("Tab1", icon1, container1)
    t.addTab("Tab2", SpanLabel("Some text directly in the tab"))

    hi.add(BorderLayout.CENTER, t)
    # end::the-components-of-codename-one-java-080[]
