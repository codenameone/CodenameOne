"""Proves the phone number is the user's, which the server asks for before the
first class.

The code is the server's: it makes it up, texts it, and is the only one who
checks it. The app never sees the code unless the server is a development one
with no SMS provider configured, which sends it back so the flow can be tried
without a phone."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.slate.api import PhoneCodeDto

from slate import telemetry
from slate.net import api, session
from slate.ui import lang, ui


def show(after):
    """``after`` is where to go once the number is verified, or the user
    decides to leave it for later."""
    f = ui.form("Verify your number", "VerifyPhone")
    user = session.user()
    page = ui.page()
    page.add(ui.text(lang.tr("We sent a six-digit code to your phone.") if user is None or user.phone() is None
                     else lang.tr("We sent a six-digit code to {0}.", user.phone()), "SvText"))
    demo = ui.text("", "SvNotice")
    demo.setName("demoCode")
    demo.setHidden(True)
    page.add(demo)
    code = ui.field(page, "Code", "code", "000000", TextArea.NUMERIC)
    error = ui.text("", "SvError")
    error.setName("error")
    verify = ui.primary("Verify", "submit", None)

    def verified(user):
        session.setUser(user)
        telemetry.phoneVerified()
        after()

    def refused(status, message):
        verify.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        entered = PhoneCodeDto(code.getText().strip())
        verify.setEnabled(False)
        error.setText("")
        api.account().verifyPhone(entered, Net.to(verified, refused))

    verify.addActionListener(submit)

    def challenged(challenge):
        if challenge.demoCode() is not None and len(challenge.demoCode()) > 0:
            demo.setText(lang.tr("This is a development server, so no text was sent. Your code is {0}.",
                                 challenge.demoCode()))
            demo.setHidden(False)
            ui.refresh(f)

    def notSent(status, message):
        error.setText(message)
        ui.refresh(f)

    def send():
        api.account().startPhoneVerification(Net.to(challenged, notSent))

    page.add(error).add(verify)
    page.add(ui.link("Send a new code", "resend", lambda e: send()))
    page.add(ui.link("Not now", "skip", lambda e: after()))
    f.add(BorderLayout.CENTER, page)
    f.show()
    send()
