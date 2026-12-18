# Python twin of video-io-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.media import VideoIO


def snippet():
    # tag::video-io-java-005[]
    io = VideoIO.getVideoIO()
    for codec in io.getAvailableEncoders():
        Log.p(str(codec.getId()) + " (" + str(codec.getName()) + ")"
                + (" [hardware]" if codec.isHardwareAccelerated() else ""))
    canEncodeH264 = io.isEncoderSupported(VideoIO.CODEC_H264)
    # end::video-io-java-005[]
    return canEncodeH264
