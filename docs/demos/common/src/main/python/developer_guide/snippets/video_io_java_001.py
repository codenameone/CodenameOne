# Python twin of video-io-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media import VideoIO


def snippet():
    # tag::video-io-java-001[]
    if not VideoIO.isSupported():
        # Video encoding / decoding is not available on this platform
        # (for example TV, Watch or Car), so fall back gracefully.
        return
    io = VideoIO.getVideoIO()
    # end::video-io-java-001[]
    return io
