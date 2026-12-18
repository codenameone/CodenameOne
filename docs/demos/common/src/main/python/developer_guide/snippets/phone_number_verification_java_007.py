# Python twin of phone-number-verification-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import PhoneVerification
from java.com.codename1.io.rest import Rest


def snippet(myApi, storeSession):
    # tag::phone-number-verification-java-007[]
    verify = PhoneVerification()

    def send_code(number, response):
        def on_start(result):
            if result.getResponseCode() == 200:
                response.succeeded()
            else:
                response.failed(None)

        Rest.post(myApi + "/verify/start") \
            .jsonContent() \
            .body("{\"phone\":\"" + number + "\"}") \
            .fetchAsJsonMap(on_start)

    def check_code(number, code, response):
        def on_check(result):
            if result.getResponseCode() == 200:
                storeSession(result.getResponseData())
                response.succeeded()
            else:
                response.failed(None)

        Rest.post(myApi + "/verify/check") \
            .jsonContent() \
            .body("{\"phone\":\"" + number + "\",\"code\":\"" + code + "\"}") \
            .fetchAsJsonMap(on_check)

    verify.setCodeSender(send_code)
    verify.setCodeVerifier(check_code)
    # end::phone-number-verification-java-007[]
