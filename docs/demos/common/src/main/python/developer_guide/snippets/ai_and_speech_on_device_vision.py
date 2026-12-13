# Python twin of ai-and-speech-on-device-vision (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import TextRecognizer, VisionBackends, VisionImage, VisionOptions
from java.com.codename1.io import Log


def snippet(jpegBytes):
    # tag::ai-and-speech-on-device-vision[]
    options = ((VisionOptions()
               .backend(VisionBackends.mlKitTextRecognition())
               .minimumConfidence(0.5)))

    (TextRecognizer(options)
            .process(VisionImage.encoded(jpegBytes))
            .ready(lambda result: Log.p(result.getText())).except_(lambda error: Log.e(error)))
    # end::ai-and-speech-on-device-vision[]
