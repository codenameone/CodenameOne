# Python twin of audio-graph-microphone (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media import MediaManager
from java.com.codename1.media.audio import AudioContext


def snippet():
    # tag::audio-graph-microphone[]
    audio = AudioContext.create()
    if audio is not None and audio.isMicrophoneSourceSupported():
        capture = MediaManager.getAudioBuffer("mic", True, 4096)
        mic = audio.createMicrophoneSource(capture)
        meter = audio.createAnalyser()
        mic.connect(meter)
        # start a recorder built with redirectToAudioBuffer(true) and path "mic"
    # end::audio-graph-microphone[]
