# Python twin of anchorContent (Augmented-Reality.asciidoc).
from java.com.codename1.ar import ARModel, ARNode
from java.com.codename1.gpu import Primitives


def snippet(anchor):
    # tag::anchorContent[]
    root = ARNode(ARModel.fromMesh(
            Primitives.sphere(0.15, 24, 32, False), 0xffdd4433))
    root.setLocalPosition(0, 0.15, 0)  # rest on the surface, not in it
    anchor.setNode(root)
    # end::anchorContent[]
