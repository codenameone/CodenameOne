# Python twin of card-terminals-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.payment.terminal import TerminalPaymentRequest
from java.com.codename1.payment.terminal.stripe import StripeReaderTerminal


def snippet():
    # tag::card-terminals-java-002[]
    stripeKey = None  # null: your server adds the key
    reader = StripeReaderTerminal("tmr_FDOt2wlRZEdpd7", stripeKey)
    reader.collect(TerminalPaymentRequest(1250, "USD")).ready(
        lambda result: Log.p("Reader answered " + str(result.getStatus())))
    # end::card-terminals-java-002[]
