# Python twin of video-io-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.media import VideoIO


def snippet(videoPath):
    # tag::video-io-java-004[]
    reader = VideoIO.getVideoIO().openReader(videoPath)
    if reader.hasAudio():
        pcm = reader.readAudio()
        Log.p("Decoded " + str(pcm.getSize()) + " PCM samples at "
                + str(reader.getAudioSampleRate()) + "Hz, "
                + str(reader.getAudioChannels()) + " channels")
    reader.close()
    # end::video-io-java-004[]
