# Python twin of barcodes.
from java.com.codename1.qrcode import BarcodeImage
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::barcodes[]
    form = Form("Shipping label", BoxLayout.y())
    # the check digit is added for 12 digits, and verified for 13
    ean = BarcodeImage.create(BarcodeImage.EAN_13, "400638133393", 600, 200)
    tracking = BarcodeImage.create(BarcodeImage.CODE_128, "SHIP-2024-000417", 600, 160)
    part = BarcodeImage.create(BarcodeImage.DATA_MATRIX, "PART-0042 LOT 7", 240, 240)
    form.add(Label(ean)).add(Label(tracking)).add(Label(part))
    form.show()
    # end::barcodes[]
