"""E-mail and password. The form is the app's own; what happens when it is
submitted is in ``session.signIn``."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from lingo import telemetry
from lingo.net import session
from lingo.ui import nav, ui


def show(previous):
    f = ui.form("Sign in", "SignIn")
    ui.back(f, previous)
    page = ui.page()
    email = ui.field(page, "E-mail", "email", "you@example.com", TextArea.EMAILADDR)
    password = ui.field(page, "Password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "LnError")
    error.setName("error")
    signIn = ui.primary("Sign in", "submit", None)

    def done():
        telemetry.signedIn()
        nav.enter()

    def failed(status, message):
        signIn.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        if not email.getText().strip() or not password.getText():
            error.setText("Enter your e-mail and password.")
            ui.refresh(f)
            return
        signIn.setEnabled(False)
        error.setText("")
        session.signIn(email.getText().strip(), password.getText(), done, failed)

    signIn.addActionListener(submit)
    page.add(error).add(signIn)
    f.add(BorderLayout.CENTER, page)
    f.show()
