# Python twin of placeModel (Augmented-Reality.asciidoc).
from java.com.codename1.ar import AR, ARModel, ARNode, ARSessionOptions
from java.com.codename1.components import ToastBar
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet(modelBytes):
    # tag::placeModel[]
    if not AR.isSupported():
        ToastBar.showInfoMessage("AR is not supported on this device")
        return
    session = AR.open(ARSessionOptions())
    view = session.createView()

    f = Form("AR", BorderLayout())
    f.add(BorderLayout.CENTER, view)
    f.show()

    # modelBytes is a .glb asset, e.g. loaded from getResourceAsStream
    def on_pointer(e):
        xn = (e.getX() - view.getAbsoluteX()) / view.getWidth()
        yn = (e.getY() - view.getAbsoluteY()) / view.getHeight()

        def on_hits(hits):
            if len(hits) > 0:
                anchor = hits[0].createAnchor()
                anchor.setNode(ARNode(ARModel.fromGltf(modelBytes)))

        session.hitTest(xn, yn).ready(on_hits)

    view.addPointerReleasedListener(on_pointer)
    # end::placeModel[]
