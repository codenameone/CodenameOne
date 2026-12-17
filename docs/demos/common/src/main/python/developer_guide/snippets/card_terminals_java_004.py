# Python twin of card-terminals-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.payment.terminal import TerminalOperation, TerminalOutcomeUnknownException, TerminalPaymentRequest, TerminalRefundRequest
from java.com.codename1.payment.terminal.square import SquareTerminal


def snippet():
    # tag::card-terminals-java-004[]
    terminal = SquareTerminal("device-id", None)
    hold = (TerminalPaymentRequest(5000, "USD")
            .setReference("table-7")
            .setPreAuthorization(True))

    def onAuthorized(auth):
        if not auth.isApproved():
            return
        id = auth.getTransactionId()
        # later, for the final amount including the tip
        terminal.capture(id, 5750, "USD").ready(lambda done: Log.p("Captured " + str(done.getStatus())))

    def onError(err):
        if isinstance(err, TerminalOutcomeUnknownException):
            # the card may have been charged: look it up before charging again
            terminal.lookup("table-7").ready(lambda found: Log.p("It was " + str(found.getStatus())))

    terminal.collect(hold).ready(onAuthorized).except_(onError)

    if terminal.supports(TerminalOperation.REFUND):
        terminal.refund(TerminalRefundRequest(1250, "USD").setOriginalTransactionId("pi_123"))
    # end::card-terminals-java-004[]
