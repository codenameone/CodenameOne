# Python twin of near-field-communication-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.nfc import Nfc, NfcReadOptions
from java.com.codename1.ui import Display


def snippet():
    # tag::near-field-communication-java-001[]
    nfc = Nfc.getInstance()
    if not nfc.canRead():
        # no NFC hardware, or it is disabled in system settings
        return

    def on_result(msg, err):
        if err is not None:
            return
        url = msg.getFirstRecord().getUriPayload()
        Display.getInstance().execute(url)

    nfc.readNdef(NfcReadOptions()
            .setNdefOnly(True)
            .setAlertMessage("Hold near the poster")).onResult(on_result)
    # end::near-field-communication-java-001[]
