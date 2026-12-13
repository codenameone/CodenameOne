# Python twin of vision-still-barcode (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import BarcodeFormat, BarcodeScanner, VisionImage
from java.com.codename1.io import Log


def snippet(photoPath, lookUpProduct):
    # tag::vision-still-barcode[]
    scanner = BarcodeScanner()

    def onCodes(codes):
        for code in codes:
            if BarcodeFormat.matches(code, BarcodeFormat.EAN_13, BarcodeFormat.UPC_A):
                lookUpProduct(code.getValue())
        scanner.close()

    def onError(error):
        Log.e(error)
        scanner.close()

    scanner.process(VisionImage.fromFile(photoPath)).ready(onCodes).except_(onError)
    # end::vision-still-barcode[]
