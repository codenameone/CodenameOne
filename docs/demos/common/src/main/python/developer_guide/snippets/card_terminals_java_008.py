# Python twin of card-terminals-java-008 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.io.link import SerialLink, TcpLink
from java.com.codename1.pos import EscPosPrinter, LinkScanner


def snippet():
    # tag::card-terminals-java-008[]
    printer = EscPosPrinter(TcpLink("192.168.1.60", 9100))
    (printer.align(EscPosPrinter.CENTER).bold(True).size(2, 2).line("CAFE")
     .size(1, 1).bold(False).align(EscPosPrinter.LEFT)
     .line("Latte              3.50")
     .qr("https://example.com/r/1042")
     .feed(3).cut().openDrawer())
    printer.print().except_(lambda err: Log.p("Printer: " + err.getMessage()))

    scanner = LinkScanner(SerialLink("/dev/ttyACM0", 9600))
    scanner.start(lambda code: Log.p("Scanned " + code))
    # end::card-terminals-java-008[]
