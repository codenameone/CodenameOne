"""Signing in with an e-mail address and a password."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from parley import telemetry
from parley.net import session
from parley.ui import nav, ui


def show(previous):
    form = ui.form("Sign in", "SignIn")
    ui.back(form, previous)
    page = ui.page()
    email = ui.field(page, "E-mail", "email", "you@example.com", TextArea.EMAILADDR)
    password = ui.field(page, "Password", "password", "", TextArea.PASSWORD)
    error = ui.text("", "PlError")
    error.setName("error")
    signIn = ui.primary("Sign in", "submit", None)

    def submit(e):
        if not email.getText().strip() or not password.getText():
            error.setText("Enter your e-mail and password.")
            ui.refresh(form)
            return
        signIn.setEnabled(False)
        error.setText("")

        def signedIn():
            telemetry.signedIn()
            nav.enter()

        def failed(status, message):
            signIn.setEnabled(True)
            error.setText(message)
            ui.refresh(form)

        session.signIn(email.getText().strip(), password.getText(), signedIn, failed)

    signIn.addActionListener(submit)
    page.add(error).add(signIn)
    form.add(BorderLayout.CENTER, page)
    form.show()
