# Python twin of video-io-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media import VideoIO, VideoWriterBuilder
from java.com.codename1.io import FileSystemStorage
from java.com.codename1.ui import Image


def snippet():
    # tag::video-io-java-002[]
    out = FileSystemStorage.getInstance().getAppHomePath() + "/generated.mp4"
    w = 640
    h = 480
    fps = 30.0

    writer = (VideoWriterBuilder()
            .path(out)
            .width(w).height(h).frameRate(fps)
            .videoCodec(VideoIO.CODEC_H264).videoBitRate(4000000)
            .build())

    # Each frame is just an Image you fully control: draw whatever you like.
    for i in range(90):  # 3 seconds at 30fps
        frame = Image.createImage(w, h, 0xff000000)
        g = frame.getGraphics()
        g.setColor(0xffffff)
        g.fillRect((i * 8) % w, h // 2 - 20, 60, 40)
        writer.writeFrame(frame, round(i * 1000.0 / fps))
    writer.close()
    # end::video-io-java-002[]
