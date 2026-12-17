"""Creating an account."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.parley.api import RegisterDto

from parley import appconfig, telemetry
from parley.net import api, session
from parley.ui import nav, ui


def show(previous):
    from parley.ui import verifyphoneform
    form = ui.form("Create an account", "Register")
    ui.back(form, previous)
    page = ui.page()
    name = ui.field(page, "Name", "name", "What your contacts will see")
    email = ui.field(page, "E-mail", "email", "you@example.com", TextArea.EMAILADDR)
    phone = ui.field(page, "Mobile number", "phone", "+1 555 010 0000", TextArea.PHONENUMBER)
    password = ui.field(page, "Password", "password", "At least 8 characters", TextArea.PASSWORD)
    error = ui.text("", "PlError")
    error.setName("error")
    create = ui.primary("Create account", "submit", None)

    def submit(e):
        request = RegisterDto(email.getText().strip(), password.getText(), name.getText().strip(),
                              phone.getText().strip())

        def failed(status, message):
            create.setEnabled(True)
            error.setText(message)
            ui.refresh(form)

        def registered(user):
            def signedIn():
                appconfig.setMode(nav.CHATS, session.owner(request.email()))
                telemetry.registered()
                verifyphoneform.show(nav.enter)

            session.signIn(request.email(), request.password(), signedIn, failed)

        create.setEnabled(False)
        error.setText("")
        # The server checks every field and says what is wrong with the first
        # that fails, so nothing is validated twice.
        api.account().register(request, Net.to(registered, failed))

    create.addActionListener(submit)
    page.add(error).add(create)
    form.add(BorderLayout.CENTER, page)
    form.show()
