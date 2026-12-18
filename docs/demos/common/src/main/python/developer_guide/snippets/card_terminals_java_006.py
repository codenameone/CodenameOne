# Python twin of card-terminals-java-006 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.hardware import SerialPort
from java.com.codename1.io import Log
from java.com.codename1.io.link import SerialLink, TcpLink
from java.com.codename1.payment.terminal import TerminalPaymentRequest
from java.com.codename1.payment.terminal.zvt import ZvtTerminal


def snippet():
    # tag::card-terminals-java-006[]
    overLan = ZvtTerminal(TcpLink("192.168.1.80", 20007), 0)
    overCable = ZvtTerminal(SerialLink("COM3", 9600, 8, SerialPort.PARITY_NONE, 2), 123456)
    overCable.setReceiptsToApp(True)

    def onResult(result):
        if result.getReceipt() is not None:
            Log.p("Card " + str(result.getReceipt().getBrand()))
    overLan.collect(TerminalPaymentRequest(1250, "EUR")).ready(onResult)
    overLan.reconcile().ready(lambda day: Log.p("Batch total " + str(day.getTotalAmount())))
    # end::card-terminals-java-006[]
