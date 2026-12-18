# Python twin of media-and-audio-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media import AudioEffects


def snippet(livePcm, stereoMusic, stereoInterview):
    # tag::media-and-audio-java-003[]
    voice = AudioEffects.normalize(livePcm, 0.9)
    brighter = AudioEffects.equalize(voice,
            0.8,  # low band gain
            1.0,  # mid band gain
            1.25  # high band gain
    )

    karaoke = AudioEffects.removeCenter(stereoMusic)
    centeredSpeech = AudioEffects.isolateCenter(stereoInterview)
    voiceEnhanced = AudioEffects.midSide(stereoInterview, 1.4, 0.6)
    # end::media-and-audio-java-003[]
