# Python twin of vision-labels (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import ImageLabeler, VisionImage, VisionOptions
from java.com.codename1.io import Log
from java.java.lang import Math, StringBuilder


def snippet(photoPath, resultLabel):
    # tag::vision-labels[]
    labeler = ImageLabeler(VisionOptions()
                           .minimumConfidence(0.6)
                           .maximumResults(5))

    def onLabels(labels):
        summary = StringBuilder()
        for label in labels:
            (summary.append(label.getText())
             .append(" (")
             .append(Math.round(label.getConfidence() * 100))
             .append("%)\n"))
        resultLabel.setText(summary.toString())
        labeler.close()

    def onError(error):
        Log.e(error)
        labeler.close()

    labeler.process(VisionImage.fromFile(photoPath)).ready(onLabels).except_(onError)
    # end::vision-labels[]
