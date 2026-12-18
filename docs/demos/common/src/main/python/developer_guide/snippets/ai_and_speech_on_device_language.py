# Python twin of ai-and-speech-on-device-language (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.language import LanguageBackends, LanguageOptions, Translator
from java.com.codename1.io import Log


def snippet():
    # tag::ai-and-speech-on-device-language[]
    options = ((LanguageOptions()
               .backend(LanguageBackends.mlKitTranslation())))
    if Translator.isSupported(options):
        (Translator.translate("Where is the station?", "en", "fr", options)
                .ready(lambda value: Log.p(value)).except_(lambda error: Log.e(error)))
    # end::ai-and-speech-on-device-language[]
