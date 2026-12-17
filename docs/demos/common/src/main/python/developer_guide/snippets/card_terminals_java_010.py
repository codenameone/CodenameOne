# Python twin of card-terminals-java-010 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.io.link import SerialLink
from java.com.codename1.pos import EpsonEposPrinter, MtSicsScale, ReceiptDocument, StarCloudPrnt


def snippet():
    # tag::card-terminals-java-010[]
    order = (ReceiptDocument().bold(True).line("Order 42").bold(False)
             .columns("Margherita", "11.00").qr("https://example.com/o/42").cut())

    epson = EpsonEposPrinter("192.168.1.61")
    epson.print(order).except_(lambda err: Log.p("Epson: " + err.getMessage()))

    # On your server: the Star printer polls the URL this queue answers
    kitchen = StarCloudPrnt()
    kitchen.print(order).ready(lambda ok: Log.p("Kitchen printed"))

    scale = MtSicsScale(SerialLink("/dev/ttyUSB0", 9600))
    scale.readStable().ready(lambda w: Log.p(str(w.getGrams()) + " g"))
    # end::card-terminals-java-010[]
