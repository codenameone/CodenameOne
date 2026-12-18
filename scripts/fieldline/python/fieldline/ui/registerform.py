"""Creates a technician's account and signs in with it.

Everyone who registers joins the crew: a technician with no jobs yet, who the
scheduler starts planning for once a dispatcher has set their skills. Nobody
registers as a dispatcher or an admin; those roles are granted.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage, TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.fieldline.api import RegisterDto

from fieldline import appconfig, telemetry
from fieldline.net import api, session
from fieldline.ui import ui


def show(previous):
    from fieldline.ui import nav
    f = ui.form("Join the crew", "Register")
    ui.back(f, previous)
    p = ui.page()
    p.add(ui.banner(FontImage.MATERIAL_HANDYMAN, "Your day, planned for you",
                    "Fieldline routes your jobs around the hours you set, the skills you have "
                    "and the time you take off.", "WlBannerIcon"))
    name = ui.field(p, "Name", "name", "As the customer will see it")
    email = ui.field(p, "Work e-mail", "email", "you@example.com", TextArea.EMAILADDR)
    phone = ui.field(p, "Mobile number", "phone", "+1 555 010 0000", TextArea.PHONENUMBER)
    password = ui.field(p, "Password", "password", "At least 8 characters", TextArea.PASSWORD)

    error = ui.text("", "WlError")
    error.setName("error")
    create = ui.primary("Create account", "submit", None)

    def submit(e):
        request = RegisterDto(email.getText().strip(), password.getText(), name.getText().strip(),
                              phone.getText().strip())

        def failed(status, message):
            create.setEnabled(True)
            error.setText(message)
            ui.refresh(f)

        def signedIn():
            appconfig.setMode(nav.FIELD, session.owner(request.email()))
            telemetry.registered()
            nav.enter()

        create.setEnabled(False)
        error.setText("")
        # The server checks every field and says what is wrong with the first
        # that fails, so nothing is validated twice.
        api.account().register(request, Net.to(
            lambda user: session.signIn(request.email(), request.password(), signedIn, failed), failed))

    create.addActionListener(submit)
    p.add(error).add(create)
    f.add(BorderLayout.CENTER, p)
    f.show()
