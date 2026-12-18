# Python twin of graphics-java-036.
from java.com.codename1.capture import Capture
from java.com.codename1.io import Log
from java.com.codename1.ui import Display, FontImage, Form, Image, Label, Toolbar
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::graphics-java-036[]
    Toolbar.setGlobalToolbar(True)
    hi = Form("Rounder", BorderLayout())
    picture = Label("", "Container")
    hi.add(BorderLayout.CENTER, picture)
    hi.getUnselectedStyle().setBgColor(0xff0000)
    hi.getUnselectedStyle().setBgTransparency(255)
    s = UIManager.getInstance().getComponentStyle("TitleCommand")
    camera = FontImage.createMaterial(FontImage.MATERIAL_CAMERA, s)

    def takePhoto(ev):
        try:
            width: int = Display.getInstance().getDisplayWidth()
            capturedImage = Image.createImage(Capture.capturePhoto(width, -1))
            roundMask = Image.createImage(width, capturedImage.getHeight(), 0xff000000)
            gr = roundMask.getGraphics()
            gr.setColor(0xffffff)
            gr.fillArc(0, 0, width, width, 0, 360)
            mask = roundMask.createMask()
            capturedImage = capturedImage.applyMask(mask)
            picture.setIcon(capturedImage)
            hi.revalidate()
        except OSError as err:
            Log.e(err)

    hi.getToolbar().addCommandToRightBar("", camera, takePhoto)
    # end::graphics-java-036[]
