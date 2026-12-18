# Python twin of card-terminals-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.payment.terminal import TerminalPaymentRequest
from java.com.codename1.payment.terminal.mdb import MdbCashlessTerminal


def snippet():
    # tag::card-terminals-java-007[]
    def adapter(block, timeout):  # your adapter board
        return bytes(0)
    reader = MdbCashlessTerminal(adapter)
    reader.setItemNumber(12)

    def onResult(result):
        if result.isApproved():
            dispensed = True  # what the machine reported for item 12
            reader.completeVend(dispensed)
    reader.collect(TerminalPaymentRequest(250, "EUR")).ready(onResult)
    # end::card-terminals-java-007[]
