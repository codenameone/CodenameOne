"""A picture from the camera or from the gallery, made small enough to send.

A phone's camera makes pictures of several megabytes, and the server takes
documents of up to one and a half. So whatever comes back is scaled to fit in
``LONGEST_SIDE`` and written as a JPEG, which leaves a page of a licence
perfectly readable in a fraction of that."""
from java.com.codename1.capture import Capture
from java.com.codename1.io import FileSystemStorage, Log, Util
from java.com.codename1.ui import CN, Image
from java.com.codename1.ui.util import ImageIO
from java.java.io import ByteArrayOutputStream, IOException

from plaza import telemetry
from plaza.ui import ui

LONGEST_SIDE = 1280
_QUALITY = 0.8

# Where the pictures come from, for a test that has no camera: a function
# ``(camera)`` answering the picture, or None as when the user backs out.
_source = None


def useSource(src):
    """Takes every picture from ``src`` from now on, and opens neither the
    camera nor the gallery. The tests use it to hand in a picture of their
    own."""
    global _source
    _source = src


def camera(taken):
    """``taken(jpeg, picture)`` hears the picture, encoded and as an image."""
    if _source is not None:
        _deliver(_source(True), taken)
        return
    Capture.capturePhoto(lambda e: _picked(e, taken))


def gallery(taken):
    if _source is not None:
        _deliver(_source(False), taken)
        return
    CN.openGallery(lambda e: _picked(e, taken), CN.GALLERY_IMAGE)


def _picked(event, taken):
    """The camera and the gallery both answer with the path of a file, or with
    nothing when the user backed out."""
    path = None if event is None else event.getSource()
    if not isinstance(path, str):
        return
    stream = None
    try:
        stream = FileSystemStorage.getInstance().openInputStream(path)
        _deliver(Image.createImage(stream), taken)
    except IOException as failed:
        Log.e(failed)
        telemetry.error(failed)
        ui.say("That picture could not be read")
    finally:
        Util.cleanup(stream)


def _deliver(picture, taken):
    if picture is None:
        return
    small = picture
    if picture.getWidth() > LONGEST_SIDE or picture.getHeight() > LONGEST_SIDE:
        small = picture.scaledSmallerRatio(LONGEST_SIDE, LONGEST_SIDE)
    encoder = ImageIO.getImageIO()
    if encoder is None:
        ui.say("This device cannot prepare a picture to send")
        return
    try:
        out = ByteArrayOutputStream()
        encoder.save(small, out, ImageIO.FORMAT_JPEG, _QUALITY)
        taken(out.toByteArray(), small)
    except IOException as failed:
        Log.e(failed)
        telemetry.error(failed)
        ui.say("That picture could not be read")
