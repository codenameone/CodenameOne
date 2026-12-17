# Python twin of art-load (Graphics-Documents.asciidoc).
from java.com.codename1.art import ArtFormats, ArtRenderer
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BorderLayout
from java.java.io import ByteArrayInputStream


def snippet():
    # tag::art-load[]
    svg = ("<svg xmlns='http://www.w3.org/2000/svg' width='160' height='120'>"
            + "<defs><linearGradient id='sky' x2='0' y2='1'>"
            + "<stop offset='0' stop-color='#4fc3f7'/><stop offset='1' stop-color='#e1f5fe'/>"
            + "</linearGradient></defs>"
            + "<rect width='160' height='120' fill='url(#sky)'/>"
            + "<circle cx='120' cy='34' r='16' fill='#ffca28'/>"
            + "<path d='M0 120 L50 60 L85 95 L110 70 L160 120 Z' fill='#43a047'/>"
            + "</svg>")
    inp = ByteArrayInputStream(svg.encode("UTF-8"))
    doc = ArtFormats.read(inp)  # SVG, PSD, Sketch, Figma or .cn1gfx
    image = ArtRenderer.toImage(doc, 2)  # two pixels per document unit
    form = Form("Runtime SVG", BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER))
    form.add(BorderLayout.CENTER, Label(image))
    form.show()
    # end::art-load[]
