# Python twin of audio-graph-spatial (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media.audio import AudioContext, PanningModel


def spatial():
    # tag::audio-graph-spatial[]
    audio = AudioContext.create()
    if audio is not None:
        panner = audio.createPanner()
        panner.setPanningModel(PanningModel.HRTF)
        panner.getPositionX().setValue(3)
        panner.getPositionZ().setValue(-1)
        audio.getListener().getPositionX().setValue(0)
        tone = audio.createOscillator()
        tone.connect(panner).connect(audio.getDestination())
        tone.start()
        tone.stop(audio.getCurrentTime() + 2)
    # end::audio-graph-spatial[]
