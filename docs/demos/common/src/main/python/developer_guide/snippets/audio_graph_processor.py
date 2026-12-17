# Python twin of audio-graph-processor (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media.audio import OfflineAudioContext


def process(inp, out, params):
    # Bit-crush each channel to 8 levels.
    for c in range(min(len(out[0]), len(inp[0]))):
        for i in range(128):
            out[0][c][i] = int(inp[0][c][i] * 8 + 0.5) / 8.0


def snippet():
    # tag::audio-graph-processor[]
    audio = OfflineAudioContext(2, 44100, 44100)
    crusher = audio.createAudioProcessor(process, 2)
    # end::audio-graph-processor[]
    return crusher
