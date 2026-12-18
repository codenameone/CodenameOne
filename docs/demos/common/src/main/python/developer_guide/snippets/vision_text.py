# Python twin of vision-text (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import TextRecognizer, VisionImage
from java.com.codename1.io import Log


def snippet(photoPath, textArea):
    # tag::vision-text[]
    recognizer = TextRecognizer()

    def onText(result):
        textArea.setText(result.getText())
        recognizer.close()

    def onError(error):
        Log.e(error)
        recognizer.close()

    recognizer.process(VisionImage.fromFile(photoPath)).ready(onText).except_(onError)
    # end::vision-text[]
