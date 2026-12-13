# Python twin of card-terminals-java-009 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.io.link import TcpLink
from java.com.codename1.payment.terminal import TerminalPaymentRequest, TerminalRegistry, TerminalSettings
from java.com.codename1.payment.terminal.sumup import SumUpTerminal
from java.com.codename1.payment.terminal.zvt import ZvtTerminal
from java.com.codename1.pos import EscPosPrinter, PosSession, ReceiptDocument


def snippet():
    # tag::card-terminals-java-009[]
    SumUpTerminal.register()
    ZvtTerminal.register()

    # The provider and its settings come from the shop's configuration
    settings = (TerminalSettings()
                .set("readerId", "rdr_1JHCVHG5QJ8T0R4Q1FMA7ZKH0Y")
                .set("merchantCode", "MH4H92C7"))
    terminal = TerminalRegistry.create("sumup", settings)

    printer = EscPosPrinter(TcpLink("192.168.1.60", 9100))
    pos = (PosSession(terminal)
           .setPrinter(printer)
           .setDrawer(printer)
           .setDeviceErrorHandler(lambda err: Log.p("Device: " + err.getMessage())))

    sale = (ReceiptDocument()
            .align(ReceiptDocument.CENTER).bold(True).line("CAFE").bold(False)
            .align(ReceiptDocument.LEFT)
            .columns("Latte", "3.50")
            .columns("Croissant", "2.20")
            .rule()
            .columns("Total", "5.70 EUR"))
    (pos.pay(TerminalPaymentRequest(570, "EUR"), sale)
     .ready(lambda result: Log.p("Paid: " + str(result.isApproved())))
     .except_(lambda err: Log.p("Payment: " + err.getMessage())))
    # end::card-terminals-java-009[]
