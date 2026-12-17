# Python twin of vision-overlay.
from java.com.codename1.ui import Label


# tag::vision-overlay[]
class FaceOverlay(Label):
    def __init__(self, photo):
        super().__init__(photo)
        self.faces = []

    def setFaces(self, value):
        self.faces = value
        self.repaint()

    def paint(self, g):
        super().paint(g)
        g.setColor(0x34c759)
        for face in self.faces:
            # Results are normalized to 0..1, so the same observation maps
            # onto whatever size this component happens to be.
            r = face.getBounds().toBounds(self)
            g.drawRect(r.getX(), r.getY(), r.getWidth(), r.getHeight(), 3)
# end::vision-overlay[]
