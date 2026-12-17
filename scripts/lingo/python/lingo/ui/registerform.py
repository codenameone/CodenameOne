"""Creates a learner's account and signs in with it.

Everyone who registers is a learner. Nobody registers as a creator or an
admin; those roles are granted."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage, TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.lingo.api import RegisterDto

from lingo import appconfig, telemetry
from lingo.net import api, session
from lingo.ui import nav, ui


def show(previous):
    f = ui.form("Start learning", "Register")
    ui.back(f, previous)
    page = ui.page()
    page.add(ui.banner(FontImage.MATERIAL_TRANSLATE, "Five minutes a day",
                       "Practise speaking with an AI tutor, keep a streak and earn signed "
                       "certificates.", "LnBannerIcon"))
    name = ui.field(page, "Name", "name", "As it appears on your certificates")
    email = ui.field(page, "E-mail", "email", "you@example.com", TextArea.EMAILADDR)
    phone = ui.field(page, "Mobile number", "phone", "+1 555 010 0000", TextArea.PHONENUMBER)
    password = ui.field(page, "Password", "password", "At least 8 characters", TextArea.PASSWORD)
    error = ui.text("", "LnError")
    error.setName("error")
    create = ui.primary("Create account", "submit", None)

    def submit(e):
        request = RegisterDto(email.getText().strip(), password.getText(),
                              name.getText().strip(), phone.getText().strip())

        def failed(status, message):
            create.setEnabled(True)
            error.setText(message)
            ui.refresh(f)

        def signedIn():
            appconfig.setMode(nav.LEARN, session.owner(request.email()))
            telemetry.registered()
            nav.enter()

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
