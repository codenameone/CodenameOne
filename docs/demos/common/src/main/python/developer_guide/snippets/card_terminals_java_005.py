# Python twin of card-terminals-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.payment.terminal import TerminalPaymentRequest
from java.com.codename1.payment.terminal.adyen import AdyenLocalTerminal
from java.com.codename1.payment.terminal.square import SquareTerminal


def snippet():
    # tag::card-terminals-java-005[]
    square = SquareTerminal("device-id-from-pairing", None)
    square.setLive(True)

    adyen = AdyenLocalTerminal("192.168.1.42", "POS-1", "V400m-324688179",
                               "key-identifier", "key-passphrase", 1)
    adyen.collect(TerminalPaymentRequest(1250, "EUR")).ready(
        lambda result: Log.p("Adyen answered " + str(result.getStatus())))
    # end::card-terminals-java-005[]
