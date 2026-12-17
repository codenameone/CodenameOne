# Python twin of video-capture-constraints-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.capture import VideoCaptureConstraints


def snippet():
    # tag::video-capture-constraints-java-001[]
    cnst = (VideoCaptureConstraints()
            .preferredQuality(VideoCaptureConstraints.QUALITY_LOW)
            .preferredMaxLength(5))
    # end::video-capture-constraints-java-001[]
    return cnst
