# Python twin of art-editing (Graphics-Documents.asciidoc).
from java.com.codename1.art import ArtDocument, ArtModel, BlendMode, ShapeNode, SolidPaint
from java.com.codename1.art.effects import Effects


def snippet():
    # tag::art-editing[]
    model = ArtModel(ArtDocument(400, 300))
    box = ShapeNode.rect(10, 10, 100, 60, 8)
    box.fill(SolidPaint(0xff1e88e5))
    model.add(box)
    model.setBlendMode(box, BlendMode.MULTIPLY)
    model.addEffect(box, Effects.dropShadow(0x80000000, 4, 4, 8, 0))
    model.undo()  # the shadow is gone again
    model.beginGroup()  # several changes, one undo step
    model.setOpacity(box, 0.5)
    model.setName(box, "Half box")
    model.endGroup()
    # end::art-editing[]
