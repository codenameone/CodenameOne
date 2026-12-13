"""E-mail and password. The form is the app's own; what happens when it is
submitted is in session.signIn."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from fieldline import telemetry
from fieldline.net import session
from fieldline.ui import ui


def show(previous):
    from fieldline.ui import nav
    f = ui.form("Sign in", "SignIn")
    ui.back(f, previous)
    p = ui.page()
    email = ui.field(p, "E-mail", "email", "you@example.com", TextArea.EMAILADDR)
    password = ui.field(p, "Password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "WlError")
    error.setName("error")
    signIn = ui.primary("Sign in", "submit", None)

    def signedIn():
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
        session.signIn(email.getText().strip(), password.getText(), signedIn, failed)

    signIn.addActionListener(submit)
    p.add(error).add(signIn)
    f.add(BorderLayout.CENTER, p)
    f.show()
