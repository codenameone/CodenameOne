"""The name a customer sees on the sign-off, and the number dispatch calls."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from fieldline.net import account, session
from fieldline.ui import ui


def show(previous, saved):
    """``saved`` is where to go once the profile is saved: a screen that shows
    the name is built again there."""
    f = ui.form("Profile", "Profile")
    ui.back(f, previous)
    user = session.user()
    profile = account.profile()
    p = ui.page()
    p.add(ui.person(user.displayName(), user.username(), None))
    name = ui.field(p, "Name", "name", "As the customer will see it")
    name.setText(user.displayName() if profile is None else profile.name())
    phone = ui.field(p, "Mobile number", "phone", "+1 555 010 0000", TextArea.PHONENUMBER)
    phone.setText(user.phone() if profile is None else profile.phone())
    p.add(ui.text("Dispatch calls this number when a job changes while you are on the road.", "WlMuted"))

    error = ui.text("", "WlError")
    error.setName("error")
    save = ui.primary("Save", "submit", None)

    def failed(status, message):
        save.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        save.setEnabled(False)
        error.setText("")
        account.saveProfile(name.getText().strip(), phone.getText().strip(), saved, failed)

    save.addActionListener(submit)
    p.add(error).add(save)
    f.add(BorderLayout.CENTER, p)
    f.show()
