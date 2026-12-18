# Python twin of video-capture-constraints-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.capture import VideoCaptureConstraints


def snippet():
    # tag::video-capture-constraints-java-004[]
    cnst = VideoCaptureConstraints().preferredWidth(320).preferredHeight(240)
    # end::video-capture-constraints-java-004[]
    return cnst
