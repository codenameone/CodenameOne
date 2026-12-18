# Python twin of vision-code-scanner-options (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import BarcodeFormat, CodeScanner, CodeScannerOptions
from java.com.codename1.io import Log


def snippet(checkIn):
    # tag::vision-code-scanner-options[]
    options = (CodeScannerOptions()
               .title("Boarding pass")
               .hint("Hold the pass flat inside the frame")
               .formats(BarcodeFormat.PDF417, BarcodeFormat.AZTEC))

    def onCode(code):
        if code is not None:
            checkIn(code.getValue())

    CodeScanner.scan(options).ready(onCode).except_(lambda error: Log.e(error))
    # end::vision-code-scanner-options[]
