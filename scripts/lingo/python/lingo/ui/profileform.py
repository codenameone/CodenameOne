"""The name printed on the learner's certificates, and their number."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from lingo.net import account, session
from lingo.ui import ui


def show(previous, saved):
    """``saved``: where to go once the profile is saved; a screen that shows
    the name is built again there."""
    f = ui.form("Profile", "Profile")
    ui.back(f, previous)
    user = session.user()
    profile = account.profile()
    page = ui.page()
    page.add(ui.person(user.displayName(), user.username(), None))
    name = ui.field(page, "Name", "name", "As it appears on your certificates")
    name.setText(user.displayName() if profile is None else profile.name())
    phone = ui.field(page, "Mobile number", "phone", "+1 555 010 0000", TextArea.PHONENUMBER)
    phone.setText(user.phone() if profile is None else profile.phone())
    page.add(ui.text("Used only to reach you about a live class you booked.", "LnMuted"))
    error = ui.text("", "LnError")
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
    page.add(error).add(save)
    f.add(BorderLayout.CENTER, page)
    f.show()
