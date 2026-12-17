# Python twin of card-terminals-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.payment.terminal import TerminalPaymentRequest
from java.com.codename1.payment.terminal.adyen import AdyenCloudTerminal


def snippet():
    # tag::card-terminals-java-003[]
    adyenKey = None  # null: your endpoint adds the key
    terminal = AdyenCloudTerminal(adyenKey, "POS-1", "V400m-324688179")
    terminal.collect(TerminalPaymentRequest(1250, "EUR").setReference("order-1042")).ready(
        lambda result: Log.p("Terminal answered " + str(result.getStatus())))
    # end::card-terminals-java-003[]
