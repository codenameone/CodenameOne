# Python twin of miscellaneous-features-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.ui import Dialog, Display


def snippet():
    # tag::miscellaneous-features-java-001[]
    try:
        # true opens the platform composer, which is what both Android and
        # iOS offer. iOS opens it either way, but Android takes the flag
        # literally and its background path is not implemented
        Display.getInstance().sendSMS("+999999999", "My SMS Message", True)
        # Or: CN.sendSMS("+999999999", "My SMS Message", true);
    except OSError as err:
        Log.e(err)
        Dialog.show("SMS Failed", "Unable to send the SMS", "OK", None)
    # end::miscellaneous-features-java-001[]
