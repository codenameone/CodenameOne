# Python twin of audio-waveform (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import AudioWaveform
from java.com.codename1.io import Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout
from java.java.lang import Math


def snippet():
    # tag::audio-waveform[]
    form = Form("Voice message", BoxLayout.y())
    # 16-bit samples, normally decoded from the recording
    pcm = [int(Math.sin(i / 40.0) * 12000 * Math.sin(i / 900.0)) for i in range(4800)]
    wave = AudioWaveform(AudioWaveform.levelsFromPcm(pcm, 48))
    wave.setSeekable(True)
    wave.addActionListener(lambda e: Log.p("Seek to " + str(wave.getProgress())))
    form.add(wave)
    form.show()
    # while playing, unless the user is dragging
    if not wave.isSeeking():
        wave.setProgress(0.25)
    # end::audio-waveform[]
