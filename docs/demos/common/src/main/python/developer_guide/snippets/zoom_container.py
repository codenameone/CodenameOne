# Python twin of zoom-container.
from java.com.codename1.components import ZoomContainer
from java.com.codename1.ui import Form, Image, Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::zoom-container[]
    picture = Label(Image.createImage(400, 300, 0xff336699))
    zoom = ZoomContainer(picture)
    zoom.setMaxScale(4.0)
    f = Form("Zoom", BorderLayout())
    f.add(BorderLayout.CENTER, zoom)
    # end::zoom-container[]
