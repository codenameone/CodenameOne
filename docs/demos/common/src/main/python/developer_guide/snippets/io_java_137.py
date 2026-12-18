# Python twin of io-java-137.
from java.com.codename1.components import ToastBar


def snippet(result):
    # tag::io-java-137[]
    if result.getResponseCode() < 200 or result.getResponseCode() > 299:
        error = None
        if result.getResponseData() is not None:
            error = result.getResponseData().get("error_message")
        if error is None:
            error = "Error sending SMS: " + str(result.getResponseCode())
        ToastBar.showErrorMessage(error)
    # end::io-java-137[]
