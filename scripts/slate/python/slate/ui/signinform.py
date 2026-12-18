"""E-mail and password. The form is the app's own; what happens when it is
submitted is in ``session.signIn``."""
from java.com.codename1.ui import CN, TextArea
from java.com.codename1.ui.layouts import BorderLayout

from slate import telemetry
from slate.net import session
from slate.ui import nav, ui


def show(previous):
    f = ui.form("Sign in", "SignIn")
    ui.back(f, previous)
    page = ui.page()
    email = ui.field(page, "E-mail", "email", "you@example.com", TextArea.EMAILADDR)
    password = ui.field(page, "Password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "SvError")
    error.setName("error")
    signIn = ui.primary("Sign in", "submit", None)

    def entered():
        telemetry.signedIn()
        CN.callSerially(nav.enter)

    def refused(status, message):
        def shown():
            signIn.setEnabled(True)
            error.setText(message)
            ui.refresh(f)

        CN.callSerially(shown)

    def submit(e):
        if len(email.getText().strip()) == 0 or len(password.getText()) == 0:
            error.setText("Enter your e-mail and password.")
            ui.refresh(f)
            return
        signIn.setEnabled(False)
        error.setText("")
        session.signIn(email.getText().strip(), password.getText(), entered, refused)

    signIn.addActionListener(submit)
    page.add(error).add(signIn)
    f.add(BorderLayout.CENTER, page)
    f.show()
