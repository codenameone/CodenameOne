"""Entering the six-digit code texted to the person's phone."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.parley.api import PhoneCodeDto

from parley import telemetry
from parley.net import api, session
from parley.ui import lang, ui


def show(after):
    form = ui.form("Verify your number", "VerifyPhone")
    user = session.user()
    page = ui.page()
    page.add(ui.text(lang.tr("We sent a six-digit code to your phone.") if user is None or user.phone() is None
                     else lang.tr("We sent a six-digit code to {0}.", user.phone()), "PlText"))
    demo = ui.text("", "PlNotice")
    demo.setName("demoCode")
    demo.setHidden(True)
    page.add(demo)
    code = ui.field(page, "Code", "code", "000000", TextArea.NUMERIC)
    error = ui.text("", "PlError")
    error.setName("error")
    verify = ui.primary("Verify", "submit", None)

    def submit(e):
        entered = PhoneCodeDto(code.getText().strip())
        verify.setEnabled(False)
        error.setText("")

        def verified(updated):
            session.setUser(updated)
            telemetry.phoneVerified()
            after()

        def failed(status, message):
            verify.setEnabled(True)
            error.setText(message)
            ui.refresh(form)

        api.account().verifyPhone(entered, Net.to(verified, failed))

    verify.addActionListener(submit)

    def send():
        def challenged(challenge):
            if challenge.demoCode():
                demo.setText(lang.tr("This is a development server, so no text was sent. Your code is {0}.",
                                     challenge.demoCode()))
                demo.setHidden(False)
                ui.refresh(form)

        def failed(status, message):
            error.setText(message)
            ui.refresh(form)

        api.account().startPhoneVerification(Net.to(challenged, failed))

    page.add(error).add(verify)
    page.add(ui.link("Send a new code", "resend", lambda e: send()))
    page.add(ui.link("Not now", "skip", lambda e: after()))
    form.add(BorderLayout.CENTER, page)
    form.show()
    send()
