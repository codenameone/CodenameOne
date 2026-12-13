# Python twin of video-capture-constraints-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.capture import Capture


def snippet(cnst):
    # tag::video-capture-constraints-java-002[]
    videoPath = Capture.captureVideo(cnst)
    # end::video-capture-constraints-java-002[]
    return videoPath
