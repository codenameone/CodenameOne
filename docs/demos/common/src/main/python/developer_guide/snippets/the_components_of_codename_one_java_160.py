# Python twin of the-components-of-codename-one-java-160.
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-160[]
    hi = Form("SpanLabel", BoxLayout(BoxLayout.Y_AXIS))
    icon = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0)
    d = SpanLabel("Default SpanLabel that can seamlessly line break when the text is really long.")
    d.setIcon(icon)
    l = SpanLabel("NORTH Positioned Icon SpanLabel that can seamlessly line break when the text is really long.")
    l.setIcon(icon)
    l.setIconPosition(BorderLayout.NORTH)
    r = SpanLabel("SOUTH Positioned Icon SpanLabel that can seamlessly line break when the text is really long.")
    r.setIcon(icon)
    r.setIconPosition(BorderLayout.SOUTH)
    c = SpanLabel("EAST Positioned Icon SpanLabel that can seamlessly line break when the text is really long.")
    c.setIcon(icon)
    c.setIconPosition(BorderLayout.EAST)
    hi.add(d).add(l).add(r).add(c)
    hi.show()
    # end::the-components-of-codename-one-java-160[]
