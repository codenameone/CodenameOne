# Python twin of vision-barcode-charset (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet():
    # tag::vision-barcode-charset[]
    Display.getInstance().setProperty("barcodeCharset", "windows-1250")
    # end::vision-barcode-charset[]
