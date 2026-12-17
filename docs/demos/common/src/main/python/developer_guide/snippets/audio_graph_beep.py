# Python twin of audio-graph-beep (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media.audio import AudioContext, BiquadFilterType


def beep():
    # tag::audio-graph-beep[]
    audio = AudioContext.create()
    if audio is not None:  # null where the platform has no real-time output
        osc = audio.createOscillator()
        osc.getFrequency().setValue(440)
        env = audio.createGain()
        now = audio.getCurrentTime()
        env.getGain().setValueAtTime(0, now)
        env.getGain().linearRampToValueAtTime(0.5, now + 0.02)
        env.getGain().exponentialRampToValueAtTime(0.001, now + 1)
        filter_ = audio.createBiquadFilter()
        filter_.setType(BiquadFilterType.LOWPASS)
        filter_.getFrequency().setValue(1200)
        osc.connect(filter_).connect(env).connect(audio.getDestination())
        osc.start(now)
        osc.stop(now + 1)
    # end::audio-graph-beep[]
