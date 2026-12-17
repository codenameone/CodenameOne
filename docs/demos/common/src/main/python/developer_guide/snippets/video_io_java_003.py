# Python twin of video-io-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.media import VideoIO
from java.com.codename1.ui import Image


def snippet(videoPath):
    # tag::video-io-java-003[]
    reader = VideoIO.getVideoIO().openReader(videoPath)
    Log.p(str(reader.getWidth()) + "x" + str(reader.getHeight())
            + " " + str(reader.getFrameRate()) + "fps, "
            + str(reader.getDurationMillis()) + "ms")

    thumbnails = []

    # Frame accurate single frame (unlike Media.setTime which snaps to key frames):
    oneSecond = reader.frameAt(1000)
    if oneSecond is not None:
        thumbnails.append(oneSecond.toImage())

    # Resample the (possibly variable frame rate) clip to a constant 10fps stream:
    def on_frame(f):
        # f.getARGB() / f.toImage() give you the decoded RGBA pixels
        thumbnails.append(f.toImage())
        return len(thumbnails) < 50  # stop after 50 frames

    reader.readFrames(10, on_frame)
    reader.close()
    # end::video-io-java-003[]
