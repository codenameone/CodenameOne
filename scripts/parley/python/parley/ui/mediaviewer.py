"""Photos, video and voice messages."""
from java.com.codename1.components import ImageViewer, InfiniteProgress, MediaPlayer
from java.com.codename1.media import MediaManager
from java.com.codename1.ui import EncodedImage
from java.com.codename1.ui.layouts import BorderLayout

from parley.chat import media as chatmedia
from parley.ui import ui


class _State:
    playing = None


_s = _State()


def image(previous, media):
    form = ui.form("Photo", "Photo")
    ui.back(form, previous)
    form.add(BorderLayout.CENTER, InfiniteProgress())
    form.show()

    def got(plain):
        viewer = ImageViewer(EncodedImage.create(plain))
        viewer.setName("photo")
        form.removeAll()
        form.add(BorderLayout.CENTER, viewer)
        form.revalidate()

    chatmedia.bytes_of(media, got, ui.fail)


def video(previous, media):
    form = ui.form("Video", "Video")
    ui.back(form, previous)
    form.add(BorderLayout.CENTER, InfiniteProgress())
    form.show()

    def got(path):
        try:
            clip = MediaManager.createMedia(path, True)
            player = MediaPlayer(clip)
            player.setName("video")
            form.removeAll()
            form.add(BorderLayout.CENTER, player)
            form.revalidate()
            clip.play()
        except OSError:
            ui.say("This video cannot be played here")

    chatmedia.file(media, got, ui.fail)


def voice(media):
    stop()

    def got(path):
        try:
            _s.playing = MediaManager.createMedia(path, False, stop)
            _s.playing.play()
        except OSError:
            ui.say("This voice message cannot be played here")

    chatmedia.file(media, got, ui.fail)


def stop():
    if _s.playing is not None:
        was = _s.playing
        _s.playing = None
        was.cleanup()
