# Python twin of card-terminals-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.payment.terminal import TerminalPaymentRequest
from java.com.codename1.payment.terminal.tap import TapToPay
from java.com.codename1.ui import Dialog
from java.com.codename1.util import AsyncResource


def snippet():
    # tag::card-terminals-java-001[]
    # Both values come from your server; these are placeholders.
    clientSecretFromServer = "pi_123_secret_456"

    def tokens():
        token = AsyncResource()
        token.complete("pst_test_connection_token")
        return token
    if TapToPay.isSupported():
        tap = TapToPay(tokens, "tml_FDOtHwxAAdIJOh")
        tap.setMerchantDisplayName("Corner Bakery")
        req = (TerminalPaymentRequest(450, "USD")
               .setProviderReference(clientSecretFromServer))

        def onResult(result):
            if result.isApproved():
                Dialog.show("Paid", result.getTransactionId(), "OK", None)
        tap.collect(req).ready(onResult)
    # end::card-terminals-java-001[]
