# Python twin of vision-segmentation (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import SelfieSegmenter, VisionImage
from java.com.codename1.io import Log
from java.com.codename1.ui import EncodedImage


def snippet(jpegBytes, preview):
    # tag::vision-segmentation[]
    photo = EncodedImage.create(jpegBytes)
    segmenter = SelfieSegmenter()

    def onMask(mask):
        # Below 60% foreground confidence becomes transparent, so whatever
        # is painted behind this image shows through.
        person = mask.cutOut(photo, 0.6)
        preview.setIcon(person)
        segmenter.close()

    def onError(error):
        Log.e(error)
        segmenter.close()

    segmenter.process(VisionImage.encoded(jpegBytes)).ready(onMask).except_(onError)
    # end::vision-segmentation[]
