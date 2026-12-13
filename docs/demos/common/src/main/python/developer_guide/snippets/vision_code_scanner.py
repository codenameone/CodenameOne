# Python twin of vision-code-scanner (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.vision import CodeScanner
from java.com.codename1.components import ToastBar
from java.com.codename1.io import Log


def snippet(resultLabel):
    # tag::vision-code-scanner[]
    if not CodeScanner.isSupported():
        ToastBar.showErrorMessage("This device cannot scan codes")
        return

    def onCode(code):
        if code is None:
            return                       # the user backed out
        resultLabel.setText(code.getValue())

    CodeScanner.scan().ready(onCode).except_(lambda error: Log.e(error))
    # end::vision-code-scanner[]
