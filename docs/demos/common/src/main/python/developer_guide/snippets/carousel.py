# Python twin of carousel.
from java.com.codename1.components import Carousel
from java.com.codename1.ui import CN, Form, Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::carousel[]
    form = Form("Carousel", BorderLayout())
    carousel = Carousel()
    colors = [0x3b82f6, 0x10b981, 0xf59e0b]
    for i in range(len(colors)):
        page = Label("Page " + str(i + 1))
        page.getAllStyles().setBgColor(colors[i])
        page.getAllStyles().setBgTransparency(255)
        page.getAllStyles().setFgColor(0xffffff)
        page.getAllStyles().setAlignment(CN.CENTER)
        page.setPreferredH(CN.convertToPixels(30))
        carousel.addPage(page)
    carousel.setAutoPlay(4000)
    carousel.addSelectionListener(lambda oldPage, newPage: print("Showing page " + str(newPage + 1)))
    form.add(BorderLayout.NORTH, carousel)
    form.show()
    # end::carousel[]
