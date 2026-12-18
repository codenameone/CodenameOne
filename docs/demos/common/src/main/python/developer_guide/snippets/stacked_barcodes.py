# Python twin of stacked-barcodes.
from java.com.codename1.qrcode import BarcodeImage
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::stacked-barcodes[]
    form = Form("Boarding pass", BoxLayout.y())
    # "pass" is a keyword in Python, so the Java variable is renamed
    boardingPass = BarcodeImage.create(BarcodeImage.PDF417, "M1DOE/JANE EABC123 TLVJFKLY 0001", 600, 200)
    ticket = BarcodeImage.create(BarcodeImage.AZTEC, "TICKET 4471-0093", 240, 240)
    form.add(Label(boardingPass)).add(Label(ticket))
    form.show()
    # end::stacked-barcodes[]
