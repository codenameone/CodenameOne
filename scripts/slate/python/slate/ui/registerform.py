"""Creates an account, signs in with it and goes on to verify the phone.

Everyone who registers is a client, free to see what is free and book it.
Taking bookings and running the business are roles the owner grants; nobody
registers into them."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CN, TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.slate.api import RegisterDto

from slate import appconfig, telemetry
from slate.net import api, session
from slate.ui import nav, ui


def show(previous):
    from slate.ui import verifyphoneform
    f = ui.form("Create an account", "Register")
    ui.back(f, previous)
    page = ui.page()
    name = ui.field(page, "Name", "name", "What your coaches will call you")
    email = ui.field(page, "E-mail", "email", "you@example.com", TextArea.EMAILADDR)
    phone = ui.field(page, "Mobile number", "phone", "+1 555 010 0000", TextArea.PHONENUMBER)
    password = ui.field(page, "Password", "password", "At least 8 characters", TextArea.PASSWORD)
    error = ui.text("", "SvError")
    error.setName("error")
    create = ui.primary("Create account", "submit", None)

    def submit(e):
        request = RegisterDto(email.getText().strip(), password.getText(), name.getText().strip(),
                              phone.getText().strip())

        def failed(status, message):
            def shown():
                create.setEnabled(True)
                error.setText(message)
                ui.refresh(f)

            CN.callSerially(shown)

        def signedIn():
            appconfig.setMode(nav.CLIENT, session.owner(request.email()))
            telemetry.registered()
            CN.callSerially(lambda: verifyphoneform.show(nav.enter))

        create.setEnabled(False)
        error.setText("")
        # The server checks every field and says what is wrong with the first
        # that fails, so nothing is validated twice.
        api.account().register(request, Net.to(
            lambda user: session.signIn(request.email(), request.password(), signedIn, failed), failed))

    create.addActionListener(submit)
    page.add(error).add(create)
    f.add(BorderLayout.CENTER, page)
    f.show()
