# Python twin of slides-convert (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import FileSystemStorage, Log
from java.com.codename1.presentation import Presentation


def convert(path):
    # tag::slides-convert[]
    fs = FileSystemStorage.getInstance()
    in_ = fs.openInputStream(path)
    try:
        # .pptx, .odp, .key, .ppt or .cn1slides, by the file's extension
        deck = Presentation.read(in_, Presentation.Format.forFileName(path))
    finally:
        in_.close()
    for warning in deck.getWarnings():
        Log.p("While reading: " + warning)
    out = fs.openOutputStream(path + ".pptx")
    try:
        deck.write(out, Presentation.Format.PPTX)
    finally:
        out.close()
    out = fs.openOutputStream(path + ".pdf")
    try:
        deck.write(out, Presentation.Format.PDF)
    finally:
        out.close()
    # end::slides-convert[]
