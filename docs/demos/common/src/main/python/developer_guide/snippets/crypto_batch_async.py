# Python twin of crypto-batch-async (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import CryptoBatch
from java.com.codename1.ui import Label


def snippet():
    # tag::crypto-batch-async[]
    hashes = []
    signatures = []
    publicKeys = []
    status = Label("Scanning...")

    def done(valid, error):
        # on the EDT: safe to update the UI
        if error is not None:
            status.setText("Scan failed: " + error.getMessage())
            return
        good = 0
        for v in valid:
            if v:
                good += 1
        status.setText(str(good) + " of " + str(len(valid)) + " deposits verified")
    CryptoBatch.verifySecp256k1Async(hashes, signatures, publicKeys, done)
    # end::crypto-batch-async[]
