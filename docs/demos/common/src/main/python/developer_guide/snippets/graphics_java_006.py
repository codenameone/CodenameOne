# Python twin of graphics-java-006.
from java.com.codename1.ui import FontImage, Form, Image, TextField
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.plaf import Style, UIManager


def snippet():
    # tag::graphics-java-006[]
    hi = Form("Glass Pane", BoxLayout(BoxLayout.Y_AXIS))
    s = UIManager.getInstance().getComponentStyle("Label")
    s.setFgColor(0xff0000)
    s.setBgTransparency(0)
    warningImage: Image = FontImage.createMaterial(FontImage.MATERIAL_WARNING, s).toImage()
    tf1 = TextField("My Field")
    tf1.getAllStyles().setMarginUnit(Style.UNIT_TYPE_DIPS)
    tf1.getAllStyles().setMargin(5, 5, 5, 5)
    hi.add(tf1)

    def glassPane(g, rect):
        x: int = tf1.getAbsoluteX() + tf1.getWidth()
        y: int = tf1.getAbsoluteY()
        x -= warningImage.getWidth() // 2
        y += (tf1.getHeight() // 2 - warningImage.getHeight() // 2)
        g.drawImage(warningImage, x, y)

    hi.setGlassPane(glassPane)
    hi.show()
    # end::graphics-java-006[]
