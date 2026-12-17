# Python twin of ai-and-speech-on-device-vision-script (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import TextRecognizer, TextScript, VisionImage, VisionOptions
from java.com.codename1.io import Log


def snippet(jpegBytes):
    # tag::ai-and-speech-on-device-vision-script[]
    recognizer = (TextRecognizer(VisionOptions()
                                .textScript(TextScript.japanese())))

    (recognizer.process(VisionImage.encoded(jpegBytes))
            .ready(lambda result: Log.p(result.getText())).except_(lambda error: Log.e(error)))
    # end::ai-and-speech-on-device-vision-script[]
