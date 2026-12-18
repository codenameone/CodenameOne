# Python twin of vision-document (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import DocumentScanner, VisionImage
from java.com.codename1.io import Log
from java.com.codename1.ui import EncodedImage
from java.java.util import ArrayList


def snippet(photoPath, show):
    # tag::vision-document[]
    scanner = DocumentScanner()
    if not scanner.isSupported():
        # Google's Android document scanner is an interactive flow rather
        # than an analyzer, so Android reports this unsupported.
        scanner.close()
        return

    def onResult(result):
        pages = ArrayList()
        for i in range(result.getPageCount()):
            pages.add(EncodedImage.create(result.getPage(i)))
        show(pages)
        scanner.close()

    def onError(error):
        Log.e(error)
        scanner.close()

    scanner.process(VisionImage.fromFile(photoPath)).ready(onResult).except_(onError)
    # end::vision-document[]
