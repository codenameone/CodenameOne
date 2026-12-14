"""Who the user is to the business: the name providers and the owner see."""
from java.com.codename1.ui.layouts import BorderLayout

from slate.net import account, session
from slate.ui import ui


def show(previous, saved):
    """``saved`` is where to go once the profile is saved: a screen that shows
    the name is built again there."""
    f = ui.form("Profile", "Profile")
    ui.back(f, previous)
    user = session.user()
    profile = account.profile()
    page = ui.page()
    ui.section(page, "About you")
    name = ui.field(page, "Name", "name", "What your coaches will call you")
    name.setText(user.displayName() if profile is None else profile.name())
    error = ui.text("", "SvError")
    error.setName("error")
    save = ui.primary("Save", "submit", None)

    def failed(status, message):
        save.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        save.setEnabled(False)
        error.setText("")
        account.saveProfile(name.getText().strip(), saved, failed)

    save.addActionListener(submit)
    page.add(error).add(save)
    f.add(BorderLayout.CENTER, page)
    f.show()
