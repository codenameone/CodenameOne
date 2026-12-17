# Python twin of media-edit-video.
from java.com.codename1.ai.edit import EditSession, VideoClips, VideoExporter
from java.com.codename1.art import ArtDocument
from java.com.codename1.io import FileSystemStorage, Log
from java.com.codename1.media import VideoWriterBuilder


def snippet():
    # tag::media-edit-video[]
    home = FileSystemStorage.getInstance().getAppHomePath()
    try:
        session = EditSession(ArtDocument(1280, 720))
        first = VideoClips.open(home + "a.mp4", 0)
        session.getModel().add(first)
        second = VideoClips.open(home + "b.mp4", VideoClips.getEnd(first))
        session.getModel().add(second)
        session.runScript("trim_clip id=" + str(first.getId()) + " in_ms=500\n"
                + 'add_text text="Day one" x=40 y=600 size=48 color=#ffffff shadow')
        VideoExporter.export(session.getDocument(), VideoWriterBuilder().path(home + "out.mp4")
                .width(1280).height(720).frameRate(30))
    except OSError as err:
        Log.e(err)
    # end::media-edit-video[]
