# Python twin of planeListener (Augmented-Reality.asciidoc).
from java.java.lang import System


def snippet(session):
    # tag::planeListener[]
    def on_plane(ev):
        p = ev.getPlane()
        System.out.println(str(ev.getKind()) + " " + str(p.getType())
                + " " + str(p.getExtentX()) + "x" + str(p.getExtentZ()) + "m")

    session.addPlaneListener(on_plane)
    # end::planeListener[]
