# Python twin of art-notes (Graphics-Documents.asciidoc).
from java.com.codename1.art import ArtFormats
from java.com.codename1.io import Log


def snippet():
    # tag::art-notes[]
    svg = ("<svg xmlns='http://www.w3.org/2000/svg' width='40' height='40'>"
            + "<rect width='40' height='40' fill='#1e88e5'>"
            + "<animate attributeName='opacity' from='1' to='0' dur='1s'/></rect></svg>")
    doc = ArtFormats.read(svg.encode("UTF-8"))
    for note in doc.getNotes():
        Log.p("Import: " + str(note))
    # end::art-notes[]
