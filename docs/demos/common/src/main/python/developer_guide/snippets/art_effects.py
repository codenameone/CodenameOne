# Python twin of art-effects (Graphics-Documents.asciidoc).
from java.com.codename1.art import ArtDocument, ArtModel, ArtView, BlendMode, GradientPaint, Matrix, ShapeNode, SolidPaint, TextNode
from java.com.codename1.art.effects import Effects
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::art-effects[]
    doc = ArtDocument(320, 200)
    card = ShapeNode.rect(20, 20, 130, 90, 14)
    card.fill(GradientPaint.linear(20, 20, 150, 110,
            [0, 1], [0xff7e57c2, 0xff26c6da]))
    card.getEffects().add(Effects.dropShadow(0x66000000, 6, 8, 10, 0))
    badge = ShapeNode.ellipse(235, 65, 50, 50)
    badge.fill(SolidPaint(0xffffb300))
    badge.getEffects().add(Effects.bevel("inner", 6, 1, 120, 30))
    badge.getEffects().add(Effects.outerGlow(0xccffd54f, 12, 0))
    overlap = ShapeNode.rect(110, 90, 150, 80, 0)
    overlap.fill(SolidPaint(0xffef5350))
    overlap.setBlendMode(BlendMode.MULTIPLY)  # darkens what lies below it
    label = TextNode("Layers", 22, 0xff212121)
    label.setTransform(Matrix.translate(30, 180))
    doc.getRoot().getChildren().add(card)
    doc.getRoot().getChildren().add(badge)
    doc.getRoot().getChildren().add(overlap)
    doc.getRoot().getChildren().add(label)

    form = Form("Effects", BorderLayout())
    form.add(BorderLayout.CENTER, ArtView(ArtModel(doc)))
    form.show()
    # end::art-effects[]
