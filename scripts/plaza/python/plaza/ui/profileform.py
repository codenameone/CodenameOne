"""Who the user is to the others: the name, the line about them and the link."""
from java.com.codename1.ui import TextArea
from java.com.codename1.ui.layouts import BorderLayout

from plaza.net import account, session
from plaza.ui import ui


def show(previous, saved):
    """``saved`` is where to go once the profile is saved: a screen that shows
    the name is built again there."""
    f = ui.form("Profile", "Profile")
    ui.back(f, previous)
    user = session.user()
    profile = account.profile()
    page = ui.page()
    ui.section(page, "About you")
    name = ui.field(page, "Name", "name", "What people will call you")
    name.setText(user.displayName() if profile is None else profile.name())
    bio = ui.field(page, "Bio", "bio", "A line about you")
    bio.setText(_nonNull(user.bio()) if profile is None else _nonNull(profile.bio()))
    website = ui.field(page, "Website", "website", "https://example.com", TextArea.URL)
    website.setText("" if profile is None else _nonNull(profile.website()))
    error = ui.text("", "PzError")
    error.setName("error")
    save = ui.primary("Save", "submit", None)

    def failed(status, message):
        save.setEnabled(True)
        error.setText(message)
        ui.refresh(f)

    def submit(e):
        save.setEnabled(False)
        error.setText("")
        account.saveProfile(name.getText().strip(), bio.getText().strip(), website.getText().strip(), saved, failed)

    save.addActionListener(submit)
    page.add(error).add(save)
    f.add(BorderLayout.CENTER, page)
    f.show()


def _nonNull(value):
    return "" if value is None else value
