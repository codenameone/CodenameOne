# Python twin of the-components-of-codename-one-java-159.
from java.com.codename1.components import SpanButton
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-159[]
    hi = Form("SpanButton", BoxLayout(BoxLayout.Y_AXIS))
    icon = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0)
    sb = SpanButton("SpanButton is a composite component (lead component) that looks/acts like a Button but can break lines rather than crop them when the text is very long.")
    sb.setIcon(icon)
    hi.add(sb)
    hi.show()
    # end::the-components-of-codename-one-java-159[]
