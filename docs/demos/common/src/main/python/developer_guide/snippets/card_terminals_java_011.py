# Python twin of card-terminals-java-011 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.payment.terminal import TerminalPaymentRequest
from java.com.codename1.payment.terminal.intent import IntentPaymentTerminal
from java.com.codename1.pos import DataWedgeScanner, PosSession, SunmiPrinter, SunmiScanner


def snippet():
    # tag::card-terminals-java-011[]
    # The acquirer's payment app on the same device takes the card
    terminal = IntentPaymentTerminal("com.example.acquirer.PAY", "com.example.acquirer")
    terminal.setAmountKey("amount")
    terminal.setCurrencyKey("currency")
    terminal.setResultKey("status")
    terminal.setApprovedValues("APPROVED")
    terminal.setDeclinedValues("DECLINED")
    terminal.setTransactionIdKey("transactionId")

    pos = PosSession(terminal)
    printer = SunmiPrinter()
    if printer.isSupported():
        pos.setPrinter(printer)
        pos.setScanner(SunmiScanner())
    else:
        pos.setScanner(DataWedgeScanner())
    pos.startScanning(lambda code: Log.p("Scanned " + code))
    terminal.collect(TerminalPaymentRequest(1250, "EUR")).ready(
        lambda result: Log.p("Approved: " + str(result.isApproved())))
    # end::card-terminals-java-011[]
