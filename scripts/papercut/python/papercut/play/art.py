"""The images and the two fonts, loaded once from the jar's root, where
``tools/make-art.py`` writes them. ART.md says where each comes from."""
from java.com.codename1.ui import CN, Font, Image

from papercut.play import enemy as en

_CACHE = {}


def get(name):
    """The image ``/name.png`` (or ``.jpg`` for the ``tex_`` paper photos)."""
    i = _CACHE.get(name)
    if i is None:
        path = "/" + name + (".jpg" if name.startswith("tex_") else ".png")
        try:
            # CN, not Class: on ParparVM (iOS) Class.getResourceAsStream does not
            # read the application's bundled files and answers null.
            stream = CN.getResourceAsStream(path)
            if stream is None:
                raise IOError(path)
            try:
                i = Image.createImage(stream)
            finally:
                stream.close()
        except IOError:
            # A missing image is a packaging mistake; draw a dot rather than die.
            i = Image.createImage(4, 4, -65281)
        _CACHE[name] = i
    return i


def enemyImage(e):
    """The creature image for a kind."""
    k = e.kind
    if k == en.DART:
        return "e_dart"
    if k == en.PINWHEEL:
        return "e_pinwheel"
    if k == en.CRANE:
        return "e_crane"
    if k == en.CRANELET:
        return "e_cranelet"
    if k == en.SNIPPER:
        return "e_snipper_shut" if e.u != 0 or e.t > 0.9 else "e_snipper_open"
    if k == en.INKWELL:
        return "e_inkwell"
    return "fx_px"


def title(mm):
    """Gochi Hand, for numbers and titles, at ``mm`` millimetres."""
    return _font("GochiHand-Regular.ttf", "Gochi Hand", mm)


def body(mm):
    """Patrick Hand, for everything else."""
    return _font("PatrickHand-Regular.ttf", "Patrick Hand", mm)


def _font(file, name, mm):
    if Font.isTrueTypeFileSupported():
        f = Font.createTrueTypeFont(name, file)
        if f is not None:
            return f.derive(float(CN.convertToPixels(mm)), Font.STYLE_PLAIN)
    return Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE)
