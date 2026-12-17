# Python twin of art-editor (Graphics-Documents.asciidoc).
from java.com.codename1.art import ArtDocument, ArtEditor, ArtModel, ShapeNode, SolidPaint
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::art-editor[]
    model = ArtModel(ArtDocument(400, 300))
    sun = ShapeNode.ellipse(300, 80, 40, 40)
    sun.fill(SolidPaint(0xffffca28))
    model.add(sun)
    hill = ShapeNode.rect(0, 200, 400, 100, 0)
    hill.fill(SolidPaint(0xff66bb6a))
    model.add(hill)
    model.select(sun, False)

    editor = ArtEditor(model)
    form = Form("Draw", BorderLayout())
    form.add(BorderLayout.CENTER, editor)
    # end::art-editor[]
