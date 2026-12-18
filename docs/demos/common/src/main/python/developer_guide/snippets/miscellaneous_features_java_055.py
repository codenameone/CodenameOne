# Python twin of miscellaneous-features-java-055 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.ui import Dialog, Display


def snippet(data, phone, showUIDialogToEditMessageData):
    # tag::miscellaneous-features-java-055[]
    try:
        support = Display.getInstance().getSMSSupport()
        if support == Display.SMS_NOT_SUPPORTED:
            return
        elif support == Display.SMS_SEAMLESS:
            showUIDialogToEditMessageData()
            Display.getInstance().sendSMS(phone, data)
            return
        else:
            # interactive ports hand off to the platform composer. On
            # Android the two-argument overload asks for a seamless
            # send it does not implement, and nothing happens at all
            Display.getInstance().sendSMS(phone, data, True)
            return
    except OSError as err:
        Log.e(err)
        Dialog.show("SMS Failed", "Unable to send the SMS", "OK", None)
    # end::miscellaneous-features-java-055[]
