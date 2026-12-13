# Python twin of ai-and-speech-java-015 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.media import TextToSpeech, TtsOptions


def snippet():
    # tag::ai-and-speech-java-015[]
    if TextToSpeech.isSupported():
        opts = (TtsOptions()
                .setLanguageTag("fr-FR")
                .setRate(1.0))
        TextToSpeech.speak("Bonjour", opts)
    # end::ai-and-speech-java-015[]
