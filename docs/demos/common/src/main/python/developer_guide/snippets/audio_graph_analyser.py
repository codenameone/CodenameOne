# Python twin of audio-graph-analyser (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media.audio import OfflineAudioContext


def level():
    # tag::audio-graph-analyser[]
    audio = OfflineAudioContext(1, 4096, 44100)
    osc = audio.createOscillator()
    analyser = audio.createAnalyser()
    osc.connect(analyser).connect(audio.getDestination())
    osc.start()
    audio.startRendering()
    spectrum = [0.0] * analyser.getFrequencyBinCount()
    analyser.getFloatFrequencyData(spectrum)
    loudest = -1000.0
    for db in spectrum:
        loudest = max(loudest, db)
    # end::audio-graph-analyser[]
    return loudest
