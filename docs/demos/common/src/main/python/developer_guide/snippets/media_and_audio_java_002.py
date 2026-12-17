# Python twin of media-and-audio-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media import MediaManager, MediaRecorderBuilder


def snippet():
    # tag::media-and-audio-java-002[]
    buffer_key = "voice-buffer"
    live_pcm = MediaManager.getAudioBuffer(buffer_key, True, 8192)

    def on_frame(buffer):
        frame = [0.0] * buffer.getSize()
        buffer.copyTo(frame)
        # Process or copy this frame before the next callback arrives.

    live_pcm.addCallback(on_frame)

    recorder = MediaManager.createMediaRecorder(
            MediaRecorderBuilder()
            .path(buffer_key)
            .samplingRate(44100)
            .audioChannels(1)
            .redirectToAudioBuffer(True))
    recorder.play()

    # Later:
    recorder.cleanup()
    MediaManager.releaseAudioBuffer(buffer_key)
    # end::media-and-audio-java-002[]
