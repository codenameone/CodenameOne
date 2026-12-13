# Python twin of audio-graph-offline (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media.audio import OfflineAudioContext


def snippet():
    # tag::audio-graph-offline[]
    wav = b""  # the bytes of a .wav file, from storage or a resource
    rendered = None
    offline = OfflineAudioContext(2, 48000 * 5, 48000)
    clip = offline.decodeAudioData(wav)  # None if not a WAV file
    if clip is not None:
        src = offline.createBufferSource()
        src.setBuffer(clip)
        reverb = offline.createConvolver()
        reverb.setBuffer(clip)
        src.connect(reverb).connect(offline.getDestination())
        src.start()
        rendered = offline.startRendering()
    # end::audio-graph-offline[]
    return rendered
