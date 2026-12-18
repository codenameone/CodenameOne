# Python twin of platform-pay (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.payment import PlatformPay


def snippet():
    # tag::platform-pay[]
    req = PlatformPay.Request("Coffee", "4.50", "USD", "US")
    req.setMerchantId("merchant.com.example.shop")
    req.setGateway("stripe", "pk_test_123")
    if PlatformPay.isSupported():
        def on_result(r):
            if r.getStatus() == PlatformPay.Result.SUCCESS:
                Log.p("Send to the server: " + r.getToken())
                # When the server has charged the token, close the
                # sheet with the outcome. Here it is assumed to work.
                r.complete(True)
            elif r.getStatus() == PlatformPay.Result.FAILED:
                Log.p("Payment failed: " + r.getError())
        PlatformPay.requestPayment(req, on_result)
    # end::platform-pay[]
