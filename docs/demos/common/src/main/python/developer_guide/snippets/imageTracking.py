# Python twin of imageTracking (Augmented-Reality.asciidoc).
from java.com.codename1.ar import AR, ARAnchorEvent, ARImageAnchor, ARModel, ARNode, ARReferenceImage, ARSessionOptions
from java.java.lang import System


def snippet(posterPngBytes, overlayModel):
    # tag::imageTracking[]
    opts = ARSessionOptions().referenceImages([
        ARReferenceImage("poster", posterPngBytes, 0.42)  # physical width in meters
    ])
    session = AR.open(opts)

    def on_anchor(ev):
        if ev.getKind() == ARAnchorEvent.Kind.ADDED and isinstance(ev.getAnchor(), ARImageAnchor):
            img = ev.getAnchor()
            System.out.println("Recognized " + str(img.getReferenceImageName()))
            img.setNode(ARNode(ARModel.fromGltf(overlayModel)))

    session.addAnchorListener(on_anchor)
    # end::imageTracking[]
